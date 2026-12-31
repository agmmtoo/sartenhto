package com.agmmtoo.sartenhto.export

import android.content.Context
import android.net.Uri
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.channels.FileChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Saves a copy of [video] with [cues] as a subtitle track. The picture and sound stay exactly as they
 * are, which makes this fast, but there is no styling and no watermark.
 *
 * @param temporary used only for videos that aren't MP4 yet.
 * @param onProgress called on the main thread with a value from 0 to 1.
 */
suspend fun quickExport(
    context: Context,
    video: Uri,
    cues: List<SubtitleCue>,
    name: String,
    temporary: File,
    onProgress: (Float) -> Unit,
): Uri = withContext(Dispatchers.IO) {
    val report: suspend (Float) -> Unit = { withContext(Dispatchers.Main) { onProgress(it) } }
    if (isMp4(context.open(video))) {
        val size = context.contentResolver.openAssetFileDescriptor(video, "r")?.use { it.length } ?: -1
        // The copy goes straight into the gallery, where it stays hidden until it is complete.
        var extended = false
        val saved = saveToGallery(context, name) { file ->
            context.open(video).use { copy(it, file.output, size, report) }
            extended = addSubtitleTrack(file, cues)
            extended
        }
        if (saved != null) return@withContext saved
    }
    VideoExporter(context).repackage(video, temporary, onProgress)
    saveToGallery(context, name) { file ->
        temporary.inputStream().use { copy(it, file.output, temporary.length()) {} }
        if (!addSubtitleTrack(file, cues)) throw IOException("The repackaged video can't be extended")
        true
    }!!
}

private fun Context.open(video: Uri): InputStream =
    contentResolver.openInputStream(video) ?: throw FileNotFoundException("$video")

private fun isMp4(input: InputStream) = input.use {
    val start = it.readNBytes(8)
    start.size == 8 && String(start, 4, 4, Charsets.ISO_8859_1) in setOf("ftyp", "moov", "mdat", "wide", "free", "skip")
}

/** Stops when the calling coroutine is cancelled. */
suspend fun copy(input: InputStream, output: FileChannel, size: Long, onProgress: suspend (Float) -> Unit) {
    val buffer = ByteArray(1 shl 20)
    var copied = 0L
    var percent = 0L
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) return
        val piece = java.nio.ByteBuffer.wrap(buffer, 0, count)
        while (piece.hasRemaining()) output.write(piece)
        copied += count
        if (size > 0 && copied * 100 / size != percent) {
            percent = copied * 100 / size
            onProgress((copied.toFloat() / size).coerceAtMost(1f))
        }
    }
}
