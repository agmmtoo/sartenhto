package com.agmmtoo.sartenhto.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.agmmtoo.sartenhto.R
import com.agmmtoo.sartenhto.subtitle.Lettering
import com.agmmtoo.sartenhto.subtitle.SubtitleStyle
import com.agmmtoo.sartenhto.subtitle.TextBacking
import com.agmmtoo.sartenhto.subtitle.Watermark

private val COLORS = listOf(
    R.string.color_white to 0xFFFFFFFF.toInt(),
    R.string.color_yellow to 0xFFFFEB3B.toInt(),
    R.string.color_orange to 0xFFFF9800.toInt(),
    R.string.color_red to 0xFFF44336.toInt(),
    R.string.color_green to 0xFF4CAF50.toInt(),
    R.string.color_cyan to 0xFF00E5FF.toInt(),
    R.string.color_blue to 0xFF1E40AF.toInt(),
    R.string.color_black to 0xFF000000.toInt(),
)

/** Changes how subtitles and the watermark look, while the video stays in view above. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StyleSheet(viewModel: EditorViewModel, onDismiss: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(R.string.subtitles) }
    val look = viewModel.state.look
    ModalBottomSheet(
        onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
        scrimColor = Color.Transparent,
    ) {
        Column(
            Modifier.heightIn(max = LocalWindowInfo.current.containerDpSize.height * 0.45f)
                .padding(horizontal = 24.dp),
        ) {
            Choices(
                listOf(R.string.subtitles, R.string.watermark),
                tab,
                { stringResource(it) },
                { tab = it },
            )
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                Arrangement.spacedBy(16.dp),
            ) {
                if (tab == R.string.subtitles) {
                    SubtitleOptions(look.subtitles, viewModel::setStyle)
                } else {
                    WatermarkOptions(look.watermark, viewModel::setWatermark)
                }
            }
        }
    }
}

@Composable
private fun SubtitleOptions(style: SubtitleStyle, onChange: (SubtitleStyle) -> Unit) {
    LabelledSlider(R.string.size, style.size, SubtitleStyle.SIZES) { onChange(style.copy(size = it)) }
    // Sliders run left to right, so left is the top of the video.
    LabelledSlider(R.string.position_height, style.position, 0f..1f) { onChange(style.copy(position = it)) }
    LetteringOptions(style.lettering) { onChange(style.copy(lettering = it)) }
    TextButton({ onChange(SubtitleStyle()) }) { Text(stringResource(R.string.reset)) }
}

@Composable
private fun LetteringOptions(lettering: Lettering, onChange: (Lettering) -> Unit) {
    ColorRow(R.string.text_color, lettering.textColor) { onChange(lettering.copy(textColor = it)) }
    Label(R.string.backing)
    Choices(
        TextBacking.entries,
        lettering.backing,
        {
            stringResource(
                when (it) {
                    TextBacking.None -> R.string.backing_none
                    TextBacking.Outline -> R.string.backing_outline
                    TextBacking.Box -> R.string.backing_box
                },
            )
        },
        { onChange(lettering.copy(backing = it)) },
    )
    if (lettering.backing != TextBacking.None) {
        ColorRow(R.string.backing_color, lettering.backingColor) { onChange(lettering.copy(backingColor = it)) }
    }
    if (lettering.backing == TextBacking.Box) {
        LabelledSlider(R.string.box_opacity, lettering.boxOpacity, 0.1f..1f) { onChange(lettering.copy(boxOpacity = it)) }
    }
}

@Composable
private fun WatermarkOptions(mark: Watermark, onChange: (Watermark) -> Unit) {
    OutlinedTextField(
        mark.text,
        { onChange(mark.copy(text = it)) },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.watermark_text)) },
        singleLine = true,
        shape = MaterialTheme.shapes.large,
    )
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Label(R.string.position)
        PositionGrid(mark, onChange)
    }
    LabelledSlider(R.string.size, mark.size, Watermark.SIZES) { onChange(mark.copy(size = it)) }
    LabelledSlider(R.string.opacity, mark.opacity, Watermark.OPACITIES) { onChange(mark.copy(opacity = it)) }
    LetteringOptions(mark.lettering) { onChange(mark.copy(lettering = it)) }
    TextButton({ onChange(Watermark(mark.text)) }) { Text(stringResource(R.string.reset)) }
}

/** A small picture of the video with nine places to put the watermark. */
@Composable
private fun PositionGrid(mark: Watermark, onChange: (Watermark) -> Unit) {
    val columns = stringArrayResource(R.array.columns)
    val rows = stringArrayResource(R.array.rows)
    Column(
        Modifier.clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .selectableGroup(),
    ) {
        for (row in 0..2) Row {
            for (column in 0..2) {
                val selected = mark.row == row && mark.column == column
                Box(
                    Modifier.size(width = 64.dp, height = 48.dp)
                        .selectable(selected, role = Role.RadioButton) { onChange(mark.copy(row = row, column = column)) }
                        .semantics { contentDescription = "${rows[row]} ${columns[column]}" },
                    Alignment.Center,
                ) {
                    val color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                    Box(Modifier.size(if (selected) 20.dp else 8.dp).background(color, CircleShape))
                }
            }
        }
    }
}

@Composable
fun Label(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.labelLarge)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Choices(options: List<T>, chosen: T, label: @Composable (T) -> String, onChoose: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(option == chosen, { onChoose(option) }, SegmentedButtonDefaults.itemShape(i, options.size)) {
                Text(label(option), maxLines = 1)
            }
        }
    }
}

@Composable
private fun ColorRow(label: Int, chosen: Int, onChoose: (Int) -> Unit) {
    val title = stringResource(label)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(label)
        Row(Modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(8.dp)) {
            for ((name, argb) in COLORS) {
                val color = Color(argb)
                val description = "$title: ${stringResource(name)}"
                Box(
                    Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
                        .background(color)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .selectable(argb == chosen, role = Role.RadioButton) { onChoose(argb) }
                        .semantics { contentDescription = description },
                    Alignment.Center,
                ) {
                    if (argb == chosen) {
                        Icon(Icons.Rounded.Check, null, tint = if (color.luminance() > 0.4f) Color.Black else Color.White)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LabelledSlider(label: Int, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    val name = stringResource(label)
    val slider = remember { SliderState(value, 0, range) }
    // Follows changes from elsewhere, such as Reset.
    LaunchedEffect(value) { if (!slider.isDragging) slider.value = value }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(88.dp), style = MaterialTheme.typography.labelLarge)
        Slider(
            slider,
            onValueChange = {
                slider.value = it
                onChange(it)
            },
            modifier = Modifier.weight(1f).semantics { contentDescription = name },
        )
    }
}
