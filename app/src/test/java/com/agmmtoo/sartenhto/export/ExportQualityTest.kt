package com.agmmtoo.sartenhto.export

import org.junit.Assert.assertEquals
import org.junit.Test

class ExportQualityTest {
    @Test
    fun neverOffersToEnlarge() {
        assertEquals(ExportQuality.entries, ExportQuality.availableFor(2160, 3840))
        assertEquals(listOf(ExportQuality.Original, ExportQuality.Hd, ExportQuality.Quick), ExportQuality.availableFor(1920, 1080))
        assertEquals(listOf(ExportQuality.Original, ExportQuality.Quick), ExportQuality.availableFor(1280, 720))
    }
}
