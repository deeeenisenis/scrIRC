// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл экрана одного чата (канал или личная переписка): лента сообщений
 * поверх лавового фона, шапка с названием/топиком/статусом сервера, полоса
 * закреплённых сообщений, поле ввода с быстрым эмодзи-пикером, контекстные
 * действия по долгому нажатию на сообщение, диалоги удаления и выхода/закрытия.
 *
 * Кто вызывает: MessengerScreen.kt через адаптер ChatDetail (основной пан,
 * второй пан legacy multi-chat, pinned-боковой пан и полноэкранный режим
 * компактной раскладки).
 *
 * Ключевые символы:
 *  - QUICK_EMOJI — константный список 96 эмодзи для быстрого пикера;
 *  - ChatScreen — корневой composable чата: подписка на поток сообщений,
 *    отправка/команды, скролл, шиты действий, диалоги;
 *  - PinnedBar — верхняя полоса с самым свежим закреплённым сообщением;
 *  - EmojiPickerPanel — сетка быстрых эмодзи под лентой;
 *  - MessageActionsSheet / MessageActionRow — шит действий (ответ, пин, удаление);
 *  - ChatInputRow — «пилюля» ввода с кнопками эмодзи и отправки;
 *  - MessageItem — отрисовка одного сообщения (NOTICE-плашка или пузырь).
 */
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.scrirc.app.ui.messenger

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.scrirc.app.R
import com.scrirc.app.data.ConversationEntity
import com.scrirc.app.data.MessageEntity
import com.scrirc.app.data.MessageKind
import com.scrirc.app.irc.ViewingChat
import com.scrirc.app.ui.common.formatTime
import com.scrirc.engine.ConnectionState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Quick emoji row shown by the emoji button next to Send.
 *
 * Плоский список из 96 эмодзи (12 рядов по 8), который рисует EmojiPickerPanel
 * в адаптивной сетке. Выбранные эмодзи вставляются прямо в текст и уходят на
 * сервер как обычные Unicode-символы (в wire-тегах scrIRC).
 */
private val QUICK_EMOJI = listOf(
    "😀", "😁", "😂", "🤣", "😊", "😍", "😘", "😎",
    "🤔", "🙃", "😅", "😭", "😡", "😱", "🤯", "🥳",
    "👍", "👎", "👌", "🙏", "👏", "🤝", "💪", "🤗",
    "❤️", "💔", "🔥", "✨", "🎉", "💯", "😴", "😉",
    "😇", "🙂", "😐", "😬", "🙄", "😮", "😢", "🤤",
    "😋", "😜", "🤪", "🥺", "😤", "👀", "💀", "🤖",
    "👻", "🎃", "🌚", "🌝", "☕", "🍺", "🍕", "🎮",
    "⚽", "🚀", "⚡", "🌈", "☀️", "🌙", "❄️", "✅",
    "❌", "⚠️", "❓", "❗", "💬", "📌", "🔗", "📎",
    "🎵", "🔔", "🔒", "🌟", "🏆", "🥇", "💎", "🍀",
    "🐱", "🐶", "🦊", "🐻", "🦄", "🐧", "🐸", "🦖",
    "🌍", "🇷🇺", "😄", "🥲", "🤨", "😏", "😌", "🫡",
)

/**
 * One conversation: messages from Room (with optimistic own PMs and server
 * notices), a Material You top bar and a pill input that understands the
 * messenger-style slash commands from [ChatCommands]. Long-press on a message
 * offers Reply (@nick), Pin/Unpin and Delete-for-me; the emoji button opens a
 * quick picker whose emoji travel as scrIRC wire tags.
 *
 * @param chat идентификатор чата (сервер + target) в представлении движка.
 * @param conversation запись диалога из Room (title/topic/last…), может быть null
 *   для ещё не сохранённого чата — тогда заголовком служит chat.target.
 * @param isPrivate личная переписка (меняет заголовок, иконки, тексты диалогов
 *   и правило «не показывать ник отправителя»).
 * @param myNick текущий ник пользователя на этом сервере (определяет «свои»
 *   сообщения — выравнивание вправо и возможность удаления).
 * @param state состояние соединения сервера (для подзаголовка и индикации).
 * @param viewModel VM оболочки: отправка, открытие ЛС, пин, удаление, закрытие.
 * @param snackbarHostState общий снекбар-хост для ошибок отправки/команд.
 * @param onBack колбэк кнопки «назад» или null (в pinned-пане и в единственном
 *   пане широкой раскладки кнопка скрыта).
 * @param modifier модификатор корневого Scaffold.
 *
 * Состояния/побочные эффекты:
 *  - messagesFlow пересоздаётся при смене чата и собирается с учётом lifecycle;
 *  - input и emojiOpen сохраняются отдельно для каждого чата (ключи
 *    chat.server/chat.target), confirmClose — общий rememberSaveable;
 *  - LaunchedEffect(messages.size) и LaunchedEffect(imeBottom) докручивают
 *    ленту к последнему сообщению при новых сообщениях и открытии клавиатуры;
 *  - LaunchedEffect(actionMessage, pendingReply) вставляет @ник после закрытия
 *    шита действий и открывает клавиатуру (с задержкой 180 мс);
 *  - локальные функции submit/sendNow/closeNow/showError парсят слэш-команды
 *    (ChatCommands) и вызывают корутины ViewModel.
 */
@Composable
internal fun ChatScreen(
    chat: ViewingChat,
    conversation: ConversationEntity?,
    isPrivate: Boolean,
    myNick: String,
    state: ConnectionState?,
    viewModel: MessengerViewModel,
    snackbarHostState: SnackbarHostState,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    // --- Поток сообщений текущего чата ---
    // Flow привязан к паре (server, target): при переключении чата remember
    // создаёт новый, collectAsStateWithLifecycle переподписывается. initialValue —
    // пустой список, пока Room не отдал первый снапшот.
    val messagesFlow = remember(chat.server, chat.target) { viewModel.messages(chat.server, chat.target) }
    val messages by messagesFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    // --- Инструменты UI: скролл, корутины, фокус, клавиатура, шит ---
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    // skipPartiallyExpanded = true: шит действий всегда раскрывается полностью.
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    // --- Локальные состояния экрана ---
    // Черновик ввода и открытость эмодзи-панели — свои для каждого чата.
    var input by rememberSaveable(chat.server, chat.target) { mutableStateOf("") }
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    var emojiOpen by rememberSaveable(chat.server, chat.target) { mutableStateOf(false) }
    // Транзиентные состояния (не сохраняются): выбранное для действий сообщение,
    // сообщение, ожидающее подтверждения удаления, и сообщение для ответа (@ник).
    var actionMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var pendingDelete by remember { mutableStateOf<MessageEntity?>(null) }
    var pendingReply by remember { mutableStateOf<MessageEntity?>(null) }

    // --- Автоскролл ленты ---
    // Высота экранной клавиатуры в пикселях: изменение > 0 означает, что
    // клавиатура открылась и лента сжалась — нужно докрутить к последнему сообщению.
    val imeBottom = WindowInsets.ime.getBottom(LocalDensity.current)
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.scrollToItem(messages.lastIndex)
        }
    }
    // Opening the keyboard shrinks the list; keep the newest message in view.
    LaunchedEffect(imeBottom) {
        if (imeBottom > 0 && messages.isNotEmpty()) {
            listState.scrollToItem(messages.lastIndex)
        }
    }

    // "Reply" is an @nick mention in the input; wait for the sheet to close first.
    // «Ответ» — это вставка упоминания «@ник » в начало черновика. Ждём, пока
    // шит действий полностью закроется (actionMessage == null), затем делаем
    // ввод видимым (если повторно нажали на тот же ник — не дублируем mention),
    // скрываем эмодзи-панель, ждём 180 мс (анимация закрытия шита/появления
    // фокуса), запрашиваем фокус, пропускаем кадр и показываем клавиатуру.
    LaunchedEffect(actionMessage, pendingReply) {
        val target = pendingReply
        if (actionMessage == null && target != null) {
            pendingReply = null
            val mention = "@${target.sender} "
            if (target.sender.isNotBlank() && !input.startsWith(mention)) {
                input = mention + input.trimStart()
            }
            emojiOpen = false
            delay(180)
            runCatching { focusRequester.requestFocus() }
            withFrameNanos { }
            keyboardController?.show()
        }
    }

    // --- Локальные помощники отправки/закрытия/команд ---
    // Все они запускают корутины в scope экрана (отменяются при уходе с чата).
    fun showError(resId: Int) {
        scope.launch { snackbarHostState.showSnackbar(context.getString(resId)) }
    }

    // Отправка в [target] (может отличаться от текущего chat для /query).
    // action = true — это CTCP ACTION (/me), отображается курсивом.
    fun sendNow(target: ViewingChat, text: String, action: Boolean) {
        scope.launch {
            if (!viewModel.send(target, text, action)) {
                snackbarHostState.showSnackbar(context.getString(R.string.chat_send_failed))
            }
        }
    }

    // Выход из канала или закрытие личной переписки (движок сам отправит PART/закроет).
    fun closeNow() {
        scope.launch { viewModel.closeConversation(chat, isPrivate) }
    }

    // Отправка ввода: разбирает мессенджер-команды ChatCommands (/me, /join,
    // /leave, /close, /query, /help и т.п.). Черновик очищается сразу после
    // парсинга, даже если команда невалидна.
    fun submit() {
        val raw = input.trim()
        if (raw.isEmpty()) return
        input = ""
        when (val command = ChatCommands.parse(raw)) {
            ChatCommand.Empty -> Unit
            // Обычное сообщение или /me-действие.
            is ChatCommand.Send -> sendNow(chat, command.text, action = false)
            is ChatCommand.Action -> sendNow(chat, command.text, action = true)
            // /join — подключиться к каналу; успех ничего не показывает,
            // Invalid — снекбар с ошибкой.
            is ChatCommand.Join -> scope.launch {
                when (viewModel.joinChannel(chat.server, command.channel)) {
                    is JoinResult.Opened -> Unit
                    JoinResult.Invalid -> snackbarHostState.showSnackbar(context.getString(R.string.join_error))
                }
            }
            // /leave и /close — закрыть текущий чат.
            ChatCommand.Leave, ChatCommand.Close -> closeNow()
            // /query ник [сообщение] — открыть личный чат с ником и, если он
            // передан, сразу отправить первое сообщение уже в новый чат.
            is ChatCommand.Query -> {
                val opened = viewModel.openPrivate(chat.server, command.nick)
                if (opened == null) {
                    showError(R.string.join_error)
                } else if (command.firstMessage != null) {
                    sendNow(ViewingChat(chat.server, opened), command.firstMessage, action = false)
                }
            }
            // Неизвестная команда — снекбар с её именем.
            is ChatCommand.Unknown -> {
                scope.launch {
                    snackbarHostState.showSnackbar(context.getString(R.string.chat_cmd_unknown, command.name))
                }
            }
            // /help — показать справку по командам.
            ChatCommand.Help -> showError(R.string.chat_cmd_help)
        }
    }

    // --- Данные шапки ---
    // Заголовок — title из Room или target; подзаголовок — топик (если есть),
    // иначе сервер, а если сервер не в статусе Connected — «сервер · статус»
    // (для null-состояния считаем, что соединение ещё не известно, и показываем
    // только сервер).
    val title = conversation?.title ?: chat.target
    val topic = conversation?.topic
    val subtitle = when {
        !topic.isNullOrBlank() -> topic
        isPrivate -> chat.server
        state is ConnectionState.Connected || state == null -> chat.server
        else -> {
            val stateLabel = serverStateLabel(state)
            if (stateLabel.isEmpty()) chat.server else "${chat.server} · $stateLabel"
        }
    }
    // Закреплённые сообщения для верхней полосы: pinnedAt > 0 — метка закрепления
    // (Unix-время в мс), сортировка по убыванию => первым идёт самый свежий пин.
    val pinned = remember(messages) {
        messages.filter { it.pinnedAt > 0L }.sortedByDescending { it.pinnedAt }
    }

    // --- Каркас экрана чата: шапка + лента/ввод ---
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            // --- Шапка чата: название, подзаголовок (топик/сервер/статус),
            // кнопка «назад» (если onBack != null) и кнопка выхода/закрытия ---
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                navigationIcon = {
                    // Кнопка «назад» рисуется только когда родитель дал onBack.
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_back),
                                contentDescription = stringResource(R.string.onboarding_back),
                            )
                        }
                    }
                },
                actions = {
                    // Действие справа: для ЛС — «закрыть» (крестик), для канала —
                    // «покинуть» (иконка удаления); оба открывают диалог подтверждения.
                    IconButton(onClick = { confirmClose = true }) {
                        Icon(
                            painter = painterResource(
                                if (isPrivate) R.drawable.ic_close else R.drawable.ic_delete,
                            ),
                            contentDescription = stringResource(
                                if (isPrivate) R.string.chat_close else R.string.chat_leave,
                            ),
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding),
        ) {
            // --- Полоса закреплённых сообщений (только если есть пины) ---
            if (pinned.isNotEmpty()) {
                PinnedBar(
                    pinned = pinned,
                    // Переход к сообщению: ищем его индекс в текущем списке и
                    // плавно скроллим LazyColumn; если сообщение уже удалено —
                    // молча игнорируем.
                    onJump = { target ->
                        val index = messages.indexOfFirst { it.id == target.id }
                        if (index >= 0) {
                            scope.launch { listState.animateScrollToItem(index) }
                        }
                    },
                    // Крестик в полосе снимает закрепление с верхнего (самого
                    // свежего) закреплённого сообщения.
                    onUnpin = { target -> viewModel.setPinned(target, false) },
                )
            }
            // --- Лента сообщений поверх лавового фона ---
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                ChatBackground(Modifier.fillMaxSize())
                // Заглушка для пустого чата — поверх фона, по центру.
                if (messages.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_no_messages),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(messages, key = { it.id }) { message ->
                        // «Своё» сообщение: отправитель не пуст и совпадает с моим
                        // ником без учёта регистра (IRC-ники регистронезависимы).
                        val mine = message.sender.isNotBlank() &&
                            message.sender.equals(myNick, ignoreCase = true)
                        MessageItem(
                            message = message,
                            isMine = mine,
                            // В личных чатах ник в пузыре не показываем — он в шапке.
                            showSender = !isPrivate,
                            // Долгое нажатие открывает шит действий для сообщения.
                            onLongPress = { actionMessage = message },
                        )
                    }
                }
            }
            // --- Быстрый эмодзи-пикер (между лентой и полем ввода) ---
            if (emojiOpen) {
                EmojiPickerPanel(onPick = { emoji -> input += emoji })
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
            // --- Поле ввода с кнопками эмодзи и отправки ---
            ChatInputRow(
                input = input,
                onInputChange = { input = it },
                onSend = { submit() },
                emojiOpen = emojiOpen,
                // Переключатель эмодзи: при открытии панели прячем системную
                // клавиатуру и снимаем фокус, при закрытии фокус не возвращаем.
                onToggleEmoji = {
                    emojiOpen = !emojiOpen
                    if (emojiOpen) {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                    }
                },
                focusRequester = focusRequester,
            )
        }
    }

    // --- Шит действий по долгому нажатию ---
    // Берём актуальную версию сообщения из ленты (например, чтобы isPinned и
    // текст были свежими после изменений), иначе используем исходный снимок.
    val actionTarget = actionMessage?.let { current ->
        messages.firstOrNull { it.id == current.id } ?: current
    }
    if (actionTarget != null) {
        val mine = actionTarget.sender.isNotBlank() &&
            actionTarget.sender.equals(myNick, ignoreCase = true)
        ModalBottomSheet(
            onDismissRequest = { actionMessage = null },
            sheetState = sheetState,
        ) {
            MessageActionsSheet(
                message = actionTarget,
                // Ответить можно только на чужое сообщение с ником и не на NOTICE.
                canReply = !mine && actionTarget.sender.isNotBlank() && actionTarget.kind != MessageKind.NOTICE,
                // Удалить «для себя» можно только свои сообщения.
                canDelete = mine,
                isPinned = actionTarget.pinnedAt > 0L,
                // «Ответ» закрывает шит и откладывает применение в pendingReply,
                // чтобы LaunchedEffect дождался закрытия шита.
                onReply = {
                    actionMessage = null
                    pendingReply = actionTarget
                },
                // Пин/антипин переключает состояние в БД/VM; шит закрывается.
                onPinToggle = {
                    actionMessage = null
                    viewModel.setPinned(actionTarget, actionTarget.pinnedAt == 0L)
                },
                // Удаление идёт через подтверждающий AlertDialog (pendingDelete).
                onDelete = {
                    actionMessage = null
                    pendingDelete = actionTarget
                },
            )
        }
    }

    // --- Диалог подтверждения удаления сообщения ---
    val deleting = pendingDelete
    if (deleting != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.chat_delete_title)) },
            text = { Text(stringResource(R.string.chat_delete_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        viewModel.deleteMessage(deleting)
                    },
                ) {
                    Text(stringResource(R.string.chat_delete_confirm), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }

    // --- Диалог подтверждения выхода из канала / закрытия ЛС ---
    // Тексты подбираются по isPrivate (в {chat.target} подставляется имя
    // канала или ника), основное действие окрашено в error.
    if (confirmClose) {
        val titleRes = if (isPrivate) R.string.chat_close_title else R.string.chat_leave_title
        val bodyRes = if (isPrivate) R.string.chat_close_body else R.string.chat_leave_body
        val actionRes = if (isPrivate) R.string.chat_close_confirm else R.string.chat_leave_confirm
        AlertDialog(
            onDismissRequest = { confirmClose = false },
            title = { Text(stringResource(titleRes)) },
            text = { Text(stringResource(bodyRes, chat.target)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClose = false
                        closeNow()
                    },
                ) {
                    Text(stringResource(actionRes), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClose = false }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }
}

/**
 * Верхняя полоса закреплённых сообщений под шапкой чата.
 *
 * Показывает только самый свежий пин (первый в уже отсортированном списке):
 * иконку-канцелярскую кнопку, метку «Закреплено» или «Закреплено: N» при
 * нескольких пинах и строку «отправитель: текст». Тап по всей полосе —
 * переход к сообщению (onJump), крестик справа — снять закрепление с верхнего.
 *
 * @param pinned непустой список закреплённых сообщений (сортировка по
 *   убыванию pinnedAt выполняется в ChatScreen).
 * @param onJump скролл к выбранному сообщению в ленте.
 * @param onUnpin снять пин с сообщения (крестик рядом).
 */
@Composable
private fun PinnedBar(
    pinned: List<MessageEntity>,
    onJump: (MessageEntity) -> Unit,
    onUnpin: (MessageEntity) -> Unit,
) {
    // top — самый свежий закреплённый; индекс 0 безопасен, т.к. полоса
    // рисуется только при pinned.isNotEmpty().
    val top = pinned.first()
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onJump(top) },
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_pin),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            // Текстовая часть: подпись с количеством (если пинов больше одного)
            // и превью верхнего закреплённого сообщения в одну строку.
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (pinned.size > 1) {
                        stringResource(R.string.chat_pinned_count, pinned.size)
                    } else {
                        stringResource(R.string.chat_pinned_label)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = if (top.sender.isBlank()) top.text else "${top.sender}: ${top.text}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = { onUnpin(top) }) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.chat_unpin),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/**
 * Панель быстрых эмодзи, выезжающая над полем ввода при нажатии кнопки эмодзи.
 *
 * Рисует [QUICK_EMOJI] в LazyVerticalGrid: колонки адаптивные с минимальной
 * шириной ячейки 42dp, фиксированная высота панели 210dp (примерно 4–5 рядов
 * на телефоне), скруглены только верхние углы (22dp) — визуально «шторка»
 * примыкает к разделителю над полем ввода. Тап по эмодзи добавляет его в
 * черновик через [onPick].
 *
 * @param onPick колбэк добавления эмодзи в конец текста ввода.
 */
@Composable
private fun EmojiPickerPanel(onPick: (String) -> Unit) {
    Surface(
        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
    ) {
        LazyVerticalGrid(
            // adaptive 42dp => на широком экране помещается больше колонок.
            columns = GridCells.Adaptive(minSize = 42.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(210.dp)
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            gridItems(QUICK_EMOJI) { emoji ->
                // Ячейка 42dp, скругление 12dp, эмодзи 24sp по центру.
                Box(
                    modifier = Modifier
                        .height(42.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onPick(emoji) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(text = emoji, fontSize = 24.sp)
                }
            }
        }
    }
}

/**
 * Содержимое нижнего шита действий с сообщением (показывается по долгому нажатию).
 *
 * Сверху — превью сообщения (до 2 строк), разделитель и строки действий:
 * «Ответить» (только если canReply), «Закрепить»/«Открепить» (всегда) и
 * «Удалить» (только для своих сообщений, красным).
 *
 * @param message сообщение, для которого открыт шит.
 * @param canReply можно ли ответить (чужое, не NOTICE, с ником).
 * @param canDelete можно ли удалить (своё сообщение).
 * @param isPinned уже закреплено ли — определяет подпись пин-действия.
 * @param onReply запуск сценария ответа (@ник в поле ввода).
 * @param onPinToggle переключение закрепления.
 * @param onDelete запрос удаления (открывает подтверждение).
 */
@Composable
private fun MessageActionsSheet(
    message: MessageEntity,
    canReply: Boolean,
    canDelete: Boolean,
    isPinned: Boolean,
    onReply: () -> Unit,
    onPinToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    // Отступ снизу 16dp — запас над системной навигацией внутри шита.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp),
    ) {
        Text(
            text = if (message.sender.isBlank()) message.text else "${message.sender}: ${message.text}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
        )
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(vertical = 6.dp),
        )
        if (canReply) {
            MessageActionRow(
                iconRes = R.drawable.ic_reply,
                label = stringResource(R.string.chat_action_reply),
                onClick = onReply,
            )
        }
        MessageActionRow(
            iconRes = R.drawable.ic_pin,
            label = stringResource(if (isPinned) R.string.chat_action_unpin else R.string.chat_action_pin),
            onClick = onPinToggle,
        )
        if (canDelete) {
            MessageActionRow(
                iconRes = R.drawable.ic_delete,
                label = stringResource(R.string.chat_action_delete),
                tint = MaterialTheme.colorScheme.error,
                onClick = onDelete,
            )
        }
    }
}

/**
 * Одна кликабельная строка действия в [MessageActionsSheet] (иконка + подпись).
 *
 * @param iconRes ресурс иконки действия.
 * @param label текст действия.
 * @param onClick обработчик нажатия.
 * @param tint цвет иконки и текста (по умолчанию onSurface; error для удаления).
 */
@Composable
private fun MessageActionRow(
    iconRes: Int,
    label: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(16.dp))
        Text(text = label, style = MaterialTheme.typography.bodyLarge, color = tint)
    }
}

/**
 * Нижняя строка ввода сообщения: «пилюля» с текстовым полем, кнопка эмодзи и
 * круглая кнопка отправки.
 *
 * Поле растёт до 5 строк (maxLines = 5), IME-действие «Send» отправляет текст;
 * на физической клавиатуре Enter отправляет, Shift+Enter вставляет перенос
 * строки (событие пробрасывается дальше обычной обработке). Кнопка отправки
 * заблокирована, пока ввод пуст или состоит из пробелов.
 *
 * @param input текущий текст черновика.
 * @param onInputChange изменение текста.
 * @param onSend отправка (вызывает submit() в ChatScreen).
 * @param emojiOpen открыта ли панель эмодзи (подсвечивает иконку эмодзи).
 * @param onToggleEmoji переключение панели эмодзи.
 * @param focusRequester для программного фокуса (например, после «Ответа»).
 */
@Composable
private fun ChatInputRow(
    input: String,
    onInputChange: (String) -> Unit,
    onSend: () -> Unit,
    emojiOpen: Boolean,
    onToggleEmoji: () -> Unit,
    focusRequester: FocusRequester,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp),
        // Bottom — чтобы кнопки эмодзи/отправки оставались у нижнего края,
        // когда поле ввода разрослось на несколько строк.
        verticalAlignment = Alignment.Bottom,
    ) {
        // «Пилюля» ввода: скругление 26dp, фон surfaceContainerHigh.
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.weight(1f),
        ) {
            Box(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                // Плейсхолдер под полем, видимый только при пустом вводе.
                if (input.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_input_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = input,
                    onValueChange = onInputChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    // До 5 строк — дальше поле скроллится внутри себя.
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        // Hardware Enter sends; Shift+Enter falls through and inserts a newline.
                        // onPreviewKeyEvent (фаза preview) нужен, чтобы перехватить
                        // Enter ДО того, как BasicTextField вставит перенос строки.
                        // KeyDown без Shift -> отправляем и помечаем событие потреблённым;
                        // KeyUp тоже потребляется для симметрии, чтобы не было
                        // «висящего» события; Shift пропускаем (false) — вставится \n.
                        .onPreviewKeyEvent { event ->
                            val enter = event.key == Key.Enter || event.key == Key.NumPadEnter
                            if (!enter) return@onPreviewKeyEvent false
                            val shift = event.nativeKeyEvent.isShiftPressed
                            when (event.type) {
                                KeyEventType.KeyDown -> if (shift) {
                                    false
                                } else {
                                    onSend()
                                    true
                                }
                                KeyEventType.KeyUp -> !shift
                                else -> false
                            }
                        },
                )
            }
        }
        Spacer(Modifier.width(2.dp))
        // Кнопка эмодзи 44dp: при открытой панели иконка окрашена в primary.
        IconButton(
            onClick = onToggleEmoji,
            modifier = Modifier.size(44.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_emoji),
                contentDescription = stringResource(R.string.chat_emoji),
                tint = if (emojiOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // Кнопка отправки 48dp; disabled, пока в поле только пробелы/пусто.
        FilledIconButton(
            onClick = onSend,
            enabled = input.isNotBlank(),
            modifier = Modifier.size(48.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_send),
                contentDescription = stringResource(R.string.chat_send),
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * Отрисовка одного сообщения в ленте.
 *
 * Два визуальных режима:
 *  - NOTICE — компактная центрированная плашка без аватара и пузыря
 *    (серверные уведомления, вход/выход и т.п.);
 *  - обычное сообщение / ACTION (/me) — пузырь с аватаром: свои сообщения
 *    выровнены вправо (primaryContainer, «хвостик» снизу справа), чужие —
 *    влево (surfaceContainerHigh, хвостик снизу слева), у чужих сверху ник
 *    (если showSender), ACTION выделяется курсивом и ведущей «* ник».
 *    У закреплённого сообщения над текстом маленькая иконка пина (alpha 0.65),
 *    внизу справа — время.
 *
 * Долгое нажатие на любом типе сообщения даёт тактильный отклик и вызывает
 * onLongPress (открывает MessageActionsSheet в ChatScreen).
 *
 * @param message данные сообщения (sender, text, timestamp, kind, pinnedAt).
 * @param isMine моё ли сообщение (по нику myNick).
 * @param showSender показывать ли ник в пузыре (false для личных чатов).
 * @param onLongPress колбэк открытия шита действий.
 */
@Composable
private fun MessageItem(
    message: MessageEntity,
    isMine: Boolean,
    showSender: Boolean,
    onLongPress: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    // Общий модификатор для обоих режимов: клик пустой, долгий тап даёт
    // виброотклик LongPress и открывает меню действий.
    val longPressModifier = Modifier.combinedClickable(
        onClick = {},
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            onLongPress()
        },
    )
    when (message.kind) {
        // --- Серверное уведомление (NOTICE): центрированная плашка ---
        MessageKind.NOTICE -> {
            // В личном чате отправитель уже стоит в шапке — не повторяем его в тексте.
            val text = if (message.sender.isBlank() || !showSender) {
                message.text
            } else {
                "${message.sender}: ${message.text}"
            }
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = longPressModifier,
                ) {
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // --- Обычное сообщение или /me-действие: пузырь с аватаром ---
        else -> {
            val action = message.kind == MessageKind.ACTION
            // Цвет пузыря и текста: свои — primaryContainer, чужие — surfaceContainerHigh.
            val bubbleColor = if (isMine) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val textColor = if (isMine) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
            // Форма пузыря: скругления 20dp, кроме одного угла 6dp, указующего
            // на отправителя (справа снизу для своих, слева снизу для чужих).
            val shape = if (isMine) {
                RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp)
            } else {
                RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
            }
            // Аватар ставится перед пузырём для чужих и после пузыря для своих.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.Bottom,
            ) {
                if (!isMine) {
                    UserAvatar(nick = message.sender)
                    Spacer(Modifier.width(8.dp))
                }
                // weight(1f, fill = false) + widthIn(max = 320.dp): пузырь
                // сжимается по содержимому, но не шире 320dp; остаток строки
                // остаётся пустым и прижимает пузырь к нужному краю.
                Surface(
                    shape = shape,
                    color = bubbleColor,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .widthIn(max = 320.dp)
                        .combinedClickable(
                            onClick = {},
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onLongPress()
                            },
                        ),
                ) {
                    Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        // Ник отправителя у чужих сообщений в каналах, но не у /me-действий
                        // (у них ник уже входит в текст «* ник ...»).
                        if (!isMine && showSender && !action) {
                            Text(
                                text = message.sender,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // Маленькая иконка пина (12dp, alpha 0.65) над текстом.
                        if (message.pinnedAt > 0L) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(bottom = 2.dp),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_pin),
                                    contentDescription = stringResource(R.string.chat_pinned_label),
                                    tint = textColor.copy(alpha = 0.65f),
                                    modifier = Modifier.size(12.dp),
                                )
                            }
                        }
                        // Текст сообщения: /me-действие форматируется как
                        // «* ник текст» (для чужих) или «* текст» (для своих).
                        val body = when {
                            action && !isMine -> "* ${message.sender} ${message.text}"
                            action -> "* ${message.text}"
                            else -> message.text
                        }
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontStyle = if (action) FontStyle.Italic else FontStyle.Normal,
                            ),
                            color = textColor,
                        )
                        // Время сообщения справа внизу пузыря, приглушённое (alpha 0.65).
                        Text(
                            text = formatTime(message.timestamp),
                            style = MaterialTheme.typography.labelSmall,
                            color = textColor.copy(alpha = 0.65f),
                            modifier = Modifier.align(Alignment.End),
                        )
                    }
                }
                // Аватар своих сообщений — справа от пузыря.
                if (isMine) {
                    Spacer(Modifier.width(8.dp))
                    UserAvatar(nick = message.sender)
                }
            }
        }
    }
}
