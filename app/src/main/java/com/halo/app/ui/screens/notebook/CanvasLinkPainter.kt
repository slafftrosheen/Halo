package com.halo.app.ui.screens.notebook

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.TextPaint
import android.text.TextUtils
import com.halo.app.data.notebook.CanvasEdge
import com.halo.app.data.notebook.structuralLink
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sign

/** One board-space path for the workspace, presentation and flattened print copy. End caps meet
 * the edges of cards so the direction is still visible after the cards have been painted. */
internal class CanvasLinkPainter(
    private val canvas: Canvas, private val kind: CanvasLinkStyle, private val unit: Float,
    private val color: Int, private val paper: Int, private val ink: Int, private val labels: Boolean,
    private val labelScale: Float = 1f,
) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val dash by lazy { DashPathEffect(floatArrayOf(3 * unit, 5 * unit), 0f) }
    private val text by lazy {
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = unit * 12f * labelScale; this.color = ink }
    }
    private val path = Path()
    private val used = ArrayList<RectF>()

    fun connect(edge: CanvasEdge, a: RectF, b: RectF, primary: Boolean = false) {
        val dx = b.centerX() - a.centerX()
        val dy = b.centerY() - a.centerY()
        val xGap = abs(dx) - (a.width() + b.width()) / 2f
        val yGap = abs(dy) - (a.height() + b.height()) / 2f
        val horizontal = xGap >= yGap
        val gap = maxOf(xGap, yGap)
        if (!gap.isFinite() || unit <= 0f) return
        val sx = if (horizontal && gap > 0) a.centerX() + sign(dx) * a.width() / 2 else a.centerX()
        val sy = if (!horizontal && gap > 0) a.centerY() + sign(dy) * a.height() / 2 else a.centerY()
        val tx = if (horizontal && gap > 0) b.centerX() - sign(dx) * b.width() / 2 else b.centerX()
        val ty = if (!horizontal && gap > 0) b.centerY() - sign(dy) * b.height() / 2 else b.centerY()
        val mx = (sx + tx) / 2f
        val my = (sy + ty) / 2f
        val c1x = if (horizontal) mx else sx
        val c1y = if (horizontal) sy else my
        val c2x = if (horizontal) mx else tx
        val c2y = if (horizontal) ty else my
        val bent = kind == CanvasLinkStyle.CURVED || kind == CanvasLinkStyle.ELBOW
        path.rewind()
        path.moveTo(sx, sy)
        when (kind) {
            CanvasLinkStyle.STRAIGHT, CanvasLinkStyle.DOTTED -> path.lineTo(tx, ty)
            CanvasLinkStyle.CURVED -> path.cubicTo(c1x, c1y, c2x, c2y, tx, ty)
            CanvasLinkStyle.ELBOW -> {
                path.lineTo(c1x, c1y)
                path.lineTo(c2x, c2y)
                path.lineTo(tx, ty)
            }
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = unit * (if (primary) 2.8f else 1.8f)
        paint.color = color
        if (primary) paint.alpha = 255
        paint.pathEffect = if (kind == CanvasLinkStyle.DOTTED) dash else null
        canvas.drawPath(path, paint)
        paint.pathEffect = null
        if (gap < 7f * unit) return
        val vx = tx - if (bent) c2x else sx
        val vy = ty - if (bent) c2y else sy
        val length = hypot(vx, vy)
        if (length <= 0f) return
        val k = min(unit * 9f, gap * .5f) / length
        val wx = vx * k
        val wy = vy * k
        path.rewind()
        path.moveTo(tx, ty)
        path.lineTo(tx - wx - wy * .55f, ty - wy + wx * .55f)
        path.lineTo(tx - wx + wy * .55f, ty - wy - wx * .55f)
        path.close()
        paint.style = Paint.Style.FILL
        canvas.drawPath(path, paint)
        val label = edge.label
        if (!labels || label.isNullOrBlank() || label.structuralLink() || used.size >= 96) return
        val width = min(unit * 180f, if (horizontal) gap - 36f * unit else unit * 180f)
        if (width < unit * 32f) return
        val safe = TextUtils.ellipsize(label.replace('\n', ' '), text, width, TextUtils.TruncateAt.END).toString()
        val halfWidth = text.measureText(safe) / 2 + unit * 6
        val halfHeight = (text.descent() - text.ascent()) / 2 + unit * 3
        val box = RectF(mx - halfWidth, my - halfHeight, mx + halfWidth, my + halfHeight)
        if (RectF.intersects(box, a) || RectF.intersects(box, b) || used.any { RectF.intersects(it, box) }) return
        used += box
        paint.color = paper
        canvas.drawRoundRect(box, 7f * unit, 7f * unit, paint)
        canvas.drawText(safe, box.left + unit * 6, my - (text.ascent() + text.descent()) / 2, text)
    }
}
