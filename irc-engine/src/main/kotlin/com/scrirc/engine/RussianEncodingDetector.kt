// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

/*
 * RussianEncodingDetector.kt — эвристическое определение кодировки русских
 * IRC-строк для режима autoEncoding.
 *
 * Роль в движке: в IRC нет согласования кодировки; старые русские сети
 * используют CP1251, KOI8-R или CP866, а новые — UTF-8. Детектор проверяет
 * строгий UTF-8, иначе оценивает декодирование во всех трёх legacy-кодировках
 * по частотам букв, биграммам, словарю и штрафу за «мусорные» символы.
 * Чтобы кодировка не «прыгала» на коротких/неоднозначных строках, переключение
 * происходит только при уверенном отрыве (MIN_CONFIDENCE / MIN_MARGIN).
 *
 * Ключевые символы: [RussianEncodingDetector] (object), [Result],
 * detect(), score(), isValidUtf8(), таблицы FREQ/BIGRAMS/WORDS.
 */
package com.scrirc.engine

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/**
 * Heuristic encoding detector for Russian IRC traffic ("Auto-change encoding").
 *
 * IRC has no in-band charset negotiation on legacy networks: UTF-8 servers send
 * UTF-8 bytes, while old Russian networks use Windows-1251, KOI8-R or CP866.
 * A line is first tested for strict UTF-8 validity; otherwise all three legacy
 * Russian charsets are scored by how much the decoded text looks like Russian
 * (letter frequencies, common bigrams/words, penalty for stray symbols).
 *
 * Русское описание: эвристический детектор кодировки для русскоязычных сетей.
 * Порядок работы [detect]: ASCII -> без изменений; строгий UTF-8 -> UTF-8;
 * иначе три legacy-кандидата (CP1251, KOI8-R, CP866) оцениваются [score] и
 * выбирается лучший, но переключение с текущей [detect.fallback]-кодировки
 * только при уверенном отрыве (см. «липкость» MIN_CONFIDENCE/MIN_MARGIN).
 */
object RussianEncodingDetector {
    /**
     * Результат распознавания одной строки.
     * @param text декодированный текст (UTF-16 строка).
     * @param charset кодировка, которой следует кодировать исходящие строки.
     */
    data class Result(val text: String, val charset: Charset)

    // Три исторические русские кодировки IRC-сетей (Windows-1251, KOI8-R, CP866/IBM866).
    private val CP1251: Charset = Charset.forName("windows-1251")
    private val KOI8R: Charset = Charset.forName("KOI8-R")
    private val CP866: Charset = Charset.forName("IBM866")
    // Порядок перебора legacy-кодировок; CP1251 — первая (самая распространённая).
    private val LEGACY = listOf(CP1251, KOI8R, CP866)

    /** Relative frequency of Russian letters in normal text (approx. per-mille weights). */
    // Частоты русских букв (промилле, приблизительно по корпусу текста) — основа
    // оценки: осмысленный русский текст даёт много «частых» букв (о, е, а, и, н, т),
    // а неверное декодирование превращает их в редкие/некириллические символы.
    private val FREQ: Map<Char, Double> = mapOf(
        'о' to 10.9, 'е' to 8.5, 'а' to 8.0, 'и' to 7.3, 'н' to 6.7, 'т' to 6.3,
        'с' to 5.5, 'р' to 4.7, 'в' to 4.5, 'л' to 4.4, 'к' to 3.5, 'м' to 3.2,
        'д' to 3.0, 'п' to 2.8, 'у' to 2.6, 'я' to 2.0, 'ы' to 1.9, 'ь' to 1.7,
        'г' to 1.7, 'з' to 1.6, 'б' to 1.4, 'ч' to 1.2, 'й' to 1.2, 'х' to 0.9,
        'ж' to 0.9, 'ш' to 0.7, 'ю' to 0.6, 'ц' to 0.5, 'щ' to 0.4, 'э' to 0.3,
        'ф' to 0.2, 'ъ' to 0.2, 'ё' to 0.2,
    )

    // Частые русские биграммы: корректное декодирование даёт много знакомых
    // двухбуквенных сочетаний (ст, но, то, на...), ошибочное — почти ни одного.
    private val BIGRAMS: Set<String> = setOf(
        "ст", "но", "то", "на", "ен", "ов", "ни", "ра", "во", "ко", "ро", "по",
        "пр", "го", "не", "ли", "ал", "ос", "ло", "од", "ол", "те", "ри", "ор",
        "ер", "ре", "ат", "ий", "ть", "ет", "ит", "ны", "ла", "ан", "де", "ка",
        "со", "та", "ел", "ль", "ди", "ом", "ем", "ей", "ег", "дл", "чт", "об",
        "ил", "ут", "ют", "бы", "вы", "он", "ми", "им", "ин", "ия", "ии", "ие",
        "сь", "ся", "уе", "уй", "же", "ше", "це", "че", "ща", "ща", "жи", "ши",
        "ча", "чу", "щу", "ющ", "ая", "ое", "ые", "их", "ых", "ую", "юю", "ее",
    )

    // Частотный словарь коротких служебных и распространённых русских слов:
    // совпадение целого токена даёт сильный бонус (12.0) и резко повышает
    // точность на коротких фразах вроде «привет, как дела?».
    private val WORDS: Set<String> = setOf(
        "и", "в", "во", "не", "что", "он", "на", "я", "с", "со", "как", "а", "то",
        "все", "она", "так", "его", "но", "да", "ты", "к", "у", "же", "вы", "за",
        "бы", "по", "только", "ее", "мне", "было", "вот", "от", "меня", "еще",
        "нет", "о", "из", "ему", "теперь", "когда", "даже", "ну", "вдруг", "ли",
        "если", "уже", "или", "ни", "быть", "был", "него", "до", "вас", "нибудь",
        "опять", "уж", "вам", "ведь", "там", "потом", "себя", "ничего", "ей",
        "может", "они", "тут", "где", "есть", "надо", "ней", "для", "мы", "тебя",
        "их", "чем", "была", "сам", "чтоб", "без", "будто", "чего", "раз", "тоже",
        "себе", "под", "будет", "ж", "тогда", "кто", "этот", "того", "потому",
        "этого", "какой", "совсем", "ним", "здесь", "этом", "один", "почти", "мой",
        "тем", "чтобы", "нее", "сейчас", "были", "куда", "зачем", "сказать", "всех",
        "никогда", "сегодня", "можно", "при", "наконец", "два", "об", "другой",
        "хоть", "после", "над", "больше", "тот", "через", "эти", "нас", "про",
        "всего", "них", "какая", "много", "разве", "три", "эту", "моя", "впрочем",
        "хорошо", "свою", "этой", "перед", "иногда", "лучше", "чуть", "том",
        "нельзя", "такой", "им", "более", "всегда", "конечно", "всю", "между",
        "привет", "пока", "дела", "дела?", "нового", "спасибо", "пожалуйста",
    )

    // Допустимая пунктуация/символы IRC-текста: не считаются «подозрительными».
    private val ALLOWED_PUNCT = " .,!?;:'\"()-—–…«»/\\@#%&*+=<>[]{}_|~^`$".toSet()

    /** Minimum score for switching away from the current wire charset. */
    // «Липкость» 1/2: минимальный абсолютный балл лучшего кандидата, чтобы
    // вообще рассматривать смену кодировки (защита от шума на коротких строках).
    private const val MIN_CONFIDENCE = 12.0

    /** Minimum lead over the current wire charset before switching. */
    // «Липкость» 2/2: минимальный отрыв лучшего кандидата от текущей кодировки
    // (или второго места, если текущей legacy-кодировки нет). Одна случайная
    // биграмма не должна переключать исходящую кодировку туда-обратно.
    private const val MIN_MARGIN = 6.0

    /**
     * True when [bytes] form strictly valid UTF-8 (ASCII included).
     * Строгий декодер с REPORT: любая невалидная последовательность байт
     * (CharacterCodingException) означает, что это не UTF-8. Это быстрый и
     * надёжный фильтр: корректный UTF-8 почти не встречается случайно в
     * CP1251/KOI8-R/CP866 тексте.
     */
    private fun isValidUtf8(bytes: ByteArray): Boolean {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes))
            true
        } catch (_: CharacterCodingException) {
            false
        }
    }

    /**
     * Оценивает, насколько правдоподобно [text] выглядит как русский текст.
     *
     * Русское описание: складывает:
     *  - letterScore — сумма частот [FREQ] для встреченных букв (редкие/прочие
     *    кириллические +0.2), это основной сигнал;
     *  - bigramScore — +3.5 за каждую пару из [BIGRAMS];
     *  - wordScore — +12.0 за слово из [WORDS] и +1.5 за типичные окончания
     *    глаголов/прилагательных;
     *  - symbolPenalty — -7.0 за каждый «подозрительный» символ (не ASCII,
     *    не пунктуация, не кириллица), что сильно наказывает «кракозябры».
     * Итог слегка нормализуется по длине (1 + 0.04*len), чтобы одна удачная
     * биграмма не перевешивала на длинной строке. Без кириллицы или без слов
     * возвращается -1000 (заведомо плохой кандидат).
     */
    private fun score(text: String): Double {
        val lower = text.lowercase()
        var letterScore = 0.0
        var cyrillic = 0
        var suspicious = 0
        for (ch in lower) {
            val weight = FREQ[ch]
            when {
                weight != null -> {
                    letterScore += weight
                    cyrillic++
                }
                ch.code < 128 -> Unit
                ch.isWhitespace() -> Unit
                ch in ALLOWED_PUNCT -> Unit
                // Other Cyrillic letters (uppercase already lowered, ё etc.) are fine.
                ch in 'а'..'я' || ch == 'ё' -> {
                    letterScore += 0.2
                    cyrillic++
                }
                else -> suspicious++
            }
        }
        // Нет ни одной русской буквы — декодирование явно неверное.
        if (cyrillic == 0) return -1_000.0 - suspicious * 10.0

        var bigramScore = 0.0
        for (i in 0 until lower.length - 1) {
            if (lower.substring(i, i + 2) in BIGRAMS) bigramScore += 3.5
        }

        var wordScore = 0.0
        var wordChars = 0
        val token = StringBuilder()
        // Локальная функция: завершает накопленный токен, начисляет бонусы за
        // словарное слово и типичные русские окончания.
        fun flushToken() {
            if (token.isNotEmpty()) {
                val w = token.toString()
                if (w in WORDS) wordScore += 12.0
                // Typical Russian word endings are a weak additional signal.
                if (w.length >= 3 && (w.endsWith("ть") || w.endsWith("ся") || w.endsWith("ый") ||
                        w.endsWith("ий") || w.endsWith("ая") || w.endsWith("ое") || w.endsWith("ые") ||
                        w.endsWith("ет") || w.endsWith("ут") || w.endsWith("ют") || w.endsWith("ит"))) {
                    wordScore += 1.5
                }
                wordChars += w.length
                token.setLength(0)
            }
        }
        // Разбиваем строку на кириллические слова (всё остальное — разделитель).
        for (ch in lower) {
            if (ch in 'а'..'я' || ch == 'ё') token.append(ch) else flushToken()
        }
        flushToken()
        if (wordChars == 0) return -1_000.0

        val symbolPenalty = suspicious * 7.0
        // Normalize slightly by length so a single lucky bigram does not dominate.
        val raw = letterScore + bigramScore + wordScore - symbolPenalty
        return raw / (1.0 + lower.length * 0.04)
    }

    /**
     * Decodes one raw IRC line (without CRLF).
     *
     * [fallback] is the charset currently used on the wire. The detector is
     * sticky: it only switches to another charset on confident evidence (valid
     * non-ASCII UTF-8, or a legacy decode that scores clearly above the
     * fallback). ASCII-only lines and ambiguous short legacy lines decode
     * without changing the outgoing charset, so a single "чзх" cannot flip a
     * CP1251 connection to KOI8-R.
     *
     * Русское описание: декодирует одну сырую строку IRC без CRLF.
     * [fallback] — текущая «проводная» кодировка. Детектор «липкий»:
     *  - чистый ASCII одинаков во всех кодировках -> возвращаем fallback;
     *  - валидный не-ASCII UTF-8 -> уверенно переключаемся на UTF-8;
     *  - иначе скорим CP1251/KOI8-R/CP866. Если текущая кодировка legacy,
     *    переключаемся только при bestScore >= MIN_CONFIDENCE и отрыве от неё
     *    >= MIN_MARGIN; если текущей legacy нет (UTF-8/unset) — при отрыве от
     *    второго кандидата. При неоднозначности показываем наиболее вероятный
     *    русский текст (CP1251), но исходящую кодировку не меняем.
     *
     * @param bytes сырые байты строки без перевода строки.
     * @param fallback текущая кодировка соединения (может быть null).
     * @return текст и кодировка, которую стоит использовать далее на проводе.
     */
    fun detect(bytes: ByteArray, fallback: Charset? = null): Result {
        // Pure ASCII is identical in every supported charset; keep the current one.
        // Проверка bytes.all { it >= 0 }: в UTF-8/CP1251/KOI8-R/CP866 байты >= 0x80
        // соответствуют не-ASCII, поэтому чисто ASCII строка (все байты < 0x80)
        // декодируется одинаково и не должна менять текущую кодировку.
        if (bytes.all { it >= 0 }) {
            return Result(String(bytes, StandardCharsets.US_ASCII), fallback ?: StandardCharsets.UTF_8)
        }
        // Строгий UTF-8 имеет приоритет: валидная многобайтовая последовательность
        // в legacy-кодировках крайне маловероятна. UTF-8 «побеждает» всегда.
        if (isValidUtf8(bytes)) {
            return Result(String(bytes, StandardCharsets.UTF_8), StandardCharsets.UTF_8)
        }

        // Оцениваем все три legacy-кодировки, запоминая лучшее и второе место,
        // а также балл текущей fallback-кодировки (для порога отрыва).
        var bestCharset: Charset = CP1251
        var bestScore = Double.NEGATIVE_INFINITY
        var secondScore = Double.NEGATIVE_INFINITY
        var bestText = ""
        var fallbackScore = Double.NEGATIVE_INFINITY
        for (charset in LEGACY) {
            val text = String(bytes, charset)
            val s = score(text)
            if (charset == fallback) fallbackScore = s
            if (s > bestScore) {
                secondScore = bestScore
                bestScore = s
                bestCharset = charset
                bestText = text
            } else if (s > secondScore) {
                secondScore = s
            }
        }

        // Ветка 1: текущая кодировка — одна из legacy. Нужен явный отрыв лучшего
        // кандидата от текущей, иначе остаёмся на fallback (липкость).
        val fallbackLegacy = LEGACY.firstOrNull { it == fallback }
        if (fallbackLegacy != null) {
            val confidentSwitch = bestCharset != fallbackLegacy &&
                bestScore >= MIN_CONFIDENCE &&
                bestScore - fallbackScore >= MIN_MARGIN
            return if (confidentSwitch) {
                Result(bestText, bestCharset)
            } else {
                Result(String(bytes, fallbackLegacy), fallbackLegacy)
            }
        }

        // No legacy fallback (UTF-8 or unset): switch only when the legacy guess is clear.
        // Ветка 2: текущая кодировка UTF-8/null. Переключаемся на legacy только
        // при уверенном превосходстве над вторым кандидатом.
        val confidentLegacy = bestScore >= MIN_CONFIDENCE && bestScore - secondScore >= MIN_MARGIN
        return if (confidentLegacy) {
            Result(bestText, bestCharset)
        } else {
            // Ambiguous legacy bytes: show the most likely Russian text, but keep
            // the current wire charset so outgoing encoding is not flipped.
            // Показываем текст как CP1251 (наиболее вероятное чтение), но
            // возвращаем прежнюю кодировку — она управляет кодированием исходящих.
            Result(String(bytes, CP1251), fallback ?: StandardCharsets.UTF_8)
        }
    }
}
