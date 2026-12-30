package com.halo.app.data.studio

import android.graphics.Bitmap
import kotlin.math.*
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

/** Non-destructive RGB curve, levels, HSL and optional two-stop gradient on one image source. */
data class StudioTone(
    val black: Int = 0, val white: Int = 255, val gamma: Int = 100,
    val shadows: Int = 64, val middle: Int = 128, val lights: Int = 192,
    val hue: Int = 0, val chroma: Int = 0, val lightness: Int = 0,
    val darkRgb: Int = 0x182444, val lightRgb: Int = 0xffdfa8, val mix: Int = 0,
) {
    init {
        require(black in 0..254 && white in black + 1..255 && gamma in 20..400)
        require(shadows in 0..255 && middle in 0..255 && lights in 0..255)
        require(hue in -180..180 && chroma in -100..100 && lightness in -100..100)
        require(darkRgb in 0..0xffffff && lightRgb in 0..0xffffff && mix in 0..100)
    }

    val fields: Map<String, Int> get() = mapOf("black" to black, "white" to white, "gamma" to gamma,
        "shadows" to shadows, "middle" to middle, "lights" to lights, "hue" to hue,
        "chroma" to chroma, "lightness" to lightness, "darkRgb" to darkRgb, "lightRgb" to lightRgb, "mix" to mix)

    fun changed(changes: Map<String, Any?>): StudioTone {
        val existing = fields
        require(changes.isNotEmpty() && existing.keys.containsAll(changes.keys))
        fun part(key: String): Int {
            if (key !in changes) return existing.getValue(key)
            val value = (changes[key] as? Number)?.toDouble() ?: error("Expected tone value")
            require(value.toInt().toDouble() == value)
            return value.toInt()
        }
        return StudioTone(part("black"), part("white"), part("gamma"), part("shadows"), part("middle"),
            part("lights"), part("hue"), part("chroma"), part("lightness"), part("darkRgb"), part("lightRgb"), part("mix"))
    }

    /** Hermite interpolation with limited tangents avoids overshooting adjacent control points. */
    fun response(): IntArray {
        val x = intArrayOf(0, 64, 128, 192, 255)
        val y = intArrayOf(0, shadows, middle, lights, 255)
        val slope = DoubleArray(4) { i -> (y[i + 1] - y[i]).toDouble() / (x[i + 1] - x[i]) }
        val tangent = DoubleArray(5) { i ->
            when {
                i == 0 -> slope.first()
                i == 4 -> slope.last()
                slope[i - 1] * slope[i] <= 0 -> 0.0
                else -> 2.0 * slope[i - 1] * slope[i] / (slope[i - 1] + slope[i])
            }
        }
        return IntArray(256) { input ->
            val position = ((input - black).toDouble() / (white - black)).coerceIn(0.0, 1.0).pow(100.0 / gamma) * 255
            val i = minOf(position.toInt() / 64, 3)
            val span = x[i + 1] - x[i]
            val t = (position - x[i]) / span
            val u = 1 - t
            (y[i] * u * u * (1 + 2 * t) + y[i + 1] * t * t * (3 - 2 * t) +
                span * (t * u * u * tangent[i] - t * t * u * tangent[i + 1])).roundToInt().coerceIn(0, 255)
        }
    }

    fun pixel(input: Int, table: IntArray): Int {
        if (input ushr 24 == 0) return input
        var r = table[input shr 16 and 255]
        var g = table[input shr 8 and 255]
        var b = table[input and 255]
        if (hue != 0 || chroma != 0 || lightness != 0) {
            val low = minOf(r, g, b)
            val high = maxOf(r, g, b)
            val difference = (high - low).toFloat()
            val sum = high + low
            val rawHue = when {
                difference == 0f -> 0f
                high == r -> (g - b) / difference
                high == g -> 2f + (b - r) / difference
                else -> 4f + (r - g) / difference
            }
            val h = (rawHue + hue / 60f + 12f) % 6f
            val l = (sum / 510f + lightness / 100f).coerceIn(0f, 1f)
            val s = if (difference == 0f) 0f else
                (difference / (255 - abs(sum - 255)) * (1f + chroma / 100f)).coerceIn(0f, 1f)
            val amplitude = s * minOf(l, 1f - l)
            fun component(n: Float): Int {
                val k = (n + 2 * h) % 12f
                return ((l - amplitude * maxOf(-1f, minOf(k - 3f, 9f - k, 1f))) * 255).roundToInt().coerceIn(0, 255)
            }
            r = component(0f)
            g = component(8f)
            b = component(4f)
        }
        if (mix > 0) {
            val level = (r * 54 + g * 183 + b * 19 + 128) shr 8
            fun tint(value: Int, shift: Int): Int {
                val first = darkRgb shr shift and 255
                val last = lightRgb shr shift and 255
                val tone = (first * (255 - level) + last * level + 127) / 255
                return (value * (100 - mix) + tone * mix + 50) / 100
            }
            r = tint(r, 16); g = tint(g, 8); b = tint(b, 0)
        }
        return (input and -0x1000000) or (r shl 16) or (g shl 8) or b
    }
}

internal suspend fun StudioTone.applyTo(bitmap: Bitmap) {
    check(bitmap.isMutable)
    val pixels = IntArray(bitmap.width)
    val response = response()
    for (y in 0 until bitmap.height) {
        if (y % 12 == 0) coroutineContext.ensureActive()
        bitmap.getPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
        for (i in pixels.indices) pixels[i] = pixel(pixels[i], response)
        bitmap.setPixels(pixels, 0, bitmap.width, 0, y, bitmap.width, 1)
    }
}

internal fun StudioDocument.toneCommand(layer: StudioLayer, tone: StudioTone, copyName: String?): StudioCommand {
    require(layer.kind == StudioLayerKind.IMAGE && !layer.locked && layer.visible && layer.opacity > 0)
    val index = layers.indexOf(layer)
    require(index >= 0)
    val next = layer.copy(tone = tone.takeUnless { it == StudioTone() })
    require(next != layer)
    if (copyName == null) return StudioCommand.Replace(next)
    require(layers.size < StudioDocument.MAX_LAYERS && copyName.isNotBlank() && copyName.length <= 120)
    val copy = next.copy(id = java.util.UUID.randomUUID().toString(), name = copyName)
    return StudioCommand.Batch(listOf(StudioCommand.Replace(layer.copy(visible = false)),
        StudioCommand.Add(copy), StudioCommand.Move(copy.id, index + 1)))
}
