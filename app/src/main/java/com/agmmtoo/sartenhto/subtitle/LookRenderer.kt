package com.agmmtoo.sartenhto.subtitle

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.graphics.fonts.FontStyle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics.FIRSTSTRONG_LTR
import android.text.TextDirectionHeuristics.LTR
import android.text.TextPaint
import com.agmmtoo.sartenhto.R
import kotlin.math.roundToInt

/**
 * Draws subtitles and the watermark onto a frame.
 *
 * The preview and the export must both use this class, so that what is exported is what was shown.
 */
class LookRenderer(context: Context, private val look: VideoLook) {
    private val typeface = subtitleTypeface(context)

    fun draw(canvas: Canvas, width: Int, height: Int, subtitle: String) {
        if (width <= 0 || height <= 0) return
        if (look.watermark.text.isNotBlank()) drawWatermark(canvas, width, height)
        if (subtitle.isNotBlank()) drawSubtitle(canvas, width, height, subtitle)
    }

    private fun drawSubtitle(canvas: Canvas, width: Int, height: Int, text: String) {
        val style = look.subtitles
        val shortSide = minOf(width, height)
        val layout = layOut(text, style.size * shortSide, width, shortSide, Layout.Alignment.ALIGN_CENTER)
        val margin = MARGIN * shortSide
        val top = margin + (height - 2 * margin - layout.height) * style.position

        canvas.save()
        canvas.translate((width - layout.width) / 2f, top)
        drawText(canvas, layout, style.lettering)
        canvas.restore()
    }

    private fun drawWatermark(canvas: Canvas, width: Int, height: Int) {
        val mark = look.watermark
        val shortSide = minOf(width, height)
        val alignment = when (mark.column) {
            0 -> Layout.Alignment.ALIGN_NORMAL
            1 -> Layout.Alignment.ALIGN_CENTER
            else -> Layout.Alignment.ALIGN_OPPOSITE
        }
        val layout = layOut(mark.text, mark.size * shortSide, width, shortSide, alignment)
        val margin = MARGIN * shortSide
        val left = margin + (width - 2 * margin - layout.width) * mark.column / 2f
        val top = margin + (height - 2 * margin - layout.height) * mark.row / 2f

        // Fading the finished drawing keeps what is behind the letters from showing through them.
        canvas.saveLayerAlpha(null, (mark.opacity * 255).roundToInt())
        canvas.translate(left, top)
        drawText(canvas, layout, mark.lettering)
        canvas.restore()
    }

    private fun drawText(canvas: Canvas, layout: StaticLayout, lettering: Lettering) {
        when (lettering.backing) {
            TextBacking.None -> Unit
            TextBacking.Outline -> drawOutline(canvas, layout, lettering.backingColor)
            TextBacking.Box -> drawBox(canvas, layout, lettering)
        }
        drawFill(canvas, layout, lettering.textColor)
    }

    private fun layOut(text: String, size: Float, width: Int, shortSide: Int, alignment: Layout.Alignment): StaticLayout {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).also {
            it.typeface = typeface
            it.textSize = size
        }
        val textWidth = width - (2 * MARGIN * shortSide).toInt()
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, textWidth)
            .setAlignment(alignment)
            // Left and right must mean the same for every language when they are places on the screen.
            .setTextDirection(
                if (alignment == Layout.Alignment.ALIGN_CENTER) FIRSTSTRONG_LTR else LTR,
            )
            // Stacked Burmese letters are taller than Latin ones, and must not touch the next line.
            .setUseLineSpacingFromFallbacks(true)
            .build()
    }

    private fun drawFill(canvas: Canvas, layout: StaticLayout, color: Int) {
        layout.paint.style = Paint.Style.FILL
        layout.paint.color = color
        layout.draw(canvas)
    }

    private fun drawOutline(canvas: Canvas, layout: StaticLayout, color: Int) {
        val paint = layout.paint
        paint.style = Paint.Style.STROKE
        paint.strokeJoin = Paint.Join.ROUND
        // Half of the stroke is hidden under the fill.
        paint.strokeWidth = paint.textSize * OUTLINE * 2
        paint.color = color
        layout.draw(canvas)
    }

    private fun drawBox(canvas: Canvas, layout: StaticLayout, lettering: Lettering) {
        val lines = 0 until layout.lineCount
        val padding = layout.paint.textSize * BOX_PADDING
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = lettering.backingColor
            alpha = (lettering.boxOpacity * 255).roundToInt()
        }
        canvas.drawRoundRect(
            lines.minOf { layout.getLineLeft(it) } - padding,
            -padding / 2,
            lines.maxOf { layout.getLineRight(it) } + padding,
            layout.height + padding / 2,
            padding,
            padding,
            paint,
        )
    }

    private companion object {
        const val MARGIN = 0.05f
        // Fractions of the text size.
        const val OUTLINE = 0.13f
        const val BOX_PADDING = 0.4f
    }
}

/**
 * The bundled Burmese font, then the phone's own fonts for everything else.
 *
 * Bundling it means Burmese never depends on what the phone has. The fallback matters as much: the
 * Burmese font has no Latin letters, and a font used alone draws squares for what it lacks.
 */
fun subtitleTypeface(context: Context): Typeface = cachedTypeface ?: run {
    val burmese = Font.Builder(context.resources, R.font.noto_sans_myanmar_bold).build()
    Typeface.CustomFallbackBuilder(FontFamily.Builder(burmese).build())
        .setSystemFallback("sans-serif")
        .setStyle(FontStyle(FontStyle.FONT_WEIGHT_BOLD, FontStyle.FONT_SLANT_UPRIGHT))
        .build()
        .also { cachedTypeface = it }
}

@Volatile
private var cachedTypeface: Typeface? = null
