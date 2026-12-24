package com.halo.app.capture

import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.R
import com.halo.app.ui.screens.devices.BackgroundCopyOption
import com.halo.app.ui.screens.devices.AutoCopyDialog
import com.halo.app.ui.theme.*
import com.halo.sdk.runtime.wearables.media.*
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlassesSyncDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun compactReceiptShowsEachOutcomeAndOpensLibraryOnlyOnTap() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        val opened = AtomicBoolean(false)
        val receipt = SyncSummary(System.currentTimeMillis(), "PARTIAL", 2, 1, 0, 3, 1)
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                Box(Modifier.width(296.dp).testTag("receipt")) {
                    com.halo.app.ui.screens.devices.SyncSummaryCard(receipt) { opened.set(true) }
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.gl_summary_count, 2, 1)).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.gl_summary_other, 3, 1, 0)).assertIsDisplayed()
        val image = compose.onNodeWithTag("receipt").captureToImage().asAndroidBitmap()
        File(context.cacheDir, "glasses-receipt-fixture.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        assertFalse(opened.get())
        compose.onNodeWithText(context.getString(R.string.device_files_library)).performClick()
        assertTrue(opened.get())
    }

    @Test fun explicitChoiceNotificationCancellationAndCompletion() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                Surface(Modifier.width(296.dp).testTag("sync")) {
                    Column(Modifier.padding(16.dp)) {
                        var enabled by remember { mutableStateOf(false) }
                        BackgroundCopyOption(enabled, false) { enabled = it }
                    }
                }
            }
        }
        val toggle = compose.onNodeWithText(context.getString(R.string.gl_background))
        toggle.assertIsOff().performClick()
        toggle.assertIsOn()
        compose.onNodeWithText(context.getString(R.string.gl_background_help)).assertIsDisplayed()
        val image = compose.onNodeWithTag("sync").captureToImage().asAndroidBitmap()
        File(context.cacheDir, "glasses-sync-fixture.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        runBlocking {
            transfer(cancel = true)
            transfer(cancel = false)
        }
    }

    @Test fun autoSyncReviewsTypesAndCopiesNewStablePhotosWithActivityInBackground() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        val approved = CompletableDeferred<DeviceMediaWatch>()
        val listing = DeviceMediaState(deviceId = "fixture", phase = "READY", files = listOf(
            DeviceMediaSelection("item", DeviceMediaEntry("old", "old.jpg", "PHOTO", 3))))
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                AutoCopyDialog(listing, true, false, false, {}) { approved.complete(it) }
            }
        }
        val photo = compose.onNodeWithText(context.getString(R.string.device_files_photos))
        compose.onNodeWithText(context.getString(R.string.gl_minutes, 5)).performClick()
        compose.onNodeWithText("1").performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.gl_mib, 50)).performScrollTo().performClick()
        photo.assertIsOn().performScrollTo().performClick()
        val start = compose.onNodeWithText(context.getString(R.string.gl_begin_sync))
        start.assertIsNotEnabled()
        photo.performClick()
        compose.onNodeWithText(context.getString(R.string.device_files_audio)).assertIsOff()
        compose.onNodeWithText(context.getString(R.string.gl_burst)).assertIsOff().performScrollTo().performClick()
        val image = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        File(context.cacheDir, "glasses-auto-fixture.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        start.performClick()
        runBlocking {
            val watch = withTimeout(2000) { approved.await() }
            assertEquals(setOf("PHOTO"), watch.types)
            assertFalse(watch.includeExisting)
            assertEquals(5, watch.minutes)
            assertEquals(1, watch.fileLimit)
            assertEquals(50, watch.maxMiB)
            assertTrue(watch.finishAfterBurst)
            transfer(false, automatic = true)
        }
    }

    private suspend fun transfer(cancel: Boolean, automatic: Boolean = false) {
        val foreground = AtomicBoolean(true)
        val startedWatch = CompletableDeferred<Unit>()
        val newMedia = CompletableDeferred<Unit>()
        var polls = 0
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val saved = AtomicBoolean()
        val fake = object : DeviceMediaTransport, DeviceMediaSession {
            override val files = listOf(DeviceMediaEntry("fixture", "fixture.jpg", "PHOTO", 3))
            override suspend fun nextFiles(): List<DeviceMediaEntry>? {
                check(automatic)
                startedWatch.complete(Unit)
                newMedia.await()
                if (++polls > 3) return null
                return files + DeviceMediaEntry("new", "new.jpg", "PHOTO", 3) +
                    DeviceMediaEntry("excluded", "excluded.wav", "AUDIO", 3)
            }
            override suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean,
                block: suspend (DeviceMediaSession) -> T): T {
                check(allowed())
                return block(this)
            }
            override suspend fun download(file: DeviceMediaEntry, progress: (Long, Long?) -> Unit): DeviceMediaDownload {
                check(!automatic || file.id == "new" && polls == 2)
                progress(1, 3)
                entered.complete(Unit)
                resume.await()
                progress(3, 3)
                return DeviceMediaDownload("fixture", "a".repeat(64), 3)
            }
        }
        val manager = DeviceMediaManager(fake, DeviceMediaImporter { _, file, download, access ->
            check(access() && !foreground.get())
            saved.set(true)
            DeviceMediaSavedFile("fixture", download.sha256, file.name, "image/jpeg")
        }, foreground::get, GlassesSyncQueue::approved)
        val state = manager.refresh("fixture")
        val batch = if (automatic) DeviceMediaWatch("fixture", state.sourceVersion, setOf("PHOTO"), false, 5)
            else DeviceMediaBatch("fixture", state.sourceVersion, setOf(state.files.single().token))
        val run = SyncRun(batch, manager) { true }
        val notifications = requireNotNull(context.getSystemService(NotificationManager::class.java))
        GlassesSyncQueue.enqueue(context, run)
        try {
            withTimeout(25_000) {
                if (automatic) {
                    startedWatch.await()
                    check(manager.state.value.phase == "WATCHING")
                    check(run.remainingMs() in 1L..300_000L)
                    fun activityResumed() = compose.runOnUiThread {
                        androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                            .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).isNotEmpty()
                    }
                    check(activityResumed())
                    val command = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME")
                    android.os.ParcelFileDescriptor.AutoCloseInputStream(command).use { it.readBytes() }
                    while (activityResumed()) delay(50)
                    foreground.set(false)
                    newMedia.complete(Unit)
                }
                entered.await()
                foreground.set(false)
                val notice = whileWaiting {
                    notifications.activeNotifications.firstOrNull { it.notification.channelId == GlassesSyncQueue.CHANNEL }
                }.notification
                assertFalse(notice.extras.getString(android.app.Notification.EXTRA_TEXT).orEmpty().contains("fixture"))
                if (automatic) {
                    val watch = batch as DeviceMediaWatch
                    val pause = whileWaiting {
                        notifications.activeNotifications.firstOrNull { it.notification.channelId == GlassesSyncQueue.CHANNEL }
                            ?.notification?.actions?.firstOrNull { it.title.toString() == context.getString(R.string.gl_pause) }
                    }
                    pause.actionIntent.send()
                    watch.paused.first { it }
                    resume.complete(Unit)
                    manager.state.first { it.phase == "PAUSED" }
                    assertEquals(2, polls)
                    assertTrue(saved.get())
                    val continueAction = whileWaiting {
                        notifications.activeNotifications.firstOrNull { it.notification.channelId == GlassesSyncQueue.CHANNEL }
                            ?.notification?.actions?.firstOrNull { it.title.toString() == context.getString(R.string.gl_resume) }
                    }
                    continueAction.actionIntent.send()
                    watch.paused.first { !it }
                } else if (cancel) notice.actions.single().actionIntent.send() else resume.complete(Unit)
                GlassesSyncQueue.current.first { it == null }
                assertEquals(!cancel, saved.get())
                assertEquals(if (cancel) "CANCELLED" else "COMPLETED", manager.state.value.phase)
                if (automatic) {
                    assertEquals(4, polls)
                    val summary = requireNotNull(GlassesSyncQueue.lastSessions.value["fixture"])
                    assertEquals(1, summary.added)
                    assertEquals(0, summary.failed)
                    assertEquals("new.jpg", manager.state.value.saved.single().name)
                }
                assertFalse(GlassesSyncQueue.approved(batch))
                while (notifications.activeNotifications.any { it.notification.channelId == GlassesSyncQueue.CHANNEL }) delay(50)
            }
        } finally {
            run.revoked.set(true)
            resume.cancel()
        }
    }

    private suspend fun <T : Any> whileWaiting(read: () -> T?): T {
        while (true) { read()?.let { return it }; delay(50) }
    }
}
