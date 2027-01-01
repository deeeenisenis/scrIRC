// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.theme

// ============================================================================
// Файл: Color.kt
// Что это: статические палитры акцентов для Android 11 (API 30) и случая,
//   когда Material You выключен/недоступен.
// За что отвечает: AccentSpec, палитры AccentBlue/Green/Orange/Pink/Violet,
//   AccentColor.spec() (выбор палитры по настройке) и previewColor() (кружок
//   в настройках).
// Кто вызывает: Theme.kt (схема цветов), SettingsPane (превью акцентов).
// ============================================================================

import androidx.compose.ui.graphics.Color
import com.scrirc.app.data.AccentColor

/**
 * Static accent palettes for Android 11 (Material You / dynamic color is
 * unavailable there). Neutrals are pure grays in [Theme.kt] so the baseline
 * purple tint never leaks through when the user picks another accent.
 */
data class AccentSpec(
    val lightPrimary: Color,
    val lightOnPrimary: Color,
    val lightPrimaryContainer: Color,
    val lightOnPrimaryContainer: Color,
    val lightSecondary: Color,
    val lightOnSecondary: Color,
    val lightSecondaryContainer: Color,
    val lightOnSecondaryContainer: Color,
    val darkPrimary: Color,
    val darkOnPrimary: Color,
    val darkPrimaryContainer: Color,
    val darkOnPrimaryContainer: Color,
    val darkSecondary: Color,
    val darkOnSecondary: Color,
    val darkSecondaryContainer: Color,
    val darkOnSecondaryContainer: Color,
    /** Small swatch shown in the accent picker. */
    val preview: Color,
)

val AccentBlue = AccentSpec(
    lightPrimary = Color(0xFF1565C0),
    lightOnPrimary = Color.White,
    lightPrimaryContainer = Color(0xFFD6E3FF),
    lightOnPrimaryContainer = Color(0xFF001B3D),
    lightSecondary = Color(0xFF565E71),
    lightOnSecondary = Color.White,
    lightSecondaryContainer = Color(0xFFDAE2F9),
    lightOnSecondaryContainer = Color(0xFF131C2B),
    darkPrimary = Color(0xFFA9C7FF),
    darkOnPrimary = Color(0xFF003064),
    darkPrimaryContainer = Color(0xFF00468B),
    darkOnPrimaryContainer = Color(0xFFD6E3FF),
    darkSecondary = Color(0xFFBEC6DC),
    darkOnSecondary = Color(0xFF283141),
    darkSecondaryContainer = Color(0xFF3E4759),
    darkOnSecondaryContainer = Color(0xFFDAE2F9),
    preview = Color(0xFF1565C0),
)

val AccentGreen = AccentSpec(
    lightPrimary = Color(0xFF2E7D32),
    lightOnPrimary = Color.White,
    lightPrimaryContainer = Color(0xFFB7F1B5),
    lightOnPrimaryContainer = Color(0xFF002204),
    lightSecondary = Color(0xFF52634F),
    lightOnSecondary = Color.White,
    lightSecondaryContainer = Color(0xFFD5E8CF),
    lightOnSecondaryContainer = Color(0xFF101F10),
    darkPrimary = Color(0xFF8BD88A),
    darkOnPrimary = Color(0xFF00390A),
    darkPrimaryContainer = Color(0xFF155E1C),
    darkOnPrimaryContainer = Color(0xFFB7F1B5),
    darkSecondary = Color(0xFFB9CCB4),
    darkOnSecondary = Color(0xFF253423),
    darkSecondaryContainer = Color(0xFF3B4B38),
    darkOnSecondaryContainer = Color(0xFFD5E8CF),
    preview = Color(0xFF2E7D32),
)

val AccentOrange = AccentSpec(
    lightPrimary = Color(0xFFA54D00),
    lightOnPrimary = Color.White,
    lightPrimaryContainer = Color(0xFFFFDCC2),
    lightOnPrimaryContainer = Color(0xFF351000),
    lightSecondary = Color(0xFF765847),
    lightOnSecondary = Color.White,
    lightSecondaryContainer = Color(0xFFFFDCC8),
    lightOnSecondaryContainer = Color(0xFF2B170A),
    darkPrimary = Color(0xFFFFB783),
    darkOnPrimary = Color(0xFF562F00),
    darkPrimaryContainer = Color(0xFF7A3E00),
    darkOnPrimaryContainer = Color(0xFFFFDCC2),
    darkSecondary = Color(0xFFE5BFA9),
    darkOnSecondary = Color(0xFF442B1E),
    darkSecondaryContainer = Color(0xFF5D4133),
    darkOnSecondaryContainer = Color(0xFFFFDCC8),
    preview = Color(0xFFA54D00),
)

val AccentPink = AccentSpec(
    lightPrimary = Color(0xFFAD1457),
    lightOnPrimary = Color.White,
    lightPrimaryContainer = Color(0xFFFFD9E2),
    lightOnPrimaryContainer = Color(0xFF3E001C),
    lightSecondary = Color(0xFF725763),
    lightOnSecondary = Color.White,
    lightSecondaryContainer = Color(0xFFFFD9E4),
    lightOnSecondaryContainer = Color(0xFF2A151F),
    darkPrimary = Color(0xFFFFB1C8),
    darkOnPrimary = Color(0xFF650034),
    darkPrimaryContainer = Color(0xFF8E0045),
    darkOnPrimaryContainer = Color(0xFFFFD9E2),
    darkSecondary = Color(0xFFE1BDCA),
    darkOnSecondary = Color(0xFF412732),
    darkSecondaryContainer = Color(0xFF5A3F4A),
    darkOnSecondaryContainer = Color(0xFFFFD9E4),
    preview = Color(0xFFAD1457),
)

/** Original Material 3 baseline palette (the "purple" Android 11 used to force). */
val AccentViolet = AccentSpec(
    lightPrimary = Color(0xFF6750A4),
    lightOnPrimary = Color.White,
    lightPrimaryContainer = Color(0xFFEADDFF),
    lightOnPrimaryContainer = Color(0xFF21005D),
    lightSecondary = Color(0xFF625B71),
    lightOnSecondary = Color.White,
    lightSecondaryContainer = Color(0xFFE8DEF8),
    lightOnSecondaryContainer = Color(0xFF1D192B),
    darkPrimary = Color(0xFFD0BCFF),
    darkOnPrimary = Color(0xFF381E72),
    darkPrimaryContainer = Color(0xFF4F378B),
    darkOnPrimaryContainer = Color(0xFFEADDFF),
    darkSecondary = Color(0xFFCCC2DC),
    darkOnSecondary = Color(0xFF332D41),
    darkSecondaryContainer = Color(0xFF4A4458),
    darkOnSecondaryContainer = Color(0xFFE8DEF8),
    preview = Color(0xFF6750A4),
)

fun AccentColor.spec(): AccentSpec = when (this) {
    AccentColor.BLUE -> AccentBlue
    AccentColor.GREEN -> AccentGreen
    AccentColor.ORANGE -> AccentOrange
    AccentColor.PINK -> AccentPink
    AccentColor.VIOLET -> AccentViolet
}

fun AccentColor.previewColor(): Color = spec().preview
