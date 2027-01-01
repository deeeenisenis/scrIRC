// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.common

// ============================================================================
// Файл: SystemBarAppearance.kt
// Что это: Composable-помощник для настройки контраста иконок системных баров
//          (статус-бар и навигационная панель) на каждом экране.
// Зачем: приложение работает в режиме edge-to-edge, контент рисуется под
//        барами; цвет иконок (светлые/тёмные) зависит от фона текущего экрана.
// Кто вызывает: MessengerScreen, SetupPage (OnboardingFlow), WelcomeScreen,
//               HomeScreen.
// Ключевые символы: SystemBarAppearance.
// ============================================================================

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Задаёт контраст иконок статус-бара и навигационной панели для текущего экрана.
 * Sets status/navigation bar icon contrast for the currently visible screen.
 * [lightIcons] = true means white icons (dark background, e.g. the wallpaper
 * welcome screen or a dark app theme).
 *
 * Логика инвертирована относительно системного флага: в Android
 * `isAppearanceLightStatusBars = true` означает ТЁМНЫЕ иконки (для светлого
 * фона). Поэтому передаём `!lightIcons`.
 *
 * Побочный эффект выполняется в [SideEffect]: он синхронизирует состояние окна
 * с композицией после каждого успешного кадра — при смене темы или переходе
 * между экранами с разным фоном иконки оперативно перекрашиваются.
 *
 * @param lightIcons `true` — белые (светлые) иконки для тёмного фона (тёмная
 *        тема или приветственный экран с обоями); `false` — тёмные иконки для
 *        светлого фона.
 */
@Composable
fun SystemBarAppearance(lightIcons: Boolean) {
    val view = LocalView.current
    // В превью Android Studio окна нет — не пытаемся трогать Window.
    if (!view.isInEditMode) {
        SideEffect {
            // Контекст View может не быть Activity (например, в тестах/превью) —
            // тогда просто ничего не делаем.
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            // InsetsController (совместимая обёртка AppCompat) управляет
            // «светлостью» системных иконок.
            WindowCompat.getInsetsController(window, view).apply {
                // Инверсия: lightIcons = true -> светлые (белые) иконки -> флаг false.
                isAppearanceLightStatusBars = !lightIcons
                isAppearanceLightNavigationBars = !lightIcons
            }
        }
    }
}
