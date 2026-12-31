package com.agmmtoo.sartenhto.subtitle

/** Reads and writes SubRip (.srt) text. */
object SrtFormat {

    // [0-9] rather than \d: Android's regex engine lets \d match Burmese digits, the JVM's does not.
    private const val TIME = """(-?)([0-9]{1,3}):([0-9]{1,2}):([0-9]{1,2})(?:[,.:]([0-9]{1,3}))?"""
    private val timingLine = Regex("""^\s*$TIME\s*--?\s?>\s*$TIME""")
    private val indexLine = Regex("""^\s*[0-9]+\s*$""")

    /**
     * Finds cues by their timing lines, so missing or wrong numbering and missing or extra blank
     * lines are tolerated. A cue that ends before it starts is kept with no duration, so that its
     * text is not lost. The result is sorted by start time.
     */
    fun parse(text: String): List<SubtitleCue> {
        val lines = text.removePrefix("\uFEFF").lines()
        val timings = lines.mapIndexedNotNull { i, line -> timingLine.find(line)?.let { i to it.groupValues } }

        return timings.mapIndexed { n, (lineIndex, groups) ->
            val next = timings.getOrNull(n + 1)?.first
            val textEnd = when {
                next == null -> lines.size
                next - 1 > lineIndex && indexLine.matches(lines[next - 1]) -> next - 1
                else -> next
            }
            val start = parseTime(groups.subList(1, 6))
            SubtitleCue(
                startMs = start,
                endMs = parseTime(groups.subList(6, 11)).coerceAtLeast(start),
                text = lines.subList(lineIndex + 1, textEnd).withoutBlankLines(),
            )
        }.sortedBy { it.startMs }
    }

    /** Writes cues in time order, numbered from 1. */
    fun write(cues: List<SubtitleCue>): String = buildString {
        cues.sortedBy { it.startMs }.forEachIndexed { i, cue ->
            append(i + 1).append(EOL)
            append(formatTime(cue.startMs)).append(" --> ").append(formatTime(cue.endMs)).append(EOL)
            // A blank line would end the cue early in other players.
            val text = cue.text.lines().withoutBlankLines()
            if (text.isNotEmpty()) append(text.replace("\n", EOL)).append(EOL)
            append(EOL)
        }
    }

    private fun parseTime(groups: List<String>): Long {
        val (sign, hours, minutes, seconds, fraction) = groups
        if (sign.isNotEmpty()) return 0
        val wholeSeconds = (hours.toLong() * 60 + minutes.toLong()) * 60 + seconds.toLong()
        return wholeSeconds * 1000 + fraction.padEnd(3, '0').toLong()
    }

    private fun formatTime(ms: Long): String {
        fun Long.pad(length: Int) = toString().padStart(length, '0')
        return "${(ms / 3_600_000).pad(2)}:${(ms / 60_000 % 60).pad(2)}:${(ms / 1000 % 60).pad(2)},${(ms % 1000).pad(3)}"
    }

    private fun List<String>.withoutBlankLines() =
        filter { it.isNotBlank() }.joinToString("\n") { it.trimEnd() }

    private const val EOL = "\r\n"
}
