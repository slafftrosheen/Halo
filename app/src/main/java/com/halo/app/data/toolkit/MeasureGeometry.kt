package com.halo.app.data.toolkit

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.*

/** Use a common axis scale. For a photo, inputs must be image pixels, not independently normalized axes. */
internal fun HaloMeasurement.angle(first: MeasurementPoint, next: MeasurementPoint,
                                   second: MeasurementPoint, last: MeasurementPoint): Double {
    val dx = next.x - first.x
    val dy = next.y - first.y
    val ex = last.x - second.x
    val ey = last.y - second.y
    require(hypot(dx, dy) in 1e-8..1e9 && hypot(ex, ey) in 1e-8..1e9)
    return Math.toDegrees(atan2(abs(dx * ey - dy * ex), dx * ex + dy * ey))
}

internal fun HaloMeasurement.height(horizontal: Double, upper: Double, lower: Double): Double {
    require(horizontal in .01..10000.0 && lower in -89.0..89.0 && upper in -89.0..89.0 && upper > lower)
    return horizontal * (tan(Math.toRadians(upper)) - tan(Math.toRadians(lower)))
}

/** Interpolate every mark from the original length so rounding never accumulates along the ruler. */
internal fun HaloMeasurement.marks(length: BigDecimal, inset: BigDecimal, count: Int): List<BigDecimal> {
    require(count in 2..100)
    require(listOf(length, inset).all { it.scale() in -6..3 && it.signum() >= 0 && it <= BigDecimal(1000000) })
    val distance = length - inset - inset
    require(distance >= BigDecimal(count - 1).movePointLeft(3))
    return List(count) { i -> inset + (distance * BigDecimal(i)).divide(BigDecimal(count - 1), 3, RoundingMode.HALF_UP) }
}

internal fun HaloMeasurement.readWalls(values: Any?): List<RoomWall> {
    val rows = requireNotNull(values as? List<*>)
    require(rows.size in 1..120)
    return rows.map { value ->
        val map = requireNotNull(value as? Map<*, *>)
        require(map.keys == setOf("metres", "turn"))
        val turn = map["turn"]
        require(turn == "LEFT" || turn == "RIGHT")
        val metres = requireNotNull(map["metres"] as? Number).toDouble()
        require(validWall(metres))
        RoomWall(metres, turn == "LEFT")
    }
}

internal val measuredWallsSchema = mapOf(
    "type" to "array", "minItems" to 1, "maxItems" to 120,
    "items" to mapOf("type" to "object", "additionalProperties" to false, "required" to listOf("metres", "turn"),
        "properties" to mapOf("metres" to mapOf("type" to "number", "minimum" to .01, "maximum" to 100),
            "turn" to mapOf("type" to "string", "enum" to listOf("LEFT", "RIGHT"))))
)
