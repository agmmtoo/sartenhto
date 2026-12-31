package com.agmmtoo.sartenhto.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.UnfoldLess
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.agmmtoo.sartenhto.R

private const val NUDGE_MS = 100L

@Composable
fun CueList(viewModel: EditorViewModel, query: String, onOpenSubtitles: () -> Unit, modifier: Modifier = Modifier) {
    val state = viewModel.state
    if (state.cues.isEmpty()) {
        Column(
            modifier.padding(32.dp),
            Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.empty_text), textAlign = TextAlign.Center)
            Button(onOpenSubtitles) { Text(stringResource(R.string.open_subtitles)) }
        }
        return
    }

    val shown = remember(state.cues, query) {
        state.cues.withIndex().filter { query.isBlank() || it.value.cue.text.contains(query.trim(), ignoreCase = true) }
    }
    val listState = rememberLazyListState()
    val activeId by remember(viewModel) {
        derivedStateOf { viewModel.state.cues.lastOrNull { it.cue.isVisibleAt(viewModel.positionMs) }?.id }
    }
    // Follow playback, or bring a line that was just added or opened into view.
    val focusId = if (viewModel.isPlaying && state.openId == null) activeId else state.openId
    LaunchedEffect(focusId) {
        val index = shown.indexOfFirst { it.value.id == focusId }
        val fullyVisible = listState.layoutInfo.visibleItemsInfo.any {
            it.index == index && it.offset >= 0 && it.offset + it.size * 3 <= listState.layoutInfo.viewportEndOffset
        }
        if (index >= 0 && !fullyVisible) listState.animateScrollToItem(index)
    }

    LazyColumn(
        modifier,
        listState,
        // Room for the floating toolbar.
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items(shown, key = { it.value.id }) { (index, item) ->
            CueRow(
                viewModel,
                item,
                number = index + 1,
                active = item.id == activeId,
                last = index == state.cues.lastIndex,
                Modifier.animateItem(),
            )
        }
    }
}

@Composable
private fun CueRow(
    viewModel: EditorViewModel,
    item: EditorCue,
    number: Int,
    active: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
) {
    val state = viewModel.state
    val open = item.id == state.openId
    val checked = item.id in state.checkedIds
    val haptics = LocalHapticFeedback.current
    val colors = MaterialTheme.colorScheme
    val (targetColor, targetContentColor) = when {
        checked -> colors.secondaryContainer to colors.onSecondaryContainer
        open -> colors.surfaceContainerHighest to colors.onSurface
        active -> colors.primaryContainer to colors.onPrimaryContainer
        else -> colors.surfaceContainerLow to colors.onSurface
    }
    val color by animateColorAsState(targetColor)
    val contentColor by animateColorAsState(targetContentColor)
    val shape = if (open || checked) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large

    Surface(modifier.fillMaxWidth(), shape, color, contentColor) {
        Column {
            Row(
                Modifier.fillMaxWidth()
                    .clip(shape)
                    .combinedClickable(
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.toggleChecked(item.id)
                        },
                        onClick = {
                            when {
                                state.checkedIds.isNotEmpty() -> viewModel.toggleChecked(item.id)
                                open -> viewModel.open(null)
                                else -> viewModel.open(item.id)
                            }
                        },
                    )
                    .semantics { selected = checked || open }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                Arrangement.spacedBy(12.dp),
            ) {
                Text("$number", style = MaterialTheme.typography.labelLargeEmphasized)
                Column {
                    Text(
                        "${formatClock(item.cue.startMs)} – ${formatClock(item.cue.endMs)}",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    if (!open) Text(item.cue.text.ifBlank { stringResource(R.string.empty_line) })
                }
            }
            AnimatedVisibility(open) { CueEditor(viewModel, item, last) }
        }
    }
}

@Composable
private fun CueEditor(viewModel: EditorViewModel, item: EditorCue, last: Boolean) {
    val (id, cue) = item
    val hasVideo = viewModel.state.videoUri != null
    // Closing the keyboard when timing brings back the playback toolbar.
    val focus = LocalFocusManager.current
    var field by remember { mutableStateOf(TextFieldValue(cue.text, TextRange(cue.text.length))) }
    // Undo, split and merge change the text from outside the field.
    val shownField = if (field.text == cue.text) field else TextFieldValue(cue.text, TextRange(cue.text.length))

    Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp), Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            shownField,
            onValueChange = {
                field = it
                viewModel.setText(id, it.text)
            },
            Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.subtitle_text)) },
            shape = MaterialTheme.shapes.large,
        )
        TimeRow(R.string.start, R.string.set_start_now, cue.startMs, hasVideo, { viewModel.positionMs }) {
            focus.clearFocus()
            viewModel.setStart(id, it)
        }
        TimeRow(R.string.end, R.string.set_end_now, cue.endMs, hasVideo, { viewModel.positionMs }) {
            focus.clearFocus()
            viewModel.setEnd(id, it)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.End) {
            LabelledIconButton(Icons.AutoMirrored.Rounded.CallSplit, R.string.split) {
                // A cursor resting at either end means no particular place was chosen.
                viewModel.split(id, shownField.selection.start)
            }
            LabelledIconButton(Icons.Rounded.UnfoldLess, R.string.merge_with_next, !last) { viewModel.mergeWithNext(id) }
            LabelledIconButton(Icons.Rounded.Delete, R.string.delete) { viewModel.delete(setOf(id)) }
        }
    }
}

@Composable
private fun TimeRow(
    label: Int,
    nowLabel: Int,
    timeMs: Long,
    hasVideo: Boolean,
    position: () -> Long,
    onChange: (Long) -> Unit,
) {
    var typing by remember { mutableStateOf(false) }
    val name = stringResource(label)
    val nowDescription = stringResource(nowLabel)
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(name, Modifier.width(40.dp), style = MaterialTheme.typography.labelLarge)
        LabelledIconButton(Icons.Rounded.Remove, "$name: " + stringResource(R.string.earlier, "0.1 s")) { onChange(timeMs - NUDGE_MS) }
        OutlinedButton({ typing = true }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(formatClock(timeMs)) }
        LabelledIconButton(Icons.Rounded.Add, "$name: " + stringResource(R.string.later, "0.1 s")) { onChange(timeMs + NUDGE_MS) }
        FilledTonalButton(
            { onChange(position()) },
            Modifier.semantics { contentDescription = nowDescription },
            enabled = hasVideo,
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) { Text(stringResource(R.string.now)) }
    }
    if (typing) TimeDialog(name, timeMs, { typing = false }, onChange)
}

@Composable
private fun TimeDialog(title: String, timeMs: Long, onDismiss: () -> Unit, onChange: (Long) -> Unit) {
    var text by remember { mutableStateOf(formatClock(timeMs)) }
    val parsed = parseClock(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                text,
                { text = it },
                isError = parsed == null,
                singleLine = true,
                supportingText = { Text(stringResource(R.string.time_format_hint)) },
            )
        },
        confirmButton = {
            TextButton({ parsed?.let(onChange); onDismiss() }, enabled = parsed != null) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
