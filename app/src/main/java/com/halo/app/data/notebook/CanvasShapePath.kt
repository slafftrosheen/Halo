package com.halo.app.data.notebook

import android.graphics.Path
import android.graphics.RectF

internal fun shapeOutline(kind: CanvasShapeKind, area: RectF, radius: Float): Path = Path().apply {
    val x = area.left
    val y = area.top
    val w = area.width()
    val h = area.height()
    when (kind) {
        CanvasShapeKind.RECTANGLE -> addRoundRect(area, radius, radius, Path.Direction.CW)
        CanvasShapeKind.ELLIPSE -> addOval(area, Path.Direction.CW)
        CanvasShapeKind.DIAMOND -> {
            moveTo(x + w * .5f, y)
            lineTo(x + w, y + h * .5f)
            lineTo(x + w * .5f, y + h)
            lineTo(x, y + h * .5f)
            close()
        }
        CanvasShapeKind.ARROW -> {
            moveTo(x, y + h * .32f)
            lineTo(x + w * .60f, y + h * .32f)
            lineTo(x + w * .60f, y)
            lineTo(x + w, y + h / 2)
            lineTo(x + w * .60f, y + h)
            lineTo(x + w * .60f, y + h * .68f)
            lineTo(x, y + h * .68f)
            close()
        }
    }
}

internal fun CanvasVector.combinedPath(area: RectF, unit: Float): Path? {
    require(kind == CanvasVectorKind.COMBINE)
    val pair = if (reverse) parts.asReversed() else parts
    fun part(piece: CanvasPathPart): Path {
        val x = area.left + area.width() * piece.x / 1000f
        val y = area.top + area.height() * piece.y / 1000f
        val rect = RectF(x, y, x + area.width() * piece.width / 1000f, y + area.height() * piece.height / 1000f)
        return shapeOutline(piece.kind, rect, piece.corner * unit)
    }
    val op = when (join) {
        CanvasPathJoin.UNION -> Path.Op.UNION
        CanvasPathJoin.SUBTRACT -> Path.Op.DIFFERENCE
        CanvasPathJoin.INTERSECT -> Path.Op.INTERSECT
        CanvasPathJoin.XOR -> Path.Op.XOR
    }
    val result = part(pair[0])
    if (!result.op(part(pair[1]), op) || result.isEmpty) return null
    val bounds = RectF()
    @Suppress("DEPRECATION")
    result.computeBounds(bounds, true)
    return result.takeUnless { bounds.isEmpty }
}

internal fun CanvasVector.drawable(width: Float, height: Float): Boolean =
    kind != CanvasVectorKind.COMBINE || combinedPath(RectF(0f, 0f, width, height), 1f) != null
