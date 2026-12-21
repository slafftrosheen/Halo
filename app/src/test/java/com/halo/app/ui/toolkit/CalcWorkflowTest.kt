package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.toolkit.CalcUnit
import com.halo.app.data.toolkit.CalcUnitKind
import com.halo.app.data.toolkit.HaloCalcEngine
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
class CalcWorkflowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun comparisonsReuseOwnerArithmeticAndExcludeOtherQuantitiesAndCurrency() {
        for (from in CalcUnit.entries) {
            val options = localEquivalents("1,5 + 2", from)
            if (from.kind == CalcUnitKind.CURRENCY) {
                assertTrue(options.isEmpty())
                continue
            }
            assertEquals(CalcUnit.entries.filter { it.kind == from.kind && it != from }, options.map { it.unit })
            for (option in options) {
                val expected = HaloCalcEngine.convert("1,5 + 2", from, option.unit)
                assertEquals(0, expected.compareTo(HaloCalcEngine.calculate(option.operand).result))
            }
        }
        assertTrue(localEquivalents("1/0", CalcUnit.M).isEmpty())
        assertTrue(localEquivalents("(", CalcUnit.M).isEmpty())
    }

    @Test fun reuseNeverCalculatesWithTheRoundedLabel() {
        val value = HaloCalcEngine.convert("1", CalcUnit.M, CalcUnit.FT)
        val operand = calcOperand(value)
        assertNotEquals(HaloCalcEngine.display(value), operand)
        assertEquals(0, value.compareTo(HaloCalcEngine.calculate(operand).result))
        assertEquals("100", calcOperand("100.00".toBigDecimal()))
        assertEquals("0", calcOperand("0.00".toBigDecimal()))
        assertEquals("1E+200", calcOperand("1E+200".toBigDecimal()))
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun convertingRevealsSaveAndReuseInsideAShortPane() {
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.width(310.dp).height(204.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    CalcConversion("12.5", adult = true, onReview = {}) {}
                }
            }
        }
        compose.onNodeWithText("Convert").performScrollTo().performClick()
        compose.onNodeWithText("1250 cm").assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsDisplayed()
        compose.onNodeWithText("Use number in calculator").assertIsDisplayed()
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun changingAnEquivalentAndReturningToThePanePreservesTheExactOperand() {
        var open by mutableStateOf(true)
        val used = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                val drafts = rememberSaveableStateHolder()
                Surface {
                    if (open) drafts.SaveableStateProvider("units") {
                        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            CalcConversion("1", adult = false) { used += it }
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Convert").performClick()
        compose.onNodeWithText("100 cm").assertExists()
        compose.onNodeWithText("ft").performScrollTo().performClick()
        compose.onNodeWithText("ft").assertIsSelected()
        compose.runOnIdle { open = false }
        compose.onNodeWithText("Convert").assertDoesNotExist()
        compose.runOnIdle { open = true }
        compose.onNodeWithText("ft").assertIsSelected()
        assertTrue(used.isEmpty())
        compose.onNodeWithText("Use number in calculator").performScrollTo().performClick()
        assertEquals(listOf(calcOperand(HaloCalcEngine.convert("1", CalcUnit.M, CalcUnit.FT))), used)
        compose.saveToolPreview("calc-convert")
        compose.onNode(hasSetTextAction()).performTextReplacement("7")
        compose.onNodeWithText("Use number in calculator").assertDoesNotExist()
        compose.onNodeWithText("Use calculator input · 1").performClick()
        compose.onNode(hasSetTextAction()).assertTextContains("1")
        compose.onNodeWithText("Get latest ECB rates").assertDoesNotExist()
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun onlyAdultsCanReviewTheCurrentConversionAndChangingInputClearsSave() {
        var adult by mutableStateOf(false)
        val drafts = mutableListOf<CalcLibraryDraft>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp)) {
                    CalcConversion("1", adult = adult, onReview = { drafts += it }) {}
                }
            }
        }
        compose.onNodeWithText("Convert").performScrollTo().performClick()
        compose.onNodeWithText("100 cm").assertExists()
        compose.onNodeWithText("Save").assertDoesNotExist()
        compose.runOnIdle { adult = true }
        compose.onNodeWithText("Save").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(CalcLibraryDraft("Length · 1 m → 100 cm", "1 m = 100 cm"), drafts.single())
        compose.onNodeWithText("ft").performScrollTo().performClick()
        compose.onNodeWithText("Save").performScrollTo().performClick()
        val feet = calcOperand(HaloCalcEngine.convert("1", CalcUnit.M, CalcUnit.FT))
        assertEquals("1 m = $feet ft", drafts.last().body)
        compose.onNode(hasSetTextAction()).performTextReplacement("9".repeat(CALC_LIMIT + 1))
        compose.onNodeWithText("Convert").assertIsNotEnabled()
        compose.onNodeWithText("Save").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performTextReplacement("7")
        compose.onNodeWithText("Convert").assertIsEnabled()
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun graphChangesRemoveStaleSamplesAndOfferRangeRecovery() {
        compose.setContent {
            HostlessHaloTheme {
                Surface {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) { CalcGraph() }
                }
            }
        }
        compose.onNodeWithText("Plot").performClick()
        compose.onNodeWithContentDescription("Graph of x^2").assertExists()
        compose.onNodeWithText("sin(x)").performClick()
        compose.onNodeWithContentDescription("Graph of x^2").assertDoesNotExist()
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("20")
        compose.onNodeWithText("Plot").performClick()
        compose.onNodeWithText("Set minimum x", substring = true).assertExists()
        compose.onNodeWithText("Reset range").performClick()
        compose.onNodeWithText("Plot").performClick()
        compose.onNodeWithContentDescription("Graph of sin(x)").assertExists()
        compose.saveToolPreview("calc-graph")
        compose.onAllNodes(hasSetTextAction())[2].performTextReplacement("2")
        compose.onNodeWithContentDescription("Graph of sin(x)").assertDoesNotExist()
    }
}
