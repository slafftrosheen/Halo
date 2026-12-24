package com.halo.app.wearables

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import android.util.Base64
import android.view.TextureView
import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.ui.cards.*
import com.halo.sdk.runtime.wearables.frame.*
import com.halo.sdk.runtime.wearables.media.DeviceMediaDownload
import com.halo.app.R
import com.halo.app.ui.theme.*
import java.io.*
import java.net.*
import java.util.concurrent.atomic.AtomicReference
import javax.net.SocketFactory
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GlassesVideoDeviceTest {
    @get:Rule val compose = createComposeRule()

    private fun fixtureContext(): android.content.Context {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        return InstrumentationRegistry.getInstrumentation().targetContext
    }

    @Test fun qrRoundTripAndCameraSettings() {
        val context = fixtureContext()
        val payload = "https://example.org/Rīga"
        val image = localQr(payload)
        assertEquals(payload, runBlocking { readGlassesCode(image)?.value })
        val settings = mutableStateOf(FrameSettings())
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                Column(Modifier.width(320.dp).testTag("codes").padding(12.dp)) {
                    FrameSettingsPicker(settings.value) { settings.value = it }
                    CameraLens(1, { true }, { image }) { error("Scan must not open review") }
                }
            }
        }
        compose.onNodeWithText("720 × 720").performClick()
        compose.onNodeWithText("+140").performClick()
        compose.onNodeWithText(context.getString(R.string.gl_code)).performScrollTo().performClick()
        compose.waitUntil(15000) { compose.onAllNodesWithText(payload, substring = true).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(payload, substring = true).performScrollTo().assertIsDisplayed()
        assertEquals(FrameSettings(FrameResolution.LARGE, FramePan.POSITIVE), settings.value)
        val shot = compose.onNodeWithTag("codes").captureToImage().asAndroidBitmap()
        File(context.cacheDir, "glasses-codes-fixture.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun sensitiveCodeNeedsExplicitReveal() {
        val context = fixtureContext()
        val payload = "WIFI:T:nopass;S:EXAMPLE;;"
        val image = localQr(payload)
        compose.setContent {
            HaloTheme(darkTheme = true, palette = HaloPalette(HaloAccent.BLUE)) { ReadCodeButton(image) }
        }
        compose.onNodeWithText(context.getString(R.string.ob_read_code)).performClick()
        val reveal = context.getString(R.string.ob_reveal)
        compose.waitUntil(15000) { compose.onAllNodesWithText(reveal).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(payload).assertDoesNotExist()
        compose.onNodeWithText(reveal).performClick()
        compose.onNodeWithText(payload).assertIsDisplayed()
        compose.onNodeWithText(context.getString(R.string.ob_hide_code)).performClick()
        compose.onNodeWithText(payload).assertDoesNotExist()
    }

    @Test fun archiveSearchTextAndLocalQr() {
        val context = fixtureContext()
        val rows = listOf(ArchiveRow("main.go", 14, "package main\n"), ArchiveRow("logo.png", 45, null))
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                androidx.compose.material3.Surface {
                    Column(Modifier.width(320.dp).testTag("archive").padding(12.dp)) { ArchivePreview(rows) }
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput(".go")
        compose.onNodeWithText("logo.png").assertDoesNotExist()
        compose.onNodeWithText("main.go").performClick()
        compose.onNodeWithText(context.getString(R.string.ob_find)).performClick()
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("package")
        compose.onNodeWithText(context.getString(R.string.ob_hit, 1, 1, "1")).assertExists()
        val qr = context.getString(R.string.ob_qr)
        compose.onNodeWithText(qr).performClick()
        compose.waitUntil(15000) { compose.onAllNodesWithContentDescription(qr).fetchSemanticsNodes().isNotEmpty() }
        val shot = compose.onNodeWithTag("archive").captureToImage().asAndroidBitmap()
        File(context.cacheDir, "archive-fixture.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun largeJpegAndOriginalIntegrity() {
        val context = fixtureContext()
        val image = Bitmap.createBitmap(720, 720, Bitmap.Config.ARGB_8888)
        val bytes = ByteArrayOutputStream().also { image.compress(Bitmap.CompressFormat.JPEG, 92, it) }.toByteArray()
        assertEquals(720, decodeFramePhoto(bytes, FrameResolution.LARGE).width)
        assertTrue(runCatching { decodeFramePhoto(bytes) }.isFailure)
        val temp = File.createTempFile("photo", ".jpg", context.cacheDir)
        try {
            temp.writeBytes(bytes)
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val transfer = DeviceMediaDownload(temp.path, hash, temp.length())
            runBlocking {
                assertArrayEquals(bytes, verifiedOriginal(transfer).bytes)
                assertTrue(runCatching { verifiedOriginal(transfer.copy(sha256 = "0".repeat(64))) }.isFailure)
                assertTrue(runCatching { verifiedOriginal(transfer.copy(bytes = 1L)) }.isFailure)
            }
        } finally { temp.delete() }
    }

    @Test fun onDeviceTextAndReviewUseTheSameFrame() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val photo = Bitmap.createBitmap(900, 540, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(photo)
        canvas.drawColor(Color.WHITE)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 108f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        canvas.drawText("HALO 2026", 100f, 290f, paint)
        val reviewed = CompletableDeferred<ByteArray>()
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                Box(Modifier.width(346.dp).testTag("lens")) {
                    GlassesPreviewContent(false, R.string.gl_request_camera, 1, 900f / 540f, photo, {}, {}) {
                        CameraLens(1, { true }, { photo }) { reviewed.complete(encodePreview(it).bytes) }
                    }
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.gl_read)).performClick()
        compose.waitUntil(30_000) {
            compose.onAllNodesWithText("2026", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        val image = compose.onNodeWithTag("lens").captureToImage().asAndroidBitmap()
        File(context.cacheDir, "glasses-lens-fixture.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        compose.onNodeWithText(context.getString(R.string.gl_scene)).performClick()
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText(context.getString(R.string.gl_scanning)).fetchSemanticsNodes().isEmpty()
        }
        compose.onNodeWithText(context.getString(R.string.gl_ai_error)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.gl_review_sample)).performScrollTo().performClick()
        val bytes = runBlocking { withTimeout(5000) { reviewed.await() } }
        assertEquals(900, android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size).width)
    }

    @Test fun translateCameraPhraseOfflineAndReviewTheAnalyzedFrame() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val frame = Bitmap.createBitmap(900, 540, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(frame)
        canvas.drawColor(Color.WHITE)
        canvas.drawText("Hello!", 180f, 308f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 152f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        val changed = Bitmap.createBitmap(900, 540, Bitmap.Config.ARGB_8888)
        val reviewed = CompletableDeferred<Bitmap>()
        var input = frame
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                Box(Modifier.width(356.dp).testTag("translate")) {
                    GlassesPreviewContent(false, R.string.gl_request_camera, 1, 900f / 540f, frame, {}, {}) {
                        CameraLens(1, { true }, { input }) { reviewed.complete(it) }
                    }
                }
            }
        }
        compose.onNodeWithText(context.getString(R.string.gl_translate)).performScrollTo().performClick()
        val translated = context.resources.getStringArray(R.array.quick_phrases_ru).first()
        compose.waitUntil(30_000) { compose.onAllNodesWithText(translated).fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle { input = changed }
        val image = compose.onNodeWithTag("translate").captureToImage().asAndroidBitmap()
        File(context.cacheDir, "glasses-translation-fixture.png").outputStream().use {
            image.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        compose.onNodeWithText(context.getString(R.string.gl_review_sample)).performScrollTo().performClick()
        assertSame(frame, runBlocking { withTimeout(5000) { reviewed.await() } })
    }

    @Test fun frameJpegReviewKeepsInspectedCropAndRejectsOtherSizes() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val image = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(image)
        canvas.drawColor(Color.BLACK)
        canvas.drawRect(115f,115f,396f,396f,android.graphics.Paint().apply { color = Color.WHITE })
        canvas.drawText("HALO", 170f, 275f, android.graphics.Paint().apply { color = Color.BLACK; textSize = 56f })
        val frame = decodeFramePhoto(runBlocking { encodePreview(image).bytes })
        assertTrue(runCatching {
            val small = Bitmap.createBitmap(32,32, Bitmap.Config.ARGB_8888)
            decodeFramePhoto(runBlocking { encodePreview(small).bytes })
        }.isFailure)
        val reviewed = CompletableDeferred<Bitmap>()
        val held = AtomicReference<Bitmap?>()
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                var current by remember { mutableStateOf<Bitmap?>(null) }
                Box(Modifier.width(346.dp).testTag("frame")) {
                    GlassesPreviewContent(false, R.string.gl_request_camera, 1, 1f, frame, {}, {},
                        frameStatus = context.getString(R.string.gl_frame_ready), inspection = current) {
                        CameraLens(1, { true }, { frame }, onInspect = { current = it; held.set(it) }) { reviewed.complete(it) }
                    }
                }
            }
        }
        fun tap(id: Int) = compose.onNodeWithText(context.getString(id)).performScrollTo().performClick()
        tap(R.string.gl_hold)
        compose.waitUntil(5000) { held.get() === frame }
        tap(R.string.gl_zoom)
        compose.waitUntil(5000) { held.get()?.width == 256 }
        tap(R.string.gl_read)
        compose.waitUntil(15_000) { compose.onAllNodesWithText("HALO").fetchSemanticsNodes().isNotEmpty() }
        val screen = compose.onNodeWithTag("frame").captureToImage().asAndroidBitmap()
        File(context.cacheDir, "glasses-frame-fixture.png").outputStream().use {
            screen.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        tap(R.string.gl_review_sample)
        assertSame(held.get(), runBlocking { withTimeout(5000) { reviewed.await() } })
        assertEquals(256, held.get()!!.height)
    }

    @Test fun collectTwoFramesAndReviewBeforeSendingOnePage() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun printed(text: String): Bitmap {
            val image = Bitmap.createBitmap(900, 540, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(image)
            canvas.drawColor(Color.WHITE)
            canvas.drawText(text, 100f, 294f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = 120f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
            })
            return image
        }
        val frames = listOf(printed("HELLO"), printed("WORLD"))
        val sent = mutableListOf<String>()
        val number = mutableIntStateOf(1)
        compose.setContent {
            HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                val n = number.intValue
                val frame = frames[n - 1]
                Box(Modifier.width(346.dp).testTag("collection")) {
                    GlassesPreviewContent(false, R.string.gl_request_camera, n, 900f / 540, frame, {}, {}) {
                        CameraLens(n, { true }, { frame }, readout = ReadoutTarget({ "v1" }) { version, page ->
                            assertEquals("v1", version)
                            sent += page
                        }) {}
                    }
                }
            }
        }
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        fun waitFor(label: String) = compose.waitUntil(20_000) {
            compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
        }
        tap(context.getString(R.string.gl_collect))
        waitFor("HELLO")
        compose.runOnIdle { number.intValue = 2 }
        waitFor("WORLD")
        val screen = compose.onNodeWithTag("collection").captureToImage().asAndroidBitmap()
        File(context.cacheDir, "glasses-collection-fixture.png").outputStream().use {
            screen.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        tap(context.getString(R.string.gl_lines, 2))
        compose.onNodeWithText("HELLO\nWORLD").assertExists()
        compose.onNodeWithText(context.getString(android.R.string.ok)).performClick()
        waitFor("WORLD")
        tap(context.getString(R.string.gl_on_frame))
        compose.onNodeWithText(context.getString(R.string.gl_show_page)).assertExists()
        assertTrue(sent.isEmpty())
        compose.onNodeWithText(context.getString(R.string.gl_show_page)).performClick()
        waitFor(context.getString(R.string.gl_display_done))
        assertEquals(listOf("WORLD"), sent)
        compose.onNodeWithText(context.getString(android.R.string.cancel)).performClick()
        tap(context.getString(R.string.gl_lines, 2))
        compose.onNodeWithText(context.getString(R.string.gl_clear_lines)).performClick()
        compose.onNodeWithText(context.getString(R.string.gl_lines, 2)).assertDoesNotExist()
    }

    @Test fun firstDecodedVideoFrameAndManualStop() {
        assumeTrue(Build.MODEL.contains("sdk", true) &&
            InstrumentationRegistry.getArguments().getString("syntheticLive") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val socket = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val url = "rtsp://127.0.0.1:${socket.localPort}/live"
        val error = AtomicReference<Throwable?>()
        val server = CoroutineScope(Dispatchers.IO).launch {
            try { socket.accept().use { sendFrames(it, url) } }
            catch (e: Exception) { if (isActive) error.set(e) }
        }
        val view = CompletableDeferred<TextureView>()
        val rendered = CompletableDeferred<Unit>()
        val released = CompletableDeferred<Unit>()
        try {
            compose.setContent {
                var open by remember { mutableStateOf(true) }
                var aspect by remember { mutableFloatStateOf(1f) }
                var status by remember { mutableIntStateOf(R.string.gl_buffer) }
                if (open) {
                    HaloTheme(darkTheme = false, palette = HaloPalette(HaloAccent.BLUE)) {
                        Box(Modifier.fillMaxWidth().testTag("preview")) {
                            GlassesPreviewContent(true, status, 0, aspect, null,
                                { view.complete(it) }, { open = false })
                        }
                    }
                    LaunchedEffect(Unit) {
                        try {
                            playGlassesVideo(view.await(), url, SocketFactory.getDefault(), { aspect = it }, {
                                status = R.string.gl_playing
                                rendered.complete(Unit)
                            })
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (e: Exception) { error.set(e) }
                        finally { released.complete(Unit) }
                    }
                }
            }
            compose.waitUntil(25_000) { rendered.isCompleted || error.get() != null }
            error.get()?.let { throw it }
            compose.onNodeWithText(context.getString(R.string.gl_playing)).assertIsDisplayed()
            val texture = runBlocking { view.await() }
            compose.waitUntil(6000) {
                compose.runOnUiThread {
                    val pixel = texture.getBitmap(1, 1)?.getPixel(0, 0) ?: 0
                    Color.red(pixel) < 50 && Color.green(pixel) in 85..175 && Color.blue(pixel) in 85..175
                }
            }
            val image = compose.onNodeWithTag("preview").captureToImage().asAndroidBitmap()
            File(context.cacheDir, "glasses-live-fixture.png").outputStream().use {
                image.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            compose.onNodeWithText(context.getString(R.string.gl_stop)).assertIsDisplayed().performClick()
            compose.waitUntil(5000) { released.isCompleted }
            compose.onNodeWithTag("preview").assertDoesNotExist()
        } finally { server.cancel(); socket.close() }
    }

    // One 160x96 teal test frame, generated with libx264 ultrafast, zerolatency, keyint=1.
    // The test server is loopback-only. Production socket routing remains restricted to a selected link.
    private suspend fun sendFrames(client: Socket, url: String) {
        client.soTimeout = 12_000
        val requests = client.getInputStream().bufferedReader(Charsets.US_ASCII)
        val out = DataOutputStream(client.getOutputStream())
        val sdp = listOf("v=0", "o=- 1 1 IN IP4 127.0.0.1", "s=Halo", "t=0 0", "a=control:*",
            "a=range:npt=0-", "m=video 0 RTP/AVP 96", "c=IN IP4 127.0.0.1", "a=rtpmap:96 H264/90000",
            "a=fmtp:96 packetization-mode=1;sprop-parameter-sets=Z0LACtwo2wEQAAADABAAAAMBSPEieA==,aM4PyA==;profile-level-id=42C00A",
            "a=control:trackID=0", "").joinToString("\r\n")
        val session = "Session: 12345;timeout=60\r\n"
        while (true) {
            val method = requests.readLine()?.substringBefore(' ') ?: return
            val headers = generateSequence { requests.readLine() }.takeWhile { it.isNotBlank() }.toList()
            val seq = headers.single { it.startsWith("CSeq:", true) }.substringAfter(':').trim()
            val body = if (method == "DESCRIBE") sdp else ""
            val extra = when (method) {
                "OPTIONS" -> "Public: OPTIONS, DESCRIBE, SETUP, PLAY, TEARDOWN\r\n"
                "DESCRIBE" -> "Content-Type: application/sdp\r\nContent-Base: $url/\r\n"
                "SETUP" -> {
                    check(headers.any { it.contains("RTP/AVP/TCP") })
                    session + "Transport: RTP/AVP/TCP;unicast;interleaved=0-1\r\n"
                }
                "PLAY" -> session + "Range: npt=0.000-\r\nRTP-Info: url=$url/trackID=0;seq=10;rtptime=9000\r\n"
                else -> error("Unexpected request $method")
            }
            out.writeBytes("RTSP/1.0 200 OK\r\nCSeq: $seq\r\n${extra}Content-Length: ${body.length}\r\n\r\n$body")
            out.flush()
            if (method == "PLAY") break
        }
        val idr = Base64.decode("ZYiEOhGKAAIRccAAQDI4AAg0ycnJycnJycnJ111111111111111111111111111111111111111111111111114=", Base64.DEFAULT)
        delay(200)
        repeat(300) { index ->
            out.writeByte(0x24)
            out.writeByte(0)
            out.writeShort(12 + idr.size)
            out.writeByte(0x80)
            out.writeByte(0xe0)
            out.writeShort(10 + index)
            out.writeInt(9000 + index * 9000)
            out.writeInt(1)
            out.write(idr)
            out.flush()
            delay(100)
        }
    }
}
