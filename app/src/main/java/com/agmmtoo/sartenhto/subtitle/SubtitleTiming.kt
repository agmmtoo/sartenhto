package com.agmmtoo.sartenhto.subtitle

import kotlin.math.roundToLong

/** The shortest duration [withEndAt] will leave a cue with. */
const val MIN_CUE_DURATION_MS = 100L

/** The subtitle now at [currentMs] should be at [wantedMs]. */
data class SyncPoint(val currentMs: Long, val wantedMs: Long)

/**
 * Moves the cues whose index matches [which] by [deltaMs], which may be negative.
 * Times stop at zero; a cue pushed entirely before the video keeps its text but has no duration.
 *
 * All: `shifted(d)`. Selected: `shifted(d) { it in selection }`. From a cue on: `shifted(d) { it >= i }`.
 */
fun List<SubtitleCue>.shifted(deltaMs: Long, which: (Int) -> Boolean = { true }): List<SubtitleCue> =
    mapIndexed { i, cue -> if (which(i)) cue.retimed { it + deltaMs } else cue }

/**
 * Fixes subtitles that drift steadily out of sync, by stretching time so both points line up.
 *
 * @throws IllegalArgumentException if the points are at the same time or in opposite orders.
 */
fun List<SubtitleCue>.syncedTo(first: SyncPoint, second: SyncPoint): List<SubtitleCue> {
    val currentSpan = second.currentMs - first.currentMs
    val wantedSpan = second.wantedMs - first.wantedMs
    require(currentSpan != 0L && wantedSpan != 0L) { "Sync points must be at different times" }
    require((currentSpan > 0) == (wantedSpan > 0)) { "Sync points must be in the same order" }
    val scale = wantedSpan.toDouble() / currentSpan
    return map { cue ->
        cue.retimed { first.wantedMs + ((it - first.currentMs) * scale).roundToLong() }
    }
}

/** Starts the cue at [timeMs]. If that is at or past its end, the whole cue moves instead. */
fun SubtitleCue.withStartAt(timeMs: Long): SubtitleCue {
    val start = timeMs.coerceAtLeast(0)
    return copy(startMs = start, endMs = if (start < endMs) endMs else start + (endMs - startMs))
}

/** Ends the cue at [timeMs], but always at least [MIN_CUE_DURATION_MS] after its start. */
fun SubtitleCue.withEndAt(timeMs: Long): SubtitleCue =
    copy(endMs = timeMs.coerceAtLeast(startMs + MIN_CUE_DURATION_MS))

private inline fun SubtitleCue.retimed(transform: (Long) -> Long) =
    copy(startMs = transform(startMs).coerceAtLeast(0), endMs = transform(endMs).coerceAtLeast(0))
