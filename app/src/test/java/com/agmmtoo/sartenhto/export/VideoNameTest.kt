package com.agmmtoo.sartenhto.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoNameTest {
    @Test
    fun makesSafeFileNames() {
        assertEquals("My film", videoFileName("  My film.MP4 "))
        assertEquals("မင်္ဂလာပါ ၁", videoFileName("မင်္ဂလာပါ ၁"))
        assertEquals("a_b_c_ d", videoFileName("a/b\\c: d"))
        assertEquals("_.._x", videoFileName("/../x"))
        assertEquals("hidden", videoFileName(".hidden"))
        assertEquals("v1.5", videoFileName("v1.5"))
        for (nothing in listOf("", "  ", ".mp4", "...")) assertNull(nothing, videoFileName(nothing))
    }

    @Test
    fun shortensLongBurmeseNamesBetweenLetters() {
        val name = videoFileName("မြို့".repeat(60))!!
        assertTrue(name.toByteArray().size in 150..200)
        assertEquals("", name.replace("မြို့", ""))
    }
}
