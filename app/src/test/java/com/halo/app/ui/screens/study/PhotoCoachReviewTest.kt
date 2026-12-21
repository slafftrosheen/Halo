package com.halo.app.ui.screens.study

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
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
class PhotoCoachReviewTest {
    @get:Rule val compose = createComposeRule()
    private val practice = mutableListOf<List<LocalCoachProblem>>()
    private var allowed = true
    private var back = 0
    private fun show(raw: String, scale: Float = 1f, keep: (suspend (String) -> Unit)? = null) {
        val source = CoachReviewSource(raw)
        compose.setContent {
            HostlessHaloTheme(fontScale = scale) {
                Surface {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        PhotoCoachReview(source, { allowed }, { true }, { practice += it }, { back++ }, keep)
                    }
                }
            }
        }
    }

    @Test fun recognitionIsBoundedAndAppliesTheCurrentAdmissionRule() {
        val source = CoachReviewSource("a".repeat(12_001))
        assertTrue(source.clipped)
        assertEquals(12_000, source.text.length)
        val accepted = coachReviewQuestions("27 + 15\n27 + 15\n1/2 + 1/4\n4 ÷ 0\n3 × 8\n2 + 3 = 5") {
            it.operation == CoachOperation.ADD
        }
        assertEquals(2, accepted.size)
        assertTrue(accepted.last() is LocalCoachProblem.Fraction)
        assertTrue(coachReviewQuestions("bad\n".repeat(100) + "27 + 15") { true }.isEmpty())
        assertEquals(12, coachReviewQuestions((1..25).joinToString("\n") { "$it + 25" }) { true }.size)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun correctionsAreReparsedAndOnlyAnExplicitTapStartsPractice() {
        val saved = mutableListOf<String>()
        show("27 + I5") { saved += it }
        compose.onNodeWithText("Practise these questions").assertDoesNotExist()
        compose.onNodeWithTag("coach.review.text").performTextReplacement("27 + 15\n1/2 + 1/4")
        compose.onNodeWithText("Ready to practise · 2").assertIsDisplayed()
        compose.onNodeWithText("27 + 15 = ?").assertIsDisplayed()
        compose.onNodeWithText("42").assertDoesNotExist()
        compose.saveToolPreview("photo-coach")
        assertTrue(practice.isEmpty())
        compose.onNodeWithText("Practise these questions").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(2, practice.single().size)
        assertTrue(saved.isEmpty())
    }

    @Test fun restoreAndDiscardPreserveTheOriginalUntilAChoiceIsMade() {
        show("8 + 14", scale = 1.6f)
        compose.onNodeWithTag("coach.review.text").performTextClearance()
        compose.onNodeWithText("Practise these questions").assertDoesNotExist()
        compose.onNodeWithText("Restore original").performScrollTo().performClick()
        compose.onNodeWithText("8 + 14 = ?").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("coach.review.text").performScrollTo().performTextReplacement("4 + 8")
        compose.onNodeWithText("Back to input").performScrollTo().performClick()
        assertEquals(0, back)
        compose.onNodeWithText("Discard edits").performScrollTo().performClick()
        assertEquals(1, back)
        assertTrue(practice.isEmpty())
    }

    @Test fun failedStudyHandoffRetainsCorrectionAndNeverAutomaticallyRetries() {
        val saved = mutableListOf<String>()
        show("unclear") { saved += it; error("unavailable") }
        compose.onNodeWithTag("coach.review.text").performTextReplacement("  Triangles  ")
        compose.onNodeWithText("Keep text and open Study").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Study did not open. Check your notes before trying again.").performScrollTo().assertIsDisplayed()
        assertEquals(listOf("Triangles"), saved)
        compose.onNodeWithTag("coach.review.text").assertTextContains("Triangles", substring = true)
        assertTrue(practice.isEmpty())
    }

    @Test fun revokedAuthorityBlocksBothActionsEvenWhenTheControlsWereAlreadyVisible() {
        val saved = mutableListOf<String>()
        show("3 × 8") { saved += it }
        compose.onNodeWithText("Practise these questions").assertIsDisplayed()
        compose.runOnIdle { allowed = false }
        compose.onNodeWithText("Practise these questions").performClick()
        compose.onNodeWithText("Keep text and open Study").performScrollTo().performClick()
        assertTrue(saved.isEmpty())
        assertTrue(practice.isEmpty())
    }

    @Test fun worksheetResetRequiresConfirmationAndAllowsReturningToAnUnsolvedQuestion() {
        var resets = 0
        val picked = mutableListOf<Int>()
        val questions = localCoachQuestions(listOf("8 + 14", "9 × 7"), child = true)
        compose.setContent {
            HostlessHaloTheme {
                Column { CoachQuestionPicker(questions, setOf(0), { true }, { picked += it }, { resets++ }) }
            }
        }
        compose.onNodeWithText("Solved 1 of 2").assertIsDisplayed()
        compose.onNodeWithText("Start another worksheet").performClick()
        assertEquals(0, resets)
        compose.onNodeWithText("Keep practising").performClick()
        compose.onNodeWithText("9 × 7 = ?").performClick()
        assertEquals(listOf(1), picked)
        compose.onNodeWithText("Start another worksheet").performClick()
        compose.onNodeWithText("Start another worksheet").performClick()
        assertEquals(1, resets)
    }
}
