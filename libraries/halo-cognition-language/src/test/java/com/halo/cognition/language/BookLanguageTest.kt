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

    @Test fun exactCalculationInputsHaveOneShapeAcrossLanguages() {
        for (request in listOf("split 82.40 euros between 3 people with 10 percent tip",
            "Раздели 82.40 евро на 3 человек с 10 процентов чаевых", "Sadali 82.40 eiro uz 3 ar 10%",
            "Podziel 82.40 EUR na 3 osoby z 10%")) {
            assertEquals(request,HaloRequest.SCENARIO,HaloRequests.match(request))
            assertEquals(listOf("82.40","EUR","3","10"),ScenarioRequest.parse(request)?.arguments?.values?.toList())
        }
        assertEquals("36",ScenarioRequest.parse("estimate a loan of 9500 EUR at 4.5% for 3 years with 25 extra")?.arguments?.get("months"))
        assertEquals("true",ScenarioRequest.parse("Days between 2028-02-27 and 2028-03-01 inclusive")?.arguments?.get("includeEnd"))
        for (request in listOf("split a bill", "split 10 between us", "loan 2000 EUR", "split 20 EUR by 4 and pay", "days between my meetings"))
            assertNull(request,ScenarioRequest.parse(request))
    }

    @Test fun reviewedEditorRequestsRouteByActionWithoutAuthorizingExecution() {
        for ((request, target) in listOf(
            "compare notes itinerary and actual" to HaloRequest.NOTE_EDIT,
            "сравни заметки вылет и прилёт" to HaloRequest.NOTE_EDIT,
            "salīdzini piezīmi marts ar aprīli" to HaloRequest.NOTE_EDIT,
            "porównaj notatki początek i koniec" to HaloRequest.NOTE_EDIT,
            "замени юг на север в заметке маршрут" to HaloRequest.NOTE_EDIT,
            "eksportē piezīmi Siena kā epub" to HaloRequest.NOTE_EXPORT,
            "align cards on my canvas" to HaloRequest.CANVAS_EDIT,
            "bring the selected cards to the front on my canvas" to HaloRequest.CANVAS_EDIT,
            "send the selected card backwards one layer on my canvas" to HaloRequest.CANVAS_EDIT,
            "перемести карточку на задний план на холсте" to HaloRequest.CANVAS_EDIT,
            "pārvieto kartīti priekšplānā uz tāfeles" to HaloRequest.CANVAS_EDIT,
            "przesuń kartę o jedną warstwę w górę na tablicy" to HaloRequest.CANVAS_EDIT,
            "pokaż trend w arkuszu zakupy" to HaloRequest.SHEET_ANALYSIS,
            "раздели столбец A в таблице Поставки" to HaloRequest.SHEET_EDIT,
            "review project drafts" to HaloRequest.PROJECT_REVIEW,
            "adjust curves in Studio" to HaloRequest.STUDIO_EDIT,
            "parādi fokusa vēsturi" to HaloRequest.FOCUS_LOG,
            "prepare a step-free route" to HaloRequest.MAP_ACCESS,
            "show duration of my video Lake" to HaloRequest.VIDEO_INFO,
            "mute video Lake" to HaloRequest.VIDEO_CUT,
            "show the trim range of my recording" to HaloRequest.RECORD_WINDOW,
            "preview the last ten seconds of this recording" to HaloRequest.RECORD_TRIM,
            "обрежь запись с 4 до 6 секунд" to HaloRequest.RECORD_TRIM,
            "parādi ieraksta ilgumu" to HaloRequest.RECORD_WINDOW,
            "przytnij nagranie od 1 do 8 sekund" to HaloRequest.RECORD_TRIM,
            "copy pages 3 and 1 from PDF Walks" to HaloRequest.PDF_PAGE_COPY,
            "скопируй страницы 3 и 1 из PDF Маршрут" to HaloRequest.PDF_PAGE_COPY,
            "saglabā 2 lapas no pdf Karte" to HaloRequest.PDF_PAGE_COPY,
            "zapisz strony 2 i 3 z PDF Mapa" to HaloRequest.PDF_PAGE_COPY,
            "space 4 marks on a shelf" to HaloRequest.GEOMETRY,
        )) assertEquals(request, target, HaloRequests.match(request))
    }

    @Test fun explicitStudyAndDisplayRequestsOnly() {
        for ((request,kind) in listOf(
            "элемент 26" to ScenarioKind.ELEMENT, "szanse 7 na 2d6" to ScenarioKind.DICE,
            "gadadiena 2024-02-29 uz 2027-01-01" to ScenarioKind.MILESTONE,
            "screen color warm" to ScenarioKind.DISPLAY, "600 слов по 120 слов в минуту" to ScenarioKind.PACE)) {
            assertEquals(request,kind,ScenarioRequest.parse(request)?.kind)
            assertEquals(request,HaloRequest.SCENARIO,HaloRequests.match(request))
        }
        for (request in listOf("Open the periodic table", "Never show screen color red",
            "Odds of 7 with 2d6 then share", "Read my private script", "Anniversary from calendar")) {
            assertNull(request,ScenarioRequest.parse(request))
        }
    }
}
