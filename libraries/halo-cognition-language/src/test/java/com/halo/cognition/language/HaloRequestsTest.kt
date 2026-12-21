package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class HaloRequestsTest {
    @Test fun directSchedulesKeepTimeAndFrequency() {
        for ((request, time, days) in listOf(
            Triple("set an alarm for 6;40 am,daily...", "06:40", (1..7).toList()),
            Triple("Set a daily alarm for six forty AM", "06:40", (1..7).toList()),
            Triple("Could you wake me up at 6:40 pm every day?", "18:40", (1..7).toList()),
            Triple("Set an alarm at 12:15 am on weekdays", "00:15", (2..6).toList()),
            Triple("Wake me at 8:00 on weekends", "08:00", listOf(1, 7)),
            Triple("Set an alarm for 20:31", "20:31", emptyList()),
        )) {
            val args = requireNotNull(AlarmCommand.parse(request)?.arguments()) { request }
            assertEquals(time, args["timeExpression"])
            assertEquals(days, args["repeatDays"] ?: emptyList<Int>())
        }
        for (text in listOf("Don't set an alarm for 6:40", "How do I set an alarm?",
            "Set an alarm for tomorrow at 7:00 every day", "Set an alarm for 6;64 am,daily",
            "Set an alarm for 06:00 and delete it", "Set an alarm for 13:15 pm"))
            assertNull(text, AlarmCommand.parse(text)?.arguments())
    }

    @Test fun naturalLanguageTasksResolveOnlyToAnOwner() {
        val expected = mapOf(
            "what skills can you use" to HaloRequest.SKILLS, "What are my sources?" to HaloRequest.SOURCES,
            "read the headlines from sources" to HaloRequest.ARTICLES, "Show me my recent notes" to HaloRequest.LIBRARY,
            "Create a notebook entry" to HaloRequest.NEW_NOTE, "Save this as a note" to HaloRequest.NEW_NOTE,
            "What do you remember about my project?" to HaloRequest.MEMORIES,
            "Use your calculator tool to calculate 20 * 5" to HaloRequest.CALCULATE,
            "What did I save in Translate?" to HaloRequest.LIBRARY,
            "List my Canvas boards" to HaloRequest.CANVAS, "Check my study sessions" to HaloRequest.STUDY_SESSIONS,
            "List my routines" to HaloRequest.ROUTINES, "Start a 25 minute focus timer" to HaloRequest.START_FOCUS,
            "Что ты умеешь?" to HaloRequest.SKILLS, "Parādi manus avotus" to HaloRequest.SOURCES,
            "Pokaż moje notatki" to HaloRequest.LIBRARY,
        )
        expected.forEach { (text, kind) ->
            assertEquals(text, kind, HaloRequests.match(text))
            if (kind != null) assertEquals(text, kind.reason, ConversationSemantics.actionReason(text))
        }
    }

    @Test fun toolOriginsDaysAndPositionsStayDistinct() {
        for (tool in listOf("Calculator", "Translate", "Measure", "Maps", "Studio", "Canvas", "Sheets", "Record", "Scan")) {
            assertEquals(tool.uppercase(), HaloToolLanguage.localRead("What did I save in $tool?")?.origin)
        }
        assertEquals("groceries", HaloToolLanguage.localRead("Find groceries in my notes")?.topic)
        assertEquals("TOMORROW", HaloToolLanguage.localRead("What's on my agenda tomorrow?")?.day)
        assertEquals("REMINDER", HaloToolLanguage.localRead("Show my reminders")?.recordKind)
        assertEquals("TOMORROW", HaloToolLanguage.localRead("Do I have any tasks tomorrow?")?.day)
        assertEquals("REMINDER", HaloToolLanguage.localRead("What reminders do I have today?")?.recordKind)
        assertEquals("SHEETS", HaloToolLanguage.localRead("Which spreadsheets do I have?")?.origin)
        assertEquals("riga", HaloToolLanguage.localRead("What's in my notes about Riga?")?.topic)
        for (command in listOf("Keep reading", "Please read the next page", "Читай дальше", "Turpini lasīt", "Czytaj dalej"))
            assertTrue(command, HaloToolLanguage.continuesReading(command))
        for (command in listOf("Read item 2", "Прочитай пункт 2", "Izlasi vienumu 2", "Przeczytaj pozycję 2"))
            assertEquals(command, 1 to "item", HaloToolLanguage.reference(command))
        assertFalse(HaloToolLanguage.continuesReading("Keep reading and email that to me"))
        assertFalse(HaloToolLanguage.continuesReading("How do I keep reading?"))
        assertFalse(HaloToolLanguage.continuesReading("Please do not keep reading"))
        assertEquals(1 to "one", HaloToolLanguage.reference("Read the second one"))
        assertEquals(2 to "article", HaloToolLanguage.reference("Show me article number 3"))
        assertNull(HaloToolLanguage.localRead("Don't show my reminders"))
        assertNull(HaloToolLanguage.localRead("Read my notes and delete them"))
        assertNull(HaloToolLanguage.reference("Read the first one and share it"))
        assertNull(HaloToolLanguage.localRead("Answer from your model, list my notes"))
    }

    @Test fun writesAndScopedLookupsHaveDistinctRoutes() {
        for ((text, expected) in mapOf(
            "Move my task Dentist to tomorrow" to HaloRequest.PLAN_CHANGE,
            "Create a task to water the plants" to HaloRequest.NEW_TASK,
            "Rename my note Trip to Riga" to HaloRequest.NOTE_EDIT,
            "Add text to my Canvas board Trip" to HaloRequest.CANVAS_EDIT,
            "Link a poster design frame to my Canvas board Trip" to HaloRequest.STUDIO_EDIT,
            "Reopen this design frame" to HaloRequest.STUDIO_EDIT,
            "Export my design frame as PNG" to HaloRequest.STUDIO_EDIT,
            "Create a Canvas poster for Spring" to HaloRequest.NEW_STUDIO,
            "Add a photo to my Canvas poster Spring" to HaloRequest.STUDIO_EDIT,
            "Export my Studio illustration Spring as PNG" to HaloRequest.STUDIO_EDIT,
            "Edit my Studio project Spring" to HaloRequest.STUDIO_EDIT,
            "Create flashcards from my note French" to HaloRequest.STUDY_START,
            "Save this article to Notebook" to HaloRequest.SAVE_ARTICLE,
            "Add a world clock for Paris" to HaloRequest.SAVE_CLOCK,
            "Save place Park in Maps" to HaloRequest.SAVE_PLACE,
            "Run my routine Morning" to HaloRequest.ROUTINE_CHANGE,
            "Forget my saved preference for coffee" to HaloRequest.MOD_MEMORY,
            "List my saved devices" to HaloRequest.DEVICES,
            "List my cloud providers" to HaloRequest.PROVIDERS,
            "Show my downloaded voices" to HaloRequest.OUTPUT_VOICES,
            "Translate good night into French" to HaloRequest.TRANSLATE,
            "Analyze my spreadsheet Budget" to HaloRequest.SHEET_ANALYSIS,
            "Chart B2 and B4 of Budget" to HaloRequest.SHEET_ANALYSIS,
            "What skills can you use?" to HaloRequest.SKILLS,
            "Calculate 12 * 8" to HaloRequest.CALCULATE,
        )) {
            assertEquals(text, expected, HaloRequests.match(text))
            assertEquals(text, expected.reason, ConversationSemantics.actionReason(text))
        }
    }

    @Test fun mentionsCannotTriggerASavedReadOrWrite() {
        listOf("How do I read my headlines?", "Don't use tools. Read my sources", "Do not create a note",
            "Write a story about my notes", "Do not set an alarm", "How do I start a focus timer?",
            "What do you know about volcanoes?", "The note says to call Mother", "Answer from your model, list my files",
            "Explain how to use your tools", "What are sources of calcium?").forEach {
            assertNull(it, HaloRequests.match(it))
        }
    }
}
