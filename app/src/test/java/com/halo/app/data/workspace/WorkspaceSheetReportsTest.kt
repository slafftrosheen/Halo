package com.halo.app.data.workspace

import com.halo.app.data.notebook.DocumentCommand
import com.halo.app.data.notebook.CommitOutcome
import com.halo.app.data.notebook.WorkspaceLifecycle
import com.halo.app.data.notebook.printableBlock
import com.halo.app.di.tools.HaloToolDescriptors
import com.halo.app.di.tools.WorkspaceFileEditingActions
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = android.app.Application::class)
class WorkspaceSheetReportsTest {
    @Test fun reviewedRowsKeepDataWithoutHeadersAndRejectRepeatOrUnsafeImports() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val rows = WorkspaceCsv.parse(com.halo.app.ui.toolkit.scanRows("Mon 12\nTue 24,5\nWed 18"))
            val request = java.util.UUID.randomUUID().toString()
            val sheet = f.text.createReviewedScan("Scanned", rows, false, 1, null, request) {}
            val source = requireNotNull(f.text.scanOrigin(sheet.id))
            assertFalse(source.header)
            assertEquals(sheet.revision, source.revision)
            assertEquals(1, source.column)
            assertEquals("54.5", rows.calculate(1, source.header, SheetCalculation.TOTAL).value?.toPlainString())
            assertTrue(runCatching { f.text.createReviewedScan("Again", rows, false, 1, null, request) {} }.isFailure)
            assertTrue(runCatching { f.text.createReviewedScan("Bad", WorkspaceCsv.parse("X, =1+1"), false, 1, null,
                java.util.UUID.randomUUID().toString()) {} }.isFailure)
            var checks = 0
            val blocked = java.util.UUID.randomUUID().toString()
            assertTrue(runCatching { f.text.createReviewedScan("Cancelled", rows, false, 1, null, blocked) {
                if (++checks > 1) error("Authority changed")
            } }.isFailure)
            assertEquals(2, checks)
            assertEquals(listOf(sheet.id), f.text.observeSheetIds().first())
        }
    }

    @Test fun compareIsReadOnlyAndRefreshPreservesManualBlocksAndStopsStaleWrites() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val csv = "Day,Value\nMon,12\nTue,=B2*2\nWed,18"
            val sheet = f.text.create("Расходы", WorkspaceTextFormat.CSV, csv)
            val selection = SheetChartSelection(sheet.id, sheet.revision, 1, listOf(1,2,3))
            val reports = f.text.sheetReports
            val result = reports.save(selection, SheetChartKind.LINE, SheetReportLabels("Расходы", "EUR"))
            val id = result.getString("reportId")
            val report = requireNotNull(f.documents.load(id))
            val line = com.halo.app.data.notebook.NoteBlock(java.util.UUID.randomUUID().toString(), report.blocks.size,
                com.halo.app.data.notebook.NoteBlockType.PARAGRAPH, "Личный комментарий")
            check(f.documents.commit(id, report.revision, report.blocks + line, report.title) is CommitOutcome.Committed)
            f.text.replace(sheet.id, sheet.revision, csv.replace("12", "15"))
            val preview = requireNotNull(reports.compare(id))
            assertTrue(preview.canRefresh)
            assertEquals("54", preview.previous.points.sumOf { it.value }.toPlainString())
            assertEquals("63", preview.latest.points.sumOf { it.value }.toPlainString())
            val old = requireNotNull(f.documents.load(id))
            assertEquals(old.blocks[2].id, preview.printableBlock(old))
            assertNull(preview.printableBlock(old.copy(blocks = old.blocks.mapIndexed { i, block ->
                if (i == 2) block.copy(text = "Manual graph") else block
            })))
            assertTrue(old.blocks.first().text.contains("54"))
            assertTrue(runCatching { reports.refresh(preview) { error("Denied") } }.isFailure)
            assertEquals(old, f.documents.load(id))
            reports.refresh(preview) {}
            val updated = requireNotNull(f.documents.load(id))
            assertTrue(updated.blocks.first().text.contains("63"))
            assertEquals(line.text, updated.blocks.last().text)
            assertFalse(requireNotNull(reports.compare(id)).changed)
            assertTrue(runCatching { reports.refresh(preview) {} }.isFailure)
            assertEquals(id, reports.lookup(selection, SheetChartKind.LINE, SheetReportLabels("Расходы", "EUR")).getString("reportId"))
        }
    }

    @Test fun exactSparseChartIsEditableAndReconcilesWithoutRewritingAnything() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val sheet = f.text.create("Budget", WorkspaceTextFormat.CSV, "Label,Cost\nA,12\nHidden,99999\nB,=B2+1\nC,absent")
            val selection = mapOf("noteId" to sheet.id, "revision" to sheet.revision, "column" to 1, "rows" to listOf(1,3,4))
            val args = selection + mapOf("chartKind" to "BAR", "reviewTurnId" to "reply", "chartTitle" to "Quarterly spend", "seriesName" to "Costs, USD")
            val actions = WorkspaceFileEditingActions(f.tools, reviewAllowed = { it.arguments["reviewTurnId"] == "reply" }) { id, local -> id == sheet.id && local }
            suspend fun call(name: String, fields: Map<String, Any>) = actions.execute(ToolCall("fixture", name, fields))
            fun json(r: ToolExecutionResult) = JSONObject((r as ToolExecutionResult.Success).output)
            val chart = json(call("halo_sheets_chart", selection))
            assertFalse(chart.has("focusRow"))
            assertEquals(3, json(call("halo_sheets_chart", args + ("focusRow" to 3))).getInt("focusRow"))
            for (bad in listOf(2, 4, 3.2, "3", -1)) {
                assertTrue(call("halo_sheets_chart", args + ("focusRow" to bad)) is ToolExecutionResult.Rejected)
            }
            assertTrue(call("halo_sheets_save_report", args + ("focusRow" to 3)) is ToolExecutionResult.Rejected)
            assertTrue(call("halo_sheets_report_status", args + ("focusRow" to 3)) is ToolExecutionResult.Rejected)
            assertEquals("[1,3,4]", chart.getJSONArray("rows").toString())
            val points = chart.getJSONArray("points")
            assertEquals(2, points.length()); assertEquals(3, points.getJSONObject(1).getInt("row"))
            assertEquals("13", points.getJSONObject(1).getString("value"))
            assertEquals("NO_RECEIPT", json(call("halo_sheets_report_status", args)).getString("state"))
            val result = call("halo_sheets_save_report", args) as ToolExecutionResult.Success
            assertEquals(ActionTruth.CONFIRMED, result.actionTruth)
            val receipt = json(result)
            val id = receipt.getString("reportId"); assertTrue(receipt.getBoolean("created"))
            val report = requireNotNull(f.documents.load(id)); assertEquals(receipt.getLong("reportRevision"), report.revision)
            assertEquals("Quarterly spend", report.title)
            assertEquals(report.title, report.pageSettings.header)
            assertTrue(report.blocks.any { '█' in it.text })
            val expectedTable = listOf(listOf("Cell", "Costs, USD"), listOf("B2", "12"), listOf("B4", "13"), listOf("B5", ""))
            assertEquals(expectedTable, WorkspaceCsv.parse(report.blocks.single { it.language == "csv" }.text).rows); assertTrue(report.blocks.none { "99999" in it.text })
            val origin = requireNotNull(f.database.workspaceContextDao().provenanceFor(id))
            assertEquals(sheet.id, origin.sourceId); assertEquals(sheet.revision.toString(), origin.revision)
            assertEquals(chart.toString(), JSONObject(origin.metadata).getJSONObject("source").toString())
            assertTrue(f.documents.apply(id, report.revision, DocumentCommand.SetText(report.blocks.first().id, "My analysis")) is CommitOutcome.Committed)
            val duplicate = json(call("halo_sheets_save_report", args))
            assertEquals(id, duplicate.getString("reportId")); assertFalse(duplicate.getBoolean("created"))
            assertEquals("My analysis", f.documents.load(id)!!.blocks.first().text)
            assertEquals(sheet.text, f.text.current(sheet.id, sheet.revision).text)
            f.text.replace(sheet.id, sheet.revision, "New,0")
            assertTrue(call("halo_sheets_save_report", args) is ToolExecutionResult.Rejected)
            val status = json(call("halo_sheets_report_status", args)); assertEquals(id, status.getString("reportId"))
            assertEquals(duplicate.getLong("reportRevision"), status.getLong("reportRevision"))
            assertTrue(f.files.observeFiles().first().isEmpty())
            val export = mapOf("noteId" to id, "revision" to report.revision, "format" to "TXT")
            assertTrue(call("halo_text_export", export) is ToolExecutionResult.Rejected)
            val permittedExport = WorkspaceFileEditingActions(f.tools) { target, local -> local && target == id }
            val stale = permittedExport.execute(ToolCall("stale", "halo_text_export", export))
            assertTrue(stale is ToolExecutionResult.Rejected)
            val exported = json(permittedExport.execute(ToolCall("export", "halo_text_export", export + ("revision" to status.getLong("reportRevision")))))
            val file = f.files.observeFiles().first().single()
            assertEquals(file.objectId.value, exported.getString("objectId"))
            assertTrue(f.bytes(file).decodeToString().contains("My analysis"))
            val fileOrigin = requireNotNull(f.database.workspaceContextDao().provenanceFor(file.objectId.value))
            assertEquals(id, fileOrigin.sourceId); assertEquals(status.getLong("reportRevision").toString(), fileOrigin.revision)
            val csv = json(permittedExport.execute(ToolCall("csv", "halo_text_export", export + mapOf("format" to "CSV", "revision" to status.getLong("reportRevision")))))
            val fileId = csv.getString("objectId")
            val tableFile = f.files.observeFiles().first().single { it.objectId.value == fileId }
            assertEquals(expectedTable, WorkspaceCsv.parse(f.bytes(tableFile).decodeToString()).rows)
            val imported = f.text.import(fileId, csv.getString("version"))
            assertEquals(expectedTable, WorkspaceCsv.parse(imported.text).rows)
            assertTrue(f.continuity().sheetRoute(imported.id, imported.revision).startsWith("sheets?"))
            assertTrue(call("halo_sheets_save_report", args + ("reviewTurnId" to "unrelated")) is ToolExecutionResult.Rejected)
            f.notes.setLifecycle(id, WorkspaceLifecycle.TRASHED)
            assertEquals("UNAVAILABLE", json(call("halo_sheets_report_status", args)).getString("state"))
        }
    }

    @Test fun malformedOversizedAmbiguousAndExcludedSourcesCannotCreateNotes() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val sheet = f.text.create("Example", WorkspaceTextFormat.CSV, "Cost\n3\n4")
            val actions = WorkspaceFileEditingActions(f.tools, reviewAllowed = { true }) { _, _ -> true }
            val args = mapOf("noteId" to sheet.id, "revision" to sheet.revision, "column" to 0, "rows" to listOf(1), "chartKind" to "LINE", "reviewTurnId" to "reply")
            val save = "halo_sheets_save_report"
            val bad = listOf(args - "reviewTurnId", args + ("seriesName" to "a\nb"), args + ("chartTitle" to "x".repeat(81)), args - "rows", args + ("rows" to emptyList<Int>()), args + ("rows" to (1..41).toList()),
                args + ("rows" to listOf(1,1)), args + ("rows" to listOf(2,1)), args + ("rows" to listOf(0)),
                args + ("rows" to listOf(1.5)), args + ("rows" to listOf(3)), args + ("column" to 1),
                args + ("revision" to 0), args + ("points" to listOf(33)), args + ("chartKind" to "PNG"))
            for (invalid in bad) assertTrue(actions.execute(ToolCall("fixture", save, invalid)) is ToolExecutionResult.Rejected)
            val denied = WorkspaceFileEditingActions(f.tools).execute(ToolCall("fixture", save, args)) as ToolExecutionResult.Rejected
            assertEquals(ToolRejectionKind.PERMISSION_REQUIRED, denied.kind)
            f.notes.setLifecycle(sheet.id, WorkspaceLifecycle.ARCHIVED)
            assertTrue(actions.execute(ToolCall("fixture", save, args)) is ToolExecutionResult.Rejected)
            assertTrue(f.notes.observeNotes().first().isEmpty())
        }
    }

    @Test fun pdfExportRequiresExactRevisionCommentsDecisionAndExistingPages() = runBlocking {
        WorkspaceFileToolsFixture().use { f ->
            val sheet = f.text.create("Ledger", WorkspaceTextFormat.CSV, "Net\n-5\n3")
            val source = SheetChartSelection(sheet.id, sheet.revision, 0, listOf(1, 2))
            val saved = f.text.sheetReports.save(source, SheetChartKind.LINE)
            val id = saved.getString("reportId")
            val revision = saved.getLong("reportRevision")
            val actions = WorkspaceFileEditingActions(f.tools) { item, local -> item == id && local }
            val fields = mapOf("noteId" to id, "revision" to revision, "format" to "PDF", "includeComments" to false, "firstPage" to 1, "lastPage" to 1)
            suspend fun export(args: Map<String, Any>) = actions.execute(ToolCall("pdf", "halo_text_export", args))
            for (invalid in listOf(fields - "includeComments", fields + ("revision" to revision - 1), fields + ("lastPage" to 300)))
                assertTrue(export(invalid) is ToolExecutionResult.Rejected)
            assertTrue(f.files.observeFiles().first().isEmpty())
            // Android's native PDF writer is absent in Robolectric. The positive export and all
            // the assertions above run together in AstraPdfDeviceTest on Android.
            val report = requireNotNull(f.documents.load(id))
            val invalidRange = runCatching {
                com.halo.app.data.notebook.NotePdfDocument(f.context).render(report, false, 1, 300)
            }.exceptionOrNull()
            assertTrue(invalidRange is IllegalArgumentException)
            assertEquals("The selected page range is outside this note.", invalidRange?.message)
            assertEquals(revision, f.documents.load(id)?.revision)
            assertTrue(f.files.observeFiles().first().isEmpty())
        }
    }

    @Test fun registeredReportFeatureHasClosedContractsAndNoReplayForSave() {
        WorkspaceFileToolsFixture().use { f ->
            val actions = WorkspaceFileEditingActions(f.tools)
            val registry = ToolRegistry(listOf(actions), actions.definitions().map { requireNotNull(HaloToolDescriptors.file(it)) })
            val ids = setOf("halo_sheets_analyze", "halo_sheets_chart", "halo_sheets_save_report", "halo_sheets_report_status")
            assertEquals(emptyList<ToolOperabilityProblem>(), registry.operabilityReport(listOf(ToolFeatureOperability("sheet-report", ids))))
            for (id in ids) {
                val contract = requireNotNull(registry.descriptor(id)?.operability)
                assertEquals(setOf("revision"), contract.sourceVersionArguments)
                assertEquals(false, contract.resultSchema["additionalProperties"])
                assertTrue(id in WorkspaceToolAccess.readTools)
            }
            assertEquals(ReplaySafety.NEVER_REPLAY, registry.descriptor("halo_sheets_save_report")!!.security.replaySafety)
        }
    }
}
