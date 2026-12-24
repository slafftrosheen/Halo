package com.halo.app.wearables

import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import com.halo.app.R
import com.halo.app.capture.GlassesSyncQueue
import com.halo.app.capture.HeyCyanWifiDirectConnection
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.sdk.runtime.wearables.*
import com.halo.sdk.runtime.wearables.media.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** A manually opened, non-restorable connection. A background grant never opens a radio or chooses a peer. */
internal class NativeFileWindow private constructor(
    private val context: Context, val driver: NativeWearableDriver, private val revision: Long,
) {
    companion object {
        private val active = MutableStateFlow<NativeFileWindow?>(null)
        val current = active.asStateFlow()
        val failure = MutableStateFlow<String?>(null)
        fun open(context: Context, driver: NativeWearableDriver, revision: Long, version: String) {
            Graph.kidsPreferences.requireAdultAction(revision)
            check(Graph.glassesExportAllowed() && driver.state.value.sourceVersion == version)
            val window = NativeFileWindow(context.applicationContext, driver, revision)
            check(active.compareAndSet(null, window))
            failure.value = null
            window.job = Graph.infra.scope.launch(Dispatchers.Main.immediate, start = CoroutineStart.LAZY) {
                try { window.run(version) }
                catch (_: TimeoutCancellationException) { failure.value = driver.deviceId }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failure.value = driver.deviceId }
                finally {
                    window.online.value = false
                    active.compareAndSet(window, null)
                }
            }
            window.job.start()
        }

        fun manager(id: String): DeviceMediaManager? =
            current.value?.takeIf { it.driver.deviceId == id && it.online.value }?.files
    }

    @Volatile private var visible = true
    private lateinit var job: Job
    val phase = MutableStateFlow(R.string.device_files_connecting)
    val direct = MutableStateFlow<HeyCyanWifiDirectConnection?>(null)
    val online = MutableStateFlow(false)
    private val permissions = glassesWifiPermissions()
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val root = File(context.cacheDir, "native-file-transfers")
    @Volatile private var http: NativeFileTransport? = null
    private val transport = object : DeviceMediaTransport {
        override suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean,
            block: suspend (DeviceMediaSession) -> T): T {
            check(safe() && allowed())
            return requireNotNull(http).withSession(deviceId, allowed, block)
        }
    }
    val files = DeviceMediaManager(transport, DeviceMediaImporter { id, source, download, allowed ->
        Graph.workspaceFileRepository.importDeviceMedia(File(download.localPath), id, source.id, source.name,
            download.sha256, download.bytes) { allowed() && safe() }
    }, { safe() && Graph.glassesExportAllowed() }, GlassesSyncQueue::approved)

    suspend fun reviewOriginal(version: String, token: String) {
        val capture = Graph.contextualCapture
        val id = driver.deviceId
        fun authorized() = visible && safe() && online.value && Graph.glassesExportAllowed() &&
            GlassesSyncQueue.current.value == null
        check(authorized() && capture.state.value == null && capture.canReceiveWearableReview(id))
        files.reviewPhoto(id, version, token, ::authorized) { entry, download ->
            val image = verifiedOriginal(download)
            check(authorized() && capture.state.value == null && capture.canReceiveWearableReview(id))
            capture.receive(image, com.halo.app.capture.CaptureSource.MANAGED_WEARABLE_CAMERA,
                context.getString(R.string.a2_original_title), deviceId = id,
                quality = com.halo.app.capture.CaptureQuality.ORIGINAL, captureTimestampMs = entry.createdAt,
                trigger = "SELECTED_DEVICE_FILE")
        }
    }

    private fun safe() = current.value === this && job.isActive && !Graph.isHaloPaused() &&
        keyguard?.isDeviceLocked == false && driver.state.value.stage == NativeStage.READY &&
        runCatching { Graph.kidsPreferences.requireAdultAction(revision) }.isSuccess &&
        permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun canContinue(auto: Boolean) = safe() && online.value &&
        (!auto || driver.state.value.charging == true || (driver.state.value.batteryPercent ?: 100) > 15)

    private fun granted() = GlassesSyncQueue.current.value?.let { it.manager === files && it.valid() } == true
    // Android's Wi-Fi chooser can pause the activity. Only keep an existing link through
    // that dialog. Each actual file operation still requires foreground access or its grant.
    private fun currentAccess() = safe() && (visible || granted())

    fun show() { visible = true }
    fun leave() { visible = false; if (!granted()) close() }
    fun close() { job.cancel() }

    private suspend fun run(version: String) {
        val catalog = when (driver.family) {
            NativeFamily.TUNEBUDS -> NativeMediaCatalog.TUNE
            NativeFamily.EYEVUE -> if (EyeLiveProfile.from(driver.state.value.model.orEmpty()) == EyeLiveProfile.T)
                NativeMediaCatalog.EYE_T else NativeMediaCatalog.EYE_DCIM
        }
        check(driver.state.value.videoRecording != true && driver.state.value.audioRecording != true)
        NativeLiveTransport(context).open(driver, version, TuneVideoProfile.DEFAULT, ::currentAccess,
            { phase.value = it }, { direct.value = it }, files = true) { link ->
            withContext(Dispatchers.IO) {
                root.listFiles()?.filter { it.isDirectory && runCatching { java.util.UUID.fromString(it.name) }.isSuccess }
                    ?.forEach { it.deleteRecursively() }
            }
            val client = NativeFileTransport(driver.deviceId, link, catalog, root, ::currentAccess)
            http = client
            try {
                phase.value = R.string.device_files_listing
                withTimeout(8_000) { while (!Graph.glassesExportAllowed()) delay(100) }
                files.refresh(driver.deviceId)
                online.value = true
                var lastUse = SystemClock.elapsedRealtime()
                while (currentAccess()) {
                    if (files.state.value.busy || granted()) lastUse = SystemClock.elapsedRealtime()
                    if (SystemClock.elapsedRealtime() - lastUse >= 120_000L) break
                    delay(350)
                }
            } finally {
                online.value = false
                http = null
                client.close()
            }
        }
    }
}

internal suspend fun verifiedOriginal(download: DeviceMediaDownload) = withContext(Dispatchers.IO) {
    val source = File(download.localPath)
    require(source.length() == download.bytes &&
        download.bytes in 1..com.halo.sdk.runtime.multimodal.ImageInputLimits().maxSourceBytes.toLong())
    val bytes = source.readBytes()
    val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    require(digest == download.sha256 && bytes.size.toLong() == download.bytes)
    val header = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, header)
    require(header.outMimeType == "image/jpeg" && header.outWidth > 0 && header.outHeight > 0)
    com.halo.sdk.runtime.multimodal.MediaAssetContent(bytes, "image/jpeg")
}
