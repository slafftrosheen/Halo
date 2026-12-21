package com.halo.app.ui.screens.study

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.halo.app.ui.theme.HaloTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class StudyReviewQuestionFaceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun commonQuestionAndRevealActionFitInAShortPanel() {
        var requests = 0
        compose.setContent {
            HaloTheme(darkTheme = false) {
                Column(Modifier.size(280.dp, 280.dp)) {
                    StudyReviewQuestionFace("How many sides does a square have?")
                    StudyShowAnswer(true) { requests++ }
                }
            }
        }
        compose.onNodeWithText("Show answer").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test fun showsOnlySavedQuestionAndHonestQuestionLabel() {
        compose.setContent {
            HaloTheme(darkTheme = true) {
                StudyReviewQuestionFace("Why does light bend through glass?")
            }
        }
        compose.onNodeWithText("Question").assertExists()
        compose.onNodeWithText("Why does light bend through glass?").assertExists()
    }
}
