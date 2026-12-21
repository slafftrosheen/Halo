package com.halo.app.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import kotlinx.coroutines.*

@Composable internal fun OpenRouterRecognitionSettings(onOpenProvider: () -> Unit) {
    val control = remember { Graph.openRouterRecognitionControl }
    val state by control.provider.state.collectAsStateWithLifecycle()
    val mode by control.modes.mode.collectAsStateWithLifecycle()
    val revision by control.modes.profileChanges.collectAsStateWithLifecycle()
    val allowAudio = remember(mode, revision) { control.modes.audioSharingEnabled() }
    var model by remember(state.modelId) { mutableStateOf(state.modelId) }
    var expanded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(control) {
        try { withContext(Dispatchers.IO) { control.provider.refreshCredentialAvailability() } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { notice = R.string.speech_catalog_error_key }
    }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    HaloSettingsSection(uiText("OpenRouter transcription")) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(uiText("Power mode can transcribe your speech with your saved OpenRouter key. Local mode keeps recognition on this phone. Transcription is charged to your OpenRouter account."))
            if (!state.configured) Text(uiText("Add your OpenRouter key in AI services."))
            OutlinedButton(enabled = !busy, onClick = onOpenProvider) { Text(stringResource(R.string.listen_provider)) }
            if (mode != com.halo.app.ai.PrivacyMode.CLOUD) {
                val changeMode = com.halo.app.ui.components.rememberModeChangeAction()
                OutlinedButton(enabled = !busy, onClick = { changeMode(com.halo.app.ai.PrivacyMode.CLOUD) }) {
                    Text(stringResource(R.string.mode47_power_profile))
                }
            }
            val ready = state.configured && mode == com.halo.app.ai.PrivacyMode.CLOUD
            if (mode == com.halo.app.ai.PrivacyMode.CLOUD && !allowAudio) TranscriptionSharingHint()
            OutlinedButton(enabled = !busy && ready, onClick = {
                busy = true
                scope.launch {
                    try { withContext(Dispatchers.IO) { control.refresh() }; notice = null }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { notice = speechCatalogError(error) }
                    finally { busy = false }
                }
            }) { Text(uiText(if (busy) "Working..." else "Load transcription models")) }
            Box {
                OutlinedButton(enabled = !busy && state.models.isNotEmpty(), onClick = { expanded = true }) {
                    Text(state.models.firstOrNull { it.id == model }?.name ?: model ?: uiText("Choose a transcription model"))
                }
                if (expanded) SpeechCatalogPicker(uiText("Choose a transcription model"),
                    remember(state.models) { state.models.map { SpeechChoice(it.id, it.name) } }, model, { expanded = false }) {
                    model = it
                    expanded = false
                }
            }
            model?.takeIf { it.matches(Regex("[a-zA-Z0-9_.:-]+/[a-zA-Z0-9_.:-]+")) }?.let { id ->
                TextButton(onClick = { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://openrouter.ai/$id"))) }) { Text(uiText("Model details and pricing")) }
            }
            Button(enabled = !busy && ready && state.models.any { it.id == model },
                onClick = {
                    val selected = model ?: return@Button
                    val expectedRevision = control.modes.revision
                    val version = state.sourceVersion
                    busy = true
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { control.configure(selected, expectedRevision, version) }
                            notice = R.string.ui_47953e360f65
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { notice = R.string.ui_ad4a282ce8ff }
                        finally { busy = false }
                    }
                }) { Text(uiText("Use OpenRouter transcription")) }
            notice?.let { Text(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        }
    }
}
