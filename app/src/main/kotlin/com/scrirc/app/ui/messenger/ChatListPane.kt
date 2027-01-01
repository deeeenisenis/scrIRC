// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * Файл левой панели (на телефоне — всей вкладки Chats): список диалогов
 * с бейджами непрочитанного, индикатором соединения и кнопкой «Войти» (FAB),
 * плюс диалог входа в канал / открытия личного чата и вспомогательные
 * composable-строки списка.
 *
 * Кто вызывает: MessengerScreen.kt (ChatListPane внутри вкладки CHATS в обеих
 * раскладках).
 *
 * Ключевые символы:
 *  - ChatListPane — корневой composable списка: фильтрация по поиску, пустые
 *    состояния, LazyColumn диалогов, FAB и показ JoinDialog;
 *  - ConversationRow — карточка одного диалога (аватар, статус, время,
 *    превью последнего сообщения, бейдж непрочитанного);
 *  - previewOf — формирует строку-превью («ник: текст» в каналах, просто текст в ЛС);
 *  - JoinDialog — диалог входа в канал или открытия ЛС с ником, с
 *    экспериментальной подгрузкой списка каналов через /LIST (autoJoinChats).
 */
@file:OptIn(ExperimentalMaterial3Api::class)

package com.scrirc.app.ui.messenger

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrirc.app.R
import com.scrirc.app.data.AppSettings
import com.scrirc.app.data.ConversationEntity
import com.scrirc.app.irc.ViewingChat
import com.scrirc.app.ui.common.formatTime
import com.scrirc.engine.ChannelListing
import com.scrirc.engine.ConnectionState
import kotlinx.coroutines.launch

/**
 * Left pane (or the whole Chats tab on phones): conversation list with unread
 * badges and the "join channel" extended FAB. Filtering is driven by the search
 * field that the top bar opens with its magnifier button.
 *
 * @param conversations полный список диалогов из Room (через MessengerViewModel).
 * @param states статусы соединений по серверам — для зелёной точки присутствия.
 * @param settings настройки: нужны список серверов (для JoinDialog) и nick.
 * @param selected выбранный чат (для подсветки активной строки).
 * @param searchQuery строка поиска из верхней панели (фильтр по title/server/
 *   последнему тексту и отправителю).
 * @param viewModel VM оболочки: операции join/listChannels и т.п.
 * @param snackbarHostState общий снекбар-хост.
 * @param onOpen клик по диалогу (родитель решает: открыть в основном пане или
 *   в multi-chat через openInMulti).
 * @param modifier модификатор ширины/высоты пана (в expanded задаётся listWidth).
 *
 * Локальное состояние: showJoin (rememberSaveable) — показывает модальный
 * диалог входа (AlertDialog об отсутствии серверов или JoinDialog).
 */
@Composable
internal fun ChatListPane(
    conversations: List<ConversationEntity>,
    states: Map<String, ConnectionState>,
    settings: AppSettings,
    selected: ViewingChat?,
    searchQuery: String,
    viewModel: MessengerViewModel,
    snackbarHostState: SnackbarHostState,
    onOpen: (ConversationEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Видимость диалога входа; сохраняется при пересоздании экрана.
    var showJoin by rememberSaveable { mutableStateOf(false) }
    // --- Фильтрация списка по поисковой строке ---
    // Пересчитывается только при изменении списка или запроса. Поиск
    // регистронезависимый, без учёта регистра, сразу по четырём полям:
    // названию чата, серверу, тексту и отправителю последнего сообщения.
    val filtered = remember(conversations, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            conversations
        } else {
            conversations.filter { c ->
                c.title.contains(q, ignoreCase = true) ||
                    c.server.contains(q, ignoreCase = true) ||
                    c.lastText?.contains(q, ignoreCase = true) == true ||
                    c.lastSender?.contains(q, ignoreCase = true) == true
            }
        }
    }

    // --- Корневой контейнер: список + плавающая кнопка входа ---
    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            // Три состояния: совсем нет диалогов -> пустое состояние со
            // стайлом; фильтр ничего не нашёл -> текст «нет результатов»;
            // иначе — сам список.
            when {
                conversations.isEmpty() -> EmptyState(
                    iconRes = R.drawable.ic_forum,
                    title = stringResource(R.string.chats_empty_title),
                    body = stringResource(R.string.chats_empty_body),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )

                filtered.isEmpty() -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.chats_no_results),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    // bottom = 96dp — запас под FAB (56dp + отступы), чтобы
                    // последняя строка не пряталась под кнопкой.
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(
                        items = filtered,
                        // Ключ = сервер + NUL + target в нижнем регистре: составной
                        // уникальный ключ, регистронезависимый для target.
                        key = { it.server + "\u0000" + it.target.lowercase() },
                    ) { conversation ->
                        // Подсветка выбранного чата: сервер точный, target без учёта регистра.
                        val isSelected = selected != null &&
                            selected.server == conversation.server &&
                            selected.target.equals(conversation.target, ignoreCase = true)
                        ConversationRow(
                            conversation = conversation,
                            // Зелёная точка, только если сервер этого чата сейчас Connected.
                            connected = states[conversation.server] is ConnectionState.Connected,
                            selected = isSelected,
                            onClick = { onOpen(conversation) },
                        )
                    }
                }
            }
        }

        // --- Плавающая кнопка «Войти» в правом нижнем углу ---
        ExtendedFloatingActionButton(
            onClick = { showJoin = true },
            icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
            text = { Text(stringResource(R.string.fab_join)) },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }

    // --- Модальный диалог входа ---
    // Если у пользователя не настроено ни одного сервера, вместо JoinDialog
    // показываем информационный AlertDialog (входить некуда).
    if (showJoin) {
        if (settings.servers.isEmpty()) {
            AlertDialog(
                onDismissRequest = { showJoin = false },
                title = { Text(stringResource(R.string.join_title)) },
                text = { Text(stringResource(R.string.join_no_servers)) },
                confirmButton = {
                    TextButton(onClick = { showJoin = false }) { Text(stringResource(android.R.string.ok)) }
                },
            )
        } else {
            JoinDialog(
                settings = settings,
                viewModel = viewModel,
                onDismiss = { showJoin = false },
                onOpened = { showJoin = false },
            )
        }
    }
}

/**
 * Одна строка списка диалогов.
 *
 * Визуально: круглый аватар с иконкой канала (#) или человека (ЛС), точка
 * присутствия поверх аватара, название и время в первой строке, превью
 * последнего сообщения и бейдж непрочитанного во второй. Выбранная строка
 * заливается secondaryContainer и меняет цвета текста на onSecondaryContainer.
 *
 * @param conversation данные диалога из Room.
 * @param connected подключён ли сервер диалога (зелёная точка).
 * @param selected подсвечена ли строка как текущий открытый чат.
 * @param onClick вызов открытия диалога.
 */
@Composable
private fun ConversationRow(
    conversation: ConversationEntity,
    connected: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
) {
    // Цвета текста зависят от выбранности, чтобы сохранять контраст на подложке.
    val contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    val secondaryColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // --- Аватар 52dp + точка присутствия ---
            // Для ЛС — tertiaryContainer и иконка человека, для каналов —
            // secondaryContainer и иконка публичного канала.
            Box {
                Surface(
                    shape = CircleShape,
                    color = if (conversation.isPrivate) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    modifier = Modifier.size(52.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(
                                if (conversation.isPrivate) R.drawable.ic_person else R.drawable.ic_public,
                            ),
                            contentDescription = null,
                            tint = if (conversation.isPrivate) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }
                // Small presence dot: green while the server is connected, neutral otherwise.
                // Точка 14dp в правом нижнем углу аватара; обводка 2dp цветом фона
                // отделяет её от аватара. Зелёный 0xFF2E7D32 выбран вручную (не из
                // темы), чтобы «онлайн» всегда читался как зелёный.
                Surface(
                    shape = CircleShape,
                    color = if (connected) Color(0xFF2E7D32) else MaterialTheme.colorScheme.outline,
                    border = BorderStroke(2.dp, MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .size(14.dp)
                        .align(Alignment.BottomEnd),
                ) {}
            }
            Spacer(Modifier.width(12.dp))
            // --- Текстовая часть: заголовок + время, ниже превью + бейдж ---
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = conversation.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // Время последнего сообщения; если его нет (0) — время
                    // последнего обновления записи диалога.
                    val timestamp = if (conversation.lastTimestamp > 0L) conversation.lastTimestamp else conversation.updatedAt
                    val time = formatTime(timestamp)
                    if (time.isNotEmpty()) {
                        Text(
                            text = time,
                            style = MaterialTheme.typography.labelSmall,
                            color = secondaryColor,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = previewOf(conversation),
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // Бейдж непрочитанного: капсула с primary-фоном; свыше 99 — «99+».
                    if (conversation.unreadCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary) {
                            Text(
                                text = if (conversation.unreadCount > 99) "99+" else conversation.unreadCount.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Строка-превью последнего сообщения для [ConversationRow].
 *
 * Если сообщений ещё не было (lastText пуст) — показываем адрес сервера,
 * чтобы строка не была пустой. В каналах с известным отправителем превью
 * имеет вид «ник: текст»; в личных чатах отправитель опускается (он и так
 * понятен из заголовка).
 *
 * @param conversation диалог, для которого строится превью.
 * @return готовая строка для отображения.
 */
private fun previewOf(conversation: ConversationEntity): String {
    val text = conversation.lastText
    if (text.isNullOrBlank()) return conversation.server
    return if (!conversation.isPrivate && !conversation.lastSender.isNullOrBlank()) {
        "${conversation.lastSender}: $text"
    } else {
        text
    }
}

/**
 * Dialog for entering a channel (resolved via CHANTYPES on the engine side) or,
 * with the private switch on, a nickname to open a private conversation with.
 *
 * Показывается из ChatListPane по нажатию FAB «Войти» (если есть серверы).
 *
 * @param settings настройки: settings.servers (выбор сервера) и autoJoinChats
 *   (экспериментальная подгрузка списка каналов).
 * @param viewModel VM: joinChannel / joinPrivate / listChannels.
 * @param onDismiss закрыть диалог без действия.
 * @param onOpened успешное открытие чата — родитель закрывает диалог.
 *
 * Состояния: channel/server/isPrivate сохраняются (rememberSaveable), error —
 * ресурс строки ошибки (Int?), channels — загруженный список каналов или null,
 * loadingChannels/channelListError/listAttempt — состояние и ручной retry
 * загрузки /LIST. listAttempt увеличивается кнопкой «Повторить» и служит
 * ключом перезапуска LaunchedEffect.
 */
@Composable
private fun JoinDialog(
    settings: AppSettings,
    viewModel: MessengerViewModel,
    onDismiss: () -> Unit,
    onOpened: (ViewingChat) -> Unit,
) {
    var channel by rememberSaveable { mutableStateOf("") }
    var server by rememberSaveable { mutableStateOf(settings.servers.firstOrNull().orEmpty()) }
    var isPrivate by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    var channels by remember { mutableStateOf<List<ChannelListing>?>(null) }
    var loadingChannels by remember { mutableStateOf(false) }
    var channelListError by remember { mutableStateOf(false) }
    var listAttempt by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    // Experimental "Auto-add chats": fetch the server's /LIST while the dialog is open.
    // Перезапускается при смене сервера/режима ЛС/настройки или по retry
    // (listAttempt++). Для личных чатов и без сервера список не нужен —
    // выходим сразу. Результат сортируется по убыванию числа участников,
    // чтобы популярные каналы были сверху.
    LaunchedEffect(settings.autoJoinChats, server, isPrivate, listAttempt) {
        channels = null
        channelListError = false
        loadingChannels = false
        if (!settings.autoJoinChats || isPrivate || server.isBlank()) return@LaunchedEffect
        loadingChannels = true
        val result = viewModel.listChannels(server)
        loadingChannels = false
        if (result == null) {
            channelListError = true
        } else {
            channels = result.sortedByDescending { it.users }
        }
    }

    // --- Диалог входа: выбор сервера, поле имени, список каналов, режим ЛС ---
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.join_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = stringResource(R.string.join_server_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                // Один сервер — просто подпись; несколько — горизонтальный
                // ряд FilterChip-ов (скроллится, если серверов много).
                if (settings.servers.size == 1) {
                    Text(
                        text = settings.servers.first(),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                } else {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        settings.servers.forEach { host ->
                            FilterChip(
                                selected = server == host,
                                onClick = {
                                    server = host
                                    error = null
                                },
                                label = { Text(host) },
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = channel,
                    onValueChange = {
                        channel = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.join_channel_label)) },
                    placeholder = { Text(stringResource(R.string.join_channel_hint)) },
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                // --- Блок подгрузки каналов (/LIST) ---
                // Виден только при включённой экспериментальной настройке, не в
                // режиме ЛС и при выбранном сервере. Показывает лоадер, ошибку с
                // кнопкой повтора, пустой список или сам список (до 200 строк).
                if (settings.autoJoinChats && !isPrivate && server.isNotBlank()) {
                    when {
                        loadingChannels -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            com.scrirc.app.ui.common.CookieLoader(size = 20.dp)
                            Text(
                                text = stringResource(R.string.join_list_loading),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        // Ошибка /LIST: текст ошибки + «Повторить» (listAttempt++
                        // перезапускает LaunchedEffect-загрузку).
                        channelListError -> Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.join_list_error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { listAttempt++ }) {
                                Text(stringResource(R.string.join_list_retry))
                            }
                        }

                        channels != null -> {
                            val list = channels.orEmpty()
                            if (list.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.join_list_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                // Список каналов ограничен высотой 180dp (~5-6 строк)
                                // и скроллится вертикально; показываем не более 200
                                // строк, чтобы не перегружать композицию. Тап по
                                // строке просто подставляет имя канала в поле ввода.
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 180.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    list.take(200).forEach { item ->
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    channel = item.name
                                                    error = null
                                                }
                                                .padding(vertical = 6.dp),
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = item.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                if (item.topic.isNotBlank()) {
                                                    Text(
                                                        text = item.topic,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            Spacer(Modifier.width(8.dp))
                                            Text(
                                                text = item.users.toString(),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                // Переключатель «личный чат»: вся строка кликабельна и
                // переключает isPrivate синхронно с самим Switch; смена режима
                // сбрасывает ошибку и прячет список каналов (/LIST не нужен).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            isPrivate = !isPrivate
                            error = null
                        },
                ) {
                    Switch(
                        checked = isPrivate,
                        onCheckedChange = {
                            isPrivate = it
                            error = null
                        },
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.join_private),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                // Строка ошибки валидации/открытия (ресурс строки в error).
                if (error != null) {
                    Text(
                        text = stringResource(error!!),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val input = channel.trim()
                    if (server.isBlank() || input.isEmpty()) {
                        error = R.string.join_error
                        return@TextButton
                    }
                    // Валидация прошла — запускаем открытие в корутине: движок
                    // сам решает, канал это или ник (CHANTYPES). Результат:
                    // Opened -> сообщаем родителю, Invalid -> показываем ошибку.
                    scope.launch {
                        val result = if (isPrivate) {
                            viewModel.joinPrivate(server, input)
                        } else {
                            viewModel.joinChannel(server, input)
                        }
                        when (result) {
                            is JoinResult.Opened -> onOpened(result.chat)
                            JoinResult.Invalid -> error = R.string.join_error
                        }
                    }
                },
            ) { Text(stringResource(R.string.join_action)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}
