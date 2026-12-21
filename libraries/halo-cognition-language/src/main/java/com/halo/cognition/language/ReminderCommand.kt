package com.halo.cognition.language

/** Split explicit reminder requests for both keyboard routing and final speech interpretation.
 * The interpretation owner still validates time and requests any missing information. */
object ReminderCommand {
    private val spaces = Regex("""\s+""")
    private val pause = Regex("""\s*[,;]\s*(?=(?:today|tomorrow|tonight|at|in)\b)""", RegexOption.IGNORE_CASE)
    private val period = Regex("""([ap])\.\s*m\b\.?""", RegexOption.IGNORE_CASE)
    private val patterns = listOf(
        """^(?:remind me|set (?:a )?reminder(?: for)?) (?<time>(?:today|tomorrow|tonight|at|in)\b.*?) to (?<message>.+)$""",
        """^(?:remind me to|set (?:a )?reminder (?:to|for)) (?<message>.+) (?<time>at .+ (?:today|tomorrow|tonight))$""",
        // Prefer a named date over an earlier preposition in the message, e.g. "meet at home tomorrow at ten".
        """^(?:remind me to|set (?:a )?reminder (?:to|for)) (?<message>.+?) (?<time>(?:today|tomorrow|tonight)(?: .+)?)$""",
        """^(?:remind me to|set (?:a )?reminder (?:to|for)) (?<message>.+?)(?: (?<time>(?:at|in) .+))?$""",
        """^reminder (?<time>(?:today|tomorrow|tonight|at|in)\b.*?):(?!\d)\s*(?<message>.+)$""",
    ).map { Regex(it, RegexOption.IGNORE_CASE) }

    fun parse(text: String): ReminderEntity? {
        if ('\u001F' in text) return null // Reserved by the structured reminder payload.
        val input = text.trim().trimEnd('.', '!', '?', '…').replace(spaces, " ").replace(pause, " ")
        SpokenSchedule.parse(input)?.takeIf { it.reminder && !input.startsWith("remind me", true) }?.let {
            return ReminderEntity(it.title, it.canonical, 0.99f)
        }
        val parsed = patterns.firstNotNullOfOrNull { it.matchEntire(input) } ?: return null
        val message = parsed.groups["message"]?.value?.trim(' ', ',', ':', ';')?.takeIf { it.isNotBlank() } ?: return null
        val time = parsed.groups["time"]?.value?.trim(' ', ',', ':', ';')?.takeIf { it.isNotBlank() }
            ?.replace(period) { it.groupValues[1] + "m" }
        return ReminderEntity(message, time, 0.99f)
    }
}
