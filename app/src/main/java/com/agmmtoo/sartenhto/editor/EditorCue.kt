package com.agmmtoo.sartenhto.editor

import com.agmmtoo.sartenhto.subtitle.MIN_CUE_DURATION_MS
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import java.text.BreakIterator
import kotlin.math.abs

/** A cue with an identity that survives edits and re-sorting. */
data class EditorCue(val id: Long, val cue: SubtitleCue)

private const val NEW_CUE_DURATION_MS = 2_000L

fun List<EditorCue>.sortedByTime(): List<EditorCue> = sortedBy { it.cue.startMs }

fun List<EditorCue>.edited(id: Long, edit: (SubtitleCue) -> SubtitleCue): List<EditorCue> =
    map { if (it.id == id) it.copy(cue = edit(it.cue)) else it }.sortedByTime()

/** Adds an empty cue at [timeMs], shortened if another cue starts soon after. */
fun List<EditorCue>.withNewCue(id: Long, timeMs: Long): List<EditorCue> {
    val nextStart = map { it.cue.startMs }.filter { it >= timeMs + MIN_CUE_DURATION_MS }.minOrNull()
    val end = minOf(timeMs + NEW_CUE_DURATION_MS, nextStart ?: Long.MAX_VALUE)
    return (this + EditorCue(id, SubtitleCue(timeMs, end, ""))).sortedByTime()
}

/**
 * Splits a cue in two. The time is cut at [atMs] if that leaves both halves long enough, otherwise
 * in the middle. The text is cut at [textOffset] if that is inside it, otherwise near its middle.
 */
fun List<EditorCue>.withSplit(id: Long, newId: Long, atMs: Long, textOffset: Int?): List<EditorCue> {
    val index = indexOfFirst { it.id == id }
    if (index < 0) return this
    val cue = this[index].cue
    val cut = if (atMs - cue.startMs >= MIN_CUE_DURATION_MS && cue.endMs - atMs >= MIN_CUE_DURATION_MS) {
        atMs
    } else {
        (cue.startMs + cue.endMs) / 2
    }
    val textCut = textOffset?.takeIf { it in 1 until cue.text.length } ?: middleBreak(cue.text)
    val first = EditorCue(id, SubtitleCue(cue.startMs, cut, cue.text.take(textCut).trim()))
    val second = EditorCue(newId, SubtitleCue(cut, cue.endMs, cue.text.drop(textCut).trim()))
    return subList(0, index) + first + second + subList(index + 1, size)
}

/** Joins the cues with [ids] into the first of them, covering all their time. */
fun List<EditorCue>.withMerged(ids: Set<Long>): List<EditorCue> {
    val parts = filter { it.id in ids }
    if (parts.size < 2) return this
    val merged = SubtitleCue(
        startMs = parts.minOf { it.cue.startMs },
        endMs = parts.maxOf { it.cue.endMs },
        text = parts.map { it.cue.text }.filter { it.isNotBlank() }.joinToString("\n"),
    )
    val keptId = parts.first().id
    return mapNotNull {
        when (it.id) {
            keptId -> it.copy(cue = merged)
            in ids -> null
            else -> it
        }
    }.sortedByTime()
}

/** The line break, or failing that the word boundary, nearest the middle of [text]. */
private fun middleBreak(text: String): Int {
    val middle = text.length / 2
    fun List<Int>.nearestMiddle() = filter { it in 1 until text.length }.minByOrNull { abs(it - middle) }
    text.indices.filter { text[it] == '\n' }.nearestMiddle()?.let { return it }
    // Burmese and other scripts without spaces need real word analysis, and must not be cut mid-letter.
    val words = BreakIterator.getLineInstance().apply { setText(text) }
    return generateSequence(words.first()) { words.next().takeIf { it != BreakIterator.DONE } }
        .toList().nearestMiddle() ?: text.length
}
