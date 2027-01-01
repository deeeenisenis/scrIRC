package com.scrirc.app.irc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrircEmojiTest {
    @Test
    fun encodesSingleEmojiAsWireTag() {
        assertEquals("Привет {[U+1F602]}!", ScrircEmoji.encode("Привет 😂!"))
    }

    @Test
    fun roundTripsMultiCodePointEmoji() {
        val samples = listOf(
            "😂",
            "❤️",
            "👨‍👩‍👧‍👦",
            "🇷🇺",
            "👍🏽",
            "1️⃣",
            "текст 😂🔥 и всё",
        )
        for (sample in samples) {
            val encoded = ScrircEmoji.encode(sample)
            assertEquals(sample, ScrircEmoji.decode(encoded))
        }
        assertTrue(ScrircEmoji.encode("😂🔥👍🏽").all { it.code < 128 })
    }

    @Test
    fun decodesTagsFromOtherScrircClients() {
        assertEquals("хаха 😂😂", ScrircEmoji.decode("хаха {[U+1F602]}{[U+1f602]}"))
        assertEquals("plain text", ScrircEmoji.decode("plain text"))
    }

    @Test
    fun ignoresMalformedTags() {
        assertEquals("{[U+ZZZZ]} {[U+D800]} {[U+110000]}", ScrircEmoji.decode("{[U+ZZZZ]} {[U+D800]} {[U+110000]}"))
    }
}
