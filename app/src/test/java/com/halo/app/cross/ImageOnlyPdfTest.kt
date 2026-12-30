package com.halo.app.cross

import java.io.File
import java.util.zip.InflaterInputStream
import org.junit.Assert.*
import org.junit.Test

class ImageOnlyPdfTest {
    @Test fun archiveContainsOnlyReviewPixelsFixedProfileAndIdentification() {
        val profile = File("src/main/res/raw/halo_srgb2014.icc").readBytes()
        assertTrue(runCatching { ImageOnlyPdf.Archive(profile.copyOf().apply { this[100] = (this[100].toInt() xor 1).toByte() }) }.isFailure)
        val archive = ImageOnlyPdf.Archive(profile)
        val rows = listOf(
            ImageOnlyPdf.PagePixels(16, 24) { y, row -> row.indices.forEach { x ->
                row[x] = when {
                    x < 4 -> 0x00ff0000
                    y < 4 -> 0xff000000.toInt()
                    else -> 0xff1d665c.toInt()
                }
            } },
            ImageOnlyPdf.PagePixels(240, 160) { y, row -> row.fill(0xff001122.toInt() or (y shl 16)) }
        )
        val bytes = ImageOnlyPdf.writeRows(rows, archive)
        val contents = bytes.toString(Charsets.ISO_8859_1)
        assertTrue(contents.contains("<pdfaid:part>1</pdfaid:part>"))
        assertTrue(contents.contains("<pdfaid:conformance>B</pdfaid:conformance>"))
        assertTrue(contents.contains("/OutputIntents"))
        assertFalse(listOf("/EmbeddedFiles", "/AcroForm", "/Annots", "/JavaScript", "/Font", "/Filespec")
            .any { it in contents })
        val images = Regex("/Filter /FlateDecode /Length ([0-9]+) >>\\nstream\\n").findAll(contents).toList()
        assertEquals(2, images.size)
        val pages = images.mapIndexed { i, image ->
            ImageOnlyPdf.Raster(rows[i].width, rows[i].height, image.groupValues[1].toInt())
        }
        val offset = images.first().range.last + 1
        val colors = InflaterInputStream(bytes.inputStream(offset, pages.first().length)).use { it.readBytes() }
        assertEquals(16 * 24 * 3, colors.size)
        assertTrue(colors.take(12).all { it == (-1).toByte() })
        assertTrue(colors.slice(12..47).all { it == 0.toByte() })
        assertTrue(runCatching { ImageOnlyPdf.verify(bytes + byteArrayOf(32), pages, archive) }.isFailure)
        assertTrue(runCatching { ImageOnlyPdf.verify(bytes, pages) }.isFailure)
        assertTrue(runCatching { ImageOnlyPdf.verify(bytes.copyOf().apply { this[offset] = 0 }, pages, archive) }.isFailure)
        val standard = ImageOnlyPdf.writeRows(rows).toString(Charsets.ISO_8859_1)
        assertFalse(standard.contains("pdfaid:"))
        assertFalse(standard.contains("/OutputIntents"))
        // Synthetic fixture for independent PDF/A validation. Never read or save a user document here.
        File("build/reports/halo-editor/archive-sample.pdf").apply { parentFile.mkdirs(); writeBytes(bytes) }
    }
}
