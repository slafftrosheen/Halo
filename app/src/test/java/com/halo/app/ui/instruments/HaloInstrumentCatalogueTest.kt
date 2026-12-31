package com.halo.app.ui.instruments

import android.app.Application
import android.content.res.Configuration
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import com.halo.app.language.resolveUiText
import com.halo.app.ui.theme.HaloLookMotion
import java.util.Locale
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class HaloInstrumentCatalogueTest {
    private val resources get() = ApplicationProvider.getApplicationContext<Application>().resources

    @Test fun reviewUsesTheCurrentLocaleWithoutChangingTheCachedEnglishNames() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        for ((language, label) in listOf("pl" to "Sprawdź pomiar", "lv" to "Pārskatīt mērījumu", "en" to "Review measurement")) {
            val config = Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
            val local = app.createConfigurationContext(config).resources
            val review = HaloInstrumentCatalogue.entries(local, "measure").single { it.id == "measure.keep" }
            assertEquals(label, review.name)
            assertEquals(local.getString(com.halo.app.R.string.measure_review_guide), review.description)
            assertEquals(com.halo.app.R.drawable.halo_ic_review, review.icon)
            assertTrue(local.getString(com.halo.app.R.string.measure_review_action).length < label.length)
        }
    }

    @Test fun suppliedCatalogueResolvesEveryIconAndBilingualName() {
        val tools = mapOf("studio" to 38, "notes" to 33, "sheets" to 26, "canvas" to 27,
            "scan" to 17, "record" to 16, "planner" to 18, "study" to 17, "memory" to 13,
            "album" to 17, "vault" to 13, "coach" to 15, "maps" to 15, "calc" to 13,
            "translate" to 10, "measure" to 9, "focus" to 9)
        val specs = tools.flatMap { (tool, count) ->
            HaloInstrumentCatalogue.entries(resources, tool).also { assertEquals(tool, count, it.size) }
        }
        assertEquals(specs.size, specs.map(InstrumentSpec::id).toSet().size)
        assertTrue(specs.all { it.icon != 0 && it.russianName.isNotBlank() && it.isVisible(InstrumentLevel.PRO) })
        assertEquals(setOf("sheets.remove_duplicates", "album.share", "album.shared_sets", "maps.share_arrival",
            "scan.sign", "vault.share_a_copy"),
            specs.filter(InstrumentSpec::hardStop).map(InstrumentSpec::id).toSet())
        assertTrue(specs.single { it.id == "studio.brush" }.matches("кисть"))
        assertFalse(specs.single { it.id == "studio.lasso" }.isVisible(InstrumentLevel.EASY))
    }

    @Test fun allGuideLanguagesKeepBoundariesAndOldNamesSearchable() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val guide = resources.assets.open("toolshell/editor-labels.json").bufferedReader().use {
            org.json.JSONObject(it.readText())
        }
        val ids = guide.keys().asSequence().toSet()
        assertEquals(307, ids.size)
        fun specs(language: String): Map<String, InstrumentSpec> {
            val config = Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
            val local = app.createConfigurationContext(config).resources
            return ids.map { it.substringBefore('.') }.distinct().flatMap { tool ->
                HaloInstrumentCatalogue.entries(local, tool)
            }.associateBy { it.id }
        }
        val en = specs("en")
        assertEquals(ids, en.keys)
        for (locale in listOf("pl", "lv", "ru", "en")) {
            val local = specs(locale)
            assertEquals(ids, local.keys)
            local.forEach { (id, displayed) ->
                val base = en.getValue(id)
                val name = if (locale == "ru") displayed.russianName else displayed.name
                val help = if (locale == "ru") displayed.russianDescription else displayed.description
                assertTrue("$locale $id", name.isNotBlank() && help.isNotBlank() && name != help)
                if (locale == "lv" || locale == "pl")
                    assertEquals(id, guide.getJSONObject(id).getJSONArray(locale).getString(0), name)
                assertEquals(id, base.shortcut, displayed.shortcut)
                assertEquals(id, base.hardStop, displayed.hardStop)
                assertEquals(id, base.levels, displayed.levels)
                assertTrue(id, displayed.matches(base.name))
            }
            assertTrue(local.getValue("canvas.shape_builder").matches("laczenie ksztaltow"))
            assertTrue(local.getValue("canvas.shape_builder").matches("figuru apvienosana"))
            assertTrue(local.getValue("vault.key_backup_check").matches("key backup check"))
            assertTrue(local.getValue("notes.version_compare").matches("version compare"))
        }
    }

    @Test fun existingPinOrderAndUnboundToolsAreProtectedWhenReplacingOneSlot() {
        val old = listOf("stale", "two", "three")
        val bound = setOf("two", "three", "new")
        assertEquals(old, revisedInstrumentPins(old, "new", null, bound))
        assertEquals(old, revisedInstrumentPins(old, "private", "stale", bound))
        assertEquals(old, revisedInstrumentPins(old, "new", "missing", bound))
        assertEquals(old, revisedInstrumentPins(old, "two", "stale", bound))
        assertEquals(listOf("new", "two", "three"), revisedInstrumentPins(old, "new", "stale", bound))
        assertEquals(listOf("stale", "three"), revisedInstrumentPins(old, "two", null, bound))
    }

    @Test fun alternativeAndModifierShortcutsMatchOnlyTheRequestedKey() {
        val specs = HaloInstrumentCatalogue.entries(resources, "notes")
        val emphasis = specs.single { it.id == "notes.bold_italic_underline" }
        assertTrue(emphasis.matchesShortcut(key(KeyEvent.KEYCODE_I, KeyEvent.META_CTRL_ON)))
        assertFalse(emphasis.matchesShortcut(key(KeyEvent.KEYCODE_I, 0)))
        assertFalse(emphasis.matchesShortcut(key(KeyEvent.KEYCODE_I, KeyEvent.META_CTRL_ON or KeyEvent.META_SHIFT_ON)))
        val styles = specs.single { it.id == "notes.paragraph_styles" }
        assertTrue(styles.matchesShortcut(key(KeyEvent.KEYCODE_3, KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_ON)))
    }

    @Test fun reducedMotionUsesOneFadeDuration() {
        assertEquals(360, HaloInstrumentMotion.duration(HaloInstrumentMotion.CALM, HaloLookMotion.FULL))
        assertEquals(468, HaloInstrumentMotion.duration(HaloInstrumentMotion.CALM, HaloLookMotion.GENTLE))
        assertEquals(150, HaloInstrumentMotion.duration(HaloInstrumentMotion.QUICK, HaloLookMotion.STILL))
        assertEquals(150, HaloInstrumentMotion.duration(HaloInstrumentMotion.CALM, HaloLookMotion.STILL))
    }

    @Test fun russianScreensLocalizeReportPlannerAndInstrumentCopyWithFormatting() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val russian = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("ru"))
        }).resources
        assertEquals("На этой неделе", resolveUiText(russian, "This week"))
        assertEquals("Что включить в отчёт", resolveUiText(russian, "What goes in your day"))
        assertEquals("Вид на месяц", resolveUiText(russian, "Month view"))
        assertEquals("Задание с подсказками", resolveUiText(russian, "Guided task"))
        assertEquals("Карта: страниц 4, связей 3", resolveUiText(russian, "Map of %1\$d pages and %2\$d links", 4, 3))
        assertEquals("Допуск 20%", resolveUiText(russian, "Tolerance %1\$d%%", 20))
        val magicWand = HaloInstrumentCatalogue.entries(russian, "studio").single { it.id == "studio.magic_wand" }
        assertTrue(resolveUiText(russian, magicWand.parameters).contains("Допуск"))
    }

    private fun key(code: Int, modifiers: Int) = KeyEvent(0, 0, KeyEvent.ACTION_DOWN, code, 0, modifiers)

    @Test fun actionOnlyEntriesHaveExplicitArtworkAndSheetsMatchesTheDock() {
        val raw = resources.assets.open("toolshell/instruments-12.json").bufferedReader().use {
            org.json.JSONObject(it.readText()).getJSONArray("instruments")
        }
        val baseline = listOf(com.halo.app.R.raw.halo_instruments, com.halo.app.R.raw.halo_instruments_11)
            .flatMap { asset ->
                val tools = resources.openRawResource(asset).bufferedReader().use {
                    org.json.JSONObject(it.readText()).getJSONObject("tools")
                }
                tools.keys().asSequence().flatMap { tool ->
                    val rows = tools.getJSONObject(tool).getJSONArray("instruments")
                    (0 until rows.length()).map { rows.getJSONObject(it).getString("id") }.asSequence()
                }.toList()
            }.toSet()
        val additions = (0 until raw.length()).map {
            raw.getJSONObject(it).getString("id").replace("lock.", "vault.").replace('-', '_')
        }.filterNot { it in baseline }
        assertEquals(117, additions.size)
        additions.forEach { id ->
            val spec = HaloInstrumentCatalogue.entries(resources, id.substringBefore('.')).single { it.id == id }
            assertNotNull(id, instrumentArtwork(id))
            assertEquals(id, requireNotNull(instrumentArtwork(id)), spec.icon)
            assertNotEquals(id, com.halo.app.R.drawable.halo_ic_find_replace, spec.icon)
        }
        val sheets = HaloInstrumentCatalogue.entries(resources, "sheets").associateBy { it.id }
        assertEquals(com.halo.app.R.drawable.halo_control_chart, sheets.getValue("sheets.charts").icon)
        assertEquals(com.halo.app.R.drawable.halo_control_formula, sheets.getValue("sheets.formula_bar").icon)
    }
}
