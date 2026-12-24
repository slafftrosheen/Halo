package com.halo.app.wearables

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.R
import com.halo.app.capture.HeyCyanWifiDirectConnection
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.sdk.runtime.wearables.*
import kotlinx.coroutines.*
import com.halo.sdk.runtime.wearables.frame.*

internal fun glassesWifiPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
    else { add(Manifest.permission.ACCESS_COARSE_LOCATION); add(Manifest.permission.ACCESS_FINE_LOCATION) }
    if (Build.VERSION.SDK_INT >= 37) add(Manifest.permission.ACCESS_LOCAL_NETWORK)
}.toTypedArray()

private class PreviewRequest(val revision: Long, val version: String?, val owner: Any?, val quality: TuneVideoProfile = TuneVideoProfile.DEFAULT,
    val settings: FrameSettings = FrameSettings())

/** The modal stays in the device screen. It is never restored, including on process recreation. */
@Composable
internal fun GlassesLivePanel(id: String, enabled: Boolean, driver: NativeWearableDriver? = null,
    frameDevice: BrilliantFrameDriver? = null) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val family = driver?.family
    val title = if (frameDevice != null) R.string.gl_frame_shot else if (family == null) R.string.gl_stills else R.string.gl_live
    var pending by remember(id, enabled, driver, frameDevice) { mutableStateOf<PreviewRequest?>(null) }
    var running by remember(id, driver, frameDevice) { mutableStateOf<PreviewRequest?>(null) }
    var error by remember(id) { mutableIntStateOf(0) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        error = if (it.values.all { ok -> ok }) R.string.gl_permission_ready else R.string.gl_permission_missing
    }
    fun granted() = family == null || glassesWifiPermissions().all {
        context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { pending = null; running = null }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton({
            error = 0
            if (family == NativeFamily.EYEVUE && Build.VERSION.SDK_INT < 29 &&
                runCatching { EyeLiveProfile.from(driver?.state?.value?.model.orEmpty()).p2p }.getOrNull() != true)
                error = R.string.gl_requires_q
            else if (!granted()) permission.launch(glassesWifiPermissions())
            else {
                val revision = runCatching { Graph.kidsPreferences.adultActionRevision() }.getOrNull()
                if (revision == null || !Graph.glassesExportAllowed()) error = R.string.gl_restricted
                else pending = PreviewRequest(revision, driver?.state?.value?.sourceVersion ?: frameDevice?.state?.value?.sourceVersion,
                    if (driver == null && frameDevice == null) Graph.heyCyanDriver.deviceState.value.transportIdentity else null)
            }
        }, enabled = enabled && running == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(title))
        }
        if (error != 0) Text(stringResource(error), style = MaterialTheme.typography.bodyMedium,
            color = if (error == R.string.gl_permission_ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
    }
    pending?.let { request ->
        var settings by remember(request) { mutableStateOf(FrameSettings()) }
        var quality by remember(request) { mutableStateOf(TuneVideoProfile.DEFAULT) }
        AlertDialog(onDismissRequest = { pending = null }, title = { Text(stringResource(title)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(when (family) {
                NativeFamily.EYEVUE -> R.string.gl_eye_help
                NativeFamily.TUNEBUDS -> R.string.gl_tune_help
                null -> if (frameDevice != null) R.string.gl_frame_help else R.string.gl_stills_help
                }))
                if (frameDevice != null) FrameSettingsPicker(settings) { settings = it }
                if (family == NativeFamily.TUNEBUDS) TuneQualityPicker(quality) { quality = it }
            } },
            confirmButton = { Button({
                pending = null
                if (enabled && granted() && Graph.glassesExportAllowed() &&
                    (driver?.state?.value?.sourceVersion ?: frameDevice?.state?.value?.sourceVersion) == request.version &&
                    (driver != null || frameDevice != null || request.owner != null &&
                        request.owner === Graph.heyCyanDriver.deviceState.value.transportIdentity)) running = PreviewRequest(
                        request.revision, request.version, request.owner, quality, settings)
                else error = R.string.gl_changed
            }) { Text(stringResource(R.string.gl_start)) } },
            dismissButton = { TextButton({ pending = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    running?.let { request ->
        if (enabled) key(request) {
            LiveView(context, id, request, driver, frameDevice) { result ->
                if (running === request) { error = result; running = null }
            }
        } else LaunchedEffect(request) { running = null }
    }
}

@Composable
private fun LiveView(context: Context, id: String, request: PreviewRequest,
    driver: NativeWearableDriver?, frameDevice: BrilliantFrameDriver?, close: (Int) -> Unit) {
    var status by remember { mutableIntStateOf(R.string.gl_request_camera) }
    var received by remember { mutableIntStateOf(0) }
    val cyan = driver == null && frameDevice == null
    var count by remember { mutableIntStateOf(0) }
    var still by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var direct by remember { mutableStateOf<HeyCyanWifiDirectConnection?>(null) }
    var inspected by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var aspect by remember { mutableFloatStateOf(4f / 3) }
    val texture = remember { CompletableDeferred<TextureView>() }
    val lock = remember { context.getSystemService(KeyguardManager::class.java) }
    fun allowed() = (frameDevice == null || (frameDevice.supportsPhotoReview && Graph.glassesExportAllowed())) &&
        (!cyan || request.owner === Graph.heyCyanDriver.deviceState.value.transportIdentity) &&
        (driver == null || glassesWifiPermissions().all {
            context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }) && !Graph.isHaloPaused() && lock?.isDeviceLocked == false &&
        runCatching { Graph.kidsPreferences.requireAdultAction(request.revision) }.isSuccess
    LaunchedEffect(request) {
        try {
            check(allowed())
            if (frameDevice != null) {
                val bytes = frameDevice.takeReviewedPhoto(requireNotNull(request.version), ::allowed, request.settings) { received = it }
                val image = withContext(Dispatchers.Default) { decodeFramePhoto(bytes, request.settings.resolution) }
                check(allowed())
                still = image
                aspect = 1f
                count = 1
                while (allowed()) delay(300)
                close(0)
            } else if (driver == null) {
                val capture = requireNotNull(Graph.hostGraph.captureCoordinator)
                withTimeout(90_000) {
                    capture.stillPreview(id, ::allowed) { bytes ->
                        val image = withContext(Dispatchers.Default) {
                            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                            require(bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096 &&
                                bounds.outWidth.toLong() * bounds.outHeight <= 8_000_000L)
                            requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                        }
                        check(allowed())
                        still = image
                        aspect = image.width.toFloat() / image.height
                        count++
                    }
                }
                close(0)
            } else {
                val surface = withTimeout(5000) { texture.await() }
                NativeLiveTransport(context.applicationContext).open(driver, requireNotNull(request.version), request.quality,
                    ::allowed, { status = it }, { direct = it }) { video ->
                    status = R.string.gl_buffer
                    playGlassesVideo(surface, video.target.uri.toASCIIString(), video.sockets,
                        { aspect = it }, { status = R.string.gl_playing })
                }
            }
        } catch (_: TimeoutCancellationException) { close(if (frameDevice != null) R.string.gl_frame_failed else if (driver == null) R.string.gl_still_failure else R.string.gl_failure) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { close(if (frameDevice != null) R.string.gl_frame_failed else if (driver == null) R.string.gl_still_failure else R.string.gl_failure) }
    }
    Dialog(onDismissRequest = { close(0) },
        properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        GlassesPreviewContent(video = driver != null, status, count, aspect, still,
            onTexture = { texture.complete(it) }, stop = { close(0) },
            inspection = inspected, frameStatus = if (frameDevice == null) null else when {
                count > 0 -> stringResource(R.string.gl_frame_ready)
                received > 0 -> stringResource(R.string.gl_frame_bytes, (received + 1023) / 1024)
                else -> stringResource(R.string.gl_request_camera)
            }) {
            if (count > 0 || status == R.string.gl_playing) {
                val latest by rememberUpdatedState(still)
                val latestAspect by rememberUpdatedState(aspect)
                CameraLens(count, allowed = ::allowed, frame = {
                    latest ?: texture.await().previewFrame(latestAspect)
                }, onInspect = if (cyan) null else { image -> inspected = image },
                    readout = frameDevice?.let { device ->
                        ReadoutTarget({ device.state.value.sourceVersion }) { version, page ->
                            device.showReviewedPage(version, page, ::allowed)
                        }
                    }) { bitmap ->
                    val capture = Graph.contextualCapture
                    check(allowed() && Graph.glassesExportAllowed() && capture.state.value == null)
                    val content = encodePreview(bitmap)
                    check(allowed() && Graph.glassesExportAllowed() && capture.canReceiveWearableReview(id))
                    capture.receive(content, com.halo.app.capture.CaptureSource.MANAGED_WEARABLE_CAMERA,
                        context.getString(if (frameDevice != null) R.string.gl_frame_shot else if (driver == null) R.string.gl_stills else R.string.gl_live),
                        deviceId = id, quality = if (cyan) com.halo.app.capture.CaptureQuality.AI_THUMBNAIL
                            else com.halo.app.capture.CaptureQuality.UNKNOWN,
                        captureTimestampMs = System.currentTimeMillis(), trigger = "PREVIEW_FRAME",
                        wearableProvenance = if (cyan) com.halo.sdk.runtime.multimodal.MediaProvenance.HEYCYAN_CAMERA
                            else com.halo.sdk.runtime.multimodal.MediaProvenance.UNKNOWN)
                    close(0)
                }
            }
            direct?.let { connection ->
                val choice by connection.peerSelection.collectAsState()
                Column(Modifier.heightIn(max = 144.dp).verticalScroll(rememberScrollState())) {
                    choice.peers.forEach { peer ->
                        TextButton({ connection.selectPeer(id, peer.address) }, Modifier.fillMaxWidth()) {
                            Text(peer.name + " · " + peer.address.takeLast(5))
                        }
                    }
                }
            }
        }
    }
}

internal fun decodeFramePhoto(bytes: ByteArray, resolution: FrameResolution = FrameResolution.STANDARD): android.graphics.Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    require(bounds.outMimeType == "image/jpeg" && bounds.outWidth == resolution.pixels && bounds.outHeight == resolution.pixels)
    return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
}

@Composable
internal fun GlassesPreviewContent(video: Boolean, status: Int, count: Int, aspect: Float,
    still: android.graphics.Bitmap?, onTexture: (TextureView) -> Unit, stop: () -> Unit,
    frameStatus: String? = null, inspection: android.graphics.Bitmap? = null, choices: @Composable () -> Unit = {}) {
    Surface(modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(12.dp), shape = MaterialTheme.shapes.extraLarge) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (frameStatus != null) R.string.gl_frame_shot else if (!video) R.string.gl_stills else R.string.gl_live),
                style = MaterialTheme.typography.titleLarge)
            Text(if (inspection != null && video) stringResource(R.string.gl_held_live) else frameStatus ?: if (count > 0) stringResource(R.string.gl_frame, count) else stringResource(status),
                style = MaterialTheme.typography.bodyMedium,
                color = if (status == R.string.gl_playing) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.fillMaxWidth().weight(1f, fill = false).clip(MaterialTheme.shapes.large)
                .background(Color.Black), contentAlignment = Alignment.Center) {
                val size = Modifier.aspectRatio(aspect.coerceIn(0.35f, 3f))
                if (video) AndroidView(factory = { TextureView(it).also(onTexture) },
                    modifier = size)
                else Box(size) { still?.let { Image(it.asImageBitmap(), stringResource(R.string.gl_stills),
                    Modifier.fillMaxSize()) } }
                inspection?.let { image ->
                    Image(image.asImageBitmap(), stringResource(R.string.gl_hold), size.background(Color.Black))
                }
                if (status != R.string.gl_playing && count == 0) CircularProgressIndicator(color = Color.White)
            }
            choices()
            Button(stop, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError)) { Text(stringResource(R.string.gl_stop)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FrameSettingsPicker(settings: FrameSettings, update: (FrameSettings) -> Unit) {
    Text(stringResource(R.string.gl_resolution), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FrameResolution.entries.forEach { resolution ->
            FilterChip(settings.resolution == resolution, { update(settings.copy(resolution = resolution)) },
                label = { Text("${resolution.pixels} × ${resolution.pixels}") })
        }
    }
    Text(stringResource(R.string.gl_pan), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FramePan.entries.forEach { pan ->
            FilterChip(settings.pan == pan, { update(settings.copy(pan = pan)) },
                label = { Text(when (pan) {
                    FramePan.CENTER -> stringResource(R.string.gl_center)
                    FramePan.NEGATIVE -> "−140"
                    FramePan.POSITIVE -> "+140"
                }) })
        }
    }
}
