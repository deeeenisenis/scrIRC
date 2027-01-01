package com.scrirc.engine

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Minimal IRC test server for KICL: registration handshake (with CAP LS),
 * JOIN + NAMES, PART, PING, WHO/MODE dummy replies and a few server-initiated
 * events. One session at a time; a second connection is accepted after the
 * first one drops (for reconnect tests).
 *
 * The server name has a dot ("srv.test") on purpose: KICL only recognises a
 * message source as a Server (rather than a User) when it looks like a hostname.
 */
class FakeIrcServer(
    private val chanTypes: String = "#&",
    val bannedChannels: Set<String> = emptySet(),
    /** When set, registration is refused with this numeric (e.g. 464 bad password). */
    private val rejectNumeric: Int? = null,
    /** Wire charset of this fake network; legacy servers may use e.g. windows-1251. */
    private val charset: Charset = StandardCharsets.UTF_8,
) : Closeable {
    private val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort
    val received = CopyOnWriteArrayList<String>()
    val connections = AtomicInteger(0)

    private val writeLock = Any()

    /** When true the server accepts connections but never answers registration. */
    @Volatile
    var silent: Boolean = false

    @Volatile
    private var current: Socket? = null

    @Volatile
    private var writer: BufferedWriter? = null

    private val acceptor = thread(isDaemon = true, name = "fake-irc-accept") {
        while (!server.isClosed) {
            val socket = runCatching { server.accept() }.getOrNull() ?: break
            thread(isDaemon = true, name = "fake-irc-session") { runCatching { session(socket) } }
        }
    }

    private fun session(socket: Socket) {
        current = socket
        val out = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), charset))
        synchronized(writeLock) { writer = out }
        val reader = BufferedReader(InputStreamReader(socket.getInputStream(), charset))
        var nick: String? = null
        var user: String? = null
        var registered = false
        var counted = false
        try {
            while (true) {
                val line = reader.readLine() ?: break
                if (!counted) {
                    counted = true
                    connections.incrementAndGet()
                }
                received += line
                val msg = Parsed.parse(line)
                when (msg.command.uppercase()) {
                    "CAP" -> when (msg.params.firstOrNull()?.uppercase()) {
                        "LS" -> send(":$SERVER CAP * LS :")
                        "REQ" -> send(":$SERVER CAP * NAK :${msg.params.lastOrNull().orEmpty()}")
                        else -> Unit
                    }
                    "NICK" -> {
                        val newNick = msg.params.firstOrNull()
                        if (newNick != null) {
                            val oldNick = nick
                            nick = newNick
                            if (!registered && user != null) {
                                registered = true
                                finishRegistration(newNick)
                            } else if (registered && oldNick != null) {
                                send(":$oldNick!u@h NICK :$newNick")
                            }
                        }
                    }
                    "USER" -> {
                        user = msg.params.firstOrNull()
                        val n = nick
                        if (!registered && n != null && user != null) {
                            registered = true
                            finishRegistration(n)
                        }
                    }
                    "PING" -> send(":$SERVER PONG $SERVER :${msg.params.lastOrNull().orEmpty()}")
                    "JOIN" -> msg.params.firstOrNull()?.split(',')?.forEach { join(nick.orEmpty(), it) }
                    "PART" -> {
                        val channel = msg.params.firstOrNull().orEmpty()
                        val reason = msg.params.getOrNull(1)
                        send(":${nick.orEmpty()}!u@h PART $channel" + if (reason != null) " :$reason" else "")
                    }
                    "WHO" -> send(":$SERVER 315 ${nick.orEmpty()} ${msg.params.firstOrNull().orEmpty()} :End of /WHO list.")
                    "LIST" -> {
                        val n = nick.orEmpty()
                        send(
                            ":$SERVER 321 $n Channel :Users Name",
                            ":$SERVER 322 $n #general 42 :General talk",
                            ":$SERVER 322 $n #russian 17 :Русский чат",
                            ":$SERVER 323 $n :End of /LIST",
                        )
                    }
                    "MODE" -> {
                        val target = msg.params.firstOrNull().orEmpty()
                        if (target.startsWith("#") || target.startsWith("&")) {
                            send(":$SERVER 324 ${nick.orEmpty()} $target +nt")
                        }
                    }
                    "QUIT" -> break
                    else -> Unit
                }
            }
        } finally {
            synchronized(writeLock) {
                if (writer === out) {
                    writer = null
                    runCatching { out.close() }
                }
            }
            runCatching { socket.close() }
            if (current === socket) current = null
        }
    }

    private fun finishRegistration(nick: String) {
        if (silent) return
        val rejected = rejectNumeric
        if (rejected != null) {
            send(":$SERVER $rejected $nick :Bad credentials")
            runCatching { current?.close() }
            return
        }
        send(
            ":$SERVER 001 $nick :Welcome to the Test IRC Network $nick!u@h",
            ":$SERVER 002 $nick :Your host is $SERVER, running version fake-1.0",
            ":$SERVER 003 $nick :This server was created for scrIRC tests",
            ":$SERVER 004 $nick $SERVER fake-1.0 iow ov",
            ":$SERVER 005 $nick CHANTYPES=$chanTypes PREFIX=(ov)@+ NETWORK=TestNet CASEMAPPING=rfc1459 :are supported by this server",
            ":$SERVER 251 $nick :There are 3 users and 0 invisible on 1 servers",
            ":$SERVER 375 $nick :- $SERVER Message of the Day -",
            ":$SERVER 372 $nick :- scrIRC test server",
            ":$SERVER 376 $nick :End of /MOTD command.",
        )
    }

    private fun join(nick: String, channel: String) {
        if (channel in bannedChannels) {
            send(":$SERVER 474 $nick $channel :Cannot join channel (+b)")
            return
        }
        send(":$nick!u@h JOIN :$channel")
        send(":$SERVER 353 $nick = $channel :@op +voice $nick")
        send(":$SERVER 366 $nick $channel :End of /NAMES list.")
    }

    /** Sends raw line(s) to the currently connected client (CRLF appended). */
    fun send(vararg lines: String) {
        synchronized(writeLock) {
            val w = writer ?: return
            runCatching {
                for (line in lines) {
                    w.write(line)
                    w.write("\r\n")
                }
                w.flush()
            }
        }
    }

    /** Simulates a network drop: closes the active client socket. */
    fun dropClient() {
        val socket = current
        synchronized(writeLock) {
            runCatching { writer?.close() }
            writer = null
        }
        runCatching { socket?.close() }
    }

    override fun close() {
        dropClient()
        runCatching { server.close() }
        acceptor.join(1_000)
    }

    companion object {
        const val SERVER = "srv.test"
    }

    private data class Parsed(val command: String, val params: List<String>) {
        companion object {
            fun parse(line: String): Parsed {
                var rest = line
                if (rest.startsWith("@")) rest = rest.substringAfter(' ', "")
                if (rest.startsWith(":")) rest = rest.substringAfter(' ', "")
                val trailingIdx = rest.indexOf(" :")
                val trailing = if (trailingIdx >= 0) rest.substring(trailingIdx + 2) else null
                val head = if (trailingIdx >= 0) rest.substring(0, trailingIdx) else rest
                val parts = head.split(' ').filter { it.isNotEmpty() }
                val params = ArrayList<String>(parts.drop(1))
                if (trailing != null) params += trailing
                return Parsed(parts.firstOrNull().orEmpty(), params)
            }
        }
    }
}
