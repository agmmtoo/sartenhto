package com.agmmtoo.sartenhto

import android.accessibilityservice.AccessibilityService
import android.content.ContentResolver
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.agmmtoo.sartenhto.editor.DraftStore
import com.agmmtoo.sartenhto.editor.EditorScreen
import com.agmmtoo.sartenhto.ai.AiProvider
import com.agmmtoo.sartenhto.ai.AiSettingsStore
import com.agmmtoo.sartenhto.ai.HttpFailure
import com.agmmtoo.sartenhto.ai.HttpReply
import com.agmmtoo.sartenhto.ai.Transport
import com.agmmtoo.sartenhto.editor.EditorViewModel
import com.agmmtoo.sartenhto.editor.TranslationStatus
import com.agmmtoo.sartenhto.export.ExportQuality
import com.agmmtoo.sartenhto.export.ExportStatus
import com.agmmtoo.sartenhto.export.Exports
import com.agmmtoo.sartenhto.subtitle.SrtFormat
import com.agmmtoo.sartenhto.subtitle.Lettering
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import com.agmmtoo.sartenhto.subtitle.TextBacking
import com.agmmtoo.sartenhto.subtitle.Watermark
import com.agmmtoo.sartenhto.ui.theme.SartenhtoTheme
import java.io.File
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val video = File(context.cacheDir, "flow.mp4")
    private val subtitles = File(context.cacheDir, "flow.srt")

    // Separate from the draft the real app uses.
    private val draftName = "test_draft_${SystemClock.elapsedRealtimeNanos()}"
    private val drafts = DraftStore(context, draftName)
    private val aiStore = AiSettingsStore(context, "$draftName.ai")
    private var transport: Transport = FakeAi { _, _, _ -> error("Unexpected request") }

    private class FakeAi(val reply: suspend FlowCollector<String>.(String, Map<String, String>, String) -> Unit) : Transport {
        override suspend fun get(url: String, headers: Map<String, String>) = error("Unexpected request")
        override fun stream(url: String, headers: Map<String, String>, body: String) = flow { reply(url, headers, body) }
    }

    private var viewModel by mutableStateOf<EditorViewModel?>(null)
    private val vm get() = viewModel!!

    @Before
    fun setUp() {
        deleteFiles()
        subtitles.writeText(
            "1\n00:00:01,000 --> 00:00:02,000\nHello there\n\n" +
                "2\n00:00:03,000 --> 00:00:04,000\nမင်္ဂလာပါ\n\n" +
                "3\n00:00:05,000 --> 00:00:06,000\nGoodbye\n",
        )
        compose.runOnUiThread {
            compose.activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        startEditor()
        compose.setContent { SartenhtoTheme { viewModel?.let { EditorScreen(it) } } }
    }

    @After
    fun tearDown() {
        Exports.dismiss()
        instrumentation.runOnMainSync { closeEditor() }
        compose.waitForIdle()
        deleteFiles()
    }

    private fun deleteFiles() {
        video.delete()
        subtitles.delete()
        File(context.filesDir, "$draftName.srt").delete()
        context.deleteSharedPreferences(draftName)
        context.deleteSharedPreferences("$draftName.ai")
    }

    private fun startEditor() = instrumentation.runOnMainSync {
        closeEditor()
        viewModel = EditorViewModel(context.applicationContext as android.app.Application, drafts, aiStore, transport)
    }

    /** Also stops autosave, which would otherwise outlive the test. */
    private fun closeEditor() {
        viewModel?.run {
            viewModelScope.cancel()
            player.release()
        }
        viewModel = null
    }

    private fun openFiles(asset: String = "clip.mp4") {
        instrumentation.context.assets.open(asset).use { source ->
            video.outputStream().use { source.copyTo(it) }
        }
        compose.waitUntil(5_000) { !vm.state.loading }
        compose.runOnUiThread {
            vm.openVideo(Uri.fromFile(video))
            vm.openSubtitles(Uri.fromFile(subtitles))
        }
        compose.waitUntil(10_000) { vm.durationMs > 0 && vm.state.cues.size == 3 }
    }

    private fun starts() = vm.state.cues.map { it.cue.startMs }
    private fun texts() = vm.state.cues.map { it.cue.text }
    private fun press(label: String) = compose.onNodeWithContentDescription(label).performClick()

    @Test
    fun editsSyncsSavesAndRestores() {
        compose.waitUntil(5_000) { !vm.state.loading }
        compose.onNodeWithText("Untitled").assertExists()
        compose.onNodeWithText("Open video").assertExists()
        compose.onNodeWithText("Open subtitles").assertExists()
        screenshot("1_empty")
        openFiles()

        // Opening a line shows it in the video.
        compose.onNodeWithText("မင်္ဂလာပါ").performClick()
        compose.waitUntil(5_000) { vm.positionMs == 3_000L }
        compose.onNodeWithContentDescription("မင်္ဂလာပါ").assertExists()
        screenshot("2_line_open")

        // Typing is undone in one step.
        compose.onNode(hasSetTextAction()).performTextReplacement("မင်္ဂ")
        compose.onNode(hasSetTextAction()).performTextReplacement("မင်္ဂလာပါ ခင်ဗျာ")
        assertEquals("မင်္ဂလာပါ ခင်ဗျာ", texts()[1])
        screenshot("2b_typing")
        press("Undo")
        assertEquals("မင်္ဂလာပါ", texts()[1])
        press("Redo")
        assertEquals("မင်္ဂလာပါ ခင်ဗျာ", texts()[1])

        // Timing from buttons and from the video.
        press("Start: Later by 0.1 s")
        assertEquals(3_100L, starts()[1])
        compose.runOnUiThread { vm.seekTo(3_600) }
        compose.waitUntil(5_000) { vm.positionMs == 3_600L }
        press("End at playback position")
        assertEquals(3_600L, vm.state.cues[1].cue.endMs)

        // Tapping the video plays it, and the keyboard has made way for the toolbar.
        compose.onNodeWithContentDescription("Sync").let { sync ->
            compose.waitUntil(5_000) { sync.isDisplayed() }
        }
        compose.runOnUiThread { vm.seekTo(3_200) }
        compose.waitUntil(5_000) { vm.positionMs == 3_200L }
        press("မင်္ဂလာပါ ခင်ဗျာ")
        compose.waitUntil(5_000) { vm.isPlaying && vm.positionMs > 3_300 }
        // Finding a node waits for the screen to settle, which would let the clip play to its end.
        compose.runOnUiThread { vm.togglePlay() }
        compose.waitUntil(5_000) { !vm.isPlaying }

        // Shift from the open line onward.
        press("Sync")
        compose.onNodeWithText("Line 2 onward").performClick()
        press("Later by 1 s")
        compose.waitForIdle()
        screenshot("3_shift")
        compose.onNodeWithText("Apply").performClick()
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Apply").fetchSemanticsNodes().isEmpty() }
        assertEquals(listOf(1_000L, 4_100L, 6_000L), starts())

        compose.onNodeWithContentDescription("Save").assertIsEnabled()
        press("Save")
        compose.waitUntil(5_000) { !vm.state.unsaved }
        compose.onNodeWithContentDescription("Save").assertIsNotEnabled()
        assertEquals(vm.state.cues.map { it.cue }, SrtFormat.parse(subtitles.readText()))

        // An unsaved edit survives closing the app.
        compose.onNode(hasSetTextAction()).performTextReplacement("draft only")
        compose.waitUntil(5_000) { drafts.load().let { it.unsaved && it.cues[1].text == "draft only" } }
        startEditor()
        compose.waitUntil(10_000) { !vm.state.loading && vm.durationMs > 0 }
        assertEquals("draft only", texts()[1])
        assertTrue(vm.state.unsaved)
    }

    @Test
    fun splitsMergesDeletesAndFixesDrift() {
        openFiles()
        compose.onNodeWithText("Hello there").performClick()
        press("Split line")
        assertEquals(listOf("Hello", "there", "မင်္ဂလာပါ", "Goodbye"), texts())
        press("Merge with next line")
        assertEquals(listOf("Hello\nthere", "မင်္ဂလာပါ", "Goodbye"), texts())
        press("Undo")
        press("Undo")

        // Bulk actions.
        compose.onNodeWithText("မင်္ဂလာပါ").performTouchInput { longClick() }
        compose.onNodeWithText("Goodbye").performClick()
        screenshot("4_selected")
        press("Delete")
        assertEquals(listOf("Hello there"), texts())
        press("Undo")

        // Drift: 1 s should be 2 s, and 5 s should be 7 s.
        for ((text, wanted, button) in listOf(
            Triple("Hello there", 2_000L, "First point: Set from video"),
            Triple("Goodbye", 7_000L, "Second point: Set from video"),
        )) {
            compose.onNodeWithText(text).performClick()
            compose.runOnUiThread { vm.seekTo(wanted) }
            compose.waitUntil(5_000) { vm.positionMs == wanted }
            press("Sync")
            compose.onNodeWithText("Fix drift").performClick()
            press(button)
            compose.waitForIdle()
            if (wanted == 7_000L) break
            pressBack()
            compose.waitUntil(5_000) { compose.onAllNodesWithText("Fix drift").fetchSemanticsNodes().isEmpty() }
            // Close the open line, so the next one is not under the toolbar.
            pressBack()
        }
        screenshot("5_drift")
        compose.onNodeWithText("Apply").performClick()
        compose.waitForIdle()
        assertEquals(listOf(2_000L, 4_500L, 7_000L), starts())
    }

    @Test
    fun seekBarStaysPutWhilePlaying() {
        openFiles()
        fun bounds() = compose.onNodeWithContentDescription("Playback position").getUnclippedBoundsInRoot()
        val start = bounds()
        for (timeMs in listOf(1_111L, 3_888L, 4_444L, 7_070L)) {
            compose.runOnUiThread { vm.seekTo(timeMs) }
            compose.waitUntil(5_000) { vm.positionMs == timeMs }
            assertEquals("at $timeMs ms", start, bounds())
        }
    }

    @Test
    fun stylesSubtitlesAndWatermarkAndRemembersThem() {
        openFiles()
        press("Style")
        press("Text color: Yellow")
        compose.onNodeWithText("Box").performScrollTo().performClick()
        screenshot("9_style")
        compose.onNodeWithText("Watermark").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("© စာတန်းထိုး")
        compose.onNodeWithContentDescription("Bottom left").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Text color: Green").performScrollTo().performClick()
        compose.onNodeWithText("Box").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Background color: White").performScrollTo().performClick()
        screenshot("10_watermark")
        val look = vm.state.look
        assertEquals(0xFFFFEB3B.toInt(), look.subtitles.lettering.textColor)
        assertEquals(TextBacking.Box, look.subtitles.lettering.backing)
        assertEquals(Watermark("© စာတန်းထိုး", column = 0, row = 2, Lettering(0xFF4CAF50.toInt(), TextBacking.Box, 0xFFFFFFFF.toInt())), look.watermark)
        assertFalse("style is not part of the subtitle file", vm.state.unsaved)

        compose.waitUntil(5_000) { drafts.load().look == look }
        startEditor()
        compose.waitUntil(10_000) { !vm.state.loading }
        assertEquals(look, vm.state.look)
    }

    @Test
    fun appliesPastedTranslationWithoutTouchingTheOriginalFile() {
        openFiles()
        val original = subtitles.readText()
        press("More")
        compose.onNodeWithText("Edit as text").performClick()
        compose.onNodeWithText("3 lines").assertExists()
        val field = compose.onNodeWithContentDescription("Subtitles as text")
        field.performTextReplacement("no subtitles here")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("No subtitles found", substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        field.performTextReplacement(
            "Sure! Here it is:\n```srt\n၁\n၀၀:၀၀:၀၁,၀၀၀ --> ၀၀:၀၀:၀၂,၀၀၀\nဟယ်လို\n\n" +
                "2\n00:00:03,000 --> 00:00:04,000\nHello\n```\nAnything else?",
        )
        compose.waitUntil(5_000) { compose.onAllNodesWithText("2 lines, but there were 3", substring = true).fetchSemanticsNodes().isNotEmpty() }
        screenshot("11_raw")
        compose.onNodeWithText("Apply").performClick()
        assertEquals(listOf("ဟယ်လို", "Hello"), texts())
        assertEquals(listOf(1_000L, 3_000L), starts())
        assertEquals("saving would overwrite the original", null, vm.state.subtitlesUri)
        assertEquals("flow (translated).srt", vm.state.subtitlesName)
        assertEquals(original, subtitles.readText())
        press("Undo")
        assertEquals(listOf("Hello there", "မင်္ဂလာပါ", "Goodbye"), texts())
    }

    @Test
    fun rawEditorHandlesAWholeFilm() {
        openFiles()
        val film = SrtFormat.write((0 until 2_000).map { SubtitleCue(it * 3_000L, it * 3_000L + 2_000, "မင်္ဂလာပါ ခင်ဗျာ\nLine number $it") })
        press("More")
        compose.onNodeWithText("Edit as text").performClick()
        val started = SystemClock.elapsedRealtime()
        compose.onNodeWithContentDescription("Subtitles as text").performTextReplacement(film)
        compose.waitUntil(20_000) { compose.onAllNodesWithText("2000 lines", substring = true).fetchSemanticsNodes().isNotEmpty() }
        val pasted = SystemClock.elapsedRealtime()
        compose.onNodeWithContentDescription("Subtitles as text").performTextInput("x")
        compose.waitForIdle()
        android.util.Log.i("Export", "film: paste ${pasted - started} ms, key ${SystemClock.elapsedRealtime() - pasted} ms")
        compose.onNodeWithText("Apply").performClick()
        compose.waitUntil(10_000) { vm.state.cues.size == 2_000 }
    }

    @Test
    fun translatesWithTheUsersOwnKeyAndWishes() {
        val requests = mutableListOf<Triple<String, Map<String, String>, String>>()
        var broken = true
        transport = FakeAi { url, headers, body ->
            requests += Triple(url, headers, body)
            if (broken) throw HttpFailure(HttpReply(401, """{"error":{"message":"Incorrect API key provided"}}"""))
            val lines = JSONObject(JSONObject(body).getString("input")).getJSONArray("lines")
            suspend fun write(text: String) =
                emit(JSONObject().put("type", "response.output_text.delta").put("delta", text).toString())
            write("{\"lines\":[")
            for (i in 0 until lines.length()) {
                kotlinx.coroutines.delay(1_500)
                write(JSONObject().put("id", i + 1).put("text", "ဘာသာပြန် ${i + 1}").toString() + ",")
            }
            emit("""{"type":"response.completed"}""")
        }
        startEditor()
        openFiles()
        val original = subtitles.readText()
        press("More")
        compose.onNodeWithText("Translate with AI").performClick()
        compose.onNodeWithText("Casual, between friends").performClick()
        compose.onNodeWithText("What to be careful about").performScrollTo().performTextReplacement("Keep Aung Aung as a name")
        compose.onNodeWithText("Translate 3 lines").assertIsNotEnabled()
        compose.onNodeWithText("OpenAI API key").performScrollTo().performTextInput("test-key-123")
        compose.onNodeWithText("Save key").performScrollTo().performClick()
        compose.onNodeWithText("OpenAI key saved").assertExists()
        screenshot("12_translate")
        assertEquals("test-key-123", aiStore.key(AiProvider.OpenAi))
        val stored = File(context.dataDir, "shared_prefs/$draftName.ai.xml")
        compose.waitUntil(5_000) { stored.exists() && "key_OpenAi" in stored.readText() }
        assertFalse("the key is readable on disk", "test-key-123" in stored.readText())

        compose.onNodeWithText("Translate 3 lines").performScrollTo().performClick()
        compose.waitUntil(5_000) { vm.translation is TranslationStatus.Failed }
        compose.onNodeWithText("didn't accept this key", substring = true).assertExists()
        assertEquals(listOf("Hello there", "မင်္ဂလာပါ", "Goodbye"), texts())

        broken = false
        compose.onNodeWithText("Try again").performClick()
        compose.waitUntil(5_000) { vm.translation is TranslationStatus.Running }
        compose.waitUntil(5_000) { compose.onAllNodesWithText("1 of 3 lines").fetchSemanticsNodes().isNotEmpty() }
        screenshot("12b_translating")
        assertEquals("the lines change together, at the end", "Hello there", texts()[0])
        compose.waitUntil(10_000) { texts() == listOf("ဘာသာပြန် 1", "ဘာသာပြန် 2", "ဘာသာပြန် 3") }
        assertEquals("times never change", listOf(1_000L, 3_000L, 5_000L), starts())
        compose.waitUntil(5_000) { compose.onAllNodesWithText("Translate with AI").fetchSemanticsNodes().isEmpty() }
        screenshot("13_translated")
        assertEquals("flow (Burmese).srt", vm.state.subtitlesName)
        assertEquals(null, vm.state.subtitlesUri)
        assertEquals(original, subtitles.readText())

        assertEquals("one refused and one for the whole file", 2, requests.size)
        val (url, headers, body) = requests.last()
        assertEquals("Bearer test-key-123", headers["Authorization"])
        assertFalse("test-key-123" in url || "test-key-123" in body)
        assertTrue("Casual, between friends" in body && "Keep Aung Aung as a name" in body)
        press("Undo")
        assertEquals(listOf("Hello there", "မင်္ဂလာပါ", "Goodbye"), texts())
    }

    @Test
    fun exports4kPortraitTo720pInGallery() {
        openFiles("portrait4k.mp4")
        allowNotifications()
        press("Export video")
        compose.onNodeWithText("Original (2160 × 3840)").assertExists()
        compose.onNodeWithText("Video name").performTextReplacement("စာတန်းထိုး: 1.mp4")
        compose.onNodeWithText("720p (smaller file)").performClick()
        // The keyboard goes away and leaves the button free.
        waitFor { compose.onNodeWithText("Export").isDisplayed() }
        SystemClock.sleep(500)
        screenshot("6_export")
        compose.onNodeWithText("Export").performClick()
        waitFor { Exports.status.value != ExportStatus.Idle }
        val saved = awaitSaved()
        try {
            compose.onNodeWithText("Watch").assertExists()
            assertEquals(2160, vm.videoSize.width)
            screenshot("8_done")
            // The preview comes back.
            compose.onNodeWithText("Done").performClick()
            waitFor { compose.runOnUiThread { !vm.exporting && vm.player.playbackState == Player.STATE_READY } }
            assertVideo(saved, 720, 1280)
            context.contentResolver.query(saved, arrayOf(MediaStore.Video.Media.DISPLAY_NAME), null, null)!!.use {
                it.moveToFirst()
                assertEquals("စာတန်းထိုး_ 1.mp4", it.getString(0))
            }
        } finally {
            context.contentResolver.delete(saved, null, null)
        }
    }

    @Test
    fun suggestsAnExportNameFromTheVideo() {
        // Before a video is open, only the subtitles can name it.
        compose.waitUntil(5_000) { !vm.state.loading }
        compose.runOnUiThread { vm.openSubtitles(Uri.fromFile(subtitles)) }
        compose.waitUntil(5_000) { vm.state.cues.size == 3 }
        assertEquals("flow", vm.exportName)
        openFiles()
        compose.waitUntil(5_000) { vm.state.videoName != null }
        assertEquals("flow (subtitled)", vm.exportName)
        // A number says nothing about the video.
        val number = File(context.cacheDir, "1000012345.mp4")
        try {
            video.copyTo(number, overwrite = true)
            compose.runOnUiThread { vm.openVideo(Uri.fromFile(number)) }
            compose.waitUntil(5_000) { vm.state.videoName == number.name }
            assertEquals("flow", vm.exportName)
        } finally {
            number.delete()
        }
    }

    @Test
    fun showsWhoMadeIt() {
        openFiles()
        press("More")
        compose.onNodeWithText("About").performClick()
        compose.onNodeWithText("Made by agmmtoo", substring = true).assertExists()
        compose.onNodeWithText("View on GitHub").assertIsEnabled()
        screenshot("15_about")
        compose.onNodeWithText("Close").performClick()
        compose.onNodeWithText("View on GitHub").assertDoesNotExist()
    }

    @Test
    fun quickExportFromTheScreen() {
        openFiles()
        allowNotifications()
        press("Export video")
        compose.onNodeWithText("Quick export").performClick()
        screenshot("14_quick")
        compose.onNodeWithText("Export").performClick()
        waitFor { Exports.status.value != ExportStatus.Idle }
        val saved = awaitSaved()
        try {
            context.contentResolver.query(saved, arrayOf(MediaStore.Video.Media.DISPLAY_NAME), null, null)!!.use {
                it.moveToFirst()
                assertEquals("flow (subtitled).mp4", it.getString(0))
            }
            compose.onNodeWithText("turn them on there", substring = true).assertExists()
        } finally {
            context.contentResolver.delete(saved, null, null)
        }
    }

    @Test
    fun closesTheVideoWhileHidden() {
        openFiles()
        fun playerState(): Int {
            var state = 0
            instrumentation.runOnMainSync { state = vm.player.playbackState }
            return state
        }
        compose.runOnUiThread { vm.seekTo(3_000) }
        waitFor { playerState() == Player.STATE_READY && vm.positionMs == 3_000L }
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        waitFor { playerState() == Player.STATE_IDLE }
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor { playerState() == Player.STATE_READY }
        assertEquals(3_000L, vm.positionMs)
    }

    @Test
    fun keepsExportingAfterLeavingTheApp() {
        openFiles("portrait4k.mp4")
        allowNotifications()
        compose.runOnUiThread { vm.export(ExportQuality.Original) }
        instrumentation.uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        waitFor { compose.activityRule.scenario.state == Lifecycle.State.CREATED }
        waitFor { Exports.status.value != ExportStatus.Idle }
        assertTrue("finished before leaving", Exports.status.value is ExportStatus.Running)
        val saved = awaitSaved()
        try {
            assertVideo(saved, 2160, 3840)
        } finally {
            context.contentResolver.delete(saved, null, null)
        }
    }

    @Test
    fun cancellingLeavesNothingBehind() {
        openFiles("portrait4k.mp4")
        allowNotifications()
        press("Export video")
        compose.onNodeWithText("Export").performClick()
        waitFor { (Exports.status.value as? ExportStatus.Running)?.let { it.progress > 0f } ?: (Exports.status.value != ExportStatus.Idle) }
        assertTrue(Exports.status.value is ExportStatus.Running)
        compose.onNodeWithText("Exporting video").assertExists()
        screenshot("7_progress")
        compose.onNodeWithText("Cancel export").performClick()
        waitFor { Exports.status.value == ExportStatus.Idle }
        assertFalse(File(context.cacheDir, "export").exists())
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "${MediaStore.Video.Media.DISPLAY_NAME} LIKE 'flow%'")
            putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
        }
        context.contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, null, query, null)!!.use {
            assertEquals(0, it.count)
        }
    }

    private fun allowNotifications() = instrumentation.uiAutomation.grantRuntimePermission(
        context.packageName, android.Manifest.permission.POST_NOTIFICATIONS,
    )

    private fun awaitSaved(): Uri {
        waitFor(60_000) { Exports.status.value !is ExportStatus.Running }
        val status = Exports.status.value
        assertTrue("$status", status is ExportStatus.Done)
        return (status as ExportStatus.Done).video
    }

    private fun assertVideo(uri: Uri, width: Int, height: Int) = MediaMetadataRetriever().use {
        it.setDataSource(context, uri)
        fun number(key: Int) = it.extractMetadata(key)!!.toInt()
        val size = listOf(
            number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH),
            number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT),
        )
        val sideways = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0
        assertEquals(listOf(width, height), if (sideways) size.reversed() else size)
        assertEquals("yes", it.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO))
        // Kept so that the picture can be checked by eye.
        File(context.getExternalFilesDir(null), "export_$height.mp4").outputStream().use { copy ->
            context.contentResolver.openInputStream(uri)!!.use { source -> source.copyTo(copy) }
        }
    }

    private fun waitFor(timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!condition()) {
            assertTrue("timed out; export is ${Exports.status.value}", SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(20)
        }
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        // The notification shade or another app may be on top; never capture those.
        val deadline = SystemClock.uptimeMillis() + 3_000
        while (instrumentation.uiAutomation.rootInActiveWindow?.packageName != context.packageName) {
            if (SystemClock.uptimeMillis() > deadline) return
            SystemClock.sleep(100)
        }
        val image = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(context.getExternalFilesDir(null), "$name.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
    }
}
