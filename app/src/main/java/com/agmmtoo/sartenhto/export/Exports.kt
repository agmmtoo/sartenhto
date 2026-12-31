package com.agmmtoo.sartenhto.export

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.StringRes
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import com.agmmtoo.sartenhto.subtitle.VideoLook
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ExportRequest(
    val video: Uri,
    val cues: List<SubtitleCue>,
    val look: VideoLook,
    val quality: ExportQuality,
    /** File name without an extension. */
    val name: String,
)

sealed interface ExportStatus {
    data object Idle : ExportStatus
    data class Running(val progress: Float) : ExportStatus
    data class Done(val video: Uri, val quality: ExportQuality) : ExportStatus
    data class Failed(@StringRes val message: Int) : ExportStatus
}

/** The app's one export at a time, shared by the screen and [ExportService]. */
object Exports {
    private val _status = MutableStateFlow<ExportStatus>(ExportStatus.Idle)
    val status: StateFlow<ExportStatus> = _status.asStateFlow()

    /** Kept here because long subtitles don't fit in an Intent. */
    private var pending: ExportRequest? = null

    /** Call on the main thread, while the app is visible. */
    fun start(context: Context, request: ExportRequest) {
        if (_status.value is ExportStatus.Running) return
        pending = request
        _status.value = ExportStatus.Running(0f)
        context.startForegroundService(Intent(context, ExportService::class.java))
    }

    fun cancel(context: Context) {
        context.startService(ExportService.cancelIntent(context))
    }

    /** Forgets a finished export. */
    fun dismiss() {
        if (_status.value !is ExportStatus.Running) _status.value = ExportStatus.Idle
    }

    internal fun takeRequest(): ExportRequest? = pending.also { pending = null }

    internal fun update(status: ExportStatus) {
        _status.value = status
    }
}
