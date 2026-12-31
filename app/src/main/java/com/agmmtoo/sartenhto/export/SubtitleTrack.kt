package com.agmmtoo.sartenhto.export

import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import com.agmmtoo.sartenhto.subtitle.textAt
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/** The same open file twice, because a channel from Android's gallery goes in only one direction. */
class OpenFile(val input: FileChannel, val output: FileChannel)

/**
 * Adds subtitles to an MP4 or MOV file as a separate track, which players can turn on and off.
 *
 * Media3 and Android can't write such tracks. The picture and sound aren't touched or even read: the
 * text and a new index ("moov") go at the end of the file, and the old index is marked as unused.
 *
 * @return false, with the file unchanged, if it isn't an MP4 or is one of a kind this can't extend.
 */
fun addSubtitleTrack(open: OpenFile, cues: List<SubtitleCue>): Boolean {
    val file = open.input
    val length = file.size()
    var moovAt = -1L
    var moovSize = 0L
    var openEndedAt = -1L
    var at = 0L
    while (at < length) {
        if (length - at < 8) return false
        val header = file.read(at, minOf(16, length - at).toInt())
        val type = header.type(0)
        var size = header.getInt(0).toUInt().toLong()
        if (size == 1L && header.capacity() == 16) size = header.getLong(8)
        // The last box may leave its size out. It needs one once something follows it.
        if (size == 0L) {
            size = length - at
            if (size > UInt.MAX_VALUE.toLong()) return false
            openEndedAt = at
        }
        if (size < 8 || size > length - at || type == "moof") return false
        if (type == "moov") {
            if (moovAt >= 0) return false
            moovAt = at
            moovSize = size
        }
        at += size
    }
    if (moovAt < 0 || moovSize > MAX_MOOV_BYTES) return false
    val moov = file.read(moovAt, moovSize.toInt())
    if (moov.getInt(0) == 1) return false
    val movie = Movie.read(moov) ?: return false

    val samples = samples(cues, movie.durationMs)
    val text = ByteArrayOutputStream()
    DataOutputStream(text).run { samples.forEach { writeShort(it.text.size); write(it.text) } }
    val track = track(movie, samples, textAt = length + 8, burmese = cues.any { cue -> cue.text.any { it in '\u1000'..'\u109F' } })
    movie.disableSubtitles()
    moov.putInt(movie.nextTrackIdAt, movie.newTrackId + 1)
    moov.putInt(0, moov.capacity() + track.size)

    val output = open.output
    output.position(length)
    output.writeAll(ByteBuffer.wrap(box("mdat") { write(text.toByteArray()) }))
    moov.rewind()
    output.writeAll(moov)
    output.writeAll(ByteBuffer.wrap(track))
    if (openEndedAt >= 0) {
        val size = ByteBuffer.allocate(4)
        size.putInt(0, (length - openEndedAt).toInt())
        output.writeAll(size, openEndedAt)
    }
    output.writeAll(ByteBuffer.wrap("free".encodeToByteArray()), moovAt + 4)
    return true
}

/** Far more than hours of video need. */
private const val MAX_MOOV_BYTES = 100_000_000L

private class Sample(val durationMs: Int, val text: ByteArray)

/** The track's texts, one after the other without gaps: silence is an empty text. */
private fun samples(cues: List<SubtitleCue>, durationMs: Long): List<Sample> {
    val plain = cues.map { it.copy(text = it.text.replace(FORMATTING, "").trim()) }.filter { it.text.isNotEmpty() }
    val times = (plain.flatMap { listOf(it.startMs, it.endMs) }.map { it.coerceIn(0, durationMs) } + listOf(0, durationMs))
        .distinct().sorted()
    return times.zipWithNext { start, end ->
        val text = plain.textAt(start).encodeToByteArray()
        Sample((end - start).toInt(), if (text.size > 65_535) ByteArray(0) else text)
    }
}

/** SRT and ASS formatting, which this kind of track would show as text. */
private val FORMATTING = Regex("""</?(?:[ibus]|font)(?:\s[^>]*)?>|\{\\[^}]*\}""", RegexOption.IGNORE_CASE)

/** What a new track needs to know from the file's index. */
private class Movie(
    private val moov: ByteBuffer,
    val timescale: Long,
    val duration: Long,
    val nextTrackIdAt: Int,
    val newTrackId: Int,
    val width: Int,
    val height: Int,
    private val subtitleHeaders: List<Int>,
) {
    val durationMs = duration * 1000 / timescale

    /** Otherwise the video's own subtitles could be shown instead of the new ones. */
    fun disableSubtitles() = subtitleHeaders.forEach { moov.putInt(it + 8, moov.getInt(it + 8) and 1.inv()) }

    companion object {
        fun read(moov: ByteBuffer): Movie? {
            val boxes = moov.children(0) ?: return null
            // Fragmented or compressed.
            if (boxes.any { it.type == "mvex" || it.type == "cmov" }) return null
            val mvhd = boxes.find { it.type == "mvhd" && it.size >= 108 }?.at ?: return null
            val long = moov.get(mvhd + 8) == 1.toByte()
            val timescale = moov.getInt(mvhd + if (long) 28 else 20).toUInt().toLong()
            val duration = if (long) moov.getLong(mvhd + 32) else moov.getInt(mvhd + 24).toUInt().toLong()
            if (timescale == 0L || duration <= 0 || duration / timescale > 1_000_000) return null

            var maxId = 0
            var width = 0
            var height = 0
            val subtitles = mutableListOf<Int>()
            for (trak in boxes.filter { it.type == "trak" }) {
                val parts = moov.children(trak.at) ?: return null
                val tkhd = parts.find { it.type == "tkhd" && it.size >= 92 }?.at ?: return null
                val shift = if (moov.get(tkhd + 8) == 1.toByte()) 12 else 0
                if (shift > 0 && moov.getInt(tkhd) < 104) return null
                maxId = maxOf(maxId, moov.getInt(tkhd + if (shift > 0) 28 else 20))
                val hdlr = parts.find { it.type == "mdia" }?.let { moov.children(it.at) }?.find { it.type == "hdlr" && it.size >= 20 }
                when (hdlr?.let { moov.type(it.at + 12) }) {
                    "vide" -> if (width == 0) {
                        width = moov.getInt(tkhd + shift + 84) ushr 16
                        height = moov.getInt(tkhd + shift + 88) ushr 16
                        // Turned by a quarter.
                        if (moov.getInt(tkhd + shift + 48) == 0) width = height.also { height = width }
                    }
                    "sbtl", "subt", "clcp" -> subtitles += tkhd
                }
            }
            if (width == 0 || height == 0 || maxId >= Int.MAX_VALUE - 1) return null
            return Movie(moov, timescale, duration, mvhd + moov.getInt(mvhd) - 4, maxId + 1, width, height, subtitles)
        }
    }
}

private fun track(movie: Movie, samples: List<Sample>, textAt: Long, burmese: Boolean): ByteArray = box("trak") {
    // The bottom fifth of the picture. Many players choose their own place.
    val top = movie.height * 4 / 5
    val height = movie.height - top
    box("tkhd") {
        writeInt(0x01000003) // Version 1, enabled and part of the movie.
        writeLong(0)
        writeLong(0)
        writeInt(movie.newTrackId)
        writeInt(0)
        writeLong(movie.duration)
        writeLong(0)
        writeShort(-1) // In front of the picture.
        writeShort(0)
        writeInt(0)
        for (value in listOf(0x10000, 0, 0, 0, 0x10000, 0, 0, top shl 16, 0x40000000)) writeInt(value)
        writeInt(movie.width shl 16)
        writeInt(height shl 16)
    }
    box("mdia") {
        box("mdhd") {
            writeInt(0)
            writeInt(0)
            writeInt(0)
            writeInt(1000)
            writeInt(movie.durationMs.toInt())
            val language = if (burmese) "mya" else "und"
            writeShort(language.fold(0) { code, letter -> (code shl 5) or (letter - '`') })
            writeShort(0)
        }
        box("hdlr") {
            writeInt(0)
            writeInt(0)
            writeBytes("sbtl")
            repeat(3) { writeInt(0) }
            writeBytes("Subtitles\u0000")
        }
        box("minf") {
            box("nmhd") { writeInt(0) }
            box("dinf") {
                box("dref") {
                    writeInt(0)
                    writeInt(1)
                    box("url ") { writeInt(1) } // In this file.
                }
            }
            box("stbl") {
                box("stsd") {
                    writeInt(0)
                    writeInt(1)
                    box("tx3g") { textFormat(movie.width, height, fontSize = (movie.height / 20).coerceIn(12, 255)) }
                }
                box("stts") {
                    writeInt(0)
                    writeInt(samples.size)
                    samples.forEach { writeInt(1); writeInt(it.durationMs) }
                }
                box("stsz") {
                    writeInt(0)
                    writeInt(0)
                    writeInt(samples.size)
                    samples.forEach { writeInt(it.text.size + 2) }
                }
                // All texts are in one piece.
                box("stsc") {
                    for (value in listOf(0, 1, 1, samples.size, 1)) writeInt(value)
                }
                box("co64") {
                    writeInt(0)
                    writeInt(1)
                    writeLong(textAt)
                }
            }
        }
    }
}

/** 3GPP timed text: white, centered, at the bottom. */
private fun DataOutputStream.textFormat(width: Int, height: Int, fontSize: Int) {
    writeInt(0)
    writeShort(0)
    writeShort(1)
    writeInt(0)
    writeByte(1)
    writeByte(-1)
    writeInt(0)
    for (value in listOf(0, 0, height, width)) writeShort(value)
    writeInt(0)
    writeShort(1)
    writeByte(0)
    writeByte(fontSize)
    writeInt(-1)
    box("ftab") {
        writeShort(1)
        writeShort(1)
        writeByte(10)
        writeBytes("Sans-Serif")
    }
}

private fun box(type: String, content: DataOutputStream.() -> Unit): ByteArray {
    val body = ByteArrayOutputStream().also { DataOutputStream(it).content() }
    return ByteBuffer.allocate(8 + body.size()).putInt(8 + body.size()).put(type.encodeToByteArray()).put(body.toByteArray()).array()
}

private fun DataOutputStream.box(type: String, content: DataOutputStream.() -> Unit) =
    write(com.agmmtoo.sartenhto.export.box(type, content))

private class Box(val type: String, val at: Int, val size: Int)

private fun ByteBuffer.type(at: Int) = String(ByteArray(4) { get(at + 4 + it) }, Charsets.ISO_8859_1)

/** The boxes inside the one at [parent], or null if they are damaged. */
private fun ByteBuffer.children(parent: Int): List<Box>? {
    val end = parent + getInt(parent)
    val boxes = mutableListOf<Box>()
    var at = parent + 8
    // Old files can end a list with four zero bytes.
    while (end - at >= 8) {
        val size = getInt(at)
        if (size < 8 || size > end - at) return null
        boxes += Box(type(at), at, size)
        at += size
    }
    return boxes
}

private fun FileChannel.read(at: Long, count: Int): ByteBuffer {
    val buffer = ByteBuffer.allocate(count)
    while (buffer.hasRemaining()) if (read(buffer, at + buffer.position()) < 0) throw java.io.EOFException()
    buffer.rewind()
    return buffer
}

private fun FileChannel.writeAll(buffer: ByteBuffer) {
    while (buffer.hasRemaining()) write(buffer)
}

private fun FileChannel.writeAll(buffer: ByteBuffer, at: Long) {
    while (buffer.hasRemaining()) write(buffer, at + buffer.position())
}
