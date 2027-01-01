// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.messenger

/*
 * Avatar.kt — детерминированные буквенные аватары пользователей IRC.
 *
 * Назначение: рисует круглый аватар с первой буквой ника; цвет круга и текста выбирается
 * из фиксированной палитры из 7 цветов по длине ника (а не по хешу), поэтому один и тот же
 * ник всегда получает один и тот же цвет на всех экранах и после перезапуска.
 *
 * Кто вызывает: ChatScreen (аватары отправителей в списке сообщений), при необходимости
 * другие экраны со списком пользователей.
 *
 * Ключевые символы:
 *  - AvatarColors / AvatarPalette — палитра (фон + контрастный цвет текста), 7 цветов;
 *  - avatarPaletteIndex — индекс цвета по количеству code point'ов в нике;
 *  - avatarLetter      — первая буква ника в верхнем регистре (для отображения);
 *  - UserAvatar        — composable: круг с буквой (по умолчанию 34.dp).
 */

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Пара цветов аватара: [background] — заливка круга, [content] — цвет буквы.
 * Для жёлтого фона используется тёмный текст (0xFF3A2A00), для остальных — белый,
 * чтобы контраст буквы оставался читаемым.
 *
 * Avatar colours in order: 1 red, 2 orange, 3 yellow, 4 green, 5 blue, 6 indigo, 7 violet.
 */
internal data class AvatarColors(val background: Color, val content: Color)

/**
 * Палитра из 7 фиксированных Material-цветов (не из динамической темы — чтобы аватары
 * выглядели одинаково при любой палитре Material You):
 *  индекс 0 — красный 0xFFD32F2F,
 *  индекс 1 — оранжевый 0xFFEF6C00,
 *  индекс 2 — жёлтый 0xFFF9A825 (тёмный текст 0xFF3A2A00),
 *  индекс 3 — зелёный 0xFF2E7D32,
 *  индекс 4 — синий 0xFF1565C0,
 *  индекс 5 — индиго 0xFF4527A0,
 *  индекс 6 — фиолетовый 0xFF7B1FA2.
 * Размер палитры (7) задаёт период цикла в avatarPaletteIndex.
 */
internal val AvatarPalette: List<AvatarColors> = listOf(
    AvatarColors(Color(0xFFD32F2F), Color.White),      // 1 red
    AvatarColors(Color(0xFFEF6C00), Color.White),      // 2 orange
    AvatarColors(Color(0xFFF9A825), Color(0xFF3A2A00)), // 3 yellow
    AvatarColors(Color(0xFF2E7D32), Color.White),      // 4 green
    AvatarColors(Color(0xFF1565C0), Color.White),      // 5 blue
    AvatarColors(Color(0xFF4527A0), Color.White),      // 6 indigo
    AvatarColors(Color(0xFF7B1FA2), Color.White),      // 7 violet
)

/**
 * Zero-based palette index: 1 char -> red, ..., 7 -> violet, 8 -> red again.
 *
 * Индекс детерминированно зависит от длины ника: (число code point'ов - 1) % 7.
 * codePointCount, а не length, — чтобы эмодзи/суррогатные пары и прочие Unicode-символы
 * считались как один символ, а не два. Пустой ник -> 0 (красный). Ник предварительно
 * trim-ится, чтобы пробелы не меняли цвет.
 */
internal fun avatarPaletteIndex(nick: String): Int {
    val trimmed = nick.trim()
    if (trimmed.isEmpty()) return 0
    val count = trimmed.codePointCount(0, trimmed.length)
    return (count - 1) % AvatarPalette.size
}

/**
 * Первая буква аватара: первый code point ника (корректно для эмодзи/суррогатов через
 * codePointAt + Character.toChars) в верхнем регистре. Пустой ник (или пробелы) -> "?".
 */
internal fun avatarLetter(nick: String): String {
    val trimmed = nick.trim()
    if (trimmed.isEmpty()) return "?"
    val first = trimmed.codePointAt(0)
    return String(Character.toChars(first)).uppercase()
}

/**
 * Круглый аватар пользователя с первой буквой ника.
 *
 * @param nick ник пользователя; определяет и цвет (avatarPaletteIndex), и букву (avatarLetter).
 * @param modifier внешний модификатор (например, размер/выравнивание из списка сообщений).
 * @param size диаметр круга, по умолчанию 34.dp (размер аватара в списке сообщений).
 *
 * Чисто презентационный composable: цвет и буква вычисляются на каждый вызов дёшево,
 * без remember и без состояния. Фон — CircleShape цвета colors.background, буква —
 * titleSmall, жирная, цвет colors.content.
 */
@Composable
internal fun UserAvatar(nick: String, modifier: Modifier = Modifier, size: Dp = 34.dp) {
    val colors = AvatarPalette[avatarPaletteIndex(nick)]
    Box(
        modifier = modifier
            .size(size)
            .background(colors.background, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = avatarLetter(nick),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = colors.content,
        )
    }
}
