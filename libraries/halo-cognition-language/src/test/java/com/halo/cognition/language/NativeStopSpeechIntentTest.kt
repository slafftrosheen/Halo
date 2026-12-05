package com.halo.cognition.language

import org.junit.Assert.*
import org.junit.Test

class NativeStopSpeechIntentTest {
    @Test fun exactSpeechStopsHaveOneLocalIntentInFourLanguages() {
        listOf("Stop reading.", "Please stop speaking!", "Перестань читать.",
            "Pārtrauc lasīt.", "Przestań czytać.").forEach { command ->
            assertEquals(command, NativeStopSpeechIntent, NativeCommandParser.parse(command))
        }
    }

    @Test fun taskStopMediaAndExplanationsHaveDifferentIntent() {
        assertEquals(NativeStopIntent, NativeCommandParser.parse("Stop."))
        listOf("stop the song", "show how to stop speaking", "translate ‘stop reading’", "don't stop speaking",
            "stop reading web pages in the background", "stop reading and then open Settings").forEach { command ->
            assertFalse(command, NativeCommandParser.parse(command) == NativeStopSpeechIntent)
        }
    }
}
