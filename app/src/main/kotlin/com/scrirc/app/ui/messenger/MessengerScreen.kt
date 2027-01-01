// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Messenger shell: hosts the Chats, Servers and Monitor tabs, the settings
 * overlay, the shared top bar/search row and the About/Licenses dialogs, and
 * picks the compact (bottom bar, single pane) or expanded (rail, multi-pane)
 * layout from the window width.
 *
 * Entry point: MessengerScreen(container, settings, onLanguagePicked).
 */

/*
 * Файл-оболочка («shell») экрана мессенджера scrIRC.
 *
 * Что отвечает:
 *  - корневая навигация по трём вкладкам (CHATS / SERVERS / MONITOR) и
 *    открытие полноэкранной панели настроек поверх них;
 *  - выбор раскладки по ширине окна: компактная (нижняя NavigationBar, один
 *    пан) или широкая (NavigationRail, два/три пана, multi-chat);
 *  - общая верхняя панель (логотип + поиск + гамбургер-меню), строка поиска,
 *    диалоги «О программе» и лицензий;
 *  - «закреплённый» боковой чат (pinned side chat) на очень широких экранах
 *    и устаревший ручной второй пан (legacy multi-chat);
 *  - жизненный цикл «просмотра чата» (pauseViewing/resumeViewing) для
 *    подавления счётчиков непрочитанного, пока мессенджер на экране.
 *
 * Кто вызывает: MainActivity (корневой composable приложения).
 *
 * Ключевые символы:
 *  - MessengerTab — enum вкладок с ресурсами подписи и иконки;
 *  - MessengerScreen — главный composable (создаёт MessengerViewModel, держит
 *    состояние выбранной вкладки/поиска/диалогов и собирает раскладку);
 *  - MessengerTopBar — общая компактная верхняя панель;
 *  - TopSearchRow — выезжающая строка поиска;
 *  - AboutDialog — диалог «О программе»;
 *  - sameChatRef — регистронезависимое сравнение идентификаторов чатов;
 *  - NavTabIcon — иконка вкладки с бейджем непрочитанного;
 *  - ChatDetail — адаптер ViewingChat -> ChatScreen (вычисляет «мой ник»).
 */
@file:OptIn(ExperimentalMaterial3Api::class)

package com.scrirc.app.ui.messenger

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.scrirc.app.AppContainer
import com.scrirc.app.BuildConfig
import com.scrirc.app.R
import com.scrirc.app.data.AppSettings
import com.scrirc.app.data.ConversationEntity
import com.scrirc.app.i18n.AppLanguage
import com.scrirc.app.irc.ViewingChat
import com.scrirc.app.ui.common.SystemBarAppearance
import com.scrirc.engine.ConnectionState

/**
 * Top-level destinations of the messenger shell.
 *
 * Вкладки верхнего уровня оболочки мессенджера. Порядок объявления задаёт
 * порядок элементов в NavigationBar / NavigationRail.
 *
 * @property labelRes строковый ресурс подписи вкладки.
 * @property iconRes ресурс векторной иконки вкладки.
 */
internal enum class MessengerTab(val labelRes: Int, val iconRes: Int) {
    CHATS(R.string.tab_chats, R.drawable.ic_forum),
    SERVERS(R.string.tab_servers, R.drawable.ic_dns),
    MONITOR(R.string.tab_monitor, R.drawable.ic_monitor),
}

/**
 * Material You messenger shell. Compact windows get bottom navigation with a
 * single pane (the open chat replaces the tabs full screen); wide windows
 * (>= 720dp) get a navigation rail and a two-pane chats layout.
 *
 * Every list screen has a compact top bar with the scrIRC logo/name on the left
 * and search + hamburger menu on the right. Settings moved into that menu; the
 * third bottom-nav destination is the server monitoring catalog.
 *
 * With Multi-chat on a huge window (>= 1000dp) the last chat where the user
 * sent a message is pinned to the right side of every section; the "Last chat
 * in the sidebar" setting hides it and falls back to the manual two-chat layout
 * in the Chats tab.
 *
 * @param container DI-контейнер приложения: отсюда берутся sessionManager,
 *   chatRepository и settingsRepository для фабрики MessengerViewModel.
 * @param settings текущие настройки пользователя (приходят из MainActivity как
 *   состояние); от них зависят раскладка multi-chat/sideChat и флаги панелей.
 * @param onLanguagePicked колбэк смены языка интерфейса, прокидывается в
 *   SettingsPane.
 *
 * Побочные эффекты/состояния:
 *  - создаёт (или переиспользует по key = "messenger") MessengerViewModel;
 *  - подписывает LifecycleEventObserver: ON_STOP -> pauseViewing(), ON_START ->
 *    resumeViewing(), а в onDispose снимает наблюдателя и вызывает pauseViewing();
 *  - держит rememberSaveable-состояние вкладки, поиска и диалогов (переживает
 *    поворот/пересоздание Activity);
 *  - LaunchedEffect закрывает второй пан при выключении multi-chat и сообщает
 *    ViewModel о смене закреплённого бокового чата.
 */
@Composable
fun MessengerScreen(
    container: AppContainer,
    settings: AppSettings,
    onLanguagePicked: (AppLanguage) -> Unit,
) {
    // --- ViewModel и потоки состояния ---
    // key = "messenger" фиксирует один экземпляр VM на оболочку, чтобы он не
    // пересоздавался при рекомпозициях и переключении вкладок.
    val viewModel: MessengerViewModel = viewModel(
        key = "messenger",
        factory = viewModelFactory {
            initializer {
                MessengerViewModel(
                    sessionManager = container.sessionManager,
                    chatRepository = container.chatRepository,
                    settingsRepository = container.settingsRepository,
                )
            }
        },
    )

    // Подписка на потоки VM с учётом жизненного цикла (сборка приостанавливается
    // в фоне). Состояния: список диалогов, статусы соединений по серверам,
    // проблемы проверки серверов, кэш ников, выбранный чат и второй пан.
    val conversations by viewModel.conversations.collectAsStateWithLifecycle()
    val states by viewModel.states.collectAsStateWithLifecycle()
    val probeProblems by viewModel.probeProblems.collectAsStateWithLifecycle()
    val nicks by viewModel.nicks.collectAsStateWithLifecycle()
    val selected by viewModel.selected.collectAsStateWithLifecycle()
    val secondary by viewModel.secondary.collectAsStateWithLifecycle()
    val monitorStatuses by viewModel.monitorStatuses.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    // --- Системные бары: светлые/тёмные иконки по яркости surface ---
    val darkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    SystemBarAppearance(lightIcons = darkSurface)

    // Only suppress unread counters while the messenger is actually on screen.
    // «Просмотр чата» подавляет счётчики непрочитанного только пока экран
    // реально видим: при уходе в фон (ON_STOP) ставим паузу, при возврате
    // (ON_START) возобновляем; onDispose отписывает наблюдателя и ставит паузу.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.pauseViewing()
                Lifecycle.Event.ON_START -> viewModel.resumeViewing()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.pauseViewing()
        }
    }

    // --- Локальное UI-состояние (переживает пересоздание Activity) ---
    // Вкладка хранится строкой (name), т.к. enum не всегда кладётся в Bundle напрямую.
    var tabName by rememberSaveable { mutableStateOf(MessengerTab.CHATS.name) }
    val tab = MessengerTab.valueOf(tabName)
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }
    val widthDp = LocalConfiguration.current.screenWidthDp
    // Breakpoints: >= 720dp switches to the NavigationRail layout; the multi-chat
    // experiment only applies from >= 1000dp; sideChat pins the last-sent chat
    // instead of using the legacy manual second pane.
    val expanded = widthDp >= 720
    val multiActive = settings.multiChat && expanded && widthDp >= 1000
    val sideChatMode = multiActive && settings.sideChat
    // Суммарный бейдж непрочитанного показывается только на вкладке Chats.
    val totalUnread = conversations.sumOf { it.unreadCount }

    // Переключение вкладки сбрасывает настройки и поиск, чтобы не тащить
    // открытую строку поиска/оверлей в другой раздел.
    val selectTab: (MessengerTab) -> Unit = { item ->
        tabName = item.name
        showSettings = false
        searchOpen = false
        searchQuery = ""
    }
    val openSettings: () -> Unit = {
        showSettings = true
        searchOpen = false
        searchQuery = ""
    }

    // Turning the experiment off (or leaving a huge-screen layout) drops the legacy second pane.
    LaunchedEffect(multiActive) {
        if (!multiActive) viewModel.closeSecondary()
    }

    // --- Выбранный (основной) чат и его модель из Room ---
    // selected — ViewingChat (server+target) из VM; conversation ищется в списке
    // диалогов регистронезависимо по target, чтобы подставить title/topic/isPrivate.
    val selectedChat = selected
    val selectedConversation = selectedChat?.let { sel ->
        conversations.firstOrNull { it.server == sel.server && it.target.equals(sel.target, ignoreCase = true) }
    }
    val selectedIsPrivate = selectedChat?.let { sel ->
        selectedConversation?.isPrivate ?: !looksLikeChannelName(sel.target)
    } ?: false

    // --- Закреплённый боковой чат (sideChat) ---
    // The last chat where the user sent a message is pinned to the side across all sections.
    // Последний чат, куда пользователь отправлял сообщение, запоминается в настройках
    // (lastSentServer/lastSentTarget) и закрепляется справа во всех разделах.
    val pinnedChat = remember(settings.lastSentServer, settings.lastSentTarget) {
        if (settings.lastSentServer.isNotBlank() && settings.lastSentTarget.isNotBlank()) {
            ViewingChat(settings.lastSentServer, settings.lastSentTarget)
        } else {
            null
        }
    }
    val pinnedConversation = pinnedChat?.let { pin ->
        conversations.firstOrNull { it.server == pin.server && it.target.equals(pin.target, ignoreCase = true) }
    }
    // Итоговый боковой чат: только в режиме sideChatMode и только если диалог
    // ещё существует в списке. В Chats-вкладке не дублируем тот же чат, что уже
    // открыт в основном пане справа (сравнение через sameChatRef).
    val sideChat = when {
        !sideChatMode || pinnedChat == null || pinnedConversation == null -> null
        // In the Chats tab the pinned chat is only shown beside a *different* selected chat.
        !showSettings && tab == MessengerTab.CHATS && selectedChat != null && sameChatRef(pinnedChat, selectedChat) -> null
        else -> pinnedChat
    }
    val sideIsPrivate = sideChat?.let { sel ->
        pinnedConversation?.isPrivate ?: !looksLikeChannelName(sel.target)
    } ?: false

    // Сообщаем VM, какой чат сейчас виден в боковом панe (для подавления
    // непрочитанного). При выключенном sideChatMode передаём null.
    LaunchedEffect(sideChatMode, sideChat?.server, sideChat?.target) {
        viewModel.setSideViewing(if (sideChatMode) sideChat else null)
    }

    // Legacy manual multi-chat second pane (only when the pinned side chat is disabled).
    // Устаревший ручной второй пан: пользователь сам выбирает два чата в
    // Chats-вкладке; доступен только на широких экранах (>= 1000dp) и лишь
    // когда pinned-боковой чат выключен настройкой sideChat.
    val legacyMulti = multiActive && !settings.sideChat
    val secondChat = if (legacyMulti) secondary else null
    val secondConversation = secondChat?.let { sel ->
        conversations.firstOrNull { it.server == sel.server && it.target.equals(sel.target, ignoreCase = true) }
    }
    val secondIsPrivate = secondChat?.let { sel ->
        secondConversation?.isPrivate ?: !looksLikeChannelName(sel.target)
    } ?: false

    // Search only exists for Chats and Monitor; Servers and Settings hide the row.
    // Строка поиска показывается только для Chats и Monitor и не в настройках;
    // иконка-лупа в верхней панели тоже скрывается там, где поиск не поддержан.
    val searchVisible = searchOpen && !showSettings && (tab == MessengerTab.CHATS || tab == MessengerTab.MONITOR)
    val searchHint = stringResource(
        if (tab == MessengerTab.MONITOR) R.string.monitor_search_hint else R.string.chats_search_hint,
    )
    val onSearchClick: () -> Unit = {
        if (searchOpen) {
            searchOpen = false
            searchQuery = ""
        } else {
            searchOpen = true
        }
    }
    val topBar: @Composable () -> Unit = {
        MessengerTopBar(
            showSearch = !showSettings && (tab == MessengerTab.CHATS || tab == MessengerTab.MONITOR),
            onSearchClick = onSearchClick,
            onSettings = openSettings,
            onAbout = { showAbout = true },
            onLicenses = { showLicenses = true },
        )
    }

    // ===================== ВЕТКА 1: РАСШИРЕННАЯ РАСКЛАДКА (>= 720dp) =====================
    if (expanded) {
        // Reserve ~80dp for the navigation rail; the pinned side chat takes ~32% of the
        // remaining width but stays between 300dp and 680dp so neither pane collapses.
        // 80dp — типичная ширина NavigationRail; 32% от остатка, но с зажимом
        // в [300..680]dp, чтобы боковой пан не сжимался и не растягивался чрезмерно.
        val workspaceDp = (widthDp - 80).coerceAtLeast(0)
        val sideWidth: Dp = (workspaceDp * 0.32f).coerceIn(300f, 680f).dp
        // List pane grows at wider windows; multi-chat needs more room for the second pane.
        // Ширина списка диалогов: в multi-chat на очень широких (>= 1500dp) — 360dp,
        // иначе 280dp (освобождаем место второму пану); без multi-chat — 360dp от
        // 840dp и 300dp на планшетах поменьше.
        val listWidth: Dp = when {
            multiActive -> if (widthDp >= 1500) 360.dp else 280.dp
            widthDp >= 840 -> 360.dp
            else -> 300.dp
        }
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding),
            ) {
                // --- Шапка: верхняя панель и (опционально) строка поиска ---
                topBar()
                if (searchVisible) {
                    TopSearchRow(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        hint = searchHint,
                        onClose = {
                            searchOpen = false
                            searchQuery = ""
                        },
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    // --- Навигация: левый рейл с вкладками и бейджем непрочитанного ---
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        // Небольшой верхний отступ, чтобы иконки не прилипали к шапке.
                        Spacer(Modifier.height(8.dp))
                        MessengerTab.entries.forEach { item ->
                            NavigationRailItem(
                                selected = !showSettings && tab == item,
                                onClick = { selectTab(item) },
                                icon = { NavTabIcon(item = item, unread = totalUnread) },
                                label = { Text(stringResource(item.labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                alwaysShowLabel = true,
                            )
                        }
                    }
                    // --- Рабочая область: основной пан(ы) + закреплённый боковой пан ---
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        // Основной пан: настройки либо содержимое активной вкладки.
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        ) {
                            if (showSettings) {
                                SettingsPane(
                                    settings = settings,
                                    viewModel = viewModel,
                                    snackbarHostState = snackbarHostState,
                                    onLanguagePicked = onLanguagePicked,
                                    onBack = { showSettings = false },
                                )
                            } else {
                                // --- Вкладки: Chats (список + чат(ы)), Servers, Monitor ---
                                when (tab) {
                                    MessengerTab.CHATS -> {
                                        Row(Modifier.fillMaxSize()) {
                                            // Левая колонка — список диалогов.
                                            ChatListPane(
                                                conversations = conversations,
                                                states = states,
                                                settings = settings,
                                                selected = selectedChat,
                                                searchQuery = searchQuery,
                                                viewModel = viewModel,
                                                snackbarHostState = snackbarHostState,
                                                onOpen = { conversation ->
                                                    val chat = ViewingChat(conversation.server, conversation.target)
                                                    // В legacy multi-chat клик по диалогу сам решает,
                                                    // в какой из двух панов его открыть (openInMulti);
                                                    // иначе — в единственный основной пан.
                                                    if (legacyMulti) viewModel.openInMulti(chat) else viewModel.open(chat)
                                                },
                                                modifier = Modifier
                                                    .width(listWidth)
                                                    .fillMaxHeight(),
                                            )
                                            VerticalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                                            // Правый(ые) пан(ы): либо два ручных чата (legacy multi-chat),
                                            // либо один основной чат (с пустым состоянием, если не выбран).
                                            if (legacyMulti) {
                                                Row(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .fillMaxHeight(),
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .fillMaxHeight(),
                                                    ) {
                                                        if (selectedChat == null) {
                                                            EmptyState(
                                                                iconRes = R.drawable.ic_forum,
                                                                title = stringResource(R.string.chat_pick_title),
                                                                body = stringResource(R.string.chat_pick_body),
                                                            )
                                                        } else {
                                                            ChatDetail(
                                                                viewModel = viewModel,
                                                                chat = selectedChat,
                                                                conversation = selectedConversation,
                                                                isPrivate = selectedIsPrivate,
                                                                fallbackNick = settings.nick,
                                                                nicks = nicks,
                                                                states = states,
                                                                snackbarHostState = snackbarHostState,
                                                                onBack = { viewModel.closePane(selectedChat) },
                                                            )
                                                        }
                                                    }
                                                    VerticalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                                                    Box(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .fillMaxHeight(),
                                                    ) {
                                                        if (secondChat == null) {
                                                            EmptyState(
                                                                iconRes = R.drawable.ic_forum,
                                                                title = stringResource(R.string.chat_pick_second_title),
                                                                body = stringResource(R.string.chat_pick_second_body),
                                                            )
                                                        } else {
                                                            ChatDetail(
                                                                viewModel = viewModel,
                                                                chat = secondChat,
                                                                conversation = secondConversation,
                                                                isPrivate = secondIsPrivate,
                                                                fallbackNick = settings.nick,
                                                                nicks = nicks,
                                                                states = states,
                                                                snackbarHostState = snackbarHostState,
                                                                onBack = { viewModel.closePane(secondChat) },
                                                            )
                                                        }
                                                    }
                                                }
                                            } else {
                                                // Обычный (не legacy) режим: один основной пан чата.
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .fillMaxHeight(),
                                                ) {
                                                    if (selectedChat == null) {
                                                        EmptyState(
                                                            iconRes = R.drawable.ic_forum,
                                                            title = stringResource(R.string.chat_pick_title),
                                                            body = stringResource(R.string.chat_pick_body),
                                                        )
                                                    } else {
                                                        ChatDetail(
                                                            viewModel = viewModel,
                                                            chat = selectedChat,
                                                            conversation = selectedConversation,
                                                            isPrivate = selectedIsPrivate,
                                                            fallbackNick = settings.nick,
                                                            nicks = nicks,
                                                            states = states,
                                                            snackbarHostState = snackbarHostState,
                                                            // With the pinned side pane the main chat can be closed
                                                            // independently; without it this is the only chat pane.
                                                            // Кнопка «назад» показывается только рядом с pinned-боковым
                                                            // паном: основной чат можно закрыть, а при отсутствии
                                                            // бокового пана это единственный чат и закрывать его незачем.
                                                            onBack = if (sideChatMode) {
                                                                { viewModel.closeSelected() }
                                                            } else {
                                                                null
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    MessengerTab.SERVERS -> ServersPane(
                                        settings = settings,
                                        states = states,
                                        probeProblems = probeProblems,
                                        viewModel = viewModel,
                                        snackbarHostState = snackbarHostState,
                                    )

                                    MessengerTab.MONITOR -> MonitorPane(
                                        settings = settings,
                                        statuses = monitorStatuses,
                                        viewModel = viewModel,
                                        snackbarHostState = snackbarHostState,
                                        query = searchQuery,
                                    )
                                }
                            }
                        }
                        // Pinned side pane: shown across all sections and stays open even
                        // when a chat is opened in the main pane; no back button.
                        // Закреплённый боковой пан: виден во всех разделах (включая настройки,
                        // Servers, Monitor), переживает открытие другого чата в основном пане;
                        // onBack = null => кнопка возврата не рисуется.
                        if (sideChat != null) {
                            VerticalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
                            Box(
                                modifier = Modifier
                                    .width(sideWidth)
                                    .fillMaxHeight(),
                            ) {
                                ChatDetail(
                                    viewModel = viewModel,
                                    chat = sideChat,
                                    conversation = pinnedConversation,
                                    isPrivate = sideIsPrivate,
                                    fallbackNick = settings.nick,
                                    nicks = nicks,
                                    states = states,
                                    snackbarHostState = snackbarHostState,
                                    onBack = null,
                                )
                            }
                        }
                    }
                }
            }
        }
    } else {
        // ===================== ВЕТКА 2: КОМПАКТНАЯ РАСКЛАДКА (< 720dp) =====================
        // Compact layout: bottom NavigationBar and a single pane; an open chat replaces
        // the Scaffold full screen (including tabs and bottom bar).
        // Открытый чат (во вкладке Chats) рендерится вместо всего Scaffold, т.е.
        // занимает экран целиком — без нижней навигации и верхней панели.
        val chatOpen = !showSettings && tab == MessengerTab.CHATS && selectedChat != null
        // Нужны для BackHandler: скрыть клавиатуру (imeVisible) и понять, какой
        // системный Back перехватываем раньше Activity.
        val keyboardController = LocalSoftwareKeyboardController.current
        val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        // Системная «Назад» должна закрывать открытый чат (а при открытой клавиатуре —
        // сначала её), иначе выход из приложения теряет состояние списка.
        BackHandler(enabled = chatOpen) {
            if (imeVisible) keyboardController?.hide() else viewModel.closeSelected()
        }
        // Settings overlay consumes back before the activity handles it.
        // Оверлей настроек перехватывает Back раньше Activity: закрываем его.
        BackHandler(enabled = showSettings) {
            showSettings = false
        }
        if (chatOpen) {
            // --- Экран открытого чата (полноэкранно, без табов/нижней панели) ---
            ChatDetail(
                viewModel = viewModel,
                chat = selectedChat,
                conversation = selectedConversation,
                isPrivate = selectedIsPrivate,
                fallbackNick = settings.nick,
                nicks = nicks,
                states = states,
                snackbarHostState = snackbarHostState,
                onBack = { viewModel.closeSelected() },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            // --- Оболочка списков: Scaffold с шапкой, поиском и нижней навигацией ---
            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.surface,
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                topBar = {
                    // statusBarsPadding внутри topBar: фон не залезает под системную строку,
                    // а сама шапка и строка поиска идут одной колонкой.
                    Column(Modifier.statusBarsPadding()) {
                        topBar()
                        if (searchVisible) {
                            TopSearchRow(
                                query = searchQuery,
                                onQueryChange = { searchQuery = it },
                                hint = searchHint,
                                onClose = {
                                    searchOpen = false
                                    searchQuery = ""
                                },
                            )
                        }
                    }
                },
                bottomBar = {
                    // Settings is a full-screen overlay without the bottom bar.
                    // В настройках нижнюю навигацию скрываем: это полноэкранный оверлей.
                    if (!showSettings) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            MessengerTab.entries.forEach { item ->
                                NavigationBarItem(
                                    selected = tab == item,
                                    onClick = { selectTab(item) },
                                    icon = { NavTabIcon(item = item, unread = totalUnread) },
                                    label = { Text(stringResource(item.labelRes), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                // --- Содержимое: настройки либо текущая вкладка ---
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding),
                ) {
                    if (showSettings) {
                        SettingsPane(
                            settings = settings,
                            viewModel = viewModel,
                            snackbarHostState = snackbarHostState,
                            onLanguagePicked = onLanguagePicked,
                            onBack = { showSettings = false },
                        )
                    } else {
                        when (tab) {
                            MessengerTab.CHATS -> ChatListPane(
                                conversations = conversations,
                                states = states,
                                settings = settings,
                                selected = selectedChat,
                                searchQuery = searchQuery,
                                viewModel = viewModel,
                                snackbarHostState = snackbarHostState,
                                onOpen = { viewModel.open(ViewingChat(it.server, it.target)) },
                            )

                            MessengerTab.SERVERS -> ServersPane(
                                settings = settings,
                                states = states,
                                probeProblems = probeProblems,
                                viewModel = viewModel,
                                snackbarHostState = snackbarHostState,
                            )

                            MessengerTab.MONITOR -> MonitorPane(
                                settings = settings,
                                statuses = monitorStatuses,
                                viewModel = viewModel,
                                snackbarHostState = snackbarHostState,
                                query = searchQuery,
                            )
                        }
                    }
                }
            }
        }
    }

    // --- Глобальные диалоги поверх обеих раскладок ---
    if (showAbout) {
        AboutDialog(onDismiss = { showAbout = false })
    }
    if (showLicenses) {
        LicensesDialog(onDismiss = { showLicenses = false })
    }
}

/**
 * Compact global top bar shared by all tabs: scrIRC logo + name on the left,
 * a search toggle (only when [showSearch]) and a hamburger menu on the right
 * opening Settings, About and Licenses.
 *
 * Используется в обеих раскладках MessengerScreen (напрямую в expanded и внутри
 * Scaffold.topBar в compact).
 *
 * @param showSearch показывать ли иконку-лупу (только Chats/Monitor и не в настройках).
 * @param onSearchClick переключение строки поиска (открыть/закрыть).
 * @param onSettings открыть полноэкранные настройки.
 * @param onAbout открыть диалог «О программе».
 * @param onLicenses открыть диалог лицензий.
 */
@Composable
private fun MessengerTopBar(
    showSearch: Boolean,
    onSearchClick: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    onLicenses: () -> Unit,
) {
    // Локальное состояние выпадающего меню «гамбургера» (не сохраняется между
    // пересозданиями — при повороте меню просто закроется).
    var menuOpen by remember { mutableStateOf(false) }
    // --- Панель: фиксированная высота 58dp, логотип слева, действия справа ---
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(58.dp)
            .padding(start = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Логотип: тёмный скруглённый квадрат 34dp с фирменным цветом фона
        // иконки (0xFF171A2B — не из темы, чтобы логотип одинаково выглядел в
        // светлой и тёмной теме); foreground масштабируется 1.3x, т.к. в
        // adaptive-иконке много внутренних полей.
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = Color(0xFF171A2B),
            modifier = Modifier.size(34.dp),
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(scaleX = 1.3f, scaleY = 1.3f),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            // weight(1f) прижимает иконки действий к правому краю.
            modifier = Modifier.weight(1f),
        )
        // Иконка поиска показывается только на вкладках с поиском.
        if (showSearch) {
            IconButton(onClick = onSearchClick) {
                Icon(
                    painter = painterResource(R.drawable.ic_search),
                    contentDescription = stringResource(R.string.chats_search_hint),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        // --- Гамбургер-меню (Settings / About / Licenses) ---
        // Box нужен, чтобы DropdownMenu был привязан к позиции кнопки.
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(
                    painter = painterResource(R.drawable.ic_menu),
                    contentDescription = stringResource(R.string.chat_list_menu),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { menuOpen = false },
            ) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_settings)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_settings), contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onSettings()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_about)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_info), contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onAbout()
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_licenses)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_license), contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onLicenses()
                    },
                )
            }
        }
    }
}

/**
 * Slim search field revealed by the top-bar magnifier button; requests focus
 * as soon as it appears. The trailing close button is context-sensitive: it
 * clears the query while text is present, and closes the search row only once
 * the field is already empty.
 *
 * Показывается в MessengerScreen под топбаром, когда searchVisible == true.
 *
 * @param query текущий текст запроса (поднят в MessengerScreen, общий для
 *   ChatListPane/MonitorPane).
 * @param onQueryChange колбэк изменения текста.
 * @param hint подсказка-плейсхолдер (зависит от активной вкладки).
 * @param onClose закрыть строку поиска (вызывается крестиком при пустом поле).
 *
 * Побочные эффекты: при появлении запрашивает фокус (LaunchedEffect(Unit) +
 * runCatching, т.к. requestFocus может бросить, если поле ещё не прикреплено).
 */
@Composable
private fun TopSearchRow(
    query: String,
    onQueryChange: (String) -> Unit,
    hint: String,
    onClose: () -> Unit,
) {
    // --- Фокус и клавиатура ---
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) {
        // Автофокус при первом показе строки; runCatching страхует от гонки
        // с прикреплением узла к композиции.
        runCatching { focusRequester.requestFocus() }
    }
    // --- Поле «пилюля»: скругление CircleShape, высота 46dp ---
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .height(46.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 14.dp, end = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                // Плейсхолдер рисуется под BasicTextField, только пока запрос пуст
                // (у BasicTextField нет встроенного placeholder).
                if (query.isEmpty()) {
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    // ImeAction.Search + скрытие клавиатуры по нажатию «Поиск»;
                    // фильтрация при этом идёт уже по мере ввода (onValueChange).
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester),
                )
            }
            // Контекстная кнопка закрытия: первый тап очищает текст, второй
            // (уже при пустом поле) закрывает строку поиска.
            IconButton(
                onClick = {
                    if (query.isNotEmpty()) {
                        onQueryChange("")
                    } else {
                        onClose()
                    }
                },
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(
                        if (query.isNotEmpty()) R.string.dialog_cancel else R.string.search_close,
                    ),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

/**
 * About dialog: logo, app name, version from BuildConfig.VERSION_NAME and the short description.
 *
 * Диалог «О программе», открывается из гамбургер-меню MessengerTopBar.
 *
 * @param onDismiss закрыть диалог (крестик/тап вне окна/кнопка «Закрыть»).
 */
@Composable
private fun AboutDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            // Логотип 52dp: тот же фирменный тёмный фон и масштаб 1.3x, что и в шапке.
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF171A2B),
                modifier = Modifier.size(52.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_launcher_foreground),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(scaleX = 1.3f, scaleY = 1.3f),
                )
            }
        },
        title = { Text(stringResource(R.string.about_title)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                // Version comes from the generated BuildConfig, not a hardcoded string.
                Text(
                    text = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
                )
                Text(
                    text = stringResource(R.string.settings_about_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.about_close))
            }
        },
    )
}

/**
 * Case-insensitive chat identity check for the screen-level pinned/selected comparisons.
 *
 * Сравнивает два ViewingChat по серверу (точно) и target (без учёта регистра;
 * IRC-имена каналов и ников регистронезависимы). Нужна для проверки, не
 * совпадает ли закреплённый боковой чат с уже выбранным основным, чтобы не
 * показывать один и тот же чат дважды.
 */
private fun sameChatRef(a: ViewingChat?, b: ViewingChat?): Boolean =
    a != null && b != null && a.server == b.server && a.target.equals(b.target, ignoreCase = true)

/**
 * Tab icon with the Material 3 unread badge on the Chats destination.
 *
 * @param item вкладка, чью иконку рисуем.
 * @param unread суммарное число непрочитанных сообщений; бейдж показывается
 *   только на вкладке CHATS и только при unread > 0 (свыше 99 — «99+»).
 */
@Composable
private fun NavTabIcon(item: MessengerTab, unread: Int) {
    BadgedBox(
        badge = {
            if (item == MessengerTab.CHATS && unread > 0) {
                // Ограничение ширины бейджа: от 100 и выше показываем «99+».
                Badge { Text(if (unread > 99) "99+" else unread.toString()) }
            }
        },
    ) {
        Icon(painterResource(item.iconRes), contentDescription = null)
    }
}

/**
 * Thin adapter mapping a [ViewingChat] to ChatScreen, resolving "my nick" from connection state, cache or settings fallback.
 *
 * Тонкая обёртка: один раз вычисляет «мой ник» для сервера чата и пробрасывает
 * все параметры в ChatScreen. Используется в MessengerScreen для основного пана,
 * второго пана legacy multi-chat, pinned-бокового пана и полноэкранного чата
 * компактной раскладки.
 *
 * @param viewModel общий MessengerViewModel (чат, отправка, закрепление и т.п.).
 * @param chat открываемый чат (сервер + канал/ник).
 * @param conversation запись из Room, если она уже есть (title/topic/isPrivate).
 * @param isPrivate личный ли это диалог.
 * @param fallbackNick запасной ник из настроек (settings.nick).
 * @param nicks кэш ников по серверам (на случай, когда state не Connected).
 * @param states статусы соединений по серверам.
 * @param snackbarHostState общий снекбар-хост.
 * @param onBack колбэк закрытия/возврата или null — кнопка «назад» не рисуется.
 * @param modifier модификатор для ChatScreen.
 */
@Composable
private fun ChatDetail(
    viewModel: MessengerViewModel,
    chat: ViewingChat,
    conversation: ConversationEntity?,
    isPrivate: Boolean,
    fallbackNick: String,
    nicks: Map<String, String>,
    states: Map<String, ConnectionState>,
    snackbarHostState: SnackbarHostState,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val state = states[chat.server]
    // Приоритет источников «моего ника»: живое состояние Connected -> кэш
    // ников по серверу -> ник из настроек.
    val myNick = (state as? ConnectionState.Connected)?.nick ?: nicks[chat.server] ?: fallbackNick
    ChatScreen(
        chat = chat,
        conversation = conversation,
        isPrivate = isPrivate,
        myNick = myNick,
        state = state,
        viewModel = viewModel,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        modifier = modifier,
    )
}
