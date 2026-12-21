package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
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
class MeasureWallEditorTest {
    @get:Rule val compose = createComposeRule()
    private val walls = listOf(5.0, 3.0, 5.0, 3.0).map { RoomWall(it, false) }

    @Test fun plotHitsTheClosestFiniteWallAndIgnoresEmptySpace() {
        val points = measurePlot(HaloMeasurement.roomPoints(walls), 200f, 160f)
        assertEquals(0, roomWallAt(points, Offset(100f, 31f), 5f))
        assertEquals(1, roomWallAt(points, Offset(183f, 56f), 6f))
        assertNull(roomWallAt(points, Offset(90f, 75f), 8f))
        assertNull(roomWallAt(points, Offset(199f, 32f), 5f))
    }

    @Test fun movesAcrossWallsAndAppliesTheReviewedRoomOnce() {
        val changes = mutableListOf<List<RoomWall>>()
        compose.setContent {
            HostlessHaloTheme { MeasureWallEditor(walls, 0, true, {}) { changes.add(it) } }
        }
        compose.onNodeWithText("Floor area · 15.00 m²", substring = true).assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("6,5")
        compose.onNodeWithText("Outline is open", substring = true).assertExists()
        repeat(2) { compose.onNodeWithText("Next").performScrollTo().performClick() }
        compose.onNodeWithText("Wall 3 of 4").assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("6.5")
        compose.onNodeWithText("Floor area · 19.50 m²", substring = true).assertExists()
        compose.runOnIdle { assertTrue(changes.isEmpty()) }
        compose.onNodeWithText("Apply").performClick()
        compose.runOnIdle { assertEquals(listOf(6.5, 3.0, 6.5, 3.0), changes.single().map { it.metres }) }
    }

    @Test fun invalidLengthCannotBeAppliedOrSkippedAndCancellationDoesNotWrite() {
        var cancelled = false
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.4f) {
                MeasureWallEditor(walls, 0, true, { cancelled = true }) { fail() }
            }
        }
        compose.onNodeWithText("Left").performScrollTo().performClick()
        compose.onNodeWithText("Apply").assertIsEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("101")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Next").assertIsNotEnabled()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(cancelled) }
    }
}
