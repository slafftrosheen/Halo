package com.halo.drivers.heycyan.codec

import com.halo.drivers.heycyan.capability.*
import com.halo.drivers.heycyan.protocol.*
import java.time.*
import java.util.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HeyCyanSettingsTest {
    private val router = HeyCyanEventRouter(HeyCyanResponseDecoder())
    private val notify = UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")
    private val reducer = HeyCyanDeviceStateReducer()
    private fun read(packet: ByteArray) = reducer.reduce(HeyCyanDeviceState(), router.decode(notify, packet), 99L)

    @Test fun sdkClockUsesLocalDateRolloverAndHalfHourOffsets() {
        val at = Instant.parse("2026-12-31T18:29:59Z")
        assertArrayEquals(byteArrayOf(0x27, 1, 1, 0, 0, 0, 14, 12, 1),
            clockPayload(at, ZoneId.of("Asia/Kolkata"), Locale.forLanguageTag("pl")))
        assertArrayEquals(byteArrayOf(0x26, 0x12, 0x31, 0x13, 0x30, 0, 1, 39, 1),
            clockPayload(at, ZoneOffset.ofHours(-5), Locale.ENGLISH))
        assertNull(clockPayload(at, ZoneId.of("Asia/Kathmandu"), Locale.ENGLISH))
    }

    @Test fun unsolicitedReportsRequireValidFramesAndActiveFlags() {
        fun notifyEvent(vararg bytes: Byte) = router.decode(notify, HeyCyanWireFrameCodec.encode(0x73, bytes))
        assertEquals(HeyCyanEvent.BatteryUpdated(15, true), notifyEvent(5, 15, 1))
        assertFalse(notifyEvent(5, 110, 0) is HeyCyanEvent.BatteryUpdated)
        assertFalse(notifyEvent(5, 25) is HeyCyanEvent.BatteryUpdated)
        assertEquals(HeyCyanEvent.VoiceActivationStarted, notifyEvent(3, 1))
        assertNotEquals(HeyCyanEvent.VoiceActivationStarted, notifyEvent(3, 0))
        assertNotEquals(HeyCyanEvent.UnbindApp, notifyEvent(13, 0))
        val damaged = HeyCyanWireFrameCodec.encode(0x73, byteArrayOf(3, 1))
        damaged[4] = (damaged[4].toInt() xor 1).toByte()
        assertNotEquals(HeyCyanEvent.VoiceActivationStarted, router.decode(notify, damaged))
    }

    @Test fun notificationAndReadUseVendorCurrentFields() {
        for (report in listOf(false, true)) {
            val payload = byteArrayOf(if (report) 0x12 else 1, 1, 0, 15, 7, 2, 1, 20, 12, 3, 0, 25, 23, 1)
            fun frame() = HeyCyanWireFrameCodec.encode(if (report) 0x73 else 0x51, payload)
            assertEquals(VolumeState(7, 12, 23, 99L, 0..15, 1..20, 0..25, 1), read(frame()).volumeState)
            assertNull(read(frame().apply { this[4] = (this[4].toInt() xor 1).toByte() }).volumeState)
            payload[4] = 18
            assertNull(read(frame()).volumeState)
        }
    }

    @Test fun versionBoundariesAreByteLengthsAndMalformedRepliesStayUnknown() {
        val body = byteArrayOf(0, 2, 0, 1, 0, 3, 0, 1, 0) + "f1HW12B".toByteArray()
        assertEquals(VersionInfo("H", "f1", "B", "W12"), read(HeyCyanWireFrameCodec.encode(0x43, body)).version)
        body[1] = 80
        assertNull(read(HeyCyanWireFrameCodec.encode(0x43, body)).version)
        assertEquals(1800, read(HeyCyanWireFrameCodec.encode(0x41, byteArrayOf(1, 6, 0, 8, 7))).audioLimitSeconds)
        assertEquals(60, read(HeyCyanWireFrameCodec.encode(0x41, byteArrayOf(1, 2, 1, 60, 0))).videoLimitSeconds)
    }

    @Test fun detectionReadbackRequiresValidActionSizeAndValue() {
        fun wake(vararg bytes: Byte) = read(HeyCyanWireFrameCodec.encode(0x44, bytes)).voiceWake
        assertEquals(DetectionReading(false, 99L), wake(1, 0))
        assertEquals(DetectionReading(true, 99L), wake(1, 1))
        assertNull(wake(1, 2))
        assertNull(wake(1))
        assertNull(wake(2, 1))
        assertNull(wake(1, 0, 0))
        assertNull(read(HeyCyanWireFrameCodec.encode(0x46, byteArrayOf(1, 1)).apply {
            this[4] = (this[4].toInt() xor 1).toByte()
        }).wearDetection)
        assertEquals(GlassesFeatures(false, false, true, 32, 99L),
            read(HeyCyanWireFrameCodec.encode(0x47, byteArrayOf(1, 32, 1, 1, 0))).features)
    }

    @Test fun readReviewWriteAndVerifyOnlyAgainstOriginalSession() = runBlocking {
        val store = HeyCyanDeviceStateStore()
        store.beginConnection("00:11:22:33:44:55")
        store.updateConnection(HeyCyanConnectionState.READY)
        val owner = requireNotNull(store.state.value.transportIdentity)
        val writes = mutableListOf<ByteArray>()
        var wake: Byte = 0
        var levels = byteArrayOf(1, 1, 0, 15, 7, 2, 1, 20, 12, 3, 0, 25, 23, 1)
        var at = System.currentTimeMillis() - 3000
        val executor = DefaultHeyCyanCommandExecutor(object : HeyCyanCommandTransport {
            override suspend fun send(bytes: ByteArray): Result<Unit> {
                val packet = HeyCyanWireFrameCodec.decode(bytes) as WireFrameDecodeResult.Success
                if (packet.payload.first().toInt() == 2) {
                    writes.add(bytes)
                    when (packet.action.toInt()) {
                        0x44 -> wake = packet.payload[1]
                        0x51 -> levels = packet.payload.copyOf().apply { this[0] = 1 }
                        // A simulated unchanged wear response must never confirm the setting.
                    }
                } else {
                    val response = when (packet.action.toInt()) {
                        0x44 -> byteArrayOf(1, wake)
                        0x46 -> byteArrayOf(1, 1)
                        0x47 -> byteArrayOf(1, 14, 1, 0, 1)
                        0x51 -> levels
                        else -> error("Unexpected command")
                    }
                    store.apply(router.decode(notify, HeyCyanWireFrameCodec.encode(packet.action, response)), ++at)
                }
                return Result.success(Unit)
            }
        })
        val controller = HeyCyanCapabilityController(executor, store).settings
        val seen = controller.refresh(owner)
        assertTrue(seen.adjustable)
        assertEquals(true, seen.wearEnabled)
        assertEquals(false, seen.voiceEnabled)
        assertFalse(controller.change(owner.copy(), seen, GlassesSetting.VOICE_WAKE, 1))
        assertFalse(controller.change(owner, seen, GlassesSetting.MUSIC, 16))
        assertTrue(writes.isEmpty())
        assertTrue(controller.change(owner, seen, GlassesSetting.VOICE_WAKE, 1))
        assertArrayEquals(HeyCyanWireFrameCodec.encode(0x44, byteArrayOf(2, 1)), writes.single())
        assertFalse(controller.change(owner, seen, GlassesSetting.VOICE_WAKE, 1))
        assertFalse(controller.change(owner, controller.refresh(owner), GlassesSetting.WEAR, 0))
        assertTrue(controller.change(owner, controller.refresh(owner), GlassesSetting.CALL, 4))
        assertArrayEquals(HeyCyanWireFrameCodec.encode(0x51,
            byteArrayOf(2, 1, 0, 15, 7, 2, 1, 20, 4, 3, 0, 25, 23, 1)), writes.last())
        assertFalse(controller.change(owner, seen, GlassesSetting.MUSIC, 6))
        assertEquals(3, writes.size)
    }

    @Test fun manualReadAndClockRequireTheSameReadyConnection() = runBlocking {
        val sent = mutableListOf<ByteArray>()
        val exec = DefaultHeyCyanCommandExecutor(object : HeyCyanCommandTransport {
            override suspend fun send(bytes: ByteArray): Result<Unit> { sent.add(bytes); return Result.success(Unit) }
        })
        val state = HeyCyanDeviceStateStore()
        state.beginConnection("00:11:22:33:44:55")
        val owner = requireNotNull(state.state.value.transportIdentity)
        val controller = HeyCyanCapabilityController(exec, state)
        assertTrue(controller.requestVolume(owner).isFailure)
        state.updateConnection(HeyCyanConnectionState.READY)
        assertTrue(controller.requestVolume(owner).isSuccess)
        assertArrayEquals(HeyCyanWireFrameCodec.encode(0x51, byteArrayOf(1)), sent.single())
        assertTrue(controller.sendPhoneTime(owner.copy()).isFailure)
        state.apply(HeyCyanEvent.RecordingStateChanged(HeyCyanMode.VIDEO, true))
        assertTrue(controller.sendPhoneTime(owner).isFailure)
        assertEquals(1, sent.size)
    }
}
