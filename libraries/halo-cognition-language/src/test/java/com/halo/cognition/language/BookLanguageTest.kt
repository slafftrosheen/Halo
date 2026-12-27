package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class BookLanguageTest {
    @Test fun directLocalReads() {
        for ((request, kind) in listOf(
            "show my habits" to "HABIT", "покажи вещи" to "ITEM",
            "pokaż wydatki" to "EXPENSE", "parādi ieradumus" to "HABIT"
        )) {
            assertEquals(request, HaloRequest.BOOK, HaloRequests.match(request))
            assertEquals(request, kind, HaloToolLanguage.localRead(request)?.recordKind)
        }
        assertNull(HaloToolLanguage.localRead("show my expenses and export them"))
    }

    @Test fun existingPaperAndMonthlyRecords() {
        for (query in listOf("check this scan for personal details", "find sensitive lines in this document",
            "найди личные данные в документе", "atrodi personas datus dokumentā", "znajdź dane osobowe w dokumencie")) {
            assertEquals(query,HaloRequest.SCAN_PRIVACY,HaloRequests.match(query))
        }
        for (query in listOf("set my monthly budget to 100 EUR","rename my habit Read to Study",
            "correct the expense lunch","remove my spending limit for EUR","установи бюджет 90 евро")) {
            assertEquals(query,HaloRequest.BOOK_EDIT,HaloRequests.match(query))
        }
        assertEquals(HaloRequest.BOOK,HaloRequests.match("show my spending trend in EUR"))
        assertEquals("EXPENSE",HaloToolLanguage.localRead("show my budget")?.recordKind)
    }

    @Test fun writesAndInspectionsAreDistinctFromReads() {
        for (request in listOf("add a daily habit walk", "record an expense lunch",
            "check in for my habit run", "move my item keys to desk", "запиши покупку кофе")) {
            assertEquals(request, HaloRequest.BOOK_EDIT, HaloRequests.match(request))
            assertNull(HaloToolLanguage.localRead(request))
        }
        assertEquals(HaloRequest.PROJECT_LOOKUP, HaloRequests.match("find toast in my open project"))
        assertEquals(HaloRequest.EXCERPT_REVIEW, HaloRequests.match("review this receipt"))
        assertEquals(HaloRequest.PICK_LINE, HaloRequests.match("pick one from tea or coffee"))
        assertEquals(HaloRequest.PROJECT_COMPARE, HaloRequests.match("compare a with b in the project"))
    }

    @Test fun excerptOperationsRouteFromTextAndFinalSpeech() {
        for ((request,route) in listOf(
            "check color contrast between black and white" to HaloRequest.COLOR_PAIR,
            "inspect this CSV" to HaloRequest.CSV_PREVIEW,
            "проверь json" to HaloRequest.JSON_PREVIEW,
            "sprawdź napisy" to HaloRequest.CUE_PREVIEW,
            "remove duplicate lines from this list" to HaloRequest.TEXT_PASS,
            "saskaiti vārdus šajā tekstā" to HaloRequest.TEXT_PASS
        )) assertEquals(request,route,HaloRequests.match(request))
        assertNotEquals(HaloRequest.JSON_PREVIEW,HaloRequests.match("explain how json works"))
    }
}
