package com.halo.app.ui.screens.home

import com.halo.app.ui.screens.home.HomeRequestKind.*
import org.junit.Assert.*
import org.junit.Test

class HomeRequestRoutingTest {
    @Test fun recordedActionsHaveReadablePlanLabelsWithoutGuessingUnknownSteps() {
        assertEquals("Add an item to Planner", homeActionDescription("halo_organizer_create"))
        assertEquals(null, homeActionDescription("halo_set_alarm"))
        assertEquals("Add an item to Planner", homeActionDescription("halo_organizer_create"))
        listOf("Pause timer", "Open Planner", "Open calendar", "Create a calendar event", "Открой планировщик",
            "Atver plānotāju", "Otwórz planer").forEach {
            assertEquals(it, HomeRequestKind.LOCAL_ACTION, homeRequestKind(it))
        }
        assertEquals("Check your sources and saved headlines", homeActionDescription("halo_source_query"))
        assertNull(homeActionDescription("unknown operation"))
    }

    private val ready = HomeComposerAdmission(false, false, false, false, false, false)

    @Test fun resultSavesAndSavedSearchDraftsWorkWithoutAnAnswerProvider() {
        val requests = listOf(
            "Remember this result", "Save this result to Notebook", "Remember that result", "Save this result as a note",
            "Запомни этот результат", "Сохрани этот результат в блокнот",
            "Atceries šo rezultātu", "Saglabā šo rezultātu piezīmēs",
            "Zapamiętaj ten wynik", "Zapisz ten wynik w notatniku",
        ) + com.halo.cognition.language.SavedSearchArea.entries.flatMap { area ->
            listOf("en", "lv", "ru", "pl").map { language -> requireNotNull(area.draft("Skylark", language)) }
        }
        for (request in requests) {
            val kind = homeRequestKind(request)
            assertEquals(request, LOCAL_ACTION, kind)
            assertTrue(request, ready.canSubmit(kind, answersAvailable = false, needsReview = false))
            assertFalse(request, ready.canSubmit(kind, answersAvailable = false, needsReview = true))
        }
        assertEquals(ANSWER, homeRequestKind("Remember this result and send it"))
    }

    @Test fun exactLocalRequestsCanSendWithNoAnswerProvider() {
        val local = listOf("Create a widget with weather and tasks", "Izveido logrīku ar laikapstākļiem un uzdevumiem",
            "remind me to call Mother ,tomorrow at 10 am...", "read the headlines from sources...",
            "Show my reminders", "Read the first one", "Calculate 12 * 8", "What did I save in Calculator?",
            "Read item 1", "Keep reading", "Czytaj dalej", "Turpini lasīt", "Читай дальше",
            "Read the previous page", "Show more results", "Back to results", "Read headlines from BBC about music",
            "What did I save in Measure about the kitchen?", "List my voices", "Show my speech models",
            "Show my routines", "List my answer providers", "Create a note titled List with text Red flowers",
            "Convert 2 km to meters", "What is 15 percent of 80?", "Measure a room 5 by 4 metres",
            "What reminders do I have today?", "Do I have any tasks tomorrow?",
            "List my world clocks", "What skills can you use?", "Show my focus timer", "Am I recording?",
            "set an alarm for 6;40 am,daily...", "What sources do we use in the app?",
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
