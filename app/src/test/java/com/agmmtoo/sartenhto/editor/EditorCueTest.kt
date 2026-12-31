package com.agmmtoo.sartenhto.editor

import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorCueTest {
    private fun cue(id: Long, start: Long, end: Long, text: String = "$id") =
        EditorCue(id, SubtitleCue(start, end, text))

    private val cues = listOf(cue(1, 1_000, 2_000), cue(2, 3_000, 4_000), cue(3, 5_000, 6_000))

    @Test
    fun editingKeepsTimeOrderAndIdentity() {
        val edited = cues.edited(1) { it.copy(startMs = 4_500, endMs = 4_800) }
        assertEquals(listOf(2L, 1L, 3L), edited.map { it.id })
    }

    @Test
    fun newCueStopsBeforeTheNextOne() {
        assertEquals(cue(9, 2_000, 3_000, ""), cues.withNewCue(9, 2_000)[1])
        assertEquals(cue(9, 8_000, 10_000, ""), cues.withNewCue(9, 8_000).last())
    }

    @Test
    fun splitsAtPlaybackPositionAndCursor() {
        val split = listOf(cue(1, 0, 1_000, "Hello there")).withSplit(1, 2, atMs = 300, textOffset = 5)
        assertEquals(listOf(cue(1, 0, 300, "Hello"), cue(2, 300, 1_000, "there")), split)
    }

    @Test
    fun splitsInTheMiddleOtherwise() {
        val split = listOf(cue(1, 0, 1_000, "one two three four")).withSplit(1, 2, atMs = 5_000, textOffset = 0)
        assertEquals(listOf(cue(1, 0, 500, "one two"), cue(2, 500, 1_000, "three four")), split)
        val lines = listOf(cue(1, 0, 1_000, "a\nmuch longer line")).withSplit(1, 2, 5_000, null)
        assertEquals(listOf("a", "much longer line"), lines.map { it.cue.text })
        val empty = listOf(cue(1, 0, 1_000, "")).withSplit(1, 2, 5_000, null)
        assertEquals(listOf("", ""), empty.map { it.cue.text })
    }

    @Test
    fun mergesTextAndTime() {
        assertEquals(listOf(cue(1, 1_000, 6_000, "1\n3"), cue(2, 3_000, 4_000)), cues.withMerged(setOf(3, 1)))
        assertEquals(cues, cues.withMerged(setOf(1)))
    }
}
