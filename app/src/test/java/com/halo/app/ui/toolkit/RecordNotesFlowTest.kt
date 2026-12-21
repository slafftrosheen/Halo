package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.app.ui.workspace.WorkspaceNoteDestination
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class RecordNotesFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun matchingPlannerTitleNeverSplitsAnEmojiOrRewritesTheOriginalTasks() {
        val long = "A".repeat(159)
        val draft = " - Call Sam\n• Confirm\n\n- Call Sam\n$long🎧\n - "
        assertEquals(listOf("Call Sam", "Confirm", long), recordingTaskChoices(draft))
        assertTrue(recordingTaskChoices("  - \n • ").isEmpty())
    }

    @Test fun localizedSectionsAndOnlyTheRequestedCaptionsAreIncluded() {
        val lines = listOf(HaloRecordCaption(1500, 1700, "One", 'B'))
        val labels = RecordNoteLabels("Lēmumi", "Darbi", "Teksts", "Saīsināts")
        val translations = mapOf(1500 to "Viens", 2500 to "Outside selection")
        assertEquals("Darbi\nCall\n\nTeksts\n00:01.5 Runātājs B · One\nViens",
            recordingNotesText("", "Call", lines, translations, "Runātājs", labels))
        assertEquals("Lēmumi\nYes", recordingNotesText("Yes", "", emptyList(), translations, "Runātājs", labels))
    }

    @Test fun choosingSecondTaskDoesNotSaveNotesOrAutomaticallySelectFirstTask() {
        val proposed = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                Box(Modifier.width(280.dp).fillMaxHeight()) {
                    RecordNotesContent(RecordNoteStep.WRITE, "", "", "First\n• Second", false,
                        emptyList(), emptyMap(), "Speaker", {}, {}, {}, {}, { proposed += it }, {},
                        { _, _, _ -> fail("Unexpected save") })
                }
            }
        }
        compose.onNodeWithText("Prepare reminder").performScrollTo().performClick()
        compose.onNodeWithText("First").assertIsDisplayed()
        compose.runOnIdle { assertTrue(proposed.isEmpty()) }
        compose.onNodeWithText("Second").performClick()
        compose.runOnIdle { assertEquals(listOf("Second"), proposed) }
    }

    @Test fun exactPreviewSavedOnlyAfterDestinationAndIgnoresLateTranslations() {
        val saved = mutableListOf<Triple<WorkspaceNoteDestination, String, String>>()
        val translations = mutableStateMapOf(1000 to "Approved")
        compose.setContent {
            HostlessHaloTheme {
                var include by remember { mutableStateOf(false) }
                RecordNotesContent(RecordNoteStep.WRITE, "  Agenda ", "", "", include,
                    listOf(HaloRecordCaption(1000, 1800, "Yes")), translations, "Speaker",
                    {}, {}, {}, { include = it }, {}, {},
                    { destination, title, body -> saved += Triple(destination, title, body) })
            }
        }
        compose.onNodeWithText("Preview notes").assertIsNotEnabled()
        compose.onNodeWithText("Include timestamped transcript").performScrollTo().performClick()
        compose.onNodeWithText("Preview notes").performClick()
        compose.onNodeWithText("Approved").assertIsDisplayed()
        compose.runOnIdle { translations[1000] = "Late translation" }
        compose.onNodeWithText("Keep notes").performClick()
        compose.runOnIdle { assertTrue(saved.isEmpty()) }
        compose.onNodeWithText("Open in Notes").performClick()
        compose.runOnIdle {
            assertEquals(listOf(Triple(WorkspaceNoteDestination.NOTES, "Agenda", "Transcript\n00:01.0 · Yes\nApproved")), saved)
        }
    }
}
