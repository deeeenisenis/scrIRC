// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * EndpointProbe.kt — подбор и проверка сетевого эндпоинта IRC-сервера.
 *
 * Роль в движке: пользователь указывает только host, а движок сам пробует
 * стандартные порты в порядке «сначала TLS 6697, затем plain 6667».
 * Пробник устанавливает TCP-соединение и, для TLS, выполняет полный handshake
 * с проверкой цепочки сертификатов и hostname. Любая ошибка превращается в
 * структурированный [ProbeAttempt] с классификацией [ProbeProblem], чтобы UI
 * мог показать понятную причину и предложить ручной ввод порта/TLS.
 *
 * Ключевые символы: [EndpointProbe] (object-фасад), [EndpointProbe.candidates],
 * [EndpointProbe.probe], [EndpointProbe.attempt].
 */
package com.scrirc.engine

import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException
import javax.net.ssl.SSLSocket

/**
 * Finds a reachable endpoint without asking the user for a port:
 * first TLS on 6697, then plain TCP on 6667. TLS verification includes
 * certificate chain validation and hostname checking.
 *
 * Русское описание: статический помощник для автоподбора порта/TLS. Порядок
 * кандидатов важен: сначала пробуется защищённый 6697 (TLS), и только если он
 * недоступен — открытый 6667. При TLS JSSE проверяет и цепочку сертификата,
 * и hostname (endpointIdentificationAlgorithm = "HTTPS"). Все ошибки
 * классифицируются в [ProbeProblem] без утечки UI-строк наружу.
 */
object EndpointProbe {
    // Стандартный порт IRC over TLS (RFC 7194 / де-факто стандарт).
    const val DEFAULT_TLS_PORT = 6697
    // Классический незашифрованный порт IRC.
    const val DEFAULT_PLAIN_PORT = 6667
    // Общий таймаут на TCP-connect и TLS-handshake одного кандидата.
    const val DEFAULT_TIMEOUT_MS = 8_000

    // Порядок автоподбора: TLS 6697 -> plain 6667.
    private val DEFAULT_CANDIDATES: List<Pair<Int, Boolean>> = listOf(
        DEFAULT_TLS_PORT to true,
        DEFAULT_PLAIN_PORT to false,
    )

    /**
     * Возвращает список эндпоинтов для перебора. Если передан явный [override],
     * пробуется только он (ручной порт/TLS из UI); иначе — стандартная пара
     * 6697/TLS и 6667/plain для указанного [host].
     */
    fun candidates(host: String, override: Endpoint? = null): List<Endpoint> =
        if (override != null) listOf(override) else DEFAULT_CANDIDATES.map { (port, tls) -> Endpoint(host, port, tls) }

    /**
     * Tries [endpoint]. Returns null on success (TCP connect, plus a complete
     * TLS handshake when [Endpoint.tls] is set), or a structured failure.
     *
     * Русское описание: резолвит host во все IP-адреса и пробует их по очереди
     * (важно для IPv6/IPv4-двойного стека). Успех — TCP-connect, а для
     * [Endpoint.tls] ещё и завершённый TLS-handshake с проверкой hostname.
     * Возвращает null при успехе или последний [ProbeAttempt] с причиной.
     * Сокеты всегда закрываются в finally; DNS-ошибка сразу даёт UNKNOWN_HOST.
     *
     * @param endpoint проверяемый адрес (host, port, tls).
     * @param timeoutMs таймаут connect/handshake в миллисекундах.
     * @return null при успехе, иначе лучший/последний результат ошибки.
     */
    fun probe(endpoint: Endpoint, timeoutMs: Int = DEFAULT_TIMEOUT_MS): ProbeAttempt? {
        endpoint.webSocketUrl?.let { url ->
            val target = IrcWebSocketTarget.parse(url)
                ?: return ProbeAttempt(endpoint, ProbeProblem.OTHER, "invalid WebSocket URL")
            return try {
                openWebSocket(target, timeoutMs).socket.close()
                null
            } catch (e: Exception) {
                attempt(endpoint, e)
            }
        }
        val addresses: List<InetAddress> = try {
            InetAddress.getAllByName(endpoint.host).toList()
        } catch (e: UnknownHostException) {
            return ProbeAttempt(endpoint, ProbeProblem.UNKNOWN_HOST, e.message)
        }
        // Для multi-A-record хостов (A/AAAA) пробуем каждый адрес по очереди;
        // сохраняем последнюю ошибку, чтобы вернуть её при общем провале.
        var last: ProbeAttempt? = null
        for (address in addresses) {
            val raw = Socket()
            try {
                raw.tcpNoDelay = true
                raw.connect(InetSocketAddress(address, endpoint.port), timeoutMs)
                if (!endpoint.tls) return null

                // Оборачиваем уже установленный TCP-сокет в TLS; autoClose=true
                // означает, что закрытие ssl закроет и базовый raw.
                val ssl = try {
                    SSLContext.getDefault().socketFactory
                        .createSocket(raw, endpoint.host, endpoint.port, true) as SSLSocket
                } catch (e: Exception) {
                    last = attempt(endpoint, e)
                    continue
                }
                try {
                    ssl.soTimeout = timeoutMs
                    // Проверка hostname обязательна вместе с проверкой цепочки.
                    ssl.sslParameters = ssl.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                    ssl.startHandshake()
                    return null
                } catch (e: Exception) {
                    last = attempt(endpoint, e)
                } finally {
                    runCatching { ssl.close() }
                }
            } catch (e: Exception) {
                last = attempt(endpoint, e)
            } finally {
                runCatching { raw.close() }
            }
        }
        // addresses пуст быть не может (getAllByName кинул бы UnknownHostException),
        // но на всякий случай возвращаем обобщённую ошибку.
        return last ?: ProbeAttempt(endpoint, ProbeProblem.OTHER, null)
    }

    /**
     * Классифицирует исключение проброса в [ProbeProblem]:
     *  - SocketTimeoutException -> TIMEOUT (сервер не ответил за timeoutMs);
     *  - UnknownHostException -> UNKNOWN_HOST (DNS не резолвится);
     *  - ConnectException -> CONNECTION_REFUSED (порт закрыт/отклонён);
     *  - SSLException -> TLS_FAILED, а если его причина — таймаут, то TIMEOUT
     *    (KICL/JSSE заворачивает таймаут handshake в SSLHandshakeException);
     *  - null -> CONNECTION_CLOSED (соединение оборвано без исключения);
     *  - прочее -> OTHER с текстом сообщения или именем класса.
     *
     * @param endpoint эндпоинт, на котором произошла ошибка.
     * @param error исключение (или null для обрыва соединения).
     * @return [ProbeAttempt] с классифицированной причиной.
     */
    fun attempt(endpoint: Endpoint, error: Throwable?): ProbeAttempt = when (error) {
        null -> ProbeAttempt(endpoint, ProbeProblem.CONNECTION_CLOSED)
        is SocketTimeoutException -> ProbeAttempt(endpoint, ProbeProblem.TIMEOUT, error.message)
        is UnknownHostException -> ProbeAttempt(endpoint, ProbeProblem.UNKNOWN_HOST, error.message)
        is ConnectException -> ProbeAttempt(endpoint, ProbeProblem.CONNECTION_REFUSED, error.message)
        is SSLException -> {
            // Таймаут внутри TLS handshake приходит как SSLException с cause.
            val cause = error.cause
            if (cause is SocketTimeoutException) {
                ProbeAttempt(endpoint, ProbeProblem.TIMEOUT, cause.message)
            } else {
                ProbeAttempt(endpoint, ProbeProblem.TLS_FAILED, error.message)
            }
        }
        else -> ProbeAttempt(endpoint, ProbeProblem.OTHER, error.message ?: error.javaClass.simpleName)
    }
}
