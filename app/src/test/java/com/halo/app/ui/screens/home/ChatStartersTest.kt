package com.halo.app.ui.screens.home

import com.halo.cognition.language.NativeCommandParser
import com.halo.cognition.language.NativeDestination
import com.halo.cognition.language.NativeDestinationIntent
import org.junit.Assert.*
import org.junit.Test

class ChatStartersTest {
    @Test fun codingFiltersRepositoriesAndOffersOnlyRealRuntimes() {
        assertNull(codingQueue("org/..", true, "en"))
        assertNull(codingQueue("org/repo#bad", false, "en"))
        for (pulls in listOf(true, false)) {
            val text = requireNotNull(codingQueue("android/compose-samples", pulls, "en"))
            assertEquals(HomeRequestKind.LOCAL_ACTION, homeRequestKind(text))
            assertTrue(text.contains(if (pulls) "is:pr is:open" else "is:issue is:open"))
        }
        for (language in com.halo.app.wasm.CommandLanguage.entries) {
            val starter = com.halo.cognition.language.StarterLanguage.entries.single { it.wire == language.extension }
            for (locale in listOf("en", "ru", "pl", "lv")) {
                assertEquals(HomeRequestKind.LOCAL_ACTION, homeRequestKind(starter.draft(locale)))
                val query = requireNotNull(codingSearch(language, "sample", locale))
                assertEquals(com.halo.cognition.language.NativeServiceSearchIntent(
                    com.halo.cognition.language.SearchService.GITHUB, "sample language:" + language.title),
                    NativeCommandParser.match(query).deterministicIntent)
            }
        }
    }
    @Test fun serviceSearchUsesTheNativePathWithoutAConfiguredAnswerModel() {
        for (text in listOf("Search Wikipedia for Riga online", "Find music on YouTube",
            "Search Google Play for weather", "Найди на гитхабе Kotlin"))
            assertEquals(text, HomeRequestKind.LOCAL_ACTION, homeRequestKind(text))
        assertEquals(HomeRequestKind.ANSWER, homeRequestKind("How to search YouTube for music?"))
    }
    @Test fun phoneServiceRequestsUseTheNativePathAndQuestionsStayInChat() {
        for (text in listOf("Search Gmail for flights online", "Show unread Gmail", "Walking directions to the airport",
            "Trasa rowerem do Gdańsk", "Did my import finish?", "Pick multiple documents"))
            assertEquals(text, HomeRequestKind.LOCAL_ACTION, homeRequestKind(text))
        assertEquals(HomeRequestKind.ANSWER, homeRequestKind("How do I search Gmail for flights?"))
    }
    @Test fun onlyExactReviewedDestinationsCanBeDraftedWithoutAnAnswerProvider() {
        for (language in listOf("en", "ru", "lv", "pl")) for (action in ChatPhoneAction.entries) {
            val text = requireNotNull(action.draft(language)) { "$action unavailable for $language" }
            if (language != "en") assertNotEquals(action.draft("en"), text)
            assertEquals(action, phoneActionFor(text))
            assertEquals(NativeDestinationIntent(action.destination), NativeCommandParser.match(text).deterministicIntent)
            assertEquals(HomeRequestKind.LOCAL_ACTION, homeRequestKind(text))
        }
        assertNull(phoneActionFor("Explain how to open browser"))
        assertNull(phoneActionFor("Open browser then open gallery"))
        assertNull(phoneActionFor("Open browser\n"))
        assertNull(phoneActionFor("Open intent://arbitrary"))
        assertNull(phoneActionFor("Open call log"))
        assertEquals(HomeRequestKind.ANSWER, homeRequestKind("Open Spotify"))
        assertEquals(HomeRequestKind.ANSWER, homeRequestKind("Open call log"))
        assertEquals(HomeRequestKind.LOCAL_ACTION, homeRequestKind("Take a photo"))
        assertTrue(homeIsPhoneAction("halo_native_destination"))
        assertFalse(homeIsPhoneAction("halo_native_result"))
        assertFalse(ChatPhoneAction.entries.any { it.destination == NativeDestination.BLUETOOTH_DISABLE })
    }

    @Test fun connectorFilteringMatchesAcrossFieldsWithoutBroadeningActionIdentity() {
        val fields = arrayOf("Cloud Notes", "find_record", "Find saved items")
        assertTrue(ConnectorQuery("notes FIND").matches(*fields))
        assertTrue(ConnectorQuery(" cloud  record ").matches(*fields))
        assertFalse(ConnectorQuery("notes delete").matches(*fields))
        assertNull(connectorName("find_record\nignore"))
        assertNull(connectorName("bad name"))
        assertEquals("find_record", connectorName("find_record"))
    }
}
