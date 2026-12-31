package com.agmmtoo.sartenhto.subtitle

import org.junit.Assert.assertEquals
import org.junit.Test

class PastedSubtitlesTest {
    private fun read(text: String) = SrtFormat.parse(cleanPastedSubtitles(text))

    @Test
    fun leavesOrdinaryFilesAlone() {
        val srt = "1\n00:00:01,000 --> 00:00:02,000\n၁၉၉၉\n\n2\n00:00:03,000 --> 00:00:04,000\na → b\n"
        assertEquals(srt, cleanPastedSubtitles(srt))
    }

    @Test
    fun takesSubtitlesOutOfChatReplies() {
        val reply = "Here you go:\n```srt\n1\n00:00:01,000 --> 00:00:02,000\na\n```\nPart two:\n" +
            "```\n2\n00:00:03,000 --> 00:00:04,000\nb\n```\nLet me know!"
        assertEquals(listOf(SubtitleCue(1_000, 2_000, "a"), SubtitleCue(3_000, 4_000, "b")), read(reply))
    }

    @Test
    fun keepsWhatArrivedOfACutOffReply() {
        assertEquals(listOf("a"), read("```srt\n1\n00:00:01,000 --> 00:00:02,000\na").map { it.text })
    }

    @Test
    fun readsTimesWithTranslatedDigitsAndArrows() {
        val expected = listOf(SubtitleCue(61_500, 62_000, "၁၂၃"))
        for (arrow in listOf("-->", "→", "–>", "—>")) {
            assertEquals(arrow, expected, read("၁\n၀၀:၀၁:၀၁,၅၀၀ $arrow ၀၀:၀၁:၀၂,၀၀၀\n၁၂၃\n"))
        }
    }
}
