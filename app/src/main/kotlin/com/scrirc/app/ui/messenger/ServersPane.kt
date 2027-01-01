// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

@file:OptIn(ExperimentalMaterial3Api::class)

package com.scrirc.app.ui.messenger

/*
 * ServersPane.kt — вкладка «Серверы» (MessengerTab.SERVERS) оболочки MessengerScreen.
 *
 * Назначение: показывает по одной карточке на каждый настроенный сервер (settings.servers)
 * с живым состоянием подключения, действиями «переподключить / отключить / удалить», а также
 * ручным выбором порта и TLS, когда автоматическое пробирование (6697/TLS -> 6667/TCP) не удалось.
 * Здесь же живут диалоги добавления сервера, подтверждения удаления и ручного эндпоинта.
 *
 * Кто вызывает: MessengerScreen (в компактной и широкой раскладках) передаёт settings,
 * карты состояний/проблем из вьюмодели, сам MessengerViewModel и SnackbarHostState.
 *
 * Ключевые символы:
 *  - ServersPane       — корневой composable: заголовок, список/сетка карточек, диалоги;
 *  - ServerEntry       — обёртка-адаптер «хост -> ServerCard», вычисляет blocked по whitelist;
 *  - ServerCard        — карточка сервера: иконка состояния, подпись, действия, детали ошибки;
 *  - AddServerDialog   — диалог добавления хоста (и опционального пароля сервера);
 *  - EndpointDialog    — диалог ручного выбора порта и TLS после неудачного автопробирования.
 *  - ConnectionState / ProbeAttempt — состояние подключения и попытки пробирования (engine).
 *  - AddServerOutcome  — результат MessengerViewModel.addServer (ADDED/INVALID/EXISTS).
 */

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrirc.app.R
import com.scrirc.app.data.AppSettings
import com.scrirc.engine.ConnectionState
import com.scrirc.engine.ProbeAttempt

/**
 * Servers tab: one card per configured host with live connection state,
 * reconnect / disconnect / remove actions and the manual port+TLS fallback
 * when automatic probing (6697/TLS -> 6667) failed.
 *
 * @param settings настройки; settings.servers задаёт список карточек, а whitelist —
 *   какие хосты разрешены к подключению.
 * @param states карта «хост -> ConnectionState» (из MessengerViewModel.states).
 * @param probeProblems карта «хост -> список попыток пробирования» с причинами ошибок;
 *   используется для показа деталей, если автоматический подбор порта не сработал.
 * @param viewModel действия: reconnect/disconnect/connectManual/removeServer.
 * @param snackbarHostState общий SnackbarHost оболочки (передаётся для единообразия;
 *   сам экран сейчас снекбары не показывает).
 * @param modifier модификатор корневого Column.
 *
 * Состояние диалогов хранится в rememberSaveable: showAdd — открыт диалог добавления,
 * removeHost — какому хосту подтверждаем удаление, endpointHost — для какого хоста
 * открыт диалог ручного эндпоинта. Все три переживают пересоздание Activity.
 */
@Composable
internal fun ServersPane(
    settings: AppSettings,
    states: Map<String, ConnectionState>,
    probeProblems: Map<String, List<ProbeAttempt>>,
    viewModel: MessengerViewModel,
    snackbarHostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    // --- Состояние трёх диалогов (null/false — диалог закрыт) ---
    var showAdd by rememberSaveable { mutableStateOf(false) }
    var removeHost by rememberSaveable { mutableStateOf<String?>(null) }
    var endpointHost by rememberSaveable { mutableStateOf<String?>(null) }

    Column(modifier.fillMaxSize()) {
        // --- Шапка вкладки: заголовок «Серверы» и кнопка добавления сервера ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 16.dp, top = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.tab_servers),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            FilledTonalIconButton(onClick = { showAdd = true }) {
                Icon(
                    painter = painterResource(R.drawable.ic_add),
                    contentDescription = stringResource(R.string.servers_add),
                )
            }
        }

        // --- Тело вкладки: пустое состояние, сетка на широких экранах или список на узких ---
        // BoxWithConstraints нужен, чтобы по фактической ширине выбрать раскладку (maxWidth).
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            if (settings.servers.isEmpty()) {
                EmptyState(
                    iconRes = R.drawable.ic_dns,
                    title = stringResource(R.string.servers_none_title),
                    body = stringResource(R.string.servers_none_body),
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (maxWidth >= 720.dp) {
                // Tablets / desktop windows: fill the width with an adaptive card grid
                // instead of leaving a huge empty area under one stretched column.
                // Порог 720.dp — ширина, начиная с которой помещаются минимум две колонки по 360.dp.
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 360.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Ключ элемента — сам хост (он уникален в settings.servers).
                    gridItems(settings.servers, key = { it }) { host ->
                        ServerEntry(
                            host = host,
                            settings = settings,
                            states = states,
                            probeProblems = probeProblems,
                            viewModel = viewModel,
                            onManual = { endpointHost = host },
                            onRemove = { removeHost = host },
                        )
                    }
                }
            } else {
                // Телефоны/узкие окна: одна колонка-список LazyColumn.
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(settings.servers, key = { it }) { host ->
                        ServerEntry(
                            host = host,
                            settings = settings,
                            states = states,
                            probeProblems = probeProblems,
                            viewModel = viewModel,
                            onManual = { endpointHost = host },
                            onRemove = { removeHost = host },
                        )
                    }
                }
            }
        }
    }

    // --- Диалог добавления сервера ---
    if (showAdd) {
        AddServerDialog(
            existing = settings.servers,
            viewModel = viewModel,
            onDismiss = { showAdd = false },
        )
    }

    // --- Диалог подтверждения удаления: удаление необратимо, поэтому всегда спрашиваем ---
    removeHost?.let { host ->
        AlertDialog(
            onDismissRequest = { removeHost = null },
            title = { Text(stringResource(R.string.server_remove_title, host)) },
            text = { Text(stringResource(R.string.server_remove_body)) },
            confirmButton = {
                // Кнопка подтверждения окрашена в error — семантика деструктивного действия.
                TextButton(
                    onClick = {
                        viewModel.removeServer(host)
                        removeHost = null
                    },
                ) {
                    Text(stringResource(R.string.server_remove_action), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { removeHost = null }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            },
        )
    }

    // --- Диалог ручного эндпоинта (порт + TLS) ---
    // Список попыток берём из probeProblems хоста, а если там пусто — из последнего
    // ConnectionState.Failed.attempts, чтобы пользователь всё равно видел, что уже пробовали.
    endpointHost?.let { host ->
        val state = states[host] as? ConnectionState.Failed
        EndpointDialog(
            host = host,
            attempts = probeProblems[host].orEmpty().ifEmpty { state?.attempts.orEmpty() },
            onDismiss = { endpointHost = null },
            onConnect = { port, tls ->
                viewModel.connectManual(host, port, tls)
                endpointHost = null
            },
        )
    }
}

/**
 * Промежуточный адаптер между списком хостов и [ServerCard]: достаёт из карт состояние
 * и попытки пробирования для конкретного хоста, вычисляет флаг блокировки по белому списку
 * (если whitelistEnabled и хоста в whitelistHosts нет — подключение запрещено) и пробрасывает
 * действия во ViewModel.
 */
@Composable
private fun ServerEntry(
    host: String,
    settings: AppSettings,
    states: Map<String, ConnectionState>,
    probeProblems: Map<String, List<ProbeAttempt>>,
    viewModel: MessengerViewModel,
    onManual: () -> Unit,
    onRemove: () -> Unit,
) {
    val state = states[host]
    val attempts = probeProblems[host].orEmpty()
    // Хост заблокирован, только когда белый список включён и хоста в нём нет.
    val blocked = settings.whitelistEnabled && host !in settings.whitelistHosts
    ServerCard(
        host = host,
        state = state,
        attempts = attempts,
        blocked = blocked,
        onReconnect = { viewModel.reconnect(host) },
        onDisconnect = { viewModel.disconnect(host) },
        onManual = onManual,
        onRemove = onRemove,
    )
}

/**
 * Карточка одного сервера.
 *
 * @param host нормализованный хост (заголовок карточки).
 * @param state текущее состояние подключения или null, если сессии ещё нет.
 * @param attempts попытки автоматического пробирования с причинами (из вьюмодели).
 * @param blocked true — хост не входит в активный белый список; тогда подпись заменяется
 *   на предупреждение, а кнопка переподключения отключается.
 * @param onReconnect / @param onDisconnect / @param onManual / @param onRemove действия карточки.
 *
 * Логика отображения:
 *  - иконка в круге кодирует состояние (Connected — галочка/primary, Failed — ошибка/error,
 *    Probing/Connecting/Reconnecting — крутящийся CookieLoader/secondary, остальное — нейтрально);
 *  - при активном соединении справа показывается «отключить» (крестик), иначе «переподключить»;
 *  - при ошибке либо показывается подсказка + список попыток + кнопка ручного эндпоинта
 *    (если failed.needsEndpoint), либо текст ошибки failure.detail.
 */
@Composable
private fun ServerCard(
    host: String,
    state: ConnectionState?,
    attempts: List<ProbeAttempt>,
    blocked: Boolean,
    onReconnect: () -> Unit,
    onDisconnect: () -> Unit,
    onManual: () -> Unit,
    onRemove: () -> Unit,
) {
    val failure = state as? ConnectionState.Failed
    // Попытки могли не попасть в probeProblems — тогда берём их из самого состояния Failed.
    val shownAttempts = attempts.ifEmpty { failure?.attempts.orEmpty() }
    // needsEndpoint = автоматический перебор (TLS 6697 -> TCP 6667) не нашёл рабочий эндпоинт,
    // предлагаем пользователю ввести порт и TLS вручную.
    val needsManual = failure?.needsEndpoint == true
    // «Активные» состояния: соединение установлено или находится в процессе установки/переподключения.
    // В них вместо кнопки переподключения показываем кнопку отключения.
    val active = state is ConnectionState.Connected ||
        state is ConnectionState.Connecting ||
        state is ConnectionState.Probing ||
        state is ConnectionState.Reconnecting

    OutlinedCard(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            // --- Верхняя строка карточки: иконка состояния, хост+подпись, кнопки действий ---
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Цветовая семантика иконки состояния:
                //  Connected   -> primaryContainer (успех, спокойный акцент темы);
                //  Failed      -> errorContainer (ошибка, красное семейство);
                //  в процессе  -> secondaryContainer (нейтральное «занято»/ожидание);
                //  Idle/Disconnected/null -> surfaceContainerHigh (серое, без акцента).
                val iconRes: Int
                val iconBg: Color
                val iconTint: Color
                when (state) {
                    is ConnectionState.Connected -> {
                        iconRes = R.drawable.ic_check
                        iconBg = MaterialTheme.colorScheme.primaryContainer
                        iconTint = MaterialTheme.colorScheme.onPrimaryContainer
                    }
                    is ConnectionState.Failed -> {
                        iconRes = R.drawable.ic_error
                        iconBg = MaterialTheme.colorScheme.errorContainer
                        iconTint = MaterialTheme.colorScheme.onErrorContainer
                    }
                    is ConnectionState.Probing, is ConnectionState.Connecting, is ConnectionState.Reconnecting -> {
                        iconRes = R.drawable.ic_refresh
                        iconBg = MaterialTheme.colorScheme.secondaryContainer
                        iconTint = MaterialTheme.colorScheme.onSecondaryContainer
                    }
                    else -> {
                        iconRes = R.drawable.ic_refresh
                        iconBg = MaterialTheme.colorScheme.surfaceContainerHigh
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant
                    }
                }
                // Круг 44.dp: для «занятых» состояний внутри крутится CookieLoader 28.dp
                // (анимированный индикатор ожидания), иначе — статичная иконка 22.dp.
                Surface(shape = CircleShape, color = iconBg, modifier = Modifier.size(44.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        val busy = state is ConnectionState.Probing ||
                            state is ConnectionState.Connecting ||
                            state is ConnectionState.Reconnecting
                        if (busy) {
                            com.scrirc.app.ui.common.CookieLoader(size = 28.dp, color = iconTint)
                        } else {
                            Icon(
                                painter = painterResource(iconRes),
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                // Хост и строка статуса. Если хост заблокирован белым списком, показываем
                // предупреждение вместо состояния; ошибка/блокировка подсвечиваются цветом error.
                Column(Modifier.weight(1f)) {
                    Text(
                        text = host,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val label = if (blocked) {
                        stringResource(R.string.server_whitelist_blocked)
                    } else {
                        serverStateLabel(state)
                    }
                    if (label.isNotEmpty()) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (blocked || state is ConnectionState.Failed) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // Действие соединения: при активном состоянии — «отключить» (крестик),
                // иначе — «переподключить» (refresh, недоступно для заблокированного хоста).
                if (active) {
                    IconButton(onClick = onDisconnect) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = stringResource(R.string.server_disconnect),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    IconButton(onClick = onReconnect, enabled = !blocked) {
                        Icon(
                            painter = painterResource(R.drawable.ic_refresh),
                            contentDescription = stringResource(R.string.server_reconnect),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Удаление сервера доступно всегда — подтверждение запрашивается в ServersPane.
                IconButton(onClick = onRemove) {
                    Icon(
                        painter = painterResource(R.drawable.ic_delete),
                        contentDescription = stringResource(R.string.server_remove_action),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // --- Блок деталей ошибки: только для ConnectionState.Failed ---
            if (failure != null) {
                Spacer(Modifier.height(8.dp))
                if (needsManual) {
                    // Автопробирование не смогло подобрать TLS/порт: показываем подсказку,
                    // перечень проверенных эндпоинтов с причинами и кнопку ручной настройки.
                    Text(
                        text = stringResource(R.string.server_manual_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    shownAttempts.forEach { attempt ->
                        Text(
                            text = "• ${attempt.endpoint.host}:${attempt.endpoint.port} — ${probeProblemLabel(attempt.problem)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    FilledTonalButton(onClick = onManual) {
                        Text(stringResource(R.string.endpoint_title))
                    }
                } else if (!failure.detail.isNullOrBlank()) {
                    // Иначе (например, ошибка авторизации/бан/сеть после подключения) —
                    // текстовое пояснение ошибки от движка, не более 4 строк с многоточием.
                    val detail = failure.detail.orEmpty()
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * Диалог добавления нового IRC-сервера.
 *
 * @param existing уже настроенные хосты — для проверки дубликата (AddServerOutcome.EXISTS).
 * @param viewModel делегирует валидацию/сохранение (addServer).
 * @param onDismiss закрывает диалог (крестик/отмена/успешное добавление).
 *
 * Поля: хост (KeyboardType.Uri, IME Next) и опциональный пароль сервера (скрытый ввод,
 * IME Done). Ошибка валидации хранится как строковый ресурс (Int?) и показывается под полями;
 * сбрасывается при любом изменении хоста. Пароль пустой строкой превращается в null.
 */
@Composable
private fun AddServerDialog(
    existing: List<String>,
    viewModel: MessengerViewModel,
    onDismiss: () -> Unit,
) {
    var host by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    // Int? — ресурс строки ошибки (null — ошибки нет).
    var error by remember { mutableStateOf<Int?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_server_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Поле хоста: сброс ошибки при редактировании даёт мгновенную обратную связь.
                OutlinedTextField(
                    value = host,
                    onValueChange = {
                        host = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.server_host_label)) },
                    placeholder = { Text(stringResource(R.string.server_host_hint)) },
                    singleLine = true,
                    isError = error != null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                // Пароль сервера (PASS) — необязателен, визуально скрыт.
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.server_password_label)) },
                    placeholder = { Text(stringResource(R.string.server_password_hint)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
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
            // Разбор исхода добавления: ADDED — закрыть диалог, INVALID/EXISTS — показать
            // соответствующую ошибку, не закрывая окно, чтобы можно было исправить ввод.
            TextButton(
                onClick = {
                    when (viewModel.addServer(host, password.ifEmpty { null }, existing)) {
                        AddServerOutcome.ADDED -> onDismiss()
                        AddServerOutcome.INVALID -> error = R.string.server_add_invalid
                        AddServerOutcome.EXISTS -> error = R.string.server_exists
                    }
                },
            ) { Text(stringResource(R.string.server_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}

/**
 * Диалог ручного подключения к серверу, когда автоматическое пробирование
 * (TLS 6697 -> plain 6667) не сработало.
 *
 * @param host хост, для которого выбираем эндпоинт.
 * @param attempts уже проверенные эндпоинты с причинами неудач — показываются списком.
 * @param onDismiss закрыть диалог.
 * @param onConnect(port, tls) запустить подключение с выбранными параметрами.
 *
 * Начальные значения полей берутся из первой попытки (если она есть): её порт/TLS как наиболее
 * вероятный выбор; иначе порт 6697 (стандартный TLS-порт IRC) и TLS включён. Поле порта
 * принимает только цифры и не длиннее 5 символов (максимум 65535). При подтверждении порт
 * проверяется на диапазон 1..65535, при невалидном вводе показывается ошибка под полем.
 */
@Composable
private fun EndpointDialog(
    host: String,
    attempts: List<ProbeAttempt>,
    onDismiss: () -> Unit,
    onConnect: (Int, Boolean) -> Unit,
) {
    // Порт хранится строкой, чтобы разрешать промежуточный пустой ввод; по умолчанию 6697.
    var port by rememberSaveable {
        mutableStateOf(attempts.firstOrNull()?.endpoint?.port?.toString() ?: "6697")
    }
    var tls by rememberSaveable { mutableStateOf(attempts.firstOrNull()?.endpoint?.tls ?: true) }
    var error by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.endpoint_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = host,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                // Если автопробирование уже что-то пробовало — показываем причины неудач,
                // чтобы пользователь понимал, какие эндпоинты уже исключены.
                if (attempts.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.server_manual_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    attempts.forEach { attempt ->
                        Text(
                            text = "• ${attempt.endpoint.host}:${attempt.endpoint.port} — ${probeProblemLabel(attempt.problem)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                // Порт: фильтруем нецифровые символы и ограничиваем длину 5 знаками.
                OutlinedTextField(
                    value = port,
                    onValueChange = { value ->
                        port = value.filter { it.isDigit() }.take(5)
                        error = false
                    },
                    label = { Text(stringResource(R.string.endpoint_port_label)) },
                    singleLine = true,
                    isError = error,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error) {
                    Text(
                        text = stringResource(R.string.endpoint_port_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                // Переключатель TLS: включён — защищённое соединение (обычно 6697),
                // выключен — обычный TCP (обычно 6667).
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.endpoint_tls_label),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Switch(checked = tls, onCheckedChange = { tls = it })
                }
            }
        },
        confirmButton = {
            // Валидируем порт как число в допустимом диапазоне TCP-портов 1..65535.
            TextButton(
                onClick = {
                    val parsed = port.toIntOrNull()
                    if (parsed == null || parsed !in 1..65535) error = true else onConnect(parsed, tls)
                },
            ) { Text(stringResource(R.string.endpoint_connect)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        },
    )
}
