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

    @Test fun comparisonAlignsRepeatedParagraphsAndRestoresOnlyChosenBlocks() {
        val added = first.copy(id = "new", text = "Introduction")
        fun version(vararg blocks: NoteBlock) = NoteVersion("Trip", blocks.mapIndexed { i, b -> b.copy(position = i) }, NotePageSettings())
        val duplicate = first.copy(id = "duplicate")
        val past = version(first, duplicate, second)
        val current = version(added, first, duplicate, second.copy(text = "Late train"))
        val comparison = NoteComparison(past, current, true)
        assertEquals(listOf(NoteDelta.ADDED, NoteDelta.EDITED), comparison.changes.map { it.kind })
        val moved = NoteComparison(past, version(second, first, duplicate), true)
        assertEquals(listOf(NoteDelta.MOVED), moved.changes.map { it.kind })
        val copy = current.copy(blocks = current.blocks.map { it.copy(id = "second-${it.id}") })
        assertFalse(NoteComparison(copy, current, false).changed)
        assertEquals(2, NoteComparison(past, copy, false).changes.size)
        val live = note.copy(title = current.title, blocks = current.blocks)
        val mark = live.editState().copy(blocks = past.blocks)
        val review = NoteHistoryReview(live, 13L, emptyList(), mark)
        assertEquals(past, review.restored()?.version)
        review.selected = setOf(second.id)
        assertEquals(listOf(added.text, first.text, first.text, second.text), review.restored()?.blocks?.map { it.text })
        assertFalse(review.current(live, 14L))
        assertFalse(review.current(live.copy(revision = live.revision + 1), 13L))
        review.other = true
        assertNull(review.restored())
    }

    @Test fun historyCombinesOnlyAdjacentTyping() {
        val run = NoteTypingRun()
        val a = first.copy(text = "")
        assertFalse(run.continues(a, "a", 0L, 10L))
        assertTrue(run.continues(a.copy(text = "a"), "a🚆", 1L, 200L))
        assertFalse(run.continues(a.copy(text = "a🚆"), "a🚆b", 2L, 1_500L))
        assertFalse(run.continues(a.copy(text = "a🚆b"), "Xa🚆b", 3L, 1_510L))
        assertFalse(run.continues(a.copy(text = "Xa🚆b"), "Xa🚆b pasted", 4L, 1_520L))
        assertFalse(run.continues(a.copy(text = "123"), "12", 5L, 1_525L))
        assertTrue(run.continues(a.copy(text = "12"), "1", 6L, 1_530L))
    }

    @Test fun noteDraftDoesNotBroadenSelectionsOrOverwriteAnUnsavedEdit() {
        val link = first.copy(id = "protected", type = NoteBlockType.REFERENCE, text = "Private title", refObjectId = "file")
        val visible = note.copy(blocks = note.blocks + link)
        val whole = requireNotNull(NoteDraftSource.capture(visible, 4L, DocumentOperation.REVIEW))
        assertEquals(first.text + "\n\n" + second.text, whole.text)
        val at = first.text.indexOf("🚆")
        val selected = visible.copy(selection = DocumentSelection(first.id, at + 2, at))
        val draft = requireNotNull(NoteDraftSource.capture(selected, 4L, DocumentOperation.REWRITE))
        assertEquals("🚆", draft.text)
        assertEquals("İzmir road Train", (draft.command("road") as DocumentCommand.SetText).text)
        assertNull(draft.command("🚆"))
        assertNull(draft.command("a".repeat(12_000)))
        assertFalse(draft.current(visible, 4L))
        assertFalse(draft.current(selected, 5L))
        assertFalse(draft.current(selected.copy(blocks = listOf(first.copy(text = "later"))), 4L))
        assertFalse(draft.current(selected.copy(status = SaveStatus.SAVING), 4L))
        listOf(DocumentSelection(first.id, at + 1, at + 2), DocumentSelection(link.id, 0, 4),
            DocumentSelection(deleted.id, 0, 2), DocumentSelection(first.id, 0, 90)).forEach {
            assertNull(NoteDraftSource.capture(visible.copy(selection = it), 4L, DocumentOperation.REVIEW))
        }
        assertNull(NoteDraftSource.capture(note.copy(blocks = listOf(first.copy(text = "x".repeat(12_001)))),
            4L, DocumentOperation.SUMMARIZE))
    }

    @Test fun scannedTextKeepsUnicodeAndLineEndingsAndInsertsOnceInOrder() {
        for (middle in listOf("🚆", "\r\n")) {
            val scanned = "a".repeat(7_999) + middle + "b".repeat(7_999)
            val pieces = NoteScanDraft.parts(scanned)
            assertEquals(scanned, pieces.joinToString(""))
            assertFalse(pieces.any { it.last().isHighSurrogate() || it.endsWith("\r") })
        }
        var id = 0
        val plan = scannedNoteInsert(listOf(first, second), first.id, listOf("one", "two"), "image" to "Picture") {
            "part-${id++}"
        }
        val blocks = DocumentReducer.apply(listOf(first, second), plan) { error("unexpected id") }.blocks
        assertEquals(listOf(first.text, "one", "two", "Picture", second.text), blocks.map { it.text })
        assertEquals("image", blocks[3].refObjectId)
        assertTrue(runCatching { scannedNoteInsert(listOf(first), "missing", listOf("text"), null) { "new" } }.isFailure)
    }

    @Test fun delayedInsertionRetainsItsParagraphAcrossAnAutosaveOnly() {
        val original = note.copy(selection = DocumentSelection(first.id, 0, 3), status = SaveStatus.SAVING)
        val target = NoteInsertTarget(original, 7)
        val saved = original.copy(status = SaveStatus.SAVED, revision = original.revision + 1, selection = null)
        assertTrue(target.accepts(saved, 7))
        assertEquals(first.id, target.after)
        assertFalse(target.accepts(saved, 8))
        assertFalse(target.accepts(saved.copy(revision = saved.revision + 1), 7))
        assertFalse(target.accepts(saved.copy(status = SaveStatus.TRASHED), 7))
        assertFalse(target.accepts(saved.copy(blocks = saved.blocks.map { it.copy(checked = true) }), 7))
        val pending = NoteInsertTarget(note.copy(selection = DocumentSelection(deleted.id, 0, 1)), 4)
        assertFalse(pending.accepts(note, 4))
    }

    @Test fun mergeKeepsWholeBlocksAndRefusesIncompleteOrOutdatedChoices() {
        val anchor = DocumentSelection(first.id, 0, 5)
        val local = first.copy(text = "Local", presentation = NoteBlockPresentation(
            comments = listOf(NoteComment("thread", 0, 5, "Local", "A", "Keep this"))))
        val inserted = second.copy(id = "new", text = "Insert here", position = 1)
        val saved = listOf(first, deleted.withPosition(1), second.withPosition(2))
        val state = NoteEditorUiState(title = "My note", revision = 3, blocks = listOf(local, inserted, second.withPosition(2)),
            status = SaveStatus.CONFLICT, selection = anchor,
            conflict = DocumentConflict(4, saved, 10, "Shared", NotePageSettings(landscape = true)))
        val preview = checkNotNull(state.conflictPreview())
        val model = NoteMerge(preview)
        assertTrue(model.available)
        assertNull(model.combine(false, mapOf(first.id to true)))
        val plan = NoteMergePlan(preview, false, mapOf(first.id to true, inserted.id to true, deleted.id to false))
        val result = checkNotNull(plan.reviewed(state))
        assertEquals(listOf(local, deleted.withPosition(1), inserted.withPosition(2), second.withPosition(3)), result.blocks)
        assertEquals("Shared", result.title)
        assertTrue(result.page.landscape)
        assertNull(plan.reviewed(state.copy(selection = null)))
        assertNull(plan.reviewed(state.copy(blocks = state.blocks.reversed())))
        assertNull(plan.reviewed(state.copy(conflict = state.conflict?.copy(storedRevision = 5))))
        assertFalse(NoteMerge(preview.copy(source = "source text")).available)
        assertFalse(NoteMerge(preview.copy(mine = listOf(first, first))).available)
    }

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

    @Test fun scopedLiteralReplacementsPreserveAnchorsAndNeverBroadenWhenStale() {
        val text = "🚆 Cat read cat catfish CAT"
        val start = text.indexOf("read")
        val item = first.copy(text = text, presentation = NoteBlockPresentation(
            comments = listOf(NoteComment("a", start, start + 4, "read", "Me", "Keep this")),
            fonts = listOf(NoteFontSpan(start, start + 4, "Serif", 18))))
        val source = listOf(item, deleted.copy(text = text))
        val options = NoteFindOptions(wholeWords = true, scope = DocumentSelection(item.id, 0,
            text.indexOf(" CAT")), source = text)
        val hits = DocumentSearch.find(source, "cat", options)
        assertEquals(2, hits.size)
        assertEquals(1, DocumentSearch.find(source, "cat", options.copy(matchCase = true)).size)
        assertTrue(DocumentSearch.find(listOf(item.copy(text = text + "!")), "cat", options).isEmpty())
        val result = requireNotNull(DocumentSearch.prepare(source, hits, "kitten"))
        val edited = result.blocks.first()
        assertEquals("🚆 kitten read kitten catfish CAT", edited.text)
        assertEquals(source.last(), result.blocks.last())
        val comment = edited.presentation.comments.single()
        assertEquals("read", edited.text.substring(comment.start, comment.end))
        assertEquals(comment.start, edited.presentation.fonts.single().start)
        assertTrue(DocumentSearch.find(source, text.substring(0, 1)).isEmpty())
        assertNull(DocumentSearch.prepare(source, hits.asReversed(), ""))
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
