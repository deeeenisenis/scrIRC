// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.common

// ============================================================================
// Файл: Format.kt
// Что это: утилиты форматирования времени для списков чатов и пузырей сообщений.
// За что отвечает: formatTime — компактная метка времени, зависящая от того,
//                  насколько давно было сообщение (сегодня / этот год / раньше).
// Кто вызывает: экраны списка чатов и ленты сообщений мессенджера.
// Ключевые символы: formatTime.
// ============================================================================

import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Компактная метка времени для списков чатов и пузырей сообщений.
 * Compact timestamp for chat lists and bubbles: "HH:mm" today, "d MMM" this
 * year, a short date otherwise. Uses the app's current locale for month names.
 *
 * Три уровня детализации (от свежего к старому):
 *  1. сегодня — только время, например «14:05»;
 *  2. в пределах текущего года — день и сокращённое название месяца, «5 мар.»;
 *  3. прошлые годы — короткая дата в формате локали (`DateFormat.SHORT`).
 *
 * @param timestamp момент сообщения в миллисекундах от эпохи (Unix time).
 * @param now текущее время для сравнения (параметр нужен для тестируемости).
 * @param locale локаль для названий месяцев и формата даты; по умолчанию текущая
 *        локаль процесса (её же выставляет [com.scrirc.app.i18n.AppLocale]).
 * @param zone часовой пояс, в котором определяется «сегодня» и печатается время.
 * @return отформатированная строка или пустая строка, если [timestamp] <= 0
 *         (некорректная/отсутствующая метка времени).
 */
fun formatTime(
    timestamp: Long,
    now: Long = System.currentTimeMillis(),
    locale: Locale = Locale.getDefault(),
    zone: TimeZone = TimeZone.getDefault(),
): String {
    // 0 и отрицательные значения считаем «времени нет» — пузырь без метки.
    if (timestamp <= 0L) return ""
    // Разворачиваем обе даты в один и тот же пояс и локаль, чтобы корректно
    // сравнивать год и день года (а не полагаться на дефолтный пояс JVM).
    val then = Calendar.getInstance(zone, locale).apply { timeInMillis = timestamp }
    val today = Calendar.getInstance(zone, locale).apply { timeInMillis = now }
    return when {
        // Тот же год и тот же день года -> сегодня: только часы и минуты.
        then.get(Calendar.YEAR) == today.get(Calendar.YEAR) &&
            then.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR) ->
            SimpleDateFormat("HH:mm", locale).apply { timeZone = zone }.format(Date(timestamp))

        // Тот же год, но другой день -> «день + месяц» без года.
        then.get(Calendar.YEAR) == today.get(Calendar.YEAR) ->
            SimpleDateFormat("d MMM", locale).apply { timeZone = zone }.format(Date(timestamp))

        // Прошлые годы -> короткая дата в формате выбранной локали.
        else -> DateFormat.getDateInstance(DateFormat.SHORT, locale)
            .also { it.timeZone = zone }
            .format(Date(timestamp))
    }
}
