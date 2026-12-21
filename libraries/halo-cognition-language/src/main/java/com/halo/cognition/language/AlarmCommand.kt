package com.halo.cognition.language

/** Shared by interpretation and dispatch. Repeat days follow the Clock contract, Sunday = 1. */
data class AlarmCommand(val expression: String, val repeatDays: List<Int>) {
    companion object {
        private const val REPEAT = "daily|every day|every morning|weekdays|weekends|every weekday|every weekend"
        private val request = Regex(
            """^(?:(?:set|create|add) (?:an? )?(?:($REPEAT) )?alarm(?: for| at)?|alarm for|wake me(?: up)? at) (.+)$""")
        private val suffix = Regex("""^(.+?)(?:,\s*|\s+)(?:on )?($REPEAT)$""")
        private val prefix = Regex("""^($REPEAT) (?:at )?(.+)$""")
        private val separator = Regex("""(?<=\d)\s*;\s*(?=\d{2}(?:\s|[ap]|$))""")
        private val spaces = Regex("""\s+""")

        fun parse(text: String): AlarmCommand? {
            if (text.length !in 5..200 || ConversationSemantics.answerFromModel(text)) return null
            val command = ConversationSemantics.commandText(text).lowercase().replace(spaces, " ")
            val match = request.matchEntire(command) ?: return null
            var time = match.groupValues[2]
            var frequency = match.groupValues[1]
            if (frequency.isEmpty()) {
                suffix.matchEntire(time)?.let {
                    time = it.groupValues[1].trim()
                    frequency = it.groupValues[2]
                } ?: prefix.matchEntire(time)?.let {
                    frequency = it.groupValues[1]
                    time = it.groupValues[2].trim()
                }
            }
            val days = when (frequency) {
                "" -> emptyList()
                "weekdays", "every weekday" -> (2..6).toList()
                "weekends", "every weekend" -> listOf(1, 7)
                else -> (1..7).toList()
            }
            val clock = time.replace(separator, ":").replace("a.m.", "am").replace("p.m.", "pm")
                .removeSuffix(".").replace("a.m", "am").replace("p.m", "pm")
            return AlarmCommand(clock, days)
        }
    }

    /** A clarification may have supplied the time after the original request. Keep the original repeat choice. */
    fun arguments(resolved: TemporalValue.TimeOfDay? = null): Map<String, Any>? {
        val value = resolved ?: (TemporalExpressionParser().parse(expression) as? TemporalParseResult.Parsed)
            ?.value as? TemporalValue.TimeOfDay ?: return null
        if (repeatDays.isNotEmpty() && value.dayRelation != null) return null
        val day = value.dayRelation?.name?.lowercase()?.plus(" at ").orEmpty()
        return buildMap {
            put("timeExpression", day + value.time.toString())
            if (repeatDays.isNotEmpty()) put("repeatDays", repeatDays)
        }
    }
}
