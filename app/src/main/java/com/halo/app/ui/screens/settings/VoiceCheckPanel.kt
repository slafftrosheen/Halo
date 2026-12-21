package com.halo.app.ui.screens.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.ai.PrivacyMode
import com.halo.app.ai.PrivacyModeStore
import com.halo.app.ai.OnlineFeature
import com.halo.app.ai.enabledRemoteCategories
import com.halo.app.language.uiText
import com.halo.app.ui.design.HaloFocusAction
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.sdk.provider.RemoteDataCategory
import com.halo.sdk.provider.SpeechErrorCode

private const val micPermission = Manifest.permission.RECORD_AUDIO

// Discard permission replies that outlive the test page or a change of recognizer.
internal data class ListeningTarget(val provider: String, val model: String?, val locale: String)
private data class MicRequest(val target: ListeningTarget, val revision: Long)

/** UI preflight only. The transport still checks the capture's policy revision at dispatch. */
internal fun PrivacyModeStore.audioSharingEnabled(): Boolean {
    val profile = profile(PrivacyMode.CLOUD)
    return mode.value == PrivacyMode.CLOUD && sharingAcknowledged &&
        OnlineFeature.SPEECH in profile.onlineFeatures && RemoteDataCategory.AUDIO in profile.enabledRemoteCategories()
}

@Composable
internal fun TranscriptionSharingHint() {
    val openProfile = LocalOpenDownloadSettings.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.cloud_audio_disabled), style = MaterialTheme.typography.bodyMedium)
        if (openProfile != null) OutlinedButton(onClick = openProfile) {
            Text(stringResource(R.string.mode47_power_profile))
        }
    }
}

internal fun transcriptionRecovery(code: SpeechErrorCode): Int = when (code) {
    SpeechErrorCode.NOT_CONFIGURED, SpeechErrorCode.AUTHENTICATION_FAILED -> R.string.cloud_audio_key
    SpeechErrorCode.MODEL_NOT_AVAILABLE -> R.string.cloud_audio_model
    SpeechErrorCode.INSUFFICIENT_CREDITS -> R.string.speech_catalog_error_credits
    SpeechErrorCode.NETWORK_ERROR -> R.string.speech_catalog_error_connection
    SpeechErrorCode.RATE_LIMITED -> R.string.cloud_audio_limit
    else -> R.string.mic_cloud_failure
}

internal fun VoiceSettingsUiState.testTarget(): ListeningTarget? =
    if (isInstalled && recognitionPhase != "Loading" && voiceMicAction(this) == VoiceMicAction.START)
        ListeningTarget(selectedProviderId, effectiveModelId, selectedLocale)
    else null

@Composable
internal fun VoiceCheckPanel(state: VoiceSettingsUiState, model: VoiceSettingsViewModel, setup: () -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var denied by remember { mutableStateOf(false) }
    val modes = com.halo.app.di.ManualDependencyGraph.privacyModes
    val revision by modes.profileChanges.collectAsStateWithLifecycle()
    var requested by remember { mutableStateOf<MicRequest?>(null) }
    fun stillCurrent(request: MicRequest): Boolean {
        val now = model.uiState.value
        return request.target == now.testTarget() && request.revision == modes.revision &&
            (!now.cloudListening() || modes.audioSharingEnabled())
    }
    fun hasPermission() = ContextCompat.checkSelfPermission(context, micPermission) == PackageManager.PERMISSION_GRANTED
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val target = requested
        requested = null
        denied = !granted
        if (granted && target != null && stillCurrent(target) &&
            owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.startTest()
    }
    DisposableEffect(owner, model) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    requested = null
                    model.cancelTest()
                }
                Lifecycle.Event.ON_RESUME -> if (hasPermission()) denied = false
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            model.cancelTest()
        }
    }
    VoiceCheckContent(state, denied, sharingDisabled = state.cloudListening() && !modes.audioSharingEnabled(), start = {
        val target = state.testTarget()?.let { MicRequest(it, revision) }
        if (target != null && stillCurrent(target) && requested == null) {
            if (hasPermission()) model.startTest()
            else {
                requested = target
                request.launch(micPermission)
            }
        }
    }, finish = model::finishTest, cancel = model::cancelTest, clear = model::clearTestResult,
        setup = setup, permissions = {
            context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)))
        })
}

@Composable
internal fun VoiceCheckContent(state: VoiceSettingsUiState, denied: Boolean, start: () -> Unit,
    finish: () -> Unit, cancel: () -> Unit, clear: () -> Unit, setup: () -> Unit, permissions: () -> Unit,
    sharingDisabled: Boolean = false) {
    val cloud = state.cloudListening()
    val waiting = !state.isTesting && (state.isDownloading || state.recognitionPhase == "Loading")
    val missing = !waiting && !state.isTesting && !state.isInstalled
    val action = voiceMicAction(state)
    val color = MaterialTheme.colorScheme
    val text = MaterialTheme.typography
    HaloSettingsSection(stringResource(R.string.brand_voice_try_mic)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = MaterialTheme.shapes.medium, color = color.primaryContainer) {
                HaloIcon(when {
                    state.testRecording -> HaloGlyph.RECORD
                    cloud -> HaloGlyph.CLOUD
                    else -> HaloGlyph.LISTEN
                }, null, Modifier.padding(12.dp).size(24.dp), tint = color.onPrimaryContainer)
            }
            Text(when {
                state.isDownloading -> uiText("Downloading")
                waiting -> uiText("Loading")
                missing && cloud -> stringResource(R.string.mic_cloud_setup)
                missing && state.models.values.any { it } -> stringResource(R.string.listen_select_installed)
                missing -> stringResource(R.string.listen_need_model)
                state.testRecording -> stringResource(R.string.mic_speak_now)
                action == VoiceMicAction.WAIT -> stringResource(R.string.brand_voice_recognizing)
                cloud -> stringResource(R.string.listen_cloud_notice)
                else -> stringResource(R.string.brand_voice_mic_explanation)
            }, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                style = text.bodyMedium, color = color.onSurfaceVariant)
        }
        if (waiting || action == VoiceMicAction.WAIT) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else if (missing) {
            HaloFocusAction(uiText(if (cloud) "OpenRouter transcription" else "Listening"),
                if (cloud) HaloGlyph.CLOUD else HaloGlyph.MODEL, true, setup)
        } else if (sharingDisabled && !state.isTesting) {
            TranscriptionSharingHint()
        } else {
            if (denied && !state.isTesting) {
                Text(stringResource(R.string.brand_voice_mic_denied), style = text.bodyMedium)
                OutlinedButton(onClick = permissions) { Text(uiText("Open Android app settings")) }
            }
            if (action == VoiceMicAction.FINISH) {
                HaloFocusAction(stringResource(R.string.brand_voice_finish), HaloGlyph.STOP, true, finish)
            } else {
                HaloFocusAction(stringResource(R.string.brand_voice_start_test),
                    HaloGlyph.LISTEN, state.testTarget() != null, start)
            }
        }
        if (state.isTesting) TextButton(onClick = cancel) { Text(uiText("Cancel test")) }
        else state.testResult?.let { result ->
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
                when (result) {
                    is MicCheckResult.Heard -> {
                        Text(stringResource(R.string.mic_heard), style = text.labelLarge, color = color.primary)
                        Text(result.text, style = text.bodyLarge)
                    }
                    MicCheckResult.Unclear -> Text(stringResource(R.string.mic_unclear))
                    MicCheckResult.Blocked -> if (!sharingDisabled) Text(stringResource(R.string.cloud_audio_blocked))
                    is MicCheckResult.ServiceError -> {
                        Text(stringResource(if (cloud) transcriptionRecovery(result.code)
                            else R.string.mic_local_failure), color = color.error)
                        if (cloud) TextButton(onClick = setup) { Text(uiText("OpenRouter transcription")) }
                    }
                    MicCheckResult.Failed -> Text(stringResource(if (cloud) R.string.mic_cloud_failure
                        else R.string.mic_local_failure), color = color.error)
                }
                TextButton(onClick = clear) { Text(stringResource(R.string.mic_clear)) }
            }
        }
    }
}
