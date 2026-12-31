package com.agmmtoo.sartenhto.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ClockTimeTest {
    @Test
    fun formats() {
        assertEquals("0:00.000", formatClock(0))
        assertEquals("1:02.345", formatClock(62_345))
        assertEquals("1:02:03.004", formatClock(3_723_004))
    }

    @Test
    fun parses() {
        assertEquals(62_500L, parseClock("62.5"))
        assertEquals(62_500L, parseClock(" 1:02,5 "))
        assertEquals(3_723_456L, parseClock("1:02:03.456"))
        for (bad in listOf("", "abc", "1:", "1:75", "1:2:3:4", "-5", "1.5:00", ".")) assertNull(bad, parseClock(bad))
    }
}
