package com.halo.app.ui.screens.devices

import com.halo.app.di.statusSnapshot
import com.halo.sdk.runtime.*
import com.halo.sdk.runtime.embodiment.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import com.halo.drivers.heycyan.protocol.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class GlassesExtrasTest {
    private val identity = HeyCyanTransportIdentity("AA:BB:CC:DD:EE:FF")
    private val connected = HeyCyanDeviceState(connection = HeyCyanConnectionState.READY,
        transportIdentity = identity, battery = BatteryState(15, false, 900000))

    @Test fun companionToolsUseKnownDestinations() {
        assertEquals(6, glassesCompanionTools.map { it.first }.distinct().size)
        for ((route, _) in glassesCompanionTools) assertTrue(route in com.halo.app.ui.shell.HaloScreenCatalog.screens)
    }

    @Test fun lowChargeAndReadStatusAreScoped() {
        assertTrue(connected.battery.needsCharge(900001))
        assertFalse(connected.battery.needsCharge(1500001))
        assertFalse(BatteryState(12, true, 900000).needsCharge(900001))
        val row = connected.copy(mediaCounts = MediaCounts(3, 1, 2, 4), inventoryAtMillis = 899000,
            volumeState = VolumeState(6, 4, 2, 1))
        val status = requireNotNull(row.statusSnapshot(900001))
        assertTrue(status.contains("photos"))
        assertFalse(status.contains("music") || status.contains("AA:BB"))
        assertNull(row.statusSnapshot(1200001))
        assertNull(row.copy(transportIdentity = null).statusSnapshot(900001))
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun boundedClip() = runTest {
        val events = MutableSharedFlow<HaloEvent>()
        val bus = object : EventBus {
            override suspend fun publish(event: HaloEvent) = events.emit(event)
            override fun events(): Flow<HaloEvent> = events
            override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> =
                events.filter { type.isInstance(it) }.map { type.cast(it)!! }
        }
        val timer = GlassesClipTimer(this, bus) { testScheduler.currentTime }
        var state = connected
        val sent = mutableListOf<IntentKind>()
        fun start() = timer.start("pair", 15, true, { state }) { intent, guard ->
            assertTrue(guard())
            sent.add(intent.kind)
            state = HeyCyanDeviceStateReducer().reduce(state,
                HeyCyanEvent.RecordingStateChanged(HeyCyanMode.VIDEO, intent.kind == IntentKind.START_VIDEO), 100L)
            bus.publish(EmbodimentExecutionEvent(device = com.halo.sdk.runtime.DeviceIdentity("pair", "A2", "Test"),
                result = ExecutionResult(intent.intentId, ExecutionStatus.SUCCEEDED, timestamp = 100L, embodimentId = "pair")))
        }
        start()
        advanceTimeBy(14_000)
        assertEquals(listOf(IntentKind.START_VIDEO), sent)
        advanceUntilIdle()
        assertEquals(listOf(IntentKind.START_VIDEO, IntentKind.STOP_VIDEO), sent)
        assertEquals(GlassesClip.Phase.STOPPED, timer.state.value?.phase)
        start()
        advanceTimeBy(2_000)
        state = state.copy(transportIdentity = identity.copy())
        advanceUntilIdle()
        assertEquals(3, sent.size)
        assertEquals(GlassesClip.Phase.CHECK, timer.state.value?.phase)
    }

    @Test fun replacementOrDifferentRecordingCannotBeStoppedByTimer() {
        val active = connected.copy(recordingRevision = 1, videoRecordingState = VideoRecordingState.RECORDING)
        assertTrue(active.ownsClip(identity, 1, true))
        assertFalse(active.ownsClip(identity, 1, false))
        assertFalse(active.ownsClip(identity.copy(), 1, true))
        assertFalse(active.copy(recordingRevision = 3).ownsClip(identity, 1, true))
        assertFalse(active.copy(connection = HeyCyanConnectionState.ERROR).ownsClip(identity, 1, true))
    }
}
