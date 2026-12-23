package com.halo.app.wearables

import com.halo.sdk.runtime.wearables.media.DeviceMediaWatch
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NativeMediaCatalogTest {
    private val eye = StreamTarget.media("http://192.168.1.254:80/")
    private val tune = StreamTarget.media("http://192.168.22.2/album?unit=right")

    @Test fun eyeVueTUsesFileListAndEachSegmentIsEncodedOnce() {
        val catalog = NativeMediaCatalog.EYE_T
        val file = catalog.parse("""{"info":[{"files":[{"name":"C:\\DCIM\\a b.jpg","size":12}]}]}""").single()
        assertEquals(12L, file.size)
        assertEquals("a b.jpg", file.name)
        assertEquals("/DCIM/a%20b.jpg", catalog.url(eye, file).encodedPath)
        assertEquals("/app/getfilelist", catalog.url(eye).encodedPath)
        assertEquals(80, catalog.url(eye).port)
    }

    @Test fun eyeVueXmlMapsDefaultFolderWithoutDoublingDcim() {
        val parser = NativeMediaCatalog.EYE_DCIM
        val files = parser.parse("<List><File><NAME>clip.mp4</NAME><SIZE>22</SIZE></File>" +
            "<File><NAME>/DCIM/audio/sample.opus</NAME></File></List>")
        assertEquals("/DCIM/100HUNTI/clip.mp4", parser.url(eye, files.first()).encodedPath)
        assertEquals("/DCIM/audio/sample.opus", parser.url(eye, files.last()).encodedPath)
        assertEquals("custom=1&cmd=3015", parser.url(eye).query)
        assertEquals(listOf("VIDEO", "AUDIO"), files.map { it.kind })
        assertTrue(runCatching { parser.parse("<!DOCTYPE list><list/>") }.isFailure)
    }

    @Test fun tuneBudsPreservesExplicitPortAndLegacyManifestFormats() {
        val parser = NativeMediaCatalog.TUNE
        val lines = parser.parse("HTTP/1.1 200 OK\r\nConnection: close\r\n\r\nvideo-1\r\nsample.ogg\r\n")
        assertEquals("video-1.mp4", lines.first().name)
        assertEquals("http://192.168.22.2:8080/album/video-1?unit=right", parser.url(tune, lines.first()).toString())
        assertEquals(80, parser.url(eye).port)
        assertEquals("/album/media.config", parser.url(tune).encodedPath)
        assertEquals(lines, parser.parse("""["video-1",{"name":"sample.ogg"}]"""))
        assertEquals(lines, parser.parse("""{"files":["video-1","sample.ogg","sample.ogg"]}"""))
    }

    @Test fun untrustedNamesAndConflictingRowsCannotRetargetDownloads() {
        val catalog = NativeMediaCatalog.TUNE
        val bad = listOf("../bad.jpg", "http://other/file.mp4", "//host.invalid/file.jpg",
            "x/../y.jpg", "file%2fother.jpg", "file?next=.jpg", "unknown.bin", "a\u202eb.jpg")
        assertTrue(catalog.parse(bad.joinToString("\n")).isEmpty())
        assertTrue(runCatching { catalog.parse("[".repeat(33) + "]".repeat(33)) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals("a[.jpg", catalog.parse("""["a[.jpg"]""").single().name)
        val good = catalog.parse("one.jpg").single()
        assertTrue(runCatching { catalog.url(tune, good.copy(id = "/evil.jpg")) }.isFailure)
        assertTrue(runCatching { catalog.parse("""[{"name":"a.jpg","size":1},{"name":"a.jpg","size":2}]""") }.isFailure)
        assertTrue(runCatching { catalog.parse("a".repeat(NativeMediaCatalog.MAX_MANIFEST + 1)) }.isFailure)
    }

    @Test fun onlyNumericPrivateFileOriginsAndBoundedDurationsAreAccepted() {
        listOf("https://example.com", "http://8.8.8.8", "rtsp://192.168.1.1",
            "http://192.168.1.1/%2e%2e/unsafe", "http://user@192.168.1.1").forEach {
            assertTrue(runCatching { StreamTarget.media(it) }.isFailure)
        }
        listOf(5, 15, 30).forEach { assertEquals(it, DeviceMediaWatch("id", "v", setOf("PHOTO"), false, it).minutes) }
        listOf(-1, 0, 60).forEach {
            assertTrue(runCatching { DeviceMediaWatch("id", "v", setOf("PHOTO"), false, it) }.isFailure)
        }
    }
}
