package com.halo.runtime.cognition.native

import com.halo.cognition.language.*
import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer
import com.halo.runtime.cognition.blackboard.Interpretation
import java.time.*
import java.time.format.DateTimeFormatter

/** Parse a Planner dictation for manual review. This never saves or resolves an existing record. */
fun plannerDictation(text: String, clock: Clock = Clock.systemDefaultZone()): Map<*, *>? {
    val intent = if (AlarmCommand.parse(text) != null) SetAlarmIntent else NativeCommandParser.parse(text) ?: return null
    if (intent != SetAlarmIntent && intent !is TimerIntent && intent !is NativePlannerIntent) return null
    return plannerCreate(Interpretation(text, intent = intent), clock)?.get("record") as? Map<*, *>
}

internal fun plannerCreate(interpretation: Interpretation, clock: Clock = Clock.systemDefaultZone()): Map<String, Any>? {
    if (interpretation.metadata["clarificationOnly"] == "true") return null
    val now = ZonedDateTime.now(clock)
    fun at(date: LocalDate, time: LocalTime): ZonedDateTime? {
        val local = date.atTime(time)
        val offset = clock.zone.rules.getValidOffsets(local).firstOrNull() ?: return null
        return ZonedDateTime.ofStrict(local, offset, clock.zone).takeIf { it > now }
    }
    fun fields(start: ZonedDateTime) = mapOf("start" to start.toLocalDateTime().toString(),
        "zoneId" to clock.zone.id, "startOffset" to start.offset.toString())
    val record = when (val intent = interpretation.intent) {
        SetAlarmIntent -> {
            val command = AlarmCommand.parse(interpretation.transcript) ?: return null
            val resolved = interpretation.entities.filterIsInstance<TimeEntity>().singleOrNull()?.value as? TemporalValue.TimeOfDay
            val expression = command.arguments(resolved)?.get("timeExpression") as? String ?: return null
            val time = LocalTime.parse(expression.substringAfter(" at "))
            val nextDay = expression.startsWith("tomorrow") || !expression.contains(" at ") && time <= now.toLocalTime()
            val days = command.repeatDays.map { DayOfWeek.of(if (it == 1) 7 else it - 1) }.sorted()
            var date = now.toLocalDate().plusDays(if (nextDay) 1L else 0L)
            while (days.isNotEmpty() && date.dayOfWeek !in days) date = date.plusDays(1)
            buildMap<String, Any> {
                put("kind", "ALARM")
                put("title", "Alarm")
                put("time", fields(at(date, time) ?: return null))
                if (days.size == 7) put("repeat", mapOf("frequency" to "DAILY"))
                else if (days.isNotEmpty()) put("repeat", mapOf("frequency" to "WEEKLY", "weekdays" to days.map { it.name }))
            }
        }
        is TimerIntent -> {
            if (intent.seconds !in 1..86400) return null
            mapOf("kind" to "TIMER", "title" to "Timer", "timerDurationMs" to intent.seconds * 1000L)
        }
        is NativePlannerIntent -> {
            val title = intent.title?.takeIf { it.isNotBlank() && it.length <= 200 && it.none(Char::isISOControl) } ?: return null
            when (intent.action) {
                "TASK" -> mapOf("kind" to "TASK", "title" to title)
                "EVENT" -> {
                    val date = now.toLocalDate().plusDays(if (intent.tomorrow) 1L else 0L)
                    val start = at(date, intent.time ?: return null) ?: return null
                    val end = start.plusMinutes(intent.minutes?.takeIf { it in 1..720 }?.toLong() ?: return null)
                    if (end.toLocalDateTime() <= start.toLocalDateTime()) return null
                    mapOf("kind" to "EVENT", "title" to title, "time" to fields(start) +
                        mapOf("end" to end.toLocalDateTime().toString(), "endOffset" to end.offset.toString()))
                }
                else -> return null
            }
        }
        else -> return null
    }
    return mapOf("record" to record)
}

internal fun plannerChange(intent: Intent): NativePlannerIntent? = when (intent) {
    is NativePlannerIntent -> intent.takeIf { it.action in setOf("COMPLETE", "REOPEN", "STOP", "PAUSE", "RESUME", "SNOOZE", "DISMISS") }
    is NativeClockIntent -> when (intent.action) {
        "snooze_alarm" -> NativePlannerIntent("SNOOZE", minutes = 10)
        "dismiss_expired_timers" -> NativePlannerIntent("DISMISS_TIMER")
        else -> null
    }
    else -> null
}

internal fun plannerLabel(record: Map<*, *>): String? {
    val title = (record["title"] as? String)?.takeIf { it.length in 1..200 && it.none(Char::isISOControl) } ?: return null
    val time = record["time"] as? Map<*, *>
    return when (record["kind"]) {
        "TASK" -> if (time == null) "Task · $title" else reminderLabel(record)
        "TIMER" -> {
            val ms = (record["timerDurationMs"] as? Number)?.toLong() ?: return null
            "$title · " + if (ms % 60000L == 0L) "${ms / 60000} min" else "${ms / 1000} s"
        }
        "EVENT" -> (reminderLabel(record) ?: return null) + " → " + time?.get("end").toString().replace('T', ' ')
        "ALARM" -> {
            val repeat = record["repeat"] as? Map<*, *>
            val days = repeat?.get("weekdays") as? List<*>
            (reminderLabel(record) ?: return null) + when {
                days != null -> " · " + days.joinToString { it.toString().take(3) }
                repeat != null -> " · " + repeat["frequency"]
                else -> ""
            }
        }
        else -> null
    }
}

internal fun plannerResponse(request: NativeCapabilityRequest, outcome: NativeActionOutcome, details: String): String {
    val args = request.arguments
    val proposed = args["record"] as? Map<*, *>
    if (proposed?.get("kind") == "REMINDER") return reminderResponse(request, outcome, details)
    val unknown = if ("recheckPhone" in args) "I couldn’t confirm this booking. Check Planner and refresh available times."
        else "I couldn’t verify the change. Check Halo Planner before trying again."
    val label = proposed?.let(::plannerLabel) ?: "${args["action"]} · ${args["expectedTitle"]}"
    when (outcome) {
        NativeActionOutcome.WAITING_FOR_INPUT -> return "Review in Halo Planner · $label"
        NativeActionOutcome.REJECTED -> return if ("recheckPhone" in args) unknown else "Planner change was not approved."
        NativeActionOutcome.CANCELLED -> return "Planner change was not approved."
        NativeActionOutcome.CONFIRMED -> Unit
        else -> return unknown
    }
    val result = runCatching { ToolArgumentCanonicalizer.parseToArgumentsMap(details) }.getOrNull() ?: return unknown
    if (args["action"] == "DISMISS") return if (result["dismissed"] == true &&
        result["occurrenceKey"] == args["occurrenceKey"]) "Halo alert dismissed." else unknown
    val actual = result["record"] as? Map<*, *> ?: return unknown
    if (result["saved"] != true || (actual["id"] as? String).isNullOrBlank()) return unknown
    if (proposed == null) {
        if (actual["id"] != args["id"] || actual["title"] != args["expectedTitle"] ||
            ((actual["version"] as? Number)?.toLong() ?: return unknown) <= ((args["version"] as? Number)?.toLong() ?: return unknown))
            return unknown
        return when (args["action"]) {
            "STOP", "COMPLETE" -> if (actual["status"] == "COMPLETED") "Finished · ${actual["title"]}" else unknown
            "REOPEN" -> if (actual["status"] == "ACTIVE") "Reopened · ${actual["title"]}" else unknown
            "PAUSE" -> if (actual["timerRunning"] == false) "Timer paused." else unknown
            "RESUME" -> if (actual["timerRunning"] == true) "Timer resumed." else unknown
            "SNOOZE" -> if (result["snoozed"] == args["occurrenceKey"]) "Snoozed for ${args["minutes"]} min." else unknown
            else -> unknown
        }
    }
    val time = proposed["time"] as? Map<*, *>
    val repeat = proposed["repeat"] as? Map<*, *>
    if (actual["status"] != "ACTIVE" || actual["kind"] != proposed["kind"] || actual["title"] != proposed["title"] ||
        listOf("start","zoneId","startOffset","end","endOffset").any { actual[it] != time?.get(it) } ||
        actual["frequency"] != repeat?.get("frequency") || actual["weekdays"] != repeat?.get("weekdays") ||
        (actual["timerDurationMs"] as? Number)?.toLong() != (proposed["timerDurationMs"] as? Number)?.toLong()) return unknown
    val saved = "Saved in Halo Planner · $label"
    if (actual["kind"] !in setOf("ALARM", "TIMER")) return saved
    return saved + when (result["deliveryState"]) {
        "EXACT" -> "\nAlert scheduled."
        "APPROXIMATE" -> "\nAndroid may deliver the alert late."
        "NOTIFICATIONS_BLOCKED" -> "\nTurn on Halo notifications to receive alerts."
        "FAILED" -> "\nScheduling failed. Check Planner."
        else -> "\nAlert scheduling isn’t confirmed yet."
    }
}

internal data class AvailableTimes(
    val zone: ZoneId,
    val phone: Boolean,
    val slots: List<Pair<LocalDateTime, LocalDateTime>>,
    val display: String,
)

internal fun availableTimes(args: Map<String, Any?>, details: String): AvailableTimes? {
    val result = runCatching { ToolArgumentCanonicalizer.parseToArgumentsMap(details) }.getOrNull() ?: return null
    if (result["zoneId"] != args["zoneId"] || result["timeWindow"] != (args["timeWindow"] ?: "ANY")) return null
    val zone = runCatching { ZoneId.of(result["zoneId"] as String) }.getOrNull() ?: return null
    val first = runCatching { LocalDate.parse(result["firstDate"] as String) }.getOrNull() ?: return null
    val phone = result["phoneBusyChecked"] as? Boolean ?: return null
    val days = args["freeDays"].toString().toLongOrNull()?.takeIf { it in 1..7 } ?: return null
    val minutes = args["freeMinutes"].toString().toLongOrNull()?.takeIf { it in 15..240 } ?: return null
    val (from, until) = when (result["timeWindow"]) {
        "ANY" -> 8 to 21
        "MORNING" -> 8 to 12
        "AFTERNOON" -> 12 to 17
        "EVENING" -> 17 to 21
        else -> return null
    }
    val rows = result["availableSlots"] as? List<*> ?: return null
    if (rows.size > 3) return null
    val slots = rows.map {
        val row = it as? Map<*, *> ?: return null
        val start = runCatching { LocalDateTime.parse(row["start"] as String) }.getOrNull() ?: return null
        val end = runCatching { LocalDateTime.parse(row["end"] as String) }.getOrNull() ?: return null
        if (start.toLocalDate().toEpochDay() - first.toEpochDay() !in 0L until days ||
            start.toLocalDate() != end.toLocalDate() || start.hour < from || end.toLocalTime() > LocalTime.of(until, 0) ||
            Duration.between(start, end) != Duration.ofMinutes(minutes) ||
            listOf(start, end).any { it.second != 0 || it.nano != 0 || zone.rules.getValidOffsets(it).size != 1 }) return null
        start to end
    }
    if (slots.zipWithNext().any { (a, b) -> b.first < a.second.plusMinutes(15) }) return null
    val formatter = DateTimeFormatter.ofPattern("EEE d MMM HH:mm")
    val lines = slots.mapIndexed { index, (start, end) ->
        "${index + 1}. ${start.format(formatter)} – ${end.toLocalTime()}"
    }
    val source = if (phone) "Halo + phone calendar" else "Halo only"
    val display = "$source · $zone\n" + lines.joinToString("\n").ifBlank { "No matching time found." }
    return AvailableTimes(zone, phone, slots, display)
}

internal fun availabilityResponse(request: NativeCapabilityRequest, details: String): String =
    availableTimes(request.arguments, details)?.display ?: "I couldn’t verify availability. Check Find time in Planner."
