package com.halo.app.ui.screens.home

import android.app.Application
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import com.halo.app.R
import com.halo.cognition.language.ConversationSemantics
import com.halo.cognition.language.HaloRequest
import com.halo.cognition.language.HaloRequests
import com.halo.cognition.language.HaloToolLanguage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class HomeLocalActionsTest {
    private val owners = mapOf(
        HaloRequest.CALCULATE to "halo_calc_evaluate",
        HaloRequest.CONVERT to "halo_calc_convert",
        HaloRequest.OUTLINE to "halo_measure_outline",
        HaloRequest.PLANNER to "halo_organizer_query",
        HaloRequest.CLOCKS to "halo_clock_query",
        HaloRequest.FOCUS to "halo_focus_status",
        HaloRequest.RECORD to "halo_record_status",
        HaloRequest.LIBRARY to "halo_search_notebook",
        HaloRequest.MAPS to "halo_maps_saved_places",
        HaloRequest.STUDY_SESSIONS to "halo_study_sessions",
        HaloRequest.ROUTINES to "halo_routines_list",
        HaloRequest.PAGES to "halo_page_list",
        HaloRequest.MEMORIES to "halo_search_memory",
        HaloRequest.ARTICLES to "halo_source_query",
        HaloRequest.OUTPUT_VOICES to "halo_get_voice_configuration",
        HaloRequest.VOICES to "halo_speech_inventory",
        HaloRequest.PROVIDERS to "halo_provider_catalog",
    )

    @Test fun contextualHintUsesLocalDraftOrConfirmedReceiptOnly() {
        val confirmed = HomeToolResultReceipt("s", "halo_clock_query", HomeToolReceiptKind.CONFIRMED, 0)
        assertEquals("halo_clock_query", contextualLocalTool("", confirmed))
        assertNull(contextualLocalTool("", confirmed.copy(kind = HomeToolReceiptKind.UNVERIFIED)))
        assertEquals("halo_calc_evaluate", contextualLocalTool("Calculate 15% of 80", confirmed))
        assertNull(contextualLocalTool("an unrelated draft", confirmed))
    }

    @Test fun allLocalizedExamplesReachTheAdvertisedNativeOperationWithoutPriorContext() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val entries = HomeToolCatalog.descriptors.filter { it.action == HomeToolAction.LOCAL_DRAFT }
        assertEquals(owners.keys, entries.map { requireNotNull(it.examples).request }.toSet())
        for (locale in listOf("en", "lv", "pl", "ru")) {
            val resources = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(locale))
            }).resources
            for (entry in entries) {
                val examples = requireNotNull(entry.examples)
                assertTrue(examples.prompts.isNotEmpty())
                for (id in examples.prompts) {
                    val draft = resources.getString(id)
                    val context = "$locale ${entry.id} $draft"
                    assertTrue(context, examples.accepts(draft))
                    val read = requireNotNull(HaloToolLanguage.localRead(draft)) { context }
                    assertEquals(context, owners.getValue(read.kind), entry.toolIds.single())
                    assertEquals(context, read.kind, HaloRequests.match(draft))
                    assertEquals(context, read.kind.reason, ConversationSemantics.actionReason(draft))
                    assertEquals(context, HomeRequestKind.LOCAL_ACTION, homeRequestKind(draft))
                    when (id) {
                        R.string.local_tools_percent -> assertEquals(context, "15% of 80", read.topic)
                        R.string.local_tools_total -> assertEquals(context, "12.50 + 7.25", read.topic)
                        R.string.local_tools_expression -> assertEquals(context, "(24 + 6) / 3", read.topic)
                        R.string.local_tools_length -> assertEquals(context, "KM" to "M", read.units)
                        R.string.local_tools_time -> assertEquals(context, "H" to "MIN", read.units)
                        R.string.local_tools_temperature -> assertEquals(context, "C" to "F", read.units)
                        R.string.local_tools_area -> assertEquals(context, listOf(4.5, 3.0, 4.5, 3.0), read.wallMetres)
                        R.string.local_tools_perimeter -> assertEquals(context, listOf(5.0, 4.0, 5.0, 4.0), read.wallMetres)
                        R.string.local_tools_related -> assertTrue(context, read.related)
                        R.string.chat_shortcut_find_notes -> assertEquals(context, "NOTE", read.origin)
                        R.string.chat_shortcut_find_scans -> assertEquals(context, "SCAN", read.origin)
                        R.string.chat_shortcut_find_record -> assertEquals(context, "RECORD", read.origin)
                        R.string.chat_shortcut_find_canvas -> assertEquals(context, "CANVAS", read.origin)
                        R.string.chat_shortcut_find_studio -> assertEquals(context, "STUDIO", read.origin)
                        R.string.chat_shortcut_find_sheets -> assertEquals(context, "SHEETS", read.origin)
                        R.string.chat_shortcut_find_calculator -> assertEquals(context, "CALCULATOR", read.origin)
                        R.string.chat_shortcut_find_measure -> assertEquals(context, "MEASURE", read.origin)
                        R.string.chat_shortcut_find_translate -> assertEquals(context, "TRANSLATE", read.origin)
                        R.string.chat_shortcut_find_maps -> assertEquals(context, "MAPS", read.origin)
                        R.string.local_tools_find_model -> assertEquals(context, "whisper", read.topic)
                    }
                }
            }
        }
    }

    @Test fun unsupportedTranslationsOtherToolsAndFollowUpsCannotBecomeExamples() {
        val calculator = requireNotNull(homeLocalActions.single { it.id == "work.calculate" }.examples)
        assertFalse(calculator.accepts("Split that among 4 people"))
        val search = requireNotNull(homeLocalActions.single { it.id == "find.library" }.examples)
        assertFalse(search.accepts("Search there for ferries instead"))
        assertFalse(search.accepts("And in my scans?"))
        val units = requireNotNull(homeLocalActions.single { it.id == "work.convert" }.examples)
        for (text in listOf("Calculate 2 + 2", "Convert that to km", "Convert 5 kg to hours",
            "Convert 5 km to m then send it", "Answer from your model, convert 5 km to m"))
            assertFalse(text, units.accepts(text))
    }

    @Test fun searchPreviewsTheMatchingExampleAndHandlesAccentsAndSymbols() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val resources = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag("pl"))
        }).resources
        fun preview(id: String, query: String) =
            homeLocalActions.single { it.id == id }.catalogPreview(query) { resources.getString(it) }
        assertEquals(R.string.local_tools_list_voices, preview("phone.voices", "pokaz glosy"))
        assertEquals(R.string.local_tools_expression, preview("work.calculate", "+"))
        assertEquals(R.string.local_tools_find_model, preview("phone.recognition", "whisper"))
        assertNull(preview("phone.recognition", "halo_speech_inventory"))
    }
}
