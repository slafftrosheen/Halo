package com.halo.app.ui.toolkit

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.halo.app.data.toolkit.HaloCalcEngine
import org.junit.Assert.*
import org.junit.Test

class CalcReuseTest {
    private fun CalcEditor.submit(): CalcEditor {
        val input = requireNotNull(calculationInput())
        return evaluated(calcOperand(HaloCalcEngine.calculate(input).result), input)
    }

    @Test fun repeatUsesTheTopLevelOperationAndOneUndoRestoresThePreviousAnswer() {
        for ((input, expected) in mapOf("2+3×4" to "26", "5−(1+2)" to "-1", "3×-2" to "12",
            "8÷4" to "0.5", "1,5 + 2,5" to "6.5", "1e-3 + 2E-2" to "0.041", "10+50%" to "11")) {
            val first = CalcEditor().replace(input).submit()
            val next = first.submit()
            assertEquals(input, expected, next.answer)
            assertEquals(first.entry, next.undo().entry)
            assertEquals(next.entry, next.undo().redo().entry)
            assertEquals(first.text, first.calculationInput(retry = true))
        }
        val repeated = CalcEditor().replace("100-15").submit().submit().submit()
        assertEquals("70−15", repeated.text)
        assertEquals("55", repeated.answer)
        for (input in listOf("7", "1E-15", "-2", "sqrt(9)", "(5+2)", "2^3", "split 60 by 4")) {
            assertNull(input, CalcEditor().replace(input).submit().calculationInput())
        }
    }

    @Test fun historyKeepsPrecisionAndReplacesOnlyTheIntendedOperand() {
        val value = HaloCalcEngine.calculate("2/3").result
        val line = CalcHistoryLine("2÷3", HaloCalcEngine.display(value))
        assertNotEquals(line.value, line.operand())
        val pending = CalcEditor().replace("12×")
        val continued = pending.useOperand(requireNotNull(line.operand()))
        assertEquals("12×" + calcOperand(value), continued.text)
        assertEquals(pending.entry, continued.undo().entry)
        val selected = CalcEditor().input(TextFieldValue("9+12^2", TextRange(4, 2)))
        assertEquals("9+(-3)^2", selected.useOperand("-3").text)
        assertEquals("sqrt(25)", CalcEditor().key("sqrt(").useOperand("25").text)
        assertEquals("4", CalcEditor().replace("9−2").submit().useOperand("4").text)
        assertTrue(CalcEditor().replace("1".repeat(179) + "+").useOperand("1").overLimit)
    }

    @Test fun sumVerifiesEachTapeLineIncludingDuplicates() {
        val line = CalcHistoryLine("9-5", "4")
        assertEquals("5", selectedTapeSum(listOf(line, line, CalcHistoryLine("6-9", "-3"))))
        assertNull(selectedTapeSum(emptyList()))
        assertNull(selectedTapeSum(listOf(line, line.copy(input = "1÷0"))))
        assertNull(selectedTapeSum(listOf(line, line.copy(value = "5"))))
    }

    @Test fun decimalAndOperatorCorrectionsTakeOneUndo() {
        val pending = CalcEditor().replace("400+")
        val corrected = pending.key("÷")
        assertEquals("400÷", corrected.text)
        assertEquals(pending.entry, corrected.undo().entry)
        assertEquals("400÷−2", corrected.key("−").key("2").text)
        assertEquals("400−", pending.key("−").text)
        assertEquals("(2×)", CalcEditor().key("(").key("2").key("+").key("×").text)
        assertEquals("0.3", CalcEditor().key(".").key("3").key(".").text)
        assertEquals("(0.3)", CalcEditor().key("(").key(".").key("3").key(".").text)
        assertEquals("2,5", CalcEditor().replace("2,5").key(".").text)
        assertEquals("7+0.", CalcEditor().replace("7+").key(".").text)
        assertEquals("7+", CalcEditor().replace("7+").key("sqrt(").erase().text)
    }
}
