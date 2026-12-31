package com.agmmtoo.sartenhto.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.agmmtoo.sartenhto.R
import com.agmmtoo.sartenhto.ai.AiException
import com.agmmtoo.sartenhto.ai.AiProblem
import com.agmmtoo.sartenhto.ai.AiProvider
import com.agmmtoo.sartenhto.ai.SourceLine
import com.agmmtoo.sartenhto.ai.SubtitleTranslator
import com.agmmtoo.sartenhto.ai.TranslationWishes
import kotlinx.coroutines.launch

/** Translates all lines with the user's own AI account. Closing the sheet doesn't stop it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TranslateSheet(viewModel: EditorViewModel, onDismiss: () -> Unit) {
    val status = viewModel.translation
    val close = {
        viewModel.dismissTranslation()
        onDismiss()
    }
    LaunchedEffect(status) { if (status == TranslationStatus.Done) close() }
    ModalBottomSheet(
        close,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            Arrangement.spacedBy(16.dp),
        ) {
            when (status) {
                TranslationStatus.Idle, TranslationStatus.Done -> Settings(viewModel)
                is TranslationStatus.Running -> Running(status, viewModel::cancelTranslation)
                is TranslationStatus.Failed -> Failed(status, viewModel::translate, viewModel::dismissTranslation)
            }
        }
    }
}

@Composable
private fun Title(text: Int) = Text(stringResource(text), style = MaterialTheme.typography.headlineSmall)

@Composable
private fun Settings(viewModel: EditorViewModel) {
    val settings = viewModel.aiSettings
    val wishes = settings.wishes
    val cues = viewModel.state.cues
    val source = remember(cues) {
        cues.filter { it.cue.text.isNotBlank() }.map { SourceLine(it.id, it.cue.text) }
    }
    val lines = source.size
    fun change(new: TranslationWishes) = viewModel.changeAiSettings(settings.copy(wishes = new))

    Title(R.string.translate)
    Field(R.string.translate_to, wishes.language, singleLine = true) { change(wishes.copy(language = it)) }
    Suggestions(R.array.languages, wishes.language) { change(wishes.copy(language = it)) }
    Field(R.string.tone, wishes.tone, R.string.tone_hint, limit = 200) { change(wishes.copy(tone = it)) }
    Suggestions(R.array.tones, wishes.tone) { change(wishes.copy(tone = it)) }
    Field(R.string.notes, wishes.notes, R.string.notes_hint, limit = SubtitleTranslator.MAX_NOTES) {
        change(wishes.copy(notes = it))
    }

    Label(R.string.ai_provider)
    Choices(
        AiProvider.entries,
        settings.provider,
        { it.label },
        { viewModel.changeAiSettings(settings.copy(provider = it)) },
    )
    key(settings.provider) {
        KeyRow(viewModel, settings.provider)
        if (viewModel.hasAiKey()) ModelRow(viewModel)
    }
    val parts = remember(source) { SubtitleTranslator.parts(source) }
    Text(
        if (parts <= 1) {
            stringResource(R.string.translate_whole, source.sumOf { it.text.length })
        } else {
            stringResource(R.string.translate_parts, source.sumOf { it.text.length }, parts)
        },
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(
        stringResource(R.string.translate_privacy, settings.provider.label),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.bodyMedium,
    )
    Button(
        viewModel::translate,
        Modifier.fillMaxWidth(),
        enabled = lines > 0 && viewModel.hasAiKey() && wishes.language.isNotBlank(),
    ) { Text(stringResource(R.string.translate_start, lines)) }
}

@Composable
private fun Field(
    label: Int,
    value: String,
    hint: Int? = null,
    singleLine: Boolean = false,
    limit: Int = 100,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value,
        { onChange(it.take(limit)) },
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        supportingText = when {
            // Says why no more can be typed.
            value.length >= limit -> { { Text(stringResource(R.string.field_full, limit)) } }
            hint != null -> { { Text(stringResource(hint)) } }
            else -> null
        },
        singleLine = singleLine,
        shape = MaterialTheme.shapes.large,
    )
}

@Composable
private fun Suggestions(array: Int, chosen: String, onChoose: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in stringArrayResource(array)) {
            FilterChip(option == chosen, { onChoose(option) }, { Text(option) })
        }
    }
}

@Composable
private fun KeyRow(viewModel: EditorViewModel, provider: AiProvider) {
    val browser = LocalUriHandler.current
    if (viewModel.hasAiKey()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.ai_key_saved, provider.label), Modifier.weight(1f))
            TextButton({ viewModel.setAiKey(null) }) { Text(stringResource(R.string.ai_key_remove)) }
        }
        return
    }
    // Not rememberTextFieldState, which would write the key to disk unencrypted.
    val key = remember { TextFieldState() }
    OutlinedSecureTextField(
        key,
        Modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.ai_key, provider.label)) },
        shape = MaterialTheme.shapes.large,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ viewModel.setAiKey(key.text.toString()) }, enabled = key.text.isNotBlank()) {
            Text(stringResource(R.string.ai_key_save))
        }
        TextButton({ browser.openUri(provider.keyPage) }) { Text(stringResource(R.string.ai_key_get)) }
    }
}

@Composable
private fun ModelRow(viewModel: EditorViewModel) {
    var text by remember { mutableStateOf(viewModel.aiModel()) }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var problem by remember { mutableStateOf<AiException?>(null) }
    var loading by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun choose(model: String) {
        text = model
        viewModel.setAiModel(model)
    }
    Column {
        Field(R.string.ai_model, text, singleLine = true, onChange = ::choose)
        TextButton(
            {
                loading = true
                problem = null
                scope.launch {
                    try {
                        models = viewModel.availableModels()
                    } catch (e: AiException) {
                        problem = e
                    } finally {
                        loading = false
                    }
                }
            },
            enabled = !loading,
        ) { Text(stringResource(R.string.ai_models_load)) }
        DropdownMenu(models.isNotEmpty(), { models = emptyList() }) {
            for (model in models) {
                DropdownMenuItem({ Text(model) }, { choose(model); models = emptyList() })
            }
        }
        problem?.let { Text(stringResource(it.problem.message), color = MaterialTheme.colorScheme.error) }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Running(status: TranslationStatus.Running, onCancel: () -> Unit) {
    Title(R.string.translating)
    LinearWavyProgressIndicator({ status.done.toFloat() / status.total }, Modifier.fillMaxWidth().keepScreenOn())
    Text(stringResource(R.string.translating_progress, status.done, status.total), style = MaterialTheme.typography.titleLarge)
    Text(
        stringResource(if (status.done == 0) R.string.translating_reading else R.string.translating_writing),
        style = MaterialTheme.typography.bodyMedium,
    )
    Text(stringResource(R.string.translate_stay), style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(onCancel, Modifier.fillMaxWidth()) { Text(stringResource(R.string.cancel)) }
}

@Composable
private fun Failed(status: TranslationStatus.Failed, onRetry: () -> Unit, onChange: () -> Unit) {
    Title(R.string.translate_failed)
    Text(stringResource(status.problem.message))
    status.detail?.takeIf { it.isNotBlank() }?.let {
        Text(it.take(300), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    if (status.done > 0) Text(stringResource(R.string.translate_kept, status.done, status.total))
    // The same request would only be refused again.
    if (status.problem != AiProblem.Refused) {
        Button(onRetry, Modifier.fillMaxWidth()) { Text(stringResource(R.string.try_again)) }
    }
    OutlinedButton(onChange, Modifier.fillMaxWidth()) { Text(stringResource(R.string.translate_change)) }
}
