package com.halo.app.data.studio

import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.*

/** A single bounded RGB .cube. Red varies fastest. Uniform input positions are precomputed for 8-bit images. */
internal class StudioColourCube private constructor(
    val size: Int, private val table: FloatArray, lower: FloatArray, upper: FloatArray,
) {
    private val axes = Array(3) { channel ->
        FloatArray(256) { input ->
            val t = (input / 255.0 - lower[channel]) / (upper[channel].toDouble() - lower[channel])
            (t.coerceIn(0.0, 1.0) * (size - 1)).toFloat()
        }
    }

    /** Tetrahedral interpolation over the four vertices in descending fractional order. */
    fun map(color: Int): Int {
        val x = axes[0][color shr 16 and 255]
        val y = axes[1][color shr 8 and 255]
        val z = axes[2][color and 255]
        val r = minOf(x.toInt(), size - 2)
        val g = minOf(y.toInt(), size - 2)
        val b = minOf(z.toInt(), size - 2)
        val base = (r + (g + b * size) * size) * 3
        val red = 3
        val green = 3 * size
        val blue = green * size
        val diagonal = base + red + green + blue
        val rx = x - r
        val gy = y - g
        val bz = z - b
        val top = maxOf(rx, gy, bz)
        val bottom = minOf(rx, gy, bz)
        val first = when (top) { rx -> red; gy -> green; else -> blue }
        val last = when (bottom) { bz -> blue; gy -> green; else -> red }
        val mid = rx + gy + bz - top - bottom
        fun channel(i: Int): Int {
            val value = table[base + i] * (1f - top) + table[base + first + i] * (top - mid) +
                table[diagonal - last + i] * (mid - bottom) + table[diagonal + i] * bottom
            return (value.coerceIn(0f, 1f) * 255).roundToInt()
        }
        return (color and -0x1000000) or (channel(0) shl 16) or (channel(1) shl 8) or channel(2)
    }

    companion object {
        const val MAX_BYTES = 2 * 1024 * 1024

        fun read(input: InputStream, verify: () -> Unit = {}): StudioColourCube {
            val bytes = ByteArrayOutputStream()
            val block = ByteArray(16384)
            while (true) {
                verify()
                val count = input.read(block)
                if (count < 0) break
                require(count > 0 && bytes.size() + count <= MAX_BYTES)
                bytes.write(block, 0, count)
            }
            return parse(bytes.toByteArray().decodeToString(throwOnInvalidSequence = true), verify)
        }

        fun parse(source: String, verify: () -> Unit = {}): StudioColourCube {
            require(source.length in 1..MAX_BYTES)
            val split = Regex("[ \\t]+")
            val seen = hashSetOf<String>()
            var lower = FloatArray(3)
            var upper = FloatArray(3) { 1f }
            var dimension = 0
            var values = FloatArray(0)
            var index = 0
            for ((line, row) in source.removePrefix("\uFEFF").lineSequence().withIndex()) {
                if (line % 256 == 0) verify()
                require(row.length <= 2048)
                val clean = row.substringBefore('#').trim()
                if (clean.isBlank()) continue
                val fields = clean.split(split)
                val key = fields.first()
                fun triple(offset: Int): FloatArray {
                    require(fields.size == offset + 3)
                    return FloatArray(3) { i -> fields[i + offset].toFloat().also { require(it.isFinite() && abs(it) <= 65536) } }
                }
                if (key in setOf("TITLE", "LUT_3D_SIZE", "DOMAIN_MIN", "DOMAIN_MAX")) {
                    require(index == 0 && seen.add(key))
                    when (key) {
                        "TITLE" -> require(fields.size >= 2)
                        "LUT_3D_SIZE" -> {
                            require(fields.size == 2)
                            dimension = fields.last().toInt().also { require(it in 2..33) }
                            values = FloatArray(dimension * dimension * dimension * 3)
                        }
                        "DOMAIN_MIN" -> lower = triple(1)
                        "DOMAIN_MAX" -> upper = triple(1)
                    }
                } else {
                    require(dimension > 0 && index < values.size)
                    triple(0).copyInto(values, index)
                    index += 3
                }
            }
            require(dimension > 0 && index == values.size && lower.indices.all { lower[it] < upper[it] })
            return StudioColourCube(dimension, values, lower, upper)
        }
    }
}
