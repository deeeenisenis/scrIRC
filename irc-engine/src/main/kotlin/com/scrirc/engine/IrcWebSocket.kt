/*
 * IrcWebSocket.kt — WebSocket endpoint parsing, handshake, framing and local
 * TCP relay used to connect KICL to IRC-over-WebSocket servers.
 * Key symbols: IrcWebSocketTarget, IrcWebSocketProxy, WebSocketConnection.
 */
package com.scrirc.engine

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/** A validated WebSocket URL used for IRC-over-WebSocket. */
internal data class IrcWebSocketTarget(
    val host: String,
    val port: Int,
    val tls: Boolean,
    val requestTarget: String,
) {
    companion object {
        fun parse(value: String): IrcWebSocketTarget? {
            if (value.length > 8_192) return null
            val uri = runCatching { URI(value) }.getOrNull() ?: return null
            val asciiUri = runCatching { URI(uri.toASCIIString()) }.getOrNull() ?: return null
            val scheme = uri.scheme?.lowercase() ?: return null
            if (scheme != "ws" && scheme != "wss") return null
            val host = uri.host ?: return null
            if (uri.rawUserInfo != null || uri.rawFragment != null) return null
            val port = when {
                uri.port in 1..65535 -> uri.port
                uri.port == -1 && scheme == "ws" -> 80
                uri.port == -1 -> 443
                else -> return null
            }
            val path = asciiUri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
            val requestTarget = path + (asciiUri.rawQuery?.let { "?$it" } ?: "")
            if ('\r' in requestTarget || '\n' in requestTarget) return null
            return IrcWebSocketTarget(host, port, scheme == "wss", requestTarget)
        }
    }
}

/**
 * Local TCP-to-WebSocket relay for KICL. KICL continues to speak ordinary IRC
 * over TCP while this relay carries each IRC line in a masked WebSocket text frame.
 */
internal class IrcWebSocketProxy(
    private val endpoint: Endpoint,
    private val charset: Charset,
    private val autoDetect: Boolean,
) : Closeable {
    private val target = requireNotNull(endpoint.webSocketUrl?.let(IrcWebSocketTarget::parse))
    private val serverSocket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
    val localPort: Int get() = serverSocket.localPort

    private val activeLock = Any()
    private val active = HashSet<Socket>()

    @Volatile
    private var closed = false

    @Volatile
    private var wireCharset: Charset = charset

    init {
        thread(isDaemon = true, name = "scrirc-ws-accept") {
            while (!closed) {
                val client = try {
                    serverSocket.accept()
                } catch (_: IOException) {
                    break
                }
                thread(isDaemon = true, name = "scrirc-ws-bridge") { bridge(client) }
            }
        }
    }

    private fun bridge(client: Socket) {
        val upstream = try {
            openWebSocket(target, CONNECT_TIMEOUT_MS)
        } catch (_: Exception) {
            closeQuietly(client)
            return
        }
        track(client)
        track(upstream.socket)
        if (closed) {
            closeQuietly(client)
            closeQuietly(upstream.socket)
            untrack(client)
            untrack(upstream.socket)
            return
        }

        thread(isDaemon = true, name = "scrirc-ws-up") {
            pumpClientToServer(client, upstream)
        }
        pumpServerToClient(upstream, client)
    }

    private fun pumpClientToServer(client: Socket, upstream: WebSocketConnection) {
        try {
            val input = BufferedInputStream(client.getInputStream())
            while (true) {
                val line = readLineBytes(input) ?: break
                val outgoingCharset = if (autoDetect) wireCharset else charset
                upstream.sendText(String(line, StandardCharsets.UTF_8).toByteArray(outgoingCharset))
            }
        } catch (_: IOException) {
            // Socket closure is expected during reconnects and shutdown.
        } finally {
            closeQuietly(client)
            closeQuietly(upstream.socket)
            untrack(client)
            untrack(upstream.socket)
        }
    }

    private fun pumpServerToClient(upstream: WebSocketConnection, client: Socket) {
        try {
            val output = BufferedOutputStream(client.getOutputStream())
            while (true) {
                val message = upstream.readTextMessage() ?: break
                for (line in splitLines(message)) {
                    val text = if (autoDetect) {
                        val detected = RussianEncodingDetector.detect(line, wireCharset)
                        wireCharset = detected.charset
                        detected.text
                    } else {
                        String(line, charset)
                    }
                    output.write(text.toByteArray(StandardCharsets.UTF_8))
                    output.write(CRLF)
                }
                output.flush()
            }
        } catch (_: IOException) {
            // Socket closure is expected during reconnects and shutdown.
        } finally {
            closeQuietly(upstream.socket)
            closeQuietly(client)
            untrack(upstream.socket)
            untrack(client)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { serverSocket.close() }
        val snapshot = synchronized(activeLock) { active.toList() }
        snapshot.forEach(::closeQuietly)
        synchronized(activeLock) { active.clear() }
    }

    private fun track(socket: Socket) {
        synchronized(activeLock) { active += socket }
    }

    private fun untrack(socket: Socket) {
        synchronized(activeLock) { active -= socket }
    }

    private fun closeQuietly(socket: Socket) {
        runCatching { socket.close() }
    }

    private fun readLineBytes(input: BufferedInputStream): ByteArray? {
        val buffer = ByteArrayOutputStream()
        while (true) {
            val byte = input.read()
            if (byte == -1) return if (buffer.size() == 0) null else buffer.toByteArray()
            if (byte == '\n'.code) break
            if (buffer.size() >= MAX_LINE_BYTES) throw IOException("IRC line is too long")
            buffer.write(byte)
        }
        val bytes = buffer.toByteArray()
        return if (bytes.lastOrNull() == '\r'.code.toByte()) bytes.copyOf(bytes.size - 1) else bytes
    }

    private fun splitLines(payload: ByteArray): List<ByteArray> {
        if (payload.size > MAX_MESSAGE_BYTES) throw IOException("WebSocket message is too large")
        val lines = ArrayList<ByteArray>()
        var start = 0
        for (index in payload.indices) {
            if (payload[index] == '\n'.code.toByte()) {
                var end = index
                if (end > start && payload[end - 1] == '\r'.code.toByte()) end--
                lines += payload.copyOfRange(start, end)
                start = index + 1
            }
        }
        if (start < payload.size) {
            var end = payload.size
            if (payload[end - 1] == '\r'.code.toByte()) end--
            lines += payload.copyOfRange(start, end)
        }
        if (lines.isEmpty() && payload.isNotEmpty()) lines += payload
        if (lines.any { it.size > MAX_LINE_BYTES }) throw IOException("IRC line is too long")
        return lines
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 8_000
        const val MAX_MESSAGE_BYTES = 64 * 1024
        const val MAX_LINE_BYTES = 16 * 1024
        val CRLF = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
    }
}

/** Opens and validates a WebSocket upgrade, then exposes framed text messages. */
internal class WebSocketConnection private constructor(
    val socket: Socket,
    private val input: DataInputStream,
    private val output: BufferedOutputStream,
) {
    private val random = SecureRandom()

    @Synchronized
    fun sendText(payload: ByteArray) = writeFrame(0x1, payload)

    fun readTextMessage(): ByteArray? {
        var messageOpcode = -1
        val message = ByteArrayOutputStream()
        while (true) {
            val frame = readFrame()
            when (frame.opcode) {
                0x8 -> {
                    runCatching { writeFrame(0x8, frame.payload) }
                    return null
                }
                0x9 -> writeFrame(0xA, frame.payload)
                0xA -> Unit
                0x1, 0x2 -> {
                    if (messageOpcode != -1) throw IOException("Nested WebSocket data frame")
                    messageOpcode = frame.opcode
                    appendPayload(message, frame.payload)
                    if (frame.final) return validatedText(messageOpcode, message.toByteArray())
                }
                0x0 -> {
                    if (messageOpcode == -1) throw IOException("Unexpected WebSocket continuation")
                    appendPayload(message, frame.payload)
                    if (frame.final) return validatedText(messageOpcode, message.toByteArray())
                }
                else -> throw IOException("Unsupported WebSocket opcode")
            }
        }
    }

    private fun validatedText(opcode: Int, payload: ByteArray): ByteArray {
        if (opcode != 0x1) throw IOException("IRC WebSocket server sent a binary message")
        try {
            StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(java.nio.ByteBuffer.wrap(payload))
        } catch (error: Exception) {
            throw IOException("WebSocket text message is not valid UTF-8", error)
        }
        return payload
    }

    private fun appendPayload(output: ByteArrayOutputStream, payload: ByteArray) {
        if (output.size() + payload.size > MAX_MESSAGE_BYTES) {
            throw IOException("WebSocket message is too large")
        }
        output.write(payload)
    }

    @Synchronized
    private fun writeFrame(opcode: Int, payload: ByteArray) {
        if (payload.size > MAX_MESSAGE_BYTES) throw IOException("WebSocket frame is too large")
        output.write(0x80 or opcode)
        when {
            payload.size < 126 -> output.write(0x80 or payload.size)
            payload.size <= 0xffff -> {
                output.write(0x80 or 126)
                output.write(payload.size ushr 8)
                output.write(payload.size)
            }
            else -> {
                output.write(0x80 or 127)
                repeat(4) { output.write(0) }
                output.write(payload.size ushr 24)
                output.write(payload.size ushr 16)
                output.write(payload.size ushr 8)
                output.write(payload.size)
            }
        }
        val mask = ByteArray(4).also { random.nextBytes(it) }
        output.write(mask)
        payload.forEachIndexed { index, byte ->
            output.write(byte.toInt() xor mask[index % mask.size].toInt())
        }
        output.flush()
    }

    private fun readFrame(): Frame {
        val first = input.readUnsignedByte()
        val second = input.readUnsignedByte()
        if ((first and 0x70) != 0) throw IOException("Unexpected WebSocket extension")
        val final = (first and 0x80) != 0
        val opcode = first and 0x0f
        if ((second and 0x80) != 0) throw IOException("Server WebSocket frame must not be masked")
        var length = (second and 0x7f).toLong()
        if (length == 126L) length = input.readUnsignedShort().toLong()
        if (length == 127L) {
            length = input.readLong()
            if (length < 0) throw IOException("Invalid WebSocket frame length")
        }
        if (length > MAX_MESSAGE_BYTES || (opcode >= 0x8 && (!final || length > 125))) {
            throw IOException("WebSocket frame is too large")
        }
        val payload = ByteArray(length.toInt())
        input.readFully(payload)
        return Frame(final, opcode, payload)
    }

    private data class Frame(val final: Boolean, val opcode: Int, val payload: ByteArray)

    companion object {
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_MESSAGE_BYTES = 64 * 1024
        private const val ACCEPT_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

        fun open(target: IrcWebSocketTarget, timeoutMs: Int): WebSocketConnection {
            val raw = Socket()
            try {
                raw.tcpNoDelay = true
                raw.connect(InetSocketAddress(target.host, target.port), timeoutMs)
                val connected = if (target.tls) {
                    val ssl = SSLContext.getDefault().socketFactory
                        .createSocket(raw, target.host, target.port, true) as SSLSocket
                    ssl.soTimeout = timeoutMs
                    ssl.sslParameters = ssl.sslParameters.apply {
                        endpointIdentificationAlgorithm = "HTTPS"
                    }
                    ssl.startHandshake()
                    ssl.soTimeout = 0
                    ssl
                } else {
                    raw
                }
                val bufferedInput = BufferedInputStream(connected.getInputStream())
                val output = BufferedOutputStream(connected.getOutputStream())
                val keyBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
                val key = Base64.getEncoder().encodeToString(keyBytes)
                val host = if (':' in target.host) "[${target.host}]" else target.host
                val authority = if (target.port == if (target.tls) 443 else 80) {
                    host
                } else {
                    "$host:${target.port}"
                }
                val request = buildString {
                    append("GET ${target.requestTarget} HTTP/1.1\r\n")
                    append("Host: $authority\r\n")
                    append("Upgrade: websocket\r\n")
                    append("Connection: Upgrade\r\n")
                    append("Sec-WebSocket-Key: $key\r\n")
                    append("Sec-WebSocket-Version: 13\r\n\r\n")
                }
                output.write(request.toByteArray(StandardCharsets.ISO_8859_1))
                output.flush()
                connected.soTimeout = timeoutMs
                val headers = readHeaders(bufferedInput)
                validateResponse(headers, key)
                connected.soTimeout = 0
                return WebSocketConnection(connected, DataInputStream(bufferedInput), output)
            } catch (error: Exception) {
                runCatching { raw.close() }
                throw error
            }
        }

        private fun readHeaders(input: BufferedInputStream): String {
            val bytes = ByteArrayOutputStream()
            var matched = 0
            val terminator = byteArrayOf(13, 10, 13, 10)
            while (bytes.size() < MAX_HEADER_BYTES) {
                val value = input.read()
                if (value == -1) throw EOFException("WebSocket upgrade ended before response")
                bytes.write(value)
                matched = if (value == terminator[matched].toInt()) matched + 1
                else if (value == terminator[0].toInt()) 1 else 0
                if (matched == terminator.size) {
                    return bytes.toString(StandardCharsets.ISO_8859_1.name())
                }
            }
            throw IOException("WebSocket response headers are too large")
        }

        private fun validateResponse(headers: String, key: String) {
            val lines = headers.split("\r\n")
            if (!Regex("^HTTP/1\\.[01] 101(?: .*)?$").matches(lines.firstOrNull().orEmpty())) {
                throw IOException("WebSocket upgrade was rejected")
            }
            val fields = lines.drop(1).mapNotNull { line ->
                val separator = line.indexOf(':')
                if (separator <= 0) null else
                    line.substring(0, separator).trim().lowercase() to line.substring(separator + 1).trim()
            }.groupBy({ it.first }, { it.second })
            if (fields["upgrade"].orEmpty().none { it.equals("websocket", true) } ||
                fields["connection"].orEmpty().none { value ->
                    value.split(',').any { it.trim().equals("upgrade", true) }
                }
            ) throw IOException("Invalid WebSocket upgrade response")
            val expected = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest((key + ACCEPT_GUID).toByteArray(StandardCharsets.ISO_8859_1)),
            )
            if (fields["sec-websocket-accept"].orEmpty().none { it == expected }) {
                throw IOException("Invalid WebSocket accept key")
            }
        }
    }
}

internal fun openWebSocket(target: IrcWebSocketTarget, timeoutMs: Int): WebSocketConnection =
    WebSocketConnection.open(target, timeoutMs)
