package com.halo.app.ui.planner.v13

import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Duration

/** halo 13.0 · "Find 1 hour for the gym this week" → three calm options, never auto-booked. */
data class Busy(val start: LocalDateTime, val end: LocalDateTime)
data class Slot(val start: LocalDateTime, val end: LocalDateTime, val why: String)

enum class PlannerWindow(val start: LocalTime, val end: LocalTime) {
    ANY(LocalTime.of(8, 0), LocalTime.of(21, 0)),
    MORNING(LocalTime.of(8, 0), LocalTime.NOON),
    AFTERNOON(LocalTime.NOON, LocalTime.of(17, 0)),
    EVENING(LocalTime.of(17, 0), LocalTime.of(21, 0))
}

object FindTime {
    fun options(busy: List<Busy>, from: LocalDateTime, days: Int, length: Duration,
                dayStart: LocalTime = LocalTime.of(8, 0), dayEnd: LocalTime = LocalTime.of(21, 0),
                buffer: Duration = Duration.ofMinutes(15), wanted: Int = 3): List<Slot> {
        require(days in 1..31 && wanted > 0 && !length.isNegative && !length.isZero &&
            !buffer.isNegative && dayStart < dayEnd)
        val out = mutableListOf<Slot>()
        val blocked = busy.filter { it.end > it.start }.sortedBy { it.start }
        for (d in 0 until days) {
            val day = from.toLocalDate().plusDays(d.toLong())
            var cursor = maxOf(day.atTime(dayStart), from)
            val end = day.atTime(dayEnd)
            // Spread a multi-day search over distinct dates. Within one day, show several real alternatives.
            while (cursor.plus(length) <= end && out.size < wanted) {
                for (event in blocked) {
                    val bufferedStart = event.start.minus(buffer)
                    val bufferedEnd = event.end.plus(buffer)
                    if (bufferedEnd <= cursor) continue
                    if (bufferedStart >= end || cursor.plus(length) <= bufferedStart) break
                    cursor = bufferedEnd
                    if (cursor.second != 0 || cursor.nano != 0) cursor = cursor.withSecond(0).withNano(0).plusMinutes(1)
                }
                if (cursor.plus(length) > end) break
                out += Slot(cursor, cursor.plus(length), if (d == 0) "today" else "free_gap")
                if (days > 1) break
                cursor = cursor.plus(length).plus(buffer)
            }
            if (out.size == wanted) break                    // one option per day → spread across the week
        }
        return out
    }
}
