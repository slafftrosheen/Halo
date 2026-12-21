package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import com.halo.app.data.toolkit.HaloMapCoordinate
import com.halo.app.data.toolkit.HaloMapsStore
import com.halo.app.data.toolkit.HaloSavedPlace
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class MapItineraryTest {
    @get:Rule val compose = createComposeRule()

    @Test fun comparesAllLegsWithDirectDistanceOnlyWhenComplete() {
        val trip = MapItinerary(listOf("0, 0", "0, 3", "0, 1", "0, 2"))
        val legs = requireNotNull(trip.distances())
        val one = HaloMapsStore.straightLineKm(HaloMapCoordinate(0.0, 0.0), HaloMapCoordinate(0.0, 1.0))
        assertEquals(3, legs.lengthsKm.size)
        assertEquals(6 * one, legs.lengthsKm.sum(), 1e-8)
        assertEquals(2 * one, legs.directKm, 1e-8)
        assertNull(trip.addStop().distances())
        assertNull(trip.withField(2, "91, 1").distances())
        assertEquals(legs.lengthsKm.reversed(), trip.reverse().distances()?.lengthsKm)
    }

    @Test fun reorderingTracksTheSelectedStopAndKeepsBothEndpoints() {
        val trip = MapItinerary(listOf("0, 0", "0, 3", "0, 1", "0, 2"), target = 2)
        val earlier = trip.shift(2, -1)
        assertEquals(listOf("0, 0", "0, 1", "0, 3", "0, 2"), earlier.fields)
        assertEquals(1, earlier.target)
        assertEquals(2, earlier.reverse().target)
        assertSame(earlier, earlier.shift(1, -1))
        assertSame(earlier, earlier.removeStop(earlier.last))
        assertEquals(listOf("0, 0", "0, 1", "0, 2"), earlier.removeStop(2).fields)
    }

    @Test fun aTypingBurstIsOneEditAndBranchingDropsRedo() {
        var edits = MapEdits(MapItinerary())
        for (text in listOf("0", "0,", "0, 1")) edits = edits.change(edits.current.withField(0, text), field = 0)
        assertEquals(1, edits.past.size)
        assertEquals(MapItinerary(), edits.undo().current)
        assertEquals(edits.current, edits.undo().redo().current)
        val changed = edits.undo().change(MapItinerary().addStop())
        assertTrue(changed.future.isEmpty())
        assertSame(changed, changed.redo())
    }

    @Test fun undoClearAndRedoSurviveRestorationWithLargeType() {
        val restore = StateRestorationTester(compose)
        restore.setContent {
            HostlessHaloTheme(fontScale = 1.6f) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { MapDistance(emptyList()) }
            }
        }
        fun field(i: Int) = compose.onAllNodes(hasSetTextAction())[i]
        fun tap(label: String) = compose.onNodeWithText(label).performScrollTo().performClick()
        field(0).performTextReplacement("0, 0")
        field(1).performTextReplacement("0, 2")
        tap("Add stop")
        field(1).performTextReplacement("0, 3")
        tap("Add stop")
        field(2).performTextReplacement("0, 1")
        compose.onNodeWithText("Without stops", substring = true).assertExists()
        compose.onNodeWithContentDescription("Move stop 2 earlier").performScrollTo().performClick()
        field(1).assertTextContains("0, 1")
        tap("Clear all points")
        restore.emulateSavedInstanceStateRestore()
        tap("Undo")
        field(1).assertTextContains("0, 1")
        field(2).assertTextContains("0, 3")
        tap("Redo")
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(2)
    }

    @Test fun measuringASavedPlaceIsSeparateFromNavigationAndArrival() {
        val home = HaloSavedPlace("home", "v1", "Rīga", HaloMapCoordinate(56.95, 24.11))
        var measured: HaloSavedPlace? = null
        compose.setContent {
            HostlessHaloTheme {
                Column {
                    SavedPlaceResults(listOf(home), "", home.id, home.id, true, {}, {}, {},
                        { error("No navigation") }, { error("No arrival") }, { error("No change of home") },
                        onMeasure = { measured = it })
                }
            }
        }
        compose.onNodeWithText("Measure distance").performClick()
        assertEquals(home, measured)
        val picked = MapItinerary().pick(home)
        assertEquals(home.coordinate.toString(), picked.fields.first())
        assertEquals(picked.last, picked.target)
    }
}
