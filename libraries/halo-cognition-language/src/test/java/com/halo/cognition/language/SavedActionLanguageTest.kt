package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class SavedActionLanguageTest {
    @Test fun localizedAgendaCommandsCarryTheDayAndKind() {
        for (command in listOf("Show my reminders tomorrow", "Parādi rītdienas atgādinājumus",
            "Pokaż przypomnienia na jutro", "Покажи напоминания на завтра")) {
            assertEquals(command, HaloLocalRead(HaloRequest.PLANNER, day = "TOMORROW", recordKind = "REMINDER"),
                HaloToolLanguage.localRead(command))
        }
        assertEquals(HaloLocalRead(HaloRequest.PLANNER, recordKind = "TASK"), HaloToolLanguage.localRead("Parādi manus uzdevumus"))
        assertNull(HaloToolLanguage.localRead("Pokaż plan na dziś i wyślij"))
    }

    @Test fun calculatorDraftsAndSpokenReferencesNeedTheOriginalCalculation() {
        for (locale in listOf("en", "lv", "pl", "ru")) for (step in CalculationStep.entries) {
            val text = requireNotNull(step.draft("12,5", locale))
            val read = requireNotNull(HaloToolLanguage.localRead(text)) { text }
            assertEquals(step, read.calculation)
            assertTrue(read.needsPrevious)
            assertEquals("12.5", read.topic)
            assertEquals(read, HaloToolLanguage.continuation(text))
            assertEquals(HaloRequest.CALCULATE, HaloRequests.match(text))
        }
        assertEquals(CalculationStep.DISCOUNT, HaloToolLanguage.continuation("Take 10 percent off the result.")?.calculation)
        assertEquals(CalculationStep.DIVIDE, HaloToolLanguage.continuation("Split that among 4 people")?.calculation)
        assertNull(CalculationStep.DIVIDE.draft("0.0", "en"))
        for (phrase in listOf("Double that and send it", "Divide that by 0", "Add -1 to that",
            "Take 50% off the invoice", "Don’t add 4 to that", "Divide that by 2+3"))
            assertNull(phrase, HaloToolLanguage.continuation(phrase))
    }

    @Test fun freshTermsAndNewDestinationsAreSeparateSearchFollowUps() {
        for (command in listOf("Search there for ferries instead", "Meklē tur ferries", "Szukaj tam ferries", "Найди там ferries")) {
            val read = requireNotNull(HaloToolLanguage.continuation(command))
            assertTrue(read.sameScope)
            assertEquals("ferries", read.topic)
            assertNull(read.sameTopic)
        }
        assertEquals(SavedSearchArea.SCANS, HaloToolLanguage.continuation("And in my scans?")?.sameTopic)
        assertEquals(SavedSearchArea.CANVAS, HaloToolLanguage.continuation("What about in Canvas?")?.sameTopic)
        assertNull(HaloToolLanguage.continuation("Search there for ferries then send a message"))
        assertNull(HaloToolLanguage.continuation("And in my bank?"))
    }

    @Test fun browsePromptsNeverTurnIntoBroadSearchesOrImplicitSemanticQueries() {
        for (area in SavedSearchArea.entries) for (language in listOf("en", "lv", "ru", "pl")) {
            val draft = area.browseDraft(language)
            if (area == SavedSearchArea.RELATED) {
                assertNull(draft)
                continue
            }
            assertEquals(area.name, HaloLocalRead(area.request, area.origin),
                HaloToolLanguage.localRead(requireNotNull(draft)))
            assertEquals(area.request, HaloRequests.match(draft))
        }
    }

    @Test fun everyPickerDraftKeepsTheSelectedOwnerAndTopicAfterRouting() {
        for (area in SavedSearchArea.entries) for (language in listOf("en", "lv", "ru", "pl")) {
            val phrase = requireNotNull(area.draft("  Skylark   project ", language))
            val read = requireNotNull(HaloToolLanguage.localRead(phrase)) { phrase }
            assertEquals(phrase, area.request, read.kind)
            assertEquals(phrase, area.request, HaloRequests.match(phrase))
            assertEquals(phrase, area.origin, read.origin)
            assertEquals(phrase, area == SavedSearchArea.RELATED, read.related)
            assertEquals(phrase, "skylark project", read.topic)
        }
        for (topic in listOf("", " ", "a;b", "a\nb", "a” in Studio", "note and send", "a".repeat(101)))
            assertNull(topic, SavedSearchArea.NOTES.draft(topic, "en"))
    }

    @Test fun namedSearchesReachTheSameOwnersAsNaturalQueriesAndKeepMapNotesSeparate() {
        val examples = mapOf(
            SavedSearchArea.PLACES to "Find Rīga in my saved places",
            SavedSearchArea.STUDY to "Find Rīga in my Study goals",
            SavedSearchArea.ROUTINES to "Show routines called Rīga",
            SavedSearchArea.PAGES to "Find a Today page titled Rīga",
            SavedSearchArea.MAPS to "Find Rīga in my map notes",
        )
        for ((area, spoken) in examples) {
            val expected = requireNotNull(HaloToolLanguage.localRead(spoken))
            for (language in listOf("en", "lv", "ru", "pl")) {
                val draft = requireNotNull(area.draft("Rīga", language))
                assertEquals(draft, expected, HaloToolLanguage.localRead(draft))
                assertEquals(draft, ToolActionReason.WORKSPACE_LOOKUP, ConversationSemantics.actionReason(draft))
            }
        }
    }

    @Test fun bothPickerAndEditedDraftsRespectNativeNameLimitsAndFilters() {
        for (area in listOf(SavedSearchArea.PLACES, SavedSearchArea.STUDY, SavedSearchArea.ROUTINES, SavedSearchArea.PAGES)) {
            val longest = "x".repeat(80)
            assertEquals(longest, HaloToolLanguage.localRead(requireNotNull(area.draft(longest, "en")))?.topic)
            val invalid = listOf(longest + "x", "Delete", "Saved", "A and run B", "x/y", "Name then open", "A\nB") +
                when (area) {
                    SavedSearchArea.PLACES -> listOf("Near me", "Directions", "Map notes")
                    SavedSearchArea.STUDY -> listOf("Completed", "Lesson text", "Cards")
                    else -> emptyList()
                }
            for (language in listOf("en", "lv", "ru", "pl")) {
                val draft = requireNotNull(area.draft("Skylark", language))
                for (topic in invalid) {
                    val edited = draft.replace("Skylark", topic)
                    assertNull(edited, area.draft(topic, language))
                    assertNull(edited, HaloToolLanguage.localRead(edited))
                }
            }
        }
        assertNotNull(SavedSearchArea.MAPS.draft("x".repeat(100), "en"))
    }

    @Test fun relatedNotesAndResultSavesRequireExplicitIntents() {
        for (request in listOf("Find related notes about travel", "Show notes similar to travel",
            "Search my notes by meaning for travel", "Find my saved work related to travel")) {
            assertEquals(request, HaloLocalRead(HaloRequest.LIBRARY, topic = "travel", related = true),
                HaloToolLanguage.localRead(request))
        }
        assertFalse(HaloToolLanguage.localRead("Find travel in my notes")!!.related)
        assertNull(SavedSearchArea.related("find related notes about travel and send it"))
        for (text in listOf("Remember this result", "Remember that result", "Save this result to memory",
            "Запомни этот результат", "Atceries šo rezultātu", "Zapamiętaj ten wynik")) {
            assertEquals(text, HaloRequest.REMEMBER, HaloRequests.match(text))
            assertNull(PersonalRecallLanguage.fact(text))
        }
        for (text in listOf("Save this result to Notebook", "Save this result as a note",
            "Сохрани этот результат в блокнот", "Saglabā šo rezultātu piezīmēs", "Zapisz ten wynik w notatniku"))
            assertEquals(text, HaloRequest.NEW_NOTE, HaloRequests.match(text))
        for (text in listOf("Remember this result and send it", "Save it", "Save this result to Notebook\nthen call"))
            assertNull(PersonalRecallLanguage.resultDestination(text))
    }

    @Test fun rememberIsExplicitAndSearchingAcrossToolsDoesNotImplicitlySearchPrivateFacts() {
        for (phrase in listOf("Remember that Bluebird", "Zapamiętaj, że Bluebird", "Atceries, ka Bluebird",
            "Запомни, что Bluebird", "Save this to my memory: Bluebird")) {
            assertEquals(phrase, "Bluebird", PersonalRecallLanguage.fact(phrase))
            assertEquals(phrase, HaloRequest.REMEMBER, HaloRequests.match(phrase))
        }
        for (phrase in listOf("Remind me to call Mother tomorrow at 10", "Do you remember that Bluebird?",
            "Remember that Bluebird and share it", "Remember that A\nB", "Remember that " + "A".repeat(321)))
            assertNull(phrase, PersonalRecallLanguage.fact(phrase))
        for (phrase in listOf("Find Bluebird across all tools", "What did I save about Bluebird?",
            "Check my tools for Bluebird", "Look up Bluebird in my workspace"))
            assertEquals(phrase, HaloLocalRead(HaloRequest.LIBRARY, topic = "bluebird"), HaloToolLanguage.localRead(phrase))
        for (phrase in listOf("What do you remember about Bluebird?", "Find Bluebird in my memory",
            "What did I tell you about Bluebird?", "Show my saved memories about Bluebird"))
            assertEquals(phrase, HaloLocalRead(HaloRequest.MEMORIES, topic = "bluebird"), HaloToolLanguage.localRead(phrase))
    }

    @Test fun literalNoteRequiresACompleteNonCompositeCommandAndPreservesCaseAndPunctuation() {
        assertEquals(LiteralNote("Packing", "My GPS, tea & pens!"),
            LiteralNote.parse("Please create a note titled Packing with text My GPS, tea & pens!"))
        assertEquals(LiteralNote(null, "Call Sam at 10."), LiteralNote.parse("Take a note: Call Sam at 10."))
        for (text in listOf("Create a note", "Write a note about London", "Save this as a note",
            "Take a note: ", "Take a note: X and send it to Ana", "Do not create a note: Sample",
            "How do I take a note: hello", "Create a note titled Trip with text X\nMake a call")) {
            assertNull(text, LiteralNote.parse(text))
        }
    }

    @Test fun keepTopicAndPublisherSeparateFromWorkspaceOrigin() {
        assertEquals(HaloLocalRead(HaloRequest.ARTICLES, topic = "space", publisher = "bbc"),
            HaloToolLanguage.localRead("Show headlines from BBC about space"))
        assertEquals("markets", HaloToolLanguage.localRead("Find markets in my headlines")?.topic)
        assertEquals("climate", HaloToolLanguage.localRead("Show the headlines from my sources about climate")?.topic)
        assertEquals("", HaloToolLanguage.localRead("Show the headlines from my sources about climate")?.publisher)
        for (tool in listOf("Calculator", "Translate", "Measure", "Maps", "Studio", "Canvas", "Sheets", "Record", "Scan")) {
            assertEquals(HaloLocalRead(HaloRequest.LIBRARY, tool.uppercase(), "kitchen"),
                HaloToolLanguage.localRead("What did I save in $tool about kitchen?"))
        }
        assertNull(HaloToolLanguage.localRead("Read headlines from BBC then email them"))
        assertNull(HaloToolLanguage.localRead("Don't show headlines from BBC"))
    }

    @Test fun matchOnlyExplicitInstrumentOperands() {
        assertEquals("MI" to "KM", HaloToolLanguage.localRead("Convert 6 miles to km")?.units)
        assertEquals("C" to "F", HaloToolLanguage.localRead("What is -2 Celsius in Fahrenheit?")?.units)
        assertEquals("15% of 80", HaloToolLanguage.localRead("What is 15 percent of 80?")?.topic)
        assertEquals(listOf(5.0, 4.0, 5.0, 4.0), HaloToolLanguage.localRead("Measure a room 5 by 4 metres")?.wallMetres)
        for (text in listOf("Convert 2 km to hours", "Convert 4 USD to EUR", "Convert time to seconds",
            "Measure a room 4 by 5", "Measure a room 0 by 5 m", "Convert 4 km to m then share it"))
            assertNull(text, HaloToolLanguage.localRead(text))
    }

    @Test fun explicitResultLabelsAndDirectionsStaySeparateFromPageCommands() {
        for ((label, origin) in mapOf("calculation" to "CALCULATOR", "translation" to "TRANSLATE",
            "measurement" to "MEASURE", "scan" to "SCAN", "recording" to "RECORD", "map note" to "MAPS",
            "spreadsheet" to "SHEETS", "studio project" to "STUDIO", "canvas board" to "CANVAS")) {
            assertEquals(1 to label, HaloToolLanguage.reference("Read the second $label"))
            assertEquals(2 to label, HaloToolLanguage.reference("Show me $label number 3"))
            assertEquals(origin, HaloToolLanguage.savedOrigin(label))
        }
        assertEquals(0 to "memory", HaloToolLanguage.reference("Read the first memory in full"))
        for (text in listOf("Read the next result", "Show me the next one", "Прочитай следующий результат",
            "Izlasi nākamo rezultātu", "Przeczytaj następny wynik"))
            assertEquals(text, SavedReadNavigation.NEXT_ITEM, HaloToolLanguage.navigation(text))
        for (text in listOf("Read the previous item", "Previous result", "Прочитай предыдущий результат",
            "Izlasi iepriekšējo rezultātu", "Przeczytaj poprzedni wynik"))
            assertEquals(text, SavedReadNavigation.PREVIOUS_ITEM, HaloToolLanguage.navigation(text))
        for (text in listOf("Read the first memory then forget it", "Show me the previous item and email it",
            "Read item 6", "Read the second measurement and share", "Don't show the next one")) {
            assertNull(HaloToolLanguage.reference(text))
            assertNull(HaloToolLanguage.navigation(text))
        }
    }

    @Test fun explicitLookupQuestionsCoverSavedWorkAndMemory() {
        for (phrase in listOf("Search my memory for gardening", "What have I told you about gardening?",
            "Do I have any saved memories about gardening?")) {
            assertEquals(phrase, HaloRequest.MEMORIES, HaloToolLanguage.localRead(phrase)?.kind)
            assertEquals(phrase, "gardening", HaloToolLanguage.localRead(phrase)?.topic)
        }
        for (phrase in listOf("Do I have any scans about Riga?", "Have I saved scans called Riga?",
            "Search my scans for Riga")) {
            assertEquals(phrase, "SCAN", HaloToolLanguage.localRead(phrase)?.origin)
            assertEquals(phrase, "riga", HaloToolLanguage.localRead(phrase)?.topic)
        }
        assertNull(HaloToolLanguage.localRead("Do I have any scans about Riga and send them"))
        assertNull(HaloToolLanguage.localRead("Search memory for pets then call me"))
    }

    @Test fun pageCommandsMustBeCompleteAndUseTheCurrentConversation() {
        for (cmd in listOf("Show more results", "Parādi vairāk rezultātu", "Pokaż więcej wyników", "Покажи ещё результаты"))
            assertEquals(cmd, SavedReadNavigation.MORE_RESULTS, HaloToolLanguage.navigation(cmd))
        for (cmd in listOf("Show more results and email them", "Back to results for Oscar", "Don't read the previous page",
            "How do I show more results?", "Answer from your model, back to results"))
            assertNull(cmd, HaloToolLanguage.navigation(cmd))
    }
}
