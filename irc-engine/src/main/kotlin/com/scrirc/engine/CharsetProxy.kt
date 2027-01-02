// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.engine

// ============================================================================
// Файл: CharsetProxy.kt
// Что это: внутренний loopback-релей, транскодирующий IRC-строки между UTF-8
//   (единственная кодировка, которую понимает Netty/KICL) и legacy-кодировкой
//   сервера (CP1251/KOI8-R/CP866 и др.).
// За что отвечает: слушает 127.0.0.1:localPort для KICL, открывает апстрим
//   (TCP/TLS) к реальному серверу; при autoDetect определяет кодировку по
//   входящим строкам и запоминает её для исходящих.
// Кто вызывает: KiclIrcCore (оборачивает подключение, если нужна не-UTF-8).
// Ключевые символы: CharsetProxy, localPort, bridge().
// ============================================================================

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

/**
 * Loopback relay that transcodes IRC lines between UTF-8 (the only charset
 * KICL's Netty pipeline speaks) and a legacy charset used by old IRC servers.
 *
 * With [autoDetect] enabled (the "Auto-change encoding" experiment), incoming
 * lines are decoded per line as UTF-8 / CP1251 / KOI8-R / CP866 and outgoing
 * lines are encoded with the last detected charset; [charset] is then only the
 * fallback used before the first Cyrillic line arrives. Without [autoDetect]
 * the relay uses [charset] unconditionally.
 *
 * KICL connects to [localPort] on 127.0.0.1 as if it were the server; for every
 * accepted loopback connection the relay opens a fresh upstream connection to
 * [endpoint] (TLS with hostname verification when needed). The relay keeps
 * listening across KICL reconnects; a failed upstream dial simply closes the
 * loopback socket so the engine's normal reconnect/backoff logic takes over.
 */
internal class CharsetProxy(
    private val endpoint: Endpoint,
    private val charset: Charset,
    private val autoDetect: Boolean = false,
    private val maxLineBytes: Int = MAX_LINE_BYTES,
) : Closeable {
    private val serverSocket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))

    /** Port KICL should dial instead of the real server. */
    val localPort: Int get() = serverSocket.localPort

    private val activeLock = Any()
    private val active = HashSet<Socket>()

    @Volatile
    private var wireCharset: Charset = charset

    @Volatile
    private var closed = false

    private val acceptor = thread(isDaemon = true, name = "scrirc-charset-accept") {
        while (!closed) {
            val client = try {
                serverSocket.accept()
            } catch (_: IOException) {
                break
            }
            thread(isDaemon = true, name = "scrirc-charset-bridge") { bridge(client) }
        }
    }

    private fun track(socket: Socket) {
        synchronized(activeLock) { active += socket }
    }

    private fun untrack(socket: Socket) {
        synchronized(activeLock) { active -= socket }
    }

    private fun bridge(client: Socket) {
        val upstream = try {
            openUpstream()
        } catch (_: Exception) {
            closeQuietly(client)
            return
        }
        track(client)
        track(upstream)
        if (closed) {
            closeQuietly(client)
            closeQuietly(upstream)
            untrack(client)
            untrack(upstream)
            return
        }

        // KICL -> server: UTF-8 from the loopback is re-encoded for the server.
        thread(isDaemon = true, name = "scrirc-charset-up") {
            pumpClientToServer(client, upstream)
        }
        // Server -> KICL: raw bytes are decoded and handed to KICL as UTF-8.
        pumpServerToClient(upstream, client)
    }

    /**
     * Reads one CRLF/LF-terminated line as raw bytes, stripping the line ending.
     * Lines longer than [maxLineBytes] are rejected with [IOException] so a
     * misbehaving or malicious peer cannot grow the buffer without bound.
     */
    private fun readLineBytes(input: InputStream): ByteArray? {
        val buffer = ByteArrayOutputStream()
        var sawAny = false
        while (true) {
            val b = input.read()
            if (b == -1) {
                if (!sawAny) return null
                break
            }
            sawAny = true
            if (b == '\n'.code) break
            if (buffer.size() >= maxLineBytes) {
                throw IOException("IRC line exceeds $maxLineBytes bytes")
            }
            buffer.write(b)
        }
        val bytes = buffer.toByteArray()
        return if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) {
            bytes.copyOf(bytes.size - 1)
        } else {
            bytes
        }
    }

    private fun pumpClientToServer(client: Socket, upstream: Socket) {
        try {
            val reader = BufferedInputStream(client.getInputStream())
            val writer = BufferedOutputStream(upstream.getOutputStream())
            while (true) {
                val line = readLineBytes(reader) ?: break
                val text = String(line, StandardCharsets.UTF_8)
                val targetCharset = if (autoDetect) wireCharset else charset
                writer.write(text.toByteArray(targetCharset))
                writer.write(CRLF)
                writer.flush()
            }
        } catch (_: IOException) {
            // Closed sockets and reset connections are expected during reconnects/shutdown.
        } finally {
            closeQuietly(client)
            closeQuietly(upstream)
            untrack(client)
            untrack(upstream)
        }
    }

    private fun pumpServerToClient(upstream: Socket, client: Socket) {
        try {
            val reader = BufferedInputStream(upstream.getInputStream())
            val writer = BufferedOutputStream(client.getOutputStream())
            while (true) {
                val line = readLineBytes(reader) ?: break
                val text = if (autoDetect) {
                    val detected = RussianEncodingDetector.detect(line, wireCharset)
                    wireCharset = detected.charset
                    detected.text
                } else {
                    String(line, charset)
                }
                writer.write(text.toByteArray(StandardCharsets.UTF_8))
                writer.write(CRLF)
                writer.flush()
            }
        } catch (_: IOException) {
            // Expected on reconnect/shutdown.
        } finally {
            closeQuietly(upstream)
            closeQuietly(client)
            untrack(upstream)
            untrack(client)
        }
    }

    private fun openUpstream(): Socket {
        val raw = Socket()
        try {
            raw.tcpNoDelay = true
            raw.connect(InetSocketAddress(endpoint.host, endpoint.port), CONNECT_TIMEOUT_MS)
            if (!endpoint.tls) return raw

            val ssl = try {
                SSLContext.getDefault().socketFactory
                    .createSocket(raw, endpoint.host, endpoint.port, true) as SSLSocket
            } catch (e: Exception) {
                closeQuietly(raw)
                throw e
            }
            try {
                ssl.soTimeout = CONNECT_TIMEOUT_MS
                ssl.sslParameters = ssl.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
                ssl.startHandshake()
                ssl.soTimeout = 0
                ssl.tcpNoDelay = true
                return ssl
            } catch (e: Exception) {
                closeQuietly(ssl)
                throw e
            }
        } catch (e: Exception) {
            closeQuietly(raw)
            throw e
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

    private fun closeQuietly(socket: Socket) {
        runCatching { socket.close() }
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 8_000

        /** Upper bound for one IRC line; much higher than RFC 1459's 512, well below OOM. */
        const val MAX_LINE_BYTES = 16 * 1024
        val CRLF = byteArrayOf('\r'.code.toByte(), '\n'.code.toByte())
    }
}
