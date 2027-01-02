// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * IrcCore.kt — публичный фасад IRC-движка для приложения (UI).
 *
 * Роль в файле/движке: описывает контракт между приложением и реализацией
 * движка ([KiclIrcCore] на базе KICL). Приложение не знает о KICL и типах
 * IRC-протокола: оно работает только с [IrcCore], [ConnectionState] и потоком
 * доменных событий [IrcEvent].
 *
 * Ключевые символы: интерфейс [IrcCore] (state, events, connect, join, leave,
 * say, action, listChannels, disconnect).
 */
package com.scrirc.engine

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * The "human" facade between the app and the IRC core.
 *
 * Example:
 * ```
 * val core: IrcCore = KiclIrcCore()
 * core.connect(ServerProfile(host = "irc.example.org", nick = "denis"))
 * core.join("ебланенко")            // resolves to "#ебланенко" (or "&..." per server CHANTYPES)
 * core.say("#ебланенко", "привет")  // sanitised, sent as PRIVMSG
 * ```
 *
 * One [IrcCore] instance represents one server session. [events] is a
 * single-consumer cold flow backed by an unlimited channel; collect it for
 * the whole lifetime of the session.
 *
 * Русское описание: «человеческий» фасад IRC-движка. Один экземпляр [IrcCore]
 * обслуживает одну сессию одного сервера. [state] — наблюдаемое состояние
 * подключения (StateFlow), [events] — однопотребительский холодный поток
 * доменных событий на неограниченном канале, который нужно собирать на
 * протяжении всей жизни сессии. Реализация по умолчанию — [KiclIrcCore].
 */
interface IrcCore {
    /** Текущее состояние подключения; обновляется движком на всех этапах. */
    val state: StateFlow<ConnectionState>

    /**
     * Поток доменных событий (сообщения, join/part/kick и т.д.).
     * Однопотребительский: события буферизуются в неограниченном канале,
     * но второй коллектор их уже не получит — подписывайтесь один раз.
     */
    val events: Flow<IrcEvent>

    /**
     * Probes endpoints (or uses [endpoint] when given), then starts connecting.
     * Follow [state] for progress; [events] delivers domain events.
     *
     * Русское описание: проверяет кандидатов эндпоинта (6697/TLS, затем
     * 6667/plain) либо указанный явно [endpoint], затем запускает KICL-клиент
     * (при не-UTF-8 кодировке или autoEncoding — через CharsetProxy). Возврат
     * [ConnectResult.Started] означает лишь старт подключения; прогресс
     * смотрите в [state], доменные события — в [events].
     *
     * @param profile параметры сервера/ника/кодировки.
     * @param endpoint явный эндпоинт в обход автоподбора (например, из UI);
     *   для IRC over WebSocket передайте полный `ws://`/`wss://` в Endpoint.
     * @return Started / NeedsManualEndpoint / Failed.
     */
    suspend fun connect(profile: ServerProfile, endpoint: Endpoint? = null): ConnectResult

    /**
     * Joins a channel. Accepts both "#channel" and a bare name like
     * "channel" (the channel prefix is resolved using the server's
     * CHANTYPES from ISUPPORT / 005). If not connected yet, the join is
     * queued until registration and re-applied after every reconnect.
     *
     * @return the resolved channel name, or null when the name is invalid.
     *
     * Русское описание: канал запоминается в списке желаемых и автоматически
     * переподключается после каждого реконнекта. Префикс канала (CHANTYPES
     * из ISUPPORT/005) и проверка валидности имени применяются сразу, если
     * клиент уже есть; иначе используются стандартные префиксы.
     * @param where имя канала ("#foo") или голое имя ("foo").
     * @return каноническое имя канала либо null, если имя невалидно.
     */
    suspend fun join(where: String): String?

    /**
     * Leaves a channel (with an optional PART reason). Returns false if not in it.
     *
     * Русское описание: убирает канал из списка желаемых (чтобы реконнект его
     * не вернул) и, если канал был активен, отправляет PART с очищенной от
     * переводов строк причиной. Возвращает true, если канал не был активен
     * (нечего отправлять) или PART успешно отправлен.
     */
    suspend fun leave(where: String, reason: String? = null): Boolean

    /**
     * Sends a message to a channel (if [where] starts with a channel prefix)
     * or to a user as a private message. Line breaks are neutralised and long
     * messages are split into several IRC lines. Returns false if not connected
     * or the target/text is invalid.
     *
     * Русское описание: санитизирует текст (переводы строк и NUL не дают
     * внедрить лишние IRC-команды), разбивает длинное сообщение на части
     * в пределах байтового бюджета IRC-строки и отправляет PRIVMSG.
     * @param where канал (по префиксу CHANTYPES) либо ник получателя.
     * @param text текст сообщения.
     * @return true, если отправлена хотя бы одна часть; false при ошибке.
     */
    suspend fun say(where: String, text: String): Boolean

    /**
     * Sends a CTCP ACTION (/me). Same addressing rules as [say].
     * Отправляется как CTCP "ACTION <text>" через sendCtcpMessage.
     */
    suspend fun action(where: String, text: String): Boolean

    /**
     * Requests the server's public channel list (LIST). Returns null when not
     * connected, another request is already running or the server did not
     * finish the list in time.
     *
     * Русское описание: отправляет LIST и ждёт ответа до 15 секунд, собирая
     * строки 322 от сервера до завершающей 323. Повторный параллельный запрос
     * возвращает null. Дефолтная реализация в интерфейсе — заглушка (null).
     */
    suspend fun listChannels(): List<ChannelListing>? = null

    /**
     * Leaves the network on purpose (no automatic reconnect).
     * Отменяет таймеры реконнекта/рукопожатия, гасит KICL-клиент и прокси,
     * переводит состояние в [ConnectionState.Disconnected].
     */
    suspend fun disconnect()
}
