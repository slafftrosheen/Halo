package com.halo.app.data.studio

import android.graphics.Bitmap
import android.graphics.Color
import java.util.UUID
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.roundToInt

/** Version 1 PSD, RGB 8-bit. Normal paint layers only. Never substitute a merged preview for an
 * unsupported layer stack. Channel lengths and PackBits rows are confined to their own sections. */
internal object StudioPhotoshop {
    private val channels = listOf(-1, 0, 1, 2)

    private data class Entry(
        val layer: StudioRasterLayer? = null,
        val folder: StudioGroup? = null,
        val lengths: IntArray = IntArray(4),
    )

    /** The lowermost member follows the invisible boundary record. A folder record terminates
     * those members. Both synthetic records have four empty channels and no bitmap allocation. */
    private fun records(page: StudioLayerFile): List<Entry> = buildList {
        var group: StudioGroup? = null
        for (layer in page.layers) {
            if (group != layer.group) {
                group?.let { add(Entry(folder = it)) }
                group = layer.group
                if (group != null) add(Entry())
            }
            add(Entry(layer))
        }
        group?.let { add(Entry(folder = it)) }
    }

    private fun writeRecord(file: DataOutputStream, result: StudioLimitedBuffer, entry: Entry, width: Int, height: Int) {
        val layer = entry.layer
        val folder = entry.folder
        val name = layer?.name ?: folder?.name ?: "</Layer group>"
        val locked = layer?.locked ?: folder?.locked ?: false
        val shown = layer?.visible ?: folder?.visible ?: true
        file.writeInt(0); file.writeInt(0)
        file.writeInt(if (layer != null) height else 0)
        file.writeInt(if (layer != null) width else 0)
        file.writeShort(channels.size)
        for ((i, id) in channels.withIndex()) {
            file.writeShort(id)
            entry.lengths[i] = result.size()
            file.writeInt(2)
        }
        file.writeBytes("8BIMnorm")
        file.writeByte(((layer?.opacity ?: 1000) * 255 + 500) / 1000)
        file.writeByte(if (layer?.clip == true) 1 else 0)
        val flags = if (layer == null) 24 else 8
        file.writeByte(flags or (if (shown) 0 else 2) or (if (locked) 1 else 0))
        file.writeByte(0)
        val here = result.size()
        file.writeInt(0)
        file.writeInt(0); file.writeInt(0)
        val ascii = name.toByteArray(Charsets.ISO_8859_1)
        file.writeByte(ascii.size); file.write(ascii)
        repeat((3 - ascii.size % 4) % 4) { file.writeByte(0) }
        val unicode = name.toByteArray(Charsets.UTF_16BE)
        file.writeBytes("8BIMluni")
        val pad = (4 - unicode.size % 4) % 4
        file.writeInt(unicode.size + 4 + pad)
        file.writeInt(name.length); file.write(unicode)
        repeat(pad) { file.writeByte(0) }
        if (layer == null) {
            file.writeBytes("8BIMlsct")
            if (folder == null) {
                file.writeInt(4)
                file.writeInt(3)
            } else {
                file.writeInt(12)
                file.writeInt(1)
                file.writeBytes("8BIMpass")
            }
        }
        if (locked) {
            file.writeBytes("8BIMlspf")
            file.writeInt(4); file.writeInt(7)
        }
        result.patchInt(here, result.size() - here - 4)
    }

    /** RLE rows are independent PackBits streams. A packet never crosses a scanline. */
    private fun packRow(data: ByteArray, file: StudioLimitedBuffer) {
        var i = 0
        while (i < data.size) {
            val start = i
            val limit = minOf(data.size, i + 128)
            while (i < limit && data[i] == data[start]) i++
            if (i - start >= 3) {
                file.write(1 - (i - start))
                file.write(data[start].toInt())
            } else {
                while (i < limit) {
                    if (i + 2 < data.size && data[i] == data[i + 1] && data[i] == data[i + 2]) break
                    i++
                }
                file.write(i - start - 1)
                file.write(data, start, i - start)
            }
        }
    }

    /** Write the lengths straight back into the bounded output, without accumulating a full
     * decoded RGBA copy or one compressed stream per layer in memory. */
    private fun writePlanes(bitmap: Bitmap, components: List<Int>, file: DataOutputStream, result: StudioLimitedBuffer,
        verify: () -> Unit, lengths: IntArray? = null) {
        val matte = lengths == null
        val pixels = IntArray(bitmap.width)
        val row = ByteArray(bitmap.width)
        var rowTable = 0
        if (matte) {
            file.writeShort(1)
            rowTable = result.size()
            file.write(ByteArray(2 * bitmap.height * components.size))
        }
        for ((index, id) in components.withIndex()) {
            val start = result.size()
            if (!matte) {
                file.writeShort(1)
                rowTable = result.size()
                file.write(ByteArray(2 * bitmap.height))
            }
            for (y in 0 until bitmap.height) {
                if (y % 32 == 0) verify()
                bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
                for (x in pixels.indices) {
                    val color = pixels[x]
                    val alpha = Color.alpha(color)
                    val value = when (id) {
                        0 -> Color.red(color)
                        1 -> Color.green(color)
                        2 -> Color.blue(color)
                        else -> alpha
                    }
                    row[x] = (if (matte && id != -1) 255 - ((255 - value) * alpha + 127) / 255 else value).toByte()
                }
                val offset = result.size()
                packRow(row, result)
                result.patchShort(rowTable, result.size() - offset)
                rowTable += 2
            }
            if (lengths != null) result.patchInt(lengths[index], result.size() - start)
        }
    }

    fun write(page: StudioLayerFile, merged: Bitmap, verify: () -> Unit): ByteArray {
        require(merged.width == page.width && merged.height == page.height)
        val entries = records(page)
        val result = StudioLimitedBuffer()
        DataOutputStream(result).use { file ->
            file.writeBytes("8BPS"); file.writeShort(1); file.write(ByteArray(6))
            file.writeShort(4); file.writeInt(page.height); file.writeInt(page.width)
            file.writeShort(8); file.writeShort(3)
            file.writeInt(0)
            file.writeInt(28)
            file.writeBytes("8BIM"); file.writeShort(1005); file.writeShort(0); file.writeInt(16)
            repeat(2) { file.writeInt(page.dpi shl 16); file.writeShort(1); file.writeShort(1) }
            val mask = result.size()
            file.writeInt(0); file.writeInt(0)
            file.writeShort(-entries.size)
            for (entry in entries) writeRecord(file, result, entry, page.width, page.height)
            for (entry in entries) {
                verify()
                val layer = entry.layer
                if (layer == null) repeat(channels.size) { file.writeShort(0) }
                else layer.bitmap(page.width, page.height).using { bitmap ->
                    writePlanes(bitmap, channels, file, result, verify, entry.lengths)
                }
            }
            if (result.size() % 2 != 0) file.writeByte(0)
            result.patchInt(mask + 4, result.size() - mask - 8)
            file.writeInt(0)
            result.patchInt(mask, result.size() - mask - 4)
            writePlanes(merged, listOf(0, 1, 2, -1), file, result, verify)
        }
        return result.toByteArray()
    }

    private fun ByteBuffer.u8() = get().toInt() and 255
    private fun ByteBuffer.u16() = short.toInt() and 65535
    private fun ByteBuffer.takeBytes(size: Int): ByteArray {
        require(size in 0..remaining())
        return ByteArray(size).also { get(it) }
    }
    private fun ByteBuffer.takePart(bytes: Int = int): ByteBuffer {
        require(bytes in 0..remaining())
        val result = slice().order(ByteOrder.BIG_ENDIAN)
        result.limit(bytes)
        position(position() + bytes)
        return result
    }
    private fun ByteBuffer.ascii(size: Int) = String(takeBytes(size), Charsets.US_ASCII)
    private fun ByteBuffer.pascal(align: Int): String {
        val length = u8()
        val name = String(takeBytes(length), Charsets.ISO_8859_1)
        takePart((align - (length + 1) % align) % align)
        return name
    }

    private data class Record(val x: Int, val y: Int, val width: Int, val height: Int, val name: String,
        val planes: List<Pair<Int, Int>>, val visible: Boolean, val opacity: Int, val clip: Boolean, val locked: Boolean,
        val section: Int)

    private fun record(data: ByteBuffer): Record {
        val y = data.int
        val x = data.int
        require(x in -4096..4096 && y in -4096..4096)
        val height = data.int - y
        val width = data.int - x
        val empty = height == 0 && width == 0
        require(empty || height in 1..4096 && width in 1..4096 && width.toLong() * height <= 12_000_000)
        val count = data.u16()
        require(count in 3..4 || empty && count == 0)
        val planes = List(count) {
            data.short.toInt() to data.int.also { require(it in 2..STUDIO_LAYER_BYTES) }
        }
        require(planes.isEmpty() || planes.map { it.first }.toSet() == if (count == 4) channels.toSet() else setOf(0, 1, 2))
        val blend = data.ascii(8)
        require(blend == "8BIMnorm" || empty && blend == "8BIMpass") { "Use normal RGB paint layers" }
        val opacity = (data.u8() * 1000f / 255).roundToInt()
        val clip = data.u8().also { require(it in 0..1) } == 1
        val flags = data.u8()
        require((empty || flags and 24 != 24) && data.u8() == 0)
        val extra = data.takePart()
        require(extra.int == 0) { "Layer masks are unsupported" }
        val ranges = extra.takePart()
        require(ranges.remaining() % 8 == 0)
        while (ranges.hasRemaining()) require(ranges.int == 65535 && ranges.int == 65535)
        var name = extra.pascal(4)
        var locked = flags and 1 != 0
        var divider: Int? = null
        while (extra.remaining() >= 12) {
            require(extra.ascii(4) == "8BIM")
            val key = extra.ascii(4)
            val section = extra.takePart()
            if (section.limit() % 2 == 1) extra.takePart(1)
            when (key) {
                "luni" -> {
                    val units = section.int.also { require(it in 0..2048) }
                    name = String(section.takeBytes(2 * units), Charsets.UTF_16BE).trimEnd('\u0000')
                }
                "lsct", "lsdk" -> {
                    require(divider == null && section.remaining() in setOf(4, 12, 16))
                    divider = section.int.also { require(it in 0..3) }
                    if (section.hasRemaining()) require(section.ascii(8) in setOf("8BIMnorm", "8BIMpass"))
                    if (section.hasRemaining()) require(section.int == 0)
                }
                "lspf" -> locked = locked || section.int != 0
                "iOpa" -> require(section.u8() == 255)
                "lyid", "lclr", "shmd", "lnsr", "fxrp", "clbl", "infx", "knko", "lyvr", "brst", "tsly", "sn2P" -> Unit
                else -> error("Convert effects, text and adjustments to normal paint layers first")
            }
        }
        while (extra.hasRemaining()) require(extra.u8() == 0)
        val section = divider ?: 0
        if (section != 0) require(!clip && empty && (section == 3 || opacity == 1000))
        else require(blend == "8BIMnorm" && count > 0)
        if (empty) require(planes.all { it.second == 2 })
        val title = name.take(120).dropLastWhile { it.isHighSurrogate() }
            .map { if (it.isISOControl()) ' ' else it }.joinToString("").ifBlank { "Layer" }
        return Record(x, y, width, height, title, planes, flags and 2 == 0, opacity, clip, locked, section)
    }

    fun read(bytes: ByteArray, verify: () -> Unit): StudioLayerFile {
        val file = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        require(file.ascii(4) == "8BPS" && file.u16() == 1 && file.takeBytes(6).all { it.toInt() == 0 })
        val components = file.u16()
        val height = file.int
        val width = file.int
        require(components in 3..4 && file.u16() == 8 && file.u16() == 3 && file.int == 0) { "Use 8-bit RGB PSD" }
        StudioLayerFile.checkSize(width, height, 1)
        val resources = file.takePart()
        var dpi = 96
        var entries = 0
        while (resources.hasRemaining()) {
            require(++entries <= 2048 && resources.ascii(4) == "8BIM")
            val key = resources.u16()
            resources.pascal(2)
            val section = resources.takePart()
            if (section.limit() % 2 == 1) resources.takePart(1)
            if (key == 1005) dpi = (section.int / 65536.0).roundToInt().coerceIn(36, 1200)
        }
        val mask = file.takePart()
        if (!mask.hasRemaining()) {
            // A genuinely flat PSD has no separate mask section. Do not treat a failed layered
            // decode as flat. A fourth channel can be a saved selection, not opacity.
            require(components == 3)
            val planes = compositePlanes(file, width, height, components, verify)
            val png = pixels(width, height, planes, STUDIO_LAYER_BYTES, verify)
            return StudioLayerFile(width, height, dpi, listOf(StudioRasterLayer("Background", png)))
        }
        val info = mask.takePart()
        val count = abs(info.short.toInt())
        require(count in 1..StudioDocument.MAX_LAYERS * 2)
        val records = List(count) { record(info) }
        StudioLayerFile.checkSize(width, height, records.count { it.section == 0 })
        require(records.sumOf { it.width.toLong() * it.height } <= STUDIO_LAYER_PIXELS)
        var budget = STUDIO_LAYER_BYTES
        val layers = mutableListOf<StudioRasterLayer>()
        var start: Int? = null
        for (item in records) {
            verify()
            if (item.width == 0) {
                for (plane in item.planes) require(info.u16() in 0..1)
                when (item.section) {
                    3 -> {
                        require(start == null) { "Nested folders are unsupported" }
                        start = layers.size
                    }
                    1, 2 -> {
                        val first = requireNotNull(start)
                        require(first < layers.size && !layers[first].clip)
                        val group = StudioGroup(UUID.randomUUID().toString(), item.name, item.visible, item.locked)
                        if (layers.size - first == 1) {
                            val only = layers[first]
                            layers[first] = only.copy(visible = group.visible && only.visible, locked = group.locked || only.locked)
                        } else {
                            for (i in first until layers.size) layers[i] = layers[i].copy(group = group)
                        }
                        start = null
                    }
                    else -> {
                        val png = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).using { it.studioPng(budget) }
                        budget -= png.size
                        layers.add(StudioRasterLayer(item.name, png, item.visible, item.opacity, item.locked, item.clip))
                    }
                }
                continue
            }
            val parts = item.planes.associate { (id, length) ->
                val source = info.takePart(length)
                val compression = source.u16()
                val plane = decode(source, item.width, item.height, compression, null, verify)
                require(!source.hasRemaining() || source.remaining() == 1 && source.u8() == 0)
                id to plane
            }
            val png = pixels(item.width, item.height, parts, budget, verify)
            budget -= png.size
            layers.add(StudioRasterLayer(item.name, png, item.visible, item.opacity, item.locked, item.clip, x = item.x, y = item.y))
        }
        require(start == null && info.remaining() <= 3)
        while (info.hasRemaining()) require(info.u8() == 0)
        if (mask.hasRemaining()) require(mask.int == 0) { "Global masks are unsupported" }
        when (file.u16()) {
            0 -> require(file.remaining() == width * height * components)
            1 -> {
                var size = 0L
                repeat(height * components) { size += file.u16() }
                require(size == file.remaining().toLong() && size > 0)
            }
            2, 3 -> require(file.remaining() >= 6)
            else -> error("Invalid PSD image compression")
        }
        return StudioLayerFile(width, height, dpi, layers)
    }

    private fun pixels(width: Int, height: Int, planes: Map<Int, ByteArray>, budget: Int, verify: () -> Unit): ByteArray {
        val r = planes.getValue(0); val g = planes.getValue(1); val b = planes.getValue(2); val alpha = planes[-1]
        val row = IntArray(width)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).using { image ->
            for (y in 0 until height) {
                if (y % 32 == 0) verify()
                for (x in row.indices) {
                    val i = y * width + x
                    row[x] = Color.argb(alpha?.get(i)?.toInt()?.and(255) ?: 255, r[i].toInt() and 255,
                        g[i].toInt() and 255, b[i].toInt() and 255)
                }
                image.setPixels(row, 0, width, 0, y, width, 1)
            }
            image.studioPng(budget)
        }
    }

    private fun compositePlanes(input: ByteBuffer, width: Int, height: Int, count: Int,
        verify: () -> Unit): Map<Int, ByteArray> {
        val type = input.u16()
        require(type == 0 || type == 1)
        val sizes = if (type == 1) List(count) { IntArray(height) { input.u16() } } else null
        return (0 until count).associateWith { decode(input, width, height, type, sizes?.get(it), verify) }
            .also { require(!input.hasRemaining()) }
    }

    private fun decode(input: ByteBuffer, width: Int, height: Int, compression: Int, rows: IntArray?,
        verify: () -> Unit): ByteArray {
        val pixels = ByteArray(width * height)
        when (compression) {
            0 -> input.get(pixels)
            1 -> {
                val sizes = rows ?: IntArray(height) { input.u16() }
                for (y in 0 until height) {
                    if (y % 32 == 0) verify()
                    val data = input.takePart(sizes[y])
                    var offset = y * width
                    val limit = offset + width
                    while (data.hasRemaining()) {
                        val op = data.get().toInt()
                        if (op == -128) continue
                        val n = 1 + abs(op)
                        require(offset + n <= limit)
                        if (op >= 0) data.get(pixels, offset, n)
                        else pixels.fill(data.get(), offset, offset + n)
                        offset += n
                    }
                    require(offset == limit)
                }
            }
            2, 3 -> {
                val inflater = Inflater()
                try {
                    inflater.setInput(input.takeBytes(input.remaining()))
                    var written = 0
                    while (written < pixels.size) {
                        verify()
                        val size = inflater.inflate(pixels, written, minOf(65536, pixels.size - written))
                        require(size > 0)
                        written += size
                    }
                    require(inflater.inflate(ByteArray(1)) == 0 && inflater.finished() && inflater.remaining <= 1)
                } finally { inflater.end() }
                if (compression == 3) for (y in 0 until height) {
                    verify()
                    for (i in y * width + 1 until (y + 1) * width) pixels[i] = (pixels[i] + pixels[i - 1]).toByte()
                }
            }
            else -> error("Unsupported PSD compression")
        }
        return pixels
    }
}
