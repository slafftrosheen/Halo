package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HostlessHaloTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class ScanTranslateBetaTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pdfRangeHonorsRemainingSpaceAndDocumentBounds() {
        assertEquals(9..16, scanPdfPages("9", "16", 25, 8))
        assertEquals(25..25, scanPdfPages("25", "25", 25, 1))
        assertNull(scanPdfPages("9", "16", 25, 7))
        assertNull(scanPdfPages("25", "26", 25, 2))
        assertNull(scanPdfPages("0", "1", 25, 2))
        assertNull(scanPdfPages("4", "3", 25, 2))
        assertNull(scanPdfPages("", "3", 25, 2))
    }

    @Test fun pdfPickerCanOpenTheLastPagesOfALongFileAndRejectsAnInvalidRange() {
        val imports = mutableListOf<IntRange>()
        compose.setContent {
            HostlessHaloTheme { ScanPdfPagesDialog(20, 3, {}) { imports += it } }
        }
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("19")
        compose.onAllNodes(hasSetTextAction())[1].assertTextContains("20")
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("18")
        compose.onNodeWithText("Add pages").assertIsNotEnabled()
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("20")
        compose.onNodeWithText("Add pages").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf(19..20), imports)
    }

    @Test fun scanSearchWrapsBothWaysAndResetCanBeUndone() {
        val edits = ScanReviewEdits("Line and LINE", "Sample")
        val matches = scanReviewMatches(edits.original, "line")
        assertEquals(listOf(TextRange(0, 4), TextRange(9, 13)), matches)
        assertEquals(matches.first(), scanReviewMove(matches, matches.last(), previous = false))
        assertEquals(matches.last(), scanReviewMove(matches, matches.first(), previous = true))
        assertTrue(scanReviewMatches(edits.original, " ").isEmpty())
        val corrected = TextFieldValue("Line and word", TextRange(13))
        edits.edit(corrected)
        edits.edit(TextFieldValue(edits.original))
        edits.undo()
        assertEquals(corrected, edits.text)
        assertFalse(edits.canUndo)
    }

    @Test fun offlineStatusChecksBothLanguagesWithoutRequestingEnglish() = runBlocking {
        val checked = mutableListOf<String>()
        assertEquals(setOf("lv"), missingTranslationPacks("lv", "pl") { checked += it; it == "pl" })
        assertEquals(listOf("lv", "pl"), checked)
        assertEquals(emptySet<String>(), missingTranslationPacks("en", "en") { error("English is bundled") })
    }

    @Test fun longPastedTranslationDoesNotSubmitAPartialPhrase() {
        assertFalse(translationInputReady("   "))
        assertTrue(translationInputReady("a".repeat(4000)))
        assertFalse(translationInputReady("a".repeat(3999) + "😀"))
    }

    @Test fun offlineLanguageReviewFitsNarrowDisplayAtLargeFontSize() {
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.width(232.dp)) { TranslationPackDetails("pl", "lv", setOf("lv"), false) }
            }
        }
        compose.onNodeWithText("Polish").assertIsDisplayed()
        compose.onNodeWithText("Ready offline").assertIsDisplayed()
        compose.onNodeWithText("Latvian").assertIsDisplayed()
        compose.onNodeWithText("Download needed").assertIsDisplayed()
    }
}
