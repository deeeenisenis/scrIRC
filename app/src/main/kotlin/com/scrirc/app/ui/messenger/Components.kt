// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.messenger

/*
 * Components.kt — небольшие общие UI-компоненты и форматтеры для экранов мессенджера.
 *
 * Назначение: переиспользуемые «кирпичики», которые нужны сразу нескольким экранам:
 *  - EmptyState           — центрированная заглушка «пусто» с иконкой в круге (пустой список
 *                           чатов/серверов, пустой результат поиска и т.п.);
 *  - looksLikeChannelName — эвристика «канал или ник» по первому символу (#, &, +, !);
 *  - serverStateLabel     — человекочитаемое состояние подключения (для карточки сервера,
 *                           шапки чата, диалогов);
 *  - probeProblemLabel    — локализованная причина неудачи пробирования эндпоинта.
 *
 * Кто вызывает: MonitorPane, ServersPane, ChatListPane, ChatScreen, MessengerScreen.
 *
 * Ключевые символы: EmptyState, looksLikeChannelName, serverStateLabel, probeProblemLabel.
 */

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.scrirc.app.R
import com.scrirc.engine.ConnectionState
import com.scrirc.engine.ProbeProblem

/**
 * Centered placeholder with an icon in a tonal circle, used by empty chat/server lists.
 *
 * @param iconRes ресурс иконки (R.drawable.ic_*), рисуется в круге secondaryContainer.
 * @param title крупный заголовок-причина (titleLarge, onSurface).
 * @param body пояснение под заголовком (bodyMedium, onSurfaceVariant).
 * @param modifier модификатор выравнивается по центру; обычно передают fillMaxSize/weight.
 *
 * Внутри: круг 72.dp с иконкой 34.dp, отступ 16.dp, заголовок, отступ 6.dp, описание.
 * Тексты центрированы (TextAlign.Center). Не имеет состояния и побочных эффектов.
 */
@Composable
internal fun EmptyState(
    iconRes: Int,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Иконка-«эмблема»: тональный круг secondaryContainer 72.dp и иконка 34.dp по центру.
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(72.dp)) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(iconRes),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(34.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Channel names start with a channel prefix (#, &, +, !); everything else is a nick.
 *
 * Обычные и «локальные» префиксы каналов IRC: # и & (глобальные/локальные), + и ! (модели
 * доступа некоторых сетей). Используется, чтобы отличить канал от приватного чата, когда
 * под рукой нет флага isPrivate (например, при восстановлении последнего чата).
 */
internal fun looksLikeChannelName(target: String): Boolean =
    target.isNotEmpty() && target[0] in charArrayOf('#', '&', '+', '!')

/**
 * Human-readable connection state for a server card or chat header.
 *
 * @param state состояние из ConnectionState (или null, если сессии ещё нет).
 * @param возвращает локализованную строку; для null/Idle — пустую строку (подпись не рисуется).
 *
 * Особенности форматирования:
 *  - Connecting показывает host:port, к которому идёт подключение;
 *  - Connected — ник, под которым вошли;
 *  - Reconnecting — задержку до следующей попытки в секундах и номер попытки: delayMillis
 *    округляется вверх ((delayMillis + 999) / 1000 — целочисленное «потолок» деления на 1000).
 */
@Composable
internal fun serverStateLabel(state: ConnectionState?): String = when (state) {
    // null и Idle (сессия создана, но подключение не запускалось) — подписи нет.
    null, ConnectionState.Idle -> ""
    is ConnectionState.Probing -> stringResource(R.string.server_state_probing)
    // Показываем, куда именно сейчас коннектимся (после автопробирования порт уже известен).
    is ConnectionState.Connecting -> stringResource(
        R.string.server_state_connecting,
        state.endpoint.host,
        state.endpoint.port,
    )
    is ConnectionState.Connected -> stringResource(R.string.server_state_connected, state.nick)
    // Округляем задержку до секунд вверх, чтобы «1 мс» не отображалось как «0 с».
    is ConnectionState.Reconnecting -> stringResource(
        R.string.server_state_reconnecting,
        ((state.delayMillis + 999) / 1000).toInt(),
        state.attempt,
    )
    is ConnectionState.Failed -> stringResource(R.string.server_state_failed)
    ConnectionState.Disconnected -> stringResource(R.string.server_state_disconnected)
}

/**
 * Localised reason why probing one endpoint failed.
 *
 * @param problem одна из причин ProbeProblem (неизвестный хост, таймаут, отказ, закрытие
 *   соединения, ошибка TLS, прочее); каждый вариант маппится в свой строковый ресурс,
 *   чтобы в списке попыток пробинга было понятно, почему эндпоинт не подошёл.
 */
@Composable
internal fun probeProblemLabel(problem: ProbeProblem): String = stringResource(
    when (problem) {
        ProbeProblem.UNKNOWN_HOST -> R.string.probe_unknown_host
        ProbeProblem.TIMEOUT -> R.string.probe_timeout
        ProbeProblem.CONNECTION_REFUSED -> R.string.probe_refused
        ProbeProblem.CONNECTION_CLOSED -> R.string.probe_closed
        ProbeProblem.TLS_FAILED -> R.string.probe_tls
        ProbeProblem.OTHER -> R.string.probe_other
    },
)
