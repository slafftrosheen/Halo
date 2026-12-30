package com.halo.app.ui.screens.notebook

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import com.halo.app.data.notebook.*

/** Board, path inspector, presentations and print sets all use board coordinates. */
internal fun drawCanvasShape(canvas: Canvas, shape: CanvasVisualShape, width: Float, height: Float, unit: Float, line: Int) {
    if (width <= 0f || height <= 0f || unit <= 0f) return
    val vector = shape.vector
    val w = ((vector?.weight ?: shape.outline) * unit).coerceAtMost(minOf(width, height) * .4f)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = vector?.ink ?: line
        strokeWidth = w
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    val inset = (unit + w / 2f).coerceAtMost(minOf(width, height) * .25f)
    val area = RectF(inset, inset, width - inset, height - inset)
    val restore = canvas.save()
    try {
        canvas.clipRect(0f, 0f, width, height)
        if (vector == null || vector.kind == CanvasVectorKind.COMBINE) {
            val path = if (vector == null) shapeOutline(shape.kind, area, shape.corner * unit)
                else vector.combinedPath(area, unit) ?: return
            shape.fill?.let { canvas.drawPath(path, Paint(paint).apply { color = it }) }
            if (w > 0) {
                paint.style = Paint.Style.STROKE
                canvas.drawPath(path, paint)
            }
            return
        }
        fun fitLabel(limit: Float) {
            paint.textSize = (vector.letteringSize * unit).coerceAtMost(area.height() * .46f)
            val length = paint.measureText(vector.label)
            if (length > limit) paint.textSize *= limit.coerceAtLeast(.1f) / length
        }
        if (vector.kind == CanvasVectorKind.DIMENSION) {
            val y = area.top + area.height() * .73f
            val h = area.height() * .15f
            canvas.drawLine(area.left, y, area.right, y, paint)
            for (x in listOf(area.left, area.right)) canvas.drawLine(x, y - h, x, y + h, paint)
            fitLabel(area.width() * .94f)
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(vector.label, width / 2f, area.top + area.height() * .48f - paint.descent(), paint)
            return
        }
        if (vector.kind == CanvasVectorKind.LETTERING) {
            fitLabel(area.width() * 2f)
            val padding = minOf(paint.textSize * .7f, area.width() / 4f, area.height() / 4f)
            area.inset(padding, padding)
            val curve = vector.path(area, vector.contour)
            val length = PathMeasure(curve, false).length
            if (length <= 0f) return
            fitLabel(length * .96f)
            canvas.drawTextOnPath(vector.label, curve, ((length - paint.measureText(vector.label)) / 2f).coerceAtLeast(0f),
                -(paint.ascent() + paint.descent()) / 2f, paint)
            return
        }
        paint.style = Paint.Style.STROKE
        paint.pathEffect = when (vector.brush) {
            CanvasPathBrush.SOLID -> null
            CanvasPathBrush.DASHES -> DashPathEffect(floatArrayOf(3.5f * w, 2.5f * w), 0f)
            CanvasPathBrush.DOTS -> DashPathEffect(floatArrayOf(.02f * w, 2.15f * w), 0f)
        }
        repeat(vector.paths.size.coerceAtLeast(1)) { index ->
            val single = vector.paths.getOrNull(index)?.takeIf { it.all { p -> p == it.first() } }?.firstOrNull()
            if (single != null) canvas.drawPoint(area.left + single.x * area.width() / 1000f,
                area.top + single.y * area.height() / 1000f, paint)
            else canvas.drawPath(vector.path(area, index), paint)
        }
    } finally { canvas.restoreToCount(restore) }
}

private fun CanvasVector.path(area: RectF, index: Int): Path = Path().apply {
    val start = if (reverse) area.right else area.left
    val end = if (reverse) area.left else area.right
    val y = area.centerY()
    val span = end - start
    when (form) {
        CanvasPathForm.LINE -> { moveTo(start, y); lineTo(end, y) }
        CanvasPathForm.CIRCLE -> addOval(area, if (reverse) Path.Direction.CCW else Path.Direction.CW)
        CanvasPathForm.ARC -> {
            moveTo(start, area.bottom)
            cubicTo(start + .15f * span, area.top, start + .85f * span, area.top, end, area.bottom)
        }
        CanvasPathForm.WAVE -> {
            val first = if (reverse) area.bottom else area.top
            val second = if (reverse) area.top else area.bottom
            moveTo(start, y)
            cubicTo(start + .2f * span, first, start + .3f * span, first, area.centerX(), y)
            cubicTo(start + .7f * span, second, start + .8f * span, second, end, y)
        }
        CanvasPathForm.FREEHAND -> {
            val points = paths[index]
            (if (reverse) points.asReversed() else points).forEachIndexed { i, point ->
                val x = area.left + point.x * area.width() / 1000f
                val py = area.top + point.y * area.height() / 1000f
                if (i == 0) moveTo(x, py) else lineTo(x, py)
            }
        }
    }
}
