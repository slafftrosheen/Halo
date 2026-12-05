package com.halo.runtime.cognition.facts

import com.halo.cognition.language.CurrentDateIntent
import com.halo.cognition.language.CurrentTimeIntent
import com.halo.cognition.language.SystemFactIntent
import java.time.Clock
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

data class RuntimeFactResult(val text: String)

interface RuntimeFactResolver {
    suspend fun resolve(intent: SystemFactIntent): RuntimeFactResult?
}

class DefaultRuntimeFactResolver(
    private val clock: Clock = Clock.systemUTC(),
    private val zoneId: ZoneId? = null,
    private val locale: () -> Locale = Locale::getDefault,
) : RuntimeFactResolver {
    override suspend fun resolve(intent: SystemFactIntent): RuntimeFactResult {
        val now = ZonedDateTime.ofInstant(clock.instant(), zoneId ?: ZoneId.systemDefault())
        val language = locale()
        val formatter = when (intent) {
            CurrentTimeIntent -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)
            CurrentDateIntent -> DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)
        }
        val value = now.format(formatter.withLocale(language)).trimEnd('.')
        val text = when (intent) {
            CurrentTimeIntent -> when (language.language) {
                "lv" -> "Tagad ir plkst. $value."
                "ru" -> "Сейчас $value."
                "pl" -> "Jest godzina $value."
                else -> "It is $value."
            }
            CurrentDateIntent -> when (language.language) {
                "lv" -> "Šodien ir $value."
                "ru" -> "Сегодня $value."
                "pl" -> "Dzisiaj jest $value."
                else -> "Today is $value."
            }
        }
        return RuntimeFactResult(text)
    }
}
