package com.agmmtoo.sartenhto.subtitle

private const val DIGIT = "[0-9၀-၉]"
private val timing = Regex("""^\s*$DIGIT{1,3}:$DIGIT{1,2}:$DIGIT{1,2}(?:[,.:]$DIGIT{1,3})?\s*(?:--?\s?>|–>|—>|→)\s*$DIGIT.*""")
private val index = Regex("""^\s*$DIGIT+\s*$""")
private val fence = Regex("""^\s*```.*""")

/**
 * Repairs what AI chats commonly do to SRT text: put it in a code block with remarks around it, or
 * translate the digits and arrows of the timing lines too.
 */
fun cleanPastedSubtitles(text: String): String {
    val lines = withoutRemarks(text.lines())
    return lines.mapIndexed { i, line ->
        when {
            timing.matches(line) -> line.withAsciiDigits().replaceFirst(Regex("–>|—>|→"), "-->")
            index.matches(line) && lines.getOrNull(i + 1)?.let(timing::matches) == true -> line.withAsciiDigits()
            else -> line
        }
    }.joinToString("\n")
}

/** If any code blocks hold subtitles, only what is in them; a long reply can be in several. */
private fun withoutRemarks(lines: List<String>): List<String> {
    if (lines.none(fence::matches)) return lines
    val inside = mutableListOf<List<String>>()
    var block: MutableList<String>? = null
    for (line in lines) {
        if (fence.matches(line)) {
            block?.let(inside::add)
            block = if (block == null) mutableListOf() else null
        } else {
            block?.add(line)
        }
    }
    block?.let(inside::add) // Not closed, as when a reply was cut off.
    val subtitles = inside.filter { it.any(timing::matches) }
    if (subtitles.isEmpty()) return lines.filterNot(fence::matches)
    return subtitles.flatMap { it + "" }
}

private fun String.withAsciiDigits() = map { if (it in '၀'..'၉') '0' + (it - '၀') else it }.joinToString("")
