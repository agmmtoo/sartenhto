package com.agmmtoo.sartenhto.subtitle

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** Decodes a subtitle file whose encoding is unknown, as SRT files never declare one. */
fun decodeSubtitleText(bytes: ByteArray): String {
    fun startsWith(vararg prefix: Int) =
        bytes.size >= prefix.size && prefix.indices.all { bytes[it] == prefix[it].toByte() }

    val text = when {
        startsWith(0xEF, 0xBB, 0xBF) -> bytes.toString(Charsets.UTF_8)
        startsWith(0xFF, 0xFE) -> bytes.toString(Charsets.UTF_16LE)
        startsWith(0xFE, 0xFF) -> bytes.toString(Charsets.UTF_16BE)
        bytes.contains(0) -> bytes.toString(guessUtf16ByteOrder(bytes))
        else -> try {
            // Unlike toString(), a new decoder rejects invalid input instead of replacing it.
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            bytes.toString(Charset.forName("windows-1252"))
        }
    }
    return text.removePrefix("\uFEFF")
}

/** Digits and line breaks have a zero high byte, which comes first (even offset) in big-endian text. */
private fun guessUtf16ByteOrder(bytes: ByteArray): Charset {
    val zeros = bytes.indices.filter { bytes[it] == 0.toByte() }
    return if (zeros.count { it % 2 == 0 } > zeros.size / 2) Charsets.UTF_16BE else Charsets.UTF_16LE
}
