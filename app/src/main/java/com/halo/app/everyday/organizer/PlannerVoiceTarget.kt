package com.halo.app.everyday.organizer

import com.halo.cognition.language.NativePlannerIntent
import java.time.Instant

/** Resolve once before review. No fuzzy search, recurring task edits, or implicit bulk dismissal. */
internal suspend fun OrganizerUseCases.voiceTarget(command: NativePlannerIntent, now: Instant,
    elapsed: Long, boot: String): Map<String, Any>? {
    val kind = when (command.action) {
        "COMPLETE", "REOPEN" -> OrganizerKind.TASK
        "PAUSE", "RESUME", "STOP", "DISMISS_TIMER" -> OrganizerKind.TIMER
        "SNOOZE", "DISMISS" -> OrganizerKind.ALARM
        else -> return null
    }
    val status = if (command.action == "REOPEN") OrganizerStatus.COMPLETED else OrganizerStatus.ACTIVE
    val matches = repository.records().filter {
        it.kind == kind && it.status == status && it.deletedAt == null && it.title.none(Char::isISOControl) &&
            (command.title == null || it.title.equals(command.title, ignoreCase = true))
    }
    val delivery = command.action in setOf("SNOOZE", "DISMISS", "DISMISS_TIMER")
    val ringing = if (delivery) matches.flatMap { row ->
        repository.receipts(row.id).filter { it.recordVersion == row.version && it.recordId == row.id &&
            it.state in setOf(DeliveryState.FIRED, DeliveryState.DELIVERING) }.map { row to it }
    }.singleOrNull() ?: return null else null
    val row = ringing?.first ?: matches.singleOrNull() ?: return null
    if (kind == OrganizerKind.TASK && (command.title == null || row.repeat != null)) return null
    if (kind == OrganizerKind.TIMER && !delivery) {
        val timer = row.timer ?: return null
        if (timer.remaining(now, elapsed, boot) == 0L ||
            command.action == "PAUSE" && timer.startedAt == null || command.action == "RESUME" && timer.startedAt != null) return null
    }
    return buildMap {
        put("id", row.id)
        put("version", row.version)
        put("expectedTitle", row.title)
        put("action", if (command.action == "DISMISS_TIMER") "DISMISS" else command.action)
        ringing?.let { put("occurrenceKey", it.second.occurrenceKey) }
        if (command.action == "SNOOZE") put("minutes", command.minutes?.takeIf { it in 1..120 } ?: return null)
    }
}
