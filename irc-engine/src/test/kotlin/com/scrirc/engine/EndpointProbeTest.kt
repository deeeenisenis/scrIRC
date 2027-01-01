package com.scrirc.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class EndpointProbeTest {
    @Test
    fun plainProbeSucceedsOnListeningPort() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val acceptor = thread(isDaemon = true) { runCatching { server.accept().close() } }
            val result = EndpointProbe.probe(Endpoint("127.0.0.1", server.localPort, tls = false), timeoutMs = 2_000)
            assertNull(result)
            acceptor.join(1_000)
        }
    }

    @Test
    fun probeReportsRefusedOnClosedPort() {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val failure = EndpointProbe.probe(Endpoint("127.0.0.1", port, tls = false), timeoutMs = 2_000)
        assertNotNull(failure)
        assertEquals(ProbeProblem.CONNECTION_REFUSED, failure!!.problem)
    }

    @Test
    fun tlsProbeFailsOnPlainServer() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val worker = thread(isDaemon = true) {
                runCatching {
                    server.accept().use { socket ->
                        val buf = ByteArray(2048)
                        runCatching { socket.getInputStream().read(buf) }
                        socket.getOutputStream().write("HTTP/1.0 400 Bad Request\r\n\r\n".toByteArray())
                        socket.getOutputStream().flush()
                    }
                }
            }
            val failure = EndpointProbe.probe(Endpoint("127.0.0.1", server.localPort, tls = true), timeoutMs = 2_000)
            assertNotNull(failure)
            assertEquals(ProbeProblem.TLS_FAILED, failure!!.problem)
            worker.join(1_000)
        }
    }

    @Test
    fun candidatesAreTlsThenPlainAndOverrideWins() {
        assertEquals(
            listOf(Endpoint("irc.example.org", 6697, true), Endpoint("irc.example.org", 6667, false)),
            EndpointProbe.candidates("irc.example.org"),
        )
        val override = Endpoint("irc.example.org", 7000, false)
        assertEquals(listOf(override), EndpointProbe.candidates("irc.example.org", override))
    }
}
