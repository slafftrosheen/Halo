package com.halo.app.data.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A portable .halo contains only a document and the image planes it actually uses. The image
 * keys inside the package can never resolve to Workspace objects, paths or content grants.
 * Multiple edits of the same plane share its PNG, preserving the original editable adjustments. */
internal class StudioPackage private constructor(
    val page: StudioDocument,
    private val media: List<ByteArray>,
) {
    val hasPictures get() = media.isNotEmpty()
    fun picture(index: Int): Bitmap = media[index].studioBitmap()
    fun readPlane(layer: StudioLayer): Bitmap {
        val n = requireNotNull(layer.archiveIndex)
        require(layer.source == marker(n, media[n]))
        return picture(n)
    }
    fun bind(source: StudioSource): StudioDocument = page.copy(layers = page.layers.map { layer ->
        if (layer.source == null) layer else layer.copy(source = source)
    }).also { it.requireValid() }
    fun plain(): StudioDocument = page.also { require(!hasPictures) }

    private fun store(verify: () -> Unit): ByteArray {
        val bytes = StudioLimitedBuffer()
        ZipOutputStream(bytes).use { zip ->
            fun part(name: String, data: ByteArray) {
                verify()
                zip.putNextEntry(ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
            part("project.json", StudioDocumentCodec.encode(page).encodeToByteArray())
            media.forEachIndexed { index, image -> part(path(index), image) }
        }
        return bytes.toByteArray()
    }

    companion object {
        private fun path(index: Int) = "images/$index.png"
        private fun marker(index: Int, bytes: ByteArray) = StudioSource("embedded-$index", studioLayerDigest(bytes))

        suspend fun pack(document: StudioDocument, renderer: StudioRenderer, verify: () -> Unit): ByteArray {
            document.requireValid()
            val reader = renderer.LayerReader()
            var room = STUDIO_LAYER_BYTES
            var pixels = STUDIO_LAYER_PIXELS
            val media = mutableListOf<ByteArray>()
            val originals = mutableMapOf<Pair<StudioSource, Int?>, Int>()
            val ids = mutableMapOf<String, Int>()
            val embedded = mutableListOf<StudioSource>()
            val layers = document.layers.map { layer ->
                val source = layer.source ?: return@map layer
                val key = source to layer.archiveIndex
                val index = originals[key] ?: run {
                    verify()
                    renderer.packagePlane(layer, reader).using { sourceBitmap ->
                        val area = sourceBitmap.width.toLong() * sourceBitmap.height
                        require(area <= pixels) { "Too many image pixels for a portable Studio project" }
                        sourceBitmap.studioPng(room).let { png ->
                            png.studioBitmap().using { decoded -> check(decoded.sameAs(sourceBitmap)) { "Image changed during encoding" } }
                            val digest = studioLayerDigest(png)
                            if (digest !in ids) {
                                room -= png.size
                                pixels -= area
                                ids[digest] = media.size
                                embedded.add(StudioSource("embedded-${media.size}", digest))
                                media.add(png)
                            }
                            ids.getValue(digest).also { originals[key] = it }
                        }
                    }
                }
                layer.copy(source = embedded[index], archiveIndex = index)
            }
            val packaged = StudioPackage(document.copy(layers = layers), media)
            val bytes = packaged.store(verify)
            val reopened = read(bytes, verify, decode = false)
            check(reopened.page == packaged.page && reopened.media.size == media.size)
            media.forEachIndexed { index, image -> verify(); check(reopened.media[index].contentEquals(image)) }
            return bytes
        }

        /** Strict bounded reader, also accepting original single-entry projects. Entries are
         * consumed in order and never extracted. Import validates every image, including hidden ones. */
        fun read(bytes: ByteArray, verify: () -> Unit, decode: Boolean = true): StudioPackage {
            require(bytes.size in 12..STUDIO_LAYER_BYTES)
            return ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                fun part(name: String, limit: Int): ByteArray {
                    verify()
                    val entry = requireNotNull(zip.nextEntry)
                    require(!entry.isDirectory && entry.name == name && entry.size <= limit)
                    val value = zip.studioBytes(limit, verify)
                    zip.closeEntry()
                    return value
                }
                val header = part("project.json", StudioDocument.MAX_ENCODED_CHARS * 4)
                val page = StudioDocumentCodec.decode(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(header)).toString())
                val references = page.layers.filter { it.source != null }
                val indices = references.map { requireNotNull(it.archiveIndex) }.toSet()
                require(indices == (0 until indices.size).toSet())
                var pixels = STUDIO_LAYER_PIXELS
                var room = STUDIO_LAYER_BYTES
                val media = List(indices.size) { index ->
                    val image = part(path(index), room)
                    val expected = marker(index, image)
                    require(references.filter { it.archiveIndex == index }.all { it.source == expected })
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(image, 0, image.size, bounds)
                    val area = bounds.outWidth.toLong() * bounds.outHeight
                    require(bounds.outMimeType == "image/png" && bounds.outWidth in 1..4096 && bounds.outHeight in 1..4096 &&
                        area <= 12_000_000L && area <= pixels)
                    if (decode) image.studioBitmap().recycle()
                    pixels -= area
                    room -= image.size
                    image
                }
                require(zip.nextEntry == null)
                verify()
                StudioPackage(page, media)
            }
        }
    }
}
