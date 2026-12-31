package com.agmmtoo.sartenhto

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.agmmtoo.sartenhto.export.ExportQuality
import com.agmmtoo.sartenhto.export.VideoExporter
import com.agmmtoo.sartenhto.subtitle.Lettering
import com.agmmtoo.sartenhto.subtitle.LookRenderer
import com.agmmtoo.sartenhto.subtitle.SrtFormat
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import com.agmmtoo.sartenhto.subtitle.SubtitleStyle
import com.agmmtoo.sartenhto.subtitle.TextBacking
import com.agmmtoo.sartenhto.subtitle.VideoLook
import com.agmmtoo.sartenhto.subtitle.Watermark
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class VideoExporterTest {

    @Test
    fun burnsTimedEnglishAndBurmeseSubtitlesAndKeepsAudio() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "clip.mp4")
        instrumentation.context.assets.open("clip.mp4").use { source ->
            input.outputStream().use { source.copyTo(it) }
        }
        val output = File(context.getExternalFilesDir(null), "export.mp4")
        val cues = SrtFormat.parse(
            """
            1
            00:00:01,000 --> 00:00:03,000
            Hello, subtitles!

            2
            00:00:04,000 --> 00:00:06,000
            မင်္ဂလာပါ၊ စာတန်းထိုး စမ်းသပ်ခြင်း
            """.trimIndent(),
        )

        // The API 37 emulator's hardware decoder cannot read its input buffers (SELinux denial).
        val onEmulator = Build.HARDWARE == "ranchu"
        val decoders = if (onEmulator) MediaCodecSelector.PREFER_SOFTWARE else MediaCodecSelector.DEFAULT
        VideoExporter(context, decoders).export(Uri.fromFile(input), cues, VideoLook(), output)

        MediaMetadataRetriever().use { video ->
            video.setDataSource(output.absolutePath)
            assertEquals("yes", video.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            val durationMs = video.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
            assertTrue("duration was $durationMs", durationMs in 7_800..8_200)

            MediaMetadataRetriever().use { source ->
                source.setDataSource(input.absolutePath)
                // Checked about three frames either side of every cue boundary.
                for ((timeMs, visible) in listOf(
                    900L to false, 1_100L to true, 2_900L to true, 3_100L to false,
                    3_900L to false, 4_100L to true, 5_900L to true, 6_100L to false,
                )) {
                    val changed = changedFraction(source.frame(timeMs), video.frame(timeMs))
                    assertEquals("subtitle at $timeMs ms (changed=$changed)", visible, changed > 0.02)
                }
            }
        }
    }

    @Test
    fun exportsVideoWithoutSound() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "silent.mp4")
        val output = File(context.cacheDir, "silent_export.mp4")
        try {
            instrumentation.context.assets.open("silent.mp4").use { source ->
                input.outputStream().use { source.copyTo(it) }
            }
            VideoExporter(context).export(Uri.fromFile(input), emptyList(), VideoLook(), output)
            MediaMetadataRetriever().use {
                it.setDataSource(output.absolutePath)
                assertEquals("yes", it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO))
                assertEquals(null, it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
            }
        } finally {
            input.delete()
            output.delete()
        }
    }

    @Test
    fun exportedStyleAndWatermarkMatchThePreview() = runBlocking {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val input = File(context.cacheDir, "look.mp4")
        val output = File(context.getExternalFilesDir(null), "look.mp4")
        val look = VideoLook(
            SubtitleStyle(Lettering(Color.YELLOW, TextBacking.Box), size = 0.08f, position = 0.6f),
            Watermark("© စာတန်းထိုး Channel", column = 0, row = 2, Lettering(backing = TextBacking.Box, backingColor = Color.BLUE)),
        )
        val text = "ဥက္ကဋ္ဌကြီး၏ ကျွန်ုပ်တို့ မင်္ဂလာပါ\nHello 123"
        try {
            instrumentation.context.assets.open("portrait4k.mp4").use { source ->
                input.outputStream().use { source.copyTo(it) }
            }
            VideoExporter(context)
                .export(Uri.fromFile(input), listOf(SubtitleCue(0, 4_000, text)), look, output, ExportQuality.Hd)

            fun frame(file: File) = MediaMetadataRetriever().use {
                it.setDataSource(file.absolutePath)
                it.getScaledFrameAtTime(1_500_000, MediaMetadataRetriever.OPTION_CLOSEST, 720, 1280)!!
            }
            val plain = frame(input)
            val expected = plain.copy(Bitmap.Config.ARGB_8888, true)
            LookRenderer(context, look).draw(Canvas(expected), expected.width, expected.height, text)
            val exported = frame(output)
            var drawn = 0
            var wrong = 0
            var watermark = 0
            var watermarkError = 0L
            for (y in 0 until plain.height) for (x in 0 until plain.width) {
                val want = expected.getPixel(x, y)
                // The source's fine patterns differ after any re-encoding, so judge only what was drawn over.
                if (!isDifferent(plain.getPixel(x, y), want)) continue
                val got = exported.getPixel(x, y)
                drawn++
                if (isDifferent(want, got)) wrong++
                // The watermark's letters: white at 60% over the red bar.
                if (y > plain.height * 0.9 && Color.green(want) > 130) {
                    watermark++
                    watermarkError += Color.green(want) - Color.green(got)
                }
            }
            val area = plain.width * plain.height
            android.util.Log.i("Export", "drawn $drawn wrong $wrong watermark $watermark error $watermarkError")
            assertEquals(plain.width to plain.height, exported.width to exported.height)
            assertTrue("drew over only $drawn of $area pixels", drawn > area * 0.03)
            assertTrue("$wrong of $drawn drawn pixels are wrong", wrong < drawn * 0.02)
            assertTrue("found no watermark", watermark > 500)
            val error = watermarkError / watermark
            assertTrue("the watermark is off by $error of 255", kotlin.math.abs(error) < 20)
        } finally {
            input.delete()
        }
    }

    private fun MediaMetadataRetriever.frame(timeMs: Long): Bitmap =
        getFrameAtTime(timeMs * 1000, MediaMetadataRetriever.OPTION_CLOSEST)!!

    /** Fraction of pixels in the subtitle area that clearly differ between source and export. */
    private fun changedFraction(a: Bitmap, b: Bitmap): Double {
        assertEquals(a.width, b.width)
        assertEquals(a.height, b.height)
        var changed = 0
        var total = 0
        for (y in a.height * 3 / 4 until a.height step 2) for (x in a.width / 5 until a.width * 4 / 5 step 2) {
            val p = a.getPixel(x, y)
            val q = b.getPixel(x, y)
            if (isDifferent(p, q)) changed++
            total++
        }
        return changed.toDouble() / total
    }

    private fun isDifferent(p: Int, q: Int) = maxOf(
        kotlin.math.abs(Color.red(p) - Color.red(q)),
        kotlin.math.abs(Color.green(p) - Color.green(q)),
        kotlin.math.abs(Color.blue(p) - Color.blue(q)),
    ) > 90
}
