package com.halo.app.ui.everyday

import com.halo.app.everyday.organizer.*
import com.halo.runtime.cognition.native.plannerDictation
import java.time.*
import java.util.UUID

/** Dictation uses the same fixed start, zone, repeat rule and duration as chat. A timer starts on Save. */
internal fun plannerVoiceDraft(text: String, clock: Clock = Clock.systemDefaultZone()): OrganizerDraft? {
    val record = plannerDictation(text, clock) ?: return null
    val kind = OrganizerKind.valueOf(record["kind"] as String)
    val time = (record["time"] as? Map<*, *>)?.let {
        OrganizerTime(LocalDateTime.parse(it["start"] as String), (it["end"] as? String)?.let(LocalDateTime::parse),
            it["zoneId"] as String, startOffset = ZoneOffset.of(it["startOffset"] as String),
            endOffset = (it["endOffset"] as? String)?.let(ZoneOffset::of))
    }
    val repeat = (record["repeat"] as? Map<*, *>)?.let {
        RepeatRule(RepeatFrequency.valueOf(it["frequency"] as String), weekdays =
            (it["weekdays"] as? List<*>)?.map { name -> DayOfWeek.valueOf(name as String) }?.toSet().orEmpty())
    }
    val timer = (record["timerDurationMs"] as? Number)?.toLong()?.let { TimerState(it, it) }
    return OrganizerDraft(OrganizerRecord(UUID.randomUUID().toString(), kind, record["title"] as String, time = time,
        repeat = repeat, timer = timer, createdAt = clock.instant()), creating = true)
}
