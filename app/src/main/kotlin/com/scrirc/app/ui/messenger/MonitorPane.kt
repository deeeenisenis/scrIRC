// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

@file:OptIn(ExperimentalMaterial3Api::class)

package com.scrirc.app.ui.messenger

/*
 * MonitorPane.kt — вкладка «Мониторинг» (MessengerTab.MONITOR) в оболочке MessengerScreen.
 *
 * Назначение: показывает встроенный каталог IRC-серверов (ServerCatalog, docs/chats.txt),
 * сгруппированный по языковым категориям, и живую проверку доступности каждого хоста
 * (TLS 6697 -> plain 6667). Сервер из каталога, которого ещё нет в списке пользователя,
 * можно добавить прямо из карточки.
 *
 * Кто вызывает: MessengerScreen (в компактной и широкой раскладках) передаёт settings,
 * карту статусов из MessengerViewModel.monitorStatuses, сам ViewModel, SnackbarHostState
 * и строку поиска query из общей строки поиска вкладки.
 *
 * Ключевые символы:
 *  - MonitorPane   — корневой composable экрана: заголовок, сводка, сетка категорий;
 *  - MonitorCard   — карточка одного сервера каталога (статус, канал, описание, «Добавить»);
 *  - monitorStatusLabel — локализованная подпись статуса проверки (Online с задержкой и портом,
 *                    Offline с причиной, Checking/Unknown);
 *  - ServerCatalog / CatalogCategory / CatalogServer — модель каталога (из пакета data);
 *  - MonitorStatus — sealed-состояние проверки хоста (Unknown/Checking/Online/Offline).
 */

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.scrirc.app.R
import com.scrirc.app.data.AppSettings
import com.scrirc.app.data.CatalogCategory
import com.scrirc.app.data.CatalogServer
import com.scrirc.app.data.ServerCatalog
import com.scrirc.app.irc.MonitorStatus
import com.scrirc.app.ui.common.CookieLoader
import kotlinx.coroutines.launch

/**
 * Server monitoring tab: the bundled catalog from docs/chats.txt grouped by
 * language category, with live reachability checks (TLS 6697 -> plain 6667).
 * Servers that are not in the user's list can be added right from here.
 *
 * @param settings текущие настройки; по settings.servers определяется, добавлен ли хост.
 * @param statuses карта «хост -> MonitorStatus» из MessengerViewModel.monitorStatuses;
 *   отсутствие ключа трактуется как MonitorStatus.Unknown.
 * @param viewModel нужен для запуска проверок (refreshMonitor) и добавления сервера (addServer).
 * @param snackbarHostState общий SnackbarHost оболочки — показывает подтверждение добавления.
 * @param query строка поиска вкладки (общая для каталога/поиска); фильтрует по хосту,
 *   основному каналу, описанию и названию категории без учёта регистра.
 * @param modifier модификатор корневого Column (вкладка занимает всё отведённое место).
 *
 * Побочные эффекты: при первом показе запускает не форсированную проверку каталога
 * (force = false — проверяются только ещё не проверенные хосты), кнопка обновления
 * запускает принудительную проверку всех хостов.
 */
@Composable
internal fun MonitorPane(
    settings: AppSettings,
    statuses: Map<String, MonitorStatus>,
    viewModel: MessengerViewModel,
    snackbarHostState: SnackbarHostState,
    query: String,
    modifier: Modifier = Modifier,
) {
    // scope/context нужны только для показа snackbar после добавления сервера из карточки.
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // Первичная загрузка статусов: не форсируем, чтобы не перепроверять уже известные хосты
    // при каждом пересоздании композиции/возврате на вкладку.
    LaunchedEffect(Unit) {
        viewModel.refreshMonitor(ServerCatalog.hosts, force = false)
    }

    // Локализованные названия категорий вычисляем один раз на текущую локаль;
    // они же участвуют в поиске (поиск по названию категории).
    val categoryTitles = ServerCatalog.categories.associate { it.id to stringResource(it.titleRes) }
    // Отфильтрованный каталог: список пар «категория -> её сервера». Категории без совпадений
    // отбрасываются через mapNotNull, чтобы не рисовать пустые заголовки.
    val q = query.trim()
    val filtered: List<Pair<CatalogCategory, List<CatalogServer>>> = remember(q, categoryTitles) {
        ServerCatalog.categories.mapNotNull { category ->
            val title = categoryTitles[category.id].orEmpty()
            val entries = if (q.isEmpty()) {
                category.servers
            } else {
                // Поиск без учёта регистра сразу по четырём полям: хост, основной канал,
                // описание и локализованное имя категории.
                category.servers.filter { entry ->
                    entry.host.contains(q, ignoreCase = true) ||
                        entry.mainChannel.contains(q, ignoreCase = true) ||
                        entry.description.contains(q, ignoreCase = true) ||
                        title.contains(q, ignoreCase = true)
                }
            }
            if (entries.isEmpty()) null else category to entries
        }
    }

    // Сводка для шапки: идёт ли хоть одна проверка (показываем CookieLoader),
    // сколько хостов онлайн и сколько всего хостов в каталоге.
    val checkingAny = ServerCatalog.hosts.any { statuses[it] is MonitorStatus.Checking }
    val onlineCount = ServerCatalog.hosts.count { statuses[it] is MonitorStatus.Online }
    val totalCount = ServerCatalog.hosts.size

    Column(modifier.fillMaxSize()) {
        // --- Шапка: заголовок, сводка «онлайн/всего», индикатор проверки и кнопка обновления ---
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.monitor_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.monitor_summary, onlineCount, totalCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Пока идёт хотя бы одна проверка — крутим компактный индикатор (анимированные
            // «печеньки» CookieLoader), чтобы пользователь видел, что статусы ещё обновляются.
            if (checkingAny) {
                CookieLoader(size = 26.dp)
                Spacer(Modifier.width(6.dp))
            }
            // Ручное обновление: force = true перепроверяет все хосты каталога заново.
            IconButton(onClick = { viewModel.refreshMonitor(ServerCatalog.hosts, force = true) }) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = stringResource(R.string.monitor_refresh),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // --- Содержимое: пустой результат поиска либо сетка категорий с карточками ---
        if (filtered.isEmpty()) {
            // Ни одна категория не дала совпадений по строке поиска (или каталог пуст).
            EmptyState(
                iconRes = R.drawable.ic_public,
                title = stringResource(R.string.chats_no_results),
                body = stringResource(R.string.monitor_search_empty),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            )
        } else {
            // Адаптивная сетка: минимум 360.dp на карточку, поэтому на телефоне одна колонка,
            // на планшете/десктопе — несколько. Заголовок категории растягивается на всю строку
            // (GridItemSpan(maxLineSpan)).
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 360.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                filtered.forEach { (category, entries) ->
                    // Заголовок категории — отдельный элемент сетки на всю ширину.
                    // Ключ "header-<id>" отличает его от ключей карточек.
                    item(
                        key = "header-${category.id}",
                        span = { GridItemSpan(maxLineSpan) },
                    ) {
                        Text(
                            text = categoryTitles[category.id].orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 2.dp),
                        )
                    }
                    // Карточки серверов категории. Индекс в ключе страхует от коллизий, если
                    // в каталоге встретятся одинаковые host+mainChannel внутри категории.
                    gridItemsIndexed(
                        items = entries,
                        key = { index, entry -> "${category.id}:${entry.host}:${entry.mainChannel}:$index" },
                    ) { _, entry ->
                        MonitorCard(
                            entry = entry,
                            status = statuses[entry.host] ?: MonitorStatus.Unknown,
                            added = entry.host in settings.servers,
                            onAdd = {
                                // Добавляем хост без пароля (он задаётся позже вручную, если нужен).
                                // Снекбар показываем только при реальном добавлении; INVALID/EXISTS
                                // для хостов из встроенного каталога практически невозможны.
                                val outcome = viewModel.addServer(entry.host, null, settings.servers)
                                if (outcome == AddServerOutcome.ADDED) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.monitor_added_snackbar, entry.host),
                                        )
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

/**
 * Карточка одного сервера из каталога мониторинга.
 *
 * @param entry запись каталога (хост, основной канал, описание).
 * @param status текущий статус проверки; Unknown до первой проверки.
 * @param added true, если хост уже есть в списке серверов пользователя (settings.servers) —
 *   тогда вместо кнопки «Добавить» показывается отметка «Добавлен».
 * @param onAdd колбэк добавления хоста (вызывает viewModel.addServer в MonitorPane).
 *
 * Состояния: Checking — вместо точки крутится CookieLoader; Online — зелёная точка и зелёная
 * подпись с протоколом/портом/задержкой; Offline — точка цвета error и подпись с причиной;
 * Unknown — нейтральная точка цвета outline. Карточка не хранит состояние, всё приходит сверху.
 */
@Composable
private fun MonitorCard(
    entry: CatalogServer,
    status: MonitorStatus,
    added: Boolean,
    onAdd: () -> Unit,
) {
    // --- Карточка: строка статуса (индикатор + хост/подпись + действие) и блок канал/описание ---
    OutlinedCard(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            // Верхняя строка: слева индикатор состояния, по центру хост и статус, справа действие.
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Индикатор: во время проверки — анимированный лоадер, иначе цветная точка 11.dp.
                // Онлайн — фиксированный зелёный 0xFF2E7D32 (не из темы, чтобы статус читался
                // одинаково в любой палитре Material You), офлайн — цвета error темы,
                // неизвестно — нейтральный outline.
                if (status is MonitorStatus.Checking) {
                    CookieLoader(size = 22.dp)
                } else {
                    val dotColor = when (status) {
                        is MonitorStatus.Online -> Color(0xFF2E7D32)
                        is MonitorStatus.Offline -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.outline
                    }
                    Surface(shape = CircleShape, color = dotColor, modifier = Modifier.size(11.dp)) {}
                }
                Spacer(Modifier.width(10.dp))
                // Название хоста и под ним человекочитаемый статус проверки.
                // Хост обрезается в одну строку с многоточием, чтобы не ломать карточку.
                Column(Modifier.weight(1f)) {
                    Text(
                        text = entry.host,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = monitorStatusLabel(status),
                        style = MaterialTheme.typography.bodySmall,
                        color = when (status) {
                            is MonitorStatus.Offline -> MaterialTheme.colorScheme.error
                            is MonitorStatus.Online -> Color(0xFF2E7D32)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(8.dp))
                // Действие справа: если сервер уже добавлен — компактная отметка с галочкой,
                // иначе тональная кнопка «Добавить». Это единственное интерактивное место карточки.
                if (added) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.monitor_added),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    FilledTonalButton(
                        onClick = onAdd,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    ) {
                        Text(text = stringResource(R.string.monitor_add), style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
            Spacer(Modifier.width(8.dp))
            // Чип основного канала (#channel): показывается, только если он задан в каталоге.
            // secondaryContainer визуально отделяет канал от описания.
            if (entry.mainChannel.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.padding(top = 10.dp),
                ) {
                    Text(
                        text = entry.mainChannel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            // Произвольное текстовое описание из каталога (язык/тематика сервера).
            if (entry.description.isNotBlank()) {
                Text(
                    text = entry.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

/**
 * Превращает [MonitorStatus] в локализованную строку для карточки монитора или шапки чата.
 * Online показывает протокол и порт успешного эндпоинта («TLS 6697»/«TCP 6667») и задержку
 * в миллисекундах; Offline — локализованную причину из ProbeProblem (если проблема неизвестна,
 * подставляется общая строка probe_other).
 */
@Composable
private fun monitorStatusLabel(status: MonitorStatus): String = when (status) {
    MonitorStatus.Unknown -> stringResource(R.string.monitor_unknown)
    MonitorStatus.Checking -> stringResource(R.string.monitor_checking)
    is MonitorStatus.Online -> stringResource(
        R.string.monitor_online,
        "${if (status.endpoint.tls) "TLS" else "TCP"} ${status.endpoint.port}",
        status.latencyMs,
    )
    is MonitorStatus.Offline -> {
        val reason = status.problem?.let { probeProblemLabel(it) } ?: stringResource(R.string.probe_other)
        stringResource(R.string.monitor_offline, reason)
    }
}
