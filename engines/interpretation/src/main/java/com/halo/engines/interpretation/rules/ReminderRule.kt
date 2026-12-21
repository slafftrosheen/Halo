package com.halo.engines.interpretation.rules

import com.halo.cognition.language.ReminderCommand
import com.halo.engines.interpretation.api.InterpretationContext
import com.halo.engines.interpretation.api.InterpretationRule
import com.halo.engines.interpretation.api.RuleMatch
import com.halo.engines.interpretation.model.ReminderIntent
import com.halo.engines.speech.SpeechRecognizedPayload

class ReminderRule : InterpretationRule {
    override val priority: Int = 700

    override suspend fun match(context: InterpretationContext): RuleMatch? {
        val transcript = (context.observation.payload as? SpeechRecognizedPayload)
            ?.transcript?.trim() ?: return null
        val reminder = ReminderCommand.parse(transcript) ?: return null
        return RuleMatch(
            confidence = reminder.confidence,
            intent = ReminderIntent,
            entities = listOf(reminder),
            consumedTokens = transcript.split(Regex("\\s+")).size,
            diagnostics = "Detected structured reminder"
        )
    }
}
