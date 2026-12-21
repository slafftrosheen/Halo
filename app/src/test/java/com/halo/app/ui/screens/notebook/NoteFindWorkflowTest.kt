package com.halo.app.ui.screens.notebook

import android.app.Application
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.data.notebook.*
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class NoteFindWorkflowTest {
    @get:Rule val compose = createComposeRule()

    private val first = NoteBlock("opening", 0, NoteBlockType.PARAGRAPH, "İzmir 🚆 Train")
    private val second = first.copy(id = "return", text = "Return train")
    private val deleted = first.copy(id = "old", presentation = NoteBlockPresentation(change = NoteChange(NoteChangeKind.DELETION)))
    private val note = NoteEditorUiState(blocks = listOf(first, deleted, second), status = SaveStatus.SAVED)

    @Test fun formattingChoicesUseAccessibleNamesAndReachTheThirdHeadingAndChecklist() {
        val applied = mutableListOf<NoteBlockType>()
        compose.setContent {
            HostlessHaloTheme {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    BlockTypeQuickButtons(true) { applied += it }
                }
            }
        }
        compose.onNodeWithContentDescription("Heading 3").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Checklist").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(NoteBlockType.HEADING_3, NoteBlockType.CHECKLIST), applied) }
    }

    @Test fun directToolbarUsesEditHistoryAndExposesOnlyNavigationInReadMode() {
        var state by mutableStateOf(note.copy(canUndo = true))
        var searches = 0
        compose.setContent {
            HostlessHaloTheme {
                EditorToolbar(state, true, {}, { searches++ },
                    { state = state.copy(canUndo = false, canRedo = true) },
                    { state = state.copy(mode = EditorMode.READ) }, showStatus = true)
            }
        }
        compose.onNodeWithContentDescription("Redo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.onNodeWithContentDescription("Redo").performClick()
        compose.onNodeWithContentDescription("Undo").assertDoesNotExist()
        compose.onNodeWithContentDescription("Redo").assertDoesNotExist()
        compose.onNodeWithContentDescription("Find").performClick()
        assertEquals(1, searches)
    }

    @Test fun replacementUsesOriginalUtf16OffsetsAndLeavesTrackedDeletionsAlone() {
        val hit = DocumentSearch.find(note.blocks, "train").first()
        assertEquals("Train", first.text.substring(hit.start, hit.end))
        assertEquals(listOf("İzmir 🚆 bus", deleted.text, "Return bus"), DocumentSearch.replaceAll(note.blocks, "train", "bus").map { it.text })
        val changed = note.copy(findQuery = "train", activeMatchIndex = 1).copy(blocks = listOf(first))
        assertEquals(0, changed.currentMatchIndex)
        assertEquals(first.id, changed.currentMatch?.blockId)
    }

    @Test fun readerCanSearchAndStepThroughContextWithoutEnteringEditMode() {
        compose.setContent {
            var state by remember { mutableStateOf(note.copy(mode = EditorMode.READ)) }
            HostlessHaloTheme {
                NoteFindBar(state, { state = state.copy(findQuery = it, activeMatchIndex = 0) },
                    { state = state.copy(activeMatchIndex = 0) }, { state = state.copy(activeMatchIndex = 1) },
                    {}, { error("Read only") }, { error("Read only") }, {})
            }
        }
        compose.onNode(hasSetTextAction()).assertIsFocused().performTextInput("train")
        compose.onNode(hasSetTextAction()).assertIsFocused()
        compose.onNodeWithText("Match 1 of 2").assertIsDisplayed()
        compose.onNodeWithText(first.text).assertIsDisplayed()
        compose.onNodeWithContentDescription("Next match").performClick()
        compose.onNodeWithText("Match 2 of 2").assertIsDisplayed()
        compose.onNodeWithText(second.text).assertIsDisplayed()
        compose.onNodeWithText("Replace with").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextReplacement("airport")
        compose.onNodeWithText("No matches").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next match").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Clear search").performClick()
        compose.onNodeWithText("No matches").assertDoesNotExist()
        compose.onNodeWithContentDescription("Clear search").assertDoesNotExist()
    }

    @Test fun emptyReplacementRequiresConfirmationAndStaleConfirmationCannotChangeANewQuery() {
        val state = mutableStateOf(note.copy(findQuery = "train"))
        var changes = 0
        compose.setContent {
            HostlessHaloTheme {
                NoteFindBar(state.value, {}, {}, {}, {}, {}, { changes++ }, {})
            }
        }
        compose.onNodeWithText("Replace with").performClick()
        compose.onNodeWithText("Replace all").performScrollTo().performClick()
        compose.onNodeWithText("An empty replacement removes the matched text.").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithText("Replace all").performScrollTo().performClick()
        compose.runOnIdle { state.value = note.copy(findQuery = "Return") }
        compose.onNodeWithText("Cancel").assertDoesNotExist()
        assertEquals(0, changes)
        compose.onNodeWithText("Replace all").performScrollTo().performClick()
        compose.onNode(hasText("Replace") and hasAnyAncestor(isDialog())).performClick()
        compose.runOnIdle { assertEquals(1, changes) }
    }
}
