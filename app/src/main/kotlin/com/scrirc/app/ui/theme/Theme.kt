// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.theme

// ============================================================================
// Файл: Theme.kt
// Что это: корневая тема Compose (Material You).
// За что отвечает: светлая/тёмная/системная схема; на Android 12+ с включённым
//   Material You берёт динамические цвета обоев, иначе строит нейтральную
//   схему с выбранным статическим акцентом (Color.kt) — без «фиолетового» фона.
//   Подключает шрифт Google Sans Flex (Type.kt) и системные цвета баров.
// Кто вызывает: MainActivity (ScrirTheme { ... }).
// Ключевые символы: ScrirTheme, lightScheme, darkScheme.
// ============================================================================

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.scrirc.app.data.AccentColor

private val NeutralLight = lightColorScheme(
    background = Color(0xFFFCFCFC),
    onBackground = Color(0xFF1B1B1B),
    surface = Color(0xFFFCFCFC),
    onSurface = Color(0xFF1B1B1B),
    surfaceVariant = Color(0xFFE4E4E4),
    onSurfaceVariant = Color(0xFF474747),
    inverseSurface = Color(0xFF303030),
    inverseOnSurface = Color(0xFFF1F1F1),
    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    outline = Color(0xFF777777),
    outlineVariant = Color(0xFFC6C6C6),
    scrim = Color.Black,
    surfaceBright = Color(0xFFFCFCFC),
    surfaceContainer = Color(0xFFF0F0F0),
    surfaceContainerHigh = Color(0xFFEAEAEA),
    surfaceContainerHighest = Color(0xFFE4E4E4),
    surfaceContainerLow = Color(0xFFF6F6F6),
    surfaceContainerLowest = Color.White,
    surfaceDim = Color(0xFFDADADA),
)

private val NeutralDark = darkColorScheme(
    background = Color(0xFF121212),
    onBackground = Color(0xFFE6E6E6),
    surface = Color(0xFF121212),
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF444444),
    onSurfaceVariant = Color(0xFFC6C6C6),
    inverseSurface = Color(0xFFE6E6E6),
    inverseOnSurface = Color(0xFF303030),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF919191),
    outlineVariant = Color(0xFF444444),
    scrim = Color.Black,
    surfaceBright = Color(0xFF3A3A3A),
    surfaceContainer = Color(0xFF1E1E1E),
    surfaceContainerHigh = Color(0xFF292929),
    surfaceContainerHighest = Color(0xFF333333),
    surfaceContainerLow = Color(0xFF1A1A1A),
    surfaceContainerLowest = Color(0xFF0C0C0C),
    surfaceDim = Color(0xFF121212),
)

private fun lightScheme(accent: AccentSpec): ColorScheme = NeutralLight.copy(
    primary = accent.lightPrimary,
    onPrimary = accent.lightOnPrimary,
    primaryContainer = accent.lightPrimaryContainer,
    onPrimaryContainer = accent.lightOnPrimaryContainer,
    inversePrimary = accent.darkPrimary,
    secondary = accent.lightSecondary,
    onSecondary = accent.lightOnSecondary,
    secondaryContainer = accent.lightSecondaryContainer,
    onSecondaryContainer = accent.lightOnSecondaryContainer,
    tertiary = accent.lightSecondary,
    onTertiary = accent.lightOnSecondary,
    tertiaryContainer = accent.lightSecondaryContainer,
    onTertiaryContainer = accent.lightOnSecondaryContainer,
    surfaceTint = accent.lightPrimary,
)

private fun darkScheme(accent: AccentSpec): ColorScheme = NeutralDark.copy(
    primary = accent.darkPrimary,
    onPrimary = accent.darkOnPrimary,
    primaryContainer = accent.darkPrimaryContainer,
    onPrimaryContainer = accent.darkOnPrimaryContainer,
    inversePrimary = accent.lightPrimary,
    secondary = accent.darkSecondary,
    onSecondary = accent.darkOnSecondary,
    secondaryContainer = accent.darkSecondaryContainer,
    onSecondaryContainer = accent.darkOnSecondaryContainer,
    tertiary = accent.darkSecondary,
    onTertiary = accent.darkOnSecondary,
    tertiaryContainer = accent.darkSecondaryContainer,
    onTertiaryContainer = accent.darkOnSecondaryContainer,
    surfaceTint = accent.darkPrimary,
)

/**
 * Material You: wallpaper-based dynamic colors on Android 12+ when enabled;
 * otherwise a neutral scheme with the user's static [accentColor] (so Android 11
 * is not stuck with the baseline purple tint).
 */
@Composable
fun ScrirTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    accentColor: AccentColor = AccentColor.BLUE,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        else -> {
            val spec = accentColor.spec()
            if (darkTheme) darkScheme(spec) else lightScheme(spec)
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = ScrirTypography,
        content = content,
    )
}
