package com.agmmtoo.sartenhto.editor

import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import com.agmmtoo.sartenhto.R
import com.agmmtoo.sartenhto.subtitle.LookRenderer
import com.agmmtoo.sartenhto.subtitle.textAt

@Composable
fun VideoPane(
    viewModel: EditorViewModel,
    onOpenVideo: () -> Unit,
    /** Always shows some text, so that its style can be judged. */
    showSample: Boolean,
    modifier: Modifier = Modifier,
) {
    if (viewModel.state.videoUri == null) {
        Box(
            modifier.height(160.dp).padding(horizontal = 16.dp)
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            Alignment.Center,
        ) {
            Button(onOpenVideo) {
                Icon(Icons.Rounded.VideoFile, null, Modifier.padding(end = ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.open_video))
            }
        }
        return
    }
    Column(if (viewModel.isPlaying) modifier.keepScreenOn() else modifier) {
        Box(Modifier.fillMaxWidth().weight(1f, fill = false).background(Color.Black), Alignment.Center) {
            VideoWithSubtitles(viewModel, showSample)
        }
        SeekBar(viewModel)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoWithSubtitles(viewModel: EditorViewModel, showSample: Boolean) {
    val size = viewModel.videoSize
    val ratio = if (size.height > 0) size.width * size.pixelWidthHeightRatio / size.height else 16f / 9f
    val context = LocalContext.current
    val look = viewModel.state.look
    val renderer = remember(look) { LookRenderer(context, look) }
    val currentText by remember(viewModel) {
        derivedStateOf { viewModel.state.cues.map { it.cue }.textAt(viewModel.positionMs) }
    }
    val text = currentText.ifBlank {
        if (!showSample) "" else viewModel.state.cues.firstOrNull { it.cue.text.isNotBlank() }?.cue?.text
            ?: stringResource(R.string.sample_text)
    }
    val playLabel = stringResource(if (viewModel.isPlaying) R.string.pause else R.string.play)
    Box(Modifier.aspectRatio(ratio).clickable(onClickLabel = playLabel, onClick = viewModel::togglePlay)) {
        PlayerSurface(viewModel.player, Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = text }) {
            drawIntoCanvas {
                renderer.draw(it.nativeCanvas, this.size.width.toInt(), this.size.height.toInt(), text)
            }
        }
        if (viewModel.exporting) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)).padding(16.dp), Alignment.Center) {
                Text(stringResource(R.string.preview_paused), color = Color.White, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun SeekBar(viewModel: EditorViewModel) {
    val duration = viewModel.durationMs
    val label = stringResource(R.string.playback_position)
    val slider = remember(duration) { SliderState(0f, 0, 0f..duration.coerceAtLeast(1).toFloat()) }
    LaunchedEffect(slider) {
        snapshotFlow { viewModel.positionMs }.collect { if (!slider.isDragging) slider.value = it.toFloat() }
    }
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        ClockText(viewModel.positionMs, duration, MaterialTheme.typography.labelLargeEmphasized)
        Slider(
            state = slider,
            onValueChange = {
                slider.value = it
                viewModel.setScrubbing(true)
                viewModel.seekTo(it.toLong())
            },
            onValueChangeFinished = { viewModel.setScrubbing(false) },
            enabled = duration > 0,
            modifier = Modifier.weight(1f).padding(horizontal = 12.dp).semantics { contentDescription = label },
        )
        ClockText(duration, duration, MaterialTheme.typography.labelLarge)
    }
}

/** A time that takes the same width whatever its digits, so that nothing beside it moves. */
@Composable
private fun ClockText(ms: Long, longestMs: Long, style: TextStyle) {
    val measurer = rememberTextMeasurer()
    val evenDigits = style.copy(fontFeatureSettings = "tnum")
    // Not every font has even-width digits, so make room for the widest one.
    val width = remember(longestMs, evenDigits, measurer) {
        val template = formatClock(longestMs)
        ('0'..'9').maxOf { digit ->
            val widest = template.map { if (it in '0'..'9') digit else it }.joinToString("")
            measurer.measure(widest, evenDigits, softWrap = false, maxLines = 1).size.width
        }
    }
    Text(
        formatClock(ms),
        Modifier.width(with(LocalDensity.current) { width.toDp() }),
        style = evenDigits,
        softWrap = false,
        maxLines = 1,
        overflow = TextOverflow.Visible,
    )
}
