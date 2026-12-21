package com.halo.engines.interpretation.rules

import com.halo.cognition.language.ToolActionIntent
import com.halo.cognition.language.ToolActionReason
import com.halo.cognition.language.SavedSearchArea
import com.halo.cognition.language.sameTopicDraft
import com.halo.engines.interpretation.api.InterpretationContext
import com.halo.engines.speech.SpeechRecognizedPayload
import com.halo.runtime.cognition.workingmemory.WorkingMemorySnapshot
import com.halo.sdk.runtime.*
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import org.junit.Assert.*
import org.junit.Test

class SavedContextSpeechRuleTest {
    @Test fun topicAndUnitFollowUpsRouteByOwnerOnBothInputChannels() = runBlocking {
        val rule = SpeechRule { error("Contextual actions must not need a classifier") }
        for (source in listOf(Source.MICROPHONE, Source.USER)) {
            for (area in SavedSearchArea.entries) for (language in listOf("en", "lv", "ru", "pl")) {
                val request = area.sameTopicDraft(language)
                assertEquals(request, ToolActionIntent(area.request.reason), rule.match(context(request, source))?.intent)
            }
            for (request in listOf("Convert the area to square feet", "Convert that to metres",
                "Show the perimeter in feet", "Find that in my notes too"))
                assertEquals(request, ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP), rule.match(context(request, source))?.intent)
        }
    }

    @Test fun everydayRequestsKeepTheirOwnersEvenWhenTheClassifierWouldAnswerFromMemory() = runBlocking {
        val rule = SpeechRule { error("The optional classifier should not handle this") }
        for (source in listOf(Source.MICROPHONE, Source.USER)) {
            for (phrase in listOf("read the headlines from sources...", "What sources do we use in the app?",
                "Show my headlines from BBC about technology")) {
                assertEquals(ToolActionIntent(ToolActionReason.SOURCE_LOOKUP), rule.match(context(phrase, source))?.intent)
            }
            for (phrase in listOf("Show more results", "Back to results", "Read the previous page"))
                assertEquals(phrase, com.halo.cognition.language.ConversationIntent, rule.match(context(phrase, source))?.intent)
            assertEquals(ToolActionIntent(ToolActionReason.ACTION_INTENT),
                rule.match(context("Create a note titled Supplies with text Blue paper", source))?.intent)
            assertEquals(ToolActionIntent(ToolActionReason.ACTION_INTENT),
                rule.match(context("Remember that my sample lantern is blue", source))?.intent)
            for (phrase in listOf("Remember this result", "Save this result to Notebook"))
                assertEquals(phrase, ToolActionIntent(ToolActionReason.ACTION_INTENT), rule.match(context(phrase, source))?.intent)
            for (phrase in listOf("Find related notes about kittens", "Search my notes by meaning for travel"))
                assertEquals(phrase, ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP), rule.match(context(phrase, source))?.intent)
            val alarm = rule.match(context("set an alarm for 6;40 am,daily...", source))!!
            assertEquals(com.halo.cognition.language.SetAlarmIntent, alarm.intent)
            val value = (alarm.entities.single() as com.halo.cognition.language.TimeEntity).value
                as com.halo.cognition.language.TemporalValue.TimeOfDay
            assertEquals(java.time.LocalTime.of(6, 40), value.time)
            for (phrase in listOf("What skills do you have?", "What's in my notebook?", "What did I save in Sheets?",
                "Use the calculator skill to calculate 6 * 7", "Show my Studio projects", "Convert 2 miles to km",
                "Measure a room 5 by 4 metres", "Show my routines", "List my voices", "Show my speech models",
                "What do you remember about lanterns?", "Find lanterns across all tools", "What did I save about lanterns?")) {
                assertEquals(phrase, ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP), rule.match(context(phrase, source))?.intent)
            }
        }
    }

    private fun context(text: String, source: Source) = InterpretationContext(
        observation = Observation(id = ObservationId("saved-context-qa"), source = source,
            modality = if (source == Source.USER) Modality.TEXT else Modality.AUDIO,
            payload = SpeechRecognizedPayload(transcript = text, language = "en"), timestamp = 1L),
        workingMemory = WorkingMemorySnapshot(null, null, null, null, null, null),
        goals = emptyList(), tasks = emptyList(), timestamp = Clock.System.now())

    @Test fun typedAndFinalSpeechSummariesReadSavedContextEvenWithoutAnIntentModel() = runBlocking {
        val phrases = listOf("Summarize my day", "Sum up the passed day", "What happened yesterday?",
            "Could you summarize my notes?", "Read my notifications",
            "Подведи итоги дня", "Обобщи мои уведомления", "Apkopo manu dienu", "Podsumuj mój dzień")
        // A local model's generic ANSWER label must not strip required owner reads.
        for (classifier in listOf<ModelIntentDecision?>(null, ModelIntentDecision.ANSWER)) {
            val rule = SpeechRule { classifier }
            for (phrase in phrases) for (source in listOf(Source.USER, Source.MICROPHONE)) {
                val match = rule.match(context(phrase, source))
                assertEquals(phrase, ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP), match?.intent)
                assertTrue(match?.entities.orEmpty().isEmpty())
            }
        }
    }

    @Test fun exactStateQuestionsRouteBothInputsWithoutAdvisoryInference() = runBlocking {
        var classified = 0
        val rule = SpeechRule { classified++; ModelIntentDecision.ANSWER }
        val prompts = listOf("Could you, please, show today's forecast?", "What notifications did I miss?",
            "When is my next reminder?", "How many photos are on my glasses?", "How far am I in my current lesson?",
            "Пожалуйста, какая сегодня погода?", "Lūdzu, parādi manus gaidāmos atgādinājumus",
            "Proszę, pokaż moje postępy w nauce", "Will it rain tomorrow?", "What's on my calendar today?",
            "How much time is left in my focus session?", "How much storage is Halo using?",
            "Покажи таймер фокуса", "Cik daudz vietas aizņem Halo?", "Ile czasu zostało w sesji skupienia?")
        for (source in listOf(Source.USER, Source.MICROPHONE)) for (prompt in prompts) {
            val match = rule.match(context(prompt, source))
            assertEquals(prompt, ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP), match?.intent)
            assertTrue(match?.entities.orEmpty().isEmpty())
        }
        assertEquals(0, classified)
        for (prompt in listOf("How do I check my notifications?", "Explain the current lesson concept",
            "\"How many photos are on my glasses?\"", "Do not read my notifications",
            "Answer from your model: what's the weather today", "How do I check Halo storage?",
            "How can I start a focus timer?")) {
            assertFalse(prompt, rule.match(context(prompt, Source.USER))?.intent is ToolActionIntent)
        }
    }

    @Test fun explicitSourcesBypassGenericSearchAndTheLocalIntentModelForBothInputs() = runBlocking {
        var classifierCalls = 0
        val rule = SpeechRule { classifierCalls++; ModelIntentDecision.ANSWER }
        val phrases = listOf("Compare my saved articles", "Search my sources for rockets", "Find rockets in my saved sources",
            "What did NASA publish about Mars in my feeds?", "Teach me about eclipses using my saved articles",
            "Apkopo manus avotus", "Podsumuj moje źródła", "Поищи в моих источниках")
        for (phrase in phrases) for (source in listOf(Source.USER, Source.MICROPHONE)) {
            val match = rule.match(context(phrase, source))
            assertEquals(phrase, ToolActionIntent(ToolActionReason.SOURCE_LOOKUP), match?.intent)
            assertTrue(match?.entities.orEmpty().isEmpty())
        }
        assertEquals(0, classifierCalls)
    }

    @Test fun exactPhoneWorkflowIsActionEvidenceWithoutInventingNoteFields() = runBlocking {
        val phrase = "Create exactly one note titled Halo workflow QA with body The orange sail is ready. Then read the saved note and report its body."
        for (source in listOf(Source.USER, Source.MICROPHONE)) {
            val match = SpeechRule { null }.match(context(phrase, source))
            assertEquals(ToolActionIntent(ToolActionReason.ACTION_INTENT), match?.intent)
            assertTrue(match?.entities.orEmpty().isEmpty())
        }
    }

    @Test fun explicitLiveSearchSurvivesGenericIntentClassification() = runBlocking {
        val rule = SpeechRule { ModelIntentDecision.ANSWER }
        for (source in listOf(Source.USER, Source.MICROPHONE)) {
            for (phrase in listOf("Search the web for today's headline", "Could you look up Riga flights online?",
                "Проверь в интернете расписание")) {
                assertEquals(phrase, ToolActionIntent(ToolActionReason.WEB_LOOKUP), rule.match(context(phrase, source))?.intent)
            }
            assertFalse(rule.match(context("How do I search the web?", source))?.intent is ToolActionIntent)
        }
    }

    @Test fun explanationsQuotedInstructionsAndModelOnlyRequestsStayNonActionable() = runBlocking {
        for (phrase in listOf("How do I summarize my day?", "Explain how to summarize my notifications",
            "Summarize this text about a day in ancient Rome", "Do not summarize my day",
            "Answer from your model: summarize my day", "Don't use tools; summarize my notes", "How do I find articles from my feeds?",
            "\"Summarize my day\"", "The example says: summarize my day", "Расскажи как подвести итоги дня")) {
            assertFalse(phrase, SpeechRule { null }.match(context(phrase, Source.USER))?.intent is ToolActionIntent)
        }
    }
}
