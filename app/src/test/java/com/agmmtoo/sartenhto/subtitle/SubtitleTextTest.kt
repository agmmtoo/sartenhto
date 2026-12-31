package com.agmmtoo.sartenhto.subtitle

import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Test

class SubtitleTextTest {
    private val burmese = "1\n00:00:01,000 --> 00:00:02,000\nမင်္ဂလာပါ\n"

    @Test
    fun readsUnicodeWithAndWithoutByteOrderMark() {
        for (charset in listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            assertEquals("$charset", burmese, decodeSubtitleText(burmese.toByteArray(charset)))
            assertEquals("$charset with BOM", burmese, decodeSubtitleText("\uFEFF$burmese".toByteArray(charset)))
        }
    }

    @Test
    fun fallsBackToWindowsWesternEncoding() {
        val text = "Café “déjà vu”"
        assertEquals(text, decodeSubtitleText(text.toByteArray(Charset.forName("windows-1252"))))
    }

    @Test
    fun readsEmptyFile() = assertEquals("", decodeSubtitleText(ByteArray(0)))
}
