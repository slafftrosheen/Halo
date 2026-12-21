package com.halo.runtime.cognition.native

import com.halo.cognition.language.ReminderEntity
import com.halo.cognition.language.ReminderIntent
import com.halo.cognition.language.ReminderTemporalValidation
import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer
import com.halo.runtime.cognition.blackboard.Interpretation
import java.time.Clock
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private val relativeReminder = Regex("""in (\d+) (minutes?|hours?)""")
private val wallReminder = Regex("""(?:(today|tomorrow) )?at (\d{2}:\d{2})""")

/** Freeze the user's time and zone before approval. A resumed invocation uses these exact arguments. */
internal fun reminderArguments(
    interpretation: Interpretation,
    clock: Clock = Clock.systemDefaultZone(),
): Map<String, Any>? {
    if (interpretation.intent != ReminderIntent || interpretation.metadata["clarificationOnly"] == "true") return null
    val reminder = interpretation.entities.filterIsInstance<ReminderEntity>().singleOrNull() ?: return null
    val message = reminder.message.trim().takeIf { it.length in 1..16_000 && it.none(Char::isISOControl) } ?: return null
    val now = Instant.ofEpochMilli(clock.millis()).atZone(clock.zone)
    val expression = ReminderTemporalValidation.canonical(reminder.temporalExpression ?: return null, now.toLocalTime())
        ?: return null
    val relative = relativeReminder.matchEntire(expression)
    val at = if (relative != null) {
        val amount = relative.groupValues[1].toLong()
        if (relative.groupValues[2].startsWith("hour")) now.plusHours(amount) else now.plusMinutes(amount)
    } else {
        val match = wallReminder.matchEntire(expression) ?: return null
        val day = match.groupValues[1]
        val time = LocalTime.parse(match.groupValues[2])
        val tomorrow = day == "tomorrow" || (day.isEmpty() && !time.isAfter(now.toLocalTime()))
        val date = if (tomorrow) now.toLocalDate().plusDays(1) else now.toLocalDate()
        val local = date.atTime(time)
        // A nonexistent wall-clock time at the spring transition must not silently shift an hour.
        if (clock.zone.rules.getValidOffsets(local).isEmpty()) return null
        local.atZone(clock.zone)
    }
    if (!at.isAfter(now) || at.year !in 1970..2199) return null
    val title = message.take(200).trimEnd { it.isHighSurrogate() || it.isWhitespace() }
    val record = buildMap<String, Any> {
        put("kind", "REMINDER")
        put("title", title)
        if (title != message) put("details", message)
        put("time", mapOf("start" to at.toLocalDateTime().toString(), "zoneId" to clock.zone.id,
            "startOffset" to at.offset.toString()))
    }
    return mapOf("record" to record)
}

internal fun reminderLabel(record: Map<*, *>?): String? {
    val time = record?.get("time") as? Map<*, *>
    val title = record?.get("title") as? String
    val date = time?.let {
        runCatching {
            val at = ZonedDateTime.ofStrict(LocalDateTime.parse(it["start"] as String),
                ZoneOffset.of(it["startOffset"] as String), ZoneId.of(it["zoneId"] as String))
            val pattern = if (at.second == 0) "d MMM yyyy 'at' HH:mm z" else "d MMM yyyy 'at' HH:mm:ss z"
            at.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
        }.getOrNull()
    }
    return if (title != null && date != null && title.length in 1..200 && title.none(Char::isISOControl))
        "“$title” for $date" else null
}

/** A committed record and a scheduled alert are separate facts. Never repeat an untrusted tool error. */
internal fun reminderResponse(request: NativeCapabilityRequest, outcome: NativeActionOutcome, details: String): String {
    val record = request.arguments["record"] as? Map<*, *>
    val time = record?.get("time") as? Map<*, *>
    val title = record?.get("title") as? String
    val label = reminderLabel(record)
    val unverified = "I couldn’t verify this reminder. Check Planner before trying again."
    return when (outcome) {
        NativeActionOutcome.WAITING_FOR_INPUT -> if (label != null) "Review and approve $label in Halo."
            else "Review and approve the reminder in Halo."
        NativeActionOutcome.WAITING_FOR_CAPABILITY -> "Check Organizer access in Halo to save this reminder."
        NativeActionOutcome.WAITING_FOR_RESOURCE -> "Organizer is busy. Check the pending reminder in Halo."
        NativeActionOutcome.CANCELLED -> "Reminder request cancelled."
        NativeActionOutcome.REJECTED -> "The reminder was not approved. Check Organizer access and the time."
        NativeActionOutcome.UNKNOWN, NativeActionOutcome.DISPATCHED, NativeActionOutcome.FAILED -> unverified
        NativeActionOutcome.CONFIRMED -> {
            val receipt = runCatching { ToolArgumentCanonicalizer.parseToArgumentsMap(details) }.getOrNull()
                ?: return unverified
            val actual = receipt["record"] as? Map<*, *> ?: return unverified
            if (label == null || time == null || receipt["saved"] != true || actual["kind"] != "REMINDER" ||
                actual["status"] != "ACTIVE" || (actual["id"] as? String).isNullOrBlank() ||
                actual["title"] != title || actual["start"] != time["start"] || actual["zoneId"] != time["zoneId"] ||
                actual["startOffset"] != time["startOffset"]) {
                return unverified
            }
            val saved = "Saved $label."
            when (receipt["deliveryState"]) {
                "EXACT" -> "$saved Alert scheduled."
                "APPROXIMATE" -> "$saved Android may deliver the alert a little late."
                "NOTIFICATIONS_BLOCKED" -> "$saved Turn on Halo notifications in Android to receive the alert."
                "FAILED" -> "$saved Android could not schedule the alert. Check Planner."
                else -> "$saved Alert scheduling is not confirmed yet."
            }
        }
    }
}
