package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class NativeTodayWidgetIntentTest {
    @Test fun exactWidgetRequestsKeepOnlyTheBlockDescription() {
        val commands = mapOf(
            "Create a widget with weather and tasks." to "weather and tasks",
            "Please make me a custom widget." to "",
            "Создай виджет с погодой и задачами." to "погодой и задачами",
            "Izveido logrīku ar laikapstākļiem un uzdevumiem." to "laikapstākļiem un uzdevumiem",
            "Utwórz widżet z pogodą i zadaniami." to "pogodą i zadaniami",
        )
        commands.forEach { (text, blocks) ->
            assertEquals(text, NativeTodayWidgetIntent(blocks), NativeCommandParser.parse(text))
        }
    }

    @Test fun questionsQuotedCommandsAndCompoundRequestsDoNotOpenDrafts() {
        listOf("How do I build a widget?", "Write “Create a widget with weather”.",
            "Create a widget with weather then open Maps", "Create a widget with weather without tasks",
            "Create a widget with weather\nand tasks", "Do not create a widget",
            "Create a widget with ${"x".repeat(281)}").forEach { command ->
            assertFalse(command, NativeCommandParser.parse(command) is NativeTodayWidgetIntent)
        }
    }
}
