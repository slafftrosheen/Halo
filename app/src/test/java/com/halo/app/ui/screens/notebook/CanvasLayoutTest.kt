package com.halo.app.ui.screens.notebook

import android.app.Application
import androidx.compose.runtime.mutableStateOf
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
class CanvasLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val first = CanvasNode("one", CanvasNodeType.TEXT, null, "Start", -10f, 0f, 440f, 190f, 0)
    private val second = first.copy(id = "two", x = 20f, y = 12f, width = 60f, height = 50f)
    private val third = first.copy(id = "three", x = 60f, y = 15f)
    private val cards = listOf(third, first, second)

    @Test fun gridRespectsCardSizesReadingOrderAndFixedObjects() {
        val locked = first.copy(id = "locked", locked = true, y = 20f)
        val frame = first.copy(id = "frame", type = CanvasNodeType.FRAME, x = 1900f)
        val inside = frame.copy(id = "member", type = CanvasNodeType.TEXT)
        val group = frame.copy(id = "group", type = CanvasNodeType.GROUP)
        val linked = first.copy(id = "linked", x = 3100f)
        val plan = canvasTidyPlan(cards + listOf(locked, frame, inside, group, linked),
            listOf(CanvasEdge("edge", group.id, linked.id, "group")), null, CanvasLayout.GRID)
        assertEquals(listOf(first.id, second.id, third.id), plan.targets.keys.toList())
        val (a, b, c) = plan.targets.values.toList()
        assertTrue(a.y > locked.y + locked.height)
        assertTrue(b.x > a.x + a.width)
        assertTrue(c.y > a.y + a.height)
        assertEquals(a.x, c.x, 0f)
    }

    @Test fun emptyOrOversizedSelectionNeverMovesAnImplicitSubset() {
        assertTrue(canvasTidyPlan(cards, emptyList(), emptySet(), CanvasLayout.ROW).targets.isEmpty())
        val large = (0..100).map { first.copy(id = it.toString()) }
        assertTrue(canvasTidyPlan(large, emptyList(), null, CanvasLayout.COLUMN).targets.isEmpty())
        val subset = canvasTidyPlan(cards, emptyList(), setOf(first.id, second.id), CanvasLayout.COLUMN)
        assertTrue(subset.targets.getValue(first.id).y > third.y + third.height)
        assertFalse(third.id in subset.targets)
    }

    @Test fun frameLayoutAndExactPositionRespectContainedCardsAndSourceVersions() {
        val frame = first.copy(id = "f", type = CanvasNodeType.FRAME, width = 1050f, height = 480f, x = -24f, y = -24f)
        val nodes = cards + frame
        val ids = setOf(frame.id)
        val row = canvasTidyPlan(nodes, emptyList(), ids, CanvasLayout.ROW, 16)
        assertEquals(cards.map { it.id }.toSet(), row.targets.keys)
        assertEquals(-8f, row.targets.getValue(first.id).x, 0f)
        assertEquals(CanvasLayoutIssue.NO_SPACE, canvasTidyPlan(nodes, emptyList(), ids, CanvasLayout.ROW, 96).issue)
        assertNotEquals(row, canvasTidyPlan(cards + frame.copy(revision = 8), emptyList(), ids, CanvasLayout.ROW, 16))
        val drag = canvasGeometry(nodes, emptyList(), frame.id, frame.bounds().copy(x = 0f))!!
        assertEquals(first.x + 24f, drag.targets.getValue(first.id).x, 0f)
        assertNull(canvasGeometry(nodes, emptyList(), frame.id, frame.bounds().copy(width = 64f)))
        val locked = nodes.map { if (it.id == second.id) it.copy(locked = true) else it }
        assertNull(canvasGeometry(locked, emptyList(), frame.id, drag.bounds))
    }

    @Test fun previewDoesNotWriteUntilApplyAndSendsTheChosenLayout() {
        var saved: CanvasTidyPlan? = null
        compose.setContent {
            HostlessHaloTheme { CanvasLayoutDialog(CanvasEditorUiState(nodes = cards, loading = false), null, {}) { saved = it } }
        }
        compose.onNodeWithText("Column").performClick()
        compose.runOnIdle { assertNull(saved) }
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle { assertEquals(CanvasLayout.COLUMN, saved?.layout) }
    }

    @Test fun previewRejectsAnUpdatedBoardAndCancelDoesNotWrite() {
        val state = mutableStateOf(CanvasEditorUiState(nodes = cards, loading = false))
        var cancelled = false
        compose.setContent {
            HostlessHaloTheme { CanvasLayoutDialog(state.value, null, { cancelled = true }) { fail() } }
        }
        compose.onNodeWithText("Apply").assertIsEnabled()
        compose.runOnIdle { state.value = state.value.copy(nodes = cards.drop(1)) }
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(cancelled) }
    }
}
