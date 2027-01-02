package com.scrirc.engine

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class CharsetProxyTest {
    @Test
    fun relaysLinesThatFitWithinTheLimit() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { upstream ->
            val accepted = CompletableFuture<Socket>()
            val acceptor = thread(isDaemon = true, name = "test-upstream") { accepted.complete(upstream.accept()) }
            val proxy = CharsetProxy(
                Endpoint("127.0.0.1", upstream.localPort, tls = false),
                Charset.forName("windows-1251"),
                autoDetect = false,
                maxLineBytes = 1024,
            )
            try {
                Socket("127.0.0.1", proxy.localPort).use { client ->
                    val serverSide = accepted.get(3, TimeUnit.SECONDS)
                    serverSide.getOutputStream().write(":srv PRIVMSG #room :привет\r\n".toByteArray(Charset.forName("windows-1251")))
                    serverSide.getOutputStream().flush()

                    val reader = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8))
                    client.soTimeout = 5_000
                    assertEquals(":srv PRIVMSG #room :привет", reader.readLine())
                    serverSide.close()
                }
            } finally {
                proxy.close()
                acceptor.join(1_000)
            }
        }
    }

    @Test
    fun oversizedLineDropsTheConnectionInsteadOfBufferingWithoutBound() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { upstream ->
            val accepted = CompletableFuture<Socket>()
            val acceptor = thread(isDaemon = true, name = "test-upstream") { accepted.complete(upstream.accept()) }
            val proxy = CharsetProxy(
                Endpoint("127.0.0.1", upstream.localPort, tls = false),
                Charset.forName("windows-1251"),
                autoDetect = false,
                maxLineBytes = 1024,
            )
            try {
                Socket("127.0.0.1", proxy.localPort).use { client ->
                    client.soTimeout = 5_000
                    val serverSide = accepted.get(3, TimeUnit.SECONDS)
                    serverSide.soTimeout = 5_000
                    // More than the limit, and no LF in sight.
                    serverSide.getOutputStream().write(ByteArray(4_096) { 'a'.code.toByte() })
                    serverSide.getOutputStream().flush()

                    // The relay must close both sockets once the limit is exceeded.
                    val fromProxy = runCatching { client.getInputStream().read() }.getOrDefault(-1)
                    assertEquals("loopback side should be closed", -1, fromProxy)
                    val fromClient = runCatching { serverSide.getInputStream().read() }.getOrDefault(-1)
                    assertEquals("upstream side should be closed", -1, fromClient)
                    serverSide.close()
                }
            } finally {
                proxy.close()
                acceptor.join(1_000)
            }
        }
    }
}
