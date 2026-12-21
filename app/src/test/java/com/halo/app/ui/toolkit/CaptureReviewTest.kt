package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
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
class CaptureReviewTest {
    @get:Rule val compose = createComposeRule()

    @Test fun allCaptionsRemainReachableInOrderBeyondTheOldFortyTwoLineLimit() {
        val count = 101
        val all = mutableListOf<Int>()
        var start = 0
        while (start < count) {
            val page = transcriptWindow(count, start, live = false)
            assertEquals(start, page.first)
            all.addAll(page)
            start = page.last + 1
        }
        assertEquals((0 until count).toList(), all)
        assertEquals(100, transcriptWindow(count, null, live = true).last)
        assertEquals(0, transcriptWindow(count, null, live = false).first)
        assertTrue(transcriptWindow(0, 40, live = true).isEmpty())
        assertEquals(0..1, transcriptWindow(2, 99, live = false))
    }

    @Test fun positionsOnTheOriginalRecordingArePreservedWhenFiltering() {
        val lines = List(60) { index -> HaloRecordCaption(index * 5000, (index + 1) * 5000,
            "Line $index", if (index % 2 == 0) 'A' else 'B') }
        val translated = mapOf(5000 to "The first train", 10000 to "The second train")
        assertEquals(listOf(lines[1]), transcriptMatches(lines, translated, " TRAIN ", "B"))
        assertEquals(listOf(lines.first()), transcriptMatches(lines, translated, "line 0", null))
        assertEquals(lines, transcriptMatches(lines, translated, " ", null))
        assertTrue(transcriptMatches(lines, translated, "train", "C").isEmpty())
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun clearAndCloseSearchRestoreTheTranscriptWithoutPlayingIt() {
        val seeks = mutableListOf<Int>()
        val lines = listOf(HaloRecordCaption(0, 5000, "Meet at the station.", 'A'),
            HaloRecordCaption(5000, 10000, "I will bring the tickets.", 'B'))
        compose.setContent {
            var search by remember { mutableStateOf(false) }
            var speaker by remember { mutableStateOf<String?>(null) }
            HostlessHaloTheme {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                        RecordTranscript(lines, mapOf(5000 to "Я принесу билеты."), recording = false,
                            easy = false, searching = search, speaker = speaker, canSeek = true,
                            onSearch = { search = it }, onSpeaker = { speaker = "A" },
                            clearSpeaker = { speaker = null }, onPlay = { seeks += it })
                    }
                }
            }
        }
        compose.saveToolPreview("recorder")
        compose.onNodeWithText("Find").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("билеты")
        compose.onNodeWithText("Meet at the station.").assertDoesNotExist()
        compose.onNodeWithText("All speakers").performClick()
        compose.onNodeWithText("No matching transcript lines.").assertIsDisplayed()
        compose.onNodeWithText("Clear filters").performClick()
        compose.onNodeWithText("Meet at the station.").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("station")
        compose.onNodeWithText("Find").performClick()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        assertTrue(seeks.isEmpty())
        compose.onNodeWithText("00:05").performScrollTo().performClick()
        assertEquals(listOf(5000), seeks)
    }

    @Test fun reviewPagesChangeWithoutStartingPlayback() {
        val lines = List(17) { HaloRecordCaption(it * 5000, it * 5000 + 5000, "Line $it") }
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RecordTranscript(lines, emptyMap(), false, false, false, null, false,
                        {}, {}, {}, { error("Disabled timestamp") })
                }
            }
        }
        compose.onNodeWithText("Earlier").assertIsNotEnabled()
        compose.onNodeWithText("Later").performClick()
        compose.onNodeWithText("Line 0").assertDoesNotExist()
        compose.onNodeWithText("Line 8").assertIsDisplayed()
        compose.onNodeWithText("Later").performClick()
        compose.onNodeWithText("Line 16").assertIsDisplayed()
        compose.onNodeWithText("01:20").assertIsNotEnabled()
        compose.onNodeWithText("Later").assertIsNotEnabled()
        compose.onNodeWithText("Earlier").performClick()
        compose.onNodeWithText("Line 8").assertIsDisplayed()
    }

    @Test fun scanShowsEveryPageAtTheLimitWithoutAllowingAnotherCapture() {
        assertTrue(scanHasRoom(7))
        assertFalse(scanHasRoom(8))
        val selections = mutableListOf<Int>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.6f) {
                ScanPageNavigator(8, 7, true, { selections += it }, { error("Full scan") }, {})
            }
        }
        compose.onNodeWithText("Add page").assertDoesNotExist()
        compose.onNodeWithText("Page 8 of 8").assertHeightIsAtLeast(48.dp).performClick()
        assertTrue(selections.isEmpty())
        compose.onNodeWithText("Page 1").performClick()
        assertEquals(listOf(0), selections)
    }

    @Test fun newPageSourcesAreExplicitAndRespectBusyState() {
        val choices = mutableListOf<String>()
        var enabled by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                Column {
                    ScanPageNavigator(3, null, enabled, {}, { error("Already adding a page") }, {})
                    ScanImportActions(enabled, { choices += "photo" }, { choices += "pdf" })
                }
            }
        }
        compose.onNodeWithText("View pages (3)").assertIsNotEnabled()
        compose.onNodeWithText("Choose PDF").assertIsNotEnabled()
        compose.onNodeWithText("Choose photo").assertIsNotEnabled()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithText("Choose PDF").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Choose photo").assertIsDisplayed().performClick()
        assertEquals(listOf("pdf", "photo"), choices)
    }

    @Test fun scanQuickNavigationStopsAtEachEndAndLocksWhileBusy() {
        var page by mutableIntStateOf(0)
        var enabled by mutableStateOf(true)
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.6f) {
                ScanPageNavigator(3, page, enabled, { page = it }, {}, {})
            }
        }
        compose.onNodeWithContentDescription("Previous page").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Next page").performClick()
        compose.onNodeWithText("Page 2 of 3").assertIsDisplayed()
        compose.runOnIdle { enabled = false }
        compose.onNodeWithContentDescription("Previous page").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Next page").assertIsNotEnabled()
        compose.onNodeWithText("Rotate or reorder").assertIsNotEnabled()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithContentDescription("Next page").performClick()
        compose.onNodeWithContentDescription("Next page").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Previous page").performClick()
        compose.runOnIdle { assertEquals(1, page) }
    }
}
