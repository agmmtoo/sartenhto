package com.agmmtoo.sartenhto.editor

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.AtomicFile
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.core.util.writeText
import com.agmmtoo.sartenhto.subtitle.Lettering
import com.agmmtoo.sartenhto.subtitle.SrtFormat
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import com.agmmtoo.sartenhto.subtitle.SubtitleStyle
import com.agmmtoo.sartenhto.subtitle.TextBacking
import com.agmmtoo.sartenhto.subtitle.VideoLook
import com.agmmtoo.sartenhto.subtitle.Watermark
import java.io.File

data class Draft(
    val cues: List<SubtitleCue> = emptyList(),
    val videoUri: Uri? = null,
    val subtitlesUri: Uri? = null,
    val unsaved: Boolean = false,
    val look: VideoLook = VideoLook(),
)

/** Keeps the work in progress in app storage, so closing the app never loses edits. */
class DraftStore(context: Context, name: String = "draft") {
    private val file = AtomicFile(File(context.filesDir, "$name.srt"))
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    @Synchronized
    fun load() = Draft(
        cues = if (file.baseFile.exists()) SrtFormat.parse(file.readFully().decodeToString()) else emptyList(),
        videoUri = prefs.getString(VIDEO, null)?.toUri(),
        subtitlesUri = prefs.getString(SUBTITLES, null)?.toUri(),
        unsaved = prefs.getBoolean(UNSAVED, false),
        look = loadLook(),
    )

    @Synchronized
    fun save(draft: Draft) {
        file.writeText(SrtFormat.write(draft.cues))
        prefs.edit {
            putString(VIDEO, draft.videoUri?.toString())
            putString(SUBTITLES, draft.subtitlesUri?.toString())
            putBoolean(UNSAVED, draft.unsaved)
            putLook(draft.look)
        }
    }

    private fun loadLook(): VideoLook {
        val style = SubtitleStyle()
        val mark = Watermark()
        return VideoLook(
            SubtitleStyle(
                lettering = loadLettering(""),
                size = prefs.getFloat("size", style.size),
                position = prefs.getFloat("position", style.position),
            ),
            Watermark(
                text = prefs.getString("watermark", null) ?: mark.text,
                column = prefs.getInt("watermarkColumn", mark.column),
                row = prefs.getInt("watermarkRow", mark.row),
                lettering = loadLettering("watermark_"),
                size = prefs.getFloat("watermarkSize", mark.size),
                opacity = prefs.getFloat("watermarkOpacity", mark.opacity),
            ),
        )
    }

    private fun loadLettering(prefix: String): Lettering {
        val defaults = Lettering()
        val backing = prefs.getString("${prefix}backing", null)
        return Lettering(
            textColor = prefs.getInt("${prefix}textColor", defaults.textColor),
            backing = TextBacking.entries.find { it.name == backing } ?: defaults.backing,
            backingColor = prefs.getInt("${prefix}backingColor", defaults.backingColor),
            boxOpacity = prefs.getFloat("${prefix}boxOpacity", defaults.boxOpacity),
        )
    }

    private fun SharedPreferences.Editor.putLettering(prefix: String, lettering: Lettering) {
        putInt("${prefix}textColor", lettering.textColor)
        putString("${prefix}backing", lettering.backing.name)
        putInt("${prefix}backingColor", lettering.backingColor)
        putFloat("${prefix}boxOpacity", lettering.boxOpacity)
    }

    private fun SharedPreferences.Editor.putLook(look: VideoLook) {
        val (style, mark) = look
        putLettering("", style.lettering)
        putFloat("size", style.size)
        putFloat("position", style.position)
        putString("watermark", mark.text)
        putLettering("watermark_", mark.lettering)
        putInt("watermarkColumn", mark.column)
        putInt("watermarkRow", mark.row)
        putFloat("watermarkSize", mark.size)
        putFloat("watermarkOpacity", mark.opacity)
    }

    private companion object {
        const val VIDEO = "video"
        const val SUBTITLES = "subtitles"
        const val UNSAVED = "unsaved"
    }
}
