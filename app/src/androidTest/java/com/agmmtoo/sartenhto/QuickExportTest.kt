package com.agmmtoo.sartenhto

import android.media.MediaExtractor
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.agmmtoo.sartenhto.export.quickExport
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

private val ALL_TEXTS = listOf("", "မင်္ဂလာပါ", "မင်္ဂလာပါ\nHello", "Hello", "", "Bye", "")

@RunWith(AndroidJUnit4::class)
class QuickExportTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val cues = listOf(SubtitleCue(500, 1_500, "မင်္ဂလာပါ"), SubtitleCue(1_000, 2_000, "Hello"), SubtitleCue(2_500, 3_000, "Bye"))

    @Test
    fun mp4() = check("clip.mp4", repackaged = false)

    @Test
    fun turnedVideo() = check("portrait4k.mp4", repackaged = false)

    @Test
    fun withoutSound() = check("silent.mp4", repackaged = false, texts = listOf("", "မင်္ဂလာပါ")) // One second long.

    @Test
    fun mkv() = check("clip.mkv", repackaged = true)

    private fun check(asset: String, repackaged: Boolean, texts: List<String> = ALL_TEXTS) = runBlocking {
        val input = File(context.cacheDir, "quick_$asset")
        val temporary = File(context.cacheDir, "quick_temporary.mp4")
        var saved: Uri? = null
        try {
            instrumentation.context.assets.open(asset).use { source -> input.outputStream().use { source.copyTo(it) } }
            val start = System.nanoTime()
            saved = quickExport(context, Uri.fromFile(input), cues, "စမ်းသပ် $asset", temporary) {}
            Log.i("Export", "quick $asset: ${(System.nanoTime() - start) / 1_000_000} ms")
            assertEquals("repackaged", repackaged, temporary.exists())
            context.contentResolver.query(saved, arrayOf(MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.IS_PENDING), null, null)!!.use {
                it.moveToFirst()
                assertEquals("စမ်းသပ် $asset.mp4", it.getString(0))
                assertEquals(0, it.getInt(1))
            }
            // Same picture and sound, bit for bit.
            assertEquals(streams(Uri.fromFile(input)), streams(saved))
            // Players leave them off until the user, or a language setting like this one, turns them on.
            assertEquals(texts, play(saved).dropWhile { it.isEmpty() }.let { listOf("") + it })
        } finally {
            saved?.let { context.contentResolver.delete(it, null, null) }
            input.delete()
            temporary.delete()
        }
    }

    private fun streams(video: Uri): Map<String, String> {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, video, null)
        val buffer = ByteBuffer.allocate(8_000_000)
        val result = mutableMapOf<String, String>()
        for (track in 0 until extractor.trackCount) {
            val type = extractor.getTrackFormat(track).getString("mime")!!
            if (!type.startsWith("video") && !type.startsWith("audio")) continue
            extractor.selectTrack(track)
            extractor.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val digest = MessageDigest.getInstance("SHA-256")
            var count = 0
            while (true) {
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                digest.update(buffer.array(), buffer.arrayOffset(), size)
                count++
                extractor.advance()
            }
            extractor.unselectTrack(track)
            result[type] = "$count ${digest.digest().toHexString()}"
        }
        extractor.release()
        assertFalse("read nothing", result.isEmpty())
        return result
    }

    /** What a player set to Burmese subtitles shows, in order. */
    private suspend fun play(video: Uri): List<String> = withContext(Dispatchers.Main) {
        val shown = mutableListOf<String>()
        val ended = CompletableDeferred<Unit>()
        val player = ExoPlayer.Builder(context).build()
        try {
            player.addListener(object : Player.Listener {
                override fun onCues(cueGroup: CueGroup) {
                    val text = cueGroup.cues.joinToString("\n") { "${it.text}" }
                    if (shown.lastOrNull() != text) shown += text
                }

                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) ended.complete(Unit)
                }

                override fun onPlayerError(error: PlaybackException) {
                    ended.completeExceptionally(error)
                }
            })
            player.volume = 0f
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setPreferredTextLanguage("my").build()
            player.setMediaItem(MediaItem.fromUri(video))
            player.prepare()
            player.play()
            withTimeout(20_000) { ended.await() }
        } finally {
            player.release()
        }
        shown
    }
}
