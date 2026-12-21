package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.RoomWall
import com.halo.app.ui.saveToolPreview
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h760dp")
class MeasureRoomHelpersTest {
    @get:Rule val compose = createComposeRule()
    private val open = listOf(4.0, 3.0, 4.0).map { RoomWall(it, false) }
    private val closed = open + RoomWall(3.0, false)

    @Test fun suggestingAClosingLengthRequiresAnUncrossedOutlineInTheActualDirection() {
        assertEquals(3.0, requireNotNull(closingWallMetres(open)), 1e-10)
        assertEquals(R.string.measure_go_right, nextWallDirection(emptyList()))
        assertEquals(R.string.measure_go_down, nextWallDirection(open.take(1)))
        assertEquals(R.string.measure_go_left, nextWallDirection(open.take(2)))
        assertEquals(R.string.measure_go_up, nextWallDirection(open))
        assertNull(closingWallMetres(open.take(2)))
        assertNull(closingWallMetres(open.dropLast(1) + RoomWall(4.0, true)))
        assertNull(closingWallMetres(open.dropLast(1) + RoomWall(4.1, false)))
        assertNull(closingWallMetres(closed))
        assertNull(closingWallMetres(closed + open))
        assertNull(closingWallMetres(List(120) { RoomWall(1.0, false) }))
        val corner = requireNotNull(lRoomWalls(4.5, 2.013, .25, 2.003)).dropLast(1)
        assertEquals(2.013, requireNotNull(closingWallMetres(corner)), 1e-10)
    }

    @Test fun wallDecimalsRoundTripWithoutAcceptingExpressionsOrUnits() {
        assertEquals(.01, requireNotNull(" ,01 ".wallMetres()), 1e-10)
        assertEquals(100.0, requireNotNull("100.".wallMetres()), 1e-10)
        assertEquals("2,125", wallInputText(2.125, ','))
        listOf("", "0", "0.001", "100.1", "3,2.1", "-3", "2e1", "3 m", "NaN", "5f").forEach {
            assertNull(it, it.wallMetres())
        }
    }

    @Test fun crowdedLabelsLeaveSpaceAndPrioritizeTheSelectedWall() {
        val points = listOf(Offset(20f, 20f), Offset(180f, 20f), Offset(180f, 28f), Offset(20f, 28f))
        val labels = roomWallLabels(points, 200f, 100f, 12f, selected = 2)
        assertEquals(mapOf(2 to Offset(100f, 28f)), labels)
        val fitted = measurePlot(HaloMeasurement.roomPoints(closed), 300f, 180f)
        assertEquals(setOf(0, 1, 2, 3), roomWallLabels(fitted, 300f, 180f, 12f, null).keys)
    }

    @Test fun closingOnlyPrefillsAndWallModeSurvivesUndoAndRedo() {
        var history by mutableStateOf(RoomHistory(open))
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.4f) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        val walls = history.current
                        MeasureRoom(walls, HaloMeasurement.roomPoints(walls), null, true,
                            undo = if (history.past.isEmpty()) null else ({ history = history.undo() }),
                            redo = if (history.future.isEmpty()) null else ({ history = history.redo() })) {
                            history = history.commit(it)
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Wall by wall").performScrollTo().performClick()
        compose.onNodeWithText("Wall 4 goes up").assertExists()
        compose.onNodeWithText("Fill 3 m to close").performScrollTo().performClick()
        compose.onNodeWithText("Floor area · 12.00 m²", substring = true).assertExists()
        compose.runOnIdle { assertEquals(open, history.current) }
        compose.onNodeWithText("Add wall · turn right").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(closed, history.current) }
        compose.onNodeWithText("Undo").performScrollTo().performClick()
        compose.onNodeWithText("Wall by wall").assertIsSelected()
        compose.onNodeWithText("Fill 3 m to close").assertExists()
        compose.onNodeWithText("Redo").performScrollTo().performClick()
        compose.onNodeWithText("Wall by wall").assertIsSelected()
        compose.runOnIdle { assertEquals(closed, history.current) }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun directWallSelectionAndResetKeepOtherDraftEdits() {
        val changed = mutableListOf<List<RoomWall>>()
        compose.setContent {
            HostlessHaloTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        val points = HaloMeasurement.roomPoints(closed)
                        RoomSketch(closed, points, roomSummary(points), true) { changed += it }
                    }
                }
            }
        }
        compose.onNodeWithText("Wall list").performClick()
        compose.saveToolPreview("measure-room-walls")
        compose.onNodeWithText("Wall 2 · 3 m · Right").performClick()
        compose.onNodeWithText("Wall 2 of 4").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("3,25")
        compose.onNodeWithText("Next").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("0")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Reset this wall").performScrollTo().performClick()
        compose.runOnIdle { assertTrue(changed.isEmpty()) }
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle { assertEquals(listOf(4.0, 3.25, 4.0, 3.0), changed.single().map { it.metres }) }
    }

    @Test fun disabledWallEntryCannotFillOrChangeTheSketch() {
        compose.setContent {
            HostlessHaloTheme { Column { WallEntry(open, "", false, { fail() }) { fail() } } }
        }
        // A disabled Compose text field intentionally drops the SetText action.
        compose.onNodeWithText("Wall length, m").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        compose.onNodeWithText("Fill 3 m to close").assertIsNotEnabled()
        compose.onNodeWithText("Add wall · turn left").assertIsNotEnabled()
        compose.onNodeWithText("Remove last wall").assertIsNotEnabled()
    }

    @Test fun aSmallPositiveAreaIsNeverRoundedToZero() {
        val points = HaloMeasurement.roomPoints(List(4) { RoomWall(.01, false) })
        compose.setContent {
            HostlessHaloTheme { RoomReadout(roomSummary(points)) }
        }
        compose.onNodeWithText("Floor area · < 0.01 m²", substring = true).assertExists()
    }
}
