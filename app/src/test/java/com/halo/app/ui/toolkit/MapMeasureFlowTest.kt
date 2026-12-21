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
import com.halo.app.R
import com.halo.app.data.toolkit.*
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
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class MapMeasureFlowTest {
    @Test fun distanceViaAStopUsesBothLegsAndReversesWithoutLosingTheStop() {
        show { MapDistance(emptyList()) }
        fun field(index: Int) = compose.onAllNodes(hasSetTextAction())[index]
        field(0).performTextReplacement("0, 0")
        field(1).performTextReplacement("0, 2")
        compose.onNodeWithText("Add stop").performScrollTo().performClick()
        compose.onNodeWithText("Straight-line distance", substring = true).assertDoesNotExist()
        field(1).performTextReplacement("0, 3")
        compose.onNodeWithText("444.780 km", substring = true).assertExists()
        compose.onNodeWithText("Reverse").performScrollTo().performClick()
        field(0).assertTextContains("0, 2")
        field(1).assertTextContains("0, 3")
        compose.onNodeWithText("mi").performScrollTo().performClick()
        compose.onNodeWithText("mi").assertIsSelected()
        compose.onNodeWithText("Remove stop").performScrollTo().performClick()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
    }
    @get:Rule val compose = createComposeRule()
    private val saved = listOf(
        HaloSavedPlace("a", "1", "Rīgas parks", HaloMapCoordinate(51.0, 0.0)),
        HaloSavedPlace("b", "1", "Łódź library", HaloMapCoordinate(52.0, 0.0)),
        HaloSavedPlace("c", "1", "Station", HaloMapCoordinate(53.0, 0.0)),
    )
    private val pins = listOf(MeasurementPoint(.1, .2), MeasurementPoint(.6, .2),
        MeasurementPoint(.1, .7), MeasurementPoint(.8, .7))

    private fun show(fontScale: Float = 1f, body: @Composable ColumnScope.() -> Unit) {
        compose.setContent {
            HostlessHaloTheme(fontScale = fontScale) {
                Surface {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp), content = body)
                }
            }
        }
    }

    @Test fun placeSearchIsAccentInsensitiveAndNeverSearchesCoordinates() {
        assertEquals(saved.take(1), matchingSavedPlaces(saved, "park rigas"))
        assertEquals(listOf(saved[1]), matchingSavedPlaces(saved, "lodz"))
        assertTrue(matchingSavedPlaces(saved, "51.0").isEmpty())
        assertTrue(matchingSavedPlaces(saved, "station park").isEmpty())
        assertSame(saved, matchingSavedPlaces(saved, "  "))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun actionsBelongOnlyToTheExpandedPlace() {
        val routed = mutableListOf<String>()
        show {
            var selectedId by remember { mutableStateOf<String?>(null) }
            MapsPaneChooser(MapsPane.SEARCH, true) {}
            SavedPlaceResults(saved, "", selectedId, null, true, { selectedId = it }, {}, {},
                { routed += it.id }, { error("Unexpected arrival") }, { error("Unexpected home review") })
        }
        compose.onNodeWithText("Route").assertDoesNotExist()
        compose.onNodeWithText("Ask Halo", ignoreCase = true).assertDoesNotExist()
        compose.onNodeWithText("Rīgas parks").performTouchInput { click() }
        compose.onNodeWithText("Route").assertIsDisplayed()
        compose.onNodeWithText("Ask Halo", ignoreCase = true).assertIsEnabled().assertHeightIsAtLeast(48.dp)
        compose.saveToolPreview("maps")
        compose.onNodeWithText("Łódź library").performTouchInput { click() }
        assertTrue(routed.isEmpty())
        compose.onNodeWithText("Route").performClick()
        assertEquals(listOf("b"), routed)
    }

    @Test fun measurementsUseTheCurrentSummaryAndOnlyTheVisibleWallList() {
        assertEquals("12 cm", measurementAskText("12 cm", null))
        assertEquals("2°", measurementAskText("2°", "  "))
        assertEquals("Room\n\n1. 3m\n2. 4m", measurementAskText("Room", "1. 3m\n2. 4m"))
    }

    @Test fun emptySearchIsRecoverableAndCannotAddWhileDisabled() {
        var clears = 0
        show(fontScale = 2f) {
            SavedPlaceResults(emptyList(), "nowhere", null, null, false, {}, { error("Unexpected write") },
                { clears++ }, {}, {}, {})
        }
        compose.onNodeWithText("Add a place").assertIsNotEnabled()
        compose.onNodeWithText("Clear search").performClick()
        assertEquals(1, clears)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun savedEndpointsGiveLocalDistanceAndCanBeReset() {
        show { MapDistance(saved, saved[0]) }
        compose.onNodeWithText("Destination").assertIsSelected()
        compose.onNodeWithText("Choose a saved place").performClick()
        compose.layoutSearchDialog()
        compose.onNode(hasSetTextAction() and hasAnyAncestor(isDialog())).performTextInput("lodz")
        compose.onNodeWithText("Station").assertDoesNotExist()
        compose.onNodeWithText("Łódź library").performClick()
        compose.onNodeWithText("Straight-line distance", substring = true).assertExists()
        compose.onNodeWithText("Clear both points").performScrollTo().performClick()
        compose.onNodeWithText("Straight-line distance", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Start").assertIsSelected()
    }

    @Test fun completedRulerIgnoresStrayTapsAndExplainsInvalidPairs() {
        assertSame(pins, appendRulerPoint(pins, MeasurementPoint(.2, .4)))
        assertEquals(pins, appendRulerPoint(pins.take(3), pins.last()))
        assertEquals(R.string.ruler_reference_short, rulerIssue(100, 100, listOf(pins[0], pins[0]), "15"))
        assertEquals(R.string.ruler_object_short, rulerIssue(100, 100, pins.take(3) + pins[2], "15"))
        assertEquals(R.string.halo11_tool_measure_invalid, rulerIssue(100, 100, pins, "-2"))
        assertNull(rulerIssue(100, 100, pins, "15,5"))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun reuseAndUndoPreserveEarlierMarksAtLargeText() {
        var current by mutableStateOf(pins)
        show(fontScale = 1.5f) {
            RulerProgress(current.size)
            RulerAdjustments(current, true) { current = it }
        }
        compose.saveToolPreview("measure")
        compose.onNodeWithText("Reuse reference").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(pins.take(2), current)
        compose.onNodeWithText("3 of 4", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Undo last point").performClick()
        assertEquals(pins.take(1), current)
        compose.onNodeWithText("Clear points").performClick()
        assertTrue(current.isEmpty())
        compose.onNodeWithText("Undo last point").assertDoesNotExist()
    }

    @Test fun replacingAnExistingRoomRequiresReview() {
        val walls = listOf(RoomWall(2.0, false))
        var replacements = 0
        show { MeasureRoom(walls, HaloMeasurement.roomPoints(walls), null, true) { replacements++ } }
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("101")
        compose.onNodeWithText("Draw rectangle").assertIsNotEnabled()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("5")
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("3")
        compose.onNodeWithText("Draw rectangle").performClick()
        compose.onNodeWithText("Replace the current outline?").assertIsDisplayed()
        compose.onNodeWithText("Cancel", ignoreCase = true).performClick()
        assertEquals(0, replacements)
    }
}
