// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.irc

// ============================================================================
// Файл: ServerMonitor.kt
// Что это: проверка доступности IRC-серверов для вкладки «Мониторинг».
// За что отвечает: состояния MonitorStatus (Unknown/Checking/Online/Offline)
//   и ServerMonitor.check() — проба через EndpointProbe с замером задержки.
// Кто вызывает: MessengerViewModel (кнопка/список мониторинга), MonitorPane.
// Ключевые символы: MonitorStatus, ServerMonitor.check.
// ============================================================================

import com.scrirc.engine.Endpoint
import com.scrirc.engine.EndpointProbe
import com.scrirc.engine.ProbeAttempt
import com.scrirc.engine.ProbeProblem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Result of one server availability probe shown in the monitoring tab. */
sealed interface MonitorStatus {
    data object Unknown : MonitorStatus
    data object Checking : MonitorStatus
    data class Online(val endpoint: Endpoint, val latencyMs: Long) : MonitorStatus
    data class Offline(val problem: ProbeProblem?, val detail: String?) : MonitorStatus
}

/**
 * Lightweight availability checker for the server catalog. Reuses the same
 * 6697/TLS -> 6667 plain endpoint probing as the connection flow, but only
 * measures whether the endpoint answers (TCP/TLS handshake) and how fast.
 */
object ServerMonitor {
    suspend fun check(host: String, timeoutMs: Int = 3_000): MonitorStatus = withContext(Dispatchers.IO) {
        var last: ProbeAttempt? = null
        for (endpoint in EndpointProbe.candidates(host)) {
            val started = System.nanoTime()
            val failure = EndpointProbe.probe(endpoint, timeoutMs)
            if (failure == null) {
                val elapsed = (System.nanoTime() - started) / 1_000_000L
                return@withContext MonitorStatus.Online(endpoint, elapsed)
            }
            last = failure
        }
        MonitorStatus.Offline(last?.problem, last?.detail)
    }
}
