package com.halo.app.data.notebook

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.style.ReplacementSpan
import com.halo.app.data.workspace.ReportComparison
import com.halo.app.data.workspace.SheetChartKind
import com.halo.app.data.workspace.reportBlocks
import com.halo.app.data.workspace.sheetColumnName

/** Render a vector plot only for an intact generated block. Edited code remains literal. */
internal fun ReportComparison.printableBlock(note: NotebookDocument): String? {
    if (revision != note.revision || id != note.noteId || blockIds.size != 5 || previous.points.isEmpty()) return null
    val expected = previous.reportBlocks(kind, labels, timestamp)
    for (index in listOf(1, 2, 4)) {
        val block = note.blocks.singleOrNull { it.id == blockIds[index] } ?: return null
        if (block.isPendingDeletion() || block.type != expected[index].type || block.text != expected[index].text ||
            block.language != expected[index].language || block.presentation.fonts.isNotEmpty()) return null
    }
    return blockIds[2]
}

internal class ReportPlotSpan(private val snapshot: ReportComparison, private val width: Int) : ReplacementSpan() {
    private val height = 152
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int {
        fm?.apply { ascent = -height; top = ascent; descent = 0; bottom = 0 }
        return width
    }
    override fun draw(canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float,
        top: Int, y: Int, bottom: Int, paint: Paint) {
        val source = snapshot.previous
        val rows = source.selection.rows
        val values = source.points.associate { it.row to it.value.toDouble() }
        val low = minOf(values.values.min(), 0.0)
        val high = maxOf(values.values.max(), 0.0)
        val range = if (high == low) 1.0 else high - low
        val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; strokeWidth = 1.8f }
        canvas.save()
        try {
            canvas.translate(x, (y - height).toFloat())
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), 8f, 8f, brush.apply { color = 0xfff0f7f6.toInt() })
            val step = (width - 32f) / rows.size
            fun position(v: Double) = 120f - ((v - low) / range * 102).toFloat()
            val zero = position(0.0)
            brush.color = 0xff91aaa7.toInt()
            canvas.drawLine(12f, zero, width - 12f, zero, brush)
            var last: Float? = null
            val stride = kotlin.math.ceil(36f / step).toInt().coerceAtLeast(1)
            rows.forEachIndexed { index, row ->
                val center = 16f + step * (index + .5f)
                val point = values[row]?.let(::position)
                brush.color = 0xff006d65.toInt()
                if (point != null) {
                    if (snapshot.kind == SheetChartKind.LINE) {
                        last?.let { canvas.drawLine(center - step, it, center, point, brush) }
                        canvas.drawCircle(center, point, 2.8f, brush)
                    } else {
                        val half = minOf(24f, step * .32f)
                        canvas.drawRect(center - half, minOf(point, zero), center + half, maxOf(point, zero), brush)
                    }
                }
                last = point
                brush.color = 0xff153e3b.toInt()
                brush.textAlign = Paint.Align.CENTER
                if (index % stride == 0) canvas.drawText(sheetColumnName(source.selection.column) + (row + 1), center, 141f, brush)
                val label = source.points.firstOrNull { it.row == row }?.value?.toPlainString() ?: "—"
                if (brush.measureText(label) + 4f <= step)
                    canvas.drawText(label, center, if (point == null) 70f else if (point <= zero) point - 6f else point + 11f, brush)
            }
        } finally { canvas.restore() }
    }
}
