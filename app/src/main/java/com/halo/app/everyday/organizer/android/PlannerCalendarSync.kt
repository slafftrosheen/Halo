package com.halo.app.everyday.organizer.android

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract
import com.halo.app.ui.planner.v13.Busy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.*

/** Live free/busy overlay. Never request event text, persist a row or register a second alert. */
internal object PlannerCalendarSync {
    private fun prefs(context: Context) = context.getSharedPreferences("halo_planner_sync", Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("busy", false)
    fun set(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean("busy", enabled && PhoneCalendarAgenda.permitted(context)).apply()
    }

    /** null means disconnected. A failed or partial query must never be treated as an empty calendar. */
    suspend fun read(context: Context, day: LocalDate, days: Int, zone: ZoneId): List<Busy>? = withContext(Dispatchers.IO) {
        if (!enabled(context)) return@withContext null
        require(days in 1..7)
        check(PhoneCalendarAgenda.permitted(context))
        val first = day.atStartOfDay()
        val end = first.plusDays(days.toLong())
        // All-day values are UTC dates. Pad the provider window, then clip after conversion.
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().apply {
            ContentUris.appendId(this, first.minusDays(1).atZone(zone).toInstant().toEpochMilli())
            ContentUris.appendId(this, end.plusDays(1).atZone(zone).toInstant().toEpochMilli())
        }.build()
        val columns = arrayOf("begin", "end", "allDay", "availability", "eventStatus", "selfAttendeeStatus")
        val rows = checkNotNull(context.contentResolver.query(uri, columns, "visible = 1", null, "begin ASC"))
        val ranges = rows.use {
            check(it.count <= 4096)
            buildList {
                while (it.moveToNext()) {
                    if (it.getInt(3) == CalendarContract.Events.AVAILABILITY_FREE ||
                        it.getInt(4) == CalendarContract.Events.STATUS_CANCELED ||
                        it.getInt(5) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                    val range = busy(it.getLong(0), it.getLong(1), it.getInt(2) == 1, zone, first, end)
                    if (range != null) add(range)
                }
            }
        }
        check(enabled(context) && PhoneCalendarAgenda.permitted(context))
        ranges.sortedBy { it.start }.fold(mutableListOf<Busy>()) { merged, next ->
            val previous = merged.lastOrNull()
            if (previous != null && previous.end >= next.start)
                merged[merged.lastIndex] = Busy(previous.start, maxOf(previous.end, next.end))
            else merged.add(next)
            merged
        }.toList()
    }

    fun busy(beginMs: Long, endMs: Long, allDay: Boolean, zone: ZoneId, from: LocalDateTime, until: LocalDateTime): Busy? {
        val basis = if (allDay) ZoneOffset.UTC else zone
        val start = Instant.ofEpochMilli(beginMs).atZone(basis).toLocalDateTime()
        val end = Instant.ofEpochMilli(endMs).atZone(basis).toLocalDateTime()
        if (endMs <= beginMs || start >= until || end <= from) return null
        // At a fall-back transition, block the repeated hour rather than dropping an inverted wall interval.
        if (end <= start) return Busy(maxOf(from, end.withMinute(0).withSecond(0).withNano(0)), minOf(until, start.plusHours(1)))
        return Busy(maxOf(start, from), minOf(end, until))
    }
}
