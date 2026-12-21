package com.halo.runtime.cognition.native

import com.halo.runtime.cognition.blackboard.Interpretation
import com.halo.sdk.runtime.Source
import org.junit.Assert.*
import org.junit.Test

class SheetReviewCommandTest {
    @Test fun bothUserChannelsKeepLiteralLabelsAndSelectTheSameOperation() {
        for (source in listOf(Source.USER, Source.MICROPHONE)) {
            fun command(text: String) = Interpretation(text, source = source, confidence = 1f).sheetReviewCommand()
            assertEquals(SheetReviewCommand("halo_sheets_chart", title = "Q4 Spend"), command("Set the chart title to Q4 Spend"))
            assertEquals(SheetReviewCommand("halo_sheets_chart", series = "EUR"), command("Change chart series name to EUR"))
            assertEquals(SheetReviewCommand("halo_sheets_save_report", "LINE"), command("Save this line chart to Notebook."))
            assertEquals(SheetReviewCommand("halo_sheets_report_status"), command("Check chart report status?"))
            assertEquals("B2:B4", command("Построй график B2:B4")?.range)
            assertEquals("B2:B4", command("Построй график с би два по би четыре.")?.range)
            assertEquals("B2:B4", command("Plot B two through B four")?.range)
            assertEquals("B2:B4", command("Sum B 2 to B 4")?.range)
            assertEquals("selection", command("Посчитай сумму выделения")?.range)
            assertEquals("selection", command("Sum the selection")?.range)
            assertEquals("Расходы", command("Назови график Расходы")?.title)
            assertEquals("halo_sheets_report_status", command("Проверь статус отчёта")?.tool)
            assertNull(command("Plot B two through B whatever"))
            assertEquals("LINE", command("Сделай линейным")?.kind)
            assertEquals("Расходы", command("Назови Расходы")?.title)
            assertEquals("halo_sheets_save_report", command("Сохрани в отчёт")?.tool)
            assertNull(command("Save a chart from whichever reply"))
            assertNull(command("Set chart title to " + "x".repeat(81)))
        }
    }
    @Test fun lowConfidenceOrNestedCommandsCannotSelectReviewTools() {
        val cmd = Interpretation("Save this chart", source = Source.MICROPHONE, confidence = .2f)
        assertNull(cmd.sheetReviewCommand())
        assertNull(cmd.copy(confidence = 1f, metadata = mapOf("nativeSequence" to "true")).sheetReviewCommand())
    }
}
