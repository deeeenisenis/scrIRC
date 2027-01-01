// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * IrcNames.kt — чистые функции для имён каналов/ников и санитизации ввода.
 *
 * Роль в движке: утилиты без зависимостей от KICL, поэтому их легко
 * юнит-тестировать и использовать из UI. Отвечают за распознавание канала
 * по префиксам CHANTYPES, разбор «голого» имени канала, очистку ника и текста
 * исходящих сообщений, а также разбиение длинных сообщений на IRC-строки.
 *
 * Ключевые символы: [IrcNames] (object), DEFAULT_CHANNEL_PREFIXES,
 * looksLikeChannel, resolveChannel, sanitizeNick, sanitizeOutgoing,
 * splitForIrc, utf8Length.
 */
package com.scrirc.engine

/**
 * Small pure helpers for IRC naming and user input sanitising. Kept free of
 * KICL types so they can be unit-tested and reused by the UI.
 *
 * Русское описание: набор stateless-помощников для IRC-имён и пользовательского
 * ввода. Не содержит KICL-типов и побочных эффектов (кроме require в splitForIrc).
 */
object IrcNames {
    /** Channel prefixes used when the server has not told us its CHANTYPES yet. */
    // Стандартные префиксы каналов на случай, если сервер ещё не прислал
    // ISUPPORT (005) с CHANTYPES: # (обычный), & (локальный), +/! (модели).
    val DEFAULT_CHANNEL_PREFIXES: List<Char> = listOf('#', '&', '+', '!')

    /** Nicks may not contain spaces, commas, colons or control characters. */
    // Символы, запрещённые в нике (разделители параметров IRC-команды, CR/LF/NUL/BEL):
    // их наличие в нике позволило бы сломать синтаксис команды или внедрить CRLF.
    private val FORBIDDEN_NICK_CHARS = charArrayOf(' ', ',', ':', '\r', '\n', '\u0000', '\u0007')

    /**
     * Проверяет, начинается ли [name] с одного из префиксов каналов [prefixes].
     * Пустая строка каналом не считается.
     */
    fun looksLikeChannel(name: String, prefixes: Collection<Char> = DEFAULT_CHANNEL_PREFIXES): Boolean =
        name.isNotEmpty() && name[0] in prefixes

    /**
     * Turns user input into a channel name. "#foo" stays "#foo"; "foo" is
     * turned into "#foo" (or the first prefix for which [isValid] accepts it,
     * preferring '#'). Names containing whitespace, commas or control
     * characters are rejected, as are empty strings.
     *
     * Русское описание: нормализует пользовательский ввод в имя канала.
     * - Вход с пробелами/запятыми/NUL/BEL или пустой — отклоняется (null).
     * - Если первый символ уже входит в [prefixes] сервера — имя проверяется
     *   через [isValid] и возвращается как есть.
     * - Явный стандартный префикс, которого нет в CHANTYPES сервера
     *   (например "#x" при CHANTYPES=&), отклоняется: сервер бы его не понял.
     * - «Голое» имя получает префикс: сначала пробуется '#', затем остальные
     *   префиксы в порядке сервера; побеждает первый, прошедший [isValid].
     *
     * @param where пользовательский ввод (имя канала с префиксом или без).
     * @param prefixes допустимые сервером префиксы (CHANTYPES); если пусто —
     *   используются [DEFAULT_CHANNEL_PREFIXES].
     * @param isValid дополнительная проверка кандидата (обычно
     *   ServerInfo.isValidChannel из KICL либо базовая проверка).
     * @return нормализованное имя канала либо null, если ввод невалиден.
     */
    fun resolveChannel(
        where: String,
        prefixes: Collection<Char> = DEFAULT_CHANNEL_PREFIXES,
        isValid: (String) -> Boolean = { it.length > 1 },
    ): String? {
        val input = where.trim()
        if (input.isEmpty() || input.any { it.isWhitespace() || it == ',' || it == '\u0000' || it == '\u0007' }) {
            return null
        }
        val allPrefixes = prefixes.ifEmpty { DEFAULT_CHANNEL_PREFIXES }
        if (input.first() in allPrefixes) {
            return input.takeIf(isValid)
        }
        // An explicit channel prefix the server does not support (e.g. "#x" on CHANTYPES=&).
        if (input.first() in DEFAULT_CHANNEL_PREFIXES) return null
        // Prefer '#', then the rest in server order.
        val ordered = allPrefixes.sortedBy { if (it == '#') 0 else 1 }
        for (prefix in ordered) {
            val candidate = "$prefix$input"
            if (isValid(candidate)) return candidate
        }
        return null
    }

    /**
     * Cleans a nick typed by the user: trims it, drops status prefixes
     * ("@", "+", "%") and rejects characters that would break a command.
     *
     * Русское описание: обрезает пробелы по краям, снимает ведущие статусные
     * префиксы (например, при копировании ника из списка участников: @nick,
     * +nick, %nick, ~nick, &nick), затем отклоняет пустой ник, запрещённые
     * разделители и любые управляющие символы (код < 0x20). Возвращает
     * очищенный ник либо null, если он непригоден.
     */
    fun sanitizeNick(input: String): String? {
        val nick = input.trim().trimStart('@', '+', '%', '~', '&')
        if (nick.isEmpty() || nick.any { it in FORBIDDEN_NICK_CHARS } || nick.any { it.code < 0x20 }) return null
        return nick
    }

    /**
     * Neutralises line breaks and NUL bytes so the text cannot inject extra
     * IRC commands. Blank input -> null; non-blank text is trimmed.
     *
     * Русское описание: CRLF/CR/LF заменяются на пробел, NUL удаляется, края
     * обрезаются; пустой после очистки текст превращается в null. Это защита
     * от инъекции лишних IRC-команд через перевод строки.
     */
    fun sanitizeOutgoing(text: String): String? = text
        .replace("\r\n", " ")
        .replace('\r', ' ')
        .replace('\n', ' ')
        .replace("\u0000", "")
        .trim()
        .ifEmpty { null }

    /**
     * Splits [text] into chunks that each fit into [maxBytes] UTF-8 bytes
     * without splitting a code point. Breaks at whitespace when there is a
     * reasonable one inside the chunk, otherwise hard-wraps.
     *
     * Русское описание: режет текст на куски, каждый из которых занимает не
     * больше [maxBytes] байт в UTF-8 (бюджет IRC-строки), не разрывая
     * суррогатные пары/кодовые точки. Предпочитает перенос по пробелу, если
     * пробел есть во второй половине куска (lastSpace - start >= половины
     * длины), иначе жёстко режет по границе кодовой точки. Ведущие пробелы
     * следующего куска пропускаются, края кусков обрезаются; пустые куски
     * не добавляются.
     *
     * @param text исходный текст (санитизированный).
     * @param maxBytes максимальный размер куска в байтах UTF-8, >= 4.
     * @return список непустых кусков; пустой список для пустой строки.
     * @throws IllegalArgumentException если [maxBytes] < 4.
     */
    fun splitForIrc(text: String, maxBytes: Int): List<String> {
        require(maxBytes >= 4) { "maxBytes must be at least 4" }
        if (text.isEmpty()) return emptyList()
        // Быстрый путь: строка уже помещается в бюджет — не разбиваем.
        if (text.toByteArray(Charsets.UTF_8).size <= maxBytes) return listOf(text)

        val chunks = ArrayList<String>()
        var start = 0
        while (start < text.length) {
            var end = start
            var bytes = 0
            var lastSpace = -1
            // Набираем максимально длинный префикс, влезающий в maxBytes,
            // подсчитывая UTF-8 длину каждой кодовой точки вручную.
            while (end < text.length) {
                val cp = text.codePointAt(end)
                val charCount = Character.charCount(cp)
                val byteCount = utf8Length(cp)
                if (bytes + byteCount > maxBytes) break
                bytes += byteCount
                if (cp == ' '.code) lastSpace = end
                end += charCount
            }
            if (end == start) {
                // Single code point larger than the budget cannot happen with
                // maxBytes >= 4 (UTF-8 is at most 4 bytes per code point).
                // Защитный предохранитель от зацикливания: всегда берём одну
                // кодовую точку, даже если бюджет меньше её размера.
                end = start + Character.charCount(text.codePointAt(start))
            }
            val hardEnd: Int
            // Мягкий перенос: только если кусок не последний (end < length)
            // и пробел находится достаточно далеко от начала (вторая половина),
            // чтобы не получить крошечный кусок.
            if (end < text.length && lastSpace > start && lastSpace - start >= (end - start) / 2) {
                hardEnd = lastSpace
            } else {
                hardEnd = end
            }
            val piece = text.substring(start, hardEnd).trim()
            if (piece.isNotEmpty()) chunks += piece
            start = hardEnd
            // Пропускаем пробелы на стыке кусков, чтобы они не попали в начало
            // следующего сообщения.
            while (start < text.length && text[start] == ' ') start++
        }
        return chunks
    }

    /**
     * Длина [codePoint] в байтах при кодировании UTF-8 (1..4 байта) — без
     * выделения промежуточного ByteArray.
     */
    private fun utf8Length(codePoint: Int): Int = when {
        codePoint < 0x80 -> 1
        codePoint < 0x800 -> 2
        codePoint < 0x10000 -> 3
        else -> 4
    }
}
