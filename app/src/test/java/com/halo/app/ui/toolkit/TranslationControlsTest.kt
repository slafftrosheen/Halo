package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class TranslationControlsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun languageMatchesCodeNativeEnglishAndInterfaceNames() {
        val french = TranslationLanguage(HaloScanLanguage("fr", "French"), "Franču")
        for (term in listOf(" FR ", " français ", "francais", "French", "francu")) {
            assertTrue(term, french.matches(term))
        }
        assertFalse(french.matches("lv"))
    }

    @Test fun editReversedPhrasePicksTheCorrectSpeakerAndProtectsDrafts() {
        val forward = TranslationTurn("Thank you!", "Paldies!", "lv", false)
        val backward = TranslationTurn("Paldies!", "Thank you!", "en", false)
        val source = forward.asPhraseDraft("en", conversation = true)
        assertEquals(PhraseDraft("Thank you!", reply = false, swap = false), source)
        assertFalse(source.wouldReplace("Thank you!", "reply"))
        assertTrue(source.wouldReplace("other", ""))
        val reply = backward.asPhraseDraft("en", conversation = true)
        assertEquals(PhraseDraft("Paldies!", reply = true, swap = false), reply)
        assertFalse(reply.wouldReplace("other", ""))
        assertTrue(reply.wouldReplace("", "other"))
        val swapped = backward.asPhraseDraft("en", conversation = false)
        assertEquals(PhraseDraft("Paldies!", reply = false, swap = true), swapped)
        assertTrue(swapped.wouldReplace("other", ""))
        assertFalse(swapped.wouldReplace("", "other"))
    }

    @Test fun searchingOnlyChangesLanguageOnExplicitSelection() {
        var selected = "en"
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                TranslationLanguageList("en", "ru") { selected = it }
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("en")
        compose.onNodeWithText("French").assertDoesNotExist()
        compose.onNodeWithText("English").assertIsSelected()
        compose.onNode(hasSetTextAction()).performTextReplacement("Deutsch")
        compose.onNodeWithText("English").assertDoesNotExist()
        assertEquals("en", selected)
        compose.onNodeWithText("German").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals("de", selected)
    }

    @Test fun restoreWorksOnceAndTypingANewDraftForgetsClearedText() {
        var input by mutableStateOf("A draft")
        compose.setContent {
            HostlessHaloTheme { TranslationTextEditor(input, "en", true) { input = it } }
        }
        compose.onNodeWithContentDescription("Clear text").performClick()
        assertEquals("", input)
        compose.onNodeWithContentDescription("Restore text").performClick()
        assertEquals("A draft", input)
        compose.onNodeWithContentDescription("Clear text").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("New draft")
        compose.onNode(hasSetTextAction()).performTextClearance()
        compose.onNodeWithContentDescription("Restore text").assertDoesNotExist()
    }
}
