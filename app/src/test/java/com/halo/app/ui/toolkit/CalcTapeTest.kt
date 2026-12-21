package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class CalcTapeTest {
    @get:Rule val compose = createComposeRule()

    private fun screen(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                HostlessHaloTheme {
                    Column(Modifier.width(328.dp).height(600.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
                }
            }
        }
    }

    @Test fun selectingAndFilteringKeepsOnlyVisibleRowsInReview() {
        val lines = listOf(CalcHistoryLine("8+1", "9"), CalcHistoryLine("2+3", "5"), CalcHistoryLine("8+1", "9"))
        val reviews = mutableListOf<List<CalcHistoryLine>>()
        val used = mutableListOf<String>()
        screen { CalcTapeContent(lines, false, { reviews += it }, { used += it }) {} }
        compose.onNodeWithContentDescription("Select calculation 1").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Select calculation 3").performScrollTo().performClick()
        compose.onNodeWithText("Sum = 18").assertExists()
        compose.onNodeWithText("Use sum").performScrollTo().performClick()
        assertEquals(listOf("18"), used)
        assertTrue(reviews.isEmpty())
        compose.onNodeWithText("Save selected").performScrollTo().performClick()
        assertEquals(listOf(lines[0], lines[2]), reviews.single())
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("2+3")
        compose.onNodeWithText("Use sum").assertDoesNotExist()
        compose.onNodeWithText("Save matches (1)").performScrollTo().performClick()
        assertEquals(listOf(lines[1]), reviews.last())
    }

    @Test fun aChildCanReusePreciseAnswersWithoutWorkspaceActions() {
        val value = HaloCalcEngine.calculate("2/3").result
        val line = CalcHistoryLine("2÷3", HaloCalcEngine.display(value))
        val used = mutableListOf<String>()
        screen { CalcTapeContent(listOf(line), false, null, { used += it }) {} }
        compose.onNodeWithText("Use result").performScrollTo().performClick()
        assertEquals(listOf(calcOperand(value)), used)
        compose.onNodeWithContentDescription("Select calculation 1").performClick()
        compose.onNodeWithText("Save selected").assertDoesNotExist()
        compose.onNodeWithText("Save history to workspace").assertDoesNotExist()
    }

    @Test fun equalsAndSaveOperateOnTheVisibleResult() {
        var editor by mutableStateOf(CalcEditor().replace("2×3"))
        val reviews = mutableListOf<List<CalcHistoryLine>>()
        screen {
            CalcInputPanel(editor, { editor = it }, false, false, false, 0,
                evaluate = {
                    val next = requireNotNull(editor.calculationInput())
                    editor = editor.evaluated(calcOperand(HaloCalcEngine.calculate(next).result), next)
                }, explain = null, onReview = { reviews += it })
        }
        compose.onNodeWithContentDescription("Calculate").performClick()
        compose.onNodeWithContentDescription("Repeat × 3").performClick()
        compose.onNodeWithText("18").assertExists()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(listOf(CalcHistoryLine("6×3", "18")), reviews.single())
        compose.onNodeWithText("Use result").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals("18", editor.text)
            assertNull(editor.answer)
        }
    }
}
