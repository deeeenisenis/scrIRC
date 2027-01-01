// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.common

// ============================================================================
// Файл: MarkdownText.kt
// Что это: Compose-рендерер Markdown-документов в типографике Material 3.
// За что отвечает:
//   • принимает Markdown-строку, парсит её через MarkdownParser (Markdown.kt);
//   • рисует каждый блок своим Composable (заголовки, абзацы, списки, цитаты,
//     код, таблицы-карточки, разделитель);
//   • разбирает инлайн-разметку (код-спаны, жирный, курсив, зачёркивание,
//     ссылки, экранирование, alt-текст картинок) в AnnotatedString.
// Кто вызывает: LicensesDialog и другие диалоги со встроенными документами.
// Ключевые символы: MarkdownText, buildInline, appendInline, InlineColors,
//                   HeadingBlock, TableBlock, CodeBlock.
// ============================================================================

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/**
 * Отрисовывает поддерживаемое [MarkdownParser] подмножество Markdown
 * в типографике Material 3.
 * Renders the Markdown subset understood by [MarkdownParser] in Material 3
 * typography. Tables become stacked cards (one card per row, first cell as the
 * card title, remaining columns as labeled fields) so wide tables stay
 * readable inside dialogs on phones.
 *
 * Почему таблицы — карточки, а не сетка: на узком экране телефона широкие
 * таблицы (например, списки лицензий на несколько колонок) ломают вёрстку;
 * поэтому каждая строка превращается в отдельную карточку, где первая ячейка
 * играет роль заголовка, а остальные — поля «метка: значение».
 *
 * Парсинг выполняется на каждой рекомпозиции (документы короткие и статичные),
 * результаты кэшировать не требуется.
 *
 * @param markdown исходный Markdown-текст документа.
 * @param modifier модификатор корневой колонки.
 * @param style базовый стиль текста для абзацев и списков.
 * @param color цвет обычного текста.
 */
@Composable
fun MarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    // Разбираем документ в список блоков (см. Markdown.kt).
    val blocks = MarkdownParser.parse(markdown)
    val scheme = MaterialTheme.colorScheme
    // Цвета инлайн-элементов собираем один раз из текущей цветовой схемы,
    // чтобы не тащить MaterialTheme в рекурсивный парсер инлайна.
    val inlineColors = InlineColors(
        link = scheme.primary,
        codeText = scheme.onSurface,
        codeBackground = scheme.surfaceContainerHighest,
    )
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Каждому типу блока — свой рендерер; when исчерпывающий благодаря sealed.
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.Heading -> HeadingBlock(block, inlineColors)
                is MarkdownBlock.Paragraph -> InlineText(block.text, style, color, inlineColors)
                is MarkdownBlock.Bullet -> ListRow("•", block.text, style, color, inlineColors)
                is MarkdownBlock.Numbered -> ListRow(block.marker, block.text, style, color, inlineColors)
                is MarkdownBlock.Quote -> QuoteBlock(block, style, inlineColors)
                is MarkdownBlock.Code -> CodeBlock(block)
                is MarkdownBlock.Table -> TableBlock(block, inlineColors)
                MarkdownBlock.Divider -> HorizontalDivider(
                    color = scheme.outlineVariant,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * Набор цветов для инлайн-разметки, извлечённый из темы один раз на документ.
 *
 * @property link цвет ссылок.
 * @property codeText цвет текста код-спанов.
 * @property codeBackground фон код-спанов.
 */
private data class InlineColors(
    val link: Color,
    val codeText: Color,
    val codeBackground: Color,
)

/**
 * Рендер заголовка: уровень 1–3 подбирает стиль типографики, остальные
 * (4–6) рисуются компактным `labelLarge`. Цвет также зависит от уровня:
 * H1 — основной цвет текста, H2/H3 — акцентный primary, H4+ — приглушённый.
 * Для заголовков верхних уровней добавляется небольшой верхний отступ.
 */
@Composable
private fun HeadingBlock(block: MarkdownBlock.Heading, colors: InlineColors) {
    val typography = MaterialTheme.typography
    val scheme = MaterialTheme.colorScheme
    // Уровень заголовка -> стиль текста Material 3.
    val textStyle = when (block.level) {
        1 -> typography.titleLarge
        2 -> typography.titleMedium
        3 -> typography.titleSmall
        else -> typography.labelLarge
    }
    // Уровень заголовка -> цвет (визуальная иерархия).
    val headingColor = when (block.level) {
        1 -> scheme.onSurface
        2, 3 -> scheme.primary
        else -> scheme.onSurfaceVariant
    }
    Text(
        // Внутри заголовка тоже может быть инлайн-разметка (код, курсив и т.п.).
        text = buildInline(block.text, colors),
        style = textStyle,
        color = headingColor,
        modifier = if (block.level <= 2) Modifier.padding(top = 4.dp) else Modifier,
    )
}

/**
 * Абзац/строка с инлайн-разметкой. Межстрочный интервал задан в `em`
 * (1.38), чтобы масштабировался вместе с размером шрифта.
 */
@Composable
private fun InlineText(
    text: String,
    style: TextStyle,
    color: Color,
    colors: InlineColors,
    modifier: Modifier = Modifier,
) {
    Text(
        text = buildInline(text, colors),
        style = style.copy(lineHeight = 1.38.em),
        color = color,
        modifier = modifier,
    )
}

/**
 * Строка списка: слева маркер («•» для маркированного списка или «1.» для
 * нумерованного) фиксированной минимальной ширины, справа — текст пункта,
 * занимающий всё оставшееся место (`weight(1f)`).
 */
@Composable
private fun ListRow(
    marker: String,
    text: String,
    style: TextStyle,
    color: Color,
    colors: InlineColors,
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = marker,
            style = style,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.widthIn(min = 22.dp),
        )
        Spacer(Modifier.width(4.dp))
        InlineText(text, style, color, colors, Modifier.weight(1f))
    }
}

/**
 * Цитата: вертикальная акцентная полоска слева (3.dp, primary) высотой во
 * весь текст блока (`IntrinsicSize.Min` + `fillMaxHeight`) и курсивный текст
 * приглушённого цвета справа.
 */
@Composable
private fun QuoteBlock(block: MarkdownBlock.Quote, style: TextStyle, colors: InlineColors) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(scheme.primary, RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(10.dp))
        InlineText(
            text = block.text,
            style = style.copy(fontStyle = FontStyle.Italic),
            color = scheme.onSurfaceVariant,
            colors = colors,
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * Блок кода: карточка со скруглёнными углами и моноширинным шрифтом.
 * Длинные строки не переносятся, а прокручиваются по горизонтали
 * (`horizontalScroll`), чтобы сохранить выравнивание кода.
 * Поле [MarkdownBlock.Code.language] сейчас не отображается (подсветки нет).
 */
@Composable
private fun CodeBlock(block: MarkdownBlock.Code) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = block.code,
            style = MaterialTheme.typography.bodySmall.copy(
                fontFamily = FontFamily.Monospace,
                lineHeight = 1.35.em,
            ),
            color = scheme.onSurface,
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(12.dp),
        )
    }
}

/**
 * Таблица в виде стопки карточек (по одной на строку данных).
 * Первая ячейка строки — заголовок карточки (`titleSmall`); начиная со второй
 * каждая колонка выводится строкой «метка из headers + значение», метка
 * фиксированной ширины 78.dp. Так широкая таблица остаётся читаемой на телефоне.
 */
@Composable
private fun TableBlock(table: MarkdownBlock.Table, colors: InlineColors) {
    val scheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        table.rows.forEach { row ->
            // На всякий случай пропускаем пустые строки (без первой ячейки).
            if (row.isEmpty()) return@forEach
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = scheme.surfaceContainerLow,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    // Первая ячейка — заголовок карточки.
                    Text(
                        text = buildInline(row.first(), colors),
                        style = MaterialTheme.typography.titleSmall,
                        color = scheme.onSurface,
                    )
                    // Остальные колонки: подпись из шапки таблицы + значение.
                    for (column in 1 until row.size) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = table.headers.getOrElse(column) { "" },
                                style = MaterialTheme.typography.labelSmall,
                                color = scheme.onSurfaceVariant,
                                modifier = Modifier
                                    .width(78.dp)
                                    .padding(top = 1.dp),
                            )
                            Text(
                                text = buildInline(row[column], colors),
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 1.32.em),
                                color = scheme.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Преобразует инлайн-Markdown (код-спаны, жирный, курсив, зачёркивание, ссылки)
 * в [AnnotatedString].
 * Converts inline Markdown (code spans, bold, italic, strikethrough, links) into an [AnnotatedString].
 */
private fun buildInline(text: String, colors: InlineColors): AnnotatedString =
    buildAnnotatedString { appendInline(this, text, colors) }

/**
 * Рекурсивный ручной сканер инлайн-разметки: посимвольно идёт по [text],
 * распознаёт конструкции и дописывает их в [builder] со стилями.
 *
 * Поддерживается:
 *  - экранирование `\X` — выводит X как обычный символ;
 *  - код-спан `` `...` `` — моноширинный шрифт на фоне codeBackground;
 *  - ссылка `[label](url)` — для http/https кликабельная (LinkAnnotation.Url),
 *    для прочих схем просто подчёркнутый акцентный текст;
 *  - картинка `![alt](url)` — картинки не грузятся, выводится alt-текст;
 *  - жирный `**...**` / `__...__`;
 *  - зачёркнутый `~~...~~`;
 *  - курсив `*...*` / `_..._`.
 *
 * Содержимое выделений разбирается рекурсивно (вложенная разметка работает).
 * Если закрывающий маркер не найден, символ трактуется как обычный текст.
 * Обычные символы копятся пачкой до ближайшего возможного маркера — это
 * ускоряет проход и уменьшает число вызовов `append`.
 *
 * @param builder приёмник разметки (AnnotatedString.Builder).
 * @param text разбираемый фрагмент.
 * @param colors цвета ссылок и кода из текущей темы.
 */
private fun appendInline(
    builder: AnnotatedString.Builder,
    text: String,
    colors: InlineColors,
) {
    var i = 0
    while (i < text.length) {
        val ch = text[i]

        // Экранирование: обратная косая черта экранирует следующий символ.
        if (ch == '\\' && i + 1 < text.length) {
            builder.append(text[i + 1])
            i += 2
            continue
        }

        // --- Код-спан: `текст` ---------------------------------------------
        if (ch == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                builder.pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = colors.codeBackground,
                        color = colors.codeText,
                    ),
                )
                builder.append(text.substring(i + 1, end))
                builder.pop()
                i = end + 1
                continue
            }
        }

        // --- Ссылка: [подпись](url) -----------------------------------------
        if (ch == '[') {
            val close = text.indexOf(']', i + 1)
            // После ] сразу должна идти (, а URL — непустым.
            if (close > i + 1 && close + 1 < text.length && text[close + 1] == '(') {
                val endParen = text.indexOf(')', close + 2)
                if (endParen > close + 2) {
                    val label = text.substring(i + 1, close)
                    val url = text.substring(close + 2, endParen).trim()
                    val linkStyle = SpanStyle(
                        color = colors.link,
                        textDecoration = TextDecoration.Underline,
                    )
                    // Кликабельной делаем только http(s)-ссылку: прочие схемы
                    // (file:, javascript: и т.п.) безопасности ради не открываем.
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        builder.pushLink(LinkAnnotation.Url(url, TextLinkStyles(linkStyle)))
                    } else {
                        builder.pushStyle(linkStyle)
                    }
                    // Подпись ссылки может содержать вложенную разметку.
                    appendInline(builder, label, colors)
                    builder.pop()
                    i = endParen + 1
                    continue
                }
            }
        }

        // --- Картинка: ![alt](url) ------------------------------------------
        if (ch == '!' && i + 1 < text.length && text[i + 1] == '[') {
            // Images are not loaded in license documents; show their alt text as a link would.
            val close = text.indexOf(']', i + 2)
            if (close > i + 1 && close + 1 < text.length && text[close + 1] == '(') {
                val endParen = text.indexOf(')', close + 2)
                if (endParen > close + 2) {
                    // Вместо изображения выводим его alt-текст (с разметкой).
                    appendInline(builder, text.substring(i + 2, close), colors)
                    i = endParen + 1
                    continue
                }
            }
        }

        // --- Жирный: **текст** или __текст__ --------------------------------
        if ((ch == '*' || ch == '_') && i + 1 < text.length && text[i + 1] == ch) {
            val marker = "$ch$ch"
            val end = text.indexOf(marker, i + 2)
            if (end > i + 2) {
                builder.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                appendInline(builder, text.substring(i + 2, end), colors)
                builder.pop()
                i = end + 2
                continue
            }
        }

        // --- Зачёркивание: ~~текст~~ ----------------------------------------
        if (ch == '~' && i + 1 < text.length && text[i + 1] == '~') {
            val end = text.indexOf("~~", i + 2)
            if (end > i + 2) {
                builder.pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough))
                appendInline(builder, text.substring(i + 2, end), colors)
                builder.pop()
                i = end + 2
                continue
            }
        }

        // --- Курсив: *текст* или _текст_ ------------------------------------
        if (ch == '*' || ch == '_') {
            val end = text.indexOf(ch, i + 1)
            if (end > i + 1) {
                builder.pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                appendInline(builder, text.substring(i + 1, end), colors)
                builder.pop()
                i = end + 1
                continue
            }
        }

        // Plain run up to the next character that could start inline markup.
        // Ни один маркер не сработал — копируем подряд идущие обычные символы
        // до следующего потенциального начала разметки.
        var next = i + 1
        while (next < text.length && text[next] !in "\\`[*_~!") next++
        builder.append(text, i, next)
        i = next
    }
}
