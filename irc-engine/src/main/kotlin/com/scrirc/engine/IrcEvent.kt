// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * IrcEvent.kt — модель доменных событий IRC-движка scrIRC.
 *
 * Роль в движке: единый контракт событий, которые движок ([KiclIrcCore])
 * публикует в [IrcCore.events]. Наружу не утекают ни KICL-типы, ни сырые
 * IRC-команды: UI видит только эти sealed-типы с меткой времени.
 * timestamp либо берётся из IRCv3-тега `time`, либо равен текущему времени.
 *
 * Ключевые символы: sealed interface [IrcEvent] и все его data-классы
 * (Message, Notice, Joined, Parted, Kicked, Quit, NickChanged, TopicChanged,
 * Invited, MembersUpdated, NickRejected, ServerError, JoinFailed, Registered,
 * ConnectionLost).
 */
package com.scrirc.engine

/**
 * Domain events. Everything the UI sees is one of these; no KICL or IRC
 * protocol types leak out of the engine.
 *
 * Русское описание: корневой sealed-тип доменных событий. Каждое событие
 * несёт [timestamp] в миллисекундах epoch; конкретные подтипы описаны ниже.
 */
sealed interface IrcEvent {
    /** Время события в миллисекундах с Unix epoch (из тега time или локально). */
    val timestamp: Long

    /**
     * A chat message in a channel or a private conversation.
     *
     * Русское описание: обычное или CTCP ACTION-сообщение.
     * @param target канал либо ник собеседника (для личных сообщений).
     * @param sender ник отправителя.
     * @param text текст без CTCP-обёртки.
     * @param isPrivate true для личных сообщений (PRIVMSG в наш ник).
     * @param isAction true для /me (CTCP ACTION).
     */
    data class Message(
        /** Channel name for channel messages; the peer's nick for private messages. */
        val target: String,
        val sender: String,
        val text: String,
        val isPrivate: Boolean,
        val isAction: Boolean = false,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /**
     * Уведомление (NOTICE): канальное, личное или серверное.
     * @param target канал/ник для адресных NOTICE, null для серверных.
     * @param sender ник или имя сервера-отправителя.
     * @param isServer true, если это служебное NOTICE от сервера (сервер AUTH и т.п.).
     */
    data class Notice(
        val target: String?,
        val sender: String,
        val text: String,
        val isServer: Boolean = false,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /** Кто-то (возможно, мы — [isMe]) вошёл в канал [channel]. */
    data class Joined(
        val channel: String,
        val nick: String,
        val isMe: Boolean,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /** Кто-то (возможно, мы — [isMe]) покинул канал с причиной [reason]. */
    data class Parted(
        val channel: String,
        val nick: String,
        val reason: String,
        val isMe: Boolean,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /**
     * Кик из канала: [by] — ник кикнувшего (или его имя), [nick] — цель кика,
     * [reason] — причина. Если кикнули нас, [isMe] = true и канал убирается
     * из списка желаемых.
     */
    data class Kicked(
        val channel: String,
        val nick: String,
        val by: String,
        val reason: String,
        val isMe: Boolean,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /** Пользователь [nick] вышел из сети (QUIT) с причиной [reason]. */
    data class Quit(
        val nick: String,
        val reason: String,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /**
     * Смена ника: [oldNick] -> [newNick]. [isMe] true, если это наш ник
     * (тогда обновляется и [ConnectionState.Connected.nick]).
     */
    data class NickChanged(
        val oldNick: String,
        val newNick: String,
        val isMe: Boolean,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /**
     * Сменилась тема канала [channel]. [setBy] — ник/имя установившего тему
     * (может быть null); пустая тема приходит как "".
     */
    data class TopicChanged(
        val channel: String,
        val topic: String,
        val setBy: String? = null,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /** Приглашение (INVITE) в [channel] от [by] (только адресованные нам). */
    data class Invited(
        val channel: String,
        val by: String,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /** Full member snapshot for a channel, ordered operators first. */
    // Полный снимок участников канала, отсортированный по статусу (@/%/+...),
    // затем по нику. Приходит при NAMES/USERS и изменениях режимов.
    data class MembersUpdated(
        val channel: String,
        val members: List<Member>,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /** Server changed our nick (e.g. "nick in use" fallback). */
    // Сервер отклонил желаемый ник (433 и др.) и назначил/предложил [newNick].
    data class NickRejected(
        val attemptedNick: String,
        val newNick: String,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /**
     * Numeric or standard-reply error from the server.
     * Русское описание: ошибка сервера — либо числовой ответ (numeric 400..599),
     * либо стандартный ответ IRCv3 (code, напр. FAIL/WARN). Нефатальные JOIN-
     * ошибки приходят как [JoinFailed], фатальные ошибки регистрации — сюда.
     */
    data class ServerError(
        val numeric: Int? = null,
        val code: String? = null,
        val message: String,
        val target: String? = null,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /** Не удалось войти в канал [channel]; канал уже убран из желаемых. */
    data class JoinFailed(
        val channel: String,
        val reason: String,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /** Registration finished after sending credentials; [nick] is confirmed by the server. */
    // Регистрация завершена (получены 004 и конец MOTD 376/422): ник подтверждён
    // сервером, эндпоинт известен; после этого отправляются отложенные JOIN.
    data class Registered(
        val nick: String,
        val endpoint: Endpoint,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent

    /**
     * The connection ended; [willReconnect] says whether KICL will retry.
     * Точнее: true — движок запланировал автопереподключение с backoff;
     * false — окончательный обрыв (фатальная ошибка/исчерпаны попытки).
     */
    data class ConnectionLost(
        val reason: String,
        val willReconnect: Boolean,
        override val timestamp: Long = System.currentTimeMillis(),
    ) : IrcEvent
}
