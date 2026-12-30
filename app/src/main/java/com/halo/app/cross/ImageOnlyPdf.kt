package com.halo.app.cross

import android.graphics.Bitmap
import com.halo.app.ui.toolkit.SCAN_PAGE_LIMIT
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream
import java.util.zip.Inflater
import kotlin.math.roundToInt
import kotlinx.coroutines.ensureActive

/** Closed format for new, flattened copies. No source PDF dictionaries or encoded source bytes enter it. */
internal object ImageOnlyPdf {
    private const val LIMIT = 48 * 1024 * 1024
    internal data class Raster(val width: Int, val height: Int, val length: Int)
    private fun asciiBytes(value: String) = value.toByteArray(Charsets.US_ASCII)
    private class Buffer : ByteArrayOutputStream() {
        override fun write(bytes: ByteArray, off: Int, len: Int) {
            require(count.toLong() + len <= LIMIT)
            super.write(bytes, off, len)
        }
    }

    /** Profile and identification only. No user text, dates, source metadata or original document identifiers. */
    internal class Archive(profile: ByteArray) {
        val id = java.util.UUID.randomUUID().toString().replace("-", "")
        private val data = profile.copyOf()
        init {
            val fingerprint = java.security.MessageDigest.getInstance("SHA-256").digest(data)
                .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
            require(fingerprint == "384b832de3412066743b52a75ee906b6fb9fb8d9e09e936fc2c43223815c6e0a")
        }
        fun profile() = data.copyOf()
        fun xmp() = """<?xpacket begin="${'\uFEFF'}" id="W5M0MpCehiHzreSzNTczkc9d"?>
<x:xmpmeta xmlns:x="adobe:ns:meta/">
 <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
  <rdf:Description rdf:about="" xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/">
   <pdfaid:part>1</pdfaid:part>
   <pdfaid:conformance>B</pdfaid:conformance>
  </rdf:Description>
 </rdf:RDF>
</x:xmpmeta>
<?xpacket end="w"?>""".toByteArray(Charsets.UTF_8)
    }

    /** Closed catalog, page tree, three objects per page and an optional fixed PDF/A identification. */
    fun archive(context: android.content.Context): Archive =
        context.resources.openRawResource(com.halo.app.R.raw.halo_srgb2014).use { Archive(it.readBytes()) }

    private inline fun structure(
        count: Int, archive: Archive?, crossinline emit: (ByteArray) -> Unit, raster: (Int) -> Raster, pixels: (Int, Raster) -> Unit,
    ) {
        require(count in 1..SCAN_PAGE_LIMIT)
        val offsets = mutableListOf<Int>()
        var pos = 0
        val ascii: (String) -> Unit = { value ->
            val part = asciiBytes(value)
            emit(part)
            pos += part.size
        }
        val obj: (String) -> Unit = { text ->
            offsets.add(pos)
            ascii("${offsets.size} 0 obj\n$text\nendobj\n")
        }
        ascii("%PDF-1.4\n")
        emit(byteArrayOf(37, -30, -29, -49, -45, 10))
        pos += 6
        val meta = 3 + 3 * count
        val extras = if (archive == null) "" else " /Metadata $meta 0 R /OutputIntents [${meta + 1} 0 R]"
        obj("<< /Type /Catalog /Pages 2 0 R$extras >>")
        val kids = (0 until count).joinToString(" ") { "${3 + 3 * it} 0 R" }
        obj("<< /Type /Pages /Count $count /Kids [$kids] >>")
        repeat(count) { index ->
            val image = raster(index)
            require(image.width > 0 && image.height > 0 && image.width.toLong() * image.height <= 16_000_000L)
            require(image.length in 1..LIMIT)
            val scale = 842.0 / maxOf(image.width, image.height)
            val width = (image.width * scale).roundToInt().coerceAtLeast(1)
            val height = (image.height * scale).roundToInt().coerceAtLeast(1)
            val id = 3 + index * 3
            obj("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $width $height] " +
                "/Resources << /XObject << /Im ${id + 2} 0 R >> >> /Contents ${id + 1} 0 R >>")
            val paint = "q\n$width 0 0 $height 0 0 cm\n/Im Do\nQ\n"
            obj("<< /Length ${paint.length} >>\nstream\n${paint}endstream")
            offsets.add(pos)
            ascii("${id + 2} 0 obj\n<< /Type /XObject /Subtype /Image /ColorSpace /DeviceRGB " +
                "/Width ${image.width} /Height ${image.height} /BitsPerComponent 8 " +
                "/Filter /FlateDecode /Length ${image.length} >>\nstream\n")
            pixels(index, image)
            pos += image.length
            ascii("\nendstream\nendobj\n")
        }
        if (archive != null) {
            val xmp = archive.xmp()
            offsets.add(pos)
            ascii("$meta 0 obj\n<< /Type /Metadata /Subtype /XML /Length ${xmp.size} >>\nstream\n")
            emit(xmp)
            pos += xmp.size
            ascii("\nendstream\nendobj\n")
            obj("<< /Type /OutputIntent /S /GTS_PDFA1 /OutputConditionIdentifier (sRGB2014) " +
                "/Info (sRGB IEC61966-2.1) /DestOutputProfile ${meta + 2} 0 R >>")
            val profile = archive.profile()
            offsets.add(pos)
            ascii("${meta + 2} 0 obj\n<< /N 3 /Length ${profile.size} >>\nstream\n")
            emit(profile)
            pos += profile.size
            ascii("\nendstream\nendobj\n")
        }
        val table = pos
        ascii("xref\n0 ${offsets.size + 1}\n0000000000 65535 f \n")
        offsets.forEach { ascii(it.toString().padStart(10, '0') + " 00000 n \n") }
        val ids = if (archive == null) "" else " /ID [<${archive.id}><${archive.id}>]"
        ascii("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R$ids >>\nstartxref\n$table\n%%EOF\n")
    }

    fun write(count: Int, pageAt: (Int) -> Bitmap): ByteArray = encode(count, null, pageAt)

    /** The caller yields one fresh bitmap per page. Never retain a previous page across decoding. */
    suspend fun writeOwned(count: Int, archive: Archive? = null, pageAt: suspend (Int) -> Bitmap): ByteArray {
        var owned: Bitmap? = null
        return try {
            encode(count, archive) { index ->
                owned?.recycle()
                owned = null
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                pageAt(index).also { owned = it }
            }
        } finally { owned?.recycle() }
    }

    internal fun writePages(count: Int, archive: Archive?, pageAt: (Int) -> Bitmap): ByteArray {
        var owned: Bitmap? = null
        return try {
            encode(count, archive) { index ->
                owned?.recycle()
                owned = null
                pageAt(index).also { owned = it }
            }
        } finally { owned?.recycle() }
    }

    private inline fun encode(count: Int, archive: Archive?, pageAt: (Int) -> Bitmap): ByteArray =
        writeRaster(count, archive) { index ->
            val page = pageAt(index)
            require(!page.isRecycled)
            PagePixels(page.width, page.height) { y, block -> page.getPixels(block, 0, page.width, 0, y, page.width, 1) }
        }

    internal fun writeRows(pages: List<PagePixels>, archive: Archive? = null) =
        writeRaster(pages.size, archive, pages::get)

    internal class PagePixels(val width: Int, val height: Int, val read: (Int, IntArray) -> Unit)
    private inline fun writeRaster(count: Int, archive: Archive?, pageAt: (Int) -> PagePixels): ByteArray {
        val output = Buffer()
        val entries = mutableListOf<Raster>()
        val compressed = Buffer()
        structure(count, archive, { output.write(it) }, { index ->
            val page = pageAt(index)
            require(page.width in 1..65536 && page.height > 0 && page.width.toLong() * page.height <= 16_000_000L)
            compressed.reset()
            val block = IntArray(page.width)
            val rgb = ByteArray(block.size * 3)
            val deflater = Deflater(Deflater.BEST_SPEED)
            try {
                DeflaterOutputStream(compressed, deflater, 16384).use { stream ->
                    for (y in 0 until page.height) {
                        page.read(y, block)
                        var cursor = 0
                        for (pixel in block) {
                            // Drop invisible RGB data, including the contents of fully transparent pixels.
                            val a = pixel ushr 24
                            rgb[cursor++] = (((pixel ushr 16 and 255) * a + 127) / 255 + 255 - a).toByte()
                            rgb[cursor++] = (((pixel ushr 8 and 255) * a + 127) / 255 + 255 - a).toByte()
                            rgb[cursor++] = (((pixel and 255) * a + 127) / 255 + 255 - a).toByte()
                        }
                        stream.write(rgb)
                    }
                }
            } finally { deflater.end() }
            Raster(page.width, page.height, compressed.size()).also { entries.add(it) }
        }, { _, _ -> compressed.writeTo(output) })
        return output.toByteArray().also { verify(it, entries, archive) }
    }

    /** Compare every non-raster byte, including object offsets and EOF, and decode each bounded RGB stream.
     * This is deliberately not a parser for arbitrary user PDFs. */
    internal fun verify(bytes: ByteArray, pages: List<Raster>, archive: Archive? = null) {
        var offset = 0
        val scratch = ByteArray(16384)
        structure(pages.size, archive, { part ->
            require(offset + part.size <= bytes.size)
            for (byte in part) require(bytes[offset++] == byte)
        }, pages::get, { _, page ->
            require(offset + page.length <= bytes.size)
            val limit = page.width * page.height * 3
            val inflater = Inflater()
            try {
                inflater.setInput(bytes, offset, page.length)
                var total = 0
                while (!inflater.finished()) {
                    val n = inflater.inflate(scratch)
                    require(n > 0 || inflater.finished())
                    total += n
                    require(total <= limit)
                }
                require(total == limit && inflater.remaining == 0)
            } finally { inflater.end() }
            offset += page.length
        })
        require(offset == bytes.size)
    }
}
