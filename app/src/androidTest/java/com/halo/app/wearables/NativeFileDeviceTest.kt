package com.halo.app.wearables

import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.sdk.runtime.wearables.media.*
import java.io.File
import java.net.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeFileDeviceTest {
    @Test fun listRevalidateDownloadAndRefuseRedirects() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "test-" + UUID.randomUUID())
        val address = InetAddress.getByName("127.0.0.1")
        try {
            MockWebServer().use { server ->
                server.start(address, 0)
                val target = StreamTarget.media("http://192.168.33.2:8080/a/")
                val link = LiveLink(target, StreamSockets(target) {
                    // Only the test socket connects to loopback. Assert what the production client selected first.
                    object : Socket(Proxy.NO_PROXY) {
                        override fun connect(endpoint: SocketAddress, timeout: Int) {
                            check(endpoint == InetSocketAddress(target.remote, target.port))
                            super.connect(InetSocketAddress(address, server.port), timeout)
                        }
                    }
                })
                val media = NativeFileTransport("pair", link, NativeMediaCatalog.TUNE, root) { true }
                media.use {
                    val saved = mutableListOf<String>()
                    val manager = DeviceMediaManager(media, DeviceMediaImporter { _, file, download, valid ->
                        check(valid() && File(download.localPath).readText() == "abc")
                        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", download.sha256)
                        saved += file.name
                        DeviceMediaSavedFile("fixture", "digest", file.name, "image/jpeg")
                    }, { true })
                    repeat(2) { server.enqueue(MockResponse().setBody("""{"files":["photo 1.jpg","clip.mp4"]}""")) }
                    server.enqueue(MockResponse().setBody("abc"))
                    server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "http://192.168.33.3/redirect"))
                    runBlocking {
                        val catalog = manager.refresh("pair")
                        val receipt = manager.importSelected("pair", catalog.sourceVersion, catalog.files.map { it.token }.toSet())
                        assertEquals("PARTIAL", receipt.phase)
                        assertEquals("clip.mp4", receipt.failedFiles.single().name)
                        assertEquals(listOf("photo 1.jpg"), saved)
                    }
                    val paths = List(4) { server.takeRequest(2, TimeUnit.SECONDS)?.path }
                    assertEquals(listOf("/a/media.config", "/a/media.config", "/a/photo%201.jpg", "/a/clip.mp4"), paths)
                    assertEquals(4, server.requestCount)
                    assertTrue(root.listFiles().isNullOrEmpty())
                }
            }
        } finally { root.deleteRecursively() }
    }
}
