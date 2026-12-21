package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.data.toolkit.CalcUnit
import com.halo.app.data.toolkit.HaloCalcEngine
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h760dp")
class CalcPriceCompareTest {
    @get:Rule val compose = createComposeRule()

    @Test fun mixedUnitsUseTheSameArithmeticAndPrecisionAsCalc() {
        val first = requireNotNull(packUnitPrice("3,60", "750", PackBasis.WEIGHT, CalcUnit.G))
        val second = requireNotNull(packUnitPrice("6", "1", PackBasis.WEIGHT, CalcUnit.KG))
        val result = PriceComparison(first, second)
        assertEquals("A", result.cheaper)
        assertEquals("20%", result.saving(Locale.US))
        assertEquals("4.80" to "6.00", result.displayedPrices(Locale.US))
        assertEquals("4,80" to "6,00", result.displayedPrices(Locale.GERMANY))
        for (basis in PackBasis.entries) for (unit in basis.units) {
            val amount = HaloCalcEngine.convert("3.25", unit, requireNotNull(basis.base))
            val expected = HaloCalcEngine.calculate("7.99 / ${amount.toPlainString()}").result
            assertEquals(expected, packUnitPrice("7.99", "3,25", basis, unit))
        }
    }

    @Test fun equalAndNearlyEqualPricesAreDistinguishedWithoutFalsePrecision() {
        val first = requireNotNull(packUnitPrice("2", "3", PackBasis.ITEMS, null))
        val second = requireNotNull(packUnitPrice("4", "6", PackBasis.ITEMS, null))
        assertNull(PriceComparison(first, second).cheaper)
        val close = PriceComparison("0.00000001".toBigDecimal(), "0.0000000100001".toBigDecimal())
        assertEquals("<0.01%", close.saving(Locale.US))
        val (a, b) = close.displayedPrices(Locale.US)
        assertNotEquals(a, b)
        assertNotEquals("0.00", a)
    }

    @Test fun incompleteAndIncompatibleInputsHaveNoResult() {
        for (bad in listOf("", "0", "1.5", "-3", "1e2", "1+2", "100000000")) {
            assertNull(packUnitPrice("2.50", bad, PackBasis.ITEMS, null))
        }
        assertNull(packUnitPrice("1", "3", PackBasis.VOLUME, CalcUnit.G))
        assertNull(packUnitPrice("1", "3", PackBasis.WEIGHT, null))
        assertNull(packUnitPrice("1", "3", PackBasis.ITEMS, CalcUnit.KG))
        assertNull(packUnitPrice("3.111", "2", PackBasis.VOLUME, CalcUnit.L))
        assertNull(packUnitPrice("1.11", "2.12345", PackBasis.VOLUME, CalcUnit.L))
    }

    @Test fun largeTypeRejectsStalePricesAndReusesTheUnroundedOperandOnlyOnTap() {
        val used = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) { CalcPriceContent("1+1", {}, { used += it }) }
        }
        fun field(index: Int) = compose.onAllNodes(hasSetTextAction())[index]
        field(0).assertTextContains("2")
        field(1).performTextReplacement("3")
        field(2).performTextReplacement("5")
        field(3).performTextReplacement("5")
        compose.onNodeWithText("Use A · 0.6667").performScrollTo().assertIsDisplayed()
        field(3).performTextReplacement("0")
        compose.onNodeWithText("Copy comparison").assertDoesNotExist()
        field(3).performTextReplacement("5")
        compose.runOnIdle { assertTrue(used.isEmpty()) }
        compose.onNodeWithText("Use A · 0.6667").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(calcOperand(HaloCalcEngine.calculate("2/3").result)), used) }
    }

    @Test fun childKeypadHasNoComparisonOrCopyAction() {
        compose.setContent { HostlessHaloTheme { CalcShortcuts(null, false, {}) {} } }
        compose.onNodeWithText("Compare prices").assertDoesNotExist()
        compose.onNodeWithText("Copy comparison").assertDoesNotExist()
    }
}
