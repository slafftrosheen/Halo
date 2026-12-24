package com.halo.app.ui.cards

import com.halo.app.data.workspace.PreviewFormats
import com.halo.app.wearables.displayCode
import com.halo.app.wearables.sensitiveCode
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class PreviewToolsTest {
    private fun archive(vararg names: String, data: ByteArray = "value".toByteArray()): List<ArchiveRow> {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            names.forEach { name ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return readArchive(output.toByteArray().inputStream()) {}
    }

    @Test fun archiveDoesNotRecurseOrExposeBinaryAsText() {
        val rows = archive("project/main.RS", "nested.zip", "project/Dockerfile")
        assertEquals(listOf("value", null, "value"), rows.map { it.sample })
        assertNull(archive("file.js", data = byteArrayOf(0, 3)).single().sample)
        assertTrue(PreviewFormats.text("foo", "application/json; charset=utf-8"))
        assertFalse(PreviewFormats.text("foo.json.exe"))
    }

    @Test fun unsafeNamesAndLargeArchivesRejected() {
        for (name in listOf("../a", "path/../a", "/a", "C:\\a", "a//b", "a\u202eb"))
            assertTrue(name, runCatching { archive(name) }.isFailure)
        assertTrue(runCatching { archive(*Array(101) { it.toString() }) }.isFailure)
        assertTrue(runCatching { archive("big.txt", data = ByteArray(8 * 1024 * 1024 + 1)) }.isFailure)
    }

    @Test fun lineSearchIsLiteralBoundedAndCaseInsensitive() {
        assertEquals(1, matchingLines("one\nTwo.*\nthree", "two.*").single().index)
        assertEquals(101, matchingLines("hello\n".repeat(200), "L").size)
        assertTrue(matchingLines("hello", " ").isEmpty())
    }

    @Test fun qrLimitsAndDisclosure() {
        assertTrue(canRenderQr("ä".repeat(450)))
        assertFalse(canRenderQr("ä".repeat(451)))
        assertFalse(canRenderQr("a\u202eb"))
        assertEquals("a b", displayCode("a\u202eb"))
        assertTrue(displayCode("x".repeat(2049)).isEmpty())
        assertTrue(sensitiveCode("WIFI:T:WPA;S:EXAMPLE;;"))
        assertTrue(sensitiveCode("otpauth://totp/test"))
        assertTrue(sensitiveCode("https://example.org/?token=sample"))
        assertFalse(sensitiveCode("https://example.org/"))
    }
}
