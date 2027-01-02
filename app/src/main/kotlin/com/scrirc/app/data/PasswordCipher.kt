package com.scrirc.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts server passwords before they are written to DataStore.
 *
 * The payload returned by [encrypt] is an opaque token; production code uses
 * [AndroidKeystorePasswordCipher], which keeps the AES key inside Android
 * Keystore (never exportable, never part of backups).
 */
interface PasswordCipher {
    /** Encrypts [plaintext] and returns a Base64url token without padding. */
    fun encrypt(plaintext: ByteArray): String

    /** Decrypts a token produced by [encrypt] and returns the original bytes. */
    fun decrypt(payload: String): ByteArray
}

/**
 * AES-256-GCM cipher backed by a non-exportable Android Keystore key.
 *
 * Token layout: Base64url(IV || ciphertext || GCM tag), no padding. The IV is
 * generated fresh by the Keystore provider for every encryption, so equal
 * passwords produce different tokens.
 */
class AndroidKeystorePasswordCipher : PasswordCipher {
    private val key: SecretKey by lazy { loadOrCreateKey() }

    override fun encrypt(plaintext: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(combined)
    }

    override fun decrypt(payload: String): ByteArray {
        val combined = Base64.getUrlDecoder().decode(payload)
        require(combined.size > IV_LENGTH) { "encrypted password is truncated" }
        val iv = combined.copyOfRange(0, IV_LENGTH)
        val ciphertext = combined.copyOfRange(IV_LENGTH, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun loadOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "scrirc_server_passwords_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_LENGTH = 12
        const val TAG_BITS = 128
    }
}
