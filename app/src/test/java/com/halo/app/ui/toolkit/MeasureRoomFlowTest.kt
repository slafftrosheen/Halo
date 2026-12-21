package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.RoomWall
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h760dp")
class MeasureRoomFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sixWallPlanUsesExistingClosingAndAreaRules() {
        val walls = requireNotNull(lRoomWalls(5.0, 4.0, 2.0, 1.0))
        assertEquals(listOf(5.0, 3.0, 2.0, 1.0, 3.0, 4.0), walls.map { it.metres })
        val plan = HaloMeasurement.roomMeasurements(HaloMeasurement.roomPoints(walls))
        assertEquals(18.0, requireNotNull(plan.area), 1e-8)
        assertEquals(18.0, plan.wallLength, 1e-8)
        assertEquals(0.0, plan.gap, 1e-8)
        assertEquals(walls, decodeWalls(encodeWalls(walls)))
        assertEquals(listOf(5.0, 4.0, 2.0, 1.0), roomDimensions(walls))
        assertTrue(roomDimensions(walls.dropLast(1)).isEmpty())
        assertTrue(roomDimensions(walls.map { it.copy(left = false) }).isEmpty())
    }

    @Test fun cutoutsRejectShortSidesAndRespectCentimetreBoundary() {
        assertNull(lRoomWalls(10.0, 2.0, 10.0, 1.0))
        assertNull(lRoomWalls(10.0, 2.0, 2.0, 1.991))
        assertNull(lRoomWalls(10.0, 2.0, Double.NaN, 1.0))
        assertNull(lRoomWalls(10.0, 2.0, 1.0, -1.0))
        val walls = requireNotNull(lRoomWalls(10.0, 2.0, 9.99, 1.99))
        assertEquals(.01, walls[1].metres, 1e-9)
        assertEquals(.01, walls[4].metres, 1e-9)
    }

    @Test fun undoRestoresTheWholePlanAndNewEditsDiscardRedo() {
        val original = listOf(RoomWall(3.0, true))
        val proposal = requireNotNull(lRoomWalls(6.0, 4.0, 2.0, 2.0))
        val plan = RoomHistory(original).commit(proposal)
        assertEquals(original, plan.undo().current)
        assertEquals(plan, plan.undo().redo())
        assertEquals(plan, plan.commit(proposal))
        assertEquals(plan, plan.commit(emptyList()).undo().copy(future = emptyList()))
        assertTrue(plan.undo().commit(emptyList()).future.isEmpty())
        var history = RoomHistory()
        repeat(24) { history = history.commit(listOf(RoomWall(it + 1.0, false))) }
        assertEquals(12, history.past.size)
    }

    @Test fun largeTypePreviewNeedsValidDimensionsAndAnExplicitCommit() {
        var history by mutableStateOf(RoomHistory())
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        val walls = history.current
                        MeasureRoom(walls, HaloMeasurement.roomPoints(walls), null, true,
                            undo = { history = history.undo() }, redo = { history = history.redo() }) {
                            history = history.commit(it)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("L shape").performClick()
        fun field(index: Int) = compose.onAllNodes(hasSetTextAction())[index]
        listOf("5", "4", "5", "1").forEachIndexed { index, text -> field(index).performTextReplacement(text) }
        compose.onNodeWithText("Draw L shape").assertIsNotEnabled()
        field(2).performTextReplacement("2,0")
        compose.onNodeWithText("Floor area · 18.00 m²", substring = true).assertExists()
        compose.runOnIdle { assertTrue(history.current.isEmpty()) }
        compose.onNodeWithText("Draw L shape").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(6, history.current.size) }
        compose.onNodeWithText("Undo").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(history.current.isEmpty()) }
        compose.onNodeWithText("Redo").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(6, history.current.size) }
    }
}
