package com.halo.runtime.cognition.facts

import com.halo.cognition.language.CurrentDateIntent
import com.halo.cognition.language.CurrentTimeIntent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

class RuntimeFactResolverTest {
    @Test fun clockUsesTheRequestedZoneAndCurrentAppLanguageAcrossMidnight() = runTest {
        val clock = Clock.fixed(Instant.parse("2026-12-05T23:30:00Z"), ZoneOffset.UTC)
        var language = Locale.forLanguageTag("lv")
        val resolver = DefaultRuntimeFactResolver(clock, ZoneId.of("Europe/Riga")) { language }
        val cases = listOf(
            Triple("lv", "Tagad ir plkst.", "Šodien ir "),
            Triple("ru", "Сейчас ", "Сегодня "),
            Triple("pl", "Jest godzina ", "Dzisiaj jest "),
            Triple("en-GB", "It is ", "Today is "),
        )
        for ((tag, timePrefix, datePrefix) in cases) {
            language = Locale.forLanguageTag(tag)
            val time = resolver.resolve(CurrentTimeIntent).text
            val date = resolver.resolve(CurrentDateIntent).text
            assertTrue(time, time.startsWith(timePrefix))
            assertTrue(time, Regex("\\b0?1:30\\b").containsMatchIn(time))
            assertTrue(date, date.startsWith(datePrefix))
            assertTrue(date, Regex("\\b6\\b").containsMatchIn(date))
            assertFalse(date, date.endsWith(".."))
        }
        assertTrue(DefaultRuntimeFactResolver(clock, ZoneOffset.UTC) { Locale.UK }
            .resolve(CurrentTimeIntent).text.contains("23:30"))
    }
}
