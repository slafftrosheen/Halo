package com.halo.cognition.language

import java.util.Locale

/** Exact questions answered from the device clock through the runtime fact resolver. */
object LocalClockQuery {
    private val spaces = Regex("[\\s\\u00A0]+")
    private val time = Regex(
        "(?:what(?:'s| is)?(?: the)? time|what time is it|what time do we have|current time)",
    )
    private val date = Regex(
        "(?:what(?:'s| is)?(?: the)? date|what date is it|what(?:'s| is)? today(?:'s)? date|what day is it|current date)",
    )
    private val timeForms = setOf("time", "the time", "cik pulkstenis", "cik ir pulkstenis", "cik tagad ir pulkstenis",
        "который час", "сколько времени", "сколько сейчас времени", "która godzina", "która jest godzina")
    private val dateForms = setOf("date", "the date", "today's date", "kāds šodien datums", "kāds šodien ir datums",
        "kāda šodien ir diena", "какое сегодня число", "какая сегодня дата", "какой сегодня день",
        "jaka jest dzisiaj data", "jaki dziś dzień", "jaki dzisiaj dzień")

    fun parse(text: String): SystemFactIntent? {
        val command = ConversationSemantics.commandText(text).lowercase(Locale.ROOT)
            .replace('’', '\'').replace(spaces, " ")
        return when {
            command in timeForms || time.matches(command) -> CurrentTimeIntent
            command in dateForms || date.matches(command) -> CurrentDateIntent
            else -> null
        }
    }
}
