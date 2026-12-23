package com.halo.runtime.cognition.native

import com.halo.cognition.language.*
import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.runtime.cognition.tools.CapabilityId
import com.halo.sdk.runtime.Source
import java.time.*
import org.junit.Assert.*
import org.junit.Test

class PlannerCommandRouteTest {
    private val clock = Clock.fixed(Instant.parse("2026-03-27T18:00:00Z"), ZoneId.of("Europe/Riga"))
    private fun record(text: String, intent: Intent) =
        plannerCreate(Interpretation(text, intent = intent, source = Source.MICROPHONE, confidence = 1f), clock)?.get("record") as? Map<*, *>

    @Test fun alarmFreezesNextEligibleDayAndRejectsAnExpiredExplicitDay() {
        val row = requireNotNull(record("set an alarm for 7 am on weekdays", SetAlarmIntent))
        assertEquals("ALARM", row["kind"])
        assertEquals("2026-03-30T07:00", (row["time"] as Map<*, *>)["start"])
        assertEquals("+03:00", (row["time"] as Map<*, *>)["startOffset"])
        assertEquals("WEEKLY", (row["repeat"] as Map<*, *>)["frequency"])
        assertNull(record("set an alarm for today at 7 am", SetAlarmIntent))
        val gap = Clock.fixed(Instant.parse("2026-03-28T15:00:00Z"), clock.zone)
        assertNull(plannerCreate(Interpretation("set an alarm for tomorrow at 03:30", intent = SetAlarmIntent), gap))
    }

    @Test fun addTaskAndTimedMeetingPreserveTitleAndDuration() {
        val text = "Schedule Team review tomorrow at 14:00 for 30 minutes"
        val meeting = requireNotNull(record(text, requireNotNull(NativeCommandParser.match(text).deterministicIntent)))
        assertEquals("Team review", meeting["title"])
        assertEquals("2026-03-28T14:30", (meeting["time"] as Map<*, *>)["end"])
        assertEquals("Buy milk", (NativeCommandParser.parse("Add task Buy milk") as NativePlannerIntent).title)
        assertEquals("COMPLETE", (NativeCommandParser.parse("Заверши задачу Молоко") as NativePlannerIntent).action)
        assertEquals(30, (NativeCommandParser.parse("Find 30 free minutes today") as NativePlannerIntent).minutes)
        assertEquals(5, (NativeCommandParser.parse("Snooze alarm for 5 minutes") as NativePlannerIntent).minutes)
        assertNull(NativeCommandParser.parse("Explain how to pause timer") as? NativePlannerIntent)
        assertNull(NativeCommandParser.parse("add task meeting tomorrow") as? NativePlannerIntent)
    }

    @Test fun glassesReadRejectsUnsupportedDetails() {
        assertEquals(GlassesStatusIntent, NativeCommandParser.parse("Glasses status"))
        assertEquals(GlassesStatusIntent, NativeCommandParser.parse("Проверь очки"))
        val text = glassesStatusText("""{"battery":12,"charging":false,"storageWarning":false,"photos":3,"videos":2,"recordings":0,"music":1,"calls":2,"system":3}""")
        assertTrue(text.contains("3 photos") && text.contains("Music 1") && text.contains("Charge before"))
        assertFalse(glassesStatusText("""{"battery":145,"system":"forged"}""").contains("forged"))
    }

    @Test fun freeTimeAndOrdinalCommands() {
        for (text in listOf("Find half an hour free tomorrow afternoon", "Найди 30 свободных минут завтра днём",
            "Atrodi 30 brīvas minūtes rīt pēcpusdienā", "Znajdź 30 wolnych minut jutro po południu"))
            assertEquals(text, NativePlannerIntent("FREE", minutes = 30, tomorrow = true, window = "AFTERNOON"),
                NativeCommandParser.parse(text))
        for (text in listOf("Book option two for Review", "Запланируй вариант 2 для Review",
            "Rezervē variantu 2 priekš Review", "Zarezerwuj opcję 2 dla Review"))
            assertEquals(NativePlannerIntent("BOOK", "Review", option = 2), NativeCommandParser.parse(text))
        assertEquals(7, (NativeCommandParser.parse("Find one free hour") as NativePlannerIntent).days)
        assertNull(NativeCommandParser.parse("Explain how to book option 2 for lunch") as? NativePlannerIntent)
        val args = mapOf("freeMinutes" to 30, "freeDays" to 1, "zoneId" to "UTC", "timeWindow" to "EVENING")
        val data = """{"firstDate":"2027-01-03","zoneId":"UTC","phoneBusyChecked":false,"timeWindow":"EVENING","availableSlots":[{"start":"2027-01-03T17:00","end":"2027-01-03T17:30"}]}"""
        assertEquals(1, availableTimes(args, data)?.slots?.size)
        assertNull(availableTimes(args, data.replace("17:30", "17:31")))
        assertNull(availableTimes(args, data.replace("T17:", "T16:")))
        assertNull(availableTimes(args, data.replaceFirst("01-03", "01-02")))
    }

    @Test fun timerTruthRequiresMatchingDurationAndDelivery() {
        val timer = requireNotNull(record("set a timer for five minutes", TimerIntent(300)))
        val request = NativeCapabilityRequest("voice", CapabilityId("workspace.write"), "halo_organizer_create",
            mapOf("record" to timer), "TimerIntent")
        val json = """{"saved":true,"record":{"id":"a","kind":"TIMER","status":"ACTIVE","title":"Timer","timerDurationMs":300000},"deliveryState":"NOTIFICATIONS_BLOCKED"}"""
        val text = plannerResponse(request, NativeActionOutcome.CONFIRMED, json)
        assertTrue(text, text.contains("5 min") && text.contains("Turn on Halo notifications"))
        assertTrue(plannerResponse(request, NativeActionOutcome.CONFIRMED, json.replace("300000", "30000")).contains("verify"))
        assertFalse(plannerResponse(request, NativeActionOutcome.DISPATCHED, json).contains("Saved"))
    }
}
