package com.agmmtoo.sartenhto.subtitle

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SubtitleTimingTest {
    private val cues = listOf(
        SubtitleCue(1_000, 2_000, "a"),
        SubtitleCue(3_000, 4_000, "b"),
        SubtitleCue(5_000, 6_000, "c"),
    )

    private fun List<SubtitleCue>.times() = map { it.startMs to it.endMs }

    @Test
    fun shiftsAllSelectedOrFromACueOn() {
        assertEquals(listOf(1_500L to 2_500L, 3_500L to 4_500L, 5_500L to 6_500L), cues.shifted(500).times())
        assertEquals(
            listOf(500L to 1_500L, 3_000L to 4_000L, 4_500L to 5_500L),
            cues.shifted(-500) { it in setOf(0, 2) }.times(),
        )
        assertEquals(
            listOf(1_000L to 2_000L, 3_250L to 4_250L, 5_250L to 6_250L),
            cues.shifted(250) { it >= 1 }.times(),
        )
    }

    @Test
    fun shiftingBeforeTheVideoStopsAtZeroAndKeepsText() {
        val shifted = cues.shifted(-3_500)
        assertEquals(listOf(0L to 0L, 0L to 500L, 1_500L to 2_500L), shifted.times())
        assertEquals(listOf("a", "b", "c"), shifted.map { it.text })
    }

    @Test
    fun twoPointSyncFixesOffsetAndDrift() {
        // Subtitles start 1 second late and run 10% slow.
        val synced = cues.syncedTo(SyncPoint(1_000, 2_000), SyncPoint(5_000, 6_400))
        assertEquals(listOf(2_000L to 3_100L, 4_200L to 5_300L, 6_400L to 7_500L), synced.times())
        assertEquals(synced, cues.syncedTo(SyncPoint(5_000, 6_400), SyncPoint(1_000, 2_000)))
    }

    @Test
    fun twoPointSyncConvertsFrameRateAccuratelyOverALongFilm() {
        // Made for 25 fps, played at 23.976 fps; the last cue is two hours in.
        val film = listOf(SubtitleCue(0, 1_000, "a"), SubtitleCue(7_200_000, 7_201_000, "z"))
        val synced = film.syncedTo(SyncPoint(0, 0), SyncPoint(7_200_000, 7_507_500))
        assertEquals(listOf(0L to 1_043L, 7_507_500L to 7_508_543L), synced.times())
    }

    @Test
    fun twoPointSyncRejectsUnusablePoints() {
        val point = SyncPoint(1_000, 2_000)
        for (other in listOf(SyncPoint(1_000, 5_000), SyncPoint(3_000, 2_000), SyncPoint(3_000, 1_000))) {
            assertThrows(IllegalArgumentException::class.java) { cues.syncedTo(point, other) }
        }
    }

    @Test
    fun setsStartFromPlaybackPosition() {
        val cue = SubtitleCue(1_000, 2_000, "a")
        assertEquals(SubtitleCue(1_400, 2_000, "a"), cue.withStartAt(1_400))
        assertEquals(SubtitleCue(5_000, 6_000, "a"), cue.withStartAt(5_000))
        assertEquals(SubtitleCue(0, 2_000, "a"), cue.withStartAt(-10))
    }

    @Test
    fun setsEndFromPlaybackPosition() {
        val cue = SubtitleCue(1_000, 2_000, "a")
        assertEquals(SubtitleCue(1_000, 1_700, "a"), cue.withEndAt(1_700))
        assertEquals(SubtitleCue(1_000, 1_100, "a"), cue.withEndAt(500))
    }
}
