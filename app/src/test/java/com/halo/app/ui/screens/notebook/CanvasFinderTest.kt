package com.halo.app.ui.screens.notebook

import android.app.Application
import com.halo.app.ui.saveToolPreview
import org.robolectric.annotation.GraphicsMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.search.WorkspaceSearchHit
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class CanvasFinderTest {
    @get:Rule val compose = createComposeRule()

    private val first = CanvasNode("one", CanvasNodeType.TEXT, null, "Project notes", 0f, 0f, 120f, 80f, 0)
    private val second = first.copy(id = "two", text = "Next steps", y = 120f)
    private val board = CanvasEditorUiState(nodes = listOf(first, second), loading = false,
        selectedNodeId = first.id, selectedNodeIds = setOf(first.id))

    private fun hit(id: String) = WorkspaceSearchHit(WorkspaceObjectId("board"), WorkspaceObjectType.CANVAS,
        "Team board", "Feedback from review", 1f, id)

    @Test fun focusUpdatesBothActionTargetsButKeepsAnExplicitMultiSelection() {
        val focused = board.withFinderTarget(second.id)
        assertEquals(second.id, focused.selectedNodeId)
        assertEquals(setOf(second.id), focused.selectedNodeIds)
        assertSame(board, board.withFinderTarget("missing"))
        val selecting = board.copy(selectionMode = true)
        assertSame(selecting, selecting.withFinderTarget(second.id))
    }

    @Test fun rowsKeepRelevanceButDropMissingDuplicatesAndReplacedSources() {
        val rows = canvasFinderRows(board.nodes, listOf(hit("two"), hit("gone"), hit("two"),
            hit("one").copy(sourceObjectId = "previous-source")))
        assertEquals(listOf(second), rows.map { it.card })
        val sketch = first.copy(type = CanvasNodeType.SKETCH, text = "sketch:encoded")
        assertEquals(null, canvasFinderRows(listOf(sketch), listOf(hit("one"))).single().preview)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun searchJumpsOnlyAfterATapAndRecoversFromEmptyFilter() {
        val jumps = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                androidx.compose.material3.Surface {
                    CanvasFinder(board, { text, types ->
                        if (text == "review" && types.isEmpty()) listOf(hit("two")) else emptyList()
                    }, onDismiss = {}, onJump = { jumps += it })
                }
            }
        }
        compose.onNodeWithText("Project notes").assertIsDisplayed()
        compose.saveToolPreview("canvas")
        compose.onNodeWithText("Files").performClick()
        compose.onNodeWithText("Browse all cards").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("review")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Project notes").assertDoesNotExist()
        compose.onNodeWithText("Feedback from review").assertIsDisplayed()
        assertEquals(emptyList<String>(), jumps)
        compose.onNodeWithText("Next steps").performClick()
        assertEquals(listOf("two"), jumps)
    }

    @Test fun boardActionsStayReachableAtLargeFontAndRespectAvailability() {
        val actions = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                CanvasBoardModeSwitch(false, { actions += "find" }, { actions += "fit" }, null) {
                    if (it) actions += "list"
                }
            }
        }
        compose.onNodeWithText("Board").assertIsSelected().assertIsDisplayed()
        compose.onNodeWithText("List").assertIsNotSelected().assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Find on canvas").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Fit all cards").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Undo").assertDoesNotExist()
        assertEquals(listOf("list", "find", "fit"), actions)
    }

    @Test fun failureIsRetryableAndDoesNotShowOldResults() {
        var attempts = 0
        compose.setContent {
            HostlessHaloTheme {
                CanvasFinder(board, { _, _ ->
                    if (++attempts == 1) error("query unavailable")
                    listOf(hit("two"))
                }, onDismiss = {}, onJump = {})
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("review")
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Next steps").assertDoesNotExist()
        compose.onNodeWithText("Try again").performClick()
        compose.waitForIdle()
        assertEquals(2, attempts)
        compose.onNodeWithText("Try again").assertDoesNotExist()
        compose.onNodeWithText("Next steps").assertIsDisplayed()
    }
}
