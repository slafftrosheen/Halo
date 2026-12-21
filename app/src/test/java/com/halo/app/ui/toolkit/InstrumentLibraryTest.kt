package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.app.ui.saveToolPreview
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class InstrumentLibraryTest {
    @get:Rule val compose = createComposeRule()
    private val lines = listOf(CalcHistoryLine("12 × 3", "36"), CalcHistoryLine("2 − 5", "-3"),
        CalcHistoryLine("1 ÷ 4", "0.25"))

    @Test fun queriesPreserveSignsDecimalsAndOperatorMeaning() {
        assertEquals(lines.take(1), matchingCalculations(lines, "12*3"))
        assertEquals(listOf(lines[1]), matchingCalculations(lines, "−3"))
        assertEquals(lines.takeLast(1), matchingCalculations(lines, "1 / 4 = 0.25"))
        assertTrue(matchingCalculations(lines, "1+4").isEmpty())
        assertSame(lines, matchingCalculations(lines, "  "))
        assertTrue(matchesTableTitle("Rīgas budžets 2026.csv", "2026 rigas"))
        assertTrue(matchesTableTitle("Łódź 2026", "lodz"))
        assertFalse(matchesTableTitle("Invoice", "invoice draft"))
        assertFalse(matchesTableTitle("Invoice", "?!"))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun matchingLinesAloneReachReviewAndReusePreservesOriginalInput() {
        val reviews = mutableListOf<List<CalcHistoryLine>>()
        val used = mutableListOf<CalcHistoryLine>()
        compose.setContent {
            HostlessHaloTheme {
                Surface {
                    Column(Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp)) {
                        CalcTapeContent(lines, false, { reviews += it }) { used += it }
                    }
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("36")
        compose.onNodeWithText("2 − 5").assertDoesNotExist()
        compose.saveToolPreview("calculator")
        assertTrue(reviews.isEmpty())
        compose.onNodeWithText("Save matches (1)").performClick()
        assertEquals(listOf(lines.take(1)), reviews)
        compose.onNodeWithText("12 × 3").performClick()
        assertEquals(lines.take(1), used)
    }

    @Test fun historyWithNoReviewActionCanClearAnEmptySearch() {
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    CalcTapeContent(lines, false, null) {}
                }
            }
        }
        compose.onNode(hasSetTextAction()).performTextInput("9999")
        compose.onNodeWithText("No matching calculations").assertIsDisplayed()
        compose.onNodeWithText("Clear search").performClick()
        compose.onNodeWithText("12 × 3").assertIsDisplayed()
        compose.onNodeWithText("Save history to workspace").assertDoesNotExist()
    }

    @Test fun tableActionsWrapAtDoubleTextSizeAndRespectBusyState() {
        var busy by mutableStateOf(true)
        val calls = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                Surface { SheetStartActions(busy, { calls += "new" }, { calls += "import" }) }
            }
        }
        compose.onNodeWithText("Import CSV").assertIsNotEnabled()
        compose.onNodeWithText("Create a table").assertIsNotEnabled()
        compose.runOnIdle { busy = false }
        compose.onNodeWithText("Import CSV").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Create a table").assertIsDisplayed().performClick()
        assertEquals(listOf("import", "new"), calls)
    }
}
