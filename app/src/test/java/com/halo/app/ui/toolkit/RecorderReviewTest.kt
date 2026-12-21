package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class RecorderReviewTest {
    @get:Rule val compose = createComposeRule()

    @Test fun timeTargetsAreAbsoluteAndTheClipEndIsExclusive() {
        val window = HaloRecordWindow(61_500, 63_000)
        assertEquals(61_500, recordJumpTarget("01", "01.5", window))
        assertEquals(62_999, recordJumpTarget("1", "2,999", window))
        assertNull(recordJumpTarget("01", "1.499", window))
        assertNull(recordJumpTarget("1", "03", window))
        assertNull(recordJumpTarget("0", "62", window))
        assertNull(recordJumpTarget("-1", "2", window))
        assertNull(recordJumpTarget("1", "2.1234", window))
        assertNull(recordJumpTarget("1", "2.1.1", window))
        assertNull(recordJumpTarget("9999999999", "2", window))
        assertEquals("01:01.5", recordTime(61_500))
        assertEquals("01:02.009", recordTime(62_009))
    }

    @Test fun highlightingPreservesOriginalWordsAndCase() {
        val words = "East east EAST"
        val result = transcriptHighlight(words, " East ", SpanStyle())
        assertEquals(words, result.text)
        assertEquals(listOf(0, 5, 10), result.spanStyles.map { it.start })
        assertEquals(listOf(4, 9, 14), result.spanStyles.map { it.end })
        assertTrue(transcriptHighlight(words, " ", SpanStyle()).spanStyles.isEmpty())
    }

    @Test fun jumpsAndSkipsRespectClipAndNeverStartPlayback() {
        val seeks = mutableListOf<Int>()
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.width(288.dp).verticalScroll(rememberScrollState())) {
                    RecordPlaybackPanel(HaloRecordWindow(11_500, 20_000), 15_000, false, false, 1f,
                        true, { fail("Unexpected playback") }, { seeks += it }, {})
                }
            }
        }
        compose.onNodeWithContentDescription("Back 10 seconds").performClick()
        compose.onNodeWithContentDescription("Forward 10 seconds").performClick()
        assertEquals(listOf(11500, 19999), seeks)
        compose.onNodeWithText("Jump to time").performClick()
        compose.layoutSearchDialog()
        val seconds = compose.onAllNodes(hasSetTextAction())[1]
        seconds.performTextReplacement("20")
        compose.onNodeWithText("Jump").assertIsNotEnabled()
        seconds.performTextReplacement("12.34")
        compose.onNodeWithText("Jump").performClick()
        assertEquals(listOf(11500, 19999, 12340), seeks)
    }

    @Test fun revealPlaybackLineDoesNotSeekOrAutoscroll() {
        val lines = List(25) { HaloRecordCaption(it * 1000, it * 1000 + 1000, "Sample $it") }
        var paused = false
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    RecordTranscript(lines, emptyMap(), false, false, false, null, true,
                        {}, {}, {}, { fail("Unexpected seek") }, currentStartMs = 16_000,
                        onPause = { paused = true })
                }
            }
        }
        compose.onNodeWithText("Sample 0").assertExists()
        compose.onNodeWithText("Sample 16").assertDoesNotExist()
        compose.onNodeWithText("Show current line").performClick()
        compose.onNodeWithText("Sample 16").assertExists()
        compose.onNodeWithText("Current line").assertExists()
        compose.onNodeWithText("Pause").performClick()
        assertTrue(paused)
    }
}
