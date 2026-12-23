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

    private suspend fun transfer(cancel: Boolean) {
        val foreground = AtomicBoolean(true)
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val saved = AtomicBoolean()
        val fake = object : DeviceMediaTransport, DeviceMediaSession {
            override val files = listOf(DeviceMediaEntry("fixture", "fixture.jpg", "PHOTO", 3))
            override suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean,
                block: suspend (DeviceMediaSession) -> T): T {
                check(allowed())
                return block(this)
            }
            override suspend fun download(file: DeviceMediaEntry, progress: (Long, Long?) -> Unit): DeviceMediaDownload {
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
        val batch = DeviceMediaBatch("fixture", state.sourceVersion, setOf(state.files.single().token))
        val run = SyncRun(batch, manager) { true }
        val notifications = requireNotNull(context.getSystemService(NotificationManager::class.java))
        GlassesSyncQueue.enqueue(context, run)
        try {
            withTimeout(15_000) {
                entered.await()
                foreground.set(false)
                val notice = whileWaiting {
                    notifications.activeNotifications.firstOrNull { it.notification.channelId == GlassesSyncQueue.CHANNEL }
                }.notification
                assertFalse(notice.extras.getString(android.app.Notification.EXTRA_TEXT).orEmpty().contains("fixture"))
                if (cancel) notice.actions.single().actionIntent.send() else resume.complete(Unit)
                GlassesSyncQueue.current.first { it == null }
                assertEquals(!cancel, saved.get())
                assertEquals(if (cancel) "CANCELLED" else "COMPLETED", manager.state.value.phase)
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
