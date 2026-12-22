package com.halo.app.ui.toolkit

import android.app.Application
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.everyday.organizer.OrganizerKind
import com.halo.app.ui.everyday.PlannerQuickCreate
import com.halo.app.ui.everyday.PlannerSearchDialog
import com.halo.app.ui.everyday.PlannerSearchStatus
import com.halo.app.ui.saveToolPreview
import com.halo.app.ui.theme.HostlessHaloTheme
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class DailyToolFlowsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun explicitStoryOrderSurvivesFilteringAndNeverFallsBackToAnotherDay() {
        val photos = (1..7).map { number ->
            HaloAlbumPhoto("$number", "Photo $number", LocalDate.of(2026, 8, if (number < 4) 1 else 2),
                "", "", Uri.EMPTY, "v1")
        }
        val ids = listOf("7", "4", "1", "3", "2", "6").fold(emptySet<String>(), ::toggleAlbumPhoto)
        assertEquals(listOf("7", "4", "1", "3", "2"), ids.toList())
        val chosen = ids.map { photos[it.toInt() - 1] }
        assertEquals(chosen, albumStoryPhotos(true, ids, chosen, photos.take(1)))
        assertTrue(albumStoryPhotos(true, ids, chosen.drop(1), photos).isEmpty())
        assertTrue(albumStoryPhotos(true, emptySet(), emptyList(), photos).isEmpty())
        assertEquals(photos.take(3), albumStoryPhotos(false, emptySet(), emptyList(), photos))
        assertEquals(listOf("7", "1", "3", "2", "6"), toggleAlbumPhoto(toggleAlbumPhoto(ids, "4"), "6").toList())
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun albumCanClearFilterWithoutCancelingSelection() {
        var clears = 0
        var cancels = 0
        compose.setContent {
            HostlessHaloTheme {
                Surface { AlbumSelectionControls(true, 5, true, false, { cancels++ }, { clears++ }) }
            }
        }
        compose.onNodeWithText("Selected 5 of 5").assertIsDisplayed()
        compose.saveToolPreview("album-selection")
        compose.onNodeWithText("Clear search").performClick()
        assertEquals(1, clears)
        assertEquals(0, cancels)
        compose.onNodeWithText("Cancel selection").performClick()
        assertEquals(1, cancels)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun focusDraftRequiresBothDurationsToBeValidAndExplicitlyApplied() {
        val applied = mutableListOf<Pair<Int, Int>>()
        compose.setContent {
            HostlessHaloTheme {
                Surface { Column {
                    FocusClock(25, 1_499_010, false)
                    FocusDurations(25, 5, {}) { work, rest -> applied += work to rest }
                } }
            }
        }
        compose.onNodeWithText("25:00").assertIsDisplayed()
        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextReplacement("121")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        fields[0].performTextReplacement("37")
        fields[1].performTextReplacement("0")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        fields[1].performTextReplacement("9")
        assertTrue(applied.isEmpty())
        compose.saveToolPreview("focus")
        compose.onNodeWithText("Apply").performClick()
        assertEquals(listOf(37 to 9), applied)
    }

    @Test fun largeClockClampsRemainingTimeAndLabelsBreaks() {
        compose.setContent { HostlessHaloTheme(fontScale = 2f) {
            Column { FocusClock(120, Long.MAX_VALUE, true) }
        } }
        compose.onNodeWithText("Break").assertIsDisplayed()
        compose.onNodeWithText("120:00").assertIsDisplayed()
    }

    @Test fun translationSwapPreservesConversationDraftsAndAvoidsTruncatingLongResults() {
        assertEquals("B" to "A", swapTranslationDrafts("A", "B", true, "ignored"))
        assertEquals("Bonjour" to "", swapTranslationDrafts("Hello", "", false, "Bonjour"))
        assertEquals("Hello" to "", swapTranslationDrafts("Hello", "", false, "A".repeat(4001)))
        assertEquals("Hello" to "", swapTranslationDrafts("Hello", "", false, null))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun translationDirectionSwapsOnlyOnRequest() {
        val pairs = mutableListOf<Pair<String, String>>()
        compose.setContent { HostlessHaloTheme {
            Surface { TranslationDirection("en", "ru", true) { a, b -> pairs += a to b } }
        } }
        compose.onNodeWithText("English").assertIsDisplayed()
        compose.onNodeWithText("Russian").assertIsDisplayed()
        compose.saveToolPreview("translation")
        assertTrue(pairs.isEmpty())
        compose.onNodeWithText("Swap").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("ru" to "en"), pairs)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun plannerSearchDismissKeepsPreviousQueryAndApplyTrimsDraft() {
        var draftVisible by mutableStateOf(false)
        val applied = mutableListOf<String>()
        compose.setContent { HostlessHaloTheme {
            Button(onClick = { draftVisible = true }) { Text("Find plans") }
            if (draftVisible) PlannerSearchDialog("old", { draftVisible = false }) {
                applied += it
                draftVisible = false
            }
        } }
        compose.onNodeWithText("Find plans").performClick()
        compose.layoutSearchDialog()
        compose.onNode(hasSetTextAction()).performTextReplacement("discard this")
        compose.onNodeWithText("Cancel", ignoreCase = true).performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertTrue(applied.isEmpty())
        compose.onNodeWithText("Find plans").performClick()
        compose.layoutSearchDialog()
        compose.onNode(hasSetTextAction()).assertTextContains("old").performTextReplacement("  tickets  ")
        compose.onNodeWithText("Show results").performClick()
        compose.onNode(isDialog()).assertDoesNotExist()
        assertEquals(listOf("tickets"), applied)
    }

    @Test fun plannerDraftKindsAndClearSearchAreIndependent() {
        val requested = mutableListOf<OrganizerKind>()
        var cleared = false
        compose.setContent { HostlessHaloTheme(fontScale = 1.6f) {
            Column(Modifier.fillMaxWidth()) {
                PlannerQuickCreate(true, {}) { requested += it }
                PlannerSearchStatus("tickets") { cleared = true }
            }
        } }
        compose.onNodeWithText("Event").assertIsDisplayed().performClick()
        compose.onNodeWithText("Task").performClick()
        compose.onNodeWithText("Reminder").performClick()
        compose.onNodeWithText("Alarm").performClick()
        compose.onNodeWithText("Timer").performClick()
        assertFalse(cleared)
        compose.onNodeWithText("Clear search").performClick()
        assertTrue(cleared)
        assertEquals(listOf(OrganizerKind.EVENT, OrganizerKind.TASK, OrganizerKind.REMINDER, OrganizerKind.ALARM, OrganizerKind.TIMER), requested)
    }
}
