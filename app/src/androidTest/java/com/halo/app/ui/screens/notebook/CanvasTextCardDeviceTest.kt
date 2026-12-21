package com.halo.app.ui.screens.notebook

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.halo.app.ui.theme.HaloTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise dialog focus with the Android window manager and IME. */
@RunWith(AndroidJUnit4::class)
class CanvasTextCardDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun newCardFocusesTextAndOnlyOffersSaveForAnIdea() {
        var draft by mutableStateOf(CanvasTextCardDraft(null))
        var saved: String? = null
        val board = CanvasEditorUiState(loading = false)
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                HaloTheme {
                    CanvasTextCardDialog(draft, board, { draft = draft.copy(text = it) }, {}, { saved = draft.text })
                }
            }
        }
        compose.onNodeWithText("Add text card").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).assertIsFocused().performTextInput("Review")
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals("Review", saved) }
    }
}
