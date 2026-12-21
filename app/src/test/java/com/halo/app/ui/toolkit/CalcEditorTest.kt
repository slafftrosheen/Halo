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
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.di.tools.host.HaloLocalInstrumentTools
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.runtime.cognition.tools.ToolFeatureOperability
import com.halo.runtime.cognition.tools.ToolRegistry
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class CalcEditorTest {
    @get:Rule val compose = createComposeRule()

    @Test fun keypadRespectsSelectionAndUndoDoesNotRecordCursorMotion() {
        val start = CalcEditor().input(TextFieldValue("18+22", TextRange(4, 3)))
        val changed = start.key("6")
        assertEquals("18+62", changed.text)
        assertEquals(TextRange(4), changed.field.selection)
        assertEquals("18+2", changed.erase().text)
        assertEquals(start.entry, changed.undo().entry)
        assertEquals(changed.entry, changed.undo().redo().entry)
        assertTrue(changed.undo().key("3").future.isEmpty())
        assertEquals("18+2", start.erase().text)
        val moved = changed.input(changed.field.copy(selection = TextRange(0)))
        assertEquals(changed.past, moved.past)
        assertEquals(moved, moved.erase())
    }

    @Test fun groupsFunctionsAndResultChainingRespectFullPrecision() {
        val inGroup = CalcEditor().key("(").key("1").key("+").key("2")
        assertTrue(inGroup.canClose)
        val multiplied = inGroup.key(")").key("×").key("3")
        assertEquals("9", calcPreview(multiplied.text))
        val selected = multiplied.input(multiplied.field.copy(selection = TextRange(5)))
        assertEquals("(1+2)×3", selected.key("(").erase().text)
        val sqrt = CalcEditor().input(TextFieldValue("4+25", TextRange(2, 4))).key("sqrt(")
        assertEquals("4+sqrt(25)", sqrt.text)
        assertEquals("9", calcPreview(sqrt.text))
        val negative = CalcEditor().replace("1-4").evaluated("-3")
        assertEquals("9", calcPreview(negative.key("^").key("2").text))
        assertEquals("abs(-3)", negative.key("abs(").text)
        val exact = calcOperand(HaloCalcEngine.calculate("2/3").result)
        val answer = CalcEditor().replace("2÷3").evaluated(exact)
        assertEquals(exact + "×", answer.key("×").text)
        assertEquals(exact, answer.replace("").undo().answer)
        assertEquals("5", answer.key("5").text)
        assertNull(answer.input(TextFieldValue("2÷3", TextRange(0))).answer)
    }

    @Test fun lengthLimitAndErrorsNeverShowAStaleOrPartialResult() {
        val editor = CalcEditor().replace("9".repeat(180))
        val refused = editor.key("7")
        assertTrue(refused.overLimit)
        assertEquals(editor.text, refused.text)
        assertFalse(refused.erase().overLimit)
        assertNull(calcPreview("1/0"))
        assertNull(calcPreview("12+"))
        assertNull(calcPreview("not a formula"))
        var many = CalcEditor()
        repeat(75) { many = many.key("8") }
        assertEquals(40, many.past.size)
        assertEquals("2", CalcEditor().replace("2😀").erase().text)
    }

    @Test fun localizedExamplesUseTheSameArithmeticAsTypedToolCalls() {
        for (text in listOf("15% of 84", "15% no 84", "15% z 84", "15% от 84"))
            assertEquals("12.6", calcPreview(text))
        for (text in listOf("Split 62 by 3", "Sadali 62 ar 3", "Podziel 62 przez 3", "Раздели 62 на 3"))
            assertEquals(HaloCalcEngine.calculate("62/3").result, HaloCalcEngine.calculate(text).result)
        for (prefix in listOf("What is", "Cik ir", "Ile to", "Сколько будет"))
            assertEquals("36", calcPreview("$prefix (8 + 4) × 3?"))
    }

    @Test fun localizedInputIsAlsoEvaluatedByTheRegisteredOwner() = runBlocking {
        val tools = HaloLocalInstrumentTools()
        val descriptors = tools.definitions().map { requireNotNull(HaloLocalInstrumentTools.descriptor(it)) }
        val registry = ToolRegistry(listOf(tools), descriptors)
        val feature = ToolFeatureOperability("calculator", setOf("halo_calc_evaluate", "halo_calc_convert"))
        val issues = registry.operabilityReport(listOf(feature))
        assertTrue(issues.toString(), issues.isEmpty())
        for (expression in listOf("Cik ir 12,5% no 80?", "Podziel 62 przez 3", "Раздели 90 на 3", "sqrt(4)")) {
            val reply = tools.execute(ToolCall("math", "halo_calc_evaluate", mapOf("expression" to expression)))
            val value = JSONObject((reply as ToolExecutionResult.Success).output).getString("value")
            assertEquals(calcPreview(expression), HaloCalcEngine.display(value.toBigDecimal()))
        }
    }

    @Test fun previewDoesNotWriteToHistoryAndClearIsReversible() {
        val editor = mutableStateOf(CalcEditor())
        var writes = 0
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                HostlessHaloTheme {
                    Column(Modifier.width(328.dp).height(454.dp).verticalScroll(rememberScrollState())) {
                        CalcHeader({}, editor.value) { editor.value = it }
                        CalcInputPanel(editor.value, { editor.value = it }, false, false, false, 0,
                            evaluate = {
                                writes++
                                editor.value = editor.value.evaluated(calcOperand(HaloCalcEngine.calculate(editor.value.text).result))
                            }, explain = null)
                    }
                }
            }
        }
        compose.onNodeWithText("0").assertIsDisplayed()
        compose.onNodeWithText("6").performClick()
        compose.onNodeWithText("×").performClick()
        compose.onNodeWithText("7").performClick()
        compose.onNodeWithText("42").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, writes) }
        compose.onNodeWithContentDescription("Calculate").performClick()
        compose.onNodeWithText("Result").assertIsDisplayed()
        compose.onNodeWithContentDescription("Clear expression").performClick()
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.onNodeWithText("42").assertIsDisplayed()
        compose.onNodeWithContentDescription("Redo").performClick()
        compose.onNodeWithText("42").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, writes) }
    }
}
