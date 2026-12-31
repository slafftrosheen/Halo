package com.halo.app.data.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.halo.app.data.workspace.CanvasImageRecipe
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.zip.CRC32

/** Only small decoded stills survive the reader. A caller never needs all full-size frames at once. */
internal class StudioMovie(val slides: List<Bitmap>, val holds: List<Int>, val fps: Int) {
    val durationMs = holds.sum() * 1000 / fps
}

/** Infinite-loop APNG with timing exactly representable by the Studio timeline. Keep validated
 * patches compressed. An optional standalone PNG poster is never mistaken for a drawing. */
internal class StudioFrameFile private constructor(
    private val source: ByteArray,
    private val header: ByteArray,
    val width: Int,
    val height: Int,
    val fps: Int,
    private val frames: List<Plane>,
    private val shared: List<Pair<String, Slice>>,
) {
    private data class Slice(val offset: Int, val size: Int)
    private data class Plane(val numerator: Int, val denominator: Int,
        val w: Int, val h: Int, val x: Int, val y: Int, val dispose: Int, val over: Boolean,
        val pieces: MutableList<Slice> = mutableListOf())
    val count get() = frames.size
    val holds = frames.map { it.numerator * fps / it.denominator }
    val durationMs get() = holds.sum() * 1000 / fps

    /** Compose in playback order. Only the current canvas and the transient patch are needed
     * for source/over and background disposal. For previous disposal, the displayed result is
     * drawn onto a copy and the original canvas remains untouched. */
    private fun sample(edge: Int): Int {
        require(edge in 64..4096)
        var size = 1
        while (maxOf(width, height) / size > edge) size *= 2
        return size
    }

    private fun full(frame: Plane) = frame.w == width && frame.h == height

    private fun visit(first: Int, last: Int, edge: Int, all: Boolean, verify: () -> Unit, draw: (Bitmap) -> Unit) {
        val scale = sample(edge)
        val w = maxOf(1, width / scale)
        val h = maxOf(1, height / scale)
        val replace = Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
        val over = Paint(Paint.FILTER_BITMAP_FLAG)
        val erase = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) }
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).using { base ->
            val canvas = Canvas(base)
            for (i in first..last) {
                verify()
                val part = frames[i]
                val area = RectF(part.x.toFloat() * w / width, part.y.toFloat() * h / height,
                    (part.x + part.w).toFloat() * w / width, (part.y + part.h).toFloat() * h / height)
                val display = all || i == last
                // A seek does not need to inflate a discarded patch on an intermediate frame.
                if (display || part.dispose == 0) {
                    val keep = part.dispose == 2 && i < last
                    val target = if (keep) requireNotNull(base.copy(Bitmap.Config.ARGB_8888, true)) else base
                    try {
                        decode(part, scale).using { patch ->
                            (if (keep) Canvas(target) else canvas).drawBitmap(patch, null, area, if (part.over) over else replace)
                        }
                        if (display) draw(target)
                    } finally { if (keep) target.recycle() }
                }
                if (part.dispose == 1) canvas.drawRect(area, erase)
            }
        }
    }

    fun preview(verify: () -> Unit): StudioMovie {
        val images = mutableListOf<Bitmap>()
        try {
            visit(0, frames.lastIndex, 320, true, verify) { image ->
                images.add(requireNotNull(image.copy(Bitmap.Config.ARGB_8888, false)))
            }
            return StudioMovie(images, holds, fps)
        } catch (failure: Throwable) {
            images.forEach { it.recycle() }
            throw failure
        }
    }

    fun validate(verify: () -> Unit) {
        for (frame in frames) {
            verify()
            decode(frame, sample(128)).recycle()
        }
    }

    fun bitmap(index: Int, edge: Int = 4096, verify: () -> Unit = {}): Bitmap {
        val frame = frames[index]
        verify()
        if (full(frame) && (!frame.over || index == 0)) return decode(frame, sample(edge))
        var first = index
        if (frame.over || !full(frame)) {
            first = (index - 1 downTo 0).firstOrNull {
                val prior = frames[it]
                full(prior) && prior.dispose != 2 && (!prior.over || prior.dispose == 1)
            } ?: 0
        }
        var result: Bitmap? = null
        visit(first, index, edge, false, verify) { image ->
            result = requireNotNull(image.copy(Bitmap.Config.ARGB_8888, false))
        }
        return requireNotNull(result)
    }

    fun document(sourceFile: StudioSource, title: String, name: (Int) -> String): StudioDocument {
        val ids = List(count) { UUID.randomUUID().toString() }
        val group = StudioGroup(UUID.randomUUID().toString(),
            title.filterNot(Char::isISOControl).trim().take(120).dropLastWhile { it.isHighSurrogate() }.ifBlank { "APNG" }, cel = ids.first(), fps = fps)
        val layers = ids.mapIndexed { index, id ->
            StudioLayer(id = id, name = name(index + 1), kind = StudioLayerKind.IMAGE, source = sourceFile,
                archiveIndex = index, frameTicks = holds[index], group = group)
        }
        return StudioDocument(width, height, recipe = CanvasImageRecipe(maxEdge = 4096), layers = layers,
            selectedLayerId = group.cel).also { it.requireValid() }
    }

    /** Rebuild a standalone PNG using only this frame's DEFLATE data. */
    private fun decode(frame: Plane, sample: Int): Bitmap {
        val stream = StudioLimitedBuffer()
        val out = DataOutputStream(stream)
        fun chunk(name: String, data: ByteArray, offset: Int, count: Int) {
            val id = name.toByteArray(Charsets.US_ASCII)
            val check = CRC32()
            check.update(id)
            check.update(data, offset, count)
            out.writeInt(count)
            out.write(id)
            out.write(data, offset, count)
            out.writeInt(check.value.toInt())
        }
        out.write(signature)
        val patch = header.copyOf()
        ByteBuffer.wrap(patch).putInt(frame.w).putInt(frame.h)
        chunk("IHDR", patch, 0, 13)
        for ((key, block) in shared) chunk(key, source, block.offset, block.size)
        for (piece in frame.pieces) chunk("IDAT", source, piece.offset, piece.size)
        chunk("IEND", header, 0, 0)
        val bytes = stream.toByteArray()
        val options = BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = sample.coerceAtMost(minOf(frame.w, frame.h))
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)).also {
            if (sample == 1) require(it.width == frame.w && it.height == frame.h)
        }
    }

    companion object {
        private val signature = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10)
        fun png(bytes: ByteArray) = bytes.size >= 8 && signature.indices.all { bytes[it] == signature[it] }

        private fun rate(frames: List<Plane>): Int {
            val original = frames.first().denominator
            if (original in 1..24 && frames.all { it.denominator == original && it.numerator in 1..48 }) return original
            return requireNotNull((1..24).firstOrNull { fps ->
                frames.all {
                    val units = it.numerator * fps
                    units % it.denominator == 0 && units / it.denominator in 1..48
                }
            }) { "The exact frame durations do not fit the Studio timeline" }
        }

        fun read(bytes: ByteArray, verify: () -> Unit): StudioFrameFile {
            require(bytes.size in 68..STUDIO_LAYER_BYTES && png(bytes))
            val input = ByteBuffer.wrap(bytes)
            input.position(8)
            var header: ByteArray? = null
            var w = 0
            var h = 0
            var expected = 0
            var indexed = false
            var dataSeen = false
            var separate = false
            var endedDefault = false
            val shared = mutableListOf<Pair<String, Slice>>()
            var ordinal = 0
            val frames = mutableListOf<Plane>()
            var chunks = 0
            while (input.remaining() >= 12) {
                verify()
                require(++chunks <= 16384)
                val size = input.int
                require(size in 0..(input.remaining() - 8))
                val start = input.position()
                val name = String(bytes, start, 4, Charsets.US_ASCII)
                val offset = start + 4
                val chunk = ByteBuffer.wrap(bytes, offset, size).slice()
                input.position(offset + size)
                val crc = CRC32().apply { update(bytes, start, size + 4) }.value.toInt()
                require(input.int == crc)
                if (dataSeen && name != "IDAT") endedDefault = true
                when (name) {
                    "IHDR" -> {
                        require(chunks == 1 && size == 13)
                        header = bytes.copyOfRange(offset, offset + 13)
                        w = chunk.int
                        h = chunk.int
                        require(w in 1..4096 && h in 1..4096 && w.toLong() * h <= 12_000_000L)
                        val depth = chunk.get().toInt()
                        val type = chunk.get().toInt()
                        indexed = type == 3
                        require(if (indexed) depth in setOf(1, 2, 4, 8) else type in setOf(0, 2, 4, 6) && depth == 8)
                        repeat(3) { require(chunk.get().toInt() == 0) }
                    }
                    "acTL" -> {
                        require(header != null && size == 8 && expected == 0)
                        expected = chunk.int
                        require(expected in 2..StudioDocument.MAX_LAYERS && expected * w.toLong() * h <= 48_000_000L)
                        require(chunk.int == 0)
                    }
                    "fcTL" -> {
                        require(size == 26 && frames.size < expected && chunk.int == ordinal++)
                        require(frames.isEmpty() || frames.last().pieces.isNotEmpty())
                        val fw = chunk.int
                        val fh = chunk.int
                        val x = chunk.int
                        val y = chunk.int
                        require(fw in 1..w && fh in 1..h && x in 0..(w - fw) && y in 0..(h - fh))
                        if (!dataSeen) require(frames.isEmpty() && fw == w && fh == h)
                        val num = chunk.short.toInt() and 65535
                        val den = (chunk.short.toInt() and 65535).let { if (it == 0) 100 else it }
                        val dispose = chunk.get().toInt()
                        val blend = chunk.get().toInt()
                        require(num > 0 && dispose in 0..2 && blend in 0..1)
                        frames.add(Plane(num, den, fw, fh, x, y,
                            if (frames.isEmpty() && dispose == 2) 1 else dispose, blend == 1))
                    }
                    "IDAT" -> {
                        require(expected > 0 && !endedDefault && frames.size <= 1)
                        if (indexed) require(shared.any { it.first == "PLTE" })
                        if (size > 0) {
                            dataSeen = true
                            separate = frames.isEmpty()
                            if (!separate) frames.last().pieces.add(Slice(offset, size))
                        }
                    }
                    "fdAT" -> {
                        require(dataSeen && frames.isNotEmpty() && (frames.size > 1 || separate) && size >= 4 && chunk.int == ordinal++)
                        if (size > 4) frames.last().pieces.add(Slice(offset + 4, size - 4))
                    }
                    "IEND" -> {
                        require(!input.hasRemaining() && size == 0 && frames.isNotEmpty() &&
                            frames.size == expected && frames.last().pieces.isNotEmpty())
                        return StudioFrameFile(bytes, requireNotNull(header), w, h, rate(frames), frames, shared)
                    }
                    "PLTE", "tRNS", "sRGB", "gAMA", "cHRM" -> {
                        require(header != null && !dataSeen && shared.none { it.first == name })
                        require(when (name) {
                            "PLTE" -> size in 3..768 && size % 3 == 0
                            "tRNS" -> size in 1..256 && (!indexed || shared.any { it.first == "PLTE" })
                            "sRGB" -> size == 1
                            "gAMA" -> size == 4
                            else -> size == 32
                        })
                        shared.add(name to Slice(offset, size))
                    }
                    "pHYs", "bKGD", "tIME", "tEXt", "iTXt", "zTXt", "eXIf" -> require(header != null)
                    else -> error("Unsupported APNG chunk")
                }
            }
            error("Incomplete animation")
        }
    }
}
