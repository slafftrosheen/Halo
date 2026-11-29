package com.halo.engines.interpretation.rules

import com.halo.cognition.language.BatteryStatusIntent
import com.halo.cognition.language.ClipboardReadIntent
import com.halo.cognition.language.NativeAppActionIntent
import com.halo.cognition.language.ToolActionIntent
import com.halo.cognition.language.ToolActionReason
import com.halo.engines.interpretation.api.InterpretationContext
import com.halo.engines.interpretation.model.QuestionIntent
import com.halo.engines.speech.SpeechRecognizedPayload
import com.halo.runtime.cognition.workingmemory.WorkingMemorySnapshot
import com.halo.sdk.runtime.Modality
import com.halo.sdk.runtime.Observation
import com.halo.sdk.runtime.ObservationId
import com.halo.sdk.runtime.Source
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import org.junit.Assert.*
import org.junit.Test

class SmallIntentSpeechRuleTest {
    private fun context(phrase: String, language: String = "en"): InterpretationContext = InterpretationContext(
        observation = Observation(id = ObservationId("intent-final"),
            modality = Modality.AUDIO, source = Source.MICROPHONE,
            payload = SpeechRecognizedPayload(transcript = phrase, language = language),
            timestamp = System.currentTimeMillis()),
        workingMemory = WorkingMemorySnapshot(currentGoal=null,activeTask=null,
            latestObservation=null,latestInterpretation=null,focusedPerson=null,currentLocation=null),
        goals=emptyList(),tasks=emptyList(),timestamp=Clock.System.now())

    @Test fun tinyModelMayRouteVagueRequestToToolsButNeverSuppliesArguments() = runBlocking {
        val rule = SpeechRule { ModelIntentDecision.ACTION }
        val match = rule.match(context("Could you get the newest information from my workspace?"))
        assertEquals(ToolActionIntent(ToolActionReason.ACTION_INTENT), match?.intent)
        assertTrue(match?.entities.orEmpty().isEmpty())
        assertEquals("Local intent: tool-capable route", match?.diagnostics)
    }

    @Test fun tinyModelPreventsBroadCommandRuleFromBecomingAnAction() = runBlocking {
        val rule = SpeechRule { ModelIntentDecision.ANSWER }
        assertEquals(QuestionIntent,rule.match(context("Open ideas for my art project"))?.intent)
    }

    @Test fun actionClassificationRetainsScreenOperationHint() = runBlocking {
        val rule = SpeechRule { ModelIntentDecision.ACTION }
        val match = rule.match(context("Open Gmail and find the latest invoice"))
        assertEquals(ToolActionIntent(ToolActionReason.SCREEN_OPERATION), match?.intent)
    }

    @Test fun explicitHaloToolRequestsKeepTheirActionRoute() = runBlocking {
        val rule = SpeechRule { ModelIntentDecision.ANSWER }
        listOf("Use the Halo current time tool and tell me what it returns", "Please call halo_current_time").forEach { prompt ->
            val match = rule.match(context(prompt))
            assertEquals(ToolActionIntent(ToolActionReason.EXPLICIT_TOOL_REQUEST), match?.intent)
            assertTrue(match?.entities.orEmpty().isEmpty())
        }
        assertEquals(QuestionIntent, rule.match(context("Explain the Halo current time tool"))?.intent)
        assertEquals(QuestionIntent, rule.match(context("Do not use tools. Answer from your model"))?.intent)
    }

    @Test fun uncertainClassificationAsksUserRatherThanCallingATool() = runBlocking {
        val rule = SpeechRule { ModelIntentDecision.UNCERTAIN }
        val match = rule.match(context("Open a completely unknown thing"))
        val clarification = match?.intent as? com.halo.cognition.language.IntentNeedsClarification
        assertNotNull(clarification)
        assertTrue(clarification!!.prompt.contains("explain how"))
        assertEquals(0.7f,match!!.confidence,0.001f)
    }

    @Test fun uncertainClassificationPromptsInVoiceLanguage() = runBlocking {
        val rule = SpeechRule { ModelIntentDecision.UNCERTAIN }
        mapOf(
            "ru-RU" to "Вы хотите",
            "lv-LV" to "Vai vēlaties",
            "pl-PL" to "Czy Halo",
            "en-US" to "Would you like"
        ).forEach { (language,prefix) ->
            val match = rule.match(context("Maybe open something",language))
            val intent = match?.intent as? com.halo.cognition.language.IntentNeedsClarification
            assertNotNull(language,intent)
            assertTrue(language,intent!!.prompt.startsWith(prefix))
        }
    }

    @Test fun exactNativeCommandWinsAndClassifierCannotOverrideIt() = runBlocking {
        var called = false
        val rule = SpeechRule { called = true; ModelIntentDecision.ANSWER }
        assertEquals(com.halo.cognition.language.FlashlightIntent(true),
            rule.match(context("turn on flashlight"))?.intent)
        assertFalse(called)
    }

    @Test fun exactHostQuestionsUseTheirOwnersAndExplanationsRemainConversational() = runBlocking {
        var called = false
        val rule = SpeechRule { called = true; ModelIntentDecision.ANSWER }
        assertEquals(NativeAppActionIntent("inspect_capabilities"), rule.match(context("What can I do here?"))?.intent)
        assertEquals(BatteryStatusIntent, rule.match(context("What's my battery level?"))?.intent)
        assertEquals(ClipboardReadIntent, rule.match(context("What's on my clipboard?"))?.intent)
        assertEquals(QuestionIntent, rule.match(context("What can I do here on holiday?"))?.intent)
        assertEquals(QuestionIntent, rule.match(context("How do I see my clipboard?"))?.intent)
        assertFalse(called)
    }

    @Test fun partialASRNeverInvokesTheModel() = runBlocking {
        var called = false
        val rule = SpeechRule { called = true; ModelIntentDecision.ACTION }
        rule.previewMatch(context("Find the latest"))
        assertFalse(called)
    }

    @Test fun modelTimeoutFallbackRetainsRuleRouting() = runBlocking {
        val rule = SpeechRule { null }
        assertEquals(com.halo.engines.interpretation.model.SearchIntent,
            rule.match(context("search for cats"))?.intent)
    }

    @Test fun explicitDomainActionsReachToolsWithoutAdvisoryInference() = runBlocking {
        val rule = SpeechRule { ModelIntentDecision.ANSWER }
        for (request in listOf("Write a note titled Trip", "Export this Studio project",
            "Restore my saved chat", "Pin this weather widget", "Start a focus session",
            "Import selected photos from my HeyCyan glasses")) {
            val match = rule.match(context(request))
            assertEquals(request, ToolActionIntent(ToolActionReason.ACTION_INTENT), match?.intent)
            assertTrue(match?.entities.orEmpty().isEmpty())
        }
        assertEquals(QuestionIntent, rule.match(context("Write a note to my neighbour"))?.intent)
        assertEquals(QuestionIntent, rule.match(context("How do I export a Studio project?"))?.intent)
    }
}
