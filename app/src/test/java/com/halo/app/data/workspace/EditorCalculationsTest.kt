package com.halo.app.data.workspace

import com.halo.app.data.toolkit.*
import java.math.BigDecimal
import org.junit.Assert.*
import org.junit.Test

class EditorCalculationsTest {
    @Test fun splitPaymentsAndGroupedValuesRetainEveryCentAndZeroContributor() {
        val sheet = WorkspaceCsv(listOf(
            listOf("Name", "Paid"), listOf("Ada", "8"), listOf("Bo", "1.01"),
            listOf("Cy", "0"), listOf("Ada", "1"),
        ))
        val result = sheet.insight(SheetInsight.EQUAL_SHARES, 1, 0, true, SheetCalculation.TOTAL, null)
        assertEquals(listOf("3.34", "3.34", "3.33"), result.shares.values.map { it.toPlainString() })
        assertEquals(listOf("Bo", "Cy"), result.transfers.map { it.from })
        assertTrue(result.transfers.all { it.to == "Ada" })
        assertEquals(0, result.transfers.sumOf { it.amount }.compareTo(BigDecimal("5.66")))
        val clipped = sheet.insight(SheetInsight.PIVOT, 1, 0, true, SheetCalculation.TOTAL, setOf(1, 3))
        assertEquals(listOf("Ada", "Cy"), clipped.groups.map { it.name })
        val bill = HaloCalcEngine.amounts(AmountOperation.INCLUDED_TAX, "120.00", "20", 7)
        assertEquals(BigDecimal("100.00"), bill.base)
        assertEquals(bill.total, bill.shares.sumOf { it.amount * it.count.toBigDecimal() })
    }

    @Test fun splitCellsAppendOnlyToRequestedRowsAndRefuseNewFormulas() {
        val csv = WorkspaceCsv(listOf(listOf("Label", "Value"), listOf("a;b", "3"), listOf("x;y", "4")))
        val request = WorkspaceCsvCommand.SplitText(0, setOf(2), ";")
        val split = csv.splitText(request)
        assertEquals(2, split.appendedAt)
        assertEquals(csv.rows.take(2), split.output.rows.take(2))
        assertEquals(listOf("x;y", "4", "x", "y"), split.output.rows.last())
        for (invalid in listOf("a;=SUM(1)", "a; +CMD", "a;@action", "a; -bad")) {
            assertTrue(runCatching { WorkspaceCsv(listOf(listOf(invalid))).splitText(request.copy(rows = setOf(0))) }.isFailure)
        }
    }

    @Test fun dateSignsRoundingAndWordWidthsStayConsistent() {
        val forward = HaloCalcEngine.days(DateOperation.ADD_WEEKDAYS, "2024-02-24", null, 5)
        assertEquals("2024-03-01", forward.end.toString())
        assertEquals(5L, forward.weekdays)
        assertEquals(-6L, HaloCalcEngine.days(DateOperation.ADD_WEEKDAYS, "2024-02-25", null, -6).weekdays)
        val result = HaloCalcEngine.bits(WordOperation.ADD, 8, 16, "FF", "1")
        assertTrue(result.wrapped)
        assertEquals("00", result.digits(16))
        assertEquals("C0", HaloCalcEngine.bits(WordOperation.ASR, 8, 16, "80", "1").digits(16))
        assertEquals(20.0, HaloMeasurement.height(10.0, 45.0, -45.0), 0.00001)
        assertEquals(listOf("1.000","3.667","6.333","9.000"),
            HaloMeasurement.marks(BigDecimal.TEN, BigDecimal.ONE, 4).map { it.toPlainString() })
    }
}
