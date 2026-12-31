package com.agmmtoo.sartenhto.editor

import kotlin.math.roundToLong

/** Shows a time as `1:02.345`, or `1:02:03.456` from an hour on. */
fun formatClock(ms: Long): String {
    val hours = ms / 3_600_000
    val minutes = ms / 60_000 % 60
    val seconds = "${(ms / 1000 % 60).toString().padStart(2, '0')}.${(ms % 1000).toString().padStart(3, '0')}"
    return if (hours > 0) "$hours:${minutes.toString().padStart(2, '0')}:$seconds" else "$minutes:$seconds"
}

/** Reads `62.5`, `1:02.5` or `1:02:03,456`; null if [text] is not a time. */
fun parseClock(text: String): Long? {
    val parts = text.trim().replace(',', '.').split(':')
    if (parts.size > 3 || parts.any { it.isEmpty() }) return null
    if (parts.any { part -> part.any { it !in '0'..'9' && it != '.' } }) return null
    val seconds = parts.last().toDoubleOrNull() ?: return null
    val whole = parts.dropLast(1).map { it.toLongOrNull()?.takeIf { n -> n < 1000 } ?: return null }
    if (whole.isNotEmpty() && seconds >= 60 || seconds > 3_600_000) return null
    return whole.fold(0L) { total, part -> total * 60 + part } * (if (whole.isEmpty()) 1 else 60_000) +
        (seconds * 1000).roundToLong()
}
