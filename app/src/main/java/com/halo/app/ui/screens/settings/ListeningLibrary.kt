package com.halo.app.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.design.HaloProgressPresentation
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.providers.openrouter.OpenRouterRecognitionProvider
import com.halo.providers.sherpa.stt.SherpaSpeechModelCatalog
import com.halo.providers.sherpa.stt.SherpaSpeechModelCatalog.ModelSpec
import com.halo.providers.sherpa.stt.SpeechModelTier
import java.util.Locale

internal enum class ListeningPage { DEVICE, CLOUD, TEST }

internal fun VoiceSettingsUiState.cloudListening() =
    effectiveModelId == OpenRouterRecognitionProvider.ID ||
        (effectiveModelId == null && selectedProviderId == OpenRouterRecognitionProvider.ID)

internal fun VoiceSettingsUiState.listeningOrder(): List<ModelSpec> =
    SherpaSpeechModelCatalog.recognitionModels.sortedWith(
        compareByDescending<ModelSpec> { it.id == downloadingModelId }
            .thenByDescending { it.id == effectiveModelId || it.providerId == selectedProviderId }
            .thenByDescending { (savedDownloadBytes[it.id] ?: 0L) > 0L }
            .thenByDescending { models[it.id] == true }
            .thenBy { it.expectedBytes }
    )

internal fun matchingSpeechLanguages(choices: List<LocaleOption>, query: String, locale: Locale): List<LocaleOption> {
    val term = query.trim()
    return choices.filter {
        val language = Locale.forLanguageTag(it.tag)
        term.isBlank() || it.tag.equals(term, true) || it.displayName.contains(term, true) ||
            language.getDisplayLanguage(locale).contains(term, true) ||
            language.getDisplayLanguage(Locale.ENGLISH).contains(term, true)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ListeningLanguages(options: List<LocaleOption>, current: String, onChange: (String) -> Unit, close: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val choices = options.map { if (it.tag == "auto") it.copy(displayName = uiText("Automatic")) else it }
    val filtered = matchingSpeechLanguages(choices, query, locale)
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiText("Listening language"), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = close) { HaloIcon(R.drawable.halo_ic_close, uiText("Close")) }
            }
            OutlinedTextField(query, { query = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.listen_find_language)) },
                leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(22.dp)) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                    HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.find_clear))
                } })
            if (filtered.isEmpty()) Text(stringResource(R.string.listen_no_language), Modifier.padding(vertical = 20.dp))
            key(query) {
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    items(filtered, key = { it.tag }) { item ->
                        Surface(onClick = { onChange(item.tag) }, modifier = Modifier.fillMaxWidth()
                            .semantics { selected = current == item.tag }, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(item.displayName, Modifier.weight(1f))
                                if (item.tag == current) HaloIcon(R.drawable.halo_ic_check, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListeningHeader(state: VoiceSettingsUiState, page: ListeningPage, onPage: (ListeningPage) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val current = state.effectiveModelId?.let(SherpaSpeechModelCatalog::byId)
    val cloud = state.cloudListening()
    val message = when {
        state.recognitionPhase == "Loading" -> uiText("Loading")
        cloud -> uiText("OpenRouter transcription") + " · " + uiText(state.recognitionPhase)
        current != null -> current.displayName + " · " + uiText(state.recognitionPhase)
        state.recognitionPhase == "Failed" -> stringResource(R.string.listen_try_another)
        state.models.values.any { it } -> stringResource(R.string.listen_select_installed)
        else -> stringResource(R.string.listen_need_model)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = MaterialTheme.shapes.medium, color = scheme.primaryContainer) {
            HaloIcon(if (cloud) HaloGlyph.CLOUD else HaloGlyph.LISTEN, null,
                Modifier.padding(12.dp).size(24.dp), tint = scheme.onPrimaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(uiText("Listening"), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Text(message, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ListeningPage.entries.forEach { option ->
            FilterChip(selected = page == option, enabled = !state.isTesting && !state.isDownloading,
                onClick = { onPage(option) }, label = { Text(when (option) {
                    ListeningPage.DEVICE -> uiText("On device")
                    ListeningPage.CLOUD -> uiText("Cloud")
                    ListeningPage.TEST -> stringResource(R.string.listen_test)
                }) })
        }
    }
}

@Composable
internal fun ListeningModels(
    state: VoiceSettingsUiState,
    downloadsAllowed: Boolean,
    onInstall: (String) -> Unit, onSelect: (String) -> Unit,
    onRemove: (String) -> Unit, onPause: () -> Unit,
) {
    var expandedId by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = state.isDownloading || state.isTesting
    val scheme = MaterialTheme.colorScheme
    val order = state.listeningOrder()
    Text(stringResource(R.string.directory_count, uiText("Local models"), order.size),
        Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
    Text(stringResource(R.string.listen_compare_hint), style = MaterialTheme.typography.bodySmall,
        color = scheme.onSurfaceVariant)
    order.forEach { spec ->
        key(spec.id) {
            val installed = state.models[spec.id] == true
            val selected = state.selectedProviderId == spec.providerId
            val active = state.effectiveModelId == spec.id || state.residentModelId == spec.id
            val compatible = spec.supportsLanguage(state.selectedLocale)
            val downloading = state.downloadingModelId == spec.id
            val saved = state.savedDownloadBytes[spec.id] ?: 0L
            val failed = state.failedModelId == spec.id && !installed
            val expanded = expandedId == spec.id || downloading
            val description = when {
                downloading -> uiText(if (state.verifying) "Verifying" else "Downloading")
                failed -> uiText("Failed")
                active && installed -> uiText("Downloaded · in use")
                installed && selected -> uiText("Installed · Selected")
                installed -> uiText("Installed")
                saved > 0 -> stringResource(R.string.listen_saved_part, modelFileSize(saved))
                else -> uiText(when (spec.tier) {
                    SpeechModelTier.FAST -> "Fast"
                    SpeechModelTier.BALANCED -> "Balanced · Recommended"
                    SpeechModelTier.QUALITY -> "High quality"
                    SpeechModelTier.EXPERIMENTAL -> "Experimental multilingual"
                })
            }
            Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerLow) {
                Column {
                    Surface(onClick = { expandedId = if (expanded) null else spec.id },
                        enabled = !downloading, color = scheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(spec.displayName, style = MaterialTheme.typography.titleMedium)
                                Text(modelFileSize(spec.expectedBytes) + " · " + description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = when { failed -> scheme.error; installed || saved > 0 -> scheme.primary
                                        else -> scheme.onSurfaceVariant })
                            }
                            HaloIcon(if (expanded) R.drawable.ic_halo_action_up else R.drawable.halo_ic_chevron_down,
                                contentDescription = uiText(if (expanded) "Collapse" else "Details"))
                        }
                    }
                    if (expanded) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(if (!compatible) uiText("Model does not support %1\$s", state.selectedLocale)
                            else stringResource(when (spec.tier) {
                                SpeechModelTier.FAST -> R.string.listen_fast
                                SpeechModelTier.BALANCED -> R.string.listen_balanced
                                SpeechModelTier.QUALITY -> R.string.listen_quality
                                SpeechModelTier.EXPERIMENTAL -> R.string.listen_experimental
                            }), style = MaterialTheme.typography.bodyMedium)
                        when {
                            downloading -> ListeningProgress(state, onPause)
                            !installed && !downloadsAllowed && compatible -> ModelDownloadPolicyNotice(allowed = false, inline = true)
                            !selected || !installed -> Button(
                                onClick = {
                                    if (installed) onSelect(spec.providerId) else onInstall(spec.id)
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                enabled = listeningChoiceEnabled(compatible, installed, selected, downloadsAllowed, busy)
                            ) {
                                Text(when {
                                    installed -> uiText("Select")
                                    saved > 0 -> stringResource(R.string.listen_resume)
                                    failed -> uiText("Retry")
                                    else -> uiText("Download")
                                })
                            }
                        }
                        if (installed && !active && !selected) {
                            TextButton(onClick = { onRemove(spec.id) }, enabled = !busy) {
                                Text(uiText("Remove download"), color = scheme.error)
                            }
                        } else if (installed) Text(stringResource(R.string.listen_in_use),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun ListeningProgress(state: VoiceSettingsUiState, pause: () -> Unit) {
    HaloProgressPresentation(uiText(if (state.verifying) "Verifying" else "Downloading"),
        completed = if (state.verifying) null else state.downloadedBytes, total = state.expectedBytes)
    if (state.expectedBytes > 0L) Text(modelFileSize(state.downloadedBytes) + " / " + modelFileSize(state.expectedBytes))
    if (!state.verifying) TextButton(onClick = pause) { Text(uiText("Pause download")) }
}
