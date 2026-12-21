package com.halo.app.ui.screens.notebook

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.notebook.CanvasEdge
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class CanvasBoardReadingTest {
    @get:Rule val compose = createComposeRule()
    private val first = CanvasNode("a", CanvasNodeType.STICKY, null, "Project brief", 0f, 0f, 120f, 80f, 0)
    private val second = first.copy(id = "b", text = "Next steps", y = 200f)
    private val board = CanvasEditorUiState(loading = false, nodes = listOf(first, second),
        edges = listOf(CanvasEdge("edge", first.id, second.id, "Review")))

    @Test fun newCardsNeedContentAndExistingCardsMustMatchTheOriginalRevision() {
        val draft = CanvasTextCardDraft(null)
        assertFalse(draft.changed)
        assertFalse(draft.copy(text = "  \n ").changed)
        assertTrue(draft.copy(text = "Review").changed)
        val edit = CanvasTextCardDraft(first)
        assertFalse(edit.changed)
        assertTrue(edit.isCurrent(board))
        assertFalse(edit.isCurrent(board.copy(nodes = listOf(first.copy(revision = first.revision + 1)))))
        assertFalse(edit.isCurrent(board.copy(nodes = listOf(second))))
    }

    @Test fun readerFollowsTheChosenEndAndCanRevealTheCardOnTheBoard() {
        val actions = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                CanvasBoardList(board, null, false, onSelect = { actions += "select" }, onEdit = { actions += "edit" },
                    onCardActions = { actions += "actions" }, onOpenSource = { actions += "open" },
                    onShowOnBoard = { actions += "board:$it" }, onFollowLink = { actions += "link:$it" })
            }
        }
        compose.onNodeWithContentDescription("Read card Project brief").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Linked to Next steps").performClick()
        compose.onNodeWithContentDescription("Read card Next steps").performClick()
        compose.onNodeWithText("Linked from Project brief").assertIsDisplayed()
        compose.onNodeWithText("Show on board").performClick()
        assertEquals(listOf("link:b", "board:b"), actions)
    }

    @Test fun readerPagesThroughBoardOrderAndShowsTheCurrentCardWithoutChangingSelection() {
        val actions = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                CanvasBoardList(board.copy(nodes = listOf(second, first)), null, false,
                    onSelect = { actions += "select" }, onEdit = {}, onCardActions = {}, onOpenSource = {},
                    onShowOnBoard = { actions += it }, onFollowLink = {})
            }
        }
        compose.onNodeWithContentDescription("Read card Project brief").performClick()
        compose.onNodeWithContentDescription("Previous").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Next").performClick()
        compose.onNodeWithText("Card 2 of 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Previous").performClick()
        compose.onNodeWithText("Card 1 of 2").assertIsDisplayed()
        compose.onNodeWithText("Show on board").performClick()
        assertEquals(listOf("a"), actions)
    }

    @Test fun enteringSelectionModeDismissesReaderAndPreservesTheCardTap() {
        var selecting by mutableStateOf(false)
        val taps = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                CanvasBoardList(board.copy(selectionMode = selecting), null, true, { taps += it },
                    onEdit = {}, onCardActions = {}, onOpenSource = {}, onShowOnBoard = {}, onFollowLink = {})
            }
        }
        compose.onNodeWithContentDescription("Read card Next steps").performClick()
        compose.onNodeWithText("Card details").assertExists()
        compose.runOnIdle { selecting = true }
        compose.onNodeWithText("Card details").assertDoesNotExist()
        compose.onNodeWithContentDescription("Read card Next steps").assertDoesNotExist()
        compose.onNodeWithText("Next steps").performClick()
        assertEquals(listOf("b"), taps)
    }

    @Test @Config(qualifiers = "pl-w360dp-h800dp")
    fun linkedFrameCanBeReviewedFromTheListWithoutSelectingOrOpeningItsSource() {
        val linked = first.copy(type = CanvasNodeType.FRAME, refObjectId = "poster", text = "Festival")
        val ordinary = second.copy(type = CanvasNodeType.FRAME)
        var editing by mutableStateOf(true)
        var selecting by mutableStateOf(false)
        var allowed by mutableStateOf(true)
        val reviewed = mutableListOf<CanvasNode>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                CanvasBoardList(board.copy(nodes = listOf(linked, ordinary), selectionMode = selecting), null, editing,
                    onSelect = { error("Unexpected selection") }, onEdit = {}, onCardActions = {},
                    onOpenSource = { error("Generic reference open") }, onShowOnBoard = {}, onFollowLink = {},
                    onReviewPoster = if (allowed) { node -> reviewed += node } else null)
            }
        }
        val action = compose.onNodeWithText("Sprawdź ramkę plakatu: Festival")
        action.assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(linked), reviewed)
        compose.onNodeWithText("Sprawdź ramkę plakatu: Next steps").assertDoesNotExist()
        compose.runOnIdle { editing = false }
        action.assertIsNotEnabled()
        compose.runOnIdle { editing = true; selecting = true }
        action.assertDoesNotExist()
        compose.runOnIdle { selecting = false; allowed = false }
        action.assertDoesNotExist()
    }

    @Test fun lockedGroupMembersAndMissingCardsCannotBeNudged() {
        val group = first.copy(id = "group", type = CanvasNodeType.GROUP)
        val grouped = board.copy(nodes = listOf(group, second.copy(locked = true)),
            edges = listOf(CanvasEdge("membership", "group", "b", "group")))
        assertTrue(grouped.movableTargets("group").isEmpty())
        assertTrue(grouped.movableTargets("missing").isEmpty())
        assertEquals(setOf("a"), board.movableTargets("a"))
        assertTrue(board.copy(nodes = listOf(first, second.copy(locked = true)),
            selectedNodeIds = setOf("a", "b")).movableTargets("a").isEmpty())
    }

    @Test fun actualSizeZoomUsesTheCurrentScale() {
        var factor = 0f
        compose.setContent {
            HostlessHaloTheme {
                CanvasNavigationDialog(board.copy(viewportScale = 2f), onPan = { _, _ -> },
                    onZoom = { factor = it }, onMove = { _, _ -> }, onFit = {}, onReset = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText("Zoom 200%").assertExists()
        compose.onNodeWithText("Actual size").performScrollTo().performClick()
        assertEquals(.5f, factor, 0f)
    }
}
