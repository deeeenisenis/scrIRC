package com.scrirc.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class IrcWebSocketTest {
    @Test
    fun parsesWebSocketUrlAndRejectsInvalidAddresses() {
        val target = IrcWebSocketTarget.parse("wss://irc.example.org:8443/irc?token=a%2Fb")
        assertNotNull(target)
        assertEquals("irc.example.org", target!!.host)
        assertEquals(8443, target.port)
        assertEquals("/irc?token=a%2Fb", target.requestTarget)
        assertNull(IrcWebSocketTarget.parse("https://irc.example.org/irc"))
        assertNull(IrcWebSocketTarget.parse("ws://user@irc.example.org/irc"))
        assertNull(IrcWebSocketTarget.parse("ws://irc.example.org:70000/irc"))
    }

    @Test
    fun tcpRelaySendsIrcAsMaskedWebSocketTextAndReceivesTextFrames() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { webSocketServer ->
            val clientLine = AtomicReference<String>()
            val serverError = AtomicReference<Throwable>()
            val webSocketThread = thread(isDaemon = true) {
                try {
                    webSocketServer.accept().use { socket ->
                        val input = BufferedInputStream(socket.getInputStream())
                        val headers = readHttpHeaders(input)
                        check(headers.startsWith("GET /irc?token=a%2Fb HTTP/1.1\r\n"))
                        val key = Regex("(?im)^Sec-WebSocket-Key:\\s*(.+)$")
                            .find(headers)?.groupValues?.get(1)?.trim()
                            ?: error("Missing WebSocket key")
                        val accept = Base64.getEncoder().encodeToString(
                            MessageDigest.getInstance("SHA-1").digest(
                                (key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11")
                                    .toByteArray(StandardCharsets.ISO_8859_1),
                            ),
                        )
                        socket.getOutputStream().write(
                            ("HTTP/1.1 101 Switching Protocols\r\n" +
                                "Upgrade: websocket\r\nConnection: Upgrade\r\n" +
                                "Sec-WebSocket-Accept: $accept\r\n\r\n")
                                .toByteArray(StandardCharsets.ISO_8859_1),
                        )
                        socket.getOutputStream().flush()
                        clientLine.set(readMaskedTextFrame(input))
                        writeTextFrame(socket, ":srv.test NOTICE me :ready\r\n")
                    }
                } catch (error: Throwable) {
                    serverError.set(error)
                }
            }

            val url = "ws://127.0.0.1:${webSocketServer.localPort}/irc?token=a%2Fb"
            val endpoint = Endpoint("127.0.0.1", webSocketServer.localPort, false, url)
            IrcWebSocketProxy(endpoint, StandardCharsets.UTF_8, autoDetect = false).use { proxy ->
                Socket("127.0.0.1", proxy.localPort).use { client ->
                    client.soTimeout = 3_000
                    client.getOutputStream().write("PING :test\r\n".toByteArray(StandardCharsets.UTF_8))
                    client.getOutputStream().flush()
                    val line = BufferedReader(InputStreamReader(client.getInputStream(), StandardCharsets.UTF_8)).readLine()
                    assertEquals(":srv.test NOTICE me :ready", line)
                }
            }
            webSocketThread.join(3_000)
            serverError.get()?.let { throw AssertionError("WebSocket test server failed", it) }
            assertEquals("PING :test", clientLine.get())
        }
    }

    private fun readHttpHeaders(input: BufferedInputStream): String {
        val bytes = ByteArrayOutputStream()
        var matched = 0
        val terminator = byteArrayOf(13, 10, 13, 10)
        while (bytes.size() < 8_192) {
            val value = input.read()
            check(value >= 0) { "WebSocket request ended early" }
            bytes.write(value)
            matched = if (value == terminator[matched].toInt()) matched + 1
            else if (value == terminator[0].toInt()) 1 else 0
            if (matched == terminator.size) {
                return bytes.toString(StandardCharsets.ISO_8859_1.name())
            }
        }
        error("WebSocket request headers too large")
    }

    private fun readMaskedTextFrame(input: BufferedInputStream): String {
        val first = input.read()
        val second = input.read()
        check(first == 0x81) { "Expected a final text frame" }
        check(second >= 0 && (second and 0x80) != 0) { "Client frame must be masked" }
        var length = second and 0x7f
        if (length == 126) length = (input.read() shl 8) or input.read()
        check(length < 65_536)
        val mask = ByteArray(4).also { input.readFully(it) }
        val payload = ByteArray(length).also { input.readFully(it) }
        payload.indices.forEach { payload[it] = (payload[it].toInt() xor mask[it % 4].toInt()).toByte() }
        return String(payload, StandardCharsets.UTF_8).removeSuffix("\r\n")
    }

    private fun writeTextFrame(socket: Socket, text: String) {
        val payload = text.toByteArray(StandardCharsets.UTF_8)
        socket.getOutputStream().write(0x81)
        socket.getOutputStream().write(payload.size)
        socket.getOutputStream().write(payload)
        socket.getOutputStream().flush()
    }
}

private fun BufferedInputStream.readFully(target: ByteArray) {
    var offset = 0
    while (offset < target.size) {
        val count = read(target, offset, target.size - offset)
        check(count >= 0) { "Unexpected end of frame" }
        offset += count
    }
}
