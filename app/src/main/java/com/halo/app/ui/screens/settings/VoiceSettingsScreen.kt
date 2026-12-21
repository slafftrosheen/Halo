package com.halo.app.ui.screens.settings

import com.halo.app.language.uiText
import com.halo.app.R
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.halo.app.ui.design.HaloFeedbackSurface
import com.halo.app.ui.design.HaloFeedbackKind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.ui.workspace.HaloWorkspaceButton
import com.halo.app.ui.workspace.HaloWorkspaceHeader
import com.halo.app.ui.workspace.HaloWorkspaceRow
import com.halo.app.ui.workspace.HaloWorkspaceDestination
import com.halo.app.ui.workspace.HaloWorkspaceToggleRow

@Composable
fun SpeechRecognitionSettingsScreen(
    viewModel: VoiceSettingsViewModel,
    onBack: () -> Unit,
    onOpenProvider: () -> Unit = {},
    onSpeechLab: () -> Unit = {},
) {
    SettingsChildZone("Listening", onBack)
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val downloadsAllowed = modelDownloadsAllowed()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshState()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = com.halo.app.ui.design.HaloSpacing.screen, vertical = 14.dp)
    ) {
        if (!com.halo.app.ui.presence.LocalShellHaloOrb.current) HaloWorkspaceHeader(
            title = uiText("Listening"),
            subtitle = uiText("Choose how halo listens."),
            onBack = onBack
        )

        var page by rememberSaveable { mutableStateOf(ListeningPage.DEVICE) }
        var languagePicker by rememberSaveable { mutableStateOf(false) }
        var removeDownload by rememberSaveable { mutableStateOf<String?>(null) }
        val busy = uiState.isDownloading || uiState.isTesting
        val vadId = com.halo.providers.sherpa.stt.SherpaSpeechModelCatalog.SILERO_VAD_ID
        ListeningHeader(uiState, page) { page = it }
        if (languagePicker && !busy) ListeningLanguages(uiState.availableLocales, uiState.selectedLocale,
            onChange = { viewModel.selectLocale(it); languagePicker = false }, close = { languagePicker = false })
        removeDownload?.let { model ->
            val vad = model == vadId
            val name = com.halo.providers.sherpa.stt.SherpaSpeechModelCatalog.byId(model)?.displayName
            AlertDialog(onDismissRequest = { removeDownload = null },
                title = { Text(if (vad) uiText("Remove hands-free support?")
                    else stringResource(R.string.listen_remove, name.orEmpty())) },
                text = { Text(uiText(if (vad) "Halo will use basic speech activity detection. You can download hands-free support again later."
                    else "Your selected listening choice stays the same. You can download this one again later.")) },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    viewModel.removeModel(model)
                    removeDownload = null
                }) { Text(uiText("Remove download")) } },
                dismissButton = { TextButton(onClick = { removeDownload = null }) { Text(uiText("Cancel")) } })
        }

        when (page) {
            ListeningPage.DEVICE -> Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val language = uiState.availableLocales.firstOrNull { it.tag == uiState.selectedLocale }
                HaloWorkspaceRow(title = uiText("Listening language"),
                    trailingText = if (language?.tag == "auto") uiText("Automatic") else language?.displayName ?: uiState.selectedLocale,
                    enabled = !busy, onClick = { languagePicker = true })
                if (!downloadsAllowed && uiState.models.values.none { it }) {
                    ModelDownloadPolicyNotice(allowed = false)
                }
                uiState.downloadError?.let { message ->
                    HaloFeedbackSurface(uiText("Download or removal did not finish"),
                        if (message == com.halo.sdk.provider.MODEL_DOWNLOAD_BLOCKED_MESSAGE) uiText(message)
                        else stringResource(R.string.listen_recovery), kind = HaloFeedbackKind.FAILURE)
                }
                ListeningModels(uiState, downloadsAllowed, viewModel::installModel, viewModel::selectModel,
                    onRemove = { removeDownload = it }, onPause = viewModel::pauseModelDownload)
                Text(stringResource(R.string.listen_auto_hint), style = MaterialTheme.typography.bodySmall)
                if (uiState.selectedProviderId != "AUTOMATIC") {
                    OutlinedButton(onClick = { viewModel.selectModel("AUTOMATIC") }, enabled = !busy) {
                        Text(uiText("Use automatic selection"))
                    }
                }
                HaloSettingsSection(title = uiText("Hands-free listening")) {
                    Text(uiText(if (uiState.sileroInstalled) "Hands-free support downloaded" else "Basic listening available"))
                    when {
                        uiState.downloadingModelId == vadId -> ListeningProgress(uiState, viewModel::pauseModelDownload)
                        uiState.sileroInstalled -> TextButton(onClick = { removeDownload = vadId }, enabled = !busy) {
                            Text(uiText("Remove hands-free support"))
                        }
                        !downloadsAllowed -> ModelDownloadPolicyNotice(allowed = false, inline = true)
                        else -> HaloWorkspaceButton(
                            text = if (vadId in uiState.savedDownloadBytes) stringResource(R.string.listen_resume)
                                else uiText("Download hands-free support"),
                            onClick = { viewModel.installModel(vadId) }, enabled = !busy)
                    }
                }
            }
            ListeningPage.CLOUD -> OpenRouterRecognitionSettings(onOpenProvider)
            ListeningPage.TEST -> {
                VoiceCheckPanel(uiState, viewModel) {
                    page = if (uiState.cloudListening()) ListeningPage.CLOUD else ListeningPage.DEVICE
                }
                OutlinedButton(onClick = onSpeechLab, enabled = !busy) { Text(uiText("Speech Lab")) }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

/** The mic-test CTA reflects the single SpeechRecognitionProbe lease owner. */
internal enum class VoiceMicAction { START, FINISH, WAIT, DISABLED }
internal fun voiceMicAction(state: VoiceSettingsUiState): VoiceMicAction = when {
    state.isDownloading -> VoiceMicAction.DISABLED
    state.testRecording -> VoiceMicAction.FINISH
    state.isTesting -> VoiceMicAction.WAIT
    else -> VoiceMicAction.START
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceSettingsScreen(viewModel: VoiceSettingsViewModel, onBack: () -> Unit,
    onSpeechOutput: () -> Unit = {}, onSpeechRecognition: () -> Unit = {}) {
    SettingsChildZone("Voice & reading", onBack, listOf(settingsChildLink("onSpeechOutput", "Speaking", onSpeechOutput), settingsChildLink("onSpeechRecognition", "Listening", onSpeechRecognition)))
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val conversation by viewModel.conversation.collectAsStateWithLifecycle()
    val affinity by com.halo.app.di.ManualDependencyGraph.haloSpeechOutputCoordinator.session.affinity.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var detailedConversation by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (!com.halo.app.ui.presence.LocalShellHaloOrb.current) HaloWorkspaceHeader(title = uiText("Voice & reading"), subtitle = uiText("Listening, dictation and reading aloud"), onBack = onBack)
        VoiceCheckPanel(uiState, viewModel, onSpeechRecognition)
        HaloSettingsSection(title = uiText("Input")) {
            if (uiState.isInstalled) {
                Text(if (uiState.cloudListening()) uiText("OpenRouter transcription") else uiState.selectedModelName)
            }
            Text(uiText("Language: %1\$s", uiState.availableLocales.firstOrNull { it.tag == uiState.selectedLocale }?.displayName ?: uiState.selectedLocale))
            HaloWorkspaceDestination(uiText("Listening"), uiText("Choose how halo listens"), onSpeechRecognition)
        }
        HaloSettingsSection(title = uiText("Output")) {
            viewModel.synthesisRegistry?.let { registry ->
                val selected by registry.selector.ttsSelection.collectAsStateWithLifecycle()
                val provider = registry.providers.firstOrNull { it.metadata.id == selected.id }
                Text(uiText(voiceChoiceLabel(selected.id)))
                (provider as? com.halo.providers.openrouter.OpenRouterSpeechProvider)?.let { cloud ->
                    val health by cloud.state.collectAsStateWithLifecycle()
                    if (!health.configured || health.voiceId.isNullOrBlank() || health.modelId.isNullOrBlank()) {
                        Text(uiText("Setup required"))
                    } else {
                        Text(listOfNotNull(health.modelId, health.voiceId).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
                (provider as? com.halo.app.audio.KokoroSpeechProvider)?.let { local ->
                    val status by local.state.collectAsStateWithLifecycle()
                    Text(uiText(status.phase))
                    Text(uiText(if (local.multilingualInstalled()) "English and Chinese" else "English only"), style = MaterialTheme.typography.bodySmall)
                }
                (provider as? com.halo.providers.elevenlabs.tts.ElevenLabsTtsProvider)?.let { cloud ->
                    val health by cloud.state.collectAsStateWithLifecycle()
                    Text(cloud.cachedCatalogue()?.voices?.firstOrNull { it.id == cloud.voiceId() }?.name ?: uiText("Choose a voice"))
                    Text(uiText(if (!health.configured) "Setup required" else if (health.ready) "Ready" else "Configured"))
                }
            }
            HaloWorkspaceDestination(uiText("halo's voice"), uiText("Choose a voice and where to hear it"), onSpeechOutput)
        }
        val reading = com.halo.app.di.ManualDependencyGraph.readAloud
        val readSpeed by reading.speedPreference.collectAsStateWithLifecycle()
        val followWords by reading.followWords.collectAsStateWithLifecycle()
        val autoAnswers by reading.autoReadAnswers.collectAsStateWithLifecycle()
        val readingNotice by reading.preferenceNotice.collectAsStateWithLifecycle()
        HaloSettingsSection(title = uiText("Reading")) {
            readingNotice?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(.75, 1.0, 1.25, 1.5).forEach { rate ->
                    FilterChip(readSpeed == rate, { reading.speed(rate) }, { Text("${rate}×") })
                }
            }
            HaloWorkspaceToggleRow(title = uiText("Follow words"), checked = followWords, onCheckedChange = reading::setFollowWords)
            HaloWorkspaceToggleRow(title = uiText("Read new answers aloud"), checked = autoAnswers, onCheckedChange = reading::setAutoReadAnswers)
            Text(uiText("Reading follows Local / Power mode. Local uses an on-device voice; Power uses your selected voice for content allowed to be shared."),
                style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(onClick = { detailedConversation = !detailedConversation },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(if (detailedConversation) R.string.brand_voice_hide_advanced
                else R.string.brand_voice_advanced))
        }
        if (detailedConversation) {
        HaloSettingsSection(title = uiText("Conversation")) {
            HaloWorkspaceToggleRow(title = uiText("Interrupt halo when I speak"), checked = conversation.spokenInterruptionEnabled,
                onCheckedChange = { viewModel.updateConversation(conversation.copy(spokenInterruptionEnabled = it)) })
            Text(uiText("Physical controls always interrupt immediately."))
            Text(uiText("How quickly halo pauses"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                com.halo.app.audio.InterruptionSensitivity.entries.forEach { timing ->
                    FilterChip(
                        selected = conversation.interruptionSensitivity == timing,
                        onClick = { viewModel.updateConversation(conversation.copy(interruptionSensitivity = timing)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        label = { Text(uiText(when (timing) {
                            com.halo.app.audio.InterruptionSensitivity.QUICK -> "Quick · respond to short speech"
                            com.halo.app.audio.InterruptionSensitivity.NATURAL -> "Natural · allow brief acknowledgements"
                            com.halo.app.audio.InterruptionSensitivity.DELIBERATE -> "Deliberate · wait for sustained speech"
                        })) }
                    )
                }
            }
            HaloWorkspaceToggleRow(title = uiText("Start speaking early"), checked = conversation.streamingSpeechEnabled,
                onCheckedChange = { viewModel.updateConversation(conversation.copy(streamingSpeechEnabled = it)) })
            Text(uiText("Start reading complete sentences while halo is still writing."))
            Text(uiText("Spoken answer style"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                com.halo.sdk.runtime.SpokenResponseStyle.entries.forEach { style ->
                    FilterChip(
                        selected = conversation.responseStyle == style,
                        onClick = { viewModel.updateConversation(conversation.copy(responseStyle = style)) },
                        modifier = Modifier.heightIn(min = 48.dp),
                        label = { Text(uiText(style.name.lowercase().replaceFirstChar { it.uppercase() })) }
                    )
                }
            }
        }
        HaloSettingsSection(title = uiText("Routing")) {
            Text(uiText("Reply where I spoke"), Modifier.padding(16.dp))
            HaloWorkspaceToggleRow(title = uiText("Phone fallback"), checked = conversation.wearablePhoneFallback,
                onCheckedChange = viewModel::setWearablePhoneFallback)
        }

        }
    }
}

internal fun listeningChoiceEnabled(
    compatible: Boolean, installed: Boolean, selected: Boolean, downloadsAllowed: Boolean, busy: Boolean
): Boolean = compatible && !busy && (if (installed) !selected else downloadsAllowed)

/** Friendly names, never raw provider identifiers, on ordinary voice settings. */
internal fun listeningChoiceLabel(providerId: String): String = when {
    providerId == "AUTOMATIC" -> "Listening · automatic"
    providerId == "provider.openrouter.stt" -> "OpenRouter transcription"
    providerId.contains("tiny", ignoreCase = true) -> "Listening · light"
    providerId.contains("small", ignoreCase = true) -> "Listening · accurate"
    providerId.contains("base", ignoreCase = true) -> "Listening · balanced"
    providerId.endsWith("whisper_medium") -> "Whisper Medium"
    providerId.endsWith("whisper_turbo") -> "Whisper Turbo"
    else -> "Listening · multilingual"
}

internal fun voiceChoiceLabel(providerId: String?): String = when {
    providerId == null || providerId == "AUTOMATIC" -> "Automatic voice"
    providerId.contains("android", ignoreCase = true) -> "Phone's voice"
    providerId == "provider.openrouter.tts" -> "OpenRouter speech"
    providerId.contains("elevenlabs", ignoreCase = true) -> "ElevenLabs"
    providerId.contains("supertonic", ignoreCase = true) -> "Natural voices"
    else -> "Downloaded voices"
}
