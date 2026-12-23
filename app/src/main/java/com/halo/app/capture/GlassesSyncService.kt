package com.halo.app.capture

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.mini.HaloHostVisibility
import com.halo.drivers.heycyan.protocol.HeyCyanConnectionState
import com.halo.sdk.runtime.wearables.media.*
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal class SyncRun(
    val batch: DeviceMediaGrant, val manager: DeviceMediaManager, val permitted: () -> Boolean,
) {
    val id = UUID.randomUUID().toString()
    val claimed = AtomicBoolean()
    val revoked = AtomicBoolean()
    private val began = SystemClock.elapsedRealtime()
    private val duration = ((batch as? DeviceMediaWatch)?.minutes ?: 30) * 60_000L
    fun remainingMs() = duration - (SystemClock.elapsedRealtime() - began)
    fun valid() = !revoked.get() && remainingMs() in 1L..duration &&
        runCatching { permitted() }.getOrDefault(false)
}

/** Process-local only. A stale Intent cannot recreate an import after process death. */
internal object GlassesSyncQueue {
    private val summaries = MutableStateFlow<Map<String, SyncSummary>>(emptyMap())
    val lastSessions = summaries.asStateFlow()
    internal fun rememberResult(run: SyncRun) {
        val watch = run.batch as? DeviceMediaWatch ?: return
        val summary = SyncSummary.from(watch, run.manager.state.value) ?: return
        summaries.update { old ->
            val previous = (old - watch.deviceId).entries.toList().takeLast(7).associate { it.toPair() }
            previous + (watch.deviceId to summary)
        }
    }
    private val pending = MutableStateFlow<SyncRun?>(null)
    val current = pending.asStateFlow()
    private val failedStart = MutableStateFlow<String?>(null)
    val failedVersion = failedStart.asStateFlow()
    fun approved(batch: DeviceMediaGrant) = pending.value?.let {
        it.batch === batch && it.claimed.get() && it.valid()
    } == true
    fun ownsLink(id: String) = pending.value?.let { it.batch.deviceId == id && approved(it.batch) } == true

    fun watching(id: String) = ownsLink(id) && pending.value?.batch is DeviceMediaWatch

    fun start(context: Context, batch: DeviceMediaGrant, revision: Long, native: DeviceMediaManager? = null) {
        Graph.kidsPreferences.requireAdultAction(revision)
        check(HaloHostVisibility.active.value && Graph.glassesExportAllowed())
        if (native != null) {
            val window = requireNotNull(com.halo.app.wearables.NativeFileWindow.current.value)
            check(window.files === native && window.driver.deviceId == batch.deviceId)
            enqueue(context.applicationContext, SyncRun(batch, native) {
                Graph.kidsPreferences.requireAdultAction(revision)
                window.canContinue(batch is DeviceMediaWatch)
            })
            return
        }
        val driver = Graph.heyCyanDriver
        val owner = requireNotNull(driver.deviceState.value.transportIdentity)
        val capture = requireNotNull(Graph.hostGraph.captureCoordinator)
        val manager = capture.files
        if (batch is DeviceMediaWatch) check(capture.canWatch(batch.deviceId, owner))
        val app = context.applicationContext
        val keyguard = app.getSystemService(KeyguardManager::class.java)
        val permissions = com.halo.app.wearables.glassesWifiPermissions()
        enqueue(app, SyncRun(batch, manager) {
            Graph.kidsPreferences.requireAdultAction(revision)
            val state = driver.deviceState.value
            val battery = state.battery
            val low = battery != null && !battery.charging && battery.level in 0..15 &&
                System.currentTimeMillis() - battery.timestampMs in 0L..600_000L
            (batch !is DeviceMediaWatch || !low) && permissions.all { app.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED } &&
                !Graph.isHaloPaused() && keyguard?.isDeviceLocked == false &&
                driver.activeDeviceId == batch.deviceId && state.transportIdentity === owner &&
                state.connection == HeyCyanConnectionState.READY
        })
    }

    internal fun enqueue(context: Context, run: SyncRun) {
        val batch = run.batch
        val state = run.manager.state.value
        check(!state.busy && state.deviceId == batch.deviceId && state.sourceVersion == batch.sourceVersion &&
            run.valid())
        when (batch) {
            is DeviceMediaBatch -> check(state.files.count { it.token in batch.tokens } == batch.tokens.size)
            is DeviceMediaWatch -> check(state.phase == "READY")
        }
        val notifications = requireNotNull(context.getSystemService(NotificationManager::class.java))
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.gl_sync),
            NotificationManager.IMPORTANCE_LOW))
        check(notificationAvailable(notifications))
        check(pending.compareAndSet(null, run))
        failedStart.value = null
        try {
            val service = Intent(context, GlassesSyncService::class.java).putExtra("job", run.id)
            checkNotNull(context.startForegroundService(service))
            android.os.Handler(context.mainLooper).postDelayed({
                if (!run.claimed.get()) release(run)
            }, 15_000)
        } catch (error: Exception) { release(run); throw error }
    }

    fun release(run: SyncRun) {
        run.revoked.set(true)
        if (pending.compareAndSet(run, null) && run.manager.state.value.sourceVersion == run.batch.sourceVersion) {
            // No transfer began, so there is no manager receipt to display.
            failedStart.value = run.batch.sourceVersion
        }
    }
    fun notificationAvailable(manager: NotificationManager) = manager.areNotificationsEnabled() &&
        (manager.getNotificationChannel(CHANNEL)?.importance ?: NotificationManager.IMPORTANCE_NONE) != NotificationManager.IMPORTANCE_NONE

    const val CHANNEL = "glasses_transfer"
}

class GlassesSyncService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: SyncRun? = null
    private var work: Job? = null
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("job")
        if (intent?.action == PAUSE || intent?.action == RESUME) {
            val current = running
            if (current == null) stopSelf(startId)
            else if (current.id == id && current.valid()) {
                (current.batch as? DeviceMediaWatch)?.setPaused(intent?.action == PAUSE)
            }
            return START_NOT_STICKY
        }
        if (intent?.action == CANCEL) {
            if (running?.id == id) { running?.revoked?.set(true); work?.cancel() }
            if (running == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        val run = GlassesSyncQueue.current.value?.takeIf { it.id == id }
        if (run == null || running != null || !run.claimed.compareAndSet(false, true)) {
            if (running == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        running = run
        try {
            startForeground(NOTICE, notification(run, 0, 0))
        } catch (_: Exception) {
            GlassesSyncQueue.release(run)
            running = null
            stopSelf(startId)
            return START_NOT_STICKY
        }
        work = scope.launch(start = CoroutineStart.LAZY) {
            val monitor = launch monitor@{
                val notices = requireNotNull(getSystemService(NotificationManager::class.java))
                var last = Triple(-1, -1, false)
                while (isActive) {
                    if (!run.valid() || !runCatching { GlassesSyncQueue.notificationAvailable(notices) }.getOrDefault(false)) {
                        run.revoked.set(true)
                        work?.cancel()
                        return@monitor
                    }
                    val state = run.manager.state.value
                    val counts = Triple(state.saved.size, if (state.phase == "WATCHING") -1 else state.currentItem,
                        (run.batch as? DeviceMediaWatch)?.paused?.value == true)
                    if (state.busy && state.deviceId == run.batch.deviceId && counts != last) {
                        runCatching { notices.notify(NOTICE, notification(run, counts.first, counts.second)) }
                            .onFailure { run.revoked.set(true); work?.cancel() }
                        last = counts
                    }
                    delay(500)
                }
            }
            try {
                withContext(Dispatchers.IO) { run.manager.importApproved(run.batch) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Manager retains the exact completed, partial or failed state. */ }
            finally {
                monitor.cancel()
                GlassesSyncQueue.rememberResult(run)
                GlassesSyncQueue.release(run)
                running = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        work?.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running?.let { GlassesSyncQueue.release(it) }
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(run: SyncRun, done: Int, current: Int): Notification {
        val stop = Intent(this, GlassesSyncService::class.java).setAction(CANCEL).putExtra("job", run.id)
        val action = PendingIntent.getService(this, run.id.hashCode(), stop,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val watch = run.batch as? DeviceMediaWatch
        val watching = watch != null
        val paused = watch?.paused?.value == true
        val total = (run.batch as? DeviceMediaBatch)?.tokens?.size ?: requireNotNull(watch).fileLimit
        return Notification.Builder(this, GlassesSyncQueue.CHANNEL)
            .apply {
                if (Build.VERSION.SDK_INT >= 31) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            }
            .apply {
                if (watching) {
                    setWhen(System.currentTimeMillis() + run.remainingMs().coerceAtLeast(0L))
                    setShowWhen(true)
                    setUsesChronometer(true)
                    setChronometerCountDown(true)
                }
            }
            .setSmallIcon(R.drawable.ic_halo_brand_halo)
            .setContentTitle(getString(if (watching) R.string.gl_auto else R.string.gl_sync))
            .setContentText(when {
                paused -> getString(R.string.gl_paused)
                current == 0 -> getString(R.string.gl_keep_open)
                watching -> getString(R.string.gl_watch_progress, done, total)
                else -> getString(R.string.gl_saved, done, total)
            })
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setProgress(total, done, current == 0).setOnlyAlertOnce(true).setOngoing(true)
            .apply {
                if (watching) {
                    val change = Intent(this@GlassesSyncService, GlassesSyncService::class.java)
                        .setAction(if (paused) RESUME else PAUSE).putExtra("job", run.id)
                    val tap = PendingIntent.getService(this@GlassesSyncService, run.id.hashCode(), change,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,
                        getString(if (paused) R.string.gl_resume else R.string.gl_pause), tap).build())
                }
            }
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?,
                getString(if (watching) R.string.gl_end_sync else android.R.string.cancel), action).build()).build()
    }

    private companion object {
        const val PAUSE = "com.halo.pause.glasses.import"
        const val RESUME = "com.halo.resume.glasses.import"
        const val CANCEL = "com.halo.cancel.glasses.import"
        const val NOTICE = 90671
    }
}
