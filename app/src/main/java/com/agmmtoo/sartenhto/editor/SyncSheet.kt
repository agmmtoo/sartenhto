package com.agmmtoo.sartenhto.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.agmmtoo.sartenhto.R
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncSheet(viewModel: EditorViewModel, onDismiss: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(R.string.sync_shift) }
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() } }

    ModalBottomSheet(onDismiss, sheetState = sheet) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            val tabs = listOf(R.string.sync_shift, R.string.sync_drift)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                tabs.forEachIndexed { i, label ->
                    SegmentedButton(tab == label, { tab = label }, SegmentedButtonDefaults.itemShape(i, tabs.size)) {
                        Text(stringResource(label))
                    }
                }
            }
            if (tab == R.string.sync_shift) ShiftTab(viewModel, close) else DriftTab(viewModel, close)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShiftTab(viewModel: EditorViewModel, onDone: () -> Unit) {
    val state = viewModel.state
    val openIndex = state.cues.indexOfFirst { it.id == state.openId }
    var scope by remember {
        mutableStateOf(if (state.checkedIds.isNotEmpty()) ShiftScope.Checked else ShiftScope.All)
    }
    var amountMs by remember { mutableLongStateOf(0L) }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(scope == ShiftScope.All, { scope = ShiftScope.All }, { Text(stringResource(R.string.scope_all)) })
        if (openIndex >= 0) {
            FilterChip(
                scope == ShiftScope.FromOpenLine,
                { scope = ShiftScope.FromOpenLine },
                { Text(stringResource(R.string.scope_from, openIndex + 1)) },
            )
        }
        if (state.checkedIds.isNotEmpty()) {
            FilterChip(
                scope == ShiftScope.Checked,
                { scope = ShiftScope.Checked },
                { Text(stringResource(R.string.scope_checked, state.checkedIds.size)) },
            )
        }
    }
    Text(
        formatShift(amountMs),
        Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics { contentDescription = formatShift(amountMs) },
        style = MaterialTheme.typography.displayMediumEmphasized,
        textAlign = TextAlign.Center,
    )
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        for (step in listOf(-1_000L, -100L, 100L, 1_000L)) {
            val seconds = if (abs(step) >= 1_000) "1 s" else "0.1 s"
            val description = stringResource(if (step < 0) R.string.earlier else R.string.later, seconds)
            FilledTonalButton(
                { amountMs += step },
                Modifier.weight(1f).semantics { contentDescription = description },
                contentPadding = PaddingValues(4.dp),
            ) { Text((if (step < 0) "−" else "+") + seconds.removeSuffix(" s")) }
        }
    }
    if (openIndex >= 0 && state.videoUri != null) {
        OutlinedButton({ amountMs = viewModel.positionMs - state.cues[openIndex].cue.startMs }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.line_starts_now, openIndex + 1))
        }
    }
    Button({ viewModel.shift(amountMs, scope); onDone() }, Modifier.fillMaxWidth(), enabled = amountMs != 0L) {
        Text(stringResource(R.string.apply))
    }
}

@Composable
private fun DriftTab(viewModel: EditorViewModel, onDone: () -> Unit) {
    val state = viewModel.state
    val (first, second) = state.driftPoints
    val canSet = state.openId != null && state.videoUri != null

    Text(stringResource(R.string.drift_explanation), style = MaterialTheme.typography.bodyMedium)
    DriftPointRow(R.string.drift_point_first, state, first, canSet) { viewModel.setDriftPoint(first = true) }
    DriftPointRow(R.string.drift_point_second, state, second, canSet) { viewModel.setDriftPoint(first = false) }
    Button({ viewModel.fixDrift(); onDone() }, Modifier.fillMaxWidth(), enabled = first != null && second != null) {
        Text(stringResource(R.string.apply))
    }
}

@Composable
private fun DriftPointRow(title: Int, state: EditorState, point: DriftPoint?, canSet: Boolean, onSet: () -> Unit) {
    val index = state.cues.indexOfFirst { it.id == point?.cueId }
    val name = stringResource(title)
    val set = stringResource(R.string.set_from_video)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmallEmphasized)
            Text(
                if (point == null || index < 0) {
                    stringResource(R.string.drift_not_set)
                } else {
                    stringResource(R.string.drift_point, index + 1, formatClock(point.wantedMs))
                },
            )
        }
        FilledTonalButton(onSet, Modifier.semantics { contentDescription = "$name: $set" }, enabled = canSet) { Text(set) }
    }
}

private fun formatShift(ms: Long): String {
    val sign = if (ms > 0) "+" else if (ms < 0) "−" else ""
    return sign + String.format(Locale.getDefault(), "%.3f s", abs(ms) / 1000.0)
}
