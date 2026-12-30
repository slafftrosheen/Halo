package com.halo.app.data.notebook

import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.RoomWall
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

internal data class CanvasRoomPlan(val shape: CanvasVisualShape, val schedule: List<String>, val summary: String) {
    companion object {
        /** Store entered lengths separately from rounded sketch coordinates. Reject a collapsed wall. */
        fun from(walls: List<RoomWall>): CanvasRoomPlan {
            require(walls.isNotEmpty())
            val outline = HaloMeasurement.roomPoints(walls)
            val bounds = HaloMeasurement.roomMeasurements(outline)
            val minX = outline.minOf { it.x }
            val minY = outline.minOf { it.y }
            val width = outline.maxOf { it.x } - minX
            val height = outline.maxOf { it.y } - minY
            val scale = 950.0 / maxOf(width, height)
            val points = outline.map { point ->
                CanvasSketchPoint((500 + (point.x - minX - width / 2) * scale).roundToInt(),
                    (500 + (point.y - minY - height / 2) * scale).roundToInt())
            }
            require(points.zipWithNext().none { (first, last) -> first == last })
            val vector = CanvasVector(kind = CanvasVectorKind.TRACE, form = CanvasPathForm.FREEHAND,
                paths = listOf(points), weight = 3)
            val lines = walls.mapIndexed { i, wall ->
                val metres = BigDecimal.valueOf(wall.metres).stripTrailingZeros().toPlainString()
                "${i + 1}   $metres m   " + if (wall.left) "↰" else "↱"
            }.chunked(15).map { it.joinToString("\n") }
            fun show(v: Double) = BigDecimal.valueOf(v).setScale(3, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
            val summary = "Σ ${show(bounds.wallLength)} m" + (bounds.area?.let { "\n≈ ${show(it)} m²" } ?: "")
            return CanvasRoomPlan(CanvasVisualShape(fill = null, vector = vector), lines, summary)
        }
    }
}

internal data class CanvasRoomReceipt(val canvasId: String, val shapeId: String, val version: String)
