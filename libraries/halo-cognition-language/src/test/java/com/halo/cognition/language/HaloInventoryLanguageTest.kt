package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class HaloInventoryLanguageTest {
    @Test fun listQuestionsResolveToTheSameDomainForClassificationAndDirectReads() {
        for ((kind, commands) in mapOf(
            HaloRequest.OUTPUT_VOICES to listOf("List my voices", "Show my downloaded voices", "Which local voices are installed?",
                "Could you please list all my Kokoro voices?", "Покажи мои голоса", "Parādi manas balsis", "Pokaż moje głosy"),
            HaloRequest.VOICES to listOf("List installed speech models", "What listening models have I downloaded?",
                "Which speech recognition models are installed on my phone?", "Pokaż modele rozpoznawania mowy"),
            HaloRequest.PROVIDERS to listOf("List my AI providers", "Which providers are available in Halo?",
                "Check the provider catalogue", "Please show me the answer providers"),
            HaloRequest.ROUTINES to listOf("Show my saved routines", "Which automations have I set up?", "Parādi manas rutīnas"),
            HaloRequest.PAGES to listOf("List my Today pages", "Which pages have I saved in Halo?", "Покажи сохранённые страницы в Halo"),
            HaloRequest.MAPS to listOf("Which saved places do I have?", "List my saved places in Maps", "Parādi saglabātās vietas"),
            HaloRequest.STUDY_SESSIONS to listOf("Show my active Study sessions", "What study goals do I have?", "Pokaż sesje nauki"),
        )) for (text in commands) {
            assertEquals(text, kind, HaloRequests.match(text))
            assertEquals(text, HaloLocalRead(kind), HaloToolLanguage.localRead(text))
            assertEquals(text, ToolActionReason.WORKSPACE_LOOKUP, ConversationSemantics.actionReason(text))
        }
    }

    @Test fun explicitSearchesKeepNamesAndVoiceNumbersSeparateFromInstructions() {
        for ((request, read) in mapOf(
            "Show routines called Morning" to HaloLocalRead(HaloRequest.ROUTINES, topic = "morning"),
            "Is my School Day routine enabled?" to HaloLocalRead(HaloRequest.ROUTINES, topic = "school day"),
            "Find my evening routine" to HaloLocalRead(HaloRequest.ROUTINES, topic = "evening"),
            "Znajdź rutynę Wieczór" to HaloLocalRead(HaloRequest.ROUTINES, topic = "wieczór"),
            "List my saved pages about Berlin" to HaloLocalRead(HaloRequest.PAGES, topic = "berlin"),
            "Find a Today page titled Work" to HaloLocalRead(HaloRequest.PAGES, topic = "work"),
            "Atrodi saglabāto lapu Rīga" to HaloLocalRead(HaloRequest.PAGES, topic = "rīga"),
            "Find Park in my saved places" to HaloLocalRead(HaloRequest.MAPS, topic = "park"),
            "Find Park in my places" to HaloLocalRead(HaloRequest.MAPS, topic = "park"),
            "Show my saved locations called Park in Maps" to HaloLocalRead(HaloRequest.MAPS, topic = "park"),
            "Find places in Maps named Coffee Shop" to HaloLocalRead(HaloRequest.MAPS, topic = "coffee shop"),
            "Atrodi saglabāto vietu Rīga" to HaloLocalRead(HaloRequest.MAPS, topic = "rīga"),
            "Find my algebra study session" to HaloLocalRead(HaloRequest.STUDY_SESSIONS, topic = "algebra"),
            "Show my active Study sessions with the goal of learning Polish" to HaloLocalRead(HaloRequest.STUDY_SESSIONS, topic = "learning polish"),
            "Find fractions in my Study goals" to HaloLocalRead(HaloRequest.STUDY_SESSIONS, topic = "fractions"),
            "Найди учебное занятие Алгебра" to HaloLocalRead(HaloRequest.STUDY_SESSIONS, topic = "алгебра"),
            "Find Gemini in my AI providers" to HaloLocalRead(HaloRequest.PROVIDERS, topic = "gemini"),
            "Check the OpenRouter provider" to HaloLocalRead(HaloRequest.PROVIDERS, topic = "openrouter"),
            "Is the Gemini provider configured?" to HaloLocalRead(HaloRequest.PROVIDERS, topic = "gemini"),
            "Find Whisper in my speech models" to HaloLocalRead(HaloRequest.VOICES, topic = "whisper"),
            "Is the Whisper Tiny speech model installed?" to HaloLocalRead(HaloRequest.VOICES, topic = "whisper tiny"),
            "Find my listening model called Whisper Tiny" to HaloLocalRead(HaloRequest.VOICES, topic = "whisper tiny"),
            "Is Kokoro voice number three available?" to HaloLocalRead(HaloRequest.OUTPUT_VOICES, topic = "3"),
            "Do I have local voice 102?" to HaloLocalRead(HaloRequest.OUTPUT_VOICES, topic = "102"),
        )) {
            assertEquals(request, read, HaloToolLanguage.localRead(request))
            assertEquals(request, read.kind, HaloRequests.match(request))
        }
    }

    @Test fun placeNamesAreDistinctFromMapNotesAndStudyGoalsAreDistinctFromLessonContents() {
        val note = HaloLocalRead(HaloRequest.LIBRARY, origin = "MAPS", topic = "park")
        for (request in listOf("Find Park in my map notes", "Find “Park” in Map notes", "Show my map notes about Park",
            "What did I save in Maps about Park?")) assertEquals(request, note, HaloToolLanguage.localRead(request))
        assertEquals(HaloLocalRead(HaloRequest.LIBRARY, origin = "MAPS"), HaloToolLanguage.localRead("What did I save in Maps?"))
        for (request in listOf("Find all cafes near me", "Find a place called Park", "Open my saved place Park",
            "Find directions to my saved place", "Show my saved places for coffee near me",
            "Show my saved places called Park then share it", "Find my archived study session",
            "Show my completed Study sessions about fractions", "Find fractions in my Study cards",
            "Read the content of my study session", "Find my Study session about fractions and delete it",
            "Find my saved place called " + "x".repeat(81), "Find study sessions about " + "x".repeat(81))) {
            assertNull(request, HaloToolLanguage.localRead(request))
        }
    }

    @Test fun unrelatedFiltersEditsAndModelOnlyRequestsNeverBecomeNativeLists() {
        listOf("Do not list my routines", "How do I list my providers?", "What are routines?",
            "Show my installed voices and download another one", "Read my notes and list my voices",
            "Run my routine Morning", "Find my routine called Morning then enable it", "Show only active routines",
            "Check my provider credentials", "List cloud providers", "Which providers are ready?",
            "Read the next page", "Find my saved page about Berlin and delete it", "Show my online voices",
            "Play Kokoro voice 3", "Use voice 8", "Check voice 103", "Find providers matching my password",
            "Find my routine named " + "x".repeat(81),
            "Answer from your model, list my voices", "Show my\nroutines", "Install a local voice").forEach {
            assertNull(it, HaloToolLanguage.localRead(it))
        }
        assertEquals(HaloRequest.ROUTINE_CHANGE, HaloRequests.match("Run my routine Morning"))
        assertEquals(HaloRequest.PROVIDERS, HaloRequests.match("Which providers are ready?"))
    }
}
