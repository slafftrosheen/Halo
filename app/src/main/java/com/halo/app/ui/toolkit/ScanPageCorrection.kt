package com.halo.app.ui.toolkit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.roundToInt

/** Coordinates are thousandths of the source. Tilt is in tenths of a degree and bow is per mille. */
internal data class ScanPageCorrection(
    val left: Int = 0, val top: Int = 0, val right: Int = 1000, val bottom: Int = 1000,
    val tilt: Int = 0, val bow: Int = 0, val filter: ScanPaperFilter = ScanPaperFilter.ORIGINAL,
) {
    init {
        require(left in 0..900 && top in 0..900 && right in (left + 100)..1000 && bottom in (top + 100)..1000)
        require(tilt in -150..150 && bow in -120..120)
    }

    fun size(input: Bitmap) = ((input.width * (right - left) / 1000f).roundToInt().coerceAtLeast(1)) to
        ((input.height * (bottom - top) / 1000f).roundToInt().coerceAtLeast(1))

    /** Always render from the opened page. A slider move never resamples a previous preview. */
    fun render(input: Bitmap, edge: Int? = null): Bitmap {
        require(!input.isRecycled && input.width.toLong() * input.height <= 16_000_000L)
        val (w, h) = size(input)
        val scale = if (edge == null) 1f else minOf(1f, edge.toFloat() / maxOf(w, h))
        val width = (w * scale).roundToInt().coerceAtLeast(1)
        val height = (h * scale).roundToInt().coerceAtLeast(1)
        if (width == input.width && height == input.height && tilt == 0 && bow == 0) return filter.render(input)
        val corrected = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(corrected)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        canvas.drawColor(Color.WHITE)
        canvas.rotate(tilt / 10f, width / 2f, height / 2f)
        canvas.scale(width.toFloat() / w, height.toFloat() / h)
        canvas.translate(-input.width * left / 1000f, -input.height * top / 1000f)
        if (bow == 0) canvas.drawBitmap(input, 0f, 0f, paint)
        else {
            // Map the curved baseline of a bound page onto a straight line. Vertical edges stay fixed.
            val cols = 32
            val rows = 12
            val vertices = FloatArray((cols + 1) * (rows + 1) * 2)
            var cursor = 0
            for (j in 0..rows) for (i in 0..cols) {
                val x = i.toFloat() / cols
                val y = j.toFloat() / rows
                val shift = 4f * x * (1f - x) * bow / 1000f
                vertices[cursor++] = input.width * x
                vertices[cursor++] = input.height * (y + shift)
            }
            canvas.drawBitmapMesh(input, cols, rows, vertices, 0, null, 0, paint)
        }
        val final = filter.render(corrected)
        if (final !== corrected) corrected.recycle()
        return final
    }
}

internal data class ScanPageInput(val source: Bitmap, val generation: Int = source.generationId) {
    fun matches(other: Bitmap?) = other === source && !source.isRecycled && source.generationId == generation
}

internal data class ScanPaperSelection(val count: Int, val included: Set<Int> = (0 until count).toSet()) {
    init { require(count in 1..SCAN_PAGE_LIMIT && included.all { it in 0 until count }) }
    val ordered get() = (0 until count).filter { it in included }
    fun toggle(index: Int) = copy(included = if (index in included) included - index else included + index)
    fun pages(source: List<Bitmap>): List<Bitmap> {
        require(source.size == count && included.isNotEmpty())
        return ordered.map(source::get)
    }
}
