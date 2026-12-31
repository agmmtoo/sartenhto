package com.agmmtoo.sartenhto.export

import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import java.io.File
import java.io.RandomAccessFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whether players understand the result is checked on the phone, in QuickExportTest. */
class SubtitleTrackTest {
    private val clip = File("src/androidTest/assets/clip.mp4").readBytes()
    private val cues = listOf(
        SubtitleCue(1_000, 3_000, "<i>Hello</i>"),
        SubtitleCue(2_000, 4_000, "{\\an8}မင်္ဂလာပါ"),
        SubtitleCue(5_000, 6_000, "1 < 2 <3"),
        SubtitleCue(7_000, 99_000, "After the end"),
        SubtitleCue(20_000, 21_000, "Never"),
    )

    private fun add(bytes: ByteArray, cues: List<SubtitleCue> = this.cues): ByteArray? {
        val file = File.createTempFile("track", ".mp4")
        try {
            file.writeBytes(bytes)
            val added = RandomAccessFile(file, "rw").use { addSubtitleTrack(OpenFile(it.channel, it.channel), cues) }
            val result = file.readBytes()
            if (!added) assertArrayEquals("changed a file it can't extend", bytes, result)
            return result.takeIf { added }
        } finally {
            file.delete()
        }
    }

    private fun ByteArray.indexOf(text: String) =
        (0..size - text.length).first { i -> text.indices.all { this[i + it] == text[it].code.toByte() } }

    @Test
    fun leavesPictureAndSoundUntouched() {
        val result = add(clip)!!
        // For looking at with other tools.
        File("build/tmp/subtitle_track.mp4").apply { parentFile!!.mkdirs() }.writeBytes(result)
        val changed = clip.indices.filter { clip[it] != result[it] }
        val moov = clip.indexOf("moov")
        assertEquals("only the old index's name", (moov until moov + 4).toList(), changed)
        val text = String(result.copyOfRange(clip.size, result.size))
        assertTrue("Hello\nမင်္ဂလာပါ" in text)
        assertTrue("1 < 2 <3" in text)
        assertFalse("<i>" in text || "an8" in text || "Never" in text)
    }

    @Test
    fun canBeAddedTwiceAndToAFileThatEndsOpen() {
        assertTrue(add(add(clip)!!) != null)
        // An mdat of size 0 reaches to the end of the file.
        val open = clip + byteArrayOf(0, 0, 0, 0) + "mdat1234".toByteArray()
        val result = add(open)!!
        assertEquals(12, result[clip.size + 3].toInt())
    }

    @Test
    fun acceptsNoSubtitles() {
        assertTrue(add(clip, emptyList()) != null)
    }

    @Test
    fun refusesWhatItCantExtend() {
        assertNull("not an MP4", add("not a video at all".toByteArray()))
        assertNull("empty", add(ByteArray(0)))
        assertNull("cut off", add(clip.copyOf(clip.size - 10)))
        assertNull("fragmented", add(clip + byteArrayOf(0, 0, 0, 8) + "moof".toByteArray()))
        // Damage anywhere in the index must not crash it.
        val moov = clip.indexOf("moov") - 4
        for (i in moov until minOf(moov + 3_000, clip.size) step 7) add(clip.clone().also { it[i] = 0x7F })
    }
}
