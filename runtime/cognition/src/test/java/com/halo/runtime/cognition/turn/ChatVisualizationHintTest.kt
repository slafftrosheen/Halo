package com.halo.runtime.cognition.turn

import org.junit.Assert.*
import org.junit.Test

class ChatVisualizationHintTest {
    @Test fun visualizationGuidanceIsScopedAndDoesNotEmbedUserInput() {
        listOf("plot SECRET", "Chart sales", "построй график", "sinusa grafiku", "wykres funkcji").forEach {
            val hint = requireNotNull(chatVisualizationHint(it))
            assertTrue(hint.contains("function plot(x, a)"))
            assertTrue(hint.contains("halo-plot"))
            assertFalse(hint.contains("SECRET"))
        }
        assertNull(chatVisualizationHint("Write a biography"))
        assertTrue(chatVisualizationHint("Write Python for a chart")!!.contains("CSV"))
        assertTrue(chatVisualizationHint("JavaScript example")!!.contains("console.log"))
        assertTrue(chatVisualizationHint("Checklist for travel")!!.contains("## Checklist"))
        assertTrue(chatVisualizationHint("Quiz me")!!.contains("## Quick check"))
        assertTrue(chatVisualizationHint("Make flashcards")!!.contains("## Flip"))
        assertNull(chatVisualizationHint("I have a question about photography"))
    }
}
