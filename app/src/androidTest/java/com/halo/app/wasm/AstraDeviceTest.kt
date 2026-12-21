package com.halo.app.wasm

import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import com.halo.app.ui.toolkit.SheetChartInspector
import com.halo.app.ui.screens.home.VoiceAction
import com.halo.app.ui.screens.home.VoiceSessionPanel
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.data.AppDatabase
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.*
import com.halo.app.di.sheetRange
import com.halo.app.ui.toolkit.SheetChartPlot
import com.halo.runtime.cognition.native.parseSheetReview
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Android storage, chart and PDF with a synthetic final transcript. No access to personal notes or microphone. */
@RunWith(AndroidJUnit4::class)
class AstraDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowVoicePanelExposesActionsWithoutDuplicatingStop() {
        val actions = mutableListOf<VoiceAction>()
        val controls = listOf(VoiceAction.FINISH, VoiceAction.MUTE, VoiceAction.REPEAT, VoiceAction.STOP)
        compose.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.width(320.dp)) {
                    VoiceSessionPanel("Listening now", "Phone to headset", controls, .5f) { actions.add(it) }
                }
            }
        }
        compose.onNodeWithText("Listening now").performClick()
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        compose.onNodeWithText(com.halo.app.language.resolveUiText(resources, "Repeat reply")).assertIsDisplayed().performClick()
        compose.onNodeWithText(com.halo.app.language.resolveUiText(resources, "Stop")).assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf(VoiceAction.REPEAT, VoiceAction.STOP), actions) }
    }

    @Test fun chartValuesAreInspectableByTapAndAccessibleActions() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val selection = SheetChartSelection("fixture", 2, 1, listOf(1, 2, 3))
        val data = sheetChartData(WorkspaceCsv.parse("Day,Value\nMon,12\nTue,=B2*2\nWed,18"), selection)
        compose.setContent {
            MaterialTheme { androidx.compose.foundation.layout.Column { SheetChartInspector(data, true, "EUR") } }
        }
        compose.onNodeWithText("B2  ·  12 EUR").assertIsDisplayed()
        compose.onNodeWithContentDescription(context.getString(com.halo.app.R.string.flow_next)).performClick()
        compose.onNodeWithText("B3  ·  24 EUR").assertIsDisplayed()
        compose.onNodeWithTag("sheet-chart-plot").performTouchInput { click(Offset(width * .86f, height * .5f)) }
        compose.onNodeWithText("B4  ·  18 EUR").assertIsDisplayed()
        compose.onNodeWithTag("sheet-chart-plot").performTouchInput { swipeLeft() }
        compose.onNodeWithText("B2  ·  12 EUR").assertIsDisplayed()
        compose.onNodeWithText(context.getString(com.halo.app.R.string.chart_high) + " · B3").performClick()
        compose.onNodeWithText("B3  ·  24 EUR").assertIsDisplayed()
        compose.onNodeWithText(context.getString(com.halo.app.R.string.chart_change, "+12", "B2"), substring = true).assertIsDisplayed()
    }

    @Test fun reviewedSelectionChartAndPdfReopen() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "astra-${UUID.randomUUID()}.db"
        val pdf = File(app.cacheDir, "$name.pdf")
        fun connect() = Room.databaseBuilder(app, AppDatabase::class.java, name).build()
        fun <T> withDatabase(block: (AppDatabase) -> T): T {
            val database = connect()
            return try { block(database) } finally { database.close() }
        }
        try {
            val reportId = withDatabase { db ->
                val documents = NotebookDocumentRepository(db.notebookDocumentDao(), db)
                val notes = RoomNotebookRepository(db.notebookDao(), documents = documents)
                val files = RoomWorkspaceFileRepository(app, db, app.cacheDir)
                val text = WorkspaceTextDocuments(app, db, notes, documents, files, RoomWorkspaceRepository(db.notebookDao()))
                val sheet = runBlocking { text.create("Расходы", WorkspaceTextFormat.CSV, "Day,Value\nMon,12\nTue,=B2*2\nWed,18") }
                val range = requireNotNull(parseSheetReview("Построй график B2:B4")?.range)
                val selection = requireNotNull(sheetRange(sheet.id, sheet.revision, range, listOf("B2","B3","B4")))
                val chart = runBlocking { text.sheetReports.preview(selection) }
                assertEquals(listOf("12","24","18"), chart.points.map { it.value.toPlainString() })
                assertEquals("54", chart.points.sumOf { it.value }.toPlainString())
                val focus = chart.moveFocus(requireNotNull(parseSheetReview("Highest point")?.point), null)
                assertEquals(2, focus)
                compose.setContent { MaterialTheme {
                    androidx.compose.foundation.layout.Column { SheetChartInspector(chart, true, "EUR", focus) }
                } }
                compose.onNodeWithText("B3  ·  24 EUR").assertIsDisplayed()
                assertEquals(3, chart.moveFocus(requireNotNull(parseSheetReview("Следующая точка")?.point), focus))
                val feedback = com.halo.app.nativeactions.localizeNativeReply("B3 · 24   Δ +12 (B2)")
                assertTrue(feedback.contains("24") && feedback.contains("12") && !feedback.contains("Δ"))
                val id = runBlocking { text.sheetReports.save(selection, SheetChartKind.LINE, SheetReportLabels("Расходы", "EUR")) }.getString("reportId")
                val report = runBlocking { requireNotNull(documents.load(id)) }
                val long = report.copy(blocks = report.blocks + NoteBlock(UUID.randomUUID().toString(), report.blocks.size,
                    NoteBlockType.PARAGRAPH, "Проверка длинной строки с переносами в отчёте. ".repeat(480)))
                val writer = NotePdfDocument(app)
                fun pages(bytes: ByteArray): Int {
                    pdf.writeBytes(bytes)
                    return PdfRenderer(ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_READ_ONLY)).use { it.pageCount }
                }
                assertTrue(pages(runBlocking { writer.render(long, false, null, null) }) > 1)
                assertEquals(1, pages(runBlocking { writer.render(long, false, 2, 2) }))
                assertTrue(runCatching { runBlocking { writer.render(report, false, 300, 300) } }.isFailure)
                id
            }
            withDatabase { reopened ->
                val docs = NotebookDocumentRepository(reopened.notebookDocumentDao(), reopened)
                val report = runBlocking { requireNotNull(docs.load(reportId)) }
                assertEquals("Расходы", report.title)
                assertTrue(report.blocks.any { it.text.contains("B2:B4") && it.text.contains("54") })
            }
        } finally {
            pdf.delete()
            app.deleteDatabase(name)
        }
    }
}
