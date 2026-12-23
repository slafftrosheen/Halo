package com.halo.app.wearables

import com.halo.sdk.runtime.wearables.*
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
                        0x67 -> EyeVueWire.encode(0x25, "Eye".toByteArray())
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
}
