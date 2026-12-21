package com.halo.app.ui.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsSearchIndexTest {
    private val rows = searchableSettings.map { SettingResult(it, "", "") }
    private fun routes(query: String) = matchingSettings(rows, query).map { it.setting.route }

    @Test fun browsingIsOrderedUniqueAndLimitedToProvidedEntries() {
        assertEquals(searchableSettings.map { it.route }.distinct(), routes("  "))
        assertEquals(SettingsSection.entries, rows.map { it.setting.section }.distinct())
        assertTrue(matchingSettings(rows.filterNot { it.setting.route == "skills" }, "skills").isEmpty())
        assertTrue(routes("?!").isEmpty())
        assertTrue(routes("Gemma unrelated").isEmpty())
    }

    @Test fun everydayTermsLeadToTheSpecificSetupScreen() {
        val local = "settings/intelligence/on-device"
        val provider = "settings/intelligence/providers"
        for ((query, route) in listOf(
            "How do I download Gemma 4?" to local, "gemma 4 E2B" to local, "local AI" to local,
            "OpenRouter API key" to provider, "open router" to provider, "cloud requests failed" to "ai_settings",
            "Connection or provider error" to "ai_settings", "Hugging Face sign in" to local,
            "download Whisper" to "settings/voice/input", "read aloud" to "settings/voice/output",
            "lejupieladet modelus" to local, "pobierz modele" to local, "скачать модели" to local,
            "polaczenie" to "ai_settings", "родитель" to "family",
        )) assertEquals(query, route, routes(query).firstOrNull())
    }

    @Test fun titleOutranksDescriptionAndAliases() {
        val candidates = listOf(rows[0], rows[1].copy(detail = "Local voice"), rows[2].copy(title = "Local"))
        assertEquals(candidates.reversed(), matchingSettings(candidates, "local"))
    }
}
