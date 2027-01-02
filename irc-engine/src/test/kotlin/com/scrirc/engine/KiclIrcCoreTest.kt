// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.engine

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets

class KiclIrcCoreTest {
    @Test
    fun fullSessionFlow(): Unit = runBlocking {
        FakeIrcServer(chanTypes = "&", bannedChannels = setOf("&запрещённый")).use { server ->
            val core = KiclIrcCore()
            val log = EventLog(this, core)
            try {
                val profile = ServerProfile(host = "127.0.0.1", nick = "me", realName = "Me")
                val result = core.connect(profile, Endpoint("127.0.0.1", server.port, tls = false))
                assertTrue("connect result: $result", result is ConnectResult.Started)

                val connected = withTimeout(10_000) {
                    core.state.first { it is ConnectionState.Connected }
                } as ConnectionState.Connected
                assertEquals("me", connected.nick)
                log.await("Registered") { it is IrcEvent.Registered }

                // A bare channel name is resolved through CHANTYPES=& from ISUPPORT 005.
                assertEquals("&комната", core.join("комната"))
                log.await("self join") { it is IrcEvent.Joined && it.channel == "&комната" && it.isMe && it.nick == "me" }

                val members = log.await("members snapshot") {
                    it is IrcEvent.MembersUpdated && it.channel == "&комната" && it.members.any { m -> m.nick == "op" }
                } as IrcEvent.MembersUpdated
                assertTrue(members.members.any { it.nick == "op" && it.modes == "@" })
                assertTrue(members.members.any { it.nick == "voice" && it.modes == "+" })
                assertTrue(members.members.any { it.nick == "me" && it.modes.isEmpty() })
                assertEquals(listOf("op", "voice", "me"), members.members.map { it.nick })

                // Outgoing messages are sanitised.
                assertTrue(core.say("&комната", "привет\nмир"))
                awaitReceived(server, "channel PRIVMSG") { it == "PRIVMSG &комната :привет мир" }
                assertTrue(core.say("alice", "hi there"))
                awaitReceived(server, "private PRIVMSG") { it == "PRIVMSG alice :hi there" }
                assertTrue(core.action("&комната", "машет"))
                awaitReceived(server, "CTCP ACTION") { it == "PRIVMSG &комната :\u0001ACTION машет\u0001" }

                // Long messages are split into multiple IRC lines within the 512-byte limit.
                val longText = "абвгд ".repeat(60).trim()
                val beforeLong = server.received.size
                assertTrue(core.say("&комната", longText))
                val expectedJoined = longText.replace(" ", "")
                var chunks: List<String> = emptyList()
                val deadline = System.currentTimeMillis() + 5_000
                while (System.currentTimeMillis() < deadline) {
                    chunks = server.received.drop(beforeLong).filter { it.startsWith("PRIVMSG &комната :") }
                    val joined = chunks.joinToString("") { it.removePrefix("PRIVMSG &комната :") }.replace(" ", "")
                    if (joined == expectedJoined) break
                    delay(25)
                }
                assertTrue("expected multiple chunks, got ${chunks.size}", chunks.size >= 2)
                for (chunk in chunks) {
                    assertTrue("chunk too big: ${chunk.toByteArray(Charsets.UTF_8).size + 2}", chunk.toByteArray(Charsets.UTF_8).size + 2 <= 512)
                }
                assertEquals(
                    expectedJoined,
                    chunks.joinToString("") { it.removePrefix("PRIVMSG &комната :") }.replace(" ", ""),
                )

                // Inbound events.
                server.send(":alice!a@h PRIVMSG &комната :hello all")
                val channelMsg = log.await("channel message") { it is IrcEvent.Message && !it.isPrivate } as IrcEvent.Message
                assertEquals("&комната", channelMsg.target)
                assertEquals("alice", channelMsg.sender)
                assertEquals("hello all", channelMsg.text)

                server.send(":bob!b@h PRIVMSG me :psst")
                val privateMsg = log.await("private message") { it is IrcEvent.Message && it.isPrivate } as IrcEvent.Message
                assertEquals("bob", privateMsg.target)
                assertEquals("bob", privateMsg.sender)
                assertEquals("psst", privateMsg.text)

                server.send(":alice!a@h PRIVMSG &комната :\u0001ACTION wave\u0001")
                val actionMsg = log.await("inbound action") { it is IrcEvent.Message && it.isAction } as IrcEvent.Message
                assertEquals("wave", actionMsg.text)
                assertEquals("alice", actionMsg.sender)

                server.send(":srv.test NOTICE me :*** Looking up your hostname")
                val notice = log.await("server notice") { it is IrcEvent.Notice && it.isServer } as IrcEvent.Notice
                assertEquals("*** Looking up your hostname", notice.text)

                server.send(":srv.test 401 me ghost :No such nick/channel")
                val error = log.await("401 ServerError") { it is IrcEvent.ServerError && it.numeric == 401 } as IrcEvent.ServerError
                assertEquals("No such nick/channel", error.message)
                assertEquals("ghost", error.target)

                // Join failure surfaces as a domain event.
                assertEquals("&запрещённый", core.join("запрещённый"))
                val joinFailed = log.await("JoinFailed") { it is IrcEvent.JoinFailed } as IrcEvent.JoinFailed
                assertEquals("&запрещённый", joinFailed.channel)
                assertEquals("Cannot join channel (+b)", joinFailed.reason)

                // '#' is not an allowed channel prefix on this server (CHANTYPES=&).
                assertNull(core.join("#комната"))

                server.send(":alice!a@h TOPIC &комната :new topic")
                val topic = log.await("topic") { it is IrcEvent.TopicChanged } as IrcEvent.TopicChanged
                assertEquals("&комната", topic.channel)
                assertEquals("new topic", topic.topic)

                // Nick in use: KICL fires NickRejectedEvent, engine maps it; no duplicate ServerError.
                server.send(":srv.test 433 * taken :Nickname is already in use")
                val rejected = log.await("NickRejected") { it is IrcEvent.NickRejected } as IrcEvent.NickRejected
                assertEquals("me", rejected.attemptedNick)
                assertEquals("me`", rejected.newNick)
                val nickChanged = log.await("self NickChanged") { it is IrcEvent.NickChanged && it.isMe } as IrcEvent.NickChanged
                assertEquals("me`", nickChanged.newNick)

                server.send(":srv.test 404 me &комната :Cannot send to channel")
                val error404 = log.await("404 ServerError") { it is IrcEvent.ServerError && it.numeric == 404 } as IrcEvent.ServerError
                assertEquals("&комната", error404.target)

                // Sending to a nick target after our nick changed still works.
                assertTrue(core.say("alice", "still here"))
                awaitReceived(server, "private PRIVMSG after nick change") { it == "PRIVMSG alice :still here" }

                // Outgoing PART and the self Parted event (KICL fires a subclass here).
                assertTrue(core.leave("комната", "bye"))
                awaitReceived(server, "PART") { it == "PART &комната :bye" }
                log.await("self part") { it is IrcEvent.Parted && it.isMe && it.channel == "&комната" && it.reason == "bye" }
                assertFalse(core.leave("комната"))

                // Invalid outgoing input.
                assertFalse(core.say("&комната", " \n\t "))
                assertFalse(core.say("bad nick", "x"))
            } finally {
                core.disconnect()
                log.cancel()
            }
            assertEquals(ConnectionState.Disconnected, core.state.value)
            awaitReceived(server, "QUIT") { it.startsWith("QUIT") }
        }
    }

    @Test
    fun transcodesLegacyCharsetInBothDirectionsAndSurvivesReconnect(): Unit = runBlocking {
        val cp1251 = Charset.forName("windows-1251")
        FakeIrcServer(charset = cp1251).use { server ->
            val core = KiclIrcCore()
            val log = EventLog(this, core)
            try {
                val result = core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me", charset = cp1251),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                assertTrue("connect result: $result", result is ConnectResult.Started)
                withTimeout(10_000) { core.state.first { it is ConnectionState.Connected } }
                log.await("Registered") { it is IrcEvent.Registered }

                assertEquals("#room", core.join("room"))
                log.await("self join") { it is IrcEvent.Joined && it.channel == "#room" && it.isMe }

                // Inbound legacy bytes (CP1251) reach the app as proper Unicode.
                server.send(":alice!a@h PRIVMSG #room :Привет, мир!")
                val message = log.await("legacy channel message") {
                    it is IrcEvent.Message && !it.isPrivate && it.sender == "alice"
                } as IrcEvent.Message
                assertEquals("Привет, мир!", message.text)

                // Outbound Unicode is encoded into the server charset on the wire.
                assertTrue(core.say("#room", "Как дела?"))
                awaitReceived(server, "legacy outgoing PRIVMSG") { it == "PRIVMSG #room :Как дела?" }

                // Characters missing from CP1251 are replaced, not a reason to drop the line.
                assertTrue(core.say("#room", "ok ✨"))
                awaitReceived(server, "unmappable char fallback") { it == "PRIVMSG #room :ok ?" }

                // The loopback relay must accept a fresh connection after a drop.
                server.dropClient()
                log.await("lost connection", timeoutMs = 5_000) { it is IrcEvent.ConnectionLost && it.willReconnect }
                log.await("second Registered", occurrence = 2, timeoutMs = 15_000) { it is IrcEvent.Registered }
                log.await("second join", occurrence = 2, timeoutMs = 10_000) {
                    it is IrcEvent.Joined && it.channel == "#room" && it.isMe
                }
                server.send(":alice!a@h PRIVMSG #room :после реконнекта")
                val afterReconnect = log.await("legacy message after reconnect", occurrence = 2) {
                    it is IrcEvent.Message && !it.isPrivate && it.sender == "alice"
                } as IrcEvent.Message
                assertEquals("после реконнекта", afterReconnect.text)
            } finally {
                core.disconnect()
                log.cancel()
            }
        }
    }

    @Test
    fun listsChannelsFromServer(): Unit = runBlocking {
        FakeIrcServer().use { server ->
            val core = KiclIrcCore()
            try {
                core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me"),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                withTimeout(10_000) { core.state.first { it is ConnectionState.Connected } }
                val channels = core.listChannels() ?: error("expected channel list")
                assertEquals(
                    listOf(
                        ChannelListing("#general", 42, "General talk"),
                        ChannelListing("#russian", 17, "Русский чат"),
                    ),
                    channels,
                )
                assertNull("not connected -> null", KiclIrcCore().listChannels())
            } finally {
                core.disconnect()
            }
        }
    }

    @Test
    fun autoEncodingDetectsRussianLegacyCharsetWithoutExplicitSetting(): Unit = runBlocking {
        val cp1251 = Charset.forName("windows-1251")
        FakeIrcServer(charset = cp1251).use { server ->
            val core = KiclIrcCore()
            val log = EventLog(this, core)
            try {
                // No charset given: autoEncoding must discover CP1251 from the traffic.
                val result = core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me", autoEncoding = true),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                assertTrue("connect result: $result", result is ConnectResult.Started)
                withTimeout(10_000) { core.state.first { it is ConnectionState.Connected } }
                log.await("Registered") { it is IrcEvent.Registered }

                server.send(":alice!a@h PRIVMSG me :Привет, как дела?")
                val message = log.await("auto-detected message") {
                    it is IrcEvent.Message && it.sender == "alice"
                } as IrcEvent.Message
                assertEquals("Привет, как дела?", message.text)

                assertTrue(core.say("alice", "Всё хорошо, спасибо!"))
                awaitReceived(server, "outgoing in detected CP1251") {
                    it == "PRIVMSG alice :Всё хорошо, спасибо!"
                }
            } finally {
                core.disconnect()
                log.cancel()
            }
        }
    }

    @Test
    fun russianEncodingDetectorRecognisesAllSupportedEncodings() {
        val sample = "Привет, как дела? Что нового?"
        val cp1251 = Charset.forName("windows-1251")
        val koi8r = Charset.forName("KOI8-R")
        val cp866 = Charset.forName("IBM866")

        assertEquals(sample, RussianEncodingDetector.detect(sample.toByteArray(Charsets.UTF_8)).text)
        for (charset in listOf(cp1251, koi8r, cp866)) {
            val detected = RussianEncodingDetector.detect(sample.toByteArray(charset))
            assertEquals("wrong decode for $charset", sample, detected.text)
            assertEquals(charset, detected.charset)
        }
        // ASCII-only commands stay UTF-8.
        val ascii = "PRIVMSG #room :hello".toByteArray(Charsets.UTF_8)
        assertEquals(StandardCharsets.UTF_8, RussianEncodingDetector.detect(ascii).charset)
    }

    @Test
    fun encodingDetectorIsStickyForShortAndAsciiLines() {
        val cp1251 = Charset.forName("windows-1251")
        val koi8r = Charset.forName("KOI8-R")

        // Short CP1251 "чзх" must not flip to KOI8-R "ВГУ" when the wire is CP1251.
        val short = RussianEncodingDetector.detect("чзх".toByteArray(cp1251), cp1251)
        assertEquals("чзх", short.text)
        assertEquals(cp1251, short.charset)

        // ASCII server lines keep the current charset.
        val ascii = RussianEncodingDetector.detect("PING :irc.386.su".toByteArray(StandardCharsets.US_ASCII), cp1251)
        assertEquals(cp1251, ascii.charset)

        // A confident long legacy line still switches when the fallback is wrong.
        val koi = RussianEncodingDetector.detect("Привет, как дела? Что нового?".toByteArray(koi8r), cp1251)
        assertEquals("Привет, как дела? Что нового?", koi.text)
        assertEquals(koi8r, koi.charset)

        // Valid non-ASCII UTF-8 is always confident.
        val utf = RussianEncodingDetector.detect("Привет, как дела? Что нового?".toByteArray(StandardCharsets.UTF_8), cp1251)
        assertEquals(StandardCharsets.UTF_8, utf.charset)
    }

    @Test
    fun autoEncodingKeepsConfiguredCharsetOnShortAndAsciiLines(): Unit = runBlocking {
        val cp1251 = Charset.forName("windows-1251")
        FakeIrcServer(charset = cp1251).use { server ->
            val core = KiclIrcCore()
            val log = EventLog(this, core)
            try {
                val result = core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me", charset = cp1251, autoEncoding = true),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                assertTrue("connect result: $result", result is ConnectResult.Started)
                withTimeout(10_000) { core.state.first { it is ConnectionState.Connected } }
                log.await("Registered") { it is IrcEvent.Registered }

                server.send(":alice!a@h PRIVMSG me :чзх")
                val short = log.await("short message") { it is IrcEvent.Message && it.sender == "alice" } as IrcEvent.Message
                assertEquals("чзх", short.text)

                // Even after ASCII server chatter the outgoing encoding must remain CP1251.
                server.send(":srv.test NOTICE me :*** Looking up your hostname")
                log.await("server notice") { it is IrcEvent.Notice && it.isServer }
                assertTrue(core.say("alice", "Привет"))
                awaitReceived(server, "outgoing after short/ascii stays CP1251") { it == "PRIVMSG alice :Привет" }
            } finally {
                core.disconnect()
                log.cancel()
            }
        }
    }

    @Test
    fun registrationWatchdogDropsStuckConnectionAndRedials(): Unit = runBlocking {
        FakeIrcServer().use { server ->
            server.silent = true
            val core = KiclIrcCore(dialTimeoutMs = 5_000, registrationTimeoutMs = 700)
            val log = EventLog(this, core)
            try {
                val result = core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me"),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                assertTrue("connect result: $result", result is ConnectResult.Started)
                withTimeout(5_000) { core.state.first { it is ConnectionState.Connecting } }

                val lost = log.await("watchdog ConnectionLost", timeoutMs = 5_000) {
                    it is IrcEvent.ConnectionLost && it.willReconnect
                } as IrcEvent.ConnectionLost
                assertTrue("reason: ${lost.reason}", lost.reason.contains("timeout"))

                // The server starts answering; the fresh redial must register.
                server.silent = false
                log.await("Registered after redial", timeoutMs = 15_000) { it is IrcEvent.Registered }
                assertTrue("expected a redialed connection", server.connections.get() >= 2)
            } finally {
                core.disconnect()
                log.cancel()
            }
        }
    }

    @Test
    fun reconnectsAndRejoinsDesiredChannels(): Unit = runBlocking {
        FakeIrcServer(chanTypes = "#&").use { server ->
            val core = KiclIrcCore()
            val log = EventLog(this, core)
            try {
                val result = core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me"),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                assertTrue(result is ConnectResult.Started)
                withTimeout(10_000) { core.state.first { it is ConnectionState.Connected } }
                assertEquals("#room", core.join("room"))
                log.await("first join") { it is IrcEvent.Joined && it.channel == "#room" && it.isMe }
                log.await("first Registered") { it is IrcEvent.Registered }

                server.dropClient()
                log.await("lost connection", timeoutMs = 5_000) { it is IrcEvent.ConnectionLost && it.willReconnect }

                // Automatic reconnect after the 2s first-attempt backoff, then re-registration and re-join.
                log.await("second Registered", occurrence = 2, timeoutMs = 15_000) { it is IrcEvent.Registered }
                log.await("second join", occurrence = 2, timeoutMs = 10_000) {
                    it is IrcEvent.Joined && it.channel == "#room" && it.isMe
                }
                val connected = withTimeout(5_000) { core.state.first { it is ConnectionState.Connected } } as ConnectionState.Connected
                assertEquals("me", connected.nick)
                assertTrue("expected a second TCP connection", server.connections.get() >= 2)

                assertTrue(core.say("#room", "after reconnect"))
                awaitReceived(server, "PRIVMSG after reconnect") { it == "PRIVMSG #room :after reconnect" }
            } finally {
                core.disconnect()
                log.cancel()
            }
        }
    }

    @Test
    fun disconnectWhileReconnectingCancelsThePendingRetry() = runBlocking {
        FakeIrcServer().use { server ->
            val core = KiclIrcCore()
            val log = EventLog(this, core)
            try {
                core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me"),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                withTimeout(10_000) { core.state.first { it is ConnectionState.Connected } }

                server.dropClient()
                log.await("lost connection", timeoutMs = 5_000) { it is IrcEvent.ConnectionLost && it.willReconnect }

                core.disconnect()
                assertEquals(ConnectionState.Disconnected, core.state.value)
                // First retry would have fired after 2s; it must not happen.
                delay(3_000)
                assertEquals(1, server.connections.get())
                assertEquals(ConnectionState.Disconnected, core.state.value)
            } finally {
                log.cancel()
            }
        }
    }

    @Test
    fun fatalRegistrationErrorStopsAutoReconnect() = runBlocking {
        FakeIrcServer(rejectNumeric = 464).use { server ->
            val core = KiclIrcCore()
            val log = EventLog(this, core)
            try {
                val result = core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me", password = "wrong"),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                assertTrue(result is ConnectResult.Started)

                val error = log.await("464 ServerError") {
                    it is IrcEvent.ServerError && it.numeric == 464
                } as IrcEvent.ServerError
                assertEquals("Bad credentials", error.message)
                log.await("terminal ConnectionLost") { it is IrcEvent.ConnectionLost && !it.willReconnect }
                assertTrue(core.state.value is ConnectionState.Failed)

                delay(2_600)
                assertEquals(1, server.connections.get())
                assertTrue(core.state.value is ConnectionState.Failed)
            } finally {
                core.disconnect()
                log.cancel()
            }
        }
    }

    @Test
    fun probeFailureAsksForManualEndpoint() = runBlocking {
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        val core = KiclIrcCore()
        val result = core.connect(
            ServerProfile(host = "127.0.0.1", nick = "me"),
            Endpoint("127.0.0.1", port, tls = false),
        )
        val manual = result as? ConnectResult.NeedsManualEndpoint ?: error("expected NeedsManualEndpoint, got $result")
        assertEquals(1, manual.attempts.size)
        assertEquals(Endpoint("127.0.0.1", port, tls = false), manual.attempts[0].endpoint)
        assertEquals(ProbeProblem.CONNECTION_REFUSED, manual.attempts[0].problem)

        val state = core.state.value as? ConnectionState.Failed ?: error("expected Failed, got ${core.state.value}")
        assertTrue(state.needsEndpoint)
        assertEquals(manual.attempts, state.attempts)
    }

    @Test
    fun reconnectsAfterRepeatedDropsWithFreshClientEachTime(): Unit = runBlocking {
        FakeIrcServer().use { server ->
            val core = KiclIrcCore()
            val log = EventLog(this, core)
            try {
                val result = core.connect(
                    ServerProfile(host = "127.0.0.1", nick = "me"),
                    Endpoint("127.0.0.1", server.port, tls = false),
                )
                assertTrue("connect result: $result", result is ConnectResult.Started)
                withTimeout(10_000) { core.state.first { it is ConnectionState.Connected } }
                log.await("first Registered") { it is IrcEvent.Registered }
                assertEquals("#room", core.join("room"))
                log.await("first join") { it is IrcEvent.Joined && it.channel == "#room" && it.isMe }

                // First drop: reconnect after the 2 s backoff.
                server.dropClient()
                log.await("first loss") { it is IrcEvent.ConnectionLost && it.willReconnect }
                log.await("second Registered", occurrence = 2, timeoutMs = 15_000) { it is IrcEvent.Registered }
                log.await("second join", occurrence = 2, timeoutMs = 10_000) {
                    it is IrcEvent.Joined && it.channel == "#room" && it.isMe
                }
                assertEquals(2, server.connections.get())

                // Second consecutive drop: the retry budget resets on registration and a
                // fresh client is dialed again (4 s backoff).
                server.dropClient()
                log.await("second loss", occurrence = 2, timeoutMs = 5_000) {
                    it is IrcEvent.ConnectionLost && it.willReconnect
                }
                log.await("third Registered", occurrence = 3, timeoutMs = 20_000) { it is IrcEvent.Registered }
                log.await("third join", occurrence = 3, timeoutMs = 10_000) {
                    it is IrcEvent.Joined && it.channel == "#room" && it.isMe
                }
                assertEquals(3, server.connections.get())
            } finally {
                core.disconnect()
                log.cancel()
            }
        }
    }

    @Test
    fun rejectsInvalidProfile() = runBlocking {
        val core = KiclIrcCore()
        val blankHost = core.connect(ServerProfile(host = "   ", nick = "me"))
        assertTrue(blankHost is ConnectResult.Failed)
        assertTrue(core.state.value is ConnectionState.Failed)

        val badNick = core.connect(ServerProfile(host = "127.0.0.1", nick = "bad nick"))
        assertTrue(badNick is ConnectResult.Failed)
    }
}

private suspend fun awaitReceived(
    server: FakeIrcServer,
    description: String,
    timeoutMs: Long = 5_000,
    predicate: (String) -> Boolean,
): String {
    val deadline = System.currentTimeMillis() + timeoutMs
    while (System.currentTimeMillis() < deadline) {
        server.received.firstOrNull(predicate)?.let { return it }
        delay(25)
    }
    throw AssertionError("Timed out waiting for server line: $description; received=${server.received}")
}

/** Collects engine events once and lets tests await specific ones by occurrence. */
private class EventLog(scope: CoroutineScope, core: IrcCore) {
    private val mutex = Mutex()
    private val events = ArrayList<IrcEvent>()
    private val signal = Channel<Unit>(Channel.CONFLATED)
    private val job = scope.launch {
        core.events.collect {
            mutex.withLock { events += it }
            signal.trySend(Unit)
        }
    }

    suspend fun await(
        description: String,
        occurrence: Int = 1,
        timeoutMs: Long = 10_000,
        predicate: (IrcEvent) -> Boolean,
    ): IrcEvent {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            val snapshot = mutex.withLock { events.toList() }
            val matches = snapshot.filter(predicate)
            if (matches.size >= occurrence) return matches[occurrence - 1]
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) {
                throw AssertionError("Timed out waiting for $description (#$occurrence); events=$snapshot")
            }
            withTimeoutOrNull(minOf(remaining, 200)) { signal.receive() }
        }
    }

    fun cancel() {
        job.cancel()
    }
}
