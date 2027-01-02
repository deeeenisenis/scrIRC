package com.scrirc.app.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64

class SettingsRepositoryTest {
    private lateinit var dir: File
    private lateinit var scope: CoroutineScope
    private lateinit var dataStore: DataStore<Preferences>
    private lateinit var repo: SettingsRepository

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("scrirc-settings-test").toFile()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = PreferenceDataStoreFactory.create(scope = scope) {
            File(dir, "settings.preferences_pb")
        }
        repo = SettingsRepository(dataStore, FakeCipher())
    }

    @After
    fun tearDown() {
        scope.cancel()
        dir.deleteRecursively()
    }

    @Test
    fun passwordIsEncryptedAtRestAndDecryptsBack() = runBlocking {
        repo.addServer("irc.example", "s3cret-пароль")

        val raw = dataStore.data.first()[PASSWORDS].orEmpty()
        assertEquals(1, raw.size)
        val entry = raw.single()
        assertTrue(entry.startsWith("irc.example=v1:"))
        assertFalse("plaintext password leaked into DataStore", entry.contains("s3cret"))
        assertFalse("legacy Base64 leaked into DataStore", entry.contains(legacy("s3cret-пароль")))

        val settings = repo.settings.first()
        assertEquals(mapOf("irc.example" to "s3cret-пароль"), settings.passwords)
    }

    @Test
    fun webSocketServerUrlPersistsAndIsRemovedWithServer() = runBlocking {
        val url = "wss://chat.example/irc?token=a%2Fb"
        repo.addServer("chat.example", null, url)
        val stored = dataStore.data.first()[WEB_SOCKET_URLS].orEmpty().single()
        assertTrue(stored.startsWith("chat.example=v1:"))
        assertFalse(stored.contains("token="))
        assertEquals(mapOf("chat.example" to url), repo.settings.first().webSocketUrls)

        repo.removeServer("chat.example")
        assertTrue(repo.settings.first().webSocketUrls.isEmpty())
    }

    @Test
    fun legacyBase64EntriesAreMigratedAndStillReadableBeforeMigration() = runBlocking {
        val key = stringSetPreferencesKey("server_passwords")
        dataStore.edit { prefs ->
            prefs[key] = setOf(
                "irc.example=${legacy("old-pass")}",
                "junk-without-separator",
                "broken=@@not-base64@@",
            )
        }

        // Before migration the legacy entry is still readable; broken ones are skipped.
        assertEquals(mapOf("irc.example" to "old-pass"), repo.settings.first().passwords)

        repo.migrateLegacyPasswords()

        val migrated = dataStore.data.first()[key].orEmpty()
        assertEquals(1, migrated.size)
        assertTrue(migrated.single().startsWith("irc.example=v1:"))
        assertEquals(mapOf("irc.example" to "old-pass"), repo.settings.first().passwords)

        // Idempotent: a second pass keeps the already-encrypted token stable.
        repo.migrateLegacyPasswords()
        assertEquals(migrated, dataStore.data.first()[key].orEmpty())
    }

    @Test
    fun undecryptableEntryIsToleratedAndDoesNotBreakOtherSecrets() = runBlocking {
        val key = stringSetPreferencesKey("server_passwords")
        repo.addServer("good.example", "good-pass")
        val encrypted = dataStore.data.first()[key].orEmpty().single()
        dataStore.edit { prefs ->
            prefs[key] = setOf(encrypted, "bad.example=${"v1:"}not-a-valid-token")
        }

        val settings = repo.settings.first()
        assertEquals(mapOf("good.example" to "good-pass"), settings.passwords)
    }

    private fun legacy(password: String): String =
        Base64.getUrlEncoder().withoutPadding()
            .encodeToString(password.toByteArray(Charsets.UTF_8))

    /** Reversible fake cipher; production uses Android Keystore (AES-GCM). */
    private class FakeCipher : PasswordCipher {
        override fun encrypt(plaintext: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding()
                .encodeToString(plaintext.reversedArray())

        override fun decrypt(payload: String): ByteArray {
            val decoded = Base64.getUrlDecoder().decode(payload)
            check(decoded.isNotEmpty())
            return decoded.reversedArray()
        }
    }

    private companion object {
        val PASSWORDS = stringSetPreferencesKey("server_passwords")
        val WEB_SOCKET_URLS = stringSetPreferencesKey("websocket_urls")
    }
}
