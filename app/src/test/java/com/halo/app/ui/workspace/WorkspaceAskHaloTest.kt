package com.halo.app.ui.workspace

import android.app.Application
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.R
import com.halo.app.ai.IntentQualificationFixture
import com.halo.app.ui.screens.home.ComposerDraftStore
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.app.ui.toolkit.layoutSearchDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class WorkspaceAskHaloTest {
    @get:Rule val compose = createComposeRule()

    @Test fun existingSourcesRequireTheExactTextAndReviewedRevision() {
        assertTrue(matchesToolSource("Place", "Place", null, "4"))
        assertFalse(matchesToolSource("Place", "Private notes", null, "4"))
        assertFalse(matchesToolSource(" ", " ", "2", "2"))
        assertTrue(matchesToolSource("A,B\n3,5", "A,B\n3,5", "7", "7"))
        assertFalse(matchesToolSource("A,B\n3,5", "A,B\n3,5", "7", "8"))
        assertFalse(matchesToolSource("A,B\n3,5", "A,B\n3,5", "7", "7:attachment"))
    }

    @Test fun largeSheetPreviewKeepsAllRowsAndNeverSplitsSurrogatePairs() {
        val source = "A".repeat(1999) + "😀" + "B".repeat(5000) + "\n" + "3,4\n".repeat(1600)
        val parts = askPreviewParts(source)
        assertEquals(source, parts.joinToString(""))
        assertTrue(parts.all { it.length in 1..2000 && !it.first().isLowSurrogate() && !it.last().isHighSurrogate() })
    }

    @Test fun toolOriginsDistinguishDirectSavesFromReviewedDraftsWithoutContent() {
        assertEquals("halo-ask-measure", ToolNoteOrigin.MEASURE.sourceId(asked = true))
        assertEquals("halo-translate", ToolNoteOrigin.TRANSLATE.sourceId(asked = false))
        assertEquals(ToolNoteOrigin.entries.size * 2, ToolNoteOrigin.entries.flatMap {
            listOf(it.sourceId(true), it.sourceId(false))
        }.distinct().size)
    }

    @Test fun savedPlaceReviewShowsScopeBeforePreparingAndOnlyPresentsTheName() {
        var prepared = 0
        compose.setContent {
            HostlessHaloTheme {
                WorkspaceAskReview("Saved place", "Central Park", "What should I check?", append = false,
                    saved = true, ready = true, busy = false, failure = 0,
                    notice = androidx.compose.ui.res.stringResource(R.string.ask_more_place_scope),
                    dismiss = {}, confirm = { prepared++ })
            }
        }
        compose.layoutSearchDialog()
        compose.onNodeWithText("Map coordinates stay on this device.", substring = true).assertExists()
        compose.onNodeWithText("Central Park").assertExists()
        compose.onNodeWithText("Save and draft").assertDoesNotExist()
        assertEquals(0, prepared)
        compose.onNodeWithText("Prepare draft").performClick()
        assertEquals(1, prepared)
    }

    @Test fun reviewedQuestionAppendsOnceWithoutReplacingOrReplayingDraft() = runBlocking {
        val store = ComposerDraftStore(IntentQualificationFixture.MemoryStorage(), this, Dispatchers.Unconfined)
        store.load("one")
        store.save("one", "Already typed").join()
        val draft = WorkspaceAskDraft("one", checkNotNull(store.current("one")), "Check my calculation")
        assertTrue(draft.append)
        assertFalse(draft.ready(store, "two"))
        assertTrue(runCatching { draft.commit(store, "two") }.isFailure)
        assertEquals("Already typed", store.current("one")?.text)
        draft.commit(store, "one")
        assertEquals("Already typed\n\nCheck my calculation", store.current("one")?.text)
        assertTrue(runCatching { draft.commit(store, "one") }.isFailure)
        assertNull(store.current("two"))
    }

    @Test fun editThenUndoAndOversizedEditorBothRequireFreshReview() = runBlocking {
        val store = ComposerDraftStore(IntentQualificationFixture.MemoryStorage(), this, Dispatchers.Unconfined)
        store.load("one")
        val draft = WorkspaceAskDraft("one", checkNotNull(store.current("one")), "Explain this")
        assertFalse(draft.append)
        assertTrue(draft.ready(store, "one"))
        store.save("one", "changed").join()
        store.save("one", "").join()
        assertFalse(draft.ready(store, "one"))
        store.save("one", "x".repeat(99_998)).join()
        val full = WorkspaceAskDraft("one", checkNotNull(store.current("one")), "Explain this")
        assertFalse(full.ready(store, "one"))
        assertEquals(99_998, store.current("one")?.text?.length)
    }

    @Test fun sourceAndQuestionAreSeparateAndOnlyExplicitConfirmationCanProceed() {
        var prepared = 0
        var cancelled = 0
        var blocked by mutableStateOf(true)
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.25f) {
                WorkspaceAskReview("Translation", "Reviewed passage", "Explain the meaning", append = true,
                    saved = false, ready = true, busy = false, failure = if (blocked) R.string.ask_tool_occupied else 0,
                    dismiss = { cancelled++ }, confirm = { prepared++ })
            }
        }
        compose.layoutSearchDialog()
        compose.onNodeWithText("Reviewed passage").assertExists()
        compose.onNodeWithText("Explain the meaning").assertExists()
        compose.onNodeWithText("Save and draft").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(1, cancelled)
        assertEquals(0, prepared)
        compose.runOnIdle { blocked = false }
        compose.onNodeWithText("Save and draft").performClick()
        assertEquals(1, prepared)
    }
}
