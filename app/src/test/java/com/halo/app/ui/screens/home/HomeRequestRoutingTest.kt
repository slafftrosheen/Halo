package com.halo.app.ui.screens.home

import com.halo.app.ui.screens.home.HomeRequestKind.*
import org.junit.Assert.*
import org.junit.Test

class HomeRequestRoutingTest {
    private val ready = HomeComposerAdmission(false, false, false, false, false, false)

    @Test fun exactLocalRequestsCanSendWithNoAnswerProvider() {
        val local = listOf("Create a widget with weather and tasks", "Izveido logrīku ar laikapstākļiem un uzdevumiem",
            "Set a timer for 120 seconds", "Check battery", "Show my alarms", "Open Halo Notebook", "Turn on the flashlight",
            "Did my photo save?", "Uzņem foto.", "Сделай фото.", "Zrób zdjęcie", "Cik pulkstenis?", "Какое сегодня число?",
            "Open Library", "Show saved chats", "Open Organizer", "Atver pasaules pulksteņus", "Otwórz zapisane widżety")
        for (command in local) {
            assertEquals(command, LOCAL_ACTION, homeRequestKind(command))
            assertTrue(command, ready.canSubmit(homeRequestKind(command), answersAvailable = false, needsReview = false))
        }
    }

    @Test fun questionsAboutAttachmentsCompoundRequestsAndUnresolvedAppsKeepAnswerPath() {
        val answers = listOf("What date is printed in the photo?", "Summarize my saved article",
            "What time is my meeting?", "How do I make a widget?", "Use halo_page_save",
            "Open Spotify", "Find my saved sources", "Search for a timer online",
            "Create a widget with weather then open maps", "Create a widget with weather\nand tasks",
            "Answer from your model, then show my alarms", "Don't stop speaking",
            "How do I rename a saved chat?", "Open a saved chat about receipts", "Open world clocks for Tokyo")
        for (text in answers) {
            assertEquals(text, ANSWER, homeRequestKind(text))
            assertFalse(text, ready.canSubmit(homeRequestKind(text), answersAvailable = false, needsReview = false))
            assertTrue(text, ready.canSubmit(homeRequestKind(text), answersAvailable = true, needsReview = false))
        }
    }

    @Test fun localActionsRespectReviewAndBusyInputsAndStopSpeechKeepsItsOwnAdmission() {
        assertEquals(STOP_SPEECH, homeRequestKind("Pārtrauc lasīt"))
        assertEquals(REPEAT_REPLY, homeRequestKind("Repeat your last answer."))
        assertFalse(ready.canSubmit(LOCAL_ACTION, answersAvailable = false, needsReview = true))
        assertFalse(ready.copy(running = true).canSubmit(LOCAL_ACTION, true, false))
        val playing = ready.copy(speaking = true, running = true)
        assertTrue(playing.canSubmit(STOP_SPEECH, answersAvailable = false, needsReview = false))
        assertFalse(playing.canSubmit(REPEAT_REPLY, answersAvailable = false, needsReview = false))
        for (busy in listOf(ready.copy(changingConversation = true), ready.copy(submitting = true),
            ready.copy(listening = true), ready.copy(recognizing = true))) {
            for (kind in HomeRequestKind.entries) assertFalse(busy.canSubmit(kind, answersAvailable = true, needsReview = false))
        }
    }
}
