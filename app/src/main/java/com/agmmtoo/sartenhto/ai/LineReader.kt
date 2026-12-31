package com.agmmtoo.sartenhto.ai

import org.json.JSONException
import org.json.JSONObject

/**
 * Finds the finished objects inside `{"lines": [{...}, {...}` while it is still being written, so
 * that a reply which stops halfway is still good up to there.
 */
class LineReader {
    private val current = StringBuilder()
    private var depth = 0
    private var inString = false
    private var escaped = false

    fun read(text: String): List<JSONObject> {
        val finished = mutableListOf<JSONObject>()
        for (char in text) {
            if (!inString && char == '{' && ++depth == 2) current.clear()
            if (depth >= 2) current.append(char)
            when {
                escaped -> escaped = false
                inString && char == '\\' -> escaped = true
                char == '"' -> inString = !inString
                !inString && char == '}' && depth-- == 2 -> parse(current.toString())?.let(finished::add)
            }
        }
        return finished
    }

    private fun parse(text: String) = try {
        JSONObject(text)
    } catch (e: JSONException) {
        null
    }
}
