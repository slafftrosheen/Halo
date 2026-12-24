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
}
