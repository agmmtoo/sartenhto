package com.agmmtoo.sartenhto.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Copies [video] into the gallery, where it only appears once complete. */
suspend fun saveToGallery(context: Context, video: File, name: String): Uri = saveToGallery(context, name) { file ->
    video.inputStream().use { copy(it, file.output, video.length()) {} }
    true
}!!

/**
 * Creates a video called [name] in the gallery. It only appears there once [write] has returned true,
 * and is removed again if it returns false or fails.
 */
suspend fun saveToGallery(context: Context, name: String, write: suspend (OpenFile) -> Boolean): Uri? =
    withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Sartenhto")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("Gallery refused the video")
        var complete = false
        try {
            val written = resolver.openFileDescriptor(uri, "rw")?.use { descriptor ->
                val file = descriptor.fileDescriptor
                write(OpenFile(FileInputStream(file).channel, FileOutputStream(file).channel))
            } ?: throw IOException("Gallery entry can't be written")
            if (written) {
                resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                complete = true
            }
        } finally {
            if (!complete) resolver.delete(uri, null, null)
        }
        uri.takeIf { complete }
    }
