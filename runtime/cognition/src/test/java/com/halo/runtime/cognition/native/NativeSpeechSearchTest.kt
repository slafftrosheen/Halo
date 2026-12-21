package com.halo.runtime.cognition.native

import com.halo.cognition.language.*
import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.sdk.runtime.Source
import org.junit.Assert.*
import org.junit.Test

class NativeSpeechSearchTest {
    private fun voice(s: String) = Interpretation(s, source = Source.MICROPHONE, confidence = 1f,
        intent = ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP))

    @Test fun repeatedDecoderSentencesRetainOneSpokenSearchAndNeverChangeTypedText() {
        val phrase = "Show me my notes about music"
        for (text in listOf("$phrase. $phrase. Show me", "$phrase. $phrase.", "$phrase? ${phrase.lowercase()}? Show me my")) {
            val command = voice(text)
            val read = requireNotNull(command.directHaloRead())
            assertEquals("halo_search_notebook", read.tool)
            assertEquals("NOTE", read.args["origin"])
            assertEquals("music", read.args["query"])
            assertEquals(HaloToolLanguage.localRead(text)!!.topic, command.copy(source = Source.USER).directHaloRead()!!.args["query"])
            assertNull(command.copy(source = Source.SYSTEM).directHaloRead())
            assertNull(command.copy(confidence = 0.3f).directHaloRead())
        }
    }

    @Test fun differentSentencesRepeatedWordsAndPersonalWritesAreNeverShortened() {
        for (text in listOf("Find music music in my notes", "Show my notes about music. Show my notes about movies.",
            "Show my notes about jazz. Show my notes about jazz. Show me another one.",
            "Show my notes about version 1.5", "Show my notes about rain. Show my notes about rain. Sh")) {
            val original = requireNotNull(HaloToolLanguage.localRead(text)) { text }
            assertEquals(text, original.topic, voice(text).directHaloRead()!!.args["query"])
        }
        val save = voice("Create a note titled X with text Music. Music.").copy(
            intent = ToolActionIntent(ToolActionReason.ACTION_INTENT))
        assertEquals("Music. Music.", save.directNote()?.body)
        assertNull(save.directHaloRead())
    }
}
