package com.halo.app.ui.screens.devices

import android.graphics.Bitmap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.halo.app.audio.HeyCyanAudioPairingState
import com.halo.app.capture.WearableCaptureStatus
import com.halo.app.ui.theme.*
import com.halo.drivers.heycyan.protocol.*
import com.halo.drivers.heycyan.codec.HeyCyanEventRouter
import com.halo.drivers.heycyan.codec.HeyCyanResponseDecoder
import com.halo.drivers.heycyan.codec.HeyCyanWireFrameCodec
import com.halo.drivers.heycyan.capability.HeyCyanCapabilityController
import com.halo.drivers.heycyan.capability.HeyCyanCommandExecutor
import com.halo.sdk.runtime.embodiment.DeviceKind
import com.halo.sdk.runtime.embodiment.SessionState
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Compose controls, simulated selected pair. No Bluetooth operations. */
@RunWith(AndroidJUnit4::class)
class GlassesControlsDeviceTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun settingsAreReadBeforeReviewAndCancellationNeverWrites() {
        val store = HeyCyanDeviceStateStore()
        store.beginConnection("00:11:22:33:44:55")
        store.updateConnection(HeyCyanConnectionState.READY)
        val owner = requireNotNull(store.state.value.transportIdentity)
        val router = HeyCyanEventRouter(HeyCyanResponseDecoder())
        val uuid = java.util.UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")
        var changes = 0
        var wake = false
        var timestamp = System.currentTimeMillis() - 200
        fun reply(action: Byte, vararg bytes: Byte) {
            store.apply(router.decode(uuid, HeyCyanWireFrameCodec.encode(action, bytes)), ++timestamp)
        }
        val controller = HeyCyanCapabilityController(object : HeyCyanCommandExecutor {
            override suspend fun execute(command: HeyCyanCommand): Result<Unit> {
                when (command) {
                    HeyCyanCommand.ReadFeatures -> reply(0x47, 1, 5, 1, 0, 1)
                    HeyCyanCommand.GetVolume -> reply(0x51, 1, 1, 0, 10, 4, 2, 0, 10, 3, 3, 0, 10, 6, 2)
                    is HeyCyanCommand.Detection -> {
                        if (command.set != null) { changes++; wake = command.set == true }
                        else if (command.wake) reply(0x44, 1, if (wake) 1 else 0)
                        else reply(0x46, 1, 0)
                    }
                    else -> error("Unexpected action")
                }
                return Result.success(Unit)
            }
        }, store).settings
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                Surface(Modifier.fillMaxSize().testTag("settings")) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        GlassesPreferencesPanel("fixture", true, { controller.refresh(owner) }) { snapshot, key, value ->
                            controller.change(owner, snapshot, key, value)
                        }
                    }
                }
            }
        }
        fun node(text: Int) = compose.onNodeWithText(context.getString(text))
        node(R.string.cyan_wake).assertDoesNotExist()
        node(R.string.cyan_settings).performClick()
        node(R.string.cyan_wear).assertExists()
        node(R.string.cyan_calls).assertExists()
        File(context.cacheDir, "glasses-settings-fixture.png").outputStream().use {
            compose.onNodeWithTag("settings").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        node(R.string.cyan_wake).performClick()
        node(android.R.string.cancel).performClick()
        compose.runOnIdle { assertEquals(0, changes) }
        node(R.string.cyan_wake).performClick()
        node(R.string.cyan_apply).performClick()
        node(R.string.cyan_verified).assertExists()
        compose.runOnIdle { assertEquals(1, changes); assertTrue(wake) }
    }

    @Test fun reviewedActions() {
        var requests = 0
        val selected = mutableIntStateOf(0)
        val ready = mutableStateOf(true)
        val device = GenericDeviceUiState("fixture", "A2", DeviceKind.HEYCYAN_GLASSES, true,
            "Ready", false, "12%", firmware = "A2", lastSeen = "Now", sessionState = SessionState.READY,
            hasLiveGlasses = true, glassBattery = BatteryState(12, false), glassVolume =
                com.halo.drivers.heycyan.protocol.VolumeState(7, 5, 3, 1L, 0..15, 1..10, 0..8, 2),
            glassVersions = com.halo.drivers.heycyan.protocol.VersionInfo("test-bt", "A2", "test-wifi", "test-fw"))
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                Surface(Modifier.fillMaxSize().testTag("panel")) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        GlassesControlsContent(device.takeIf { ready.value }, HeyCyanAudioPairingState.NotAssociated,
                            WearableCaptureStatus(), {}, {}, {}, {}, {}, {}, {}, {}, {}, onRefreshInfo = {},
                            duration = selected.intValue, onDuration = { selected.intValue = it },
                            clock = { enabled -> GlassesClockControl("fixture", enabled) { suspend { requests++; true } } },
                            companionTools = { GlassesCompanionTools(it) })
                    }
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.cyan_charge)).assertExists()
        compose.onNodeWithText(context.getString(R.string.cyan_seconds, 30)).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.cyan_timer_help)).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertEquals(30, selected.intValue) }
        File(context.cacheDir, "glasses-controls-fixture.png").outputStream().use {
            compose.onNodeWithTag("panel").captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        compose.onNodeWithText(context.getString(R.string.cyan_companion)).performScrollTo().performClick()
        compose.onNodeWithText(context.getString(R.string.cyan_translate)).assertExists()
        androidx.test.espresso.Espresso.pressBack()
        val clock = context.getString(R.string.cyan_clock)
        compose.onNodeWithText(clock).performScrollTo().performClick()
        compose.onNodeWithText("test-bt").assertExists()
        compose.onNodeWithText("test-wifi").assertExists()
        compose.onNodeWithText("7  (0–15)").assertExists()
        compose.runOnIdle { assertEquals(0, requests) }
        compose.onNodeWithText(context.getString(android.R.string.cancel)).performClick()
        compose.onNodeWithText(clock).performScrollTo().performClick()
        compose.onNode(hasText(clock) and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithText(context.getString(R.string.cyan_sent)).assertExists()
        compose.runOnIdle { assertEquals(1, requests); ready.value = false }
        compose.onNodeWithText(clock).assertDoesNotExist()
    }
}
