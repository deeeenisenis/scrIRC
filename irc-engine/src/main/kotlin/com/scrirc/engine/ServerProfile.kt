// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * ServerProfile.kt — модель данных конфигурации подключения и его состояний.
 *
 * Роль в движке: описывает всё, что передаёт UI/хранилище в движок (профиль
 * сервера, эндпоинт, элементы канала/списка, причину ошибки пробы, результат
 * connect и состояние соединения). Это чистые data-классы/sealed-интерфейсы
 * без логики и без зависимостей от KICL.
 *
 * Ключевые символы: [ServerProfile], [Endpoint], [ChannelListing], [Member],
 * [ProbeProblem], [ProbeAttempt], [ConnectResult], [ConnectionState].
 */
package com.scrirc.engine

import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

/**
 * Everything the UI needs to open a connection. Deliberately has no port:
 * the engine probes the standard endpoints (6697/TLS, then 6667) and only asks
 * for an explicit [Endpoint] when the automatic probe fails.
 *
 * [charset] is the encoding of the IRC protocol lines on the wire. UTF-8 is
 * the default; legacy networks (e.g. CP1251 on irc.386.su) can pick another
 * charset and the engine transcodes messages both ways.
 *
 * Русское описание: профиль подключения, который задаёт пользователь/UI.
 * Порта здесь нет намеренно: движок сам пробует 6697/TLS, затем 6667/plain,
 * и просит явный [Endpoint] только если автоподбор не удался. [charset] —
 * кодировка протокольных строк на проводе (UTF-8 по умолчанию; для старых
 * сетей вроде CP1251 движок перекодирует сообщения через CharsetProxy).
 *
 * @param host хост сервера (можно вставить URL/строку с путём — будет очищен).
 * @param nick желаемый ник (санитизируется при connect).
 * @param password пароль для PASS (null/пусто — без пароля).
 * @param realName имя для IRC realname (пусто -> nick).
 * @param userName имя для IRC username/ident (пусто -> nick).
 * @param charset кодировка на проводе по умолчанию (UTF-8).
 * @param autoEncoding включить построчное автоопределение кодировки.
 */
data class ServerProfile(
    val host: String,
    val nick: String,
    val password: String? = null,
    val realName: String = nick,
    val userName: String = nick,
    val charset: Charset = StandardCharsets.UTF_8,
    /** Detect UTF-8 / CP1251 / KOI8-R / CP866 per line instead of using the fixed [charset]. */
    // При true CharsetProxy определяет кодировку каждой входящей строки
    // (RussianEncodingDetector), а charset служит начальным/запасным значением.
    val autoEncoding: Boolean = false,
)

/**
 * One channel returned by the server's LIST command.
 * Русское описание: строка ответа LIST (numeric 322) — имя канала,
 * число пользователей и тема (может быть пустой).
 */
data class ChannelListing(
    val name: String,
    val users: Int,
    val topic: String,
)

/**
 * A concrete network endpoint. [tls] enables TLS (with SNI + certificate validation).
 * Set [webSocketUrl] for an IRC-over-WebSocket endpoint; its scheme, path and
 * query are used for the WebSocket upgrade.
 * Русское описание: конкретный адрес подключения. Для WebSocket укажите
 * полный [webSocketUrl], включая путь и query; TLS включается для `wss://`.
 */
data class Endpoint(
    val host: String,
    val port: Int,
    val tls: Boolean,
    /** Complete ws:// or wss:// IRC endpoint; null selects ordinary TCP/TLS. */
    val webSocketUrl: String? = null,
)

/**
 * One channel member with IRC status prefixes, e.g. "@" for operator, "+" for voice.
 * Русское описание: участник канала. [modes] — строка статусных префиксов
 * (например "@", "@+", "~" для founder), отсортированных по старшинству.
 */
data class Member(
    val nick: String,
    val modes: String = "",
)

/**
 * Why a probe of one endpoint failed. Mapped to localised text by the app.
 * Русское описание: классификация причины сбоя пробы эндпоинта:
 *  - UNKNOWN_HOST — DNS не резолвит хост;
 *  - TIMEOUT — истёк таймаут TCP-connect/TLS-handshake;
 *  - CONNECTION_REFUSED — порт закрыт/сервер отклонил соединение;
 *  - CONNECTION_CLOSED — соединение закрыто без исключения;
 *  - TLS_FAILED — ошибка сертификата/handshake/hostname;
 *  - OTHER — любая прочая ошибка.
 * UI переводит enum в локализованный текст.
 */
enum class ProbeProblem {
    UNKNOWN_HOST,
    TIMEOUT,
    CONNECTION_REFUSED,
    CONNECTION_CLOSED,
    TLS_FAILED,
    OTHER,
}

/**
 * A failed probe attempt. [detail] is a technical detail (exception message), never a UI string.
 * Русское описание: одна неудачная попытка пробы для отображения в ошибке;
 * [detail] — техническая деталь (сообщение исключения), не UI-текст.
 */
data class ProbeAttempt(
    val endpoint: Endpoint,
    val problem: ProbeProblem,
    val detail: String? = null,
)

/**
 * Результат вызова [IrcCore.connect].
 * - [Started]: эндпоинт выбран и KICL стартует подключение; дальше следите за state.
 * - [NeedsManualEndpoint]: автоподбор/явный эндпоинт недоступны, нужен ручной порт/TLS.
 * - [Failed]: ошибка входных данных или не удалось запустить клиент.
 */
sealed interface ConnectResult {
    /** Probe succeeded, the client is now connecting/registering; follow [IrcCore.state]. */
    data class Started(val endpoint: Endpoint) : ConnectResult

    /**
     * Automatic endpoint selection failed, or the explicitly supplied endpoint
     * is unreachable. The UI should show the error and ask for a port/TLS choice.
     */
    data class NeedsManualEndpoint(val attempts: List<ProbeAttempt>) : ConnectResult

    /** Bad input (empty host, invalid nick) or the client could not be started at all. */
    data class Failed(val detail: String) : ConnectResult
}

/**
 * Состояние жизненного цикла соединения (публикуется в [IrcCore.state]).
 * Idle -> Probing -> Connecting -> Connected; при обрыве — Reconnecting ->
 * Connecting/Connected либо Failed; по воле пользователя — Disconnected.
 */
sealed interface ConnectionState {
    /** No connection attempted yet. */
    data object Idle : ConnectionState

    /** Looking for a reachable endpoint (6697/TLS, then 6667). */
    data class Probing(val host: String) : ConnectionState

    /** Endpoint found, waiting for registration to complete. */
    data class Connecting(val endpoint: Endpoint) : ConnectionState

    /** Registered on the network ([nick] is the nick the server actually gave us). */
    data class Connected(val endpoint: Endpoint, val nick: String) : ConnectionState

    /**
     * Connection lost, the engine will retry after [delayMillis].
     * [attempt] — номер попытки (с 1), [delayMillis] — задержка backoff,
     * [detail] — причина обрыва (может быть null).
     */
    data class Reconnecting(
        val attempt: Int,
        val delayMillis: Long,
        val detail: String? = null,
    ) : ConnectionState

    /**
     * Gave up. When [attempts] is not empty, the endpoint probe failed with
     * those attempts; [needsEndpoint] tells the UI to offer port/TLS fields.
     * Русское описание: окончательная неудача. Непустой [attempts] — провал
     * пробы эндпоинтов; [needsEndpoint] = true просит UI показать ручной ввод
     * порта/TLS; [detail] — текст ошибки/таймаута.
     */
    data class Failed(
        val attempts: List<ProbeAttempt> = emptyList(),
        val detail: String? = null,
        val needsEndpoint: Boolean = false,
    ) : ConnectionState

    /** Disconnected on purpose by the user. */
    data object Disconnected : ConnectionState
}
