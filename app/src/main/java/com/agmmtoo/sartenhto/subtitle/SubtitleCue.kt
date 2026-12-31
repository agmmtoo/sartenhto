package com.agmmtoo.sartenhto.subtitle

/** One subtitle line. Visible from [startMs] (inclusive) to [endMs] (exclusive). */
data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String) {
    fun isVisibleAt(timeMs: Long): Boolean = timeMs in startMs until endMs
}

/** The text on screen at [timeMs]; cues that overlap are stacked in list order. */
fun List<SubtitleCue>.textAt(timeMs: Long): String =
    filter { it.isVisibleAt(timeMs) }.joinToString("\n") { it.text }
