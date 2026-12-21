package com.halo.runtime.cognition.native

import com.halo.cognition.language.ReminderCommand
import com.halo.cognition.language.ReminderIntent
import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.runtime.cognition.tools.CapabilityId
import org.junit.Assert.*
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId

class ReminderCommandRouteTest {
    private val zone = ZoneId.of("Europe/Riga")
    private val morning = Clock.fixed(Instant.parse("2026-11-03T05:30:00Z"), zone)
    private val example = "remind me to call Mother ,tomorrow at 10 am..."
    private fun interpretation(text: String = example) = Interpretation(transcript = text,
        intent = ReminderIntent, entities = listOf(requireNotNull(ReminderCommand.parse(text))), confidence = .99f)
    private fun request() = NativeCapabilityRequest("r1", CapabilityId("workspace.write"),
        "halo_organizer_create", requireNotNull(reminderArguments(interpretation(), morning)), "ReminderIntent")
    private val receipt = """{"saved":true,"deliveryConfirmed":false,"deliveryState":"EXACT",
        "record":{"id":"r-id","version":1,"kind":"REMINDER","status":"ACTIVE","title":"call Mother",
        "start":"2026-11-04T10:00","zoneId":"Europe/Riga","startOffset":"+02:00"}}"""

    @Test fun tomorrowIsKeptEvenBeforeTodaysTenAndReadBackOnlyAfterApproval() {
        val request = request()
        val record = request.arguments["record"] as Map<*, *>
        assertEquals("REMINDER", record["kind"])
        assertEquals("call Mother", record["title"])
        assertEquals(mapOf("start" to "2026-11-04T10:00", "zoneId" to zone.id, "startOffset" to "+02:00"),
            record["time"])
        val review = reminderResponse(request, NativeActionOutcome.WAITING_FOR_INPUT, "")
        assertTrue(review.contains("approve"))
        assertTrue(review.contains("call Mother"))
        assertTrue(review.contains("10:00"))
        assertFalse(review.contains("Saved"))
        val approved = reminderResponse(request.copy(intent = "NativeResume"), NativeActionOutcome.CONFIRMED, receipt)
        assertTrue(approved.startsWith("Saved “call Mother”"))
        assertTrue(approved.contains("2026"))
        assertTrue(approved.contains("10:00 "))
        assertTrue(approved.contains("Alert scheduled"))
    }

    @Test fun receiptMustBelongToThisActiveReminderAndNoErrorDetailsAreSpoken() {
        val request = request()
        for (invalid in listOf("private error", receipt.replace("true", "false"), receipt.replace("ACTIVE", "DELETED"),
                receipt.replace("10:00", "12:00"), receipt.replace("+02:00", "+03:00"),
                receipt.replace("call Mother", "private error"), receipt.replace("REMINDER", "TASK"))) {
            val reply = reminderResponse(request, NativeActionOutcome.CONFIRMED, invalid)
            assertFalse(reply.contains("Saved"))
            assertFalse(reply.contains("private error"))
        }
        for (outcome in NativeActionOutcome.entries.filterNot { it == NativeActionOutcome.CONFIRMED }) {
            val reply = reminderResponse(request, outcome, "private error")
            assertFalse(reply.contains("Saved"))
            assertFalse(reply.contains("private error"))
        }
    }

    @Test fun savingAndAlertDeliveryAreDifferentOutcomes() {
        for ((state, notice) in mapOf("APPROXIMATE" to "late", "NOTIFICATIONS_BLOCKED" to "notifications",
            "FAILED" to "could not schedule", "PENDING" to "not confirmed")) {
            val reply = reminderResponse(request(), NativeActionOutcome.CONFIRMED, receipt.replace("EXACT", state))
            assertTrue(reply.startsWith("Saved"))
            assertTrue(reply.contains(notice))
            assertFalse(reply.contains("Alert scheduled"))
        }
    }

    @Test fun relativeTimeIsFixedWhileUnresolvedOrExpiredTimesCannotCreateRecords() {
        val relative = reminderArguments(interpretation("remind me to call Mother in 10 minutes"), morning)
        val record = relative?.get("record") as Map<*, *>
        assertEquals("2026-11-03T07:40", (record["time"] as Map<*, *>)["start"])
        for (suffix in listOf("", " at seven", " today at 7 am", " in 0 minutes", " tomorrow at 25:00")) {
            assertNull(reminderArguments(interpretation("remind me to call Mother$suffix"), morning))
        }
        assertNull(reminderArguments(interpretation().copy(metadata = mapOf("clarificationOnly" to "true")), morning))
        val beforeGap = Clock.fixed(Instant.parse("2026-03-28T07:00:00Z"), zone)
        assertNull(reminderArguments(interpretation("remind me to call Mother tomorrow at 03:30"), beforeGap))
    }
}
