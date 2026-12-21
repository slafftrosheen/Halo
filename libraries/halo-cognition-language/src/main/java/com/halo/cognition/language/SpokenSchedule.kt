package com.halo.cognition.language

import java.time.LocalTime

/** Calendar words and numeric wall clocks only. The caller owns the date, zone, intent and approval. */
data class SpokenSchedule(val title: String, val tomorrow: Boolean, val clock: LocalTime?, val reminder: Boolean) {
    val canonical: String? get() = clock?.let { (if (tomorrow) "tomorrow" else "today") + " at $it" }

    companion object {
        private val prefix = Regex("""^(?:напомни(?: мне)?|remind me(?: to)?|atgādini(?: man)?|przypomnij(?: mi)?)\s+""", RegexOption.IGNORE_CASE)
        private val suffix = Regex("""^(.+?)[,\s]+(today|tomorrow|завтра|сегодня|rīt|šodien|jutro|dzisiaj|dziś)\s+(?:at|в|plkst\.?|o)\s+([0-9:]+)(?:\s*(am|pm))?$""", RegexOption.IGNORE_CASE)
        private val digits = Regex("""(\d{1,2})(?::(\d{2}))?""")

        fun parse(text: String): SpokenSchedule? {
            val words = text.trim().trimEnd('.', '?', '!', '…').replace(Regex("""\s+"""), " ")
            val reminder = prefix.containsMatchIn(words)
            val (title, day, value, meridiem) = suffix.matchEntire(words.replaceFirst(prefix, ""))?.destructured ?: return null
            val tomorrow = day.lowercase() in setOf("завтра", "tomorrow", "rīt", "jutro")
            val clock = digits.matchEntire(value)?.let {
                var hour = it.groupValues[1].toInt()
                val minute = it.groupValues[2].toIntOrNull() ?: 0
                if (meridiem.isNotEmpty()) {
                    if (hour !in 1..12) return@let null
                    hour = hour % 12 + if (meridiem.equals("pm", true)) 12 else 0
                } else if (day.equals("today", true) && ':' !in value && hour in 1..12) return@let null
                if (hour in 0..23 && minute in 0..59) LocalTime.of(hour, minute) else null
            }
            return SpokenSchedule(title.trim(), tomorrow, clock, reminder)
        }
    }
}
