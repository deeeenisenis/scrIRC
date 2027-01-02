// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * KiclIrcCore.kt — основная реализация [IrcCore] поверх KICL 9.0.0.
 *
 * Роль в движке: связывает высокоуровневый фасад [IrcCore] с библиотекой KICL.
 * Отвечает за: автоподбор эндпоинта (6697/TLS -> 6667/plain), обёртку KICL-
 * событий в доменные [IrcEvent], учёт желаемых каналов и их повторный JOIN
 * после каждого подключения, watchdog рукопожатия (KICL не имеет таймаута
 * connect/registration), собственный reconnect с экспоненциальным backoff и
 * остановку на фатальных ошибках (464/465/466, исчерпание попыток).
 *
 * Ключевые символы: [KiclIrcCore] (реализация [IrcCore]), [KiclEventAdapter]
 * (MBassador-слушатель KICL-событий), внутренние обработчики on*.
 */
package com.scrirc.engine

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel as EventChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.engio.mbassy.listener.Handler
import org.kitteh.irc.client.library.Client
import org.kitteh.irc.client.library.element.Channel
import org.kitteh.irc.client.library.element.MessageTag
import org.kitteh.irc.client.library.element.ServerMessage
import org.kitteh.irc.client.library.element.mode.ChannelUserMode
import org.kitteh.irc.client.library.element.mode.ModeStatus
import org.kitteh.irc.client.library.event.channel.ChannelCtcpEvent
import org.kitteh.irc.client.library.event.channel.ChannelInviteEvent
import org.kitteh.irc.client.library.event.channel.ChannelJoinEvent
import org.kitteh.irc.client.library.event.channel.ChannelKickEvent
import org.kitteh.irc.client.library.event.channel.ChannelMessageEvent
import org.kitteh.irc.client.library.event.channel.ChannelModeEvent
import org.kitteh.irc.client.library.event.channel.ChannelNamesUpdatedEvent
import org.kitteh.irc.client.library.event.channel.ChannelNoticeEvent
import org.kitteh.irc.client.library.event.channel.ChannelPartEvent
import org.kitteh.irc.client.library.event.channel.ChannelTopicEvent
import org.kitteh.irc.client.library.event.channel.ChannelUsersUpdatedEvent
import org.kitteh.irc.client.library.event.client.ClientNegotiationCompleteEvent
import org.kitteh.irc.client.library.event.client.ClientReceiveNumericEvent
import org.kitteh.irc.client.library.event.client.FailEvent
import org.kitteh.irc.client.library.event.client.NickRejectedEvent
import org.kitteh.irc.client.library.event.client.StandardReplyEvent
import org.kitteh.irc.client.library.event.client.WarnEvent
import org.kitteh.irc.client.library.event.connection.ClientConnectionClosedEvent
import org.kitteh.irc.client.library.event.connection.ClientConnectionEndedEvent
import org.kitteh.irc.client.library.event.connection.ClientConnectionEstablishedEvent
import org.kitteh.irc.client.library.event.connection.ClientConnectionFailedEvent
import org.kitteh.irc.client.library.event.helper.ServerMessageEvent
import org.kitteh.irc.client.library.event.user.PrivateCtcpQueryEvent
import org.kitteh.irc.client.library.event.user.PrivateMessageEvent
import org.kitteh.irc.client.library.event.user.PrivateNoticeEvent
import org.kitteh.irc.client.library.event.user.ServerNoticeEvent
import org.kitteh.irc.client.library.event.user.UserNickChangeEvent
import org.kitteh.irc.client.library.event.user.UserQuitEvent
import java.io.Closeable
import java.nio.charset.StandardCharsets
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * [IrcCore] implementation backed by KICL 9.0.0.
 *
 * Responsibilities layered on top of KICL:
 *  - endpoint discovery (6697/TLS -> 6667) before handing the address to KICL;
 *  - domain events instead of KICL events;
 *  - channel bookkeeping: bare names resolved via CHANTYPES from ISUPPORT,
 *    re-joining desired channels after every (re)connect, since KICL does not
 *    do that by itself;
 *  - bounded exponential backoff for automatic reconnects, stopped on fatal
 *    registration errors (bad password / banned) and on [disconnect].
 *
 * Русское описание реализации: один экземпляр [KiclIrcCore] — одна сессия
 * одного сервера. На каждую попытку переподключения (обычный обрыв или
 * «зависшее» рукопожатие) создаётся новый KICL-клиент с backoff
 * (2 с * 2^(attempt-1), максимум 5 минут, не более 12 попыток): так клиент
 * не зависит от возможности KICL переиспользовать объект после обрыва.
 * Для учёта «поколений» используются [generation] и [lossHandledGeneration],
 * чтобы устаревшие таймеры/события не влияли на новое соединение.
 *
 * @param dialTimeoutMs таймаут TCP/TLS-подключения (по умолчанию 15 с).
 * @param registrationTimeoutMs таймаут регистрации после установки TCP (20 с).
 */
class KiclIrcCore(
    private val dialTimeoutMs: Long = DEFAULT_DIAL_TIMEOUT_MS,
    private val registrationTimeoutMs: Long = DEFAULT_REGISTRATION_TIMEOUT_MS,
) : IrcCore {
    // Публичное состояние подключения (StateFlow); наружу отдаётся read-only.
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    override val state: StateFlow<ConnectionState> = _state.asStateFlow()

    // Неограниченный канал событий: движок никогда не блокируется на emit,
    // даже если UI временно не собирает поток (события накапливаются в буфере).
    private val eventChannel = EventChannel<IrcEvent>(EventChannel.UNLIMITED)
    override val events: Flow<IrcEvent> = eventChannel.receiveAsFlow()

    // Сериализует connect/disconnect (не допускает одновременных смен клиента).
    private val connectMutex = Mutex()
    private val stateLock = Any()        // guards desiredChannels + activeJoins
    private val registrationLock = Any() // guards negotiation flags

    /** channel key (lowercase) -> canonical channel name the user wants to be in. */
    // Ключ — имя канала в нижнем регистре (IRC-имена каналов регистронезависимы);
    // значение — каноническое имя с префиксом, которое показываем и отправляем.
    // LinkedHashMap сохраняет порядок добавления для повторного JOIN.
    private val desiredChannels = LinkedHashMap<String, String>()

    /** channels for which JOIN was sent on the current connection (lowercase keys). */
    // Множество каналов, по которым JOIN уже отправлен в текущем соединении;
    // очищается при установке нового соединения и защищает от дублей JOIN.
    private val activeJoins = HashSet<String>()

    /** Channels we just left on this connection; avoids consulting KICL's stale channel cache. */
    private val partedChannels = HashSet<String>()

    // Текущее «поколение» клиента/прокси/профиля/эндпоинта. Все поля volatile,
    // т.к. читаются из потоков KICL/планировщика/coroutines без общего lock.
    @Volatile private var currentClient: Client? = null
    @Volatile private var currentProxy: Closeable? = null
    @Volatile private var currentProfile: ServerProfile? = null
    @Volatile private var currentEndpoint: Endpoint? = null
    // Флаг, что окончательный обрыв уже доложен событием ConnectionLost(false)
    // (защита от повторной эмиссии при гонках watchdog/события).
    @Volatile private var terminalLossReported = false
    // Разрешено ли автопереподключение (сбрасывается при фатальной ошибке
    // регистрации или явном disconnect()).
    @Volatile private var reconnectAllowed = true
    // Счётчик последовательных попыток автопереподключения (для backoff и лимита).
    private val reconnectAttempt = AtomicInteger(0)

    /** Pending /LIST request: the numeric handler accumulates 322 rows until 323. */
    // Состояние активного запроса LIST: единый CompletableDeferred на запрос,
    // буфер строк 322 и lock, т.к. числовые события приходят из потока KICL.
    private val listLock = Any()
    private var pendingChannelList: CompletableDeferred<List<ChannelListing>>? = null
    private val pendingChannels = ArrayList<ChannelListing>()

    /** Our own reconnect timer (KICL's built-in reconnect cannot be cancelled, so it is disabled). */
    // Собственный одноthreadовый демон-планировщик для таймеров reconnect и
    // watchdog. Встроенный реконнект KICL не отменяемый, поэтому вместо него
    // используется этот планировщик (и event.setAttemptReconnect(false)).
    private val scheduler = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "scrirc-reconnect").apply { isDaemon = true }
    }

    // Запланированная задача переподключения (можно отменить при disconnect/новом connect).
    @Volatile private var pendingReconnect: ScheduledFuture<*>? = null

    /** Fires when TCP/TLS or registration does not finish in time (KICL itself has no timeout). */
    // Watchdog рукопожатия: сначала на dialTimeoutMs (TCP/TLS), после установки
    // соединения перевзводится на registrationTimeoutMs (ожидание 004+MOTD).
    @Volatile private var handshakeWatchdog: ScheduledFuture<*>? = null

    /** Bumped for every dial/established/loss so stale timers and events are ignored. */
    // Номер поколения увеличивается при каждом старте диала, установке
    // соединения, обрыве и остановке клиента. Таймеры/события сверяют свой gen
    // с текущим, чтобы запоздавшие срабатывания не портили новое соединение.
    private val generation = AtomicInteger(0)

    /** The last generation whose connection loss was already processed (dedupes event + watchdog). */
    // Поколение, для которого потеря соединения уже обработана (событием или
    // watchdog): гарантирует однократную обработку и не даёт двойного backoff.
    @Volatile private var lossHandledGeneration = -1

    /** Last exception reported by KICL's transport (shown when the handshake times out). */
    // Последняя ошибка транспорта из KICL listeners.exception; подставляется
    // в текст таймаута watchdog, если она есть.
    @Volatile private var lastTransportError: String? = null

    // Флаги завершения регистрации (под registrationLock): 004 (negotiation
    // complete), конец MOTD (376/422) и признак, что Registered уже отправлен.
    @Volatile private var negotiationComplete = false
    @Volatile private var motdFinished = false
    @Volatile private var registeredForConnection = false

    // ---------------------------------------------------------------- commands

    /**
     * Подключается к серверу: сбрасывает прежний клиент, пробует эндпоинты,
     * при необходимости поднимает CharsetProxy и создаёт KICL-клиент.
     * Счётчик попыток reconnect сбрасывается (это явный connect пользователя).
     */
    override suspend fun connect(profile: ServerProfile, endpoint: Endpoint?): ConnectResult =
        connectInternal(profile, endpoint, preserveAttempts = false)

    private suspend fun connectInternal(
        profile: ServerProfile,
        endpoint: Endpoint?,
        preserveAttempts: Boolean,
    ): ConnectResult = connectMutex.withLock {
        connectInternalLocked(profile, endpoint, preserveAttempts, skipProbe = false)
    }

    /**
     * Body of a connect attempt; the caller must hold [connectMutex].
     *
     * [skipProbe] is used by automatic reconnects: the previous endpoint is
     * already known, so dial it directly and let KICL's connection events
     * drive the retry/backoff loop instead of re-running endpoint probing.
     */
    private suspend fun connectInternalLocked(
        profile: ServerProfile,
        endpoint: Endpoint?,
        preserveAttempts: Boolean,
        skipProbe: Boolean,
    ): ConnectResult {
        val host = normalizeHost(profile.host)
            ?: return fail("empty host")
        val nick = IrcNames.sanitizeNick(profile.nick)
            ?: return fail("invalid nick")
        val clean = profile.copy(
            host = host,
            nick = nick,
            userName = profile.userName.trim().ifEmpty { nick },
            realName = profile.realName.trim().ifEmpty { nick },
        )

        stopCurrentClient()
        _state.value = ConnectionState.Probing(host)

        val attempts = mutableListOf<ProbeAttempt>()
        var chosen: Endpoint? = null
        if (skipProbe && endpoint != null) {
            chosen = endpoint
        } else {
            for (candidate in EndpointProbe.candidates(host, endpoint)) {
                val failure = withContext(Dispatchers.IO) { EndpointProbe.probe(candidate) }
                if (failure == null) {
                    chosen = candidate
                    break
                }
                attempts += failure
            }
        }
        if (chosen == null) {
            if (endpoint?.webSocketUrl != null) {
                return fail(attempts.lastOrNull()?.detail ?: "WebSocket endpoint is unavailable")
            }
            _state.value = ConnectionState.Failed(attempts = attempts, detail = null, needsEndpoint = true)
            return ConnectResult.NeedsManualEndpoint(attempts)
        }

        val target = chosen
        // KICL's Netty pipeline always speaks UTF-8. For any other wire charset,
        // put a small loopback transcoding relay between KICL and the real server.
        val proxy: Closeable?
        val clientHost: String
        val clientPort: Int
        val clientSecurity: Client.Builder.Server.SecurityType
        if (target.webSocketUrl != null) {
            val webSocketProxy = try {
                // WebSocket text messages are UTF-8 by definition; legacy wire
                // encodings and per-line autodetection only apply to raw TCP.
                IrcWebSocketProxy(target, StandardCharsets.UTF_8, autoDetect = false)
            } catch (e: Exception) {
                return fail(describe(e) ?: "WebSocket relay failed")
            }
            proxy = webSocketProxy
            clientHost = "127.0.0.1"
            clientPort = webSocketProxy.localPort
            clientSecurity = Client.Builder.Server.SecurityType.INSECURE
        } else if (clean.autoEncoding || clean.charset != StandardCharsets.UTF_8) {
            proxy = try {
                CharsetProxy(target, clean.charset, autoDetect = clean.autoEncoding)
            } catch (e: Exception) {
                return fail(describe(e) ?: "charset relay failed")
            }
            clientHost = "127.0.0.1"
            clientPort = proxy.localPort
            clientSecurity = Client.Builder.Server.SecurityType.INSECURE
        } else {
            proxy = null
            clientHost = target.host
            clientPort = target.port
            clientSecurity = if (target.tls) {
                Client.Builder.Server.SecurityType.SECURE
            } else {
                Client.Builder.Server.SecurityType.INSECURE
            }
        }

        val client: Client = try {
            withContext(Dispatchers.IO) {
                val builder = Client.builder()
                    .name("scrIRC")
                    .nick(clean.nick)
                    .user(clean.userName)
                    .realName(clean.realName)
                val server = builder.server().host(clientHost).port(clientPort, clientSecurity)
                if (!clean.password.isNullOrEmpty()) server.password(clean.password)
                server.then()
                    .listeners()
                    .exception { error -> onTransportException(error) }
                    .then()
                    .build()
            }
        } catch (e: Exception) {
            proxy?.close()
            return fail(describe(e) ?: "client creation failed")
        }

        reconnectAllowed = true
        terminalLossReported = false
        if (!preserveAttempts) reconnectAttempt.set(0)
        lastTransportError = null
        synchronized(registrationLock) {
            negotiationComplete = false
            motdFinished = false
            registeredForConnection = false
        }
        synchronized(stateLock) {
            activeJoins.clear()
            partedChannels.clear()
        }

        currentProfile = clean
        currentClient = client
        currentProxy = proxy
        currentEndpoint = target
        client.eventManager.registerEventListener(KiclEventAdapter(this, client))
        _state.value = ConnectionState.Connecting(target)

        // Arm before connect(): a stuck TCP/TLS dial never fires a KICL event.
        val gen = generation.incrementAndGet()
        armWatchdog(client, gen, dialTimeoutMs)
        val startError = withContext(Dispatchers.IO) { runCatching { client.connect() }.exceptionOrNull() }
        if (startError != null) {
            cancelWatchdog()
            if (currentClient === client) {
                currentClient = null
                currentEndpoint = null
                currentProxy = null
            }
            proxy?.close()
            return fail(describe(startError) ?: "connect failed")
        }
        return ConnectResult.Started(target)
    }

    private fun fail(detail: String): ConnectResult {
        _state.value = ConnectionState.Failed(detail = detail, needsEndpoint = false)
        return ConnectResult.Failed(detail)
    }

    override suspend fun join(where: String): String? {
        val owner = currentClient
        val prefixes = owner?.let { serverPrefixes(it) } ?: IrcNames.DEFAULT_CHANNEL_PREFIXES
        val resolved = IrcNames.resolveChannel(where, prefixes) { candidate ->
            if (owner != null) {
                runCatching { owner.serverInfo.isValidChannel(candidate) }.getOrElse { basicChannelCheck(candidate) }
            } else {
                basicChannelCheck(candidate)
            }
        } ?: return null

        val key = resolved.lowercase()
        val canonical = synchronized(stateLock) {
            partedChannels.remove(key)
            desiredChannels.getOrPut(key) { resolved }
        }
        if (owner != null && _state.value is ConnectionState.Connected) sendJoin(owner, canonical)
        return canonical
    }

    override suspend fun leave(where: String, reason: String?): Boolean {
        val owner = currentClient
        val trimmed = where.trim()
        if (trimmed.isEmpty()) return false
        val prefixes = owner?.let { serverPrefixes(it) } ?: IrcNames.DEFAULT_CHANNEL_PREFIXES
        val candidates = buildList {
            add(trimmed)
            if (!IrcNames.looksLikeChannel(trimmed, prefixes)) {
                prefixes.forEach { add("$it$trimmed") }
                IrcNames.DEFAULT_CHANNEL_PREFIXES.forEach { add("$it$trimmed") }
            }
        }

        var canonical: String? = null
        var wasActive = false
        synchronized(stateLock) {
            val match = candidates.firstOrNull { desiredChannels.containsKey(it.lowercase()) }
            if (match != null) {
                val key = match.lowercase()
                canonical = desiredChannels.remove(key)
                wasActive = activeJoins.remove(key)
            }
        }

        if (canonical == null) {
            // Not in our desired set: maybe KICL joined it on its own (e.g. auto-join).
            if (owner == null) return false
            val recentlyParted = synchronized(stateLock) { partedChannels.toSet() }
            val tracked = candidates.firstOrNull {
                it.lowercase() !in recentlyParted &&
                    runCatching { owner.getChannel(it).isPresent() }.getOrDefault(false)
            } ?: return false
            wasActive = true
            canonical = tracked
        }
        if (!wasActive || owner == null || _state.value !is ConnectionState.Connected) return true

        val channel = canonical
        val cleanReason = reason?.let { IrcNames.sanitizeOutgoing(it) }
        return runCatching {
            if (cleanReason != null) owner.removeChannel(channel, cleanReason) else owner.removeChannel(channel)
        }.isSuccess
    }

    override suspend fun listChannels(): List<ChannelListing>? {
        val owner = currentClient ?: return null
        if (_state.value !is ConnectionState.Connected) return null
        val request = CompletableDeferred<List<ChannelListing>>()
        synchronized(listLock) {
            if (pendingChannelList != null) return null
            pendingChannelList = request
            pendingChannels.clear()
        }
        val sent = runCatching { owner.sendRawLine("LIST") }.isSuccess
        if (!sent) {
            synchronized(listLock) {
                if (pendingChannelList === request) pendingChannelList = null
            }
            return null
        }
        return try {
            withTimeoutOrNull(LIST_TIMEOUT_MS) { request.await() }
        } finally {
            synchronized(listLock) {
                if (pendingChannelList === request) pendingChannelList = null
            }
        }
    }

    override suspend fun say(where: String, text: String): Boolean = sendText(where, text, action = false)

    override suspend fun action(where: String, text: String): Boolean = sendText(where, text, action = true)

    private fun sendText(where: String, text: String, action: Boolean): Boolean {
        val owner = currentClient ?: return false
        if (_state.value !is ConnectionState.Connected) return false

        val prefixes = serverPrefixes(owner)
        val target: String = if (IrcNames.looksLikeChannel(where.trim(), prefixes)) {
            val channel = where.trim()
            val valid = runCatching { owner.serverInfo.isValidChannel(channel) }.getOrDefault(true)
            if (!valid) return false
            channel
        } else {
            IrcNames.sanitizeNick(where) ?: return false
        }

        val clean = IrcNames.sanitizeOutgoing(text) ?: return false
        val targetBytes = target.toByteArray(StandardCharsets.UTF_8).size
        // "PRIVMSG " + target + " :" + payload + CRLF <= 512; CTCP adds "\u0001ACTION " + "\u0001" = 10 bytes.
        val budget = 500 - targetBytes - if (action) 10 else 0
        if (budget < 16) return false
        val chunks = IrcNames.splitForIrc(clean, budget)
        var sent = false
        for (chunk in chunks) {
            val ok = runCatching {
                if (action) owner.sendCtcpMessage(target, "ACTION $chunk") else owner.sendMessage(target, chunk)
            }.isSuccess
            if (ok) sent = true
        }
        return sent
    }

    override suspend fun disconnect() {
        connectMutex.withLock {
            reconnectAllowed = false
            stopCurrentClient()
            _state.value = ConnectionState.Disconnected
        }
    }

    private fun stopCurrentClient() {
        cancelPendingReconnect()
        cancelWatchdog()
        generation.incrementAndGet()
        val old = currentClient
        val oldProxy = currentProxy
        currentClient = null
        currentProxy = null
        currentEndpoint = null
        finishChannelList(emptyList())
        if (old != null) runCatching { old.shutdown("scrIRC") }
        oldProxy?.close()
    }

    private fun armWatchdog(owner: Client, gen: Int, timeoutMs: Long) {
        cancelWatchdog()
        handshakeWatchdog = scheduler.schedule({
            onWatchdogTimeout(owner, gen)
        }, timeoutMs, TimeUnit.MILLISECONDS)
    }

    private fun cancelWatchdog() {
        handshakeWatchdog?.cancel(false)
        handshakeWatchdog = null
    }

    /**
     * The dial or the registration did not finish in time. KICL has no handshake
     * timeout of its own and can stay in "Connecting" forever, so drop the stuck
     * client and dial a fresh one after the usual backoff.
     */
    private fun onWatchdogTimeout(owner: Client, gen: Int) {
        if (owner !== currentClient || generation.get() != gen) return
        if (_state.value is ConnectionState.Connected) return
        if (lossHandledGeneration == gen) return
        lossHandledGeneration = gen
        cancelWatchdog()
        finishChannelList(emptyList())
        val state = _state.value
        if (state is ConnectionState.Failed) return
        val detail = lastTransportError?.let { "timeout: $it" } ?: "timeout"
        val attempt = reconnectAttempt.incrementAndGet()
        if (!reconnectAllowed || attempt > MAX_AUTO_RECONNECT_ATTEMPTS) {
            _state.value = ConnectionState.Failed(detail = detail, needsEndpoint = false)
            runCatching { owner.shutdown("handshake timeout") }
            reportTerminalLoss(detail)
            return
        }
        val delay = backoffMillis(attempt)
        _state.value = ConnectionState.Reconnecting(attempt, delay, detail)
        emit(IrcEvent.ConnectionLost(detail, willReconnect = true))
        // KICL's client shuts down its listeners and queues permanently on shutdown,
        // so the retry must build a fresh client rather than reconnecting this one.
        runCatching { owner.shutdown("handshake timeout") }
        scheduleFreshReconnect(delay)
    }

    /**
     * Re-dials with a brand-new KICL client after the backoff delay. Used for
     * every automatic reconnect (both dropped connections and stuck handshakes):
     * the old client is shut down and never reused, so reconnect behaviour does
     * not depend on KICL's internal client lifecycle after a disconnect.
     */
    private fun scheduleFreshReconnect(
        delayMs: Long,
        profile: ServerProfile? = currentProfile,
        endpoint: Endpoint? = currentEndpoint,
    ) {
        cancelPendingReconnect()
        // The token is invalidated by stopCurrentClient() (explicit disconnect,
        // manual reconnect or a newer attempt), so a stale timer/thread can never
        // resurrect a connection the user already closed.
        val token = generation.get()
        pendingReconnect = scheduler.schedule({
            if (!reconnectAllowed) return@schedule
            pendingReconnect = null
            Thread({
                runCatching {
                    kotlinx.coroutines.runBlocking {
                        connectMutex.withLock {
                            if (!reconnectAllowed || generation.get() != token) return@withLock
                            val targetProfile = profile ?: return@withLock
                            val result = connectInternalLocked(
                                targetProfile,
                                endpoint,
                                preserveAttempts = true,
                                skipProbe = true,
                            )
                            if (result is ConnectResult.Failed && reconnectAllowed) {
                                // A synchronous dial failure: keep the backoff loop alive.
                                val nextAttempt = reconnectAttempt.incrementAndGet()
                                if (nextAttempt > MAX_AUTO_RECONNECT_ATTEMPTS) {
                                    _state.value = ConnectionState.Failed(detail = result.detail, needsEndpoint = false)
                                    reportTerminalLoss(result.detail)
                                } else {
                                    val nextDelay = backoffMillis(nextAttempt)
                                    _state.value = ConnectionState.Reconnecting(nextAttempt, nextDelay, result.detail)
                                    emit(IrcEvent.ConnectionLost(result.detail, willReconnect = true))
                                    scheduleFreshReconnect(nextDelay, targetProfile, endpoint)
                                }
                            }
                        }
                    }
                }
            }, "scrirc-redial").apply { isDaemon = true }.start()
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    internal fun onTransportException(error: Throwable) {
        lastTransportError = describe(error)
    }

    private fun finishChannelList(result: List<ChannelListing>) {
        val request = synchronized(listLock) {
            val pending = pendingChannelList
            pendingChannelList = null
            pending
        }
        request?.complete(result)
    }

    private fun cancelPendingReconnect() {
        pendingReconnect?.cancel(false)
        pendingReconnect = null
    }

    // ------------------------------------------------------------ event sinks

    internal fun onEstablished(owner: Client) {
        if (owner !== currentClient) {
            // Stale client: an in-flight attempt finished after disconnect()/connect().
            runCatching { owner.shutdown("scrIRC") }
            return
        }
        pendingReconnect = null
        synchronized(registrationLock) {
            negotiationComplete = false
            motdFinished = false
            registeredForConnection = false
        }
        synchronized(stateLock) {
            activeJoins.clear()
            partedChannels.clear()
        }
        val endpoint = currentEndpoint ?: return
        if (_state.value !is ConnectionState.Connected) {
            _state.value = ConnectionState.Connecting(endpoint)
        }
        // The TCP/TLS connection is up: give the IRC registration its own budget.
        val gen = generation.incrementAndGet()
        lastTransportError = null
        armWatchdog(owner, gen, registrationTimeoutMs)
    }

    internal fun onNegotiationComplete(owner: Client) {
        if (owner !== currentClient) return
        synchronized(registrationLock) { negotiationComplete = true }
        finishRegistration(owner)
    }

    private fun onEndOfMotd(owner: Client) {
        if (owner !== currentClient) return
        synchronized(registrationLock) { motdFinished = true }
        finishRegistration(owner)
    }

    /**
     * Registration is complete once KICL saw 004 (negotiation complete) and the
     * server finished the MOTD (376/422). Waiting for the MOTD end guarantees
     * that ISUPPORT (005), which carries CHANTYPES/PREFIX, has been processed
     * before [IrcEvent.Registered] is emitted and queued joins are resolved.
     */
    private fun finishRegistration(owner: Client) {
        val finish: Boolean
        synchronized(registrationLock) {
            finish = negotiationComplete && motdFinished && !registeredForConnection
            if (finish) registeredForConnection = true
        }
        if (!finish || owner !== currentClient) return
        val endpoint = currentEndpoint ?: return
        val nick = runCatching { owner.nick }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: currentProfile?.nick
            ?: return

        cancelWatchdog()
        reconnectAllowed = true
        reconnectAttempt.set(0)
        _state.value = ConnectionState.Connected(endpoint, nick)
        emit(IrcEvent.Registered(nick, endpoint, System.currentTimeMillis()))

        val toJoin = synchronized(stateLock) { desiredChannels.values.toList() }
        for (channel in toJoin) sendJoin(owner, channel)
    }

    private fun sendJoin(owner: Client, channel: String) {
        synchronized(stateLock) {
            // When a channel is already active this is a no-op (e.g. join() raced registration).
            if (!activeJoins.add(channel.lowercase())) return
        }
        val error = runCatching { owner.addChannel(channel) }.exceptionOrNull()
        if (error != null) {
            removeDesired(channel)
            emit(IrcEvent.JoinFailed(channel, describe(error) ?: "JOIN failed", System.currentTimeMillis()))
        }
    }

    internal fun onNickRejected(event: NickRejectedEvent) {
        emit(IrcEvent.NickRejected(event.attemptedNick, event.newNick, timestamp(event)))
    }

    internal fun onChannelMessage(event: ChannelMessageEvent) {
        emit(
            IrcEvent.Message(
                target = event.channel.name,
                sender = event.actor.nick,
                text = event.message,
                isPrivate = false,
                isAction = false,
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onPrivateMessage(event: PrivateMessageEvent) {
        if (!event.isToClient) return
        val peer = event.actor.nick
        emit(
            IrcEvent.Message(
                target = peer,
                sender = peer,
                text = event.message,
                isPrivate = true,
                isAction = false,
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onChannelCtcp(event: ChannelCtcpEvent) {
        val text = actionText(event.message) ?: return
        emit(
            IrcEvent.Message(
                target = event.channel.name,
                sender = event.actor.nick,
                text = text,
                isPrivate = false,
                isAction = true,
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onPrivateCtcp(event: PrivateCtcpQueryEvent) {
        if (!event.isToClient) return
        val text = actionText(event.message) ?: return
        val peer = event.actor.nick
        emit(
            IrcEvent.Message(
                target = peer,
                sender = peer,
                text = text,
                isPrivate = true,
                isAction = true,
                timestamp = timestamp(event),
            ),
        )
    }

    private fun actionText(ctcpMessage: String): String? {
        if (!ctcpMessage.startsWith("ACTION", ignoreCase = true)) return null
        if (ctcpMessage.length > 6 && ctcpMessage[6] != ' ') return null
        return if (ctcpMessage.length > 7) ctcpMessage.substring(7) else ""
    }

    internal fun onJoin(event: ChannelJoinEvent) {
        val channel = event.channel.name
        val nick = event.actor.nick
        val me = isMe(nick)
        if (me) {
            synchronized(stateLock) {
                val key = channel.lowercase()
                desiredChannels.putIfAbsent(key, channel)
                activeJoins.add(key)
                partedChannels.remove(key)
            }
        }
        emit(IrcEvent.Joined(channel, nick, me, timestamp(event)))
    }

    internal fun onPart(event: ChannelPartEvent) {
        val channel = event.channel.name
        val nick = event.actor.nick
        val me = isMe(nick)
        if (me) {
            removeDesired(channel)
            synchronized(stateLock) { partedChannels.add(channel.lowercase()) }
        }
        emit(IrcEvent.Parted(channel, nick, event.message, me, timestamp(event)))
    }

    internal fun onKick(event: ChannelKickEvent) {
        val channel = event.channel.name
        val targetNick = event.target.nick
        val me = isMe(targetNick)
        if (me) {
            removeDesired(channel)
            synchronized(stateLock) { partedChannels.add(channel.lowercase()) }
        }
        emit(
            IrcEvent.Kicked(
                channel = channel,
                nick = targetNick,
                by = event.actor.name,
                reason = event.message,
                isMe = me,
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onQuit(event: UserQuitEvent) {
        emit(IrcEvent.Quit(event.actor.nick, event.message, timestamp(event)))
    }

    internal fun onNickChange(event: UserNickChangeEvent) {
        val oldNick = event.oldUser.nick
        val newNick = event.newUser.nick
        val me = isMe(oldNick) || isMe(newNick)
        if (me) {
            val state = _state.value
            if (state is ConnectionState.Connected && state.nick != newNick) {
                _state.value = state.copy(nick = newNick)
            }
        }
        emit(IrcEvent.NickChanged(oldNick, newNick, me, timestamp(event)))
    }

    internal fun onTopic(event: ChannelTopicEvent) {
        val topic = event.newTopic.value.orElse("")
        val setBy = event.newTopic.setter.orElse(null)?.name
        emit(IrcEvent.TopicChanged(event.channel.name, topic, setBy, timestamp(event)))
    }

    internal fun onInvite(event: ChannelInviteEvent) {
        if (!event.target.equals(myNick(), ignoreCase = true)) return
        emit(IrcEvent.Invited(event.channel.name, event.actor.name, timestamp(event)))
    }

    internal fun onMembersSnapshot(channel: Channel) {
        emit(IrcEvent.MembersUpdated(channel.name, sortMembers(snapshotMembers(channel)), System.currentTimeMillis()))
    }

    internal fun onChannelMode(event: ChannelModeEvent) {
        val channel = event.channel
        val byNick = LinkedHashMap<String, Member>()
        for (member in snapshotMembers(channel)) byNick[member.nick.lowercase()] = member
        for (status in event.statusList.getAll()) {
            val mode = status.mode
            if (mode !is ChannelUserMode) continue
            val nick = status.parameter.orElse(null) ?: continue
            val prefix = mode.nickPrefix
            val existing = byNick[nick.lowercase()] ?: Member(nick, "")
            val prefixes = existing.modes.toMutableList()
            if (status.action == ModeStatus.Action.ADD) {
                if (prefix !in prefixes) prefixes.add(prefix)
            } else {
                prefixes.remove(prefix)
            }
            byNick[nick.lowercase()] = existing.copy(modes = sortPrefixes(prefixes))
        }
        emit(IrcEvent.MembersUpdated(channel.name, sortMembers(byNick.values), timestamp(event)))
    }

    internal fun onChannelNotice(event: ChannelNoticeEvent) {
        emit(
            IrcEvent.Notice(
                target = event.channel.name,
                sender = event.actor.nick,
                text = event.message,
                isServer = false,
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onPrivateNotice(event: PrivateNoticeEvent) {
        if (!event.isToClient) return
        val nick = event.actor.nick
        emit(
            IrcEvent.Notice(
                target = nick,
                sender = nick,
                text = event.message,
                isServer = false,
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onServerNotice(event: ServerNoticeEvent) {
        emit(
            IrcEvent.Notice(
                target = null,
                sender = event.actor.name,
                text = event.message,
                isServer = true,
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onNumeric(owner: Client, event: ClientReceiveNumericEvent) {
        val numeric = event.numeric
        if (numeric == 376 || numeric == 422) {
            onEndOfMotd(owner)
            return
        }
        if (owner !== currentClient) return
        if (numeric == 321 || numeric == 322 || numeric == 323) {
            val params = event.parameters
            when (numeric) {
                321 -> synchronized(listLock) { pendingChannels.clear() }
                322 -> {
                    val channel = params.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return
                    val users = params.getOrNull(2)?.toIntOrNull() ?: 0
                    val topic = params.getOrNull(3).orEmpty()
                    synchronized(listLock) {
                        if (pendingChannelList != null) pendingChannels += ChannelListing(channel, users, topic)
                    }
                }
                323 -> {
                    val snapshot = synchronized(listLock) {
                        val copy = pendingChannels.toList()
                        pendingChannels.clear()
                        copy
                    }
                    finishChannelList(snapshot)
                }
            }
            return
        }
        if (numeric !in 400..599) return

        val params = event.parameters
        val detail = params.lastOrNull().orEmpty().ifBlank { "error $numeric" }

        if (numeric == 464 || numeric == 465 || numeric == 466) {
            // Bad password / banned from server: reconnecting would just loop.
            reconnectAllowed = false
            cancelPendingReconnect()
            _state.value = ConnectionState.Failed(detail = detail, needsEndpoint = false)
            emit(IrcEvent.ServerError(numeric = numeric, code = null, message = detail, target = null, timestamp = timestamp(event)))
            runCatching { owner.shutdown("registration rejected") }
            reportTerminalLoss(detail)
            return
        }

        if (numeric in JOIN_FAILURE_NUMERICS) {
            val channel = params.getOrNull(1)
            if (channel != null && IrcNames.looksLikeChannel(channel, serverPrefixes(owner))) {
                removeDesired(channel)
                emit(IrcEvent.JoinFailed(channel, detail, timestamp(event)))
                return
            }
        }

        if (numeric == 431 || numeric == 432 || numeric == 433 || numeric == 436) {
            // KICL's DefaultNickRejectedListener turns these into NickRejectedEvent.
            return
        }

        emit(
            IrcEvent.ServerError(
                numeric = numeric,
                code = null,
                message = detail,
                target = params.getOrNull(1),
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onStandardReply(event: StandardReplyEvent) {
        val contextTarget = event.context.firstOrNull()
        if (event.command.equals("JOIN", ignoreCase = true) && contextTarget != null) {
            removeDesired(contextTarget)
            emit(IrcEvent.JoinFailed(contextTarget, event.description, timestamp(event)))
            return
        }
        emit(
            IrcEvent.ServerError(
                numeric = null,
                code = event.code,
                message = event.description,
                target = contextTarget,
                timestamp = timestamp(event),
            ),
        )
    }

    internal fun onConnectionEnded(owner: Client, event: ClientConnectionEndedEvent) {
        if (owner !== currentClient) return
        // Never let KICL schedule its own retries: they cannot be cancelled, so
        // disconnect() during "Reconnecting" would otherwise leave a zombie
        // connection that dials the server minutes later.
        event.setAttemptReconnect(false)
        val gen = generation.get()
        if (lossHandledGeneration == gen) return
        lossHandledGeneration = gen
        cancelWatchdog()
        finishChannelList(emptyList())

        val cause = event.cause.orElse(null)
        val detail = describe(cause)
        val closedReason = detail ?: "connection closed"

        val state = _state.value
        if (state is ConnectionState.Failed || !reconnectAllowed) {
            // Already terminal (e.g. fatal registration error) or reconnect disabled.
            reportTerminalLoss(closedReason)
            return
        }

        val attempt = reconnectAttempt.incrementAndGet()
        if (!event.canAttemptReconnect() || attempt > MAX_AUTO_RECONNECT_ATTEMPTS) {
            _state.value = ConnectionState.Failed(detail = detail, needsEndpoint = false)
            reportTerminalLoss(closedReason)
            return
        }

        val delay = backoffMillis(attempt)
        _state.value = ConnectionState.Reconnecting(attempt, delay, detail)
        emit(IrcEvent.ConnectionLost(closedReason, willReconnect = true))
        // Reconnect with a fresh KICL client, exactly like the watchdog path.
        scheduleFreshReconnect(delay)
    }

    // ----------------------------------------------------------------- helpers

    private fun emit(event: IrcEvent) {
        eventChannel.trySend(event)
    }

    /** Emits ConnectionLost(willReconnect=false) exactly once per terminal failure. */
    private fun reportTerminalLoss(reason: String) {
        if (terminalLossReported) return
        terminalLossReported = true
        emit(IrcEvent.ConnectionLost(reason, willReconnect = false))
    }

    private fun removeDesired(channel: String) {
        synchronized(stateLock) {
            val key = channel.lowercase()
            desiredChannels.remove(key)
            activeJoins.remove(key)
        }
    }

    private fun isMe(nick: String): Boolean = nick.equals(myNick(), ignoreCase = true)

    private fun myNick(): String? =
        currentClient?.let { runCatching { it.nick }.getOrNull() } ?: currentProfile?.nick

    private fun serverPrefixes(owner: Client): List<Char> =
        runCatching { owner.serverInfo.channelPrefixes }.getOrNull() ?: IrcNames.DEFAULT_CHANNEL_PREFIXES

    private fun basicChannelCheck(candidate: String): Boolean =
        candidate.length > 1 && candidate.none { it.isWhitespace() || it == ',' || it == '\u0000' || it == '\u0007' || it == '\r' || it == '\n' }

    private fun snapshotMembers(channel: Channel): List<Member> {
        val result = ArrayList<Member>()
        // Prefer the tracker's full nick list: KICL keeps nicks from NAMES (353)
        // in the channel even when no User object (with user@host) is known yet;
        // Channel.getUsers() omits those.
        val nicks = runCatching { channel.nicknames }.getOrNull().orEmpty()
            .ifEmpty { runCatching { channel.users.map { it.nick } }.getOrNull().orEmpty() }
        for (nick in nicks) {
            val prefixes = runCatching {
                channel.getUserModes(nick).orElse(null)?.map { it.nickPrefix }?.joinToString("") ?: ""
            }.getOrDefault("")
            result += Member(nick, sortPrefixes(prefixes.toList()))
        }
        return result
    }

    private fun sortMembers(members: Collection<Member>): List<Member> =
        members.sortedWith(
            compareBy<Member> { -prefixRank(it.modes.firstOrNull()) }.thenBy { it.nick.lowercase() },
        )

    private fun sortPrefixes(prefixes: Collection<Char>): String =
        prefixes.sortedByDescending { prefixRank(it) }.joinToString("")

    private fun prefixRank(prefix: Char?): Int = when (prefix) {
        '~' -> 5
        '&' -> 4
        '@' -> 3
        '%' -> 2
        '+' -> 1
        else -> 0
    }

    private fun timestamp(event: ServerMessageEvent): Long = runCatching {
        event.source.getTag("time", MessageTag.Time::class.java).orElse(null)?.time?.toEpochMilli()
    }.getOrNull() ?: System.currentTimeMillis()

    private fun describe(error: Throwable?): String? {
        if (error == null) return null
        return error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
    }

    private fun normalizeHost(input: String): String? {
        var host = input.trim()
        if (host.isEmpty()) return null
        val scheme = host.indexOf("://")
        if (scheme >= 0) host = host.substring(scheme + 3)
        host = host.substringBefore('/').substringBefore('?').substringBefore('#').trim()
        return host.ifEmpty { null }
    }

    private companion object {
        const val MAX_AUTO_RECONNECT_ATTEMPTS = 12
        const val MAX_RECONNECT_DELAY_MS = 300_000L
        const val LIST_TIMEOUT_MS = 15_000L
        const val DEFAULT_DIAL_TIMEOUT_MS = 15_000L
        const val DEFAULT_REGISTRATION_TIMEOUT_MS = 20_000L

        /** Numerics that mean "your JOIN was refused". */
        val JOIN_FAILURE_NUMERICS = setOf(403, 405, 437, 471, 473, 474, 475, 476, 477)

        fun backoffMillis(attempt: Int): Long =
            minOf(2_000L shl (attempt - 1).coerceIn(0, 7), MAX_RECONNECT_DELAY_MS)
    }
}

/**
 * KICL event listener. Must be a public top-level class with public `@Handler`
 * methods so MBassador can invoke them via reflection (and R8 can keep them).
 */
@Suppress("unused")
class KiclEventAdapter internal constructor(
    private val core: KiclIrcCore,
    private val owner: Client,
) {
    @Handler fun onConnectionEstablished(event: ClientConnectionEstablishedEvent) = core.onEstablished(owner)
    @Handler fun onNegotiationComplete(event: ClientNegotiationCompleteEvent) = core.onNegotiationComplete(owner)
    @Handler fun onNickRejected(event: NickRejectedEvent) = core.onNickRejected(event)
    @Handler fun onChannelMessage(event: ChannelMessageEvent) = core.onChannelMessage(event)
    @Handler fun onPrivateMessage(event: PrivateMessageEvent) = core.onPrivateMessage(event)
    @Handler fun onChannelCtcp(event: ChannelCtcpEvent) = core.onChannelCtcp(event)
    @Handler fun onPrivateCtcp(event: PrivateCtcpQueryEvent) = core.onPrivateCtcp(event)
    @Handler fun onJoin(event: ChannelJoinEvent) = core.onJoin(event)
    @Handler fun onPart(event: ChannelPartEvent) = core.onPart(event)
    @Handler fun onKick(event: ChannelKickEvent) = core.onKick(event)
    @Handler fun onQuit(event: UserQuitEvent) = core.onQuit(event)
    @Handler fun onNickChange(event: UserNickChangeEvent) = core.onNickChange(event)
    @Handler fun onTopic(event: ChannelTopicEvent) = core.onTopic(event)
    @Handler fun onInvite(event: ChannelInviteEvent) = core.onInvite(event)
    @Handler fun onUsersUpdated(event: ChannelUsersUpdatedEvent) = core.onMembersSnapshot(event.channel)
    @Handler fun onNamesUpdated(event: ChannelNamesUpdatedEvent) = core.onMembersSnapshot(event.channel)
    @Handler fun onChannelMode(event: ChannelModeEvent) = core.onChannelMode(event)
    @Handler fun onChannelNotice(event: ChannelNoticeEvent) = core.onChannelNotice(event)
    @Handler fun onPrivateNotice(event: PrivateNoticeEvent) = core.onPrivateNotice(event)
    @Handler fun onServerNotice(event: ServerNoticeEvent) = core.onServerNotice(event)
    @Handler fun onNumeric(event: ClientReceiveNumericEvent) = core.onNumeric(owner, event)
    @Handler fun onFail(event: FailEvent) = core.onStandardReply(event)
    @Handler fun onWarn(event: WarnEvent) = core.onStandardReply(event)
    @Handler fun onConnectionClosed(event: ClientConnectionClosedEvent) = core.onConnectionEnded(owner, event)
    @Handler fun onConnectionFailed(event: ClientConnectionFailedEvent) = core.onConnectionEnded(owner, event)
}
