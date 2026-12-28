package com.halo.runtime.cognition.turn

import org.junit.Assert.*
import org.junit.Test

class ChatVisualizationHintTest {
    @Test fun explicitQrRequestsKeepProgrammingPromptsSeparate() {
        for (request in listOf("Make a QR code", "Сделай QR-код", "Izveido QR kodu", "Pokaż kod QR"))
            assertTrue(request, chatVisualizationHint(request).orEmpty().contains("halo-qr"))
        assertFalse(chatVisualizationHint("Show Python QR code generator").orEmpty().contains("halo-qr"))
        assertFalse(chatVisualizationHint("What is a QR code?").orEmpty().contains("halo-qr"))
    }

    @Test fun deckAndMapGuidanceRemainSeparateFromCode() {
        assertTrue(chatVisualizationHint("Make three slides")!!.contains("halo-slides"))
        assertTrue(chatVisualizationHint("Map of Latvia")!!.contains("halo-map"))
        assertTrue(chatVisualizationHint("Write a Rust function for a map")!!.contains("labelled rust"))
        assertTrue(chatVisualizationHint("Python slide deck")!!.contains("labelled python"))
    }

    @Test fun compiledExamplesUseUnambiguousFences() {
        for ((language, tag) in mapOf("C" to "c", "C++" to "cpp", "Rust" to "rust", "Go" to "go")) {
            assertTrue(chatVisualizationHint("Write a $language program")!!.contains("labelled $tag."))
        }
        assertNull(chatVisualizationHint("Go home"))
        assertNull(chatVisualizationHint("Explain rust on iron"))
    }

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

    @Test fun dataFencesAreExplicitAndSeparateFromCode() {
        assertTrue(chatVisualizationHint("Make a color palette for a cafe")!!.contains("halo-palette"))
        assertTrue(chatVisualizationHint("Show an interactive CSV table")!!.contains("closed csv"))
        assertFalse(chatVisualizationHint("Make a Python color palette editor").orEmpty().contains("halo-palette"))
    }

    @Test fun calculationCardsDoNotOverrideCode() {
        assertTrue(chatVisualizationHint("Show a loan calculator")!!.contains("halo-loan"))
        assertTrue(chatVisualizationHint("Split a bill")!!.contains("halo-split"))
        assertTrue(chatVisualizationHint("Date calculator")!!.contains("halo-dates"))
        assertFalse(chatVisualizationHint("Write a Python loan calculator").orEmpty().contains("halo-loan"))
    }
}
