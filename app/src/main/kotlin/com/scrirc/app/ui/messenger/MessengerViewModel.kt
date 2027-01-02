// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.messenger

/*
 * MessengerViewModel.kt — ViewModel-оболочка мессенджера (state holder экрана MessengerScreen).
 *
 * Назначение: связывает три слоя — IrcSessionManager (движковые IRC-сессии, состояния
 * подключений, пробирование, просмотр чатов), ChatRepository (история чатов в Room) и
 * SettingsRepository (настройки/список серверов/белый список). Экраны (MessengerScreen,
 * ServersPane, MonitorPane, SettingsPane, ChatListPane, ChatScreen) читают отсюда StateFlow
 * и вызывают методы-действия; сам ViewModel почти не хранит бизнес-логику, а делегирует её.
 *
 * Кто создаёт: фабрика ViewModel в слое приложения/Activity (передаёт sessionManager,
 * chatRepository, settingsRepository). Кто использует: все composable-экраны мессенджера.
 *
 * Ключевые символы:
 *  - JoinResult / AddServerOutcome — результаты операций для UI (sealed/enum);
 *  - состояния: conversations, states, probeProblems, nicks, selected, secondary,
 *    monitorStatuses (StateFlow, наблюдаются Compose через collectAsState);
 *  - управление панелями чата: open, openInMulti, closeSelected, closeSecondary,
 *    closePane, setSideViewing, syncSecondaryViewing, pauseViewing, resumeViewing;
 *  - действия с чатами: messages, listChannels, joinChannel, joinPrivate, openPrivate,
 *    send, deleteMessage, setPinned, closeConversation;
 *  - серверы/подключения: reconnect, disconnect, connectManual, addServer, removeServer;
 *  - настройки: updateProfile, setThemeMode, setDynamicColor, setEncoding, setAccentColor,
 *    setNoisySounds, setAutoEncoding, setAutoJoinChats, setMultiChat, setSideChat,
 *    setWhitelistEnabled, addWhitelistHost, removeWhitelistHost;
 *  - мониторинг каталога: refreshMonitor;
 *  - утилиты: sameChat (сравнение чатов без учёта регистра канала/ника).
 */

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.scrirc.app.data.AccentColor
import com.scrirc.app.data.ChatRepository
import com.scrirc.app.data.ConversationEntity
import com.scrirc.app.data.HostFormat
import com.scrirc.app.data.MessageEntity
import com.scrirc.app.data.MessageEncoding
import com.scrirc.app.data.SettingsRepository
import com.scrirc.app.data.ThemeMode
import com.scrirc.app.irc.IrcSessionManager
import com.scrirc.app.irc.MonitorStatus
import com.scrirc.app.irc.ServerMonitor
import com.scrirc.app.irc.ViewingChat
import com.scrirc.engine.ChannelListing
import com.scrirc.engine.ConnectionState
import com.scrirc.engine.ProbeAttempt
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Result of joining a channel or opening a private chat from the UI.
 *
 * Opened — чат успешно открыт (содержит каноническое имя канала/ника в ViewingChat);
 * Invalid — ввод не прошёл проверку/движок (UI показывает ошибку join_error).
 */
sealed interface JoinResult {
    /** Чат открыт; [chat] — сервер + каноническое имя канала/ника. */
    data class Opened(val chat: ViewingChat) : JoinResult
    /** Некорректный ввод (пустое/невалидное имя канала или ника). */
    data object Invalid : JoinResult
}

/**
 * Исход MessengerViewModel.addServer / добавления сервера из UI:
 *  ADDED   — хост нормализован, отсутствовал и сохранён;
 *  INVALID — ввод не является корректным хостом;
 *  EXISTS  — хост уже есть в списке пользователя.
 */
enum class AddServerOutcome { ADDED, INVALID, EXISTS }

/**
 * State holder of the messenger shell. Thin wrapper over [IrcSessionManager]
 * (engine sessions), [ChatRepository] (Room history) and [SettingsRepository].
 *
 * Состояния для UI отдаются как StateFlow (Compose собирает их через collectAsState):
 *  - [conversations] — список диалогов из Room;
 *  - [states], [probeProblems], [nicks] — живые данные движка по серверам;
 *  - [selected] / [secondary] — чаты в основной и второй панели (мульти-чат);
 *  - [monitorStatuses] — статусы проверки хостов каталога на вкладке «Мониторинг».
 *
 * Важно про «панели просмотра»: движок должен знать, какой чат открыт на экране,
 * чтобы не считать его сообщения непрочитанными. После сетевого PART/KICK/отказа JOIN
 * движок шлёт событие closedChats — init-коллектор закрывает соответствующий чат в UI.
 *
 * Все методы, меняющие настройки/БД, запускают корутину в viewModelScope (fire-and-forget):
 * UI обновляется реактивно, когда Room/настройки эмитят новые значения.
 */
class MessengerViewModel(
    private val sessionManager: IrcSessionManager,
    private val chatRepository: ChatRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    // История диалогов из Room. WhileSubscribed(5_000) — держим подписку 5 секунд после
    // отписки последнего наблюдателя, чтобы не перечитывать БД при быстрой смене экранов.
    val conversations: StateFlow<List<ConversationEntity>> = chatRepository.allConversations
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    // Пробрасываем StateFlow движка «как есть» — единственный источник правды по подключениям.
    val states: StateFlow<Map<String, ConnectionState>> = sessionManager.states
    val probeProblems: StateFlow<Map<String, List<ProbeAttempt>>> = sessionManager.probeProblems
    val nicks: StateFlow<Map<String, String>> = sessionManager.nicks

    // Основная (левая) панель чата. null — ничего не выбрано.
    private val _selected = MutableStateFlow<ViewingChat?>(null)
    val selected: StateFlow<ViewingChat?> = _selected.asStateFlow()

    /** Second pane of the original multi-chat mode (used when the pinned side chat is turned off). */
    private val _secondary = MutableStateFlow<ViewingChat?>(null)
    val secondary: StateFlow<ViewingChat?> = _secondary.asStateFlow()

    /** Chat currently displayed in the pinned side pane across sections (null when hidden). */
    // Отдельно от _secondary: закреплённый боковой чат сохраняется при переключении вкладок
    // и не сбрасывается так, как это делает вторая панель классического мульти-чата.
    // @Volatile — читается из корутины коллектора closedChats, пишется с главного потока.
    @Volatile
    private var sideViewing: ViewingChat? = null

    /** Reachability of catalog hosts shown in the server monitoring tab. */
    // Карта «хост каталога -> статус проверки»; заполняется refreshMonitor.
    private val _monitorStatuses = MutableStateFlow<Map<String, MonitorStatus>>(emptyMap())
    val monitorStatuses: StateFlow<Map<String, MonitorStatus>> = _monitorStatuses.asStateFlow()
    // Текущая задача массовой проверки — force-обновление отменяет предыдущую.
    private var monitorJob: Job? = null

    init {
        // The engine removed a chat server-side (PART/KICK/JOIN refused): close it if it is open.
        // Коллектор живёт столько же, сколько ViewModel (viewModelScope).
        viewModelScope.launch {
            sessionManager.closedChats.collect { closed ->
                // Забываем чат как «последний, куда писали», чтобы он не стал боковым панелью.
                settingsRepository.clearLastSentChatIf(closed.server, closed.target)
                when {
                    // Закрываем чат в той панели, где он сейчас показан. Порядок веток важен:
                    // сначала основная панель, затем закреплённый боковой чат, и только если
                    // боковая панель не используется — вторая панель мульти-чата.
                    sameChat(_selected.value, closed) -> closePane(closed)
                    sameChat(sideViewing, closed) -> {
                        sideViewing = null
                        syncSecondaryViewing()
                    }
                    sideViewing == null && sameChat(_secondary.value, closed) -> closeSecondary()
                }
            }
        }
    }

    /** Keeps the engine's "second pane" marker on whichever extra pane is actually on screen. */
    // Движок знает только об одном «втором» окне просмотра: если открыт боковой чат — это он,
    // иначе — вторая панель мульти-чата. Вызывается после каждого изменения sideViewing/_secondary.
    private fun syncSecondaryViewing() {
        sessionManager.setSecondaryViewing(sideViewing ?: _secondary.value)
    }

    /** Called by the shell with the chat currently visible in the pinned side pane (or null). */
    // Оболочка сообщает, какой чат реально виден в боковой панели; ранний выход при
    // отсутствии изменений предотвращает лишние вызовы движка и рекомпозицию.
    fun setSideViewing(chat: ViewingChat?) {
        if (sameChat(sideViewing, chat) || (sideViewing == null && chat == null)) return
        sideViewing = chat
        syncSecondaryViewing()
    }

    /** Поток сообщений конкретного чата из Room (наблюдается экраном чата). */
    fun messages(server: String, target: String): Flow<List<MessageEntity>> =
        chatRepository.messages(server, target)

    /**
     * Открывает чат в основной панели и сообщает движку, что пользователь его просматривает
     * (сообщения помечаются прочитанными). Если этот же чат висел во второй панели мульти-чата,
     * вторая панель закрывается, чтобы один чат не показывался дважды.
     */
    fun open(chat: ViewingChat) {
        if (sideViewing == null && sameChat(_secondary.value, chat)) closeSecondary()
        _selected.value = chat
        sessionManager.setViewing(chat.server, chat.target)
    }

    /**
     * Legacy multi-chat (pinned side chat disabled): the first selection fills the left
     * chat pane, the next different chat fills the right one; further selections replace
     * the right pane. Closing a pane via its back arrow promotes the right chat to left.
     */
    fun openInMulti(chat: ViewingChat) {
        val primary = _selected.value
        val second = _secondary.value
        when {
            // Чат уже открыт в любой из панелей — повторный выбор ничего не меняет.
            sameChat(primary, chat) || sameChat(second, chat) -> Unit
            // Правая панель пуста или занята другим чатом — открываем/заменяем её.
            primary == null -> open(chat)
            second == null -> {
                _secondary.value = chat
                syncSecondaryViewing()
            }
            else -> {
                _secondary.value = chat
                syncSecondaryViewing()
            }
        }
    }

    /** Закрывает основную панель и снимает отметку просмотра в движке. */
    fun closeSelected() {
        _selected.value = null
        sessionManager.clearPrimaryViewing()
    }

    /** Закрывает вторую панель (мульти-чата) и синхронизирует отметку движка. */
    fun closeSecondary() {
        _secondary.value = null
        syncSecondaryViewing()
    }

    /** Closes just one pane (back arrow in multi-chat), promoting the right chat if needed. */
    // Логика:
    //  1) если закрываем вторую панель — просто очищаем её;
    //  2) если закрываем не основную панель — ничего не делаем;
    //  3) при закрытии основной панели в режиме мульти-чата (без бокового чата) правый чат
    //     повышается до основного, чтобы пользователь не остался с пустым левым окном.
    fun closePane(chat: ViewingChat) {
        if (sideViewing == null && sameChat(_secondary.value, chat)) {
            closeSecondary()
            return
        }
        if (!sameChat(_selected.value, chat)) return
        val promoted = if (sideViewing == null) _secondary.value else null
        if (promoted == null) {
            closeSelected()
        } else {
            _secondary.value = null
            _selected.value = promoted
            sessionManager.setSecondaryViewing(null)
            sessionManager.setViewing(promoted.server, promoted.target)
        }
    }

    /** Activity went to background: new messages in the open chat should count as unread again. */
    fun pauseViewing() {
        sessionManager.clearViewing()
    }

    /** Activity came back: the selected chat(s) are on screen, so mark them read. */
    fun resumeViewing() {
        _selected.value?.let { sessionManager.setViewing(it.server, it.target) }
        syncSecondaryViewing()
    }

    /** Запрашивает у движка список каналов сервера (LIST); null — сервер не в сети/ошибка. */
    suspend fun listChannels(host: String): List<ChannelListing>? = sessionManager.listChannels(host)

    /**
     * Вступает в канал (ввод может быть с # или без — движок нормализует имя).
     * При успехе открывает/создаёт диалог в Room, делает чат выбранным и возвращает
     * JoinResult.Opened с каноническим именем канала; при ошибке — JoinResult.Invalid.
     */
    suspend fun joinChannel(host: String, input: String): JoinResult {
        // sessionManager.join also opens the conversation under its lifecycle mutex.
        val resolved = sessionManager.join(host, input) ?: return JoinResult.Invalid
        val chat = ViewingChat(host, resolved)
        open(chat)
        return JoinResult.Opened(chat)
    }

    /**
     * Открывает приватный чат с ником (валидируется движком). Создаёт/обновляет запись
     * диалога в Room как приватную и делает чат выбранным. Invalid — если ник некорректен.
     */
    suspend fun joinPrivate(host: String, input: String): JoinResult {
        val nick = sessionManager.validNick(input) ?: return JoinResult.Invalid
        sessionManager.openConversation(host, nick, isPrivate = true)
        val chat = ViewingChat(host, nick)
        open(chat)
        return JoinResult.Opened(chat)
    }

    /** Opens (or focuses) a private conversation; returns the canonical nick or null if invalid. */
    // Не suspend: запись в Room запускается в фоне (viewModelScope), а UI сразу получает ник
    // для скролла/фокуса; open() синхронно переключает панель просмотра.
    fun openPrivate(host: String, input: String): String? {
        val nick = sessionManager.validNick(input) ?: return null
        viewModelScope.launch { sessionManager.openConversation(host, nick, isPrivate = true) }
        open(ViewingChat(host, nick))
        return nick
    }

    /**
     * Отправляет сообщение (action = true — действие /me) через движок.
     * Возвращает true при успешной постановке в отправку. Побочный эффект: при успехе
     * сохраняет чат как «последний, куда писали» — именно он становится закреплённой боковой
     * панелью (см. SettingsPane/боковой чат).
     */
    suspend fun send(chat: ViewingChat, text: String, action: Boolean = false): Boolean {
        val sent = sessionManager.send(chat.server, chat.target, text, action)
        // Remember the chat the user last wrote in: it becomes the pinned side chat.
        if (sent) settingsRepository.saveLastSentChat(chat.server, chat.target)
        return sent
    }

    /** Deletes a message from this device only; other IRC users keep their copies. */
    fun deleteMessage(message: MessageEntity) {
        viewModelScope.launch { chatRepository.deleteMessage(message) }
    }

    /** Pins or unpins a message in the local chat. */
    fun setPinned(message: MessageEntity, pinned: Boolean) {
        viewModelScope.launch { chatRepository.setPinned(message, pinned) }
    }

    /** Leaves the channel (or closes the private chat) and drops its local history. */
    // Для канала пытаемся послать PART (runCatching — ошибка сети не должна мешать удалению
    // локальной истории); для приватного чата PART не нужен. Затем чистим Room, «последний
    // отправленный чат» и закрываем панель(и), где этот чат был открыт.
    suspend fun closeConversation(chat: ViewingChat, isPrivate: Boolean) {
        // One serialized operation: leave (for channels) + delete history under the
        // session manager's conversation mutex, so engine events cannot interleave.
        sessionManager.closeConversation(chat.server, chat.target, isPrivate)
        settingsRepository.clearLastSentChatIf(chat.server, chat.target)
        if (sameChat(_selected.value, chat)) closePane(chat)
        if (sideViewing == null && sameChat(_secondary.value, chat)) closeSecondary()
    }

    /** Переподключает сервер (с новым автопробированием TLS/порта). */
    fun reconnect(host: String) = sessionManager.reconnect(host)

    /** Разрывает соединение с сервером. */
    fun disconnect(host: String) = sessionManager.disconnect(host)

    /** Ручное подключение к хосту на заданный порт с явным выбором TLS (из EndpointDialog). */
    fun connectManual(host: String, port: Int, tls: Boolean) = sessionManager.connectManual(host, port, tls)

    /**
     * Добавляет сервер в настройки. Хост нормализуется (HostFormat.normalizeHost: отбрасывает
     * пробелы/схему/порт и т.п.) и проверяется на дубликат по [existing]. Пустой пароль
     * превращается в null (без пароля). Сохранение асинхронное; результат возвращается сразу,
     * т.к. проверки синхронные.
     */
    fun addServer(input: String, password: String?, existing: Collection<String>): AddServerOutcome {
        val address = HostFormat.parseServerAddress(input) ?: return AddServerOutcome.INVALID
        val host = address.host
        if (host in existing) return AddServerOutcome.EXISTS
        val cleanPassword = password?.takeIf { it.isNotEmpty() }
        viewModelScope.launch { settingsRepository.addServer(host, cleanPassword, address.webSocketUrl) }
        return AddServerOutcome.ADDED
    }

    /** Удаляет сервер из настроек (история чатов при этом не затрагивается). */
    fun removeServer(host: String) {
        viewModelScope.launch { settingsRepository.removeServer(host) }
    }

    /** Сохраняет ник и реальное имя (используется в онбординге и диалоге профиля). */
    fun updateProfile(nick: String, realName: String) {
        viewModelScope.launch { settingsRepository.saveIdentity(nick, realName) }
    }

    /** Возвращает канонический ник или null, если строка не является допустимым IRC-ником. */
    fun validNick(input: String): String? = sessionManager.validNick(input)

    // --- Сеттеры настроек: каждый запускает корутину сохранения в SettingsRepository;
    // UI обновляется из StateFlow настроек, поэтому возвращаемое значение не нужно. ---

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.saveThemeMode(mode) }
    }

    /** Включение/выключение динамических цветов Material You (актуально только на API 31+). */
    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.saveDynamicColor(enabled) }
    }

    /** Ручная кодировка сообщений (когда autoEncoding выключен). */
    fun setEncoding(encoding: MessageEncoding) {
        viewModelScope.launch { settingsRepository.saveEncoding(encoding) }
    }

    /** Акцентный цвет темы (используется, когда динамические цвета выключены/недоступны). */
    fun setAccentColor(color: AccentColor) {
        viewModelScope.launch { settingsRepository.saveAccentColor(color) }
    }

    /** Шумные звуковые уведомления (упоминания/личные сообщения). */
    fun setNoisySounds(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.saveNoisySounds(enabled) }
    }

    /** Автоопределение кодировки входящих сообщений (отключает ручной выбор кодировки). */
    fun setAutoEncoding(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.saveAutoEncoding(enabled) }
    }

    /** Экспериментально: автоматически входить в сохранённые/основные чаты после подключения. */
    fun setAutoJoinChats(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.saveAutoJoinChats(enabled) }
    }

    /** Экспериментально: классический мульти-чат с двумя панелями чата. */
    fun setMultiChat(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.saveMultiChat(enabled) }
    }

    /** Экспериментально: закреплённый боковой чат (альтернатива мульти-чату). */
    fun setSideChat(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.saveSideChat(enabled) }
    }

    /** Глобальное включение белого списка серверов (запрет подключений к хостам вне списка). */
    fun setWhitelistEnabled(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.saveWhitelistEnabled(enabled) }
    }

    /**
     * Probes catalog servers in parallel. Without [force] only hosts that have
     * never been checked yet are probed; [force] re-checks every host.
     *
     * Как устроено: для каждого целевого хоста сразу ставим MonitorStatus.Checking (UI
     * показывает лоадеры), затем в viewModelScope запускаем корутины проверки, ограниченные
     * семафором на 10 одновременных подключений, чтобы не засыпать сеть сотнями сокетов.
     * [force] = true отменяет предыдущую проверку и перепроверяет все хосты; иначе — только
     * те, для которых статуса ещё нет.
     */
    fun refreshMonitor(hosts: List<String>, force: Boolean) {
        // Принудительное обновление прерывает текущий прогон, чтобы не смешивать результаты.
        if (force) monitorJob?.cancel()
        val current = _monitorStatuses.value
        val targets = hosts.filter { host -> force || current[host] == null }
        if (targets.isEmpty()) return
        _monitorStatuses.update { it + targets.associateWith { MonitorStatus.Checking } }
        monitorJob = viewModelScope.launch {
            // Лимит параллельных TCP/TLS-проб — 10 (магическое число подобрано под
            // мобильные сети/батарею: каталог немаленький, а проверка каждого хоста — сокет).
            val semaphore = Semaphore(10)
            coroutineScope {
                targets.forEach { host ->
                    launch {
                        semaphore.withPermit {
                            // ServerMonitor.check блокирующий/долгий — выполняется в корутине;
                            // результат пишем в StateFlow точечным обновлением карты.
                            val status = ServerMonitor.check(host)
                            _monitorStatuses.update { it + (host to status) }
                        }
                    }
                }
            }
        }
    }

    /** Adds a normalised host to the connect whitelist; false when the input is not a host. */
    // Дубликат хоста считается успехом (true), чтобы UI просто очистил поле ввода;
    // список сохраняется целиком (existing + host), а не отдельным add-методом.
    fun addWhitelistHost(input: String, existing: Collection<String>): Boolean {
        val host = HostFormat.normalizeHost(input) ?: return false
        if (host in existing) return true
        viewModelScope.launch { settingsRepository.saveWhitelist(existing + host) }
        return true
    }

    /** Удаляет хост из белого списка (сохраняется список без него). */
    fun removeWhitelistHost(host: String, existing: Collection<String>) {
        viewModelScope.launch { settingsRepository.saveWhitelist(existing - host) }
    }

    /**
     * Сравнивает два чата: сервер должен совпадать точно, а имя канала/ника — без учёта
     * регистра (IRC-каналы и ники регистронезависимы). null не равен ничему.
     */
    private fun sameChat(a: ViewingChat?, b: ViewingChat?): Boolean =
        a != null && b != null && a.server == b.server && a.target.equals(b.target, ignoreCase = true)
}
