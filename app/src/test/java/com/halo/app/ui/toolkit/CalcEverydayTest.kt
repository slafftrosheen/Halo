package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.data.toolkit.CalcEverydayMode
import com.halo.app.data.toolkit.calculateBill
import com.halo.app.data.toolkit.calculatorPrice
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h760dp")
class CalcEverydayTest {
    @get:Rule val compose = createComposeRule()

    @Test fun splitKeepsEveryCentAndRoundsHalfCentsOnlyOnce() {
        val mode = CalcEverydayMode.SPLIT
        val rounded = requireNotNull(calculateBill(mode, "1,05", "10", "3"))
        assertEquals("0.11", rounded.adjustment.toPlainString())
        assertEquals("1.16", rounded.total.toPlainString())
        assertEquals(listOf(1 to "0.38", 2 to "0.39"), rounded.shares.map { it.count to it.amount.toPlainString() })
        for (price in listOf("0.01", "2,05", "100", "9999999999.99")) {
            for (count in 1..100) {
                val bill = requireNotNull(calculateBill(mode, price, "12.5", count.toString()))
                assertEquals(count, bill.shares.sumOf { it.count })
                assertEquals(bill.total, bill.shares.sumOf { it.amount * it.count.toBigDecimal() })
            }
        }
    }

    @Test fun onlyExactValidPricesCanPrefillAndInvalidFieldsCannotProduceResults() {
        assertEquals("4.05", calculatorPrice("1,35 × 3"))
        for (bad in listOf("1 ÷ 3", "1/0", "0", "-2", "10000000000")) assertEquals("", calculatorPrice(bad))
        val split = CalcEverydayMode.SPLIT
        for (bad in listOf("0", "101", "1.5", "", "-2")) assertNull(calculateBill(split, "1", "10", bad))
        for (bad in listOf("-1", "101", ".5", "1.234", "6e1")) assertNull(calculateBill(split, "1", bad, "1"))
        assertEquals("0.00", calculateBill(CalcEverydayMode.DISCOUNT, "3", "100", "")?.total?.toPlainString())
    }

    @Test fun shareReplacesInputOnlyWhenExplicitlyChosen() {
        val outputs = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme { CalcShortcuts("7 + 3", false, {}) { outputs.add(it) } }
        }
        compose.onNodeWithText("Split bill").performClick()
        compose.onAllNodes(hasSetTextAction())[1].performTextReplacement("3")
        compose.onNodeWithText("2 × 3.33").assertExists()
        compose.runOnIdle { assertTrue(outputs.isEmpty()) }
        compose.onNodeWithText("1 × 3.34").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("3.34"), outputs) }
    }

    @Test fun discountUpdatesLiveAndInvalidPriceDisablesTotal() {
        var result = ""
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) { CalcShortcuts("10", false, {}) { result = it } }
        }
        compose.onNodeWithText("Discount").performClick()
        compose.onNodeWithText("25%").performScrollTo().performClick()
        compose.onNodeWithText("Total · 7.50").assertExists()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("0")
        compose.onNodeWithText("Use total").assertIsNotEnabled()
        compose.onNodeWithText("Total · 7.50").assertDoesNotExist()
        compose.onAllNodes(hasSetTextAction())[0].performTextReplacement("20")
        compose.onNodeWithText("Use total").performClick()
        compose.runOnIdle { assertEquals("15.00", result) }
    }
}
