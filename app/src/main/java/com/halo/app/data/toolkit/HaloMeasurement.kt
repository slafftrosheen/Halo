package com.halo.app.data.toolkit

import kotlin.math.hypot
import kotlin.math.abs

internal data class MeasurementPoint(val x: Double, val y: Double)
internal data class RoomWall(val metres: Double, val left: Boolean)
internal data class RoomMeasurements(val wallLength: Double, val gap: Double, val area: Double?)

internal object HaloMeasurement {
    fun imageEstimate(referenceCentimetres: Double, referencePixels: Double, measuredPixels: Double): Double {
        require(referenceCentimetres.isFinite() && referenceCentimetres > 0 && referenceCentimetres <= 100_000)
        require(referencePixels.isFinite() && measuredPixels.isFinite() && referencePixels >= 8 && measuredPixels >= 2)
        require(referencePixels <= 200_000 && measuredPixels <= 200_000)
        return (referenceCentimetres * measuredPixels / referencePixels).also {
            require(it.isFinite() && it > 0 && it <= 1_000_000)
        }
    }

    fun imageEstimate(width: Int, height: Int, points: List<MeasurementPoint>, referenceCentimetres: Double): Double {
        require(width > 0 && height > 0 && points.size == 4 && points.all { it.x in 0.0..1.0 && it.y in 0.0..1.0 })
        fun separation(first: Int, second: Int) = hypot(
            (points[first].x - points[second].x) * width,
            (points[first].y - points[second].y) * height,
        )
        return imageEstimate(referenceCentimetres, separation(0, 1), separation(2, 3))
    }

    fun roomPoints(walls: List<RoomWall>): List<MeasurementPoint> {
        require(walls.size <= 120)
        var direction = 0
        var point = MeasurementPoint(0.0, 0.0)
        return buildList {
            add(point)
            for (wall in walls) {
                require(validWall(wall.metres))
                point = when (direction) {
                    0 -> point.copy(x = point.x + wall.metres)
                    1 -> point.copy(y = point.y + wall.metres)
                    2 -> point.copy(x = point.x - wall.metres)
                    else -> point.copy(y = point.y - wall.metres)
                }
                add(point)
                direction = (direction + if (wall.left) 3 else 1) % 4
            }
        }
    }

    fun validWall(length: Double): Boolean = length.isFinite() && length in .01..100.0

    /** The entered wall lengths remain meaningful even for an open or intersecting outline. */
    fun roomMeasurements(points: List<MeasurementPoint>): RoomMeasurements {
        require(points.isNotEmpty())
        val walls = points.zipWithNext()
        val length = walls.sumOf { (a, b) -> hypot(b.x - a.x, b.y - a.y) }
        val gap = hypot(points.last().x - points.first().x, points.last().y - points.first().y)
        val tolerance = 1e-8
        if (gap > tolerance || walls.size < 4) return RoomMeasurements(length, gap, null)
        // Generated walls are axis-aligned. Non-neighbouring segments must not cross or touch.
        fun overlaps(a: Double, b: Double, c: Double, d: Double) =
            maxOf(minOf(a, b), minOf(c, d)) <= minOf(maxOf(a, b), maxOf(c, d)) + tolerance
        for (i in walls.indices) {
            val (a, b) = walls[i]
            for (j in i + 2 until walls.size) {
                if (i == 0 && j == walls.lastIndex) continue
                val (c, d) = walls[j]
                if (overlaps(a.x, b.x, c.x, d.x) && overlaps(a.y, b.y, c.y, d.y))
                    return RoomMeasurements(length, 0.0, null)
            }
        }
        val area = abs(walls.sumOf { (a, b) -> a.x * b.y - b.x * a.y }) / 2
        return RoomMeasurements(length, 0.0, area)
    }
}
