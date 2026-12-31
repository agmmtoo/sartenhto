package com.agmmtoo.sartenhto.export

import java.text.BreakIterator

/** Long names also need room for ".mp4", the gallery's " (1)" and its prefix for unfinished files, in 255 bytes. */
private const val MAX_NAME_BYTES = 200

/** Turns what the user typed into a file name without an extension, or null if nothing usable is left. */
fun videoFileName(typed: String): String? {
    val clean = typed.trim().replace(Regex("""\.mp4$""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
        // A leading dot would hide the file.
        .trim { it.isWhitespace() || it == '.' }
    if (clean.toByteArray().size <= MAX_NAME_BYTES) return clean.ifEmpty { null }
    // Burmese letters take three bytes each and must not lose the signs attached to them.
    val letters = BreakIterator.getCharacterInstance().apply { setText(clean) }
    var end = 0
    while (true) {
        val next = letters.next()
        if (next == BreakIterator.DONE || clean.substring(0, next).toByteArray().size > MAX_NAME_BYTES) break
        end = next
    }
    return clean.substring(0, end).trimEnd().ifEmpty { null }
}
