package com.halo.app.wearables

import com.halo.sdk.runtime.wearables.*
import com.halo.sdk.runtime.wearables.frame.*
import java.net.Inet4Address
import java.net.InetAddress
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import org.junit.Assert.*
import org.junit.Test

class GlassesStreamTest {
    private class Link(val family: NativeFamily) : NativeByteLink {
        private val inbox = Channel<NativePacket>(Channel.UNLIMITED)
        override val incoming = inbox.receiveAsFlow()
        override val connected = MutableStateFlow(false)
        private val eye = EyeVueWire.Decoder()
        private val tune = TuneBudsWire.Decoder()
        val sent = mutableListOf<WearableFrame>()
        var rejection = 0
        override suspend fun open() { connected.value = true }
        override suspend fun close() { connected.value = false }
        override suspend fun write(bytes: ByteArray) {
            if (family == NativeFamily.EYEVUE) {
                for (frame in eye.append(bytes)) {
                    sent += frame
                    val response = when (frame.command) {
                        0x64 -> EyeVueWire.encode(0x64, "T123ABCD".toByteArray())
                        0x17 -> EyeVueWire.encode(0x17, byteArrayOf(8, 1, 0))
                        0x39, 0x67 -> EyeVueWire.encode(0x25, "Eye".toByteArray())
                        0x44 -> continue
                        else -> error("Unexpected EyeVue command")
                    }
                    inbox.send(NativePacket(response))
                }
            } else for (frame in tune.append(bytes)) {
                sent += frame
                suspend fun reply(cmd: Int, payload: ByteArray, type: Int = 2) {
                    TuneBudsWire.encode(cmd, payload, type = type).frames.forEach { inbox.send(NativePacket(it)) }
                }
                when (frame.command) {
                    0x27 -> reply(0x27, byteArrayOf(1, 1, 80, 0xa0.toByte(), 1, 1))
                    0xe2, 0xe6 -> reply(frame.command, byteArrayOf(0))
                    0xe7 -> {
                        reply(0xe8, "rtsp://192.168.10.2/live".toByteArray(), 3)
                        reply(0xe7, "http://192.168.10.2/files".toByteArray(), 3)
                        reply(0xe7, byteArrayOf(0))
                    }
                    0xe8 -> {
                        reply(0xe7, "http://192.168.10.2/files".toByteArray(), 3)
                        reply(0xe8, "rtsp://192.168.10.2/live".toByteArray(), 3)
                        reply(0xe8, byteArrayOf(rejection.toByte()))
                    }
                    else -> error("Unexpected TuneBuds command")
                }
            }
        }
    }

    private fun exercise(family: NativeFamily, run: suspend CoroutineScope.(Link, NativeWearableDriver) -> Unit) = runBlocking {
        val link = Link(family)
        val driver = NativeWearableDriver("fixture", family, { link }, 3000)
        try {
            driver.connect()
            link.sent.clear()
            run(link, driver)
        } finally { driver.dispose() }
    }

    @Test fun liveUsesOnlyE8AndClosesEvenWhenPlaybackIsCancelled() = exercise(NativeFamily.TUNEBUDS) { link, driver ->
        val version = driver.state.value.sourceVersion
        assertTrue(runCatching { driver.withTuneBudsPreview("fixture", "12345678", { true }, "old") {} }.isFailure)
        assertTrue(link.sent.isEmpty())
        val opened = CompletableDeferred<String>()
        val play = launch {
            driver.withTuneBudsPreview("fixture", "12345678", { true }, version) {
                opened.complete(it)
                awaitCancellation()
            }
        }
        assertEquals("rtsp://192.168.10.2/live", withTimeout(4500) { opened.await() })
        play.cancelAndJoin()
        assertEquals(listOf(0xe2, 0xe6, 0xe8, 0xe2), link.sent.map { it.command })
        assertArrayEquals(ByteArray(3), link.sent[2].payload)
        assertNull(driver.state.value.previewEndpoint)
        assertNull(driver.state.value.mediaEndpoint)
    }

    @Test fun negativeAckWinsOverEarlyEndpoint() = exercise(NativeFamily.TUNEBUDS) { link, driver ->
        link.rejection = 6
        val error = runCatching {
            driver.withTuneBudsPreview("fixture", "12345678", { true }, driver.state.value.sourceVersion) {
                fail("No video session on rejection")
            }
        }.exceptionOrNull()
        assertEquals(6, (error as NativeDeviceRejected).status)
        assertEquals(0xe2, link.sent.last().command)
    }

    @Test fun eyeVueUsesPreviewModeAndClosesOnPlayerFailure() = exercise(NativeFamily.EYEVUE) { link, driver ->
        assertTrue(runCatching { driver.withEyeVueMedia(false, true, { false }) { _, _ -> } }.isFailure)
        assertTrue(link.sent.isEmpty())
        for (direct in listOf(true, false)) {
            link.sent.clear()
            val failure = runCatching {
                driver.withEyeVueMedia(direct, preview = true) { ssid, project ->
                    assertEquals("Eye", ssid)
                    assertEquals("T123", project)
                    error("player")
                }
            }.exceptionOrNull()
            assertEquals("player", failure?.message)
            assertEquals(listOf(0x67, 0x44), link.sent.map { it.command })
            assertEquals(if (direct) 0x31 else 0x30, link.sent.first().payload.single().toInt())
        }
    }

    @Test fun modelSelectsNetworkAndEndpointCannotEscapeIt() {
        assertEquals(EyeLiveProfile.SK, EyeLiveProfile.from("SK01"))
        assertEquals(EyeLiveProfile.T, EyeLiveProfile.from("T123"))
        assertTrue(EyeLiveProfile.from("A012").p2p)
        for (bad in listOf("localhost", "127.0.0.1", "8.8.8.8", "192.168.2.255", "010.0.0.1",
            "x@192.168.1.1", "192.168.1.2:70000", "192.168.1.1/../path", "192.168.1.1/%0d", "[::1]",
            "192.168.1.1/%2e%2e/path", "192.168.1.1/live%2Ftrack", "192.168.1.1/live?q=%0A")) {
            assertTrue(bad, runCatching { StreamTarget.parse("rtsp://$bad") }.isFailure)
        }
        val target = StreamTarget.parse("rtsp://192.168.1.2:8554/live")
        fun local(ip: String) = InetAddress.getByName(ip) as Inet4Address
        assertTrue(target.belongsTo(local("192.168.1.3"), 24))
        assertFalse(target.belongsTo(local("192.168.1.2"), 24))
        assertFalse(target.belongsTo(local("192.168.2.2"), 24))
        assertFalse(target.belongsTo(local("192.168.1.3"), 8))
        val sockets = StreamSockets(target) { throw AssertionError("Unexpected socket") }
        assertTrue(runCatching { sockets.createSocket("192.168.1.5", 8554) }.exceptionOrNull() is java.io.IOException)
        assertTrue(runCatching { sockets.createSocket("192.168.1.2", 80) }.exceptionOrNull() is java.io.IOException)
    }

    @Test fun tuneProfilesReachTheExactStartCommand() = exercise(NativeFamily.TUNEBUDS) { link, driver ->
        val profiles = mapOf(TuneVideoProfile.LOW to byteArrayOf(1, 30, 60),
            TuneVideoProfile.BALANCED to byteArrayOf(4, 10, 15), TuneVideoProfile.HIGH to byteArrayOf(8, 0, 5))
        for ((quality, expected) in profiles) {
            link.sent.clear()
            driver.withTuneBudsPreview("fixture", "12345678", { true }, driver.state.value.sourceVersion, quality) {}
            assertArrayEquals(expected, link.sent.single { it.command == 0xe8 }.payload)
        }
        assertFalse(NativeAction.ORIENTATION in driver.supportedActions)
    }

    @Test fun frameOrientationUsesOneFixedReadWithBoundedResults() = runBlocking {
        val query = com.halo.sdk.runtime.wearables.frame.FrameStatusProtocol
        for (invalid in listOf("0,0", "180,181,0", "0,0,361", "0,NaN,0", "0,1.3,1e4", "0,0,0;")) {
            assertTrue(runCatching { query.direction(invalid) }.isFailure)
        }
        val replies = Channel<NativePacket>(Channel.UNLIMITED)
        val writes = mutableListOf<String>()
        val link = object : NativeByteLink {
            override val incoming = replies.receiveAsFlow()
            override val connected = MutableStateFlow(false)
            override val maxWriteBytes = 244
            override suspend fun open() { connected.value = true }
            override suspend fun close() { connected.value = false }
            override suspend fun write(bytes: ByteArray) {
                val command = bytes.decodeToString()
                writes += command
                val prefix = command.substringAfter("'").substringBefore("'")
                val value = when {
                    "frame.HARDWARE_VERSION" in command -> "Frame"
                    "frame.FIRMWARE_VERSION" in command -> "1.2"
                    "frame.battery_level()" in command -> "75"
                    "frame.imu.direction()" in command -> "4.5,-12,259"
                    else -> error("Unexpected command")
                }
                replies.send(NativePacket((prefix + value + ":H~").encodeToByteArray()))
            }
        }
        val driver = com.halo.sdk.runtime.wearables.frame.BrilliantFrameDriver("fixture", { link }, 2000)
        try {
            driver.connect()
            assertEquals(3, writes.size)
            val version = driver.state.value.sourceVersion
            driver.execute(NativeAction.ORIENTATION, version)
            assertEquals(NativeOrientation(4.5, -12.0, 259.0), driver.state.value.orientation)
            assertTrue(runCatching { driver.execute(NativeAction.ORIENTATION, version) }.isFailure)
            assertEquals(4, writes.size)
        } finally { driver.dispose() }
    }

    @Test fun fileSessionsUseTheMediaChannelAndCleanUp() = exercise(NativeFamily.TUNEBUDS) { link, driver ->
        val version = driver.state.value.sourceVersion
        assertTrue(runCatching { driver.withTuneBudsMedia("fixture", "12345678", { false }, version) {} }.isFailure)
        assertTrue(link.sent.isEmpty())
        driver.withTuneBudsMedia("fixture", "12345678", { true }, version) {
            assertEquals("http://192.168.10.2/files", it)
        }
        assertEquals(listOf(0xe2, 0xe6, 0xe7, 0xe2), link.sent.map { it.command })
        assertNull(driver.state.value.mediaEndpoint)
    }

    @Test fun eyeVueOriginalsAreDistinctFromPreview() = exercise(NativeFamily.EYEVUE) { link, driver ->
        driver.withEyeVueMedia(false) { ssid, _ -> assertEquals("Eye", ssid) }
        assertEquals(listOf(0x39, 0x44), link.sent.map { it.command })
    }

    private class FrameCamera(override val maxWriteBytes: Int = 244) : NativeByteLink {
        private val replies = Channel<NativePacket>(Channel.UNLIMITED)
        override val incoming = replies.receiveAsFlow()
        override val connected = MutableStateFlow(false)
        val writes = mutableListOf<String>()
        val chunks = ArrayDeque(listOf(byteArrayOf(-1,-40,0), byteArrayOf(1,-1,-39), byteArrayOf()))
        var polls = 0
        override suspend fun open() { connected.value = true }
        override suspend fun close() { connected.value = false }
        override suspend fun write(bytes: ByteArray) {
            require(bytes.size <= maxWriteBytes)
            val command = bytes.decodeToString()
            writes += command
            val tag = command.substringAfter("'").substringBefore("'")
            if ("frame.display.show()" in command) {
                val ack = command.substringAfter("print('").substringBefore("')")
                replies.send(NativePacket(ack.encodeToByteArray()))
                return
            }
            if ("frame.camera.read(" in command) {
                replies.send(NativePacket(byteArrayOf(1,2,3)))
                replies.send(NativePacket(byteArrayOf(1) + tag.encodeToByteArray() + chunks.removeFirst()))
                return
            }
            val value = when {
                "frame.HARDWARE_VERSION" in command -> "Frame"
                "frame.FIRMWARE_VERSION" in command -> "1.2"
                "frame.battery_level()" in command -> "75"
                "frame.camera.image_ready()" in command -> (++polls > 1).toString()
                "frame.camera.auto{}" in command || "frame.camera.capture{" in command -> "true"
                else -> error("Unknown operation")
            }
            val reply = (tag + value + if (tag.startsWith("~P")) ":P~" else ":H~").encodeToByteArray()
            replies.send(NativePacket(reply.copyOfRange(0, 4)))
            replies.send(NativePacket(reply.copyOfRange(4, reply.size)))
        }
    }

    @Test fun frameShutterConsumesConsentOnceAndCorrelatesEveryChunk() = runBlocking {
        val link = FrameCamera()
        val driver = com.halo.sdk.runtime.wearables.frame.BrilliantFrameDriver("fixture", { link }, 2000)
        try {
            driver.connect()
            val version = driver.state.value.sourceVersion
            assertTrue(driver.supportsPhotoReview)
            assertTrue(runCatching { driver.takeReviewedPhoto(version, { false }) {} }.isFailure)
            assertTrue(runCatching { driver.captureAiPhoto() }.isFailure)
            assertEquals(3, link.writes.size)
            val sizes = mutableListOf<Int>()
            val bytes = driver.takeReviewedPhoto(version, { true }, FrameSettings(FrameResolution.LARGE, FramePan.NEGATIVE)) { sizes += it }
            assertTrue(link.writes.single { "frame.camera.capture{" in it }.contains("resolution=720,quality='HIGH',pan=-140"))
            assertArrayEquals(byteArrayOf(-1,-40,0,1,-1,-39), bytes)
            assertEquals(listOf(3, 6), sizes)
            assertEquals(2, link.polls)
            assertTrue(runCatching { driver.takeReviewedPhoto(version, { true }) {} }.isFailure)
            assertEquals(1, link.writes.count { "frame.camera.capture{" in it })
            assertEquals(link.writes.size, link.writes.distinct().size)
            assertEquals(NativeStage.READY, driver.state.value.stage)
        } finally { driver.dispose() }
    }

    @Test fun framePhotoRejectsSmallLinksAndCorruption() = runBlocking {
        for (capacity in listOf(128, 244)) {
            val link = FrameCamera(capacity)
            link.chunks.clear()
            link.chunks.addLast(byteArrayOf(5, 6))
            link.chunks.addLast(byteArrayOf())
            val driver = com.halo.sdk.runtime.wearables.frame.BrilliantFrameDriver("fixture", { link }, 2000)
            try {
                driver.connect()
                val version = driver.state.value.sourceVersion
                assertTrue(runCatching { driver.takeReviewedPhoto(version, { true }) {} }.isFailure)
                if (capacity == 128) assertEquals(3, link.writes.size)
                else assertFalse(link.connected.value)
            } finally { driver.dispose() }
        }
    }

    @Test fun framePhotoStopsBeforeShutterIfPermissionChanges() = runBlocking {
        val link = FrameCamera()
        val driver = com.halo.sdk.runtime.wearables.frame.BrilliantFrameDriver("fixture", { link }, 2000)
        try {
            driver.connect()
            val version = driver.state.value.sourceVersion
            assertTrue(runCatching { driver.takeReviewedPhoto(version, { link.writes.size < 5 }) {} }.isFailure)
            assertTrue(link.writes.none { "capture{" in it })
            assertFalse(link.connected.value)
        } finally { driver.dispose() }
    }

    @Test fun frameReadoutEncodesOnlyTheSelectedPageAndClearsIt() = runBlocking {
        val link = FrameCamera(180)
        val driver = com.halo.sdk.runtime.wearables.frame.BrilliantFrameDriver("fixture", { link }, 2000)
        try {
            driver.connect()
            val version = driver.state.value.sourceVersion
            assertTrue(runCatching { driver.showReviewedPage(version, "a".repeat(17)) { true } }.isFailure)
            assertTrue(runCatching { driver.showReviewedPage(version, "no") { false } }.isFailure)
            assertTrue(runCatching { driver.showReviewedPage(version, "a\nb") { true } }.isFailure)
            assertEquals(3, link.writes.size)
            driver.showReviewedPage(version, "Hello'\\;12345678") { true }
            val commands = link.writes.drop(3)
            assertEquals(2, commands.size)
            assertTrue(commands.first().startsWith("frame.display.text('\\072\\101"))
            assertTrue(commands.first().contains("\\039\\092\\059"))
            assertFalse(commands.first().contains("Hello"))
            assertTrue(commands.last().startsWith("frame.display.show();print("))
            assertTrue(runCatching { driver.showReviewedPage(version, "no") { true } }.isFailure)
            assertEquals(5, link.writes.size)
        } finally { driver.dispose() }
    }

    @Test fun readoutPagesAndCollectedLinesHaveIndependentBounds() {
        val display = com.halo.sdk.runtime.wearables.frame.FrameReadout
        assertEquals(listOf("HALO is ready", "for this page"), display.pages("HALO is ready for this page"))
        assertTrue(display.pages("Здравствуйте").all { it.toByteArray().size <= 16 })
        assertTrue(display.pages("a\u202eb").isEmpty())
        assertEquals(listOf("A B", "C"), collectedLines(listOf("A B"), listOf(" a   b", "", "C", "c")))
        assertEquals(40, collectedLines(emptyList(), (0..100).map(Int::toString)).size)
    }
}
