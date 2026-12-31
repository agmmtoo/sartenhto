package com.agmmtoo.sartenhto.subtitle

import org.junit.Assert.assertEquals
import org.junit.Test

class SrtFormatTest {

    @Test
    fun readsStandardFile() {
        val srt = "1\r\n00:00:01,000 --> 00:00:02,500\r\nHello\r\nworld\r\n\r\n" +
            "2\r\n01:02:03,004 --> 01:02:05,000\r\nမင်္ဂလာပါ\r\n\r\n"
        assertEquals(
            listOf(
                SubtitleCue(1_000, 2_500, "Hello\nworld"),
                SubtitleCue(3_723_004, 3_725_000, "မင်္ဂလာပါ"),
            ),
            SrtFormat.parse(srt),
        )
    }

    @Test
    fun writesStandardFile() {
        val cues = listOf(SubtitleCue(3_723_004, 3_725_000, "b"), SubtitleCue(1_000, 2_500, "a\n\nc"))
        assertEquals(
            "1\r\n00:00:01,000 --> 00:00:02,500\r\na\r\nc\r\n\r\n" +
                "2\r\n01:02:03,004 --> 01:02:05,000\r\nb\r\n\r\n",
            SrtFormat.write(cues),
        )
    }

    @Test
    fun savingAndReopeningKeepsEverything() {
        val cues = listOf(
            SubtitleCue(0, 0, "no duration"),
            SubtitleCue(500, 1_000, "<i>tags</i> kept"),
            SubtitleCue(1_000, 2_000, ""),
            SubtitleCue(2_000, 3_000, "1999"),
            SubtitleCue(3_000, 4_000, "စာတန်းထိုး\n၁၂၃"),
            SubtitleCue(360_000_000, 360_001_000, "after 100 hours"),
        )
        assertEquals(cues, SrtFormat.parse(SrtFormat.write(cues)))
    }

    @Test
    fun toleratesMissingNumbersAndBlankLines() {
        val srt = "00:00:01,000 --> 00:00:02,000\na\n2\n00:00:03,000 --> 00:00:04,000\nb\n\n\n\n00:00:05,000 --> 00:00:06,000\nc"
        assertEquals(listOf("a", "b", "c"), SrtFormat.parse(srt).map { it.text })
    }

    @Test
    fun keepsTextAfterBlankLineInsideCue() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\na\n\nb\n\n2\n00:00:03,000 --> 00:00:04,000\nc\n"
        assertEquals(listOf("a\nb", "c"), SrtFormat.parse(srt).map { it.text })
    }

    @Test
    fun keepsNumbersThatAreDialogue() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\n42\n\n2\n00:00:03,000 --> 00:00:04,000\n7\n"
        assertEquals(listOf("42", "7"), SrtFormat.parse(srt).map { it.text })
    }

    @Test
    fun toleratesTimingVariations() {
        val expected = listOf(SubtitleCue(1_500, 2_000, "x"))
        for (timing in listOf(
            "00:00:01.500 --> 00:00:02.000",
            "0:0:1,5 -> 0:0:2",
            "  00:00:01,500-->00:00:02,000  ",
            "00:00:01,500 --> 00:00:02,000 X1:100 X2:200 Y1:10 Y2:20",
        )) {
            assertEquals(timing, expected, SrtFormat.parse("1\n$timing\nx\n"))
        }
    }

    @Test
    fun repairsImpossibleTimesWithoutLosingText() {
        val srt = "1\n00:00:05,000 --> 00:00:02,000\nbackwards\n\n2\n-00:00:01,000 --> 00:00:01,000\nnegative\n"
        assertEquals(
            listOf(SubtitleCue(0, 1_000, "negative"), SubtitleCue(5_000, 5_000, "backwards")),
            SrtFormat.parse(srt),
        )
    }

    @Test
    fun returnsNothingForOtherText() {
        assertEquals(emptyList<SubtitleCue>(), SrtFormat.parse(""))
        assertEquals(emptyList<SubtitleCue>(), SrtFormat.parse("not a subtitle file\n12\n"))
    }
}
