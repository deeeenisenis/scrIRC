// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.ui.common

// ============================================================================
// Файл: Markdown.kt
// Что это: лёгкий Markdown-парсер без внешних зависимостей, разбивающий текст
//          на блочные элементы (заголовки, абзацы, списки, цитаты, код, таблицы).
// Зачем: в приложении встроены документы (лицензии, уведомления, справка),
//        оформленные в Markdown; парсер превращает их в структуру для рендера.
// Связи: результат ([MarkdownBlock]) отображает MarkdownText.kt; инлайн-разметка
//        (жирный, курсив, код, зачёркивание, ссылки) разбирается там же.
// Кто вызывает: MarkdownText (через MarkdownParser.parse).
// Ключевые символы: MarkdownBlock, MarkdownParser.parse, parseTableRow,
//                   isTableSeparator.
// ============================================================================

/**
 * Блочные элементы, которые возвращает [MarkdownParser].
 * Block-level elements produced by [MarkdownParser].
 *
 * Закрытая иерархия (`sealed interface`): когда в `MarkdownText` идёт `when`
 * по типу блока, компилятор проверяет полноту — новый вид блока нельзя забыть
 * обработать.
 */
sealed interface MarkdownBlock {
    /**
     * Заголовок уровня [level] (1..6) с текстом [text].
     * Inline-разметка внутри текста ещё не разобрана — это делает рендер.
     */
    data class Heading(val level: Int, val text: String) : MarkdownBlock

    /** Обычный абзац; строки-продолжения склеены пробелом в [text]. */
    data class Paragraph(val text: String) : MarkdownBlock

    /** Пункт маркированного списка (`-`, `*` или `+`); [text] — содержимое пункта. */
    data class Bullet(val text: String) : MarkdownBlock

    /**
     * Пункт нумерованного списка.
     * @property marker исходный маркер с точкой/скобкой, например «1.» или «2)».
     * @property text содержимое пункта без маркера.
     */
    data class Numbered(val marker: String, val text: String) : MarkdownBlock

    /** Цитата: строки, начинавшиеся с `>`, склеенные в один [text]. */
    data class Quote(val text: String) : MarkdownBlock

    /**
     * Блок кода в тройных обратных кавычках.
     * @property code содержимое блока (переводы строк сохранены).
     * @property language язык из первой строки-ограждения (например, "kotlin"),
     *           либо `null`, если он не указан.
     */
    data class Code(val code: String, val language: String? = null) : MarkdownBlock

    /**
     * Таблица в pipe-синтаксисе.
     * @property headers заголовки столбцов (первая строка таблицы).
     * @property rows строки данных; каждая строка дополнена/обрезана до
     *           `headers.size` пустыми ячейками.
     */
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock

    /** Горизонтальная разделительная линия (`---`, `***`, `___`). */
    data object Divider : MarkdownBlock
}

/**
 * Небольшой Markdown-парсер без зависимостей для встроенных документов
 * (лицензии, уведомления, справка).
 * Small, dependency-free Markdown parser for bundled documents (licenses,
 * notices, help pages). Supports what those documents actually use: ATX and
 * setext headings, paragraphs, bullet and numbered lists, blockquotes, fenced
 * code blocks, horizontal rules and pipe tables. Inline formatting (bold,
 * italic, code spans, strikethrough, links) is handled by [MarkdownText].
 *
 * Парсер намеренно однопроходный и минималистичный: поддерживается ровно то,
 * что реально встречается в поставляемых документах, без вложенных списков,
 * HTML и прочих расширений. Возвращает список блоков, а не дерево.
 */
object MarkdownParser {
    /** ATX-заголовок: «## Текст» (1–6 решёток, необязательные закрывающие решётки). */
    private val ATX_HEADING = Regex("""^(#{1,6})\s+(.*?)\s*#*\s*$""")

    /** Маркированный пункт: «- », «* » или «+ » в начале строки. */
    private val BULLET = Regex("""^[-*+]\s+(.*)$""")

    /** Нумерованный пункт: «1. » или «1) » с захватом самого маркера. */
    private val NUMBERED = Regex("""^(\d+[.)])\s+(.*)$""")

    /**
     * Строка-разделитель под таблицей: `|---|:---:|---:|` и т.п.
     * Допускает ведущий/замыкающий `|`, выравнивание двоеточиями и минимум
     * три дефиса в каждой ячейке.
     */
    private val TABLE_SEPARATOR = Regex("""^\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)*\|?$""")

    /**
     * Разбирает Markdown-документ в последовательность блочных элементов.
     *
     * Алгоритм: идём по строкам; «текущий абзац» накапливается в изменяемом
     * списке и сбрасывается при встрече любого блочного маркера или пустой
     * строки. Блоки кода, таблицы и цитаты захватывают сразу несколько строк.
     * Строки переносятся в единый формат `\n` (CRLF и CR нормализуются).
     *
     * @param markdown исходный текст документа.
     * @return список блоков в порядке следования; пустой для пустого ввода.
     */
    fun parse(markdown: String): List<MarkdownBlock> {
        // Нормализуем переводы строк, чтобы не зависеть от платформы/файла.
        val lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split('\n')
        val blocks = mutableListOf<MarkdownBlock>()
        // Буфер незавершённого абзаца (его строки склеиваются пробелом).
        val paragraph = mutableListOf<String>()

        /** Сбрасывает накопленный абзац в блок [MarkdownBlock.Paragraph]. */
        fun flushParagraph() {
            if (paragraph.isNotEmpty()) {
                blocks += MarkdownBlock.Paragraph(paragraph.joinToString(" "))
                paragraph.clear()
            }
        }

        var i = 0
        while (i < lines.size) {
            val trimmed = lines[i].trim()

            // Пустая строка завершает абзац и пропускается.
            if (trimmed.isEmpty()) {
                flushParagraph()
                i++
                continue
            }

            // --- Блок кода в тройных обратных кавычках ------------------------
            if (trimmed.startsWith("```")) {
                flushParagraph()
                // Язык после ``` (необязателен); пустую строку превращаем в null.
                val language = trimmed.removePrefix("```").trim().ifEmpty { null }
                val code = mutableListOf<String>()
                i++
                // Копим строки до закрывающего ``` или конца документа.
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    code += lines[i]
                    i++
                }
                // Съедаем закрывающее ограждение, если оно есть.
                if (i < lines.size) i++
                blocks += MarkdownBlock.Code(code.joinToString("\n"), language)
                continue
            }

            // Setext headings ("Title\n=====" / "Title\n-----") and horizontal rules.
            // «===» под текстом абзаца -> заголовок 1 уровня; без текста — игнор.
            if (trimmed.matches(Regex("""=+"""))) {
                if (paragraph.isNotEmpty()) {
                    blocks += MarkdownBlock.Heading(1, paragraph.joinToString(" "))
                    paragraph.clear()
                }
                i++
                continue
            }
            // «---», «***», «___»: если есть текст абзаца над строкой — это
            // setext-заголовок 2 уровня; если абзаца нет — горизонтальная черта.
            if (trimmed.matches(Regex("""-{3,}""")) || trimmed.matches(Regex("""\*{3,}""")) || trimmed.matches(Regex("""_{3,}"""))) {
                if (paragraph.isNotEmpty()) {
                    blocks += MarkdownBlock.Heading(2, paragraph.joinToString(" "))
                    paragraph.clear()
                } else {
                    blocks += MarkdownBlock.Divider
                }
                i++
                continue
            }

            // --- ATX-заголовок «## ...» ---------------------------------------
            val heading = ATX_HEADING.matchEntire(trimmed)
            if (heading != null) {
                flushParagraph()
                // Уровень = число решёток (длина группы 1), текст — группа 2.
                blocks += MarkdownBlock.Heading(heading.groupValues[1].length, heading.groupValues[2])
                i++
                continue
            }

            // --- Pipe-таблица --------------------------------------------------
            // Текущая строка содержит «|», а следующая — разделитель `|---|`.
            if (trimmed.contains('|') && i + 1 < lines.size && isTableSeparator(lines[i + 1])) {
                flushParagraph()
                val headers = parseTableRow(trimmed)
                // Пропускаем строку заголовков и строку-разделитель.
                i += 2
                val rows = mutableListOf<List<String>>()
                // Строки данных идут подряд, пока содержат «|» и не пусты.
                while (i < lines.size) {
                    val rowLine = lines[i].trim()
                    if (rowLine.isEmpty() || !rowLine.contains('|')) break
                    rows += parseTableRow(rowLine)
                    i++
                }
                val width = headers.size
                // Выравниваем каждую строку по ширине заголовков: недостающие
                // ячейки заполняем пустыми, лишние отбрасываем.
                blocks += MarkdownBlock.Table(
                    headers = headers,
                    rows = rows.map { row -> List(width) { index -> row.getOrElse(index) { "" } } },
                )
                continue
            }

            // --- Маркированный список ------------------------------------------
            val bullet = BULLET.matchEntire(trimmed)
            if (bullet != null) {
                flushParagraph()
                blocks += MarkdownBlock.Bullet(bullet.groupValues[1])
                i++
                continue
            }

            // --- Нумерованный список -------------------------------------------
            val numbered = NUMBERED.matchEntire(trimmed)
            if (numbered != null) {
                flushParagraph()
                blocks += MarkdownBlock.Numbered(numbered.groupValues[1], numbered.groupValues[2])
                i++
                continue
            }

            // --- Цитата: подряд идущие строки, начинающиеся с «>» ---------------
            if (trimmed.startsWith(">")) {
                flushParagraph()
                val quote = mutableListOf<String>()
                while (i < lines.size) {
                    val quoteLine = lines[i].trim()
                    if (!quoteLine.startsWith(">")) break
                    // Убираем «>» и склеиваем непустые строки цитаты пробелом.
                    val text = quoteLine.removePrefix(">").trim()
                    if (text.isNotEmpty()) quote += text
                    i++
                }
                blocks += MarkdownBlock.Quote(quote.joinToString(" "))
                continue
            }

            // --- Иначе это обычная строка абзаца (может быть продолжением) ------
            paragraph += trimmed
            i++
        }
        // В конце файла абзац может остаться незакрытым — сбрасываем его.
        flushParagraph()
        return blocks
    }

    /**
     * Разбивает одну строку pipe-таблицы на ячейки.
     *
     * Особенности разбора:
     *  - крайние символы `|` в начале/конце строки отбрасываются;
     *  - символ `|` внутри обратных кавычек (код-спан) не считается разделителем;
     *  - экранированная последовательность `\|` даёт литеральный символ `|`
     *    внутри ячейки;
     *  - пробелы по краям каждой ячейки обрезаются.
     *
     * @param line строка таблицы (заголовок или строка данных).
     * @return список ячеек; для пустой строки — один пустой элемент.
     */
    fun parseTableRow(line: String): List<String> {
        var row = line.trim()
        // Снимаем обрамляющие вертикальные черты, если они есть.
        if (row.startsWith("|")) row = row.substring(1)
        if (row.endsWith("|")) row = row.dropLast(1)
        val cells = mutableListOf<String>()
        val current = StringBuilder()
        // Флаг «внутри код-спана»: внутри `...` разделитель | не режет ячейку.
        var inCode = false
        var i = 0
        while (i < row.length) {
            val ch = row[i]
            when {
                // Обратная кавычка переключает режим код-спана и сохраняется в тексте.
                ch == '`' -> {
                    inCode = !inCode
                    current.append(ch)
                }
                // Экранированная черта \| -> литерал | (i++ пропускает вторую).
                ch == '\\' && i + 1 < row.length && row[i + 1] == '|' -> {
                    current.append('|')
                    i++
                }
                // Разделитель ячейки (вне код-спана): закрываем текущую ячейку.
                ch == '|' && !inCode -> {
                    cells += current.toString().trim()
                    current.clear()
                }
                else -> current.append(ch)
            }
            i++
        }
        // Последняя ячейка после последнего разделителя.
        cells += current.toString().trim()
        return cells
    }

    /**
     * Проверяет, является ли строка разделителем заголовка pipe-таблицы
     * (например, `|---|:---:|---:|`).
     */
    fun isTableSeparator(line: String): Boolean = TABLE_SEPARATOR.matches(line.trim())
}
