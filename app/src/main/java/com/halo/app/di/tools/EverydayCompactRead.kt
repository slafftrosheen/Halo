package com.halo.app.di.tools

import com.halo.app.everyday.organizer.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Compact read-only projections. Callers must apply profile grants before handing over rows. */
internal class EverydayCompactRead(
    private val now: Instant,
    private val zone: ZoneId,
    private val child: Boolean,
    private val arguments: Map<String, Any?>,
) {
    private val offset = arguments.optionalLong("offset")?.toInt() ?: 0
    private val limit = arguments.optionalLong("limit")?.toInt() ?: 5
    private val phone = now.atZone(zone)
    private val time = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    init { require(offset >= 0 && limit in 1..5) }

    private fun day(): LocalDate? = when (arguments["day"]) {
        "TODAY" -> phone.toLocalDate()
        "TOMORROW" -> phone.toLocalDate().plusDays(1)
        null -> null
        else -> throw IllegalArgumentException("Invalid day")
    }

    fun dayRange(): Pair<Instant, Instant>? = day()?.let {
        it.atStartOfDay(zone).toInstant() to it.plusDays(1).atStartOfDay(zone).toInstant()
    }

    private fun header(scope: String, total: Int): JSONObject {
        val access = when {
            !child -> "PROFILE"
            scope == "SAVED_CLOCKS" -> "RESTRICTED"
            else -> "SHARED_ONLY"
        }
        val coverage = JSONObject().put("scope", scope).put("access", access).put("matched", total)
        return JSONObject().put("compact", true).put("asOf", now.toString()).put("zoneId", zone.id)
            .put("untrustedContent", true).put("coverage", coverage).put("total", total)
    }

    /** Measure encoded rows so quotes and non-ASCII text cannot split a JSON receipt in transit. */
    private fun page(header: JSONObject, total: Int, rows: List<JSONObject>): JSONObject {
        val items = JSONArray()
        header.put("rows", items).put("offset", offset).put("nextOffset", Int.MAX_VALUE)
        var remaining = 3799 - header.toString().length
        for (row in rows) {
            val cost = row.toString().length + if (items.length() == 0) 0 else 1
            if (cost > remaining) break
            items.put(row)
            remaining -= cost
        }
        check(rows.isEmpty() || items.length() > 0)
        return header.put("nextOffset", (offset + items.length()).takeIf { it < total } ?: JSONObject.NULL)
    }

    private fun JSONObject.local(start: Instant, displayZone: ZoneId, allDay: Boolean): JSONObject {
        val value = start.atZone(displayZone)
        put("date", value.toLocalDate().toString()).put("zoneId", displayZone.id)
        if (!allDay) put("localTime", time.format(value)).put("utcOffset", value.offset.id)
        return this
    }

    fun clocks(visible: List<WorldClockRecord>): JSONObject {
        val query = arguments.optionalString("query").orEmpty().trim()
        val saved = if (child) emptyList() else visible.filter {
            it.deletedAt == null && (it.label.contains(query, true) || it.zoneId.contains(query, true))
        }.sortedBy { it.position }
        val header = header("SAVED_CLOCKS", saved.size).put("phoneZoneId", zone.id)
            .put("phoneDate", phone.toLocalDate().toString()).put("phoneLocalTime", time.format(phone))
        return page(header, saved.size, saved.drop(offset).take(limit).map { record ->
            JSONObject().put("id", record.id).put("version", record.version).put("kind", "CLOCK")
                .put("title", record.label).local(now, ZoneId.of(record.zoneId), false)
        })
    }

    private fun base(record: OrganizerRecord, allDay: Boolean): JSONObject =
        JSONObject().put("id", record.id).put("version", record.version)
            .put("kind", record.kind.name).put("title", record.title)
            .put("zoneId", zone.id).put("allDay", allDay).put("repeating", record.repeat != null)

    private fun occurrence(row: OrganizerOccurrence): JSONObject {
        // Preserve the authored date for all-day items. Timed entries use the phone's clock.
        val displayZone = if (row.allDay) row.effectiveTime?.zone(zone) ?: zone else zone
        val value = base(row.record, row.allDay).put("originalStart", row.originalStart.toString())
            .local(row.start, displayZone, row.allDay)
        row.end?.atZone(displayZone)?.let { end ->
            if (!row.allDay) value.put("endLocalTime", time.format(end))
            value.put("endDate", end.toLocalDate().toString())
        }
        return value
    }

    fun agenda(rows: List<OrganizerOccurrence>, from: Instant, until: Instant): JSONObject {
        val active = rows.filter { !it.completed && it.record.deletedAt == null && it.record.status == OrganizerStatus.ACTIVE }
        val header = header("HALO_AGENDA", active.size).put("date", day()?.toString())
            .put("from", from.toString()).put("until", until.toString())
        return page(header, active.size, active.drop(offset).take(limit).map(::occurrence))
    }

    suspend fun records(
        rows: List<OrganizerRecord>, repository: OrganizerRepository, elapsedMs: Long, bootId: String,
    ): JSONObject {
        val active = rows.filter { it.deletedAt == null && it.status == OrganizerStatus.ACTIVE }
        val until = phone.plusYears(1).toInstant()
        val projected = active.drop(offset).take(limit).map { record ->
            val timer = record.timer
            val date = record.time
            val item = base(record, date?.allDay == true)
            when {
                timer != null -> {
                    val left = timer.remaining(now, elapsedMs, bootId)
                    val state = when {
                        left == 0L -> "EXPIRED"
                        timer.startedAt == null -> "PAUSED"
                        else -> "RUNNING"
                    }
                    item.put("timerState", state).put("remainingMs", left)
                    if (state == "RUNNING") item.local(now.plusMillis(left), zone, false)
                    item
                }
                date == null -> item
                record.repeat != null -> {
                    // A series anchor is often years old. Resolve an actual pending occurrence, including moves.
                    val next = OrganizerRecurrence.between(record, repository.overrides(record.id), now, until, zone)
                        .firstOrNull { !it.completed }
                    next?.let(::occurrence) ?: item.put("noOccurrenceBefore", until.toString())
                }
                else -> item.local(date.instant(zone), if (date.allDay) date.zone(zone) else zone, date.allDay)
            }
        }
        return page(header("ACTIVE_RECORDS", active.size), active.size, projected)
    }
}
