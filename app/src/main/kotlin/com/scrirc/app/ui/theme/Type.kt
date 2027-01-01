// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.theme

// ============================================================================
// Файл: Type.kt
// Что это: типографика приложения на шрифте Google Sans Flex (OFL-1.1,
//   лицензия в licenses/google-sans/).
// За что отвечает: FontFamily GoogleSansFlex (переменный шрифт) и ScrirTypography —
//   все текстовые стили Material 3 поверх него.
// Кто вызывает: Theme.kt (MaterialTheme(typography = ScrirTypography)).
// ============================================================================

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.scrirc.app.R

/**
 * Google Sans Flex (OFL-1.1) — bundled as a variable font.
 * See licenses/google-sans/.
 */
val GoogleSansFlex = FontFamily(
    Font(R.font.google_sans_flex, FontWeight.Normal),
    Font(R.font.google_sans_flex, FontWeight.Medium),
    Font(R.font.google_sans_flex, FontWeight.SemiBold),
    Font(R.font.google_sans_flex, FontWeight.Bold),
)

private val Default = Typography()

val ScrirTypography = Typography(
    displayLarge = Default.displayLarge.copy(fontFamily = GoogleSansFlex),
    displayMedium = Default.displayMedium.copy(fontFamily = GoogleSansFlex),
    displaySmall = Default.displaySmall.copy(fontFamily = GoogleSansFlex),
    headlineLarge = Default.headlineLarge.copy(fontFamily = GoogleSansFlex),
    headlineMedium = Default.headlineMedium.copy(fontFamily = GoogleSansFlex),
    headlineSmall = Default.headlineSmall.copy(fontFamily = GoogleSansFlex),
    titleLarge = Default.titleLarge.copy(fontFamily = GoogleSansFlex),
    titleMedium = Default.titleMedium.copy(fontFamily = GoogleSansFlex),
    titleSmall = Default.titleSmall.copy(fontFamily = GoogleSansFlex),
    bodyLarge = Default.bodyLarge.copy(fontFamily = GoogleSansFlex),
    bodyMedium = Default.bodyMedium.copy(fontFamily = GoogleSansFlex),
    bodySmall = Default.bodySmall.copy(fontFamily = GoogleSansFlex),
    labelLarge = Default.labelLarge.copy(fontFamily = GoogleSansFlex),
    labelMedium = Default.labelMedium.copy(fontFamily = GoogleSansFlex),
    labelSmall = Default.labelSmall.copy(fontFamily = GoogleSansFlex),
)
