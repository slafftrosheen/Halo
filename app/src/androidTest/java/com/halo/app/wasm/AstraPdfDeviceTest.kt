package com.halo.app.wasm

import android.net.Uri
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.data.AppDatabase
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.*
import com.halo.app.di.tools.WorkspaceFileEditingActions
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.ToolExecutionResult
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** Exercise the real PdfDocument native writer and file receipt in a temporary sandbox. */
@RunWith(AndroidJUnit4::class)
class AstraPdfDeviceTest {
    private class PdfFixture : AutoCloseable {
        private val context = InstrumentationRegistry.getInstrumentation().targetContext
        private val root = File(context.cacheDir, "astra-pdf-${UUID.randomUUID()}").also { check(it.mkdir()) }
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val documents = NotebookDocumentRepository(database.notebookDocumentDao(), database)
        private val notes = RoomNotebookRepository(database.notebookDao(), documents = documents)
        private val workspace = RoomWorkspaceRepository(database.notebookDao())
        val files = RoomWorkspaceFileRepository(context, database, root, ownedUri = { Uri.fromFile(it) })
        private val versions = WorkspaceFileVersions(files, workspace)
        val text = WorkspaceTextDocuments(context, database, notes, documents, files, workspace)
        private val receipts = WorkspaceFileReceipts(database, notes, documents)
        private val media = WorkspaceMediaFiles(context, files, versions, receipts)
        private val annotations = WorkspaceFileAnnotations(context, database, notes, documents, files, versions)
        private val canvases = NotebookCanvasRepository(database, database.notebookCanvasDao(), database.notebookDao())
        val tools = WorkspaceFileTools(database, text, media, annotations, receipts, files, workspace, versions, documents,
            canvases, WorkspaceFileToolsRequests(scope, {}))
        suspend fun bytes(file: WorkspaceFile) = File(requireNotNull(database.workspaceFileDao().getFile(file.objectId.value)?.ownedCopyPath)).readBytes()

        override fun close() {
            scope.cancel()
            database.close()
            check(root.canonicalFile.parentFile == context.cacheDir.canonicalFile)
            root.deleteRecursively()
        }
    }

    @Test fun pdfExportRequiresExactRevisionCommentsDecisionAndExistingPages() = runBlocking {
        PdfFixture().use { f ->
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
            val result = export(fields) as ToolExecutionResult.Success
            assertEquals(ActionTruth.CONFIRMED, result.actionTruth)
            val file = f.files.observeFiles().first().single()
            assertEquals("application/pdf", file.mimeType)
            assertTrue(f.bytes(file).take(5).toByteArray().decodeToString() == "%PDF-")
            val origin = requireNotNull(f.database.workspaceContextDao().provenanceFor(file.objectId.value))
            assertEquals(id, origin.sourceId); assertEquals(revision.toString(), origin.revision)
            val meta = JSONObject(origin.metadata)
            assertEquals(1, meta.getInt("firstPage")); assertEquals(1, meta.getInt("lastPage")); assertFalse(meta.getBoolean("includeComments"))
            val oldPdf = f.bytes(file)
            f.text.replace(sheet.id, sheet.revision, "Net\n15\n3")
            val proposal = requireNotNull(f.text.sheetReports.compare(id))
            f.text.sheetReports.refresh(proposal) {}
            assertArrayEquals(oldPdf, f.bytes(file))
            assertTrue(export(fields) is ToolExecutionResult.Rejected)
        }
    }
}
