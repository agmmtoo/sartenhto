package com.agmmtoo.sartenhto.editor

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import com.agmmtoo.sartenhto.R

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun EditorScreen(viewModel: EditorViewModel) {
    val state = viewModel.state
    val snackbar = remember { SnackbarHostState() }
    val resources = LocalResources.current
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var showSync by rememberSaveable { mutableStateOf(false) }
    var showStyle by rememberSaveable { mutableStateOf(false) }
    var showRaw by rememberSaveable { mutableStateOf(false) }
    var showTranslate by rememberSaveable { mutableStateOf(false) }
    var showExport by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    // What to do once the user agrees to lose unsaved changes.
    var afterDiscard by remember { mutableStateOf<(() -> Unit)?>(null) }

    val pickVideo = rememberLauncherForActivityResult(OpenDocument()) { it?.let(viewModel::openVideo) }
    val pickSubtitles = rememberLauncherForActivityResult(OpenDocument()) { it?.let(viewModel::openSubtitles) }
    val pickSaveLocation = rememberLauncherForActivityResult(CreateDocument("application/x-subrip")) {
        it?.let(viewModel::saveSubtitles)
    }
    // Not the photo picker, which hides the file's name and only knows videos in the gallery.
    val openVideo = { pickVideo.launch(arrayOf("video/*")) }
    // Few apps know the SRT type, so files have to be shown whatever type they claim to be.
    val openSubtitles = { pickSubtitles.launch(arrayOf("*/*")) }
    val saveAs = { pickSaveLocation.launch(state.subtitlesName ?: DEFAULT_FILE_NAME) }
    fun confirmDiscard(action: () -> Unit) = if (state.unsaved) afterDiscard = action else action()

    LaunchedEffect(viewModel) {
        viewModel.messages.collect { snackbar.showSnackbar(resources.getString(it)) }
    }
    LaunchedEffect(viewModel.isPlaying) {
        while (viewModel.isPlaying) withFrameNanos { viewModel.refreshPosition() }
    }
    val activity = LocalActivity.current
    LifecycleStartEffect(viewModel) {
        viewModel.setVisible(true)
        onStopOrDispose {
            // Turning the phone also stops the screen, but it is back right away.
            if (activity?.isChangingConfigurations != true) viewModel.setVisible(false)
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        viewModel.player.pause()
        viewModel.saveDraftNow()
    }
    BackHandler(state.openId != null) { viewModel.open(null) }
    BackHandler(query != null) { query = null }
    BackHandler(state.checkedIds.isNotEmpty()) { viewModel.clearChecked() }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        state.subtitlesName ?: stringResource(R.string.untitled),
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                },
                subtitle = {
                    Text(stringResource(if (state.unsaved) R.string.status_unsaved else R.string.status_saved))
                },
                actions = {
                    LabelledIconButton(Icons.AutoMirrored.Rounded.Undo, R.string.undo, state.history.canUndo, viewModel::undo)
                    LabelledIconButton(Icons.AutoMirrored.Rounded.Redo, R.string.redo, state.history.canRedo, viewModel::redo)
                    LabelledIconButton(Icons.Rounded.Save, R.string.save, state.unsaved) {
                        state.subtitlesUri?.let(viewModel::saveSubtitles) ?: saveAs()
                    }
                    LabelledIconButton(
                        Icons.Rounded.Movie,
                        R.string.export_video,
                        state.videoUri != null && state.cues.isNotEmpty(),
                    ) { showExport = true }
                    OverflowMenu(
                        R.string.open_video to openVideo,
                        R.string.open_subtitles to { confirmDiscard(openSubtitles) },
                        R.string.new_file to { confirmDiscard(viewModel::newSubtitles) },
                        R.string.save_as to saveAs,
                        R.string.search to { query = query ?: "" },
                        R.string.edit_as_text to { showRaw = true },
                        R.string.translate to { showTranslate = true },
                        R.string.about to { showAbout = true },
                    )
                },
            )
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { LoadingIndicator() }
            return@Scaffold
        }
        val video = @Composable { modifier: Modifier -> VideoPane(viewModel, openVideo, showStyle, modifier) }
        val lines = @Composable { modifier: Modifier ->
            Box(modifier) {
                Column {
                    query?.let { SearchField(it, { new -> query = new }) }
                    CueList(viewModel, query.orEmpty(), openSubtitles, Modifier.fillMaxSize())
                }
                if (!WindowInsets.isImeVisible) {
                    EditorToolbar(
                        viewModel,
                        onSync = { showSync = true },
                        onStyle = { showStyle = true },
                        Modifier.align(Alignment.BottomCenter).padding(16.dp),
                    )
                }
            }
        }
        BoxWithConstraints(
            Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
        ) {
            if (maxWidth > 600.dp && maxWidth > maxHeight) {
                Row {
                    video(Modifier.weight(1f).fillMaxHeight())
                    lines(Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column {
                    // Leaves room to edit when the keyboard is open.
                    video(Modifier.fillMaxWidth().weight(0.4f, fill = false))
                    lines(Modifier.fillMaxWidth().weight(0.6f))
                }
            }
        }
    }

    if (showSync) SyncSheet(viewModel, onDismiss = { showSync = false })
    if (showStyle) StyleSheet(viewModel, onDismiss = { showStyle = false })
    if (showRaw) RawEditor(viewModel, onClose = { showRaw = false })
    if (showTranslate) TranslateSheet(viewModel, onDismiss = { showTranslate = false })
    if (showExport) ExportSheet(viewModel, onDismiss = { showExport = false })
    if (showAbout) AboutDialog(onDismiss = { showAbout = false })
    afterDiscard?.let { action ->
        AlertDialog(
            onDismissRequest = { afterDiscard = null },
            title = { Text(stringResource(R.string.discard_title)) },
            text = { Text(stringResource(R.string.discard_text)) },
            confirmButton = {
                TextButton({ afterDiscard = null; action() }) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = {
                TextButton({ afterDiscard = null }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun EditorToolbar(viewModel: EditorViewModel, onSync: () -> Unit, onStyle: () -> Unit, modifier: Modifier) {
    val state = viewModel.state
    val hasVideo = state.videoUri != null && !viewModel.exporting
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier,
        colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
    ) {
        if (state.checkedIds.isEmpty()) {
            LabelledIconButton(Icons.Rounded.SkipPrevious, R.string.frame_back, hasVideo) { viewModel.stepFrames(-1) }
            val playing = viewModel.isPlaying
            FilledIconButton(viewModel::togglePlay, enabled = hasVideo) {
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    stringResource(if (playing) R.string.pause else R.string.play),
                )
            }
            LabelledIconButton(Icons.Rounded.SkipNext, R.string.frame_forward, hasVideo) { viewModel.stepFrames(1) }
            LabelledIconButton(Icons.Rounded.Add, R.string.add_line, onClick = viewModel::addCue)
            LabelledIconButton(Icons.Rounded.Sync, R.string.sync, state.cues.isNotEmpty(), onSync)
            LabelledIconButton(Icons.Rounded.Palette, R.string.style, onClick = onStyle)
        } else {
            LabelledIconButton(Icons.Rounded.Close, R.string.clear_selection, onClick = viewModel::clearChecked)
            Text("${state.checkedIds.size}", Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.titleMedium)
            LabelledIconButton(Icons.Rounded.Sync, R.string.sync, onClick = onSync)
            LabelledIconButton(Icons.Rounded.UnfoldLess, R.string.merge, state.checkedIds.size > 1, viewModel::mergeChecked)
            LabelledIconButton(Icons.Rounded.Delete, R.string.delete) { viewModel.delete(state.checkedIds) }
        }
    }
}

@Composable
private fun SearchField(query: String, onChange: (String?) -> Unit) {
    OutlinedTextField(
        query,
        onChange,
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        placeholder = { Text(stringResource(R.string.search)) },
        leadingIcon = { Icon(Icons.Rounded.Search, null) },
        trailingIcon = { LabelledIconButton(Icons.Rounded.Close, R.string.close) { onChange(null) } },
    )
}

@Composable
private fun OverflowMenu(vararg items: Pair<Int, () -> Unit>) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        LabelledIconButton(Icons.Rounded.MoreVert, R.string.more) { expanded = true }
        DropdownMenu(expanded, { expanded = false }) {
            for ((label, action) in items) {
                DropdownMenuItem({ Text(stringResource(label)) }, { expanded = false; action() })
            }
        }
    }
}

@Composable
fun LabelledIconButton(icon: ImageVector, label: Int, enabled: Boolean = true, onClick: () -> Unit) =
    LabelledIconButton(icon, stringResource(label), enabled, onClick)

@Composable
fun LabelledIconButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, enabled = enabled) { Icon(icon, label) }

private const val DEFAULT_FILE_NAME = "subtitles.srt"
