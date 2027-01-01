package com.scrirc.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IrcNamesTest {
    @Test
    fun resolvesBareChannelNamePreferringHash() {
        assertEquals("#ебланенко", IrcNames.resolveChannel("ебланенко"))
        assertEquals("#foo", IrcNames.resolveChannel("#foo"))
        assertEquals("&bar", IrcNames.resolveChannel("&bar"))
        assertEquals("#foo", IrcNames.resolveChannel("  foo  "))
        assertNull(IrcNames.resolveChannel("  "))
        assertNull(IrcNames.resolveChannel("a b"))
        assertNull(IrcNames.resolveChannel("foo,bar"))
        assertNull(IrcNames.resolveChannel("foo\r\nJOIN x"))
        assertNull(IrcNames.resolveChannel("#"))
    }

    @Test
    fun resolvesUsingServerChanTypes() {
        assertEquals("&комната", IrcNames.resolveChannel("комната", listOf('&')))
        assertEquals("&fixed", IrcNames.resolveChannel("&fixed", listOf('&')))
        // explicit default prefix that the server does not support is rejected
        assertNull(IrcNames.resolveChannel("#комната", listOf('&')))
        // a name starting with a disabled prefix is not silently turned into "&#..."
        assertNull(IrcNames.resolveChannel("+foo", listOf('&')))
    }

    @Test
    fun sanitizeOutgoingNeutralisesLineBreaksAndNul() {
        assertEquals("a b c", IrcNames.sanitizeOutgoing("a\r\nb\nc"))
        assertEquals("hi", IrcNames.sanitizeOutgoing("hi\r"))
        assertNull(IrcNames.sanitizeOutgoing(" \r\n "))
        assertEquals("abc", IrcNames.sanitizeOutgoing("a\u0000bc"))
        assertEquals("привет", IrcNames.sanitizeOutgoing("  привет  "))
    }

    @Test
    fun sanitizeNickStripsPrefixesAndRejectsUnsafeInput() {
        assertEquals("denis", IrcNames.sanitizeNick("  @denis "))
        assertEquals("denis", IrcNames.sanitizeNick("+denis"))
        assertEquals("кириллица", IrcNames.sanitizeNick("кириллица"))
        assertNull(IrcNames.sanitizeNick(""))
        assertNull(IrcNames.sanitizeNick("@@"))
        assertNull(IrcNames.sanitizeNick("a b"))
        assertNull(IrcNames.sanitizeNick("a,b"))
        assertNull(IrcNames.sanitizeNick("a\rb"))
    }

    @Test
    fun splitForIrcKeepsUtf8ChunksWithinBudget() {
        val text = "привет ".repeat(30).trim()
        val chunks = IrcNames.splitForIrc(text, 40)
        assertTrue(chunks.size > 1)
        for (chunk in chunks) {
            assertTrue("chunk too big: ${chunk.toByteArray(Charsets.UTF_8).size}", chunk.toByteArray(Charsets.UTF_8).size <= 40)
        }
        assertEquals(text.replace(" ", ""), chunks.joinToString("").replace(" ", ""))
    }

    @Test
    fun splitForIrcHardWrapsAndKeepsSurrogatePairs() {
        val word = "ы".repeat(100)
        val chunks = IrcNames.splitForIrc(word, 10)
        for (chunk in chunks) assertTrue(chunk.toByteArray(Charsets.UTF_8).size <= 10)
        assertEquals(word, chunks.joinToString(""))

        val emoji = "😀".repeat(10)
        val parts = IrcNames.splitForIrc(emoji, 5)
        assertEquals(emoji, parts.joinToString(""))
        for (part in parts) assertTrue(part.toByteArray(Charsets.UTF_8).size <= 5)

        assertEquals(listOf("hi"), IrcNames.splitForIrc("hi", 4))
        assertEquals(emptyList<String>(), IrcNames.splitForIrc("", 4))
    }
}
