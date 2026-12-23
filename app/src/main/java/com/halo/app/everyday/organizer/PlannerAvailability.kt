package com.halo.app.everyday.organizer

import com.halo.app.ui.planner.v13.Busy
import java.time.*
import kotlinx.coroutines.CancellationException

class SlotUnavailable : IllegalStateException("Refresh availability before booking")

/** Re-read the same calendar scope just before saving. Never downgrade a phone-assisted search. */
internal suspend fun checkPhoneAvailability(time: OrganizerTime, expectedPhone: Boolean,
    read: suspend (LocalDate, Int, ZoneId) -> List<Busy>?) {
    val end = time.end ?: throw SlotUnavailable()
    val zone = ZoneId.of(time.zoneId)
    if (time.allDay || time.followDeviceZone || time.start.toLocalDate() != end.toLocalDate() ||
        time.start.toLocalTime() < LocalTime.of(8, 0) || end.toLocalTime() > LocalTime.of(21, 0) ||
        end <= time.start || listOf(time.start, end).any { zone.rules.getValidOffsets(it).size != 1 })
        throw SlotUnavailable()
    val busy = try {
        read(time.start.toLocalDate(), 1, zone)
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (_: Exception) { throw SlotUnavailable() }
    if (expectedPhone != (busy != null) || busy.orEmpty().any {
            it.start < end.plusMinutes(15) && it.end > time.start.minusMinutes(15)
        }) throw SlotUnavailable()
}

/** Called within the Room write transaction. Competing approvals cannot both claim the same gap. */
internal suspend fun OrganizerRepository.checkPlannerAvailability(row: OrganizerRecord, now: Instant, deviceZone: ZoneId) {
    val time = row.time ?: throw SlotUnavailable()
    if (row.kind != OrganizerKind.EVENT || row.repeat != null || row.studyExam != null ||
        row.status != OrganizerStatus.ACTIVE || time.instant(deviceZone) <= now) throw SlotUnavailable()
    val from = time.instant(deviceZone).minusSeconds(900)
    val until = time.endInstant(deviceZone)?.plusSeconds(900) ?: throw SlotUnavailable()
    for (record in records()) {
        if (record.kind != OrganizerKind.EVENT || record.status != OrganizerStatus.ACTIVE || record.deletedAt != null) continue
        if (OrganizerRecurrence.between(record, overrides(record.id), from, until, deviceZone)
                .any { !it.completed && it.start < until && (it.end ?: it.start) > from }) throw SlotUnavailable()
    }
}
