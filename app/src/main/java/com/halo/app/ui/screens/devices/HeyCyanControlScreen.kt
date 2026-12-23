package com.halo.app.ui.screens.devices

import com.halo.app.ui.presence.BindShellChildPage
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.icons.HaloGlyph
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.audio.HeyCyanAudioPairingState
import com.halo.app.capture.WearableCaptureStatus
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloActionStyle
import com.halo.app.ui.workspace.*
import com.halo.drivers.heycyan.protocol.AudioRecordingState
import com.halo.drivers.heycyan.protocol.VideoRecordingState
import com.halo.sdk.runtime.embodiment.SessionState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

@Composable
fun HeyCyanControlScreen(deviceId: String, viewModel: DevicesViewModel, onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pairing by viewModel.audioPairingState.collectAsStateWithLifecycle()
    val previewQuality by viewModel.thumbnailQuality.collectAsStateWithLifecycle()
    val mediaFlow = remember(viewModel) {
        viewModel.mediaCoordinator()?.state ?: MutableStateFlow(WearableCaptureStatus())
    }
    val media by mediaFlow.collectAsStateWithLifecycle()
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        viewModel.onAudioAssociationResult(it.resultCode, it.data)
    }
    LaunchedEffect(deviceId) {
        viewModel.restoreAudioAssociation(deviceId)
        viewModel.audioConfirmationRequests.collect { launcher.launch(IntentSenderRequest.Builder(it).build()) }
    }
    val scope = rememberCoroutineScope()
    var reviewing by remember(deviceId) { mutableStateOf(false) }
    var chooseOriginal by rememberSaveable(deviceId) { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(chooseOriginal) { chooseOriginal = false }
    var reviewFailed by remember(deviceId) { mutableStateOf(false) }
    var audioChoices by remember(deviceId) { mutableStateOf<List<com.halo.app.audio.BondedAudioChoice>?>(null) }
    val device = state.devices.find { it.id == deviceId }
    val captureReady = device?.sessionState == SessionState.READY && device.hasLiveGlasses
    val session by com.halo.app.di.ManualDependencyGraph.haloSpeechOutputCoordinator.session.state.collectAsStateWithLifecycle()
    val wifi by (viewModel.mediaCoordinator()?.fileWifiState ?: remember {
        MutableStateFlow(com.halo.drivers.heycyan.wifi.WifiConnectionState.DISCONNECTED)
    }).collectAsStateWithLifecycle()
    val timer by viewModel.clipTimer.state.collectAsStateWithLifecycle()
    val clip = timer?.takeIf { it.owner == deviceId }
    var duration by remember(deviceId, captureReady) { mutableIntStateOf(0) }
    val scopedMedia = media.takeIf { it.deviceId == deviceId } ?: WearableCaptureStatus()
    val recording = clip?.active == true || device?.videoState == VideoRecordingState.RECORDING ||
        device?.audioState == AudioRecordingState.RECORDING
    val shellHosted = BindShellChildPage(device?.name ?: uiText("My glasses"), onBack, objectId = deviceId.takeIf { it.matches(Regex("[0-9A-Fa-f]{2}(:[0-9A-Fa-f]{2}){5}")) }, titleIsSource = true,
        sourceIdentity = "$deviceId:${device?.sessionState}:$reviewing:${scopedMedia.busy}:$recording",
        defaultDisabledActionReason = androidx.compose.ui.res.stringResource(when {
            !captureReady -> com.halo.app.R.string.action_connect_first
            scopedMedia.busy || recording -> com.halo.app.R.string.action_wait
            else -> com.halo.app.R.string.action_close_review
        }),
        actions = listOf(ShellPageAction("glasses.refresh", "Refresh media counts", HaloGlyph.CAMERA,
            captureReady && !scopedMedia.busy && !reviewing && !recording) { viewModel.refreshMedia(deviceId) }))
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
        .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (!shellHosted) HaloWorkspaceHeader(device?.name ?: uiText("My glasses"), onBack = onBack)
        if (chooseOriginal) {
            TextButton(onClick = { chooseOriginal = false }) { Text(uiText("Back")) }
            DeviceFilesPanel(deviceId, captureReady, device?.glassBattery) { chooseOriginal = false }
        } else GlassesControlsContent(device, pairing,
            media.takeIf { it.deviceId == deviceId } ?: WearableCaptureStatus(),
            channels = {
                GlassesChannels(deviceId, captureReady, session, wifi, scopedMedia, reviewing, reviewFailed)
            },
            onConnect = {
                if (device?.sessionState in setOf(SessionState.READY, SessionState.CONNECTED,
                        SessionState.HANDSHAKE, SessionState.CAPABILITY_SYNC, SessionState.STATE_SYNC,
                        SessionState.CONNECTING)) viewModel.disconnectDevice(deviceId)
                else viewModel.connectDevice(deviceId)
            },
            onPhoto = { viewModel.takePhoto(deviceId) },
            onVideo = {
                if (device?.videoState == VideoRecordingState.RECORDING) viewModel.stopVideo(deviceId)
                else if (duration != 0) viewModel.timedClip(deviceId, duration, true)
                else viewModel.startVideo(deviceId)
            },
            onAudio = {
                if (device?.audioState == AudioRecordingState.RECORDING) viewModel.stopAudioRecording(deviceId)
                else if (duration != 0) viewModel.timedClip(deviceId, duration, false)
                else viewModel.startAudioRecording(deviceId)
            },
            onReviewPhoto = { chooseOriginal = true },
            onQuickPreview = {
                if (!reviewing) {
                    reviewing = true; reviewFailed = false
                    scope.launch {
                        try { reviewFailed = viewModel.capturePhotoForReview(deviceId).isFailure }
                        finally { reviewing = false }
                    }
                }
            },
            onRefresh = { viewModel.refreshMedia(deviceId) },
            onRefreshInfo = { viewModel.refreshGlassesInfo(deviceId) },
            onConnectAudio = { audioChoices = viewModel.bondedAudioChoices() },
            onAutoConnect = { viewModel.toggleAutoConnect(deviceId, it) },
            onForget = { viewModel.forgetDevice(deviceId); onBack() },
            reviewing = reviewing, reviewFailed = reviewFailed,
            previewSettings = {
                var level by remember(deviceId, previewQuality) { mutableFloatStateOf(previewQuality.toFloat()) }
                val label = androidx.compose.ui.res.stringResource(com.halo.app.R.string.a2_preview_level, kotlin.math.round(level).toInt())
                Text(label)
                Slider(value = level, onValueChange = { level = it }, steps = 4, valueRange = 0f..5f,
                    onValueChangeFinished = { viewModel.setThumbnailQuality(kotlin.math.round(level).toInt()) },
                    enabled = captureReady && !reviewing && !scopedMedia.busy,
                    modifier = Modifier.semantics { contentDescription = label })
            },
            files = {
                GlassesSyncSummary(deviceId)
                DeviceFilesPanel(deviceId, captureReady && !reviewing && !recording, device?.glassBattery)
            },
            clip = clip, duration = duration, onDuration = { duration = it },
            preview = { enabled -> com.halo.app.wearables.GlassesLivePanel(deviceId, enabled) },
            preferences = { enabled ->
                GlassesPreferencesPanel(deviceId, enabled, { viewModel.readPreferences(deviceId) }) { seen, setting, target ->
                    viewModel.changePreference(deviceId, seen, setting, target)
                }
            },
            clock = { enabled -> GlassesClockControl(deviceId, enabled) { viewModel.clockRequest(deviceId) } },
            companionTools = { enabled -> GlassesCompanionTools(enabled) },
            controls = {
                if (device?.hasLiveGlasses == true && device.sessionState == SessionState.READY) {
                    AccessoryControlsPanel(com.halo.app.di.ManualDependencyGraph.hostGraph.heyCyanHost.controlEndpointId)
                } else Text(uiText("Connect these glasses to change their buttons."))
            })
        Spacer(Modifier.height(16.dp))
    }
    audioChoices?.let { choices ->
        AlertDialog(onDismissRequest = { audioChoices = null },
            title = { Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.a2_audio_choose)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.a2_audio_choose_help))
                Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                    choices.forEach { choice -> TextButton(onClick = {
                        audioChoices = null; viewModel.connectAudio(deviceId, choice.address)
                    }, modifier = Modifier.fillMaxWidth()) {
                        Column { Text(choice.name); Text(choice.address, style = MaterialTheme.typography.bodySmall) }
                    } }
                }
                TextButton(onClick = { audioChoices = null; viewModel.connectAudio(deviceId) }) {
                    Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.a2_audio_discover))
                }
            } },
            confirmButton = {}, dismissButton = { TextButton(onClick = { audioChoices = null }) { Text(uiText("Cancel")) } })
    }
}

/** D04: display strings never grant capture authority. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GlassesControlsContent(
    device: GenericDeviceUiState?, pairing: HeyCyanAudioPairingState, media: WearableCaptureStatus,
    onConnect: () -> Unit, onPhoto: () -> Unit, onVideo: () -> Unit, onAudio: () -> Unit,
    onReviewPhoto: () -> Unit, onRefresh: () -> Unit,
    onConnectAudio: () -> Unit, onAutoConnect: (Boolean) -> Unit, onForget: () -> Unit,
    reviewing: Boolean = false, reviewFailed: Boolean = false, controls: @Composable () -> Unit = {}, files: @Composable () -> Unit = {},
    onQuickPreview: (() -> Unit)? = null,
    onRefreshInfo: (() -> Unit)? = null,
    channels: @Composable () -> Unit = {},
    previewSettings: @Composable () -> Unit = {},
    clip: GlassesClip? = null, duration: Int = 0, onDuration: ((Int) -> Unit)? = null,
    preview: @Composable (Boolean) -> Unit = {},
    preferences: @Composable (Boolean) -> Unit = {},
    clock: @Composable (Boolean) -> Unit = {},
    companionTools: @Composable (Boolean) -> Unit = {},
) {
    val ready = device?.sessionState == SessionState.READY && device.hasLiveGlasses
    val connecting = device?.sessionState in setOf(SessionState.CONNECTING, SessionState.CONNECTED,
        SessionState.HANDSHAKE, SessionState.CAPABILITY_SYNC, SessionState.STATE_SYNC) ||
        (device?.sessionState == SessionState.READY && !ready)
    val recordingVideo = device?.videoState == VideoRecordingState.RECORDING
    val recordingAudio = device?.audioState == AudioRecordingState.RECORDING
    val available = ready && !media.busy && !reviewing && clip?.active != true && !recordingVideo && !recordingAudio
    var forget by rememberSaveable(device?.id) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        HaloWorkspaceCard {
            Text(uiText(when {
                ready -> "Camera controls ready"
                device?.sessionState == SessionState.CONNECTING -> "Connecting…"
                connecting -> "Connected · getting ready"
                device?.sessionState == SessionState.ERROR -> "Connection failed"
                else -> "Saved · not connected"
            }), style = MaterialTheme.typography.titleMedium)
            Text(uiText(if (ready) "Sound is checked separately below." else
                "Connect your glasses before taking photos or recording."))
            channels()
            if (ready) FlowRow(horizontalArrangement = Arrangement.spacedBy(24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassesFact("Battery", device?.battery ?: "Unknown")
                GlassesFact("Wearing", when (device?.wearStateText) {
                    "WORN" -> "Yes"; "NOT_WORN" -> "No"; else -> "Not checked yet"
                })
                device?.mediaCounts?.let { counts ->
                    GlassesFact("Photos", counts.photos.toString())
                    GlassesFact("Videos", counts.videos.toString())
                    GlassesFact("Recordings", counts.audio.toString())
                }
            }
            if (ready) {
                if (device?.glassBattery.needsCharge()) Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.cyan_charge),
                    color = MaterialTheme.colorScheme.error)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onRefresh, enabled = available) { Text(uiText("Refresh media counts")) }
                    if (onRefreshInfo != null) TextButton(onRefreshInfo, enabled = available) {
                        Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.cyan_device_refresh))
                    }
                }
            }
            if (device?.healthWarning != null) Text(uiText("These glasses need attention. Copy your photos, then reconnect."),
                color = MaterialTheme.colorScheme.error)
            HaloWorkspaceButton(uiText(if (ready || connecting) "Disconnect" else "Connect"), onConnect,
                enabled = device != null && device.sessionState != SessionState.DISCONNECTING,
                primary = !ready && !connecting)
        }
        HaloWorkspaceSection(uiText("Capture")) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (ready) preview(available)
                if (onDuration != null && ready) GlassesClipOptions(duration, clip, available, onDuration)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HaloWorkspaceButton(uiText(when (device?.photoState) {
                        PhotoActionState.CAPTURING -> "Capturing…"
                        PhotoActionState.REQUESTED -> "Photo requested"
                        PhotoActionState.FAILED -> "Retry photo"
                        else -> "Take photo"
                    }), onPhoto, enabled = available && device?.photoState != PhotoActionState.CAPTURING, primary = false)
                    val recording = device?.videoState == VideoRecordingState.RECORDING
                    HaloWorkspaceButton(uiText(if (recording) "Stop video" else "Start video"), onVideo,
                        enabled = ready && clip?.phase != GlassesClip.Phase.STOPPING && (recording || available) && device?.videoState !in
                            setOf(VideoRecordingState.STARTING, VideoRecordingState.STOPPING),
                        actionStyle = if (recording) HaloActionStyle.STOP else HaloActionStyle.SECONDARY)
                    val audio = device?.audioState == AudioRecordingState.RECORDING
                    HaloWorkspaceButton(uiText(if (audio) "Stop audio" else "Start audio"), onAudio,
                        enabled = ready && clip?.phase != GlassesClip.Phase.STOPPING && (audio || available),
                        actionStyle = if (audio) HaloActionStyle.STOP else HaloActionStyle.SECONDARY)
                }
                if (ready && !media.busy && (media.captureRequested || media.failed)) {
                    Text(androidx.compose.ui.res.stringResource(if (media.captureRequested)
                        com.halo.app.R.string.beta_glasses_requested else com.halo.app.R.string.beta_glasses_capture_failed),
                        color = if (media.captureRequested) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                }
                Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.a2_review_help))
                HaloWorkspaceButton(uiText(if (reviewing) "Opening photo…" else "Review a photo with halo"),
                    onReviewPhoto, enabled = available, primary = ready)
                if (onQuickPreview != null) TextButton(onClick = onQuickPreview, enabled = available) {
                    Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.a2_quick_preview))
                }
                previewSettings()
                if (reviewFailed) Text(uiText("The photo could not be opened. Check the glasses connection and try again."),
                    color = MaterialTheme.colorScheme.error)
            }
        }
        companionTools(!media.busy && !reviewing && clip?.active != true && !recordingAudio && !recordingVideo)
        if (ready) preferences(available)
        files()
        HaloWorkspaceSection(uiText("Sound")) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiText(glassesAudioLabel(device?.id, pairing)))
                Text(uiText("A connected audio output does not confirm that you heard halo."))
                val pairingBusy = pairing == HeyCyanAudioPairingState.Discovering ||
                    pairing == HeyCyanAudioPairingState.AwaitingUserConfirmation || pairing is HeyCyanAudioPairingState.Bonding
                HaloWorkspaceButton(uiText(if (pairingBusy) "Connecting audio…" else "Connect audio"),
                    onConnectAudio, enabled = ready && !pairingBusy, primary = false)
            }
        }
        HaloWorkspaceSection(uiText("Buttons")) { Column(Modifier.padding(12.dp)) { controls() } }
        if (ready && onRefreshInfo != null) HaloWorkspaceSection(uiText("Device information")) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassesFact("Firmware", device?.firmware ?: uiText("Unknown"))
                device?.glassVersions?.let { versions ->
                    val hw = androidx.compose.ui.res.stringResource(com.halo.app.R.string.cyan_hardware)
                    if (versions.hardware.isNotBlank()) GlassesFact("Bluetooth · $hw", versions.hardware)
                    if (versions.wifiFirmware.isNotBlank()) GlassesFact("Wi-Fi · " + uiText("Firmware"), versions.wifiFirmware)
                    if (versions.wifiHardware.isNotBlank()) GlassesFact("Wi-Fi · $hw", versions.wifiHardware)
                }
                device?.videoLimit?.let { GlassesFact("Video", "$it s") }
                device?.audioLimit?.let { GlassesFact("Audio", "$it s") }
                clock(available)
                device?.glassVolume?.let { GlassesVolume(it) }
                Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.cyan_guide),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        HaloWorkspaceToggleRow(title = uiText("Auto-connect"),
            subtitle = uiText("Reconnect when this saved device becomes available."),
            checked = device?.autoConnect == true, onCheckedChange = onAutoConnect, enabled = device != null)
        TextButton(onClick = { forget = true }, enabled = device != null, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(uiText("Forget these glasses…"), color = MaterialTheme.colorScheme.error)
        }
    }
    if (forget) AlertDialog(onDismissRequest = { forget = false }, title = { Text(uiText("Forget these glasses?")) },
        text = { Text(uiText("The saved connection will be removed. Photos already copied to this phone stay in Notebook.")) },
        confirmButton = { TextButton(onClick = { forget = false; onForget() }) { Text(uiText("Forget device")) } },
        dismissButton = { TextButton(onClick = { forget = false }) { Text(uiText("Cancel")) } })
}

@Composable
private fun GlassesChannels(
    id: String, ready: Boolean, state: com.halo.app.audio.HaloAudioSessionState,
    wifi: com.halo.drivers.heycyan.wifi.WifiConnectionState, media: WearableCaptureStatus,
    reviewing: Boolean, failed: Boolean,
) {
    val input = (state as? com.halo.app.audio.HaloAudioSessionState.Listening)?.source as? com.halo.sdk.runtime.SpeechInputRoute.Device
    val output = (state as? com.halo.app.audio.HaloAudioSessionState.Speaking)?.target as? com.halo.sdk.runtime.SpeechOutputTarget.Device
    val unknown = uiText(if (ready) "Not checked yet" else "Disconnected")
    val rows = listOf(
        "Bluetooth LE" to if (ready) uiText("Ready") else uiText("Disconnected"),
        uiText("Microphone") to if (ready && input?.deviceId == id) uiText("Listening") else unknown,
        uiText("Audio output") to if (ready && output?.deviceId == id) uiText("Halo is speaking") else unknown,
        uiText("Camera") to when {
            reviewing -> uiText("Working on your request")
            failed -> uiText("Try again")
            media.captureRequested -> androidx.compose.ui.res.stringResource(com.halo.app.R.string.astra_requested)
            else -> unknown
        },
        "Wi-Fi" to if (ready && media.deviceId == id && wifi == com.halo.drivers.heycyan.wifi.WifiConnectionState.CONNECTED)
            uiText("Connected") else unknown
    )
    rows.forEach { (name, value) ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(value, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun GlassesFact(label: String, value: String) {
    Column { Text(uiText(label), style = MaterialTheme.typography.labelMedium)
        Text(uiText(value), style = MaterialTheme.typography.titleMedium) }
}

internal fun glassesOwnsReadyCapture(deviceId: String, activeDeviceId: String?, state: SessionState?): Boolean =
    activeDeviceId != null && deviceId.equals(activeDeviceId, ignoreCase = true) && state == SessionState.READY

internal fun glassesAudioLabel(deviceId: String?, state: HeyCyanAudioPairingState): String = when (state) {
    is HeyCyanAudioPairingState.AudioConnected -> if (state.association.wearableDeviceId == deviceId)
        "Glasses audio connected" else "Sound is not connected for these glasses."
    is HeyCyanAudioPairingState.Associated -> if (state.association.wearableDeviceId == deviceId)
        "Paired · waiting for sound" else "Sound is not connected for these glasses."
    is HeyCyanAudioPairingState.Failed -> "Sound could not connect. Try connecting audio again."
    is HeyCyanAudioPairingState.Bonding, HeyCyanAudioPairingState.Discovering -> "Connecting audio…"
    HeyCyanAudioPairingState.AwaitingUserConfirmation -> "Waiting for your approval in Android"
    else -> "Sound is not connected for these glasses."
}
