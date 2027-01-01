// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл: SettingsRepository.kt
 * Слой: data (персистентность настроек через Jetpack DataStore).
 * Назначение: читает Preferences DataStore в реактивный поток AppSettings и
 * атомарно сохраняет отдельные поля настроек. Содержит сериализацию сложных
 * значений (ручные endpoint'ы, пароли, серверы, белый список) в строковые
 * множества Preferences.
 * Кто вызывает: AppContainer/ViewModel для операций сохранения; IrcSessionManager
 * подписывается на поток settings; UI вызывает save* методы.
 * Ключевые символы: SettingsRepository, settings, save*, parse*, pruneServerData,
 * companion-ключи DataStore.
 */
package com.scrirc.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.Base64

/**
 * Делегат-расширение Context, создающий единственный на процесс экземпляр
 * DataStore файла `settings` (реально — `settings.preferences_pb` в приватной
 * директории приложения). DataStore гарантирует атомарную запись и сериализацию
 * конкурентных обновлений; делегат лениво инициализируется при первом обращении.
 */
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * Reads and writes [AppSettings] with Jetpack DataStore.
 *
 * Конструктор принимает готовый [DataStore] (удобно для тестов), а
 * вспомогательный конструктор с Context подключает общий файл настроек.
 * Все методы записи — suspend и выполняются внутри `dataStore.edit`, то есть
 * атомарно и транзакционно: подписчики [settings] получат новое значение только
 * после успешного завершения записи.
 */
class SettingsRepository(private val dataStore: DataStore<Preferences>) {

    /** Основной способ создания в приложении: использует applicationContext. */
    constructor(context: Context) : this(context.applicationContext.settingsDataStore)

    /**
     * Реактивный поток полного снимка настроек [AppSettings].
     *
     * При ошибке чтения (повреждённый файл, IOException) поток не падает, а
     * эмитит пустые Preferences — приложение стартует со значениями по умолчанию.
     * Прочие исключения пробрасываются. Каждый элемент Preferences маппится в
     * AppSettings с безопасными преобразованиями:
     * - servers/whitelistHosts — нижний регистр + сортировка (устойчиво к правкам
     *   файла вручную);
     * - manualEndpoints/passwords — разбор строковых элементов множества
     *   (`mapNotNull`), битые записи молча отбрасываются;
     * - themeMode/accentColor — `valueOf` в runCatching с откатом на значение по
     *   умолчанию при неизвестном имени;
     * - encoding — через [MessageEncoding.fromName] (неизвестное → UTF-8).
     */
    val settings: Flow<AppSettings> = dataStore.data
        .catch { error ->
            // A corrupted preferences file should not crash the app.
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            AppSettings(
                onboardingCompleted = prefs[ONBOARDING_COMPLETED] ?: false,
                nick = prefs[NICK].orEmpty(),
                realName = prefs[REAL_NAME].orEmpty(),
                servers = prefs[SERVERS].orEmpty().map { it.lowercase() }.sorted(),
                manualEndpoints = prefs[MANUAL_ENDPOINTS].orEmpty()
                    .mapNotNull(::parseManualEndpoint)
                    .toMap(),
                passwords = prefs[PASSWORDS].orEmpty()
                    .mapNotNull(::parsePassword)
                    .toMap(),
                themeMode = prefs[THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
                dynamicColor = prefs[DYNAMIC_COLOR] ?: true,
                accentColor = prefs[ACCENT_COLOR]?.let { runCatching { AccentColor.valueOf(it) }.getOrNull() } ?: AccentColor.BLUE,
                encoding = MessageEncoding.fromName(prefs[MESSAGE_ENCODING]),
                noisySounds = prefs[NOISY_SOUNDS] ?: true,
                autoEncoding = prefs[AUTO_ENCODING] ?: false,
                autoJoinChats = prefs[AUTO_JOIN_CHATS] ?: false,
                multiChat = prefs[MULTI_CHAT] ?: false,
                sideChat = prefs[SIDE_CHAT] ?: true,
                lastSentServer = prefs[LAST_SENT_SERVER].orEmpty(),
                lastSentTarget = prefs[LAST_SENT_TARGET].orEmpty(),
                whitelistEnabled = prefs[WHITELIST_ENABLED] ?: false,
                whitelistHosts = prefs[WHITELIST_HOSTS].orEmpty().map { it.lowercase() }.sorted(),
            )
        }

    /**
     * Сохраняет ник и настоящее имя пользователя (поле [AppSettings.nick] и
     * [AppSettings.realName]) одной атомарной транзакцией DataStore.
     */
    suspend fun saveIdentity(nick: String, realName: String) {
        dataStore.edit { prefs ->
            prefs[NICK] = nick
            prefs[REAL_NAME] = realName
        }
    }

    /**
     * Полностью заменяет список серверов.
     *
     * Хосты приводятся к нижнему регистру и дедуплицируются через `toSet()`.
     * В той же транзакции вызывается [pruneServerData], чтобы удалить ручные
     * endpoint'ы, пароли и «закреплённый» боковой чат серверов, которых больше
     * нет в списке.
     */
    suspend fun saveServers(servers: Collection<String>) {
        val hosts = servers.map { it.lowercase() }.toSet()
        dataStore.edit { prefs ->
            prefs[SERVERS] = hosts
            pruneServerData(prefs, hosts)
        }
    }

    /**
     * Adds one server (plus its optional password); no-op if it is already configured.
     *
     * Добавление идемпотентно: множество серверов не создаёт дублей. Если задан
     * непустой пароль, старая запись пароля для этого хоста заменяется новой
     * (фильтрация по префиксу `"$host="`), чтобы в множестве была ровно одна
     * строка на хост.
     */
    suspend fun addServer(host: String, password: String?) {
        val cleanHost = host.lowercase()
        dataStore.edit { prefs ->
            val hosts = prefs[SERVERS].orEmpty() + cleanHost
            prefs[SERVERS] = hosts
            if (!password.isNullOrEmpty()) {
                val entries = prefs[PASSWORDS].orEmpty()
                    .filterTo(mutableSetOf()) { !it.startsWith("$cleanHost=") }
                entries += encodePassword(cleanHost, password)
                prefs[PASSWORDS] = entries
            }
        }
    }

    /** Removes a server together with its manual endpoint and password. Chats are cleaned up by the session manager. */
    suspend fun removeServer(host: String) {
        val cleanHost = host.lowercase()
        dataStore.edit { prefs ->
            val hosts = prefs[SERVERS].orEmpty() - cleanHost
            prefs[SERVERS] = hosts
            pruneServerData(prefs, hosts)
        }
    }

    /**
     * Удаляет зависимые от серверов данные для хостов, которых больше нет в
     * [hosts]: строки `host=...` из множеств ручных endpoint'ов и паролей, а
     * также пару lastSentServer/lastSentTarget, если закреплённый боковой чат
     * принадлежал удалённому серверу.
     *
     * Вызывается внутри уже открытой транзакции `dataStore.edit` (поэтому
     * работает с изменяемым [MutablePreferences], а не запускает новую запись).
     * Парсинг ключа простой: всё до первого '=' — нормализованный хост.
     */
    private fun pruneServerData(prefs: MutablePreferences, hosts: Set<String>) {
        // Drop endpoint overrides and passwords of removed servers.
        prefs[MANUAL_ENDPOINTS] = prefs[MANUAL_ENDPOINTS].orEmpty().filterTo(mutableSetOf()) { entry ->
            entry.substringBefore('=') in hosts
        }
        prefs[PASSWORDS] = prefs[PASSWORDS].orEmpty().filterTo(mutableSetOf()) { entry ->
            entry.substringBefore('=') in hosts
        }
        // The pinned side chat cannot outlive its server.
        if (prefs[LAST_SENT_SERVER]?.lowercase()?.let { it in hosts } != true) {
            prefs.remove(LAST_SENT_SERVER)
            prefs.remove(LAST_SENT_TARGET)
        }
    }

    /**
     * Сохраняет ручное переопределение endpoint'а для хоста в формате
     * `"host=port:1"` (TLS) или `"host=port:0"` (открытый текст). Прежняя запись
     * для этого же хоста заменяется — в множестве остаётся одна строка на хост.
     */
    suspend fun saveManualEndpoint(host: String, port: Int, tls: Boolean) {
        val cleanHost = host.lowercase()
        val entry = "$cleanHost=$port:${if (tls) 1 else 0}"
        dataStore.edit { prefs ->
            val endpoints = prefs[MANUAL_ENDPOINTS].orEmpty()
                .filterTo(mutableSetOf()) { !it.startsWith("$cleanHost=") }
            endpoints += entry
            prefs[MANUAL_ENDPOINTS] = endpoints
        }
    }

    /** Удаляет ручное переопределение endpoint'а для указанного хоста (возврат к автоподбору). */
    suspend fun clearManualEndpoint(host: String) {
        val cleanHost = host.lowercase()
        dataStore.edit { prefs ->
            prefs[MANUAL_ENDPOINTS] = prefs[MANUAL_ENDPOINTS].orEmpty()
                .filterTo(mutableSetOf()) { !it.startsWith("$cleanHost=") }
        }
    }

    // --- Простые скалярные настройки: одно поле за одну атомарную запись DataStore. ---

    /** Сохраняет режим темы (enum сериализуется по имени `name`). */
    suspend fun saveThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs -> prefs[THEME_MODE] = mode.name }
    }

    /** Включает/выключает динамическую палитру Material You. */
    suspend fun saveDynamicColor(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[DYNAMIC_COLOR] = enabled }
    }

    /** Сохраняет кодировку трафика (в DataStore пишется канонический charsetName). */
    suspend fun saveEncoding(encoding: MessageEncoding) {
        dataStore.edit { prefs -> prefs[MESSAGE_ENCODING] = encoding.charsetName }
    }

    /** Сохраняет статический акцент (enum сериализуется по имени). */
    suspend fun saveAccentColor(color: AccentColor) {
        dataStore.edit { prefs -> prefs[ACCENT_COLOR] = color.name }
    }

    /** Сохраняет режим прогрессивного приглушения звуков при флуде. */
    suspend fun saveNoisySounds(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[NOISY_SOUNDS] = enabled }
    }

    /** Включает/выключает автоопределение кодировки входящих строк. */
    suspend fun saveAutoEncoding(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[AUTO_ENCODING] = enabled }
    }

    /** Включает/выключает показ списка каналов сервера в диалоге входа. */
    suspend fun saveAutoJoinChats(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[AUTO_JOIN_CHATS] = enabled }
    }

    /** Включает/выключает режим двух чатов рядом на широких экранах. */
    suspend fun saveMultiChat(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[MULTI_CHAT] = enabled }
    }

    /** Включает/выключает боковую панель с последним чатом. */
    suspend fun saveSideChat(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[SIDE_CHAT] = enabled }
    }

    /**
     * Remembers the chat where the user last sent a message (shown in the side pane).
     *
     * Сервер нормализуется (trim + нижний регистр), цель — только trim, так как
     * регистр названия канала/ника важен для отображения. Пустые значения
     * игнорируются, чтобы не затереть корректную привязку.
     */
    suspend fun saveLastSentChat(server: String, target: String) {
        val cleanServer = server.trim().lowercase()
        val cleanTarget = target.trim()
        if (cleanServer.isEmpty() || cleanTarget.isEmpty()) return
        dataStore.edit { prefs ->
            prefs[LAST_SENT_SERVER] = cleanServer
            prefs[LAST_SENT_TARGET] = cleanTarget
        }
    }

    /**
     * Forgets the pinned chat only when it still points at the given conversation.
     *
     * Сравнение регистронезависимое: если пользователь уже успел закрепить
     * другой чат, запись не трогается (защита от гонки при закрытии старого
     * чата/удалении сервера).
     */
    suspend fun clearLastSentChatIf(server: String, target: String) {
        dataStore.edit { prefs ->
            val matches = prefs[LAST_SENT_SERVER].equals(server, ignoreCase = true) &&
                prefs[LAST_SENT_TARGET].equals(target, ignoreCase = true)
            if (matches) {
                prefs.remove(LAST_SENT_SERVER)
                prefs.remove(LAST_SENT_TARGET)
            }
        }
    }

    /** Включает/выключает режим белого списка хостов (родительский контроль). */
    suspend fun saveWhitelistEnabled(enabled: Boolean) {
        dataStore.edit { prefs -> prefs[WHITELIST_ENABLED] = enabled }
    }

    /**
     * Сохраняет белый список хостов. Каждый элемент проходит через
     * [HostFormat.normalizeHost]: мусорные/невалидные строки отбрасываются,
     * результат приводится к множеству (без дублей). Пустой белый список при
     * включённом режиме фактически запрещает подключения.
     */
    suspend fun saveWhitelist(hosts: Collection<String>) {
        val clean = hosts.mapNotNull { HostFormat.normalizeHost(it) }.toSet()
        dataStore.edit { prefs -> prefs[WHITELIST_HOSTS] = clean }
    }

    /** Отмечает завершение первичной настройки — после этого создаются IRC-сессии. */
    suspend fun completeOnboarding() {
        dataStore.edit { prefs -> prefs[ONBOARDING_COMPLETED] = true }
    }

    /**
     * Разбирает строку множества `manual_endpoints` формата `"host=port:tls"`.
     *
     * @return пара «нормализованный хост → [ManualEndpoint]» или null, если
     *   хост пуст, порт не число/вне диапазона 1..65535. Флаг TLS считается
     *   истинным только при значении `"1"` после двоеточия.
     */
    private fun parseManualEndpoint(entry: String): Pair<String, ManualEndpoint>? {
        val host = entry.substringBefore('=').lowercase().takeIf { it.isNotEmpty() } ?: return null
        val value = entry.substringAfter('=', "")
        val port = value.substringBefore(':').toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        val tls = value.substringAfter(':', "") == "1"
        return host to ManualEndpoint(port, tls)
    }

    /**
     * Кодирует пароль сервера в строку вида `"host=base64url"`.
     *
     * Используется URL-safe Base64 без паддинга (`Base64.getUrlEncoder()
     * .withoutPadding()`) от UTF-8 байтов пароля — это лишь обратимое
     * представление (не шифрование!), выбранное ради хранения в строковом
     * множестве Preferences без символов '=' внутри значения.
     */
    private fun encodePassword(host: String, password: String): String {
        val encoded = Base64.getUrlEncoder().withoutPadding().encodeToString(password.toByteArray(Charsets.UTF_8))
        return "$host=$encoded"
    }

    /**
     * Обратное преобразование строки `"host=base64url"` в пару «хост → пароль».
     * Битый Base64 или пустое значение дают null (запись пропускается, ошибка
     * чтения настроек не роняет приложение).
     */
    private fun parsePassword(entry: String): Pair<String, String>? {
        val host = entry.substringBefore('=').lowercase().takeIf { it.isNotEmpty() } ?: return null
        val encoded = entry.substringAfter('=', "")
        if (encoded.isEmpty()) return null
        val password = runCatching {
            String(Base64.getUrlDecoder().decode(encoded), Charsets.UTF_8)
        }.getOrNull() ?: return null
        return host to password
    }

    /**
     * Ключи Preferences DataStore. Имена строк — часть формата файла настроек:
     * переименование ключа приведёт к «потере» сохранённого значения у
     * существующих пользователей (оно прочитается как значение по умолчанию).
     *
     * Множества строк используются для коллекций (серверы, endpoint'ы, пароли,
     * белый список), где элементы уникальны и порядок не важен; скалярные поля —
     * отдельные boolean/string ключи.
     */
    private companion object {
        val ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        val NICK = stringPreferencesKey("nick")
        val REAL_NAME = stringPreferencesKey("real_name")
        val SERVERS = stringSetPreferencesKey("servers")
        val MANUAL_ENDPOINTS = stringSetPreferencesKey("manual_endpoints")
        val PASSWORDS = stringSetPreferencesKey("server_passwords")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val MESSAGE_ENCODING = stringPreferencesKey("message_encoding")
        val NOISY_SOUNDS = booleanPreferencesKey("noisy_sounds")
        val AUTO_ENCODING = booleanPreferencesKey("auto_encoding")
        val AUTO_JOIN_CHATS = booleanPreferencesKey("auto_join_chats")
        val MULTI_CHAT = booleanPreferencesKey("multi_chat")
        val SIDE_CHAT = booleanPreferencesKey("side_chat")
        val LAST_SENT_SERVER = stringPreferencesKey("last_sent_server")
        val LAST_SENT_TARGET = stringPreferencesKey("last_sent_target")
        val WHITELIST_ENABLED = booleanPreferencesKey("whitelist_enabled")
        val WHITELIST_HOSTS = stringSetPreferencesKey("whitelist_hosts")
    }
}
