package com.halo.engines.interpretation.rules

import com.halo.cognition.language.LocalClockQuery
import com.halo.engines.interpretation.api.InterpretationContext
import com.halo.engines.interpretation.api.InterpretationRule
import com.halo.engines.interpretation.api.RuleMatch
import com.halo.engines.interpretation.model.TimeEntity
import com.halo.engines.speech.SpeechRecognizedPayload
import com.halo.cognition.language.TemporalExpressionParser

import com.halo.cognition.language.TemporalParseResult
import com.halo.cognition.language.UnresolvedTimeEntity

class TimeRule : InterpretationRule {
    override val priority: Int = 600

    override suspend fun match(context: InterpretationContext): RuleMatch? {
        val transcript = transcript(context) ?: return null
        val consumedTokens = transcript.tokenCount()

        LocalClockQuery.parse(transcript)?.let { fact ->
            return RuleMatch(
                confidence = 1.0f,
                intent = fact,
                entities = emptyList(),
                consumedTokens = consumedTokens,
                diagnostics = "Resolved exact device clock query"
            )
        }

        // Relative day/time expressions (e.g., "today at 5pm").
        val parser = TemporalExpressionParser()
        val parseResult = parser.parse(transcript)
        val entity = when (parseResult) {
            is TemporalParseResult.Parsed ->
                TimeEntity(parseResult.value, transcript, 0.98f)
            is TemporalParseResult.Incomplete ->
                UnresolvedTimeEntity(transcript, parseResult.missingField, 0.98f)
            is TemporalParseResult.Invalid -> return null
        }
        
        return RuleMatch(
            confidence = 0.98f,
            entities = listOf(entity),
            consumedTokens = consumedTokens,
            diagnostics = "Extracted time $entity"
        )
    }

    private fun transcript(context: InterpretationContext): String? =
        (context.observation.payload as? SpeechRecognizedPayload)
            ?.transcript
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    private fun String.tokenCount(): Int =
        trim().split(Regex("\\s+")).count { it.isNotBlank() }

}
