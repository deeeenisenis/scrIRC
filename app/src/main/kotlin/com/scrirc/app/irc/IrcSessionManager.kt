// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл: IrcSessionManager.kt
 * Слой: irc (оркестрация IRC-сессий и мост между движком, настройками и БД).
 * Назначение: держит по одному IrcCore на каждый разрешённый сервер, следит за
 * изменениями AppSettings, подключается/переподключается, конвертирует события
 * движка в записи ChatRepository, проигрывает звуки и предоставляет UI API
 * (открытие чатов, отправка, вход/выход из каналов, ручной endpoint).
 * Кто вызывает: IrcService (start()), UI/ViewModel (setViewing, send, join,
 * reconnect, connectManual, disconnect и т. д.), AppContainer создаёт экземпляр.
 * Ключевые символы: IrcSessionManager, onSettings, startSession, handleEvent,
 * send, connectManual, allowedHosts, whitelist.
 */
package com.scrirc.app.irc

import com.scrirc.app.data.AppSettings
import com.scrirc.app.data.ChatRepository
import com.scrirc.app.data.MessageKind
import com.scrirc.app.data.SettingsRepository
import com.scrirc.engine.ChannelListing
import com.scrirc.engine.ConnectResult
import com.scrirc.engine.ConnectionState
import com.scrirc.engine.Endpoint
import com.scrirc.engine.IrcCore
import com.scrirc.engine.IrcEvent
import com.scrirc.engine.IrcNames
import com.scrirc.engine.KiclIrcCore
import com.scrirc.engine.ProbeAttempt
import com.scrirc.engine.ServerProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * The chat the user is currently looking at; incoming messages there do not bump unread.
 *
 * Хранится в двух экземплярах: основной чат (`_viewing`, StateFlow для UI) и
 * вторичный для боковой панели (`_secondaryViewing`, @Volatile-поле). Сравнение
 * целей при проверке «просматривается ли чат» регистронезависимое.
 *
 * @property server хост IRC-сети.
 * @property target канал или ник.
 */
data class ViewingChat(val server: String, val target: String)

/**
 * Owns one [IrcCore] session per configured server, keeps them in sync with
 * [SettingsRepository], persists engine events with [ChatRepository] and
 * exposes connection state to the UI and the foreground service.
 *
 * Модель работы:
 * - `start()` запускает сбор потока настроек; при каждом изменении вызывается
 *   [onSettings], который диффит список разрешённых хостов (с учётом onboarding
 *   и белого списка) и стартует/останавливает соответствующие сессии;
 * - на каждую сессию создаются корутины: сбор `core.state` → карта состояний и
 *   проблем пробинга, сбор `core.events` → [handleEvent], первичное подключение;
 * - все операции с картой сессий потокобезопасны благодаря ConcurrentHashMap,
 *   а публичные StateFlow обновляются атомарно через `update`.
 *
 * @param settingsRepository источник и хранилище настроек (нитка settings).
 * @param chatRepository персистентность чатов и сообщений.
 * @param scope общий скоуп приложения (SupervisorJob), в котором живут сессии.
 * @param soundPlayer проигрыватель звуковых сигналов с приглушением.
 */
class IrcSessionManager(
    private val settingsRepository: SettingsRepository,
    private val chatRepository: ChatRepository,
    private val scope: CoroutineScope,
    private val soundPlayer: SoundPlayer,
) {
    /**
     * Внутренняя запись об активной сессии: хост, экземпляр движка и список
     * корутин-джобов, которые нужно отменить при остановке сессии.
     */
    private class Session(val host: String, val core: IrcCore) {
        val jobs = mutableListOf<Job>()
    }

    // Карта активных сессий по нормализованному хосту; ConcurrentHashMap выбран
    // потому что к ней обращаются и корутины, и главный поток UI.
    private val sessions = ConcurrentHashMap<String, Session>()

    // Последний снимок настроек; null до прихода первого значения из DataStore.
    private val settingsState = MutableStateFlow<AppSettings?>(null)

    // Состояние каждого сервера для UI и foreground-уведомления.
    private val _states = MutableStateFlow<Map<String, ConnectionState>>(emptyMap())
    val states: StateFlow<Map<String, ConnectionState>> = _states.asStateFlow()

    /** Failed automatic probes per host, shown in the manual port/TLS dialog. */
    private val _probeProblems = MutableStateFlow<Map<String, List<ProbeAttempt>>>(emptyMap())
    val probeProblems: StateFlow<Map<String, List<ProbeAttempt>>> = _probeProblems.asStateFlow()

    /** Current nickname per host (the server may adjust it on connect). */
    private val _nicks = MutableStateFlow<Map<String, String>>(emptyMap())
    val nicks: StateFlow<Map<String, String>> = _nicks.asStateFlow()

    // Основной «открытый» чат и второй чат боковой панели. Второй не нужен UI
    // как StateFlow, но читается из корутин событий — поэтому @Volatile.
    private val _viewing = MutableStateFlow<ViewingChat?>(null)
    @Volatile
    private var _secondaryViewing: ViewingChat? = null

    /** Chats removed by the server (kick / forced part); the UI closes them if they are open. */
    // SharedFlow с буфером на 8 событий: tryEmit не должен терять закрытия
    // чатов, если UI временно не успевает их собирать.
    private val _closedChats = MutableSharedFlow<ViewingChat>(extraBufferCapacity = 8)
    val closedChats: SharedFlow<ViewingChat> = _closedChats.asSharedFlow()

    // Защита от повторного запуска сбора настроек (start() вызывается из сервиса).
    private var started = false

    // Сериализует изменения состава чатов: обработчик событий движка (Joined/Parted/
    // Message/...) и действия UI (join/close/open) не должны перемежаться — иначе
    // запоздавшее событие может пересоздать только что удалённый чат.
    private val conversationMutex = Mutex()

    // Каналы/диалоги, которые пользователь явно закрыл в этой сессии. Запоздавшие
    // Joined/Parted-события по ним не должны возвращать чат в список. Доступ — только
    // под conversationMutex.
    private val closedConversations = HashSet<String>()

    private fun conversationKey(host: String, target: String): String =
        "${host.lowercase()}\u0000${target.lowercase()}"

    private fun markConversationClosed(host: String, target: String) {
        closedConversations += conversationKey(host, target)
    }

    private fun markConversationOpen(host: String, target: String) {
        closedConversations -= conversationKey(host, target)
    }

    private fun isConversationClosed(host: String, target: String): Boolean =
        conversationKey(host, target) in closedConversations

    /** Starts observing persisted settings. Idempotent. */
    // Запускает корутину сбора SettingsRepository.settings → onSettings.
    // Повторные вызовы игнорируются благодаря флагу started.
    fun start() {
        if (started) return
        started = true
        scope.launch {
            settingsRepository.settings.collect { onSettings(it) }
        }
    }

    /**
     * Обрабатывает новый снимок настроек: синхронизирует набор активных сессий
     * с разрешёнными хостами и при смене кодировки переподключает живые сессии.
     *
     * Шаги:
     * 1. Запоминает settings как текущие; при выключении noisySounds сбрасывает
     *    накопленное приглушение звука.
     * 2. Вычисляет разрешённые хосты: до завершения onboarding — пусто (сессии
     *    не создаются); затем либо все servers, либо их пересечение с whitelist.
     * 3. Останавливает сессии, которых больше нет в allowed. Если хост удалён
     *    из settings.servers (а не просто отфильтрован белым списком),
     *    удаляет его чаты и историю из БД.
     * 4. Запускает сессии для новых разрешённых хостов.
     * 5. Если изменились encoding или autoEncoding — переподключает все
     *    активные сессии (кроме явно отключённых пользователем), так как новая
     *    кодировка применяется только к новому соединению/транскодеру.
     *
     * Выполняется последовательно в корутине сбора настроек, поэтому
     * дифф-логика не гоняется сама с собой.
     */
    private suspend fun onSettings(settings: AppSettings) {
        val previous = settingsState.value
        settingsState.value = settings
        // Смена флага "Noisy sounds" в выкл. сбрасывает серию приглушения.
        if (previous?.noisySounds == true && !settings.noisySounds) {
            soundPlayer.resetAttenuation()
        }
        // Sessions exist only after onboarding; before that the user is still setting things up.
        val allowed = if (settings.onboardingCompleted) allowedHosts(settings) else emptySet()
        val existingHosts = sessions.keys.toSet()
        for (host in sessions.keys.toList()) {
            if (host !in allowed) {
                stopSession(host)
                // The server was removed from settings: forget its chats and history as well.
                // A host blocked only by the whitelist keeps its history.
                if (settings.onboardingCompleted && host !in settings.servers) {
                    conversationMutex.withLock { chatRepository.deleteServerData(host) }
                }
            }
        }
        for (host in allowed) {
            if (sessions[host] == null) startSession(host, settings)
        }
        // A changed message encoding only affects new connections: re-dial existing sessions
        // (except the ones the user explicitly disconnected).
        val reencoding = previous != null &&
            (previous.encoding != settings.encoding || previous.autoEncoding != settings.autoEncoding)
        if (reencoding) {
            for (host in existingHosts) {
                if (host !in allowed) continue
                val session = sessions[host] ?: continue
                // Disconnected — значит пользователь сам отключился; не трогаем.
                if (session.core.state.value is ConnectionState.Disconnected) continue
                scope.launch {
                    _probeProblems.update { it - host }
                    connectSession(session, settings, manualEndpoint = null)
                }
            }
        }
    }

    /**
     * Набор хостов, для которых нужно держать активные сессии: все настроенные
     * серверы либо (при включённом белом списке) только входящие в whitelistHosts.
     * Настройки уже нормализованы в нижний регистр в SettingsRepository.
     */
    private fun allowedHosts(settings: AppSettings): Set<String> =
        if (settings.whitelistEnabled) {
            settings.servers.filter { it in settings.whitelistHosts }.toSet()
        } else {
            settings.servers.toSet()
        }

    /**
     * Проверяет, разрешено ли подключаться к хосту с учётом белого списка.
     * Используется ручными действиями (reconnect/connectManual), чтобы
     * заблокированный хост нельзя было обойти из UI.
     */
    private fun hostAllowed(host: String, settings: AppSettings): Boolean =
        !settings.whitelistEnabled || host in settings.whitelistHosts

    /**
     * Создаёт новую сессию KICL для хоста и запускает три корутины:
     * наблюдение за состоянием, обработку событий и первичное подключение.
     *
     * `putIfAbsent` защищает от гонки, если onSettings вызван повторно, пока
     * сессия ещё создаётся. Джобы сохраняются в Session.jobs для отмены в
     * [stopSession]. Первичное подключение идёт без ручного endpoint — будет
     * использован сохранённый manualEndpoints, если он есть.
     */
    private fun startSession(host: String, settings: AppSettings) {
        val core = KiclIrcCore()
        val session = Session(host, core)
        if (sessions.putIfAbsent(host, session) != null) return

        // 1) Зеркалируем ConnectionState в публичную карту; при провале пробинга
        //    с запросом ручного endpoint сохраняем попытки для диалога, при
        //    успешном Connected — очищаем проблемы хоста.
        session.jobs += scope.launch {
            core.state.collect { state ->
                _states.update { it + (host to state) }
                when (state) {
                    is ConnectionState.Failed -> if (state.needsEndpoint) {
                        _probeProblems.update { it + (host to state.attempts) }
                    }

                    is ConnectionState.Connected -> _probeProblems.update { it - host }
                    else -> Unit
                }
            }
        }
        // 2) Все входящие события движка (сообщения, join/part, топики и т. п.)
        //    обрабатываются последовательно в handleEvent.
        session.jobs += scope.launch {
            core.events.collect { event -> handleEvent(session, event) }
        }
        // 3) Первичное подключение с текущими настройками.
        session.jobs += scope.launch { connectSession(session, settings, manualEndpoint = null) }
    }

    /**
     * Останавливает и удаляет сессию хоста: отменяет её корутины, вычищает
     * связанные записи из StateFlow (_states/_probeProblems/_nicks), сбрасывает
     * указатели просматриваемых чатов и асинхронно отключает движок
     * (`runCatching` — отключение уже упавшего/закрытого соединения не должно
     * бросать исключение). Если сессии нет — no-op.
     */
    private fun stopSession(host: String) {
        val session = sessions.remove(host) ?: return
        session.jobs.forEach { it.cancel() }
        _states.update { it - host }
        _probeProblems.update { it - host }
        _nicks.update { it - host }
        if (_viewing.value?.server == host) _viewing.value = null
        if (_secondaryViewing?.server == host) _secondaryViewing = null
        scope.launch { runCatching { session.core.disconnect() } }
    }

    /**
     * Инициирует подключение сессии.
     *
     * Приоритет endpoint'а: явно переданный [manualEndpoint] (например, из
     * connectManual) → сохранённый в настройках manualEndpoints[host] → null
     * (движок сам пробует 6697/TLS, затем 6667/TCP). Если движок вернул
     * ConnectResult.NeedsManualEndpoint, сохраняет попытки в _probeProblems,
     * чтобы UI предложил диалог ручного порта/TLS.
     */
    private suspend fun connectSession(session: Session, settings: AppSettings, manualEndpoint: Endpoint?) {
        val manual = settings.manualEndpoints[session.host]
        val endpoint = manualEndpoint
            ?: manual?.let { Endpoint(session.host, it.port, it.tls) }
            ?: settings.webSocketUrls[session.host]?.let(::webSocketEndpoint)
        val result = session.core.connect(profileFor(session.host, settings), endpoint)
        if (result is ConnectResult.NeedsManualEndpoint) {
            _probeProblems.update { it + (session.host to result.attempts) }
        }

        private fun webSocketEndpoint(url: String): Endpoint? {
            val uri = runCatching { URI(url) }.getOrNull() ?: return null
            val tls = uri.scheme.equals("wss", ignoreCase = true)
            val port = when {
                uri.port > 0 -> uri.port
                tls -> 443
                else -> 80
            }
            return uri.host?.let { Endpoint(it, port, tls, webSocketUrl = url) }
        }
    }

    /**
     * Собирает [ServerProfile] для подключения: хост, ник (по умолчанию
     * "scrirc"), необязательный пароль сервера (пустой → null), realName
     * (по умолчанию равен нику), Charset выбранной кодировки и флаг
     * автоопределения кодировки.
     */
    private fun profileFor(host: String, settings: AppSettings): ServerProfile {
        val nick = settings.nick.ifBlank { "scrirc" }
        return ServerProfile(
            host = host,
            nick = nick,
            password = settings.passwords[host]?.takeIf { it.isNotEmpty() },
            realName = settings.realName.ifBlank { nick },
            charset = settings.encoding.charset,
            autoEncoding = settings.autoEncoding,
        )
    }

    /**
     * Текущий ник пользователя на хосте: подтверждённый сервером ник из
     * _nicks (сервер может изменить его при регистрации), иначе ник из
     * настроек (или пустая строка, если настроек ещё нет).
     */
    private fun myNick(host: String, settings: AppSettings?): String =
        _nicks.value[host] ?: settings?.nick.orEmpty()

    /**
     * Преобразует одно событие движка [IrcEvent] в действия приложения:
     * обновляет ники/проблемы, сохраняет сообщения и уведомления в БД,
     * проигрывает звуки, открывает/закрывает чаты и уведомляет UI о закрытии
     * каналов.
     *
     * Если настройки ещё не пришли (settingsState == null), событие игнорируется.
     * Ник `me` берётся с учётом того, что сервер мог его изменить.
     * Неизвестные типы событий (части и т. п.) проглатываются веткой else.
     */
    private suspend fun handleEvent(session: Session, event: IrcEvent) {
        val host = session.host
        val settings = settingsState.value ?: return
        val me = myNick(host, settings)
        conversationMutex.withLock {
            when (event) {
                // Успешная регистрация: сервер сообщил итоговый ник. Очищаем ошибки
                // пробинга и пере-входим в каналы, которые оставались открытыми.
                is IrcEvent.Registered -> {
                    _nicks.update { it + (host to event.nick) }
                    _probeProblems.update { it - host }
                    // Re-join channels that were open before a restart (after a reconnect
                    // the engine already re-sends JOIN for every desired channel itself).
                    for (channel in chatRepository.joinedChannels(host)) {
                        session.core.join(channel.target)
                    }
                }

                // Входящее сообщение канала или приватный PRIVMSG/ACTION.
                is IrcEvent.Message -> {
                    val private = event.isPrivate
                    val own = event.sender.equals(me, ignoreCase = true)
                    // Our own messages (private and channel, servers with or without echo-message)
                    // are recorded optimistically in send().
                    // Поэтому собственный «эхо» от сервера отбрасываем, чтобы не дублировать
                    // строку и не играть звук на своё сообщение.
                    if (own) return
                    if (!own) {
                        // Разные сигналы для приватных и канальных сообщений; при
                        // включённом noisySounds громкость постепенно снижается.
                        soundPlayer.play(
                            cue = if (private) SoundPlayer.Cue.PRIVATE_MESSAGE else SoundPlayer.Cue.CHANNEL_MESSAGE,
                            attenuate = settings.noisySounds,
                        )
                    }
                    val kind = if (event.isAction) MessageKind.ACTION else MessageKind.TEXT
                    chatRepository.recordMessage(
                        server = host,
                        target = event.target,
                        sender = event.sender,
                        text = ScrircEmoji.decode(event.text),
                        kind = kind,
                        isPrivate = private,
                        timestamp = event.timestamp,
                        // Непрочитанным считаем только чужое сообщение не в открытом чате.
                        markUnread = !own && !isViewing(host, event.target),
                        // A late channel message must not resurrect a chat the user already closed;
                        // channels are created only by an explicit join / server JOIN confirmation.
                        createIfMissing = private,
                    )
                }

                // Мы вошли в канал (или создали приватный чат при входящем сообщении):
                // открываем/поднимаем беседу в списке. Запоздавший JOIN по уже закрытому
                // пользователем каналу игнорируется.
                is IrcEvent.Joined -> if (event.isMe) {
                    if (!isConversationClosed(host, event.channel)) {
                        chatRepository.openConversation(host, event.channel, isPrivate = false)
                    }
                }

                // Мы сами вышли из канала: удаляем чат с историей и просим UI закрыть
                // его, если он открыт.
                is IrcEvent.Parted -> if (event.isMe) {
                    markConversationClosed(host, event.channel)
                    chatRepository.removeConversation(host, event.channel)
                    notifyClosed(host, event.channel)
                }

                // Нас кикнули из канала — то же поведение, что и при добровольном выходе.
                is IrcEvent.Kicked -> if (event.isMe) {
                    markConversationClosed(host, event.channel)
                    chatRepository.removeConversation(host, event.channel)
                    notifyClosed(host, event.channel)
                }

                // Смена темы канала: эмодзи-теги декодируются, пустая тема → null.
                is IrcEvent.TopicChanged -> chatRepository.setTopic(host, event.channel, ScrircEmoji.decode(event.topic))

                // Сервер принял смену ника — обновляем наш текущий ник для хоста.
                is IrcEvent.NickChanged -> if (event.isMe) _nicks.update { it + (host to event.newNick) }

                // Сервер отклонил смену ника — фиксируем фактический (прежний/новый) ник.
                is IrcEvent.NickRejected -> _nicks.update { it + (host to event.newNick) }

                // NOTICE: серверные NOTICE (от самого сервера) не сохраняем, чтобы не
                // засорять чаты служебным мусором. NOTICE в канал сохраняется только
                // для уже существующего чата (createIfMissing = !isChannel), а личные
                // NOTICE могут создать приватный диалог.
                is IrcEvent.Notice -> {
                    val target = event.target ?: return
                    if (event.isServer) return
                    val isChannel = looksLikeChannel(target)
                    val own = event.sender.equals(me, ignoreCase = true)
                    chatRepository.recordMessage(
                        server = host,
                        target = target,
                        sender = event.sender,
                        text = ScrircEmoji.decode(event.text),
                        kind = MessageKind.NOTICE,
                        isPrivate = !isChannel,
                        timestamp = event.timestamp,
                        markUnread = !own && !isViewing(host, target),
                        createIfMissing = !isChannel,
                    )
                }

                // Ошибка/числовой ответ сервера (например, «нет такого канала»).
                is IrcEvent.ServerError -> {
                    // Errors about our own nick (unknown command etc.) are shown in the open chat;
                    // errors about a recipient/channel land in that conversation.
                    val viewing = _viewing.value?.takeIf { it.server == host }?.target
                    // Цель ошибки: явная цель (если это не наш собственный ник),
                    // иначе — открытый сейчас чат; если нет ни того, ни другого — игнор.
                    val rawTarget = event.target?.takeIf { it.isNotBlank() && !it.equals(me, ignoreCase = true) }
                    val target = rawTarget ?: viewing ?: return
                    chatRepository.recordMessage(
                        server = host,
                        target = target,
                        sender = "",
                        text = event.message,
                        kind = MessageKind.NOTICE,
                        isPrivate = !looksLikeChannel(target),
                        timestamp = event.timestamp,
                        // Если ошибка относится к открытому чату, не помечаем непрочитанным.
                        markUnread = target != viewing,
                        createIfMissing = false,
                    )
                }

                // Не удалось войти в канал: пишем причину как NOTICE в существующий
                // (или созданный) чат без накрутки непрочитанных, затем удаляем чат,
                // если он остался пустым (команда JOIN отклонена сервером).
                is IrcEvent.JoinFailed -> {
                    chatRepository.recordMessage(
                        server = host,
                        target = event.channel,
                        sender = "",
                        text = event.reason,
                        kind = MessageKind.NOTICE,
                        isPrivate = false,
                        timestamp = event.timestamp,
                        markUnread = !isViewing(host, event.channel),
                        createIfMissing = false,
                    )
                    chatRepository.removeIfEmpty(host, event.channel)
                }

                else -> Unit
            }
        }
    }

    /**
     * Сбрасывает отметку «просматривается» для указанного чата в обеих
     * панелях (основной и вторичной), если она указывает именно на него.
     * Регистр target не важен.
     */
    private fun clearViewingIf(host: String, target: String) {
        val viewing = _viewing.value
        if (viewing != null && viewing.server == host && viewing.target.equals(target, ignoreCase = true)) {
            _viewing.value = null
        }
        val secondary = _secondaryViewing
        if (secondary != null && secondary.server == host && secondary.target.equals(target, ignoreCase = true)) {
            _secondaryViewing = null
        }
    }

    /**
     * Уведомляет UI о том, что чат закрыт сервером (part/kick): снимает
     * просмотр и эмитит событие в [_closedChats]. `tryEmit` не блокирует
     * корутину событий; буфер SharedFlow на 8 элементов снижает риск потери.
     */
    private fun notifyClosed(host: String, target: String) {
        clearViewingIf(host, target)
        _closedChats.tryEmit(ViewingChat(host, target))
    }

    /** Открыт ли данный чат хотя бы в одной из двух панелей (тогда unread не растёт). */
    private fun isViewing(host: String, target: String): Boolean =
        matchesViewing(_viewing.value, host, target) || matchesViewing(_secondaryViewing, host, target)

    /** Сравнивает запись просмотра с парой (host, target), цель — без учёта регистра. */
    private fun matchesViewing(viewing: ViewingChat?, host: String, target: String): Boolean =
        viewing != null && viewing.server == host && viewing.target.equals(target, ignoreCase = true)

    /**
     * Эвристика «это канал, а не ник» по первому символу цели согласно RFC 1459:
     * допустимые префиксы каналов `#`, `&`, `+`, `!`.
     */
    private fun looksLikeChannel(target: String): Boolean =
        target.isNotEmpty() && target[0] in charArrayOf('#', '&', '+', '!')

    // ------------------------------------------------------------------ UI API

    /**
     * Помечает основной открытый чат; заодно асинхронно сбрасывает его счётчик
     * непрочитанных в БД. Вызывается UI при переключении на чат.
     */
    fun setViewing(server: String, target: String) {
        _viewing.value = ViewingChat(server, target)
        scope.launch { chatRepository.clearUnread(server, target) }
    }

    /**
     * Задаёт или сбрасывает (null) чат во вторичной панели; для непустого чата
     * также сбрасывает непрочитанные. Поле @Volatile читается из корутин событий.
     */
    fun setSecondaryViewing(chat: ViewingChat?) {
        _secondaryViewing = chat
        if (chat != null) scope.launch { chatRepository.clearUnread(chat.server, chat.target) }
    }

    /** Полностью снимает обе отметки просмотра (приложение ушло в фон / нет открытых чатов). */
    fun clearViewing() {
        _viewing.value = null
        _secondaryViewing = null
    }

    /** Drops only the primary pane's "being read" marker (the second pane keeps its own). */
    fun clearPrimaryViewing() {
        _viewing.value = null
    }

    /**
     * Запрашивает у движка список каналов сервера (для диалога входа).
     * @return список или null, если сессия для хоста отсутствует/неактивна.
     */
    suspend fun listChannels(host: String): List<ChannelListing>? =
        sessions[host]?.core?.listChannels()

    /**
     * Joins a channel by bare or prefixed name and atomically opens its conversation;
     * returns the resolved channel or null if invalid.
     *
     * Выполняется под тем же conversationMutex, что и обработка событий: явный
     * вход снимает «закрытую» метку и создаёт чат в БД до того, как придёт JOIN.
     */
    suspend fun join(host: String, input: String): String? = conversationMutex.withLock {
        val resolved = sessions[host]?.core?.join(input) ?: return@withLock null
        markConversationOpen(host, resolved)
        chatRepository.openConversation(host, resolved, isPrivate = false)
        resolved
    }

    /** Opens (or re-opens) a conversation in the DB, clearing any pending-close marker. */
    suspend fun openConversation(host: String, target: String, isPrivate: Boolean) {
        conversationMutex.withLock {
            markConversationOpen(host, target)
            chatRepository.openConversation(host, target, isPrivate)
        }
    }

    /**
     * Closes a chat on the user's behalf: leaves the channel (for public chats),
     * removes the conversation and its history, and remembers the close so late
     * engine events cannot recreate the chat.
     */
    suspend fun closeConversation(host: String, target: String, isPrivate: Boolean) {
        conversationMutex.withLock {
            markConversationClosed(host, target)
            if (!isPrivate) runCatching { sessions[host]?.core?.leave(target) }
            chatRepository.removeConversation(host, target)
        }
    }

    /**
     * Выходит из канала/диалога через движок.
     * @return true при успехе, false если сессии нет или движок отказал.
     */
    suspend fun leave(host: String, target: String): Boolean =
        sessions[host]?.core?.leave(target) ?: false

    /**
     * Отправляет текстовое сообщение или действие (/me) в чат и оптимистично
     * сохраняет его в локальную историю.
     *
     * Краткое описание шагов:
     * 1. Проверка наличия сессии, trim и непустота текста.
     * 2. Кодирование эмодзи в ASCII-теги [ScrircEmoji.encode] — так они проходят
     *    даже через легаси-кодировки (CP1251/KOI8-R и т. п.).
     * 3. Отправка через движок (say/action); при отказе возвращаем false.
     * 4. Звук исходящего сообщения (с учётом noisySounds; по умолчанию включён).
     * 5. Запись в ChatRepository от имени нашего ника, приватность определяется
     *    по виду цели, непрочитанные не увеличиваются. Это нужно потому, что многие
     *    сети (например, IRCnet/PTlink) не поддерживают echo-message, и без
     *    локальной записи собственные сообщения не появились бы в ленте; эхо от
     *    сервера отбрасывается в handleEvent.
     *
     * @param action true — отправить CTCP ACTION, false — обычный PRIVMSG.
     * @return true, если сообщение было отправлено и записано.
     */
    suspend fun send(host: String, target: String, text: String, action: Boolean): Boolean {
        val session = sessions[host] ?: return false
        val clean = text.trim()
        if (clean.isEmpty()) return false
        // Emoji travel as scrIRC ASCII tags so they survive legacy 8-bit charsets too.
        val wire = ScrircEmoji.encode(clean)
        val sent = if (action) session.core.action(target, wire) else session.core.say(target, wire)
        if (!sent) return false
        soundPlayer.play(SoundPlayer.Cue.OUTGOING, attenuate = settingsState.value?.noisySounds ?: true)
        // Record outgoing messages ourselves: plenty of networks (e.g. IRCnet's PTlink)
        // do not implement echo-message, so waiting for a server echo would leave the
        // user's own channel messages invisible. Own echoes are dropped in handleEvent().
        val isPrivate = !looksLikeChannel(target)
        val settings = settingsState.value
        conversationMutex.withLock {
            chatRepository.recordMessage(
                server = host,
                target = target,
                sender = myNick(host, settings),
                text = clean,
                kind = if (action) MessageKind.ACTION else MessageKind.TEXT,
                isPrivate = isPrivate,
                timestamp = System.currentTimeMillis(),
                markUnread = false,
                // A channel chat is created by join/Joined only, never as a side effect of a send.
                createIfMissing = isPrivate,
            )
        }
        return true
    }

    /**
     * Ручное переподключение хоста (например, по кнопке «Повторить»). Проверяет
     * белый список, очищает сохранённые проблемы пробинга и подключается с
     * приоритетом сохранённого manualEndpoint (если есть).
     */
    fun reconnect(host: String) {
        val session = sessions[host] ?: return
        val settings = settingsState.value ?: return
        if (!hostAllowed(host, settings)) return
        scope.launch {
            _probeProblems.update { it - host }
            connectSession(session, settings, manualEndpoint = null)
        }
    }

    /** Connects with an explicit port/TLS choice and remembers it for this host. */
    // Сохраняет ручной endpoint в DataStore (чтобы он применялся и после
    // перезапуска), затем сразу переподключается с явным Endpoint. Учитывает
    // белый список; свежие настройки берутся после сохранения, если уже пришли.
    fun connectManual(host: String, port: Int, tls: Boolean) {
        val session = sessions[host] ?: return
        val settings = settingsState.value ?: return
        if (!hostAllowed(host, settings)) return
        scope.launch {
            settingsRepository.saveManualEndpoint(host, port, tls)
            val fresh = settingsState.value ?: settings
            _probeProblems.update { it - host }
            connectSession(session, fresh, manualEndpoint = Endpoint(host, port, tls))
        }
    }

    /**
     * Отключает сервер по инициативе пользователя. Сессия при этом остаётся в
     * карте (её можно переподключить), но состояние станет Disconnected —
     * благодаря этому onSettings не будет автоматически переподключать её при
     * смене кодировки.
     */
    fun disconnect(host: String) {
        val session = sessions[host] ?: return
        _probeProblems.update { it - host }
        scope.launch { runCatching { session.core.disconnect() } }
    }

    /** True when the host is connected right now. */
    // Читается напрямую из StateFlow движка, без кэширования.
    fun isConnected(host: String): Boolean = sessions[host]?.core?.state?.value is ConnectionState.Connected

    /** Validates a bare nickname for a private chat the same way the engine does. */
    // Ник должен быть непустым, без пробелов, неизменным после sanitizeNick движка
    // (то есть не содержать запрещённых/недопустимых символов).
    fun validNick(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isEmpty() || trimmed.any { it.isWhitespace() }) return null
        val sanitized = IrcNames.sanitizeNick(trimmed) ?: return null
        return if (sanitized == trimmed) trimmed else null
    }
}
