package com.scrirc.app.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.StandardCharsets

class MessageEncodingTest {

    @Test
    fun namesRoundTripAndResolveToRealCharsets() {
        for (encoding in MessageEncoding.entries) {
            assertEquals(encoding, MessageEncoding.fromName(encoding.charsetName))
            assertEquals(encoding.charsetName, encoding.charset.name())
        }
    }

    @Test
    fun lookupIsCaseInsensitive() {
        assertEquals(MessageEncoding.WINDOWS_1251, MessageEncoding.fromName("WINDOWS-1251"))
        assertEquals(MessageEncoding.KOI8_R, MessageEncoding.fromName("koi8-r"))
    }

    @Test
    fun missingOrUnknownNameFallsBackToUtf8() {
        assertEquals(MessageEncoding.UTF_8, MessageEncoding.fromName(null))
        assertEquals(MessageEncoding.UTF_8, MessageEncoding.fromName(""))
        assertEquals(MessageEncoding.UTF_8, MessageEncoding.fromName("no-such-charset"))
        assertEquals(StandardCharsets.UTF_8, MessageEncoding.UTF_8.charset)
    }

    @Test
    fun cp1251MapsRussianTextToOneBytePerLetter() {
        val text = "Привет"
        val bytes = text.toByteArray(MessageEncoding.WINDOWS_1251.charset)
        assertEquals(6, bytes.size)
        assertEquals(text, String(bytes, MessageEncoding.WINDOWS_1251.charset))
    }
}
