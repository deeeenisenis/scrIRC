// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.home

// ============================================================================
// Файл: HomeScreen.kt
// Что это: устаревший экран-заглушка «онбординг завершён» (итоговая сводка:
//          ник, список серверов, кнопка-подсказка). Показывает, что мастер
//          настройки пройден.
// ВАЖНО: сейчас НЕ используется — после онбординга MainActivity показывает
//        MessengerScreen, а этот файл оставлен как задел/исторический
//        placeholder (не удалять). Ни один экран на HomeScreen не ссылается.
// Кто вызывает: никто в текущей сборке (исторически вызывался из MainActivity).
// Ключевые символы: HomeScreen, SectionTitle, InfoCard.
// ============================================================================

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.scrirc.app.R
import com.scrirc.app.data.AppSettings
import com.scrirc.app.ui.common.SystemBarAppearance

/**
 * Завершающий экран-заглушка после онбординга.
 * Landing screen after onboarding. The real messenger UI (chats, servers,
 * bottom navigation) replaces this placeholder in the next milestones.
 *
 * Сейчас не подключён к навигации (см. шапку файла): реальный мессенджер
 * показывает MessengerScreen. Экран оставлен для совместимости/задела.
 *
 * Содержимое: значок-галочка, приветствие (с ником, если он задан), карточка
 * профиля (ник) и список выбранных серверов либо строка-заглушка «серверов нет».
 *
 * @param settings текущие настройки приложения (ник и список хостов серверов).
 */
@Composable
fun HomeScreen(settings: AppSettings) {
    // Определяем темноту фона поверхности, чтобы выбрать цвет иконок системных
    // баров: на тёмной поверхности нужны светлые (белые) иконки.
    val darkSurface = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    SystemBarAppearance(lightIcons = darkSurface)

    // Scaffold с отступами safeDrawing (бары + вырезы) и фоном поверхности темы.
    Scaffold(
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        // Центрируем колонку по горизонтали; ограничение ширины 560.dp делает
        // вёрстку читаемой на планшетах и в ландшафте.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .widthIn(max = 560.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Круглая плашка с галочкой — визуальный «успех».
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.size(56.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                // Заголовок: персональное приветствие, если ник уже введён.
                Text(
                    text = if (settings.nick.isNotBlank()) {
                        stringResource(R.string.home_done_named, settings.nick)
                    } else {
                        stringResource(R.string.home_done_title)
                    },
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                // Поясняющий текст под заголовком.
                Text(
                    text = stringResource(R.string.home_done_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // --- Секция «Профиль»: только если ник задан --------------------
                if (settings.nick.isNotBlank()) {
                    SectionTitle(stringResource(R.string.home_profile_title))
                    InfoCard {
                        Icon(
                            painter = painterResource(R.drawable.ic_person),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.home_nick, settings.nick),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }

                // --- Секция «Серверы»: список или заглушка «пусто» ---------------
                SectionTitle(stringResource(R.string.home_servers_title))
                if (settings.servers.isEmpty()) {
                    Text(
                        text = stringResource(R.string.home_no_servers),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    // Каждый хост — отдельная карточка с иконкой DNS.
                    settings.servers.forEach { host ->
                        InfoCard {
                            Icon(
                                painter = painterResource(R.drawable.ic_dns),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = host,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Заголовок секции экрана: `titleMedium`, основной цвет текста, с небольшим
 * верхним отступом для визуального отделения от предыдущего блока.
 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 8.dp),
    )
}

/**
 * Универсальная карточка-строка на всю ширину: скруглённый `Surface` цвета
 * surfaceContainerLow с горизонтальным рядом внутри. [content] получает
 * готовый `Row`-контекст, поэтому обычно состоит из иконки, `Spacer` и текста.
 */
@Composable
private fun InfoCard(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content()
        }
    }
}
