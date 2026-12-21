package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class SavedSearchContinuationTest {
    @Test fun allDestinationsUseTheirOwnOperationWithoutACopiedQuery() {
        for (area in SavedSearchArea.entries) for (language in listOf("en", "lv", "pl", "ru")) {
            val command = area.sameTopicDraft(language)
            val read = requireNotNull(HaloToolLanguage.localRead(command)) { command }
            assertEquals(command, area.request, HaloRequests.match(command))
            assertEquals(command, area, read.sameTopic)
            assertEquals(command, area.origin, read.origin)
            assertEquals(command, "", read.topic)
            assertEquals(command, area == SavedSearchArea.RELATED, read.related)
            assertEquals(command, read, HaloToolLanguage.continuation(command))
        }
    }

    @Test fun explicitReferencesAreDistinctFromLiteralTerms() {
        val references = mapOf("Find that in my notes too" to SavedSearchArea.NOTES,
            "Search for that in my saved places" to SavedSearchArea.PLACES,
            "Look for it in Studio projects" to SavedSearchArea.STUDIO,
            "Also check the same topic in my headlines" to SavedSearchArea.NEWS,
            "Look up that topic in related notes" to SavedSearchArea.RELATED)
        for ((request, scope) in references) assertEquals(request, scope, HaloToolLanguage.localRead(request)?.sameTopic)
        val literal = requireNotNull(HaloToolLanguage.localRead("Find “that” in Notes"))
        assertNull(literal.sameTopic)
        assertEquals("that", literal.topic)
        for (request in listOf("Find that in my notes and send the results", "Find that in my web history",
            "Find it in notes\n", "How do I search for that in my notes?", "Don't search the same topic in Memory",
            "Search the same topic in Notes then delete", "Answer from your model: find that in my notes"))
            assertNull(request, HaloToolLanguage.continuation(request))
    }

    @Test fun conversionsReferToExactlyOneQuantityInACompatibleDimension() {
        for (command in listOf("Convert that to feet", "What is that in feet?", "Переведи это в футы",
            "Pārvērt to uz ft", "Przelicz to na ft"))
            assertEquals(command, ConversionReference(PriorQuantity.CONVERSION, "FT"),
                HaloToolLanguage.localRead(command)?.conversion)
        for (command in listOf("Convert the area to square feet", "Переведи площадь в квадратные футы",
            "Pārvērt platību uz kvadrātpēdām", "Przelicz pole na stopy kwadratowe"))
            assertEquals(command, ConversionReference(PriorQuantity.ROOM_AREA, "FT2"),
                HaloToolLanguage.localRead(command)?.conversion)
        assertEquals(ConversionReference(PriorQuantity.ROOM_PERIMETER, "CM"),
            HaloToolLanguage.localRead("Show the perimeter in cm")?.conversion)
        for (request in listOf("Convert that to gallons", "Convert the area to feet",
            "Convert it to feet and launch", "Convert the perimeter to ft²", "Convert that to EUR",
            "Convert the perimeter to feet then save it", "Convert the area to square feet\n"))
            assertNull(request, HaloToolLanguage.continuation(request))
        assertTrue(HaloInstrumentLanguage.compatibleUnits("US_GAL", "L"))
        assertFalse(HaloInstrumentLanguage.compatibleUnits("M", "M2"))
        assertFalse(HaloInstrumentLanguage.compatibleUnits("BAD", "BAD"))
    }
}
