package com.agmmtoo.sartenhto.editor

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.agmmtoo.sartenhto.R
import com.agmmtoo.sartenhto.subtitle.SrtFormat
import com.agmmtoo.sartenhto.subtitle.cleanPastedSubtitles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Shows all subtitles as SRT text, to edit by hand or to take to another app and back. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RawEditor(viewModel: EditorViewModel, onClose: () -> Unit) {
    val before = remember { viewModel.state.cues.map { it.cue } }
    val field = rememberTextFieldState(remember { SrtFormat.write(before).replace("\r\n", "\n") })
    var lineCount by remember { mutableStateOf(before.size) }
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(field) {
        snapshotFlow { field.text.toString() }.collectLatest { text ->
            delay(200) // While typing, only count once it pauses.
            lineCount = withContext(Dispatchers.Default) { SrtFormat.parse(cleanPastedSubtitles(text)).size }
        }
    }

    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.edit_as_text)) },
                    navigationIcon = { LabelledIconButton(Icons.Rounded.Close, R.string.close, onClick = onClose) },
                    actions = {
                        Button(
                            {
                                viewModel.applyRawText(field.text.toString())
                                onClose()
                            },
                            Modifier.padding(end = 8.dp),
                            enabled = lineCount > 0,
                        ) { Text(stringResource(R.string.apply)) }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier.fillMaxSize().padding(padding).imePadding().padding(horizontal = 16.dp),
                Arrangement.spacedBy(8.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        {
                            val text = field.text.toString()
                            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("SRT", text))) }
                        },
                    ) { Text(stringResource(R.string.raw_copy)) }
                    FilledTonalButton(
                        {
                            scope.launch {
                                val clip = clipboard.getClipEntry()?.clipData?.takeIf { it.itemCount > 0 }
                                val text = clip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (text.isNotBlank()) field.setTextAndPlaceCursorAtEnd(text)
                            }
                        },
                    ) { Text(stringResource(R.string.raw_paste)) }
                }
                val wrong = lineCount != before.size && before.isNotEmpty() || lineCount == 0
                Text(
                    when {
                        lineCount == 0 -> stringResource(R.string.raw_no_lines)
                        wrong -> stringResource(R.string.raw_different, lineCount, before.size)
                        else -> stringResource(R.string.raw_same, lineCount)
                    },
                    color = if (wrong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                val label = stringResource(R.string.raw_text)
                OutlinedTextField(
                    field,
                    Modifier.fillMaxWidth().weight(1f).padding(bottom = 16.dp).semantics { contentDescription = label },
                    shape = MaterialTheme.shapes.large,
                )
            }
        }
    }
}
