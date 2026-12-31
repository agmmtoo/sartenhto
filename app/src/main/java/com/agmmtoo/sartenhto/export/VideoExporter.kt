package com.agmmtoo.sartenhto.export

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.agmmtoo.sartenhto.subtitle.LookRenderer
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import com.agmmtoo.sartenhto.subtitle.VideoLook
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext

/** Burns subtitles into a video. All use of Media3's unstable Transformer API stays in this package. */
@OptIn(UnstableApi::class)
class VideoExporter(
    private val context: Context,
    private val decoderSelector: MediaCodecSelector = MediaCodecSelector.DEFAULT,
) {

    /**
     * Cancelling the calling coroutine cancels the export.
     *
     * @param onProgress called on the main thread with a value from 0 to 1.
     * @throws ExportException if the video can't be read or written.
     */
    suspend fun export(
        input: Uri,
        cues: List<SubtitleCue>,
        look: VideoLook,
        output: File,
        quality: ExportQuality = ExportQuality.Original,
        onProgress: (Float) -> Unit = {},
    ): ExportResult = run(output, onProgress, MimeTypes.VIDEO_H264) { composition(input, cues, look, quality) }

    /** Copies picture and sound into an MP4 file. Only what MP4 can't hold is converted. */
    suspend fun repackage(input: Uri, output: File, onProgress: (Float) -> Unit = {}): ExportResult =
        run(output, onProgress, videoType = null) {
            @Suppress("DEPRECATION")
            Composition.Builder(EditedMediaItemSequence.Builder(EditedMediaItem.Builder(MediaItem.fromUri(input)).build()).build())
                .build()
        }

    private suspend fun run(
        output: File,
        onProgress: (Float) -> Unit,
        videoType: String?,
        composition: () -> Composition,
    ): ExportResult = withContext(Dispatchers.Main) {
        val decoderFactory = DefaultDecoderFactory.Builder(context)
            .setMediaCodecSelector(decoderSelector)
            // Slower, but still works if another app is using the hardware decoder.
            .setEnableDecoderFallback(true)
            .build()
        val transformer = Transformer.Builder(context)
            .setAssetLoaderFactory(
                DefaultAssetLoaderFactory(context, decoderFactory, Clock.DEFAULT, /* logSessionId = */ null),
            )
            .apply { if (videoType != null) setVideoMimeType(videoType) }
            .build()
        coroutineScope {
            val progress = launch {
                val holder = ProgressHolder()
                while (true) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress / 100f)
                    }
                    delay(PROGRESS_INTERVAL_MS)
                }
            }
            try {
                transformer.run(composition(), output)
            } finally {
                progress.cancel()
            }
        }
    }

    private fun composition(
        input: Uri,
        cues: List<SubtitleCue>,
        look: VideoLook,
        quality: ExportQuality,
    ): Composition {
        val overlay = OverlayEffect(listOf(SubtitleOverlay(cues, LookRenderer(context, look))))
        // Scaling comes first so that the text is drawn sharply at the output size.
        val scaling = quality.shortSide?.let { Presentation.createForShortSide(it) }
        val item = EditedMediaItem.Builder(MediaItem.fromUri(input))
            .setEffects(Effects(emptyList(), listOfNotNull(scaling, overlay)))
            .build()
        // The replacement would need to know in advance whether the video has sound.
        @Suppress("DEPRECATION")
        val sequence = EditedMediaItemSequence.Builder(item).build()
        return Composition.Builder(sequence)
            // H.264 can't hold HDR, and SDR plays correctly everywhere.
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()
    }

    private suspend fun Transformer.run(composition: Composition, output: File): ExportResult =
        suspendCancellableCoroutine { continuation ->
            addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    continuation.resume(exportResult)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    continuation.resumeWithException(exportException)
                }
            })
            // Transformer may only be touched from the thread that created it.
            continuation.invokeOnCancellation { context.mainExecutor.execute { cancel() } }
            start(composition, output.absolutePath)
        }

    private companion object {
        const val PROGRESS_INTERVAL_MS = 250L
    }
}
