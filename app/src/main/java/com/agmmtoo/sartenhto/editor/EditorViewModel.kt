package com.agmmtoo.sartenhto.editor

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.agmmtoo.sartenhto.R
import com.agmmtoo.sartenhto.ai.AiException
import com.agmmtoo.sartenhto.ai.AiProblem
import com.agmmtoo.sartenhto.ai.AiSettings
import com.agmmtoo.sartenhto.ai.AiSettingsStore
import com.agmmtoo.sartenhto.ai.HttpTransport
import com.agmmtoo.sartenhto.ai.SourceLine
import com.agmmtoo.sartenhto.ai.SubtitleTranslator
import com.agmmtoo.sartenhto.ai.TranslationWishes
import com.agmmtoo.sartenhto.ai.Transport
import com.agmmtoo.sartenhto.export.ExportQuality
import com.agmmtoo.sartenhto.export.ExportRequest
import com.agmmtoo.sartenhto.export.ExportStatus
import com.agmmtoo.sartenhto.export.videoFileName
import com.agmmtoo.sartenhto.export.Exports
import com.agmmtoo.sartenhto.subtitle.SrtFormat
import com.agmmtoo.sartenhto.subtitle.SubtitleCue
import com.agmmtoo.sartenhto.subtitle.SubtitleStyle
import com.agmmtoo.sartenhto.subtitle.SyncPoint
import com.agmmtoo.sartenhto.subtitle.VideoLook
import com.agmmtoo.sartenhto.subtitle.Watermark
import com.agmmtoo.sartenhto.subtitle.cleanPastedSubtitles
import com.agmmtoo.sartenhto.subtitle.decodeSubtitleText
import com.agmmtoo.sartenhto.subtitle.shifted
import com.agmmtoo.sartenhto.subtitle.syncedTo
import com.agmmtoo.sartenhto.subtitle.withEndAt
import com.agmmtoo.sartenhto.subtitle.withStartAt
import java.io.IOException
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** A line and the time it should start at, for fixing drift. */
data class DriftPoint(val cueId: Long, val wantedMs: Long)

data class EditorState(
    val loading: Boolean = true,
    val history: UndoHistory<List<EditorCue>> = UndoHistory(emptyList()),
    /** What the subtitle file holds, or null if it is known to be out of date. */
    val savedCues: List<EditorCue>? = emptyList(),
    val videoUri: Uri? = null,
    val videoName: String? = null,
    val subtitlesUri: Uri? = null,
    val subtitlesName: String? = null,
    /** The line open for editing. */
    val openId: Long? = null,
    /** Lines ticked for a bulk action. */
    val checkedIds: Set<Long> = emptySet(),
    val driftPoints: Pair<DriftPoint?, DriftPoint?> = null to null,
    /** Carries over from one video to the next. */
    val look: VideoLook = VideoLook(),
) {
    val cues get() = history.present
    val unsaved get() = cues != savedCues
}

sealed interface TranslationStatus {
    data object Idle : TranslationStatus
    data class Running(val done: Int, val total: Int) : TranslationStatus
    data object Done : TranslationStatus
    data class Failed(val problem: AiProblem, val detail: String?, val done: Int, val total: Int) : TranslationStatus
}

private class PartialTranslation(val wishes: TranslationWishes, val source: List<SourceLine>) {
    val texts = mutableMapOf<Long, String>()
}

enum class ShiftScope { All, FromOpenLine, Checked }

/** All functions must be called on the main thread. */
class EditorViewModel(
    private val app: Application,
    private val drafts: DraftStore,
    private val aiStore: AiSettingsStore = AiSettingsStore(app),
    private val transport: Transport = HttpTransport,
) : ViewModel() {

    var state by mutableStateOf(EditorState())
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var videoSize by mutableStateOf(VideoSize.UNKNOWN)
        private set

    /** While true, the preview can't play. */
    var exporting by mutableStateOf(Exports.status.value is ExportStatus.Running)
        private set

    var translation by mutableStateOf<TranslationStatus>(TranslationStatus.Idle)
        private set
    private var translationJob: Job? = null
    /** What an unfinished translation already has, so that trying again doesn't pay for it twice. */
    private var translated: PartialTranslation? = null

    private val messageChannel = Channel<Int>(Channel.BUFFERED)
    /** String resources to show briefly. */
    val messages = messageChannel.receiveAsFlow()

    private var nextId = 1L

    private var visible = false

    val player: ExoPlayer = ExoPlayer.Builder(app).setHandleAudioBecomingNoisy(true).build().apply {
        addListener(object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                this@EditorViewModel.isPlaying = player.isPlaying
                this@EditorViewModel.durationMs = player.duration.coerceAtLeast(0)
                // Stopping for an export clears the player's size, but the video is still the same.
                if (player.videoSize != VideoSize.UNKNOWN) this@EditorViewModel.videoSize = player.videoSize
                refreshPosition()
            }

            override fun onPlayerError(error: PlaybackException) {
                Log.w(TAG, "Playback failed", error)
                show(R.string.error_play_video)
            }
        })
    }

    init {
        viewModelScope.launch { followExport() }
        viewModelScope.launch {
            val draft = withContext(Dispatchers.IO) { drafts.load() }
            val cues = draft.cues.withIds()
            state = state.copy(
                loading = false,
                history = UndoHistory(cues),
                savedCues = if (draft.unsaved) null else cues,
                subtitlesUri = draft.subtitlesUri,
                subtitlesName = draft.subtitlesUri?.let { displayName(it) },
                look = draft.look,
            )
            draft.videoUri?.let(::loadVideo)
            autosave()
        }
    }

    @kotlin.OptIn(FlowPreview::class)
    private suspend fun autosave() {
        snapshotFlow { currentDraft() }.debounce(500).collectLatest { draft ->
            withContext(Dispatchers.IO) { drafts.save(draft) }
        }
    }

    /** Saves the draft without waiting; for when the app may be about to stop. */
    fun saveDraftNow() {
        if (state.loading) return
        val draft = currentDraft()
        viewModelScope.launch(Dispatchers.IO) { drafts.save(draft) }
    }

    private fun currentDraft() =
        Draft(state.cues.map { it.cue }, state.videoUri, state.subtitlesUri, state.unsaved, state.look)

    // Files

    fun openVideo(uri: Uri) {
        keepAccess(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        loadVideo(uri)
    }

    private fun loadVideo(uri: Uri) {
        state = state.copy(videoUri = uri, videoName = null)
        viewModelScope.launch {
            val name = displayName(uri)
            if (state.videoUri == uri) state = state.copy(videoName = name)
        }
        videoSize = VideoSize.UNKNOWN
        player.setMediaItem(MediaItem.fromUri(uri))
        preparePlayer()
    }

    private fun preparePlayer() {
        if (visible && !exporting && player.mediaItemCount > 0) player.prepare()
    }

    /** Keeps the video open only while it can be seen, since phones can't have many open at once. */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        if (visible) preparePlayer() else player.stop()
    }

    /** Replaces the current subtitles; the caller confirms if there are unsaved changes. */
    fun openSubtitles(uri: Uri) = withFile(R.string.error_open_subtitles) {
        keepAccess(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val cues = withContext(Dispatchers.IO) {
            val bytes = app.contentResolver.openInputStream(uri)?.use { it.readNBytes(MAX_SUBTITLE_BYTES + 1) }
                ?: throw IOException("No content")
            if (bytes.size > MAX_SUBTITLE_BYTES) emptyList() else SrtFormat.parse(decodeSubtitleText(bytes))
        }.withIds()
        if (cues.isEmpty()) {
            show(R.string.error_no_subtitles)
        } else {
            replaceDocument(cues, uri, displayName(uri))
        }
    }

    fun newSubtitles() = replaceDocument(emptyList(), null, null)

    private fun replaceDocument(cues: List<EditorCue>, uri: Uri?, name: String?) {
        cancelTranslation()
        state = state.copy(
            history = UndoHistory(cues),
            savedCues = cues,
            subtitlesUri = uri,
            subtitlesName = name,
            openId = null,
            checkedIds = emptySet(),
            driftPoints = null to null,
        )
    }

    /** Writes to [uri], which becomes the file that later saves go to. */
    fun saveSubtitles(uri: Uri) = withFile(R.string.error_save) {
        val cues = state.cues
        withContext(Dispatchers.IO) {
            app.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                stream.write(SrtFormat.write(cues.map { it.cue }).encodeToByteArray())
            } ?: throw IOException("No content")
        }
        keepAccess(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        state = state.copy(savedCues = cues, subtitlesUri = uri, subtitlesName = displayName(uri))
        show(R.string.saved)
    }

    private fun withFile(@StringRes error: Int, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Document providers are other apps, and can fail with any exception type.
                Log.w(TAG, "File access failed", e)
                show(error)
            }
        }
    }

    /** Asks to still be able to use [uri] after a restart. Not every provider allows it. */
    private fun keepAccess(uri: Uri, flags: Int) {
        for (flag in listOf(flags, Intent.FLAG_GRANT_READ_URI_PERMISSION)) {
            try {
                app.contentResolver.takePersistableUriPermission(uri, flag)
                return
            } catch (e: SecurityException) {
                Log.i(TAG, "No lasting access for flags $flag")
            }
        }
    }

    private suspend fun displayName(uri: Uri): String? = withContext(Dispatchers.IO) { queryName(app, uri) }

    // Editing

    private fun edit(group: Any? = null, change: (List<EditorCue>) -> List<EditorCue>) {
        val history = state.history.edit(change(state.cues), group)
        val ids = history.present.mapTo(HashSet()) { it.id }
        state = state.copy(
            history = history,
            openId = state.openId?.takeIf { it in ids },
            checkedIds = state.checkedIds.intersect(ids),
        )
    }

    fun setText(id: Long, text: String) = edit(group = id) { cues -> cues.edited(id) { it.copy(text = text) } }

    fun setStart(id: Long, timeMs: Long) = edit { cues -> cues.edited(id) { it.withStartAt(timeMs) } }

    fun setEnd(id: Long, timeMs: Long) = edit { cues -> cues.edited(id) { it.withEndAt(timeMs) } }

    fun addCue() {
        val id = nextId++
        val timeMs = when {
            state.videoUri != null -> positionMs
            else -> (state.cues.find { it.id == state.openId } ?: state.cues.lastOrNull())?.cue?.endMs ?: 0
        }
        edit { it.withNewCue(id, timeMs) }
        state = state.copy(openId = id, checkedIds = emptySet())
    }

    fun split(id: Long, textOffset: Int?) {
        val newId = nextId++
        edit { it.withSplit(id, newId, positionMs, textOffset) }
    }

    fun mergeWithNext(id: Long) {
        val next = state.cues.getOrNull(state.cues.indexOfFirst { it.id == id } + 1) ?: return
        edit { it.withMerged(setOf(id, next.id)) }
    }

    fun mergeChecked() {
        edit { it.withMerged(state.checkedIds) }
        clearChecked()
    }

    fun delete(ids: Set<Long>) = edit { cues -> cues.filterNot { it.id in ids } }

    fun undo() = restore(state.history.undo())

    fun redo() = restore(state.history.redo())

    private fun restore(history: UndoHistory<List<EditorCue>>) {
        state = state.copy(history = history)
        edit { it } // Drops references to lines that no longer exist.
    }

    /** Replaces all lines with those in [text], as one step to undo. */
    fun applyRawText(text: String) {
        val cues = SrtFormat.parse(cleanPastedSubtitles(text))
        if (cues.isEmpty()) return show(R.string.raw_no_lines)
        val old = state.cues
        // Lines keep their identity by place, so that an open line stays open.
        edit { cues.mapIndexed { i, cue -> EditorCue(old.getOrNull(i)?.id ?: nextId++, cue) } }
        val changed = cues.indices.count { cues[it].text != old.getOrNull(it)?.cue?.text }
        // Mostly new words means a translation, and saving it must not overwrite the original.
        if (old.isNotEmpty() && changed > cues.size / 2) leaveOriginalFile(null)
    }

    /** Makes the next save ask for a new place. */
    private fun leaveOriginalFile(label: String?) {
        val name = state.subtitlesName?.substringBeforeLast('.') ?: return
        val suffix = label?.filter { it.isLetterOrDigit() || it == ' ' }?.trim()?.ifEmpty { null } ?: "translated"
        state = state.copy(subtitlesUri = null, subtitlesName = "$name ($suffix).srt")
    }

    // Translation

    var aiSettings by mutableStateOf(aiStore.settings)
        private set
    /** Goes up when a stored key or model changes, so that the screen reads them again. */
    private var aiVersion by mutableIntStateOf(0)

    fun changeAiSettings(settings: AiSettings) {
        aiSettings = settings
        aiStore.settings = settings
    }

    fun hasAiKey(): Boolean = aiVersion.let { aiStore.hasKey(aiSettings.provider) }

    fun aiModel(): String = aiVersion.let { aiStore.model(aiSettings.provider) }

    fun setAiKey(key: String?) {
        aiStore.setKey(aiSettings.provider, key?.trim()?.ifEmpty { null })
        aiVersion++
    }

    fun setAiModel(model: String) {
        aiStore.setModel(aiSettings.provider, model.trim().ifEmpty { aiSettings.provider.defaultModel })
        aiVersion++
    }

    /** @throws AiException if the provider can't say. */
    suspend fun availableModels(): List<String> = translator().models()

    private fun translator() = SubtitleTranslator(
        aiSettings.provider,
        aiStore.key(aiSettings.provider) ?: throw AiException(AiProblem.BadKey),
        aiModel(),
        transport,
    )

    fun translate() {
        if (translationJob?.isActive == true) return
        val wishes = aiSettings.wishes
        val source = state.cues.map { SourceLine(it.id, it.cue.text) }.filter { it.text.isNotBlank() }
        val kept = translated?.takeIf { it.wishes == wishes && it.source == source }
            ?: PartialTranslation(wishes, source).also { translated = it }
        translation = TranslationStatus.Running(kept.texts.size, source.size)
        translationJob = viewModelScope.launch {
            translation = try {
                translator().translate(source, kept.texts, wishes) { part ->
                    kept.texts += part
                    translation = TranslationStatus.Running(kept.texts.size, source.size)
                }
                applyTranslation(kept)
                TranslationStatus.Done
            } catch (e: AiException) {
                Log.w(TAG, "Translation failed: ${e.problem}")
                TranslationStatus.Failed(e.problem, e.detail, kept.texts.size, source.size)
            }
        }
    }

    private fun applyTranslation(done: PartialTranslation) {
        val originals = done.source.associate { it.id to it.text }
        edit { cues ->
            cues.map { line ->
                // A line that was edited in the meantime is left as the user wants it.
                val text = done.texts[line.id]?.takeIf { originals[line.id] == line.cue.text }
                if (text == null) line else line.copy(cue = line.cue.copy(text = text))
            }
        }
        translated = null
        leaveOriginalFile(done.wishes.language)
        show(R.string.translated)
    }

    /** Stops, but keeps what is done in case the user starts again. */
    fun cancelTranslation() {
        translationJob?.cancel()
        translation = TranslationStatus.Idle
    }

    fun dismissTranslation() {
        if (translation !is TranslationStatus.Running) translation = TranslationStatus.Idle
    }

    // Sync

    fun shift(deltaMs: Long, scope: ShiftScope) = edit { cues ->
        val from = cues.indexOfFirst { it.id == state.openId }
        cues.retimed { times ->
            times.shifted(deltaMs) { i ->
                when (scope) {
                    ShiftScope.All -> true
                    ShiftScope.FromOpenLine -> from in 0..i
                    ShiftScope.Checked -> cues[i].id in state.checkedIds
                }
            }
        }
    }

    /** Records that the open line should start at the playback position. */
    fun setDriftPoint(first: Boolean) {
        val point = DriftPoint(state.openId ?: return, positionMs)
        val points = state.driftPoints
        state = state.copy(driftPoints = if (first) points.copy(first = point) else points.copy(second = point))
    }

    fun fixDrift() {
        val (first, second) = state.driftPoints
        try {
            val a = first?.toSyncPoint() ?: return show(R.string.error_drift_points)
            val b = second?.toSyncPoint() ?: return show(R.string.error_drift_points)
            edit { cues -> cues.retimed { it.syncedTo(a, b) } }
            state = state.copy(driftPoints = null to null)
        } catch (e: IllegalArgumentException) {
            Log.i(TAG, "Unusable sync points", e)
            show(R.string.error_drift_points)
        }
    }

    private fun DriftPoint.toSyncPoint() =
        state.cues.find { it.id == cueId }?.let { SyncPoint(it.cue.startMs, wantedMs) }

    private fun List<EditorCue>.retimed(change: (List<SubtitleCue>) -> List<SubtitleCue>) =
        zip(change(map { it.cue })) { old, cue -> old.copy(cue = cue) }.sortedByTime()

    // Look

    fun setStyle(style: SubtitleStyle) {
        state = state.copy(look = state.look.copy(subtitles = style))
    }

    fun setWatermark(watermark: Watermark) {
        state = state.copy(look = state.look.copy(watermark = watermark))
    }

    // Export

    /** Suggested for the exported video. */
    val exportName: String
        get() {
            // Some apps hand out a number in place of the name.
            val video = state.videoName?.substringBeforeLast('.')?.takeUnless { name -> name.all { it.isDigit() } }
            return video?.let { app.getString(R.string.export_name_from_video, it) }
                ?: state.subtitlesName?.substringBeforeLast('.')
                ?: app.getString(R.string.export_default_name)
        }

    fun export(quality: ExportQuality, typedName: String = exportName) {
        val video = state.videoUri ?: return
        if (exporting) return
        val name = videoFileName(typedName) ?: videoFileName(exportName) ?: app.getString(R.string.export_default_name)
        val request = ExportRequest(video, state.cues.map { it.cue }, state.look, quality, name)
        exporting = true
        viewModelScope.launch {
            releaseDecoder()
            Exports.start(app, request)
        }
    }

    /** Phones often can't decode two large videos at once, so the preview gives way to the export. */
    @OptIn(UnstableApi::class)
    private suspend fun releaseDecoder() {
        player.stop()
        // The player handles this message after the stop, by when its decoders are gone, even if it
        // was still starting up.
        val stopped = withTimeoutOrNull(2_000) {
            suspendCancellableCoroutine { continuation ->
                player.createMessage { _, _ -> continuation.resume(Unit) }.send()
            }
        }
        if (stopped == null) Log.w(TAG, "Preview was not stopped in time")
    }

    private suspend fun followExport(): Nothing = Exports.status.collect { status ->
        val running = status is ExportStatus.Running
        val finished = exporting && !running
        exporting = running
        if (finished) preparePlayer()
    }

    // Selection

    /** Opens a line for editing and shows it in the video; null closes the open line. */
    fun open(id: Long?) {
        state = state.copy(openId = id, history = state.history.endGroup())
        val cue = state.cues.find { it.id == id }?.cue ?: return
        seekTo(cue.startMs)
    }

    fun toggleChecked(id: Long) {
        val checked = state.checkedIds
        state = state.copy(checkedIds = if (id in checked) checked - id else checked + id, openId = null)
    }

    fun clearChecked() {
        state = state.copy(checkedIds = emptySet())
    }

    // Playback

    fun togglePlay() {
        if (exporting) return
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    fun seekTo(timeMs: Long) {
        if (state.videoUri == null) return
        player.seekTo(timeMs.coerceAtLeast(0))
    }

    @OptIn(UnstableApi::class)
    fun stepFrames(count: Int) {
        player.pause()
        val frameRate = player.videoFormat?.frameRate?.takeIf { it > 0 } ?: 30f
        seekTo(positionMs + Math.round(count * 1000 / frameRate))
    }

    @OptIn(UnstableApi::class)
    fun setScrubbing(scrubbing: Boolean) = player.setScrubbingModeEnabled(scrubbing)

    fun refreshPosition() {
        positionMs = player.currentPosition
    }

    override fun onCleared() = player.release()

    private fun show(@StringRes message: Int) {
        messageChannel.trySend(message)
    }

    private fun List<SubtitleCue>.withIds() = map { EditorCue(nextId++, it) }

    companion object {
        private const val TAG = "Editor"
        private const val MAX_SUBTITLE_BYTES = 10_000_000

        val Factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY])
                EditorViewModel(app, DraftStore(app))
            }
        }
    }
}

private fun queryName(context: Context, uri: Uri): String? {
    val name = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: SecurityException) {
        Log.i("Editor", "Access to file expired", e)
        null
    }
    return name ?: uri.lastPathSegment?.substringAfterLast('/')
}
