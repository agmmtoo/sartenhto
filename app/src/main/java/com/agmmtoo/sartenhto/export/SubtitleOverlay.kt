package com.agmmtoo.sartenhto.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import androidx.annotation.OptIn
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import com.agmmtoo.sartenhto.subtitle.LookRenderer
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import com.agmmtoo.sartenhto.subtitle.textAt

/**
 * Draws the watermark, and the cues visible at each frame's timestamp, on a bitmap the size of the video.
 *
 * Media3 multiplies an overlay's colors by their opacity, but a canvas has already done that. Media3's own
 * CanvasOverlay leaves it at that, which darkens everything see-through. So this undoes the canvas's part.
 */
@OptIn(UnstableApi::class)
class SubtitleOverlay(
    private val cues: List<SubtitleCue>,
    private val renderer: LookRenderer,
) : BitmapOverlay() {

    private lateinit var drawing: Bitmap
    private lateinit var overlay: Bitmap
    private var drawnText: String? = null

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        recycle()
        drawing = Bitmap.createBitmap(videoSize.width, videoSize.height, Bitmap.Config.ARGB_8888)
        overlay = Bitmap.createBitmap(videoSize.width, videoSize.height, Bitmap.Config.ARGB_8888)
        overlay.isPremultiplied = false
        drawnText = null
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val text = cues.textAt(presentationTimeUs / 1000)
        // An untouched bitmap is not uploaded to the GPU again, so only redraw on change.
        if (text != drawnText) {
            val canvas = Canvas(drawing)
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            renderer.draw(canvas, drawing.width, drawing.height, text)
            copyWithoutPremultiplying()
            drawnText = text
        }
        return overlay
    }

    private fun copyWithoutPremultiplying() {
        val width = drawing.width
        // A strip at a time, since a whole 4K frame would need another 33 MB.
        val strip = IntArray(width * STRIP_HEIGHT)
        for (y in 0 until drawing.height step STRIP_HEIGHT) {
            val rows = minOf(STRIP_HEIGHT, drawing.height - y)
            drawing.getPixels(strip, 0, width, 0, y, width, rows)
            overlay.setPixels(strip, 0, width, 0, y, width, rows)
        }
    }

    override fun release() {
        super.release()
        recycle()
    }

    private fun recycle() {
        if (::drawing.isInitialized) drawing.recycle()
        if (::overlay.isInitialized) overlay.recycle()
    }

    private companion object {
        const val STRIP_HEIGHT = 64
    }
}
