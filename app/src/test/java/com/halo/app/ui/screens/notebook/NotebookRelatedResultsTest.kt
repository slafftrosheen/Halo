package com.halo.app.ui.screens.notebook

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.providers.litert.models.LiteRtModelCatalog
import com.halo.runtime.cognition.workload.SemanticReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class NotebookRelatedResultsTest {
    @get:Rule val compose = createComposeRule()

    private val source = LocalSearchSourceChoice("note:one", "Travel list")
    private val hit = SemanticReference(source.id, "1", "personal", 0, "Take the ferry", "Notebook:one", .9)
    private val opened = mutableListOf<String>()
    private val field get() = compose.onNode(hasSetTextAction())
    private val find get() = compose.onNodeWithText("Find related content")

    private fun show(search: suspend (String) -> List<SemanticReference>) {
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                NotebookRelatedResults(listOf(source), setOf(source.id), search, { opened += it }, manage = {})
            }
        }
    }

    @Test fun onlyExplicitSubmitSearchesAndOnlyAnApprovedResultOpens() {
        val calls = mutableListOf<String>()
        show { term ->
            calls += term
            listOf(hit.copy(sourceId = "note:hidden", excerpt = "Restricted"),
                hit, hit.copy(excerpt = "Repeated"))
        }
        find.assertIsNotEnabled()
        field.performTextInput("   ")
        find.assertIsNotEnabled()
        field.performTextReplacement("  ferry  ")
        compose.mainClock.advanceTimeBy(600)
        assertTrue(calls.isEmpty())
        find.assertHeightIsAtLeast(48.dp)
        field.performImeAction()
        compose.onNodeWithText("Matching sources · 1").assertIsDisplayed()
        assertEquals(listOf("ferry"), calls)
        compose.onNodeWithText("Restricted").assertDoesNotExist()
        compose.onNodeWithText("Repeated").assertDoesNotExist()
        assertTrue(opened.isEmpty())
        compose.onNodeWithText(source.title).assertHasClickAction().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(source.id), opened)
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText(source.title).assertDoesNotExist()
        find.assertIsNotEnabled()
        assertEquals(1, calls.size)
    }

    @Test fun scopeListsApprovedTitlesAndClearsExcerptsWhenTheSourceIsWithdrawn() {
        val sources = mutableStateOf(listOf(source, LocalSearchSourceChoice("note:other", "Other title")))
        val draft = mutableStateOf("ferry")
        var calls = 0
        compose.setContent {
            HostlessHaloTheme {
                NotebookRelatedResults(sources.value, setOf(source.id), search = { calls++; listOf(hit) },
                    open = { opened += it }, manage = {}, queryState = draft)
            }
        }
        compose.onNodeWithText("Selected sources · 1").performClick()
        compose.onNodeWithText(source.title).assertIsDisplayed()
        compose.onNodeWithText("Other title").assertDoesNotExist()
        assertEquals(0, calls)
        find.performClick()
        compose.onNodeWithText(hit.excerpt).assertIsDisplayed()
        compose.runOnIdle { sources.value = sources.value.drop(1) }
        compose.onNodeWithText(hit.excerpt).assertDoesNotExist()
        compose.onNodeWithText(source.title).assertDoesNotExist()
        compose.onNodeWithText("The selected sources are unavailable.", substring = true).assertExists()
        find.assertIsNotEnabled()
        field.assertTextContains("ferry")
        assertEquals(1, calls)
        assertTrue(opened.isEmpty())
    }

    @Test fun passagesExpandWithoutOpeningTheSourceOrMixingRevisions() {
        show {
            listOf(hit, hit.copy(offset = 900, excerpt = "Bring a bicycle"),
                hit.copy(sourceVersion = "outdated", excerpt = "Earlier draft"),
                hit.copy(workspace = "other", excerpt = "Other workspace"),
                hit.copy(offset = 1800, excerpt = "Bring a bicycle"))
        }
        field.performTextInput("ferry")
        find.performClick()
        compose.onNodeWithText("Bring a bicycle").assertDoesNotExist()
        compose.onNodeWithText("Read matching passages (2)").performScrollTo().performClick()
        compose.onNodeWithText("Bring a bicycle").assertExists()
        compose.onNodeWithText("Earlier draft").assertDoesNotExist()
        compose.onNodeWithText("Other workspace").assertDoesNotExist()
        compose.onNodeWithText("Show less").performScrollTo().performClick()
        compose.onNodeWithText("Bring a bicycle").assertDoesNotExist()
        assertTrue(opened.isEmpty())
    }

    @Test fun textSearchFallbackRequiresATapAndDoesNotTruncateLongQueries() {
        val searches = mutableListOf<String?>()
        compose.setContent {
            HostlessHaloTheme {
                NotebookRelatedResults(listOf(source), setOf(source.id), search = { emptyList() },
                    open = {}, manage = {}, librarySearch = { searches += it })
            }
        }
        field.performTextInput("  ferry  ")
        find.performClick()
        assertTrue(searches.isEmpty())
        compose.onNodeWithText("Search these words in Library").performScrollTo().performClick()
        assertEquals(listOf("ferry"), searches)
        field.performTextReplacement("x".repeat(501))
        find.performClick()
        compose.onNodeWithText("Open Library text search").performScrollTo().performClick()
        assertEquals(listOf("ferry", null), searches)
    }

    @Test fun selectedOnlyAndTypeFiltersCanBeClearedAtLargeText() {
        val choices = listOf(source, LocalSearchSourceChoice("canvas:board", "Travel map"))
        val selected = setOf(source.id)
        val filters = mutableStateOf(RelatedSourceFilters())
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RelatedSourceControls(choices, selected, filters.value, filters.value.applyTo(choices, selected).size,
                        enabled = true, edit = { filters.value = it })
                }
            }
        }
        compose.onNodeWithText("Selected only").performScrollTo().performClick()
        compose.onNodeWithText("Canvases").performScrollTo().performClick()
        compose.onNodeWithText("No sources match these filters.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Clear filter").performScrollTo().performClick()
        assertEquals(RelatedSourceFilters(), filters.value)
        assertEquals(2, filters.value.applyTo(choices, selected).size)
    }

    @Test fun editsAndStopCancelWorkAndDiscardLateAnswersEvenForTheSameQuery() {
        var cancelled = 0
        var attempts = 0
        show {
            if (++attempts == 3) listOf(hit)
            else try {
                awaitCancellation()
            } catch (_: CancellationException) {
                cancelled++
                // A provider can finish after cancellation. Its old result must stay hidden.
                listOf(hit.copy(excerpt = "Late answer"))
            }
        }
        field.performTextInput("ferry")
        find.performClick()
        compose.onNodeWithText("Working locally…").assertIsDisplayed()
        field.performTextReplacement("bus")
        compose.onNodeWithText("Stop").assertDoesNotExist()
        compose.onNodeWithText("Late answer").assertDoesNotExist()
        field.performTextReplacement("ferry")
        find.performClick()
        compose.onNodeWithText("Stop").assertHeightIsAtLeast(48.dp).performClick()
        find.assertIsEnabled()
        compose.onNodeWithText("Late answer").assertDoesNotExist()
        assertEquals(2, cancelled)
        find.performClick()
        compose.onNodeWithText(hit.excerpt).assertIsDisplayed()
        assertTrue(opened.isEmpty())
    }

    @Test fun emptyResponseIsDistinctFromBlankTextAndFailureCanBeRetried() {
        var attempts = 0
        show {
            when (++attempts) {
                1 -> emptyList()
                2 -> error("sensitive/path.txt")
                else -> listOf(hit)
            }
        }
        val empty = compose.onNodeWithText("No matches found.", substring = true)
        empty.assertDoesNotExist()
        field.performTextInput("ferry")
        find.performClick()
        empty.assertIsDisplayed()
        field.performTextReplacement("boat")
        empty.assertDoesNotExist()
        find.performClick()
        compose.onNodeWithText("sensitive/path.txt", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Try again").performClick()
        compose.onNodeWithText(hit.excerpt).assertIsDisplayed()
        assertEquals(3, attempts)
    }

    @Test fun missingModelOffersSetupOrLibrarySearchWithoutPreparingAnything() {
        var browsed = 0
        var fallback = 0
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RelatedModelSetup(emptyList(), null, inventoryFailed = false, busy = false, replacingIndex = false,
                        browse = { browsed++ }, prepare = { fail("Unexpected model preparation") }, clearStatus = {},
                        librarySearch = { fallback++ })
                }
            }
        }
        compose.onNodeWithText("EmbeddingGemma 2 270M").assertExists()
        compose.onNodeWithText("Text only in notes", substring = true).assertExists()
        compose.onNodeWithText("EmbeddingGemma 2 740M").assertExists()
        compose.onNodeWithText("frames from short videos", substring = true).assertExists()
        compose.onNodeWithText("You choose which sources", substring = true).assertExists()
        compose.onNodeWithText("Use for local search").assertDoesNotExist()
        field.assertDoesNotExist()
        compose.onNodeWithText("Open Library text search").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, fallback)
        assertEquals(0, browsed)
        compose.onNodeWithText("Browse on-device models").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, browsed)
    }

    @Test fun changingModelRequiresExplicitPreparationAfterTheIndexWarning() {
        val text = LiteRtModelCatalog.EMBEDDINGGEMMA2_TEXT_270M.id
        val media = LiteRtModelCatalog.EMBEDDINGGEMMA2_740M.id
        val prepared = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RelatedModelSetup(listOf(media, text), media, inventoryFailed = false, busy = false, replacingIndex = true,
                        browse = {}, prepare = { prepared += it }, clearStatus = {})
                }
            }
        }
        compose.onNodeWithText("Use for local search").assertDoesNotExist()
        compose.onNodeWithText("EmbeddingGemma 2 270M").performScrollTo().performClick()
        compose.onNodeWithText("Changing models clears the index.", substring = true).assertExists()
        assertTrue(prepared.isEmpty())
        compose.onNodeWithText("Use for local search").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(text), prepared)
    }

    @Test fun sourceFilterHasAnExplicitWayOutAndConsentRequiresCompatibleSelections() {
        val filter = mutableStateOf("absent")
        val count = mutableStateOf(0)
        val compatible = mutableStateOf(false)
        var builds = 0
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RelatedSourceFilter(filter.value, filter.value.isNotEmpty(), enabled = true) { filter.value = it }
                    RelatedSourceConsent(count.value, changed = true, compatible = compatible.value,
                        resetContext = false, build = { builds++ })
                }
            }
        }
        val empty = compose.onNodeWithText("No source titles match this filter.")
        empty.assertExists()
        compose.onNodeWithText("Clear filter").assertHeightIsAtLeast(48.dp).performClick()
        empty.assertDoesNotExist()
        assertEquals("", filter.value)
        val allow = compose.onNodeWithText("Allow and build index")
        allow.assertIsNotEnabled()
        compose.runOnIdle { count.value = 2 }
        compose.onNodeWithText("Selected · 2 of 64").assertExists()
        allow.assertIsNotEnabled()
        compose.runOnIdle { compatible.value = true }
        compose.runOnIdle { count.value = 65 }
        allow.assertIsNotEnabled()
        compose.runOnIdle { count.value = 64 }
        allow.assertIsEnabled()
        compose.onNodeWithText("only selected sources on this phone.", substring = true).assertExists()
        assertEquals(0, builds)
        allow.performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, builds)
    }

    @Test fun manageCancelsSearchWithoutForgettingOrAutomaticallyResubmittingTheQuery() {
        val managing = mutableStateOf(false)
        val draft = mutableStateOf("")
        var cancelled = false
        var calls = 0
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                if (!managing.value) NotebookRelatedResults(listOf(source), setOf(source.id), search = {
                    calls++
                    try { awaitCancellation() } finally { cancelled = true }
                }, open = {}, manage = { managing.value = true }, queryState = draft)
            }
        }
        compose.onNodeWithText("Selected sources · 1").assertExists()
        field.performTextInput("ferry")
        find.performClick()
        compose.onNodeWithText("Working locally…").assertExists()
        compose.onNodeWithText("Manage").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle {
            assertTrue(cancelled)
            managing.value = false
        }
        field.assertTextContains("ferry")
        find.assertIsEnabled()
        assertEquals(1, calls)
    }
}
