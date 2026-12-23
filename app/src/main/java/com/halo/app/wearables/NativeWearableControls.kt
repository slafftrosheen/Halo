package com.halo.app.wearables

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.ui.design.*
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.presence.BindShellChildPage
import com.halo.app.ui.presence.ShellPageAction
import com.halo.sdk.runtime.embodiment.DeviceRecord
import com.halo.sdk.runtime.wearables.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

@Composable
fun NativeWearableControlScreen(deviceId: String, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        NativeWearableControls(deviceId, onBack)
    }
}

/** UI and runtime tools share the exact same session/driver operation owner. */
@Composable
fun NativeWearableControls(deviceId: String, onBack: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    var record by remember(deviceId) { mutableStateOf<DeviceRecord?>(null) }
    var session by remember(deviceId) { mutableStateOf<NativeWearableSession?>(null) }
    var task by remember(deviceId) { mutableStateOf<Job?>(null) }
    var message by remember(deviceId) { mutableStateOf<String?>(null) }
    var operating by remember(deviceId) { mutableStateOf(false) }
    val transfer by NativeFileWindow.current.collectAsStateWithLifecycle()
    val busy = operating || transfer?.driver?.deviceId == deviceId
    LaunchedEffect(deviceId) {
        try {
            record = ManualDependencyGraph.deviceRegistry.getDevice(deviceId)
            session = record?.let { ManualDependencyGraph.deviceAutoConnectCoordinator.nativeWearables.ensure(it) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message = "This native adapter is not available" }
    }
    DisposableEffect(deviceId) { onDispose { task?.cancel() } }
    val snapshot by (session?.driver?.state ?: remember { MutableStateFlow(NativeSnapshot()) }).collectAsStateWithLifecycle()
    val ready = snapshot.stage == NativeStage.READY
    val supported = session?.driver?.supportedActions.orEmpty()
    fun runOperation(block: suspend (NativeWearableSession) -> String) {
        val owner = session ?: return
        if (busy) return
        operating = true
        task = scope.launch {
            try { message = block(owner) }
            catch (cancelled: CancellationException) { message = "Operation cancelled; check device state before retrying"; throw cancelled }
            catch (_: Exception) { message = "The device did not complete this operation. Check its connection and retry explicitly." }
            finally { operating = false }
        }
    }
    fun execute(action: NativeAction) = runOperation { owner ->
        if (action in setOf(NativeAction.BATTERY, NativeAction.DEVICE_INFO, NativeAction.ORIENTATION)) {
            checkNotNull(ManualDependencyGraph.nativeDeviceStatusActions.refresh(deviceId, action, snapshot.sourceVersion))
            return@runOperation "Device response received"
        }
        val receipt = owner.driver.execute(action)
        when (receipt.confirmation) {
            NativeConfirmation.RECEIVED -> "Device response received"
            NativeConfirmation.ACKNOWLEDGED -> "Device acknowledged the command"
            NativeConfirmation.DISPATCHED -> "Command sent; physical completion is not yet confirmed"
        }
    }
    val hosted = if (onBack != null) BindShellChildPage(record?.identity?.displayName ?: "My glasses", onBack,
        objectId = deviceId, titleIsSource = true,
        sourceIdentity = "$deviceId:${snapshot.stage}:$busy",
        actions = listOf(
            ShellPageAction("glasses.refresh", "Check status", HaloGlyph.GLASSES, ready && !busy && NativeAction.BATTERY in supported) { execute(NativeAction.BATTERY) },
            ShellPageAction("glasses.photo", "Take photo", HaloGlyph.CAMERA, ready && !busy && NativeAction.PHOTO in supported && snapshot.cameraAvailable != false) { execute(NativeAction.PHOTO) },
        )) else false
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!hosted) Text(record?.identity?.displayName ?: uiText("Native glasses"), style = MaterialTheme.typography.titleLarge)
        Text(uiText("Native protocol · physical qualification pending"), style = MaterialTheme.typography.labelMedium)
        HaloStatusPresentation(if (ready) HaloStatus.READY else if (snapshot.stage == NativeStage.ERROR) HaloStatus.FAILED
            else if (snapshot.stage in setOf(NativeStage.CONNECTING, NativeStage.HANDSHAKE)) HaloStatus.PREPARING else HaloStatus.UNAVAILABLE)
        if (session?.driver?.protocolId == "BRILLIANT_FRAME") Text(
            androidx.compose.ui.res.stringResource(com.halo.app.R.string.frame_status_adapter_scope), style = MaterialTheme.typography.bodySmall)
        snapshot.error?.let { Text(uiText(it), style = MaterialTheme.typography.bodySmall) }
        snapshot.batteryPercent?.let { Text(uiText("Battery") + ": $it%") }
        snapshot.model?.let { Text(uiText("Model") + ": $it") }
        snapshot.firmware?.let { Text(uiText("Firmware") + ": $it") }
        snapshot.mediaCounts?.let { Text(uiText("Photos / videos / recordings") + ": ${it.joinToString(" / ")}") }
        snapshot.aggregateMediaCount?.let { Text(uiText("Media count") + ": $it") }
        snapshot.videoRecording?.let { Text(uiText(if (it) "Video recording is active" else "Video recording is stopped")) }
        snapshot.audioRecording?.let { Text(uiText(if (it) "Audio recording is active" else "Audio recording is stopped")) }
        message?.let { Text(uiText(it), style = MaterialTheme.typography.bodyMedium) }
        com.halo.app.ui.screens.devices.GlassesSyncSummary(deviceId)
        (session?.driver as? NativeWearableDriver)?.takeIf { ready && snapshot.cameraAvailable == true }?.let {
            val idle = snapshot.videoRecording != true && snapshot.audioRecording != true
            GlassesLivePanel(deviceId, !busy && idle, it)
            NativeFileControls(it, snapshot, !operating && idle, transfer)
        }
        (session?.driver as? com.halo.sdk.runtime.wearables.frame.BrilliantFrameDriver)?.let { frame ->
            GlassesLivePanel(deviceId, !busy && frame.supportsPhotoReview, frameDevice = frame)
            if (ready && !frame.supportsPhotoReview) Text(androidx.compose.ui.res.stringResource(
                com.halo.app.R.string.gl_frame_mtu), style = MaterialTheme.typography.bodySmall)
        }
        if (ready && NativeAction.ORIENTATION in supported) {
            FrameAlignment(snapshot.orientation, !busy) { execute(NativeAction.ORIENTATION) }
        }
        com.halo.app.ui.screens.devices.GlassesCompanionTools(
            !busy && snapshot.videoRecording != true && snapshot.audioRecording != true)
        if (operating) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            OutlinedButton(onClick = { task?.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Cancel operation")) }
        }
        if (!ready) Button(onClick = { runOperation { it.authorizeExplicitConnection(); it.connect(); "Connected and ready" } },
            enabled = session != null && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Connect")) }
        else {
            OutlinedButton(onClick = { runOperation { it.disconnect(); "Disconnected" } }, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Disconnect")) }
            record?.let { saved ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(uiText("Auto-connect"))
                    Switch(checked = saved.autoConnect, enabled = !busy, onCheckedChange = { enabled ->
                        scope.launch {
                            try {
                                val fresh = ManualDependencyGraph.deviceRegistry.getDevice(deviceId) ?: return@launch
                                val updated = fresh.copy(autoConnect = enabled)
                                ManualDependencyGraph.deviceRegistry.saveDevice(updated)
                                ManualDependencyGraph.deviceSessionManager.refreshSavedDevices()
                                record = updated
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { message = "Could not save the auto-connect preference" }
                        }
                    })
                }
            }
            listOf("Battery status" to NativeAction.BATTERY, "Device information" to NativeAction.DEVICE_INFO,
                "Refresh media counts" to NativeAction.MEDIA_COUNTS, "Storage status" to NativeAction.STORAGE).filter { it.second in supported }.forEach { (label, action) ->
                OutlinedButton(onClick = { execute(action) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText(label)) }
            }
            if (snapshot.cameraAvailable != false && NativeAction.PHOTO in supported) {
                Text(uiText("Camera and recording"), style = MaterialTheme.typography.titleMedium)
                Text(uiText("Capture is explicit. Images stay on this phone; no cloud request is made."), style = MaterialTheme.typography.bodySmall)
                listOf("Take photo on glasses" to NativeAction.PHOTO, "Start video" to NativeAction.START_VIDEO,
                    "Stop video" to NativeAction.STOP_VIDEO, "Start audio recording" to NativeAction.START_AUDIO,
                    "Stop audio recording" to NativeAction.STOP_AUDIO).filter { it.second in supported }.forEach { (label, action) ->
                    OutlinedButton(onClick = { execute(action) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText(label)) }
                }
                Button(onClick = { runOperation { owner ->
                    val review = ManualDependencyGraph.contextualCapture
                    check(review.state.value == null) { "Finish the current capture first" }
                    val bytes = owner.driver.captureAiPhoto()
                    review.receive(com.halo.sdk.runtime.multimodal.MediaAssetContent(bytes, "image/jpeg"),
                        com.halo.app.capture.CaptureSource.MANAGED_WEARABLE_CAMERA, record?.identity?.displayName ?: "Wearable camera",
                        deviceId = deviceId, quality = com.halo.app.capture.CaptureQuality.AI_THUMBNAIL,
                        captureTimestampMs = System.currentTimeMillis(), trigger = "SOFTWARE_REQUEST")
                    "Fresh glasses image received"
                } }, enabled = !busy && snapshot.aiPhotoAvailable,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Capture image for review")) }
            }
            if (NativeAction.SYNC_TIME in supported) OutlinedButton(onClick = { execute(NativeAction.SYNC_TIME) }, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Sync device clock")) }
        }
    }
}

@Composable
internal fun FrameAlignment(sample: NativeOrientation?, enabled: Boolean, read: () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.gl_level), style = MaterialTheme.typography.titleMedium)
        sample?.let {
            val ink = MaterialTheme.colorScheme.primary
            val guide = MaterialTheme.colorScheme.outlineVariant
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(56.dp)) {
                val half = size.width * 0.36f
                val delta = kotlin.math.tan(Math.toRadians(it.roll.coerceIn(-16.0, 16.0))).toFloat() * half
                val dy = delta.coerceIn(-size.height * .4f, size.height * .4f)
                drawLine(guide, center.copy(x = 0f), center.copy(x = size.width), 2.dp.toPx())
                drawLine(ink, center.copy(x = center.x - half, y = center.y - dy),
                    center.copy(x = center.x + half, y = center.y + dy), 3.dp.toPx())
                drawCircle(ink, 5.dp.toPx())
            }
            Text(stringResource(R.string.gl_angles, it.pitch, it.roll, it.heading),
                style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(read, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = enabled) {
            Text(stringResource(R.string.gl_measure))
        }
    }
}
