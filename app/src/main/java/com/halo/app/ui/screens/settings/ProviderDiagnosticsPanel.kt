package com.halo.app.ui.screens.settings

import com.halo.app.language.uiText

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.halo.app.ai.label
import com.halo.app.ai.providerOutcomeLabel
import com.halo.app.ai.PrivacyMode
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.R
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.halo.providers.openrouter.OpenRouterSpeechProvider
import com.halo.app.audio.KokoroSpeechProvider
import com.halo.app.audio.SupertonicSpeechProvider
import com.halo.app.ai.ProviderControlRepository
import com.halo.app.ai.SpeechSynthesisRegistry
import com.halo.providers.elevenlabs.tts.ElevenLabsTtsProvider

@Composable
fun ProviderDiagnosticsPanel(control: ProviderControlRepository, speech: SpeechSynthesisRegistry) {
    val rows by control.rows.collectAsStateWithLifecycle()
    val checkGeneration = rememberProviderGenerationCheck(control)
    val bindings by control.router.roleBindings.collectAsStateWithLifecycle()
    val chatProvider by control.router.selectedProviderId.collectAsStateWithLifecycle()
    val chatModel by control.router.selectedModelId.collectAsStateWithLifecycle()
    val selection by speech.selector.ttsSelection.collectAsStateWithLifecycle()
    val sttSelection by speech.selector.sttSelection.collectAsStateWithLifecycle()
    val recognitionAvailable by com.halo.app.di.ManualDependencyGraph.speechRecognitionAvailability.collectAsStateWithLifecycle()
    val mode by Graph.privacyModes.mode.collectAsStateWithLifecycle()
    val output = Graph.haloSpeechOutputCoordinator
    val playback by output.outputTest.collectAsStateWithLifecycle()
    var previewId by remember { mutableStateOf<String?>(null) }
    val playing = playback.outcome in setOf("Preparing", "Route verified · Playing")
    DisposableEffect(output) {
        onDispose { previewId?.let { output.stopIfTransaction(it) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(uiText("AI providers"), style = MaterialTheme.typography.titleMedium)
        rows.sortedByDescending { it.selected }.forEach { row ->
            val busy = row.connection == com.halo.app.ai.ProviderConnectionState.CHECKING ||
                row.generation == com.halo.app.ai.GenerationProof.CHECKING
            val remote = row.descriptor.location == com.halo.sdk.provider.AiExecutionLocation.REMOTE
            val enabled = !busy && row.configured && (!remote || mode == PrivacyMode.CLOUD)
            HorizontalDivider()
            Text(row.descriptor.displayName + if (row.selected) " · " + uiText("Selected") else "",
                style = MaterialTheme.typography.titleSmall)
            Text(uiText(row.connection.label) + " · " + uiText(row.generation.label),
                style = MaterialTheme.typography.bodyMedium)
            Text(uiText("%1\$d cached models", row.modelCount) + " · " + row.catalogue.name.lowercase(),
                style = MaterialTheme.typography.bodySmall)
            val diagnostic = row.diagnostic
            if (diagnostic != null && diagnostic.outcome.isSetupFailure()) {
                Text(uiText(providerOutcomeLabel(diagnostic.outcome)) +
                    (diagnostic.httpStatus?.let { " · HTTP $it" } ?: ""),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error)
            } else if (row.lastError != null && diagnostic == null) {
                Text(uiText("Provider check failed. Review configuration and try again."), color = MaterialTheme.colorScheme.error)
            }
            if (remote && mode != PrivacyMode.CLOUD && row.configured) Text(stringResource(R.string.check_power_needed))
            if (row.configured) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        onClick = { control.testConnection(row.descriptor.providerId) }) { Text(uiText("Check connection")) }
                    TextButton(enabled = enabled, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        onClick = { checkGeneration(row.descriptor.providerId) }) { Text(uiText("Check answers")) }
                }
            }
        }
        Text(uiText("Selected routes"), style = MaterialTheme.typography.titleMedium)
        Text("Chat: ${rows.firstOrNull { it.descriptor.providerId == chatProvider }?.descriptor?.displayName ?: "Unset"} / ${chatModel ?: "Unset"}")
        listOf(com.halo.sdk.provider.AiModelRole.AGENTIC, com.halo.sdk.provider.AiModelRole.VISION).forEach { role ->
            val binding = bindings[role]
            Text("${role.name.lowercase().replaceFirstChar { it.uppercase() }}: ${binding?.providerId ?: binding?.selection?.name?.lowercase()?.replace('_', ' ') ?: "Automatic"} / ${binding?.modelId ?: "Default model"}")
        }
        Text(uiText("Speech input"), style = MaterialTheme.typography.titleMedium)
        Text((if (sttSelection.id == "AUTOMATIC") uiText("Automatic") else sttSelection.id) +
            " · " + uiText(if (recognitionAvailable) "Available" else "Setup required"))
        Text(uiText("Speech output"), style = MaterialTheme.typography.titleMedium)
        Text(if (selection.id == "AUTOMATIC") uiText("Automatic voice")
            else speech.providers.firstOrNull { it.metadata.id == selection.id }?.metadata?.displayName ?: selection.id)
        speech.providers.forEach { provider ->
            key(provider.metadata.id) {
                val local = provider.metadata.local
                val eleven = (provider as? ElevenLabsTtsProvider)?.state?.collectAsStateWithLifecycle()?.value
                val router = (provider as? OpenRouterSpeechProvider)?.state?.collectAsStateWithLifecycle()?.value
                val kokoro = (provider as? KokoroSpeechProvider)?.state?.collectAsStateWithLifecycle()?.value
                val packs = (provider as? SupertonicSpeechProvider)?.packs?.state?.collectAsStateWithLifecycle()?.value
                val configured = when (provider) {
                    is ElevenLabsTtsProvider -> cloudVoiceReady(mode, eleven?.configured == true, eleven?.modelId, eleven?.voiceId)
                    is OpenRouterSpeechProvider -> cloudVoiceReady(mode, router?.configured == true, router?.modelId, router?.voiceId)
                    is KokoroSpeechProvider -> kokoro?.modelVersion != null && kokoro.phase != "Missing"
                    is SupertonicSpeechProvider -> packs?.selectedPackAvailable == true && packs.audibleConfirmed
                    else -> local
                }
                HorizontalDivider()
                Text(provider.metadata.displayName, style = MaterialTheme.typography.titleSmall)
                if (!local && mode != PrivacyMode.CLOUD) Text(stringResource(R.string.check_power_needed))
                else if (!configured) Text(uiText("Setup required"))
                else if (!local) Text(stringResource(R.string.check_cloud_cost), style = MaterialTheme.typography.bodySmall)
                eleven?.errorCode?.let { Text(uiText(it.label), color = MaterialTheme.colorScheme.error) }
                if (configured) {
                    val chosen = listOfNotNull(eleven?.modelId ?: router?.modelId, eleven?.voiceId ?: router?.voiceId)
                    if (chosen.isNotEmpty()) Text(chosen.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                }
                var own by remember { mutableStateOf<String?>(null) }
                OutlinedButton(enabled = configured && !playing, onClick = {
                    own = output.testOutput(com.halo.sdk.runtime.SpeechOutputTarget.Phone, "Phone speaker",
                        phrase = "Halo voice test.", previewProviderId = provider.metadata.id,
                        previewModelId = eleven?.modelId ?: router?.modelId, previewVoiceId = eleven?.voiceId ?: router?.voiceId)
                    previewId = own
                }) { Text(uiText("Play test phrase")) }
                if (own != null && own == playback.transactionId) {
                    Text(uiText(playback.outcome), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    if (playing) TextButton(onClick = { own?.let { output.stopIfTransaction(it) } }) { Text(uiText("Stop")) }
                }
            }
        }
    }
}
