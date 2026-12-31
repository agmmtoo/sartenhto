package com.agmmtoo.sartenhto.editor

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.agmmtoo.sartenhto.R
import com.agmmtoo.sartenhto.export.ExportQuality
import com.agmmtoo.sartenhto.export.ExportStatus
import com.agmmtoo.sartenhto.export.Exports
import com.agmmtoo.sartenhto.export.shareIntent
import com.agmmtoo.sartenhto.export.viewIntent
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSheet(viewModel: EditorViewModel, onDismiss: () -> Unit) {
    val status by Exports.status.collectAsStateWithLifecycle()
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val dismiss = {
        Exports.dismiss()
        onDismiss()
    }
    ModalBottomSheet(dismiss, sheetState = sheet) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            when (val current = status) {
                ExportStatus.Idle -> Options(viewModel)
                is ExportStatus.Running -> Progress(current.progress)
                is ExportStatus.Done -> Done(current, dismiss)
                is ExportStatus.Failed -> {
                    Title(R.string.export_failed_title)
                    Text(stringResource(current.message))
                    Button(Exports::dismiss, Modifier.fillMaxWidth()) { Text(stringResource(R.string.try_again)) }
                }
            }
        }
    }
}

@Composable
private fun Title(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.headlineSmallEmphasized)

@Composable
private fun Options(viewModel: EditorViewModel) {
    val size = viewModel.videoSize
    val focus = LocalFocusManager.current
    var chosen by rememberSaveable { mutableStateOf(ExportQuality.Original) }
    var name by rememberSaveable { mutableStateOf(viewModel.exportName) }
    // The export runs whether or not the user wants to see notifications about it.
    val askToNotify = rememberLauncherForActivityResult(RequestPermission()) { viewModel.export(chosen, name) }

    Title(R.string.export_video)
    OutlinedTextField(
        name,
        { name = it },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.export_name)) },
        placeholder = { Text(viewModel.exportName) },
        suffix = { Text(".mp4") },
        singleLine = true,
        shape = MaterialTheme.shapes.large,
    )
    Column(Modifier.selectableGroup()) {
        for (quality in ExportQuality.availableFor(size.width, size.height)) {
            Row(
                Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large)
                    .selectable(chosen == quality, role = Role.RadioButton) {
                        chosen = quality
                        // The keyboard would cover the export button.
                        focus.clearFocus()
                    }
                    .padding(vertical = 12.dp),
                Arrangement.spacedBy(12.dp),
                Alignment.CenterVertically,
            ) {
                RadioButton(chosen == quality, onClick = null)
                Column {
                    Text(when (quality) {
                        ExportQuality.Original -> stringResource(R.string.quality_original, size.width, size.height)
                        ExportQuality.FullHd -> stringResource(R.string.quality_full_hd)
                        ExportQuality.Hd -> stringResource(R.string.quality_hd)
                        ExportQuality.Quick -> stringResource(R.string.quality_quick)
                    })
                    if (quality == ExportQuality.Quick) {
                        Text(
                            stringResource(R.string.quality_quick_details),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
    }
    Text(stringResource(R.string.export_destination), style = MaterialTheme.typography.bodyMedium)
    Button({ askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }, Modifier.fillMaxWidth(), enabled = size.width > 0) {
        Text(stringResource(R.string.export))
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Progress(progress: Float) {
    val context = LocalContext.current
    Title(R.string.exporting)
    LinearWavyProgressIndicator({ progress }, Modifier.fillMaxWidth())
    Text("${(progress * 100).roundToInt()}%", style = MaterialTheme.typography.titleLarge)
    Text(stringResource(R.string.export_leave), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton({ Exports.cancel(context) }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel_export)) }
}

@Composable
private fun Done(status: ExportStatus.Done, onClose: () -> Unit) {
    val context = LocalContext.current
    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w("Export", "No app can open the video", e)
        }
    }
    Title(R.string.export_done)
    Text(stringResource(R.string.export_location))
    if (status.quality == ExportQuality.Quick) Text(stringResource(R.string.export_quick_done))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ open(viewIntent(status.video)) }, Modifier.weight(1f)) { Text(stringResource(R.string.watch)) }
        FilledTonalButton({ open(shareIntent(status.video)) }, Modifier.weight(1f)) { Text(stringResource(R.string.share)) }
    }
    Button(onClose, Modifier.fillMaxWidth()) { Text(stringResource(R.string.done)) }
}
