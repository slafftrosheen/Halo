package com.halo.app.data.studio

import android.graphics.Bitmap
import android.util.Xml
import java.io.ByteArrayInputStream
import java.io.StringReader
import java.io.StringWriter
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.xmlpull.v1.XmlPullParser
import kotlin.math.roundToInt

/** OpenRaster 0.0.6. Layers are topmost first in stack.xml and bottom first in Studio.
 * A clipping run uses an isolated substack, so src-atop cannot see unrelated pixels. */
internal object StudioOpenRaster {
    private const val MIME = "image/openraster"
    private const val XML_MAX = 128 * 1024
    private const val ZIP_MAX = 40_000_000

    fun write(page: StudioLayerFile, merged: Bitmap, verify: () -> Unit): ByteArray {
        val bytes = StudioLimitedBuffer()
        ZipOutputStream(bytes).use { zip ->
            fun store(path: String, data: ByteArray) {
                verify()
                val entry = ZipEntry(path).apply {
                    method = ZipEntry.STORED
                    size = data.size.toLong()
                    compressedSize = size
                    crc = CRC32().apply { update(data) }.value
                }
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
            store("mimetype", MIME.toByteArray(Charsets.US_ASCII))
            store("stack.xml", stack(page).toByteArray(Charsets.UTF_8))
            page.layers.forEachIndexed { index, layer -> store("data/layer$index.png", layer.png) }
            val scale = minOf(1f, 256f / maxOf(merged.width, merged.height))
            val thumb = Bitmap.createScaledBitmap(merged, (merged.width * scale).roundToInt().coerceAtLeast(1),
                (merged.height * scale).roundToInt().coerceAtLeast(1), true)
            try { store("Thumbnails/thumbnail.png", thumb.studioPng()) }
            finally { if (thumb !== merged) thumb.recycle() }
            store("mergedimage.png", merged.studioPng())
        }
        return bytes.toByteArray()
    }

    private fun stack(page: StudioLayerFile): String {
        val output = StringWriter()
        val xml = Xml.newSerializer()
        xml.setOutput(output)
        xml.startDocument("UTF-8", true)
        fun begin(tag: String) { xml.startTag(null, tag) }
        fun end(tag: String) { xml.endTag(null, tag) }
        fun attr(key: String, value: Any) { xml.attribute(null, key, value.toString()) }
        fun show(visible: Boolean) = attr("visibility", if (visible) "visible" else "hidden")
        begin("image")
        attr("version", "0.0.6")
        attr("w", page.width); attr("h", page.height)
        attr("xres", page.dpi); attr("yres", page.dpi)
        begin("stack")
        var section: StudioGroup? = null
        var top = page.layers.lastIndex
        while (top >= 0) {
            var bottom = top
            while (page.layers[bottom].clip) bottom--
            val base = page.layers[bottom]
            if (section != base.group) {
                if (section != null) end("stack")
                section = base.group
                section?.let {
                    begin("stack"); attr("name", it.name); show(it.visible)
                    attr("isolation", "auto")
                    if (it.locked) attr("edit-locked", true)
                }
            }
            if (top > bottom) {
                begin("stack"); attr("name", base.name); attr("isolation", "isolate")
                attr("opacity", base.opacity / 1000.0)
            }
            for (index in top downTo bottom) {
                val layer = page.layers[index]
                begin("layer")
                attr("src", "data/layer$index.png")
                attr("name", layer.name)
                attr("opacity", if (top > bottom && index == bottom) 1 else layer.opacity / 1000.0)
                attr("composite-op", if (layer.clip) "svg:src-atop" else "svg:src-over")
                if (layer.locked) attr("edit-locked", true)
                show(layer.visible)
                end("layer")
            }
            if (top > bottom) end("stack")
            top = bottom - 1
        }
        if (section != null) end("stack")
        end("stack"); end("image"); xml.endDocument()
        return output.toString()
    }

    fun read(bytes: ByteArray, verify: () -> Unit): StudioLayerFile {
        val files = mutableMapOf<String, ByteArray>()
        val seen = hashSetOf<String>()
        var remaining = ZIP_MAX
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                verify()
                val item = zip.nextEntry ?: break
                val path = item.name
                require(seen.size < 104 && path.length in 1..384 && !path.startsWith('/') && '\\' !in path &&
                    path.split('/').none { it == ".." || it == "." } && seen.add(path))
                if (seen.size == 1) require(path == "mimetype" && item.method == ZipEntry.STORED)
                val limit = when (path) {
                    "mimetype" -> MIME.length
                    "stack.xml" -> XML_MAX
                    else -> if (item.isDirectory) 0 else STUDIO_LAYER_BYTES
                }
                require(item.size <= minOf(limit, remaining))
                val data = zip.studioBytes(minOf(limit, remaining), verify)
                remaining -= data.size
                if (path == "mimetype") require(data.contentEquals(MIME.toByteArray(Charsets.US_ASCII)))
                else if (path == "stack.xml" || path.startsWith("data/") && !item.isDirectory) files[path] = data
                zip.closeEntry()
            }
        }
        val text = Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(requireNotNull(files["stack.xml"]))).toString()
        require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true))
        val xml = Xml.newPullParser()
        xml.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        xml.setInput(StringReader(text))
        val stack = ArrayDeque<Element>()
        var root: Element? = null
        var count = 0
        while (xml.eventType != XmlPullParser.END_DOCUMENT) {
            when (xml.eventType) {
                XmlPullParser.START_TAG -> {
                    verify()
                    require(xml.depth <= 5 && xml.attributeCount <= 40 && ++count <= 100)
                    val tag = xml.name
                    require(tag in setOf("image", "stack", "layer"))
                    val attrs = (0 until xml.attributeCount).filter { xml.getAttributeNamespace(it).isNullOrEmpty() }
                        .associate { xml.getAttributeName(it) to xml.getAttributeValue(it) }
                    val node = Element(tag, attrs)
                    if (stack.isEmpty()) {
                        require(root == null && tag == "image")
                        root = node
                    } else {
                        require(stack.last().tag != "layer" && tag != "image")
                        stack.last().children.add(node)
                    }
                    stack.addLast(node)
                }
                XmlPullParser.END_TAG -> stack.removeLast()
                XmlPullParser.DOCDECL, XmlPullParser.ENTITY_REF -> error("Invalid layer metadata")
                XmlPullParser.TEXT -> require(xml.isWhitespace)
            }
            xml.nextToken()
        }
        val image = requireNotNull(root)
        val width = image.int("w", 0)
        val height = image.int("h", 0)
        val dpi = image.a["xres"]?.toDouble()?.roundToInt()?.coerceIn(36, 1200) ?: 96
        val tree = image.children.single()
        require(tree.tag == "stack" && tree.normal && tree.opacity == 1000 && tree.visible)
        val layerCount = tree.countLayers()
        StudioLayerFile.checkSize(width, height, layerCount)
        val result = mutableListOf<StudioRasterLayer>()
        var pixels = 0L
        var totalBytes = 0
        fun addLayer(node: Element, clip: Boolean, group: StudioGroup?, opacity: Int = node.opacity) {
            verify()
            require(node.tag == "layer" && node.children.isEmpty() && (if (clip) node.clipped else node.normal))
            val path = requireNotNull(node.a["src"])
            require(path.startsWith("data/") && path.endsWith(".png", true))
            val png = requireNotNull(files[path])
            totalBytes += png.size
            require(totalBytes <= STUDIO_LAYER_BYTES)
            require(png.size >= 26 && png[24].toInt() == 8) { "Use 8-bit PNG layers" }
            png.studioBitmap().using {
                pixels += it.width.toLong() * it.height
                require(pixels <= STUDIO_LAYER_PIXELS)
            }
            result.add(StudioRasterLayer(node.title, png, node.visible, opacity, node.locked, clip, group,
                node.int("x", 0), node.int("y", 0)))
        }
        fun visit(node: Element, parent: StudioGroup?) {
            if (node.tag == "layer") return addLayer(node, false, parent)
            require(node.tag == "stack" && node.normal && node.children.isNotEmpty())
            require(node.int("x", 0) == 0 && node.int("y", 0) == 0)
            val items = node.children.asReversed()
            if (items.any { it.clipped }) {
                require(node.visible && !node.locked && node.a["isolation"] == "isolate" && items.first().opacity == 1000)
                addLayer(items.first(), false, parent, node.opacity)
                items.drop(1).forEach { addLayer(it, true, parent) }
            } else {
                require(parent == null && node.opacity == 1000) { "Unsupported group blend or nesting" }
                if (items.size == 1 && items.first().tag == "layer") {
                    addLayer(items.single(), false, null)
                    val last = result.removeAt(result.lastIndex)
                    result.add(last.copy(visible = node.visible && last.visible, locked = node.locked || last.locked))
                } else {
                    val group = StudioGroup(UUID.randomUUID().toString(), node.title, node.visible, node.locked)
                    items.forEach { visit(it, group) }
                }
            }
        }
        tree.children.asReversed().forEach { visit(it, null) }
        return StudioLayerFile(width, height, dpi, result)
    }

    private class Element(val tag: String, val a: Map<String, String>) {
        val children = mutableListOf<Element>()
        fun countLayers(): Int = if (tag == "layer") 1 else children.sumOf { it.countLayers() }
        fun int(key: String, fallback: Int): Int = a[key]?.toInt() ?: fallback
        val title get() = a["name"]?.take(120)?.dropLastWhile { it.isHighSurrogate() }?.ifBlank { "Layer" } ?: "Layer"
        val opacity get() = ((a["opacity"]?.toDouble() ?: 1.0).also { require(it in 0.0..1.0) } * 1000).roundToInt()
        val locked get() = a["edit-locked"]?.toBooleanStrict() ?: false
        val visible get() = when (a["visibility"]) {
            null, "visible" -> true
            "hidden" -> false
            else -> error("Unsupported visibility")
        }
        val normal get() = (a["composite-op"] ?: "svg:src-over") == "svg:src-over"
        val clipped get() = a["composite-op"] == "svg:src-atop"
    }
}
