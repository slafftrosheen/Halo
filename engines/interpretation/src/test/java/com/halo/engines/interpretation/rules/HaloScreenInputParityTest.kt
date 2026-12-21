package com.halo.engines.interpretation.rules

import com.halo.cognition.language.NativeHaloScreenDestination
import com.halo.cognition.language.NativeHaloScreenIntent
import com.halo.cognition.language.NativeRepeatReplyIntent
import com.halo.cognition.language.NativeStopSpeechIntent
import com.halo.cognition.language.NativeTodayWidgetIntent
import com.halo.cognition.language.ToolActionIntent
import com.halo.cognition.language.ToolActionReason
import com.halo.engines.interpretation.api.InterpretationContext
import com.halo.engines.speech.SpeechRecognizedPayload
import com.halo.runtime.cognition.workingmemory.WorkingMemorySnapshot
import com.halo.sdk.runtime.*
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Clock
import org.junit.Assert.*
import org.junit.Test

class HaloScreenInputParityTest {
    @Test fun resultRequestsKeepDedicatedScreensAndClockShortcuts() = runBlocking {
        val rule = SpeechRule { error("An exact command must not require a classifier") }
        val read = ToolActionIntent(ToolActionReason.WORKSPACE_LOOKUP)
        val requests = mapOf(
            "Show my notebook" to NativeHaloScreenIntent("notebook"),
            "Show my timers" to com.halo.cognition.language.NativeClockIntent("show_timers"),
            "Show my reminders" to read, "Show my agenda tomorrow" to read, "List my timers" to read,
            "Show my notes" to read, "What did I save in Calculator?" to read,
            "What skills can you use?" to read, "Calculate 12 * 8" to read,
            "Add 15 percent to that" to read, "Divide that by 4" to read,
            "Search there for ferries" to read, "And in my scans?" to read,
            "Read the second one" to com.halo.cognition.language.ConversationIntent,
            "Read item 1" to com.halo.cognition.language.ConversationIntent,
            "Read the first memory" to com.halo.cognition.language.ConversationIntent,
            "Show me the second scan" to com.halo.cognition.language.ConversationIntent,
            "Read the next result" to com.halo.cognition.language.ConversationIntent,
            "Read the previous item" to com.halo.cognition.language.ConversationIntent,
            "Search my memory for gardening" to read,
            "Do I have any scans about gardening?" to read,
            "Keep reading" to com.halo.cognition.language.ConversationIntent,
            "Any reminders for tomorrow?" to read,
        )
        for ((phrase, expected) in requests) for (source in listOf(Source.USER, Source.MICROPHONE)) {
            val context = InterpretationContext(observation = Observation(id = ObservationId("saved-work"),
                modality = if (source == Source.USER) Modality.TEXT else Modality.AUDIO,
                source = source, payload = SpeechRecognizedPayload(transcript = phrase, language = "en"),
                timestamp = System.currentTimeMillis()),
                workingMemory = WorkingMemorySnapshot(currentGoal = null, activeTask = null, latestObservation = null,
                    latestInterpretation = null, focusedPerson = null, currentLocation = null),
                goals = emptyList(), tasks = emptyList(), timestamp = Clock.System.now())
            val match = requireNotNull(rule.match(context))
            assertEquals("$source $phrase", expected, match.intent)
            assertTrue(match.confidence >= 0.8f)
        }
    }

    @Test fun savedChatRenameRoutesToTheToolGateForTypedAndFinalSpeech() = runBlocking {
        val rule = SpeechRule { error("An explicit saved chat request should already have action intent") }
        val commands = listOf("Rename my saved chat to Weekend plans", "Переименуй сохранённый чат в Планы",
            "Pārdēvē manu saglabāto sarunu par Plāniem", "Zmień nazwę zapisanej rozmowy na Plany")
        for (phrase in commands) for (source in listOf(Source.USER, Source.MICROPHONE)) {
            val context = InterpretationContext(observation = Observation(id = ObservationId("rename-chat"),
                modality = if (source == Source.USER) Modality.TEXT else Modality.AUDIO,
                source = source, payload = SpeechRecognizedPayload(transcript = phrase, language = "und"),
                timestamp = System.currentTimeMillis()),
                workingMemory = WorkingMemorySnapshot(currentGoal = null, activeTask = null, latestObservation = null,
                    latestInterpretation = null, focusedPerson = null, currentLocation = null),
                goals = emptyList(), tasks = emptyList(), timestamp = Clock.System.now())
            assertEquals("$source: $phrase", ToolActionIntent(ToolActionReason.ACTION_INTENT), rule.match(context)?.intent)
        }
    }

    @Test fun widgetDraftUsesTheSameLocalIntentForTypedAndFinalSpeech() = runBlocking {
        val rule = SpeechRule { error("A Today widget draft must not require a model") }
        val cases = mapOf("Create a widget with weather and tasks" to "weather and tasks",
            "Создай виджет с погодой и задачами" to "погодой и задачами",
            "Izveido logrīku ar laikapstākļiem un uzdevumiem" to "laikapstākļiem un uzdevumiem",
            "Utwórz widżet z pogodą i zadaniami" to "pogodą i zadaniami")
        for ((phrase, details) in cases) for (source in listOf(Source.USER, Source.MICROPHONE)) {
            val context = InterpretationContext(observation = Observation(id = ObservationId("widget-parity"),
                modality = if (source == Source.USER) Modality.TEXT else Modality.AUDIO,
                source = source, payload = SpeechRecognizedPayload(transcript = phrase, language = "und"),
                timestamp = System.currentTimeMillis()),
                workingMemory = WorkingMemorySnapshot(currentGoal = null, activeTask = null, latestObservation = null,
                    latestInterpretation = null, focusedPerson = null, currentLocation = null),
                goals = emptyList(), tasks = emptyList(), timestamp = Clock.System.now())
            assertEquals("$source: $phrase", NativeTodayWidgetIntent(details), rule.match(context)?.intent)
        }
    }

    @Test fun playbackControlsUseTheSameExactRouteForTextAndFinalSpeech() = runBlocking {
        val rule = SpeechRule { error("Playback controls must not need a model") }
        val cases = listOf("Repeat your last answer.", "Повтори ответ.", "Atkārto atbildi.", "Powtórz odpowiedź.")
            .associateWith { NativeRepeatReplyIntent } +
            listOf("Stop speaking.", "Перестань говорить.", "Pārtrauc runāt.", "Przestań mówić.")
                .associateWith { NativeStopSpeechIntent }
        cases.forEach { (phrase, expected) ->
                listOf(Source.USER, Source.MICROPHONE).forEach { source ->
                    val context = InterpretationContext(
                        observation = Observation(id = ObservationId("repeat-parity"),
                            modality = if (source == Source.USER) Modality.TEXT else Modality.AUDIO,
                            source = source, payload = SpeechRecognizedPayload(transcript = phrase, language = "und"),
                            timestamp = System.currentTimeMillis()),
                        workingMemory = WorkingMemorySnapshot(currentGoal = null, activeTask = null,
                            latestObservation = null, latestInterpretation = null, focusedPerson = null, currentLocation = null),
                        goals = emptyList(), tasks = emptyList(), timestamp = Clock.System.now())
                    val match = rule.match(context)
                    assertEquals("$source: $phrase", expected, match?.intent)
                    assertEquals(0.99f, match!!.confidence, 0.001f)
                }
            }
    }

    @Test fun typedAndSttFinalPayloadsResolveIdenticalPagesWithoutAClassifier() = runBlocking {
        val rule = SpeechRule { error("Exact navigation must not need a model") }
        NativeHaloScreenDestination.entries.forEach { destination ->
            destination.phrases.forEach { phrase ->
                listOf(Source.USER, Source.MICROPHONE).forEach { source ->
                    val context = InterpretationContext(
                        observation = Observation(id = ObservationId("screen-parity"),
                            modality = if (source == Source.USER) Modality.TEXT else Modality.AUDIO,
                            source = source, payload = SpeechRecognizedPayload(transcript = phrase, language = "und"),
                            timestamp = System.currentTimeMillis()),
                        workingMemory = WorkingMemorySnapshot(currentGoal = null, activeTask = null,
                            latestObservation = null, latestInterpretation = null, focusedPerson = null, currentLocation = null),
                        goals = emptyList(), tasks = emptyList(), timestamp = Clock.System.now())
                    val match = rule.match(context)
                    assertEquals("$source: $phrase", NativeHaloScreenIntent(destination.wireId), match?.intent)
                    assertEquals(0.99f, match!!.confidence, 0.001f)
                }
            }
        }
    }
}
