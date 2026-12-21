package com.halo.app.ui.screens.study

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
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
class StudyLessonFinderTest {
    @get:Rule val compose = createComposeRule()
    private val math = LessonChoice("math", "Fractions", 0, 5, 2)
    private val history = LessonChoice("history", "Rīgas vēsture", 2, 4, 0)
    private val lessons = listOf(math, history)
    private val clicks = mutableListOf<String>()

    private fun show(busy: Boolean = false, dueAvailable: Boolean = true, scale: Float = 1f) {
        compose.setContent {
            HostlessHaloTheme(fontScale = scale) {
                Surface {
                    StudyLessonFinder(lessons, dueAvailable, busy, { clicks += "close" },
                        { clicks += "resume-$it" }, { clicks += "review-$it" })
                }
            }
        }
    }

    @Test fun matchingKeepsOwnerOrderAndDoesNotInspectMaterialContent() {
        assertEquals(lessons, matchingLessons(lessons, " ", LessonFilter.ALL))
        assertEquals(listOf(history), matchingLessons(lessons, "vesture rigas", LessonFilter.MATERIAL))
        assertTrue(matchingLessons(lessons, "rigas", LessonFilter.DUE).isEmpty())
        assertTrue(matchingLessons(lessons, "!", LessonFilter.ALL).isEmpty())
        assertEquals(listOf(math), matchingLessons(lessons, "", LessonFilter.DUE))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun reviewAndResumeAreDistinctActions() {
        show()
        compose.saveToolPreview("study")
        compose.onNodeWithText("Due for review").performClick()
        compose.onNodeWithText(history.title).assertDoesNotExist()
        assertTrue(clicks.isEmpty())
        compose.onNodeWithText("Review cards (2)").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("With materials").performClick()
        compose.onNodeWithText("Review cards (2)").assertDoesNotExist()
        compose.onNodeWithText("Resume").performClick()
        assertEquals(listOf("review-math", "resume-history"), clicks)
    }

    @Test fun resetClearsBothTitleAndCategoryAndBusyBlocksSelection() {
        show(busy = true, dueAvailable = false)
        compose.onNodeWithText("Due for review").assertDoesNotExist()
        compose.onNodeWithText("With materials").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("fractions")
        compose.onNodeWithText("No lessons match this search.").assertIsDisplayed()
        compose.onNodeWithText("Show all lessons").performClick()
        compose.onAllNodesWithText("Resume").assertCountEquals(2)
        compose.onNodeWithText(math.title).assertIsDisplayed()
        compose.onNodeWithText(history.title).assertIsDisplayed()
        compose.onAllNodesWithText("Resume").onFirst().assertIsNotEnabled()
        compose.onNodeWithText("Review cards (2)").assertDoesNotExist()
        assertTrue(clicks.isEmpty())
    }
}
