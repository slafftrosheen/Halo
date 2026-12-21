package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
class RecordTranscriptNavigationTest {
    @get:Rule val compose = createComposeRule()

    private fun lines(count: Int) = List(count) {
        HaloRecordCaption(it * 1000, (it + 1) * 1000, "Sample $it", if (it % 2 == 0) 'A' else 'B')
    }

    @Test fun liveTailFollowsNewLinesAndStoppedPagesStayPut() {
        assertNull(recordPageOffset(0, 0, false))
        assertEquals(0, recordPageOffset(-1, 17, false))
        assertEquals(3592, recordPageOffset(Int.MAX_VALUE, 3600, false))
        assertEquals(8, recordPageOffset(1, 17, true))
        assertNull(recordPageOffset(2, 17, true))
        assertEquals(24..24, transcriptWindow(25, recordPageOffset(2, 17, true), true))
        assertEquals(16..23, transcriptWindow(25, recordPageOffset(2, 17, false), false))
    }

    @Test fun transcriptContextCannotReadBeyondATrim() {
        val raw = lines(6)
        val active = haloRecordCaptionLines(raw, HaloRecordWindow(1000, 4000))
        assertNull(recordLineContext(active, raw.first()))
        assertNull(recordLineContext(listOf(raw[2]), raw[2]))
        assertEquals(RecordLineContext(null, raw[2]), recordLineContext(active, raw[1]))
        assertEquals(RecordLineContext(raw[1], raw[3]), recordLineContext(active, raw[2]))
        assertEquals(RecordLineContext(raw[2], null), recordLineContext(active, raw[3]))
    }

    @Test fun speakerCountsIncludeUnlabelledLinesOnlyUnderAllSpeakers() {
        val captions = lines(3) + HaloRecordCaption(3000, 4000, "Other")
        var selected by mutableStateOf<String?>("A")
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                RecordSpeakerSelection(captions, selected) { selected = it }
            }
        }
        compose.onNodeWithText("Lines · 2").assertIsSelected()
        compose.onNodeWithText("Lines · 1").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals("B", selected)
        compose.onNodeWithText("Lines · 4").performClick()
        assertNull(selected)
    }

    @Test fun pagePreviewRequiresConfirmationAndNeverSeeks() {
        val captions = lines(17)
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RecordTranscript(captions, emptyMap(), false, false, false, null, true,
                        {}, {}, {}, { fail("Unexpected seek") })
                }
            }
        }
        val pages = compose.onNodeWithText("1–8 of 17")
        pages.assertHeightIsAtLeast(48.dp).performClick()
        compose.layoutSearchDialog()
        compose.onNodeWithText("Last page").performScrollTo().performClick()
        compose.onNodeWithText("Page 3 of 3").assertExists()
        compose.onNodeWithText("Cancel").performClick()
        pages.performClick()
        compose.layoutSearchDialog()
        compose.onNodeWithText("Page 1 of 3").assertExists()
        compose.onNodeWithContentDescription("Next transcript page").performScrollTo().performClick()
        compose.onNodeWithText("Show page").performClick()
        compose.onNodeWithText("Sample 8").assertExists()
        compose.onNodeWithText("Sample 0").assertDoesNotExist()
    }

    @Test fun followingIsOptInAndManualPagingTurnsItOff() {
        val captions = lines(25)
        var current by mutableIntStateOf(16000)
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RecordTranscript(captions, emptyMap(), false, false, false, null, true,
                        {}, {}, {}, { fail("Unexpected seek") }, currentStartMs = current)
                }
            }
        }
        val follow = compose.onNodeWithText("Follow playback")
        follow.assertIsNotSelected().performClick()
        compose.onNodeWithText("Sample 16").assertExists()
        compose.runOnIdle { current = 24000 }
        compose.onNodeWithText("Sample 24").assertExists()
        compose.onNodeWithText("Earlier").performClick()
        follow.assertIsNotSelected()
        compose.runOnIdle { current = 0 }
        compose.onNodeWithText("Sample 16").assertExists()
    }

    @Test fun translatedMatchCanRevealTheSelectedSpeakerWithoutExposingOtherSpeakers() {
        val captions = lines(5)
        val translated = mutableStateMapOf(0 to "Bonjour")
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RecordTranscript(captions, translated, false, true, true, "A", false,
                        {}, {}, {}, { fail("Disabled playback") })
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("demain")
        compose.onNodeWithText("No matching transcript lines.").assertExists()
        compose.runOnIdle { translated[2000] = "À demain" }
        compose.onNodeWithText("Sample 2").assertExists()
        compose.onNodeWithText("Show nearby lines").assertHeightIsAtLeast(48.dp).performScrollTo().performClick()
        compose.onNodeWithText("Bonjour").assertExists()
        compose.onNodeWithText("Sample 4").assertExists()
        compose.onNodeWithText("Sample 1").assertDoesNotExist()
        compose.onNodeWithText("Sample 3").assertDoesNotExist()
        compose.onNodeWithText("Hide nearby lines").performScrollTo().performClick()
        compose.onNodeWithText("Bonjour").assertDoesNotExist()
    }
}
