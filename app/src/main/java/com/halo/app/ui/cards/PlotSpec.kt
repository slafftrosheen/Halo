package com.halo.app.ui.cards

import kotlin.math.abs
import kotlin.math.roundToInt

// Preserve distinct samples even at maximum zoom on the smallest supported interval.
internal fun plotNumber(value: Double): String {
    val magnitude = abs(value)
    val scientific = magnitude >= 1e9 || (magnitude > 0 && magnitude < 0.001)
    return java.text.DecimalFormat(if (scientific) "0.########E0" else "0.########")
        .format(if (value == 0.0) 0.0 else value)
}

internal data class PlotRange(val label: String, val low: Double, val high: Double, val initial: Double) {
    fun at(fraction: Double): Double = low + (high - low) * fraction.coerceIn(0.0, 1.0)
    fun fraction(value: Double): Float = ((value - low) / (high - low)).toFloat().coerceIn(0f, 1f)
    fun fromSlider(position: Float): Double = at((position * 100).roundToInt() / 100.0)
}

internal data class PlotSpec(
    val x: PlotRange = PlotRange("x", -10.0, 10.0, 0.0),
    val a: PlotRange = PlotRange("a", -5.0, 5.0, 1.0),
    val b: PlotRange = PlotRange("b", -5.0, 5.0, 1.0),
    val output: String = "y",
    val start: Int = 0,
    val requiredParameters: Int = 0,
) {
    companion object {
        private val whitespace = Regex("\\s+")
        private val decimal = Regex("""[+-]?\d+(?:\.\d+)?""")

        /** Only leading, single-line plot directives. Labels are inert text, never identifiers. */
        fun parse(source: String): PlotSpec {
            var spec = PlotSpec()
            val seen = mutableSetOf<String>()
            var cursor = 0
            while (cursor < source.length) {
                val end = source.indexOf('\n', cursor).let { if (it < 0) source.length else it }
                val line = source.substring(cursor, end).trim()
                if (line.isNotEmpty() && !line.startsWith("//")) break
                if (line.isNotEmpty()) {
                    val fields = line.removePrefix("//").trim().split(whitespace)
                    val key = fields.first()
                    if (!seen.add(key)) throw PlotError(cursor)
                    fun label(from: Int) = fields.drop(from).joinToString(" ").takeIf { name ->
                        name.length in 1..36 && name.none { it.isISOControl() || it.category == CharCategory.FORMAT }
                    } ?: throw PlotError(cursor)
                    fun value(at: Int): Double = fields.getOrNull(at)?.takeIf(decimal::matches)
                        ?.toDoubleOrNull()?.takeIf { abs(it) <= 1_000_000 } ?: throw PlotError(cursor)
                    fun range(): PlotRange {
                        val low = value(1)
                        val high = value(2)
                        if (high - low < 0.001) throw PlotError(cursor)
                        val initial = if (key == "x") (low + high) / 2 else value(3)
                        if (initial !in low..high) throw PlotError(cursor)
                        return PlotRange(label(if (key == "x") 3 else 4), low, high, initial)
                    }
                    spec = when (key) {
                        "x" -> spec.copy(x = range())
                        "a" -> spec.copy(a = range())
                        "b" -> spec.copy(b = range())
                        "y" -> spec.copy(output = label(1))
                        else -> throw PlotError(cursor)
                    }
                }
                cursor = (end + 1).coerceAtMost(source.length)
            }
            return spec.copy(start = cursor, requiredParameters = when {
                "b" in seen -> 2
                "a" in seen -> 1
                else -> 0
            })
        }
    }
}
