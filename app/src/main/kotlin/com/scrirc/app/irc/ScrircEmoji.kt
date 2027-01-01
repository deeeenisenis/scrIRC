// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.irc

// ============================================================================
// Файл: ScrircEmoji.kt
// Что это: ASCII-теги для эмодзи в IRC-трафике (`{[U+1F602]}`), чтобы эмодзи
//   переживали legacy-кодировки CP1251/KOI8-R.
// За что отвечает: encode() на отправке, decode() на приёме (Message/Notice/Topic);
//   многокодовые эмодзи кодируются по code point и собираются обратно.
// Кто вызывает: IrcSessionManager (сеть) и MessengerViewModel (отображение).
// Ключевые символы: ScrircEmoji.encode, ScrircEmoji.decode, ScrircEmoji.TAG.
// ============================================================================

/**
 * scrIRC wire tags for emoji.
 *
 * Legacy IRC servers (and our CP1251/KOI8-R transcoder) cannot carry emoji, so
 * scrIRC sends each emoji code point as an ASCII tag: 😂 (U+1F602) becomes
 * `{[U+1F602]}`. Other scrIRC clients decode these tags back into real emoji;
 * multi-codepoint emoji (ZWJ sequences, flags, skin tones, variation selectors)
 * are encoded code point by code point and reassemble perfectly on decode.
 */
object ScrircEmoji {
    private val TAG = Regex("""\{\[U\+([0-9A-Fa-f]{1,6})\]\}""")

    /** Encodes emoji code points into `{[U+XXXX]}` tags, leaving all other text untouched. */
    fun encode(text: String): String {
        if (text.isEmpty()) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val count = Character.charCount(cp)
            if (isEmojiCodePoint(cp)) {
                out.append("{[U+")
                out.append(Integer.toHexString(cp).uppercase())
                out.append("]}")
            } else {
                out.append(text, i, i + count)
            }
            i += count
        }
        return out.toString()
    }

    /** Decodes `{[U+XXXX]}` tags produced by [encode] (or by another scrIRC client). */
    fun decode(text: String): String {
        if (!text.contains("{[U+")) return text
        return TAG.replace(text) { match ->
            val cp = match.groupValues[1].toIntOrNull(16)
            if (cp == null || cp !in 0..0x10FFFF || cp in 0xD800..0xDFFF) {
                match.value
            } else {
                String(Character.toChars(cp))
            }
        }
    }

    private fun isEmojiCodePoint(cp: Int): Boolean = when (cp) {
        0x200D, 0x20E3, 0xFE0F -> true
        in 0x1F000..0x1FAFF -> true // emoticons, pictographs, transport, flags, skin tones, etc.
        in 0x2300..0x23FF -> true // watch, hourglass, eject, etc.
        in 0x2600..0x27BF -> true // misc symbols and dingbats
        in 0x2B00..0x2BFF -> true // arrows/stars emoji
        else -> false
    }
}
