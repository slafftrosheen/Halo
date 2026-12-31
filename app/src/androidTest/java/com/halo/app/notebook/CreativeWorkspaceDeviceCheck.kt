package com.halo.app.notebook

import android.content.Context
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import com.halo.app.context.CanvasWorkflowBridge
import com.halo.app.data.AppDatabase
import com.halo.app.data.notebook.*
import com.halo.app.data.studio.*
import com.halo.app.data.workspace.*
import com.halo.app.di.tools.*
import com.halo.cognition.language.HaloRequest
import com.halo.cognition.language.HaloRequests
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.*
import org.json.JSONObject
import org.junit.Assert.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** Uses only the disposable Room database owned by LinkedEditorsDeviceTest. No app routes, network,
 * microphone, external editor or live workspace. Exercises Android's real bitmap, PDF and file APIs. */
internal class CreativeWorkspaceDeviceCheck(
    private val context: Context, db: AppDatabase, private val notes: RoomNotebookRepository,
    documents: NotebookDocumentRepository, private val boards: NotebookCanvasRepository, noteTools: WorkspaceNoteActions,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sandbox = File(context.filesDir, "workspace/owned")
    private val root = File(sandbox, ".editor-fixture-${UUID.randomUUID()}")
    private val files = RoomWorkspaceFileRepository(context, db, root)
    private val workspace = RoomWorkspaceRepository(db.notebookDao())
    private val versions = WorkspaceFileVersions(files, workspace)
    private val receipts = WorkspaceFileReceipts(db, notes, documents)
    private val media = WorkspaceMediaFiles(context, files, versions, receipts)
    private val text = WorkspaceTextDocuments(context, db, notes, documents, files, workspace)
    private val fileTools = WorkspaceFileTools(db, text, media,
        WorkspaceFileAnnotations(context, db, notes, documents, files, versions), receipts, files, workspace, versions,
        documents, boards, WorkspaceFileToolsRequests(scope, {}))
    private val service = StudioService(context, StudioProjectRepository(db), files, workspace,
        StudioRenderer(context, files, workspace), NotebookAssetRepository(context, db), boards,
        db.workspaceContextDao(), StudioUiRequests(scope, {}))
    private val executors = listOf(noteTools, WorkspaceCanvasActions(db, boards, media = media,
        permitsFile = { _, local -> local }), StudioToolExecutor(service),
        FileToolExecutor(context, files, workspace, WorkspaceFileEditingActions(fileTools, permitsSheet = { _, local -> local })),
        CanvasWorkflowTools(CanvasWorkflowBridge()))
    private val registry = ToolRegistry(executors, executors.flatMap { it.definitions() }.mapNotNull { definition ->
        HaloToolDescriptors.workspace(definition) ?: HaloToolDescriptors.file(definition) ?: HaloToolDescriptors.assistant(definition)
    })

    private fun review() {
        val tools = setOf("halo_studio_get", "halo_studio_create", "halo_studio_edit", "halo_studio_export", "halo_studio_insert",
            "halo_canvas_get", "halo_canvas_edit_text", "halo_canvas_duplicate", "halo_canvas_connect", "halo_canvas_arrange",
            "halo_canvas_show_page", "halo_canvas_workflow_status", "halo_canvas_pdf_preview", "halo_canvas_pdf_save",
            "halo_note_get", "halo_note_read_block", "halo_note_insert_block", "halo_note_edit_block", "halo_note_move_block",
            "halo_note_duplicate_block", "halo_note_delete_block", "halo_text_create", "halo_text_export",
            "halo_sheets_note_preview", "halo_sheets_note_save", "halo_video_info", "halo_video_trim")
        val findings = registry.operabilityReport(listOf(ToolFeatureOperability("editor-creative", tools)))
        assertTrue(findings.toString(), findings.isEmpty())
        val phrases = mapOf(
            "show page 2 on the selected canvas card" to HaloRequest.CANVAS_PDF_CARD,
            "подготовь страницы с холста" to HaloRequest.CANVAS_PRINT,
            "transponē tabulu piezīmē" to HaloRequest.NOTE_STRUCTURE,
            "przesuń napisy w filmie" to HaloRequest.CAPTION_EDIT,
            "export studio project cover as psd" to HaloRequest.STUDIO_EDIT,
            "copy rows from sheets into a note" to HaloRequest.SHEET_NOTE)
        for ((words, kind) in phrases) assertEquals(words, kind, HaloRequests.match(words))
    }

    private suspend fun call(name: String, args: Map<String, Any>): ToolExecutionResult {
        val request = ToolCall(UUID.randomUUID().toString(), name, args)
        return registry.executeAuthorized(ToolAuthorization.Authorized(request))
    }
    suspend fun saved(name: String, args: Map<String, Any>): JSONObject {
        val response = call(name, args)
        assertTrue("$name · $response", response is ToolExecutionResult.Success)
        return JSONObject((response as ToolExecutionResult.Success).output)
    }
    suspend fun rejects(name: String, args: Map<String, Any>) {
        assertTrue(name, call(name, args) is ToolExecutionResult.Rejected)
    }

    suspend fun exercise() {
        try {
            check(root.mkdirs())
            review()
            StudioExchangeDeviceCheck(this, service).exercise()
            checkTable()
            checkPdf()
            checkCaptions()
        } finally {
            scope.cancel()
            check(root.canonicalFile.parentFile == sandbox.canonicalFile)
            if (root.exists()) check(root.deleteRecursively())
        }
    }

    private suspend fun checkTable() {
        val note = notes.createNote("Range trail")
        val source = saved("halo_note_get", mapOf("noteId" to note.id))
        val table = saved("halo_note_insert_block", mapOf("noteId" to note.id, "version" to source.getString("version"),
            "blockType" to "PARAGRAPH", "tableFormat" to "CSV", "text" to "Item,Count\nB|b,10\nA,2\nC,17"))
        val block = table.getJSONObject("structure").getString("blockId")
        val exact = mapOf("noteId" to note.id, "blockId" to block, "version" to table.getString("version"))
        val sort = exact + mapOf("tableAction" to "SORT_ASC", "tableRow" to 1, "tableColumn" to 1)
        val preview = saved("halo_note_read_block", sort).getJSONObject("structure")
        assertEquals("10", preview.getString("cellText"))
        assertEquals(2, preview.getInt("tableRow"))
        assertEquals("2", requireNotNull(NoteTable.parse(preview.getString("tablePreview"))).rows[1][1])
        val ordered = saved("halo_note_edit_block", sort)
        rejects("halo_note_edit_block", sort)
        val copy = mapOf("noteId" to note.id, "revision" to ordered.getLong("revision"), "tableBlockId" to block,
            "title" to "Sorted inventory", "format" to "CSV", "copyRequest" to UUID.randomUUID().toString())
        val sheet = saved("halo_text_create", copy)
        val selection = mapOf("noteId" to sheet.getString("noteId"), "revision" to sheet.getLong("revision"),
            "rows" to listOf(0, 2, 3), "firstColumn" to 0, "lastColumn" to 1,
            "displayed" to false, "header" to true, "title" to "Filtered inventory")
        val range = saved("halo_sheets_note_preview", selection)
        val parsed = requireNotNull(NoteTable.parse(range.getString("markdown")))
        assertEquals(listOf("Item", "B|b", "C"), parsed.rows.map { it.first() })
        val write = selection + ("proof" to range.getString("proof"))
        rejects("halo_sheets_note_save", write + ("rows" to listOf(0, 1, 3)))
        val result = saved("halo_sheets_note_save", write)
        assertNotEquals(note.id, result.getString("noteId"))
        assertEquals(result.getString("noteId"), saved("halo_sheets_note_save", write).getString("noteId"))
        assertEquals(ordered.getString("version"), saved("halo_note_get", mapOf("noteId" to note.id)).getString("version"))
    }

    private suspend fun checkPdf() {
        val board = boards.create("Page check")
        val pdf = PdfDocument()
        val bytes = try {
            for (index in 1..2) {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(100, 120, index).create())
                page.canvas.drawColor(if (index == 1) Color.RED else Color.BLUE)
                pdf.finishPage(page)
            }
            ByteArrayOutputStream().also { pdf.writeTo(it) }.toByteArray()
        } finally {
            pdf.close()
        }
        val file = files.createManagedFile("Pages.pdf", "application/pdf", bytes, board, requireNotNull(boards.currentVersion(board)), "{}")
        val id = file.objectId.value
        val version = requireNotNull(file.version)
        val node = boards.addReference(board, id, 40f, 60f)
        val ink = CanvasSketchCodec.encode(listOf(listOf(CanvasSketchPoint(10, 20), CanvasSketchPoint(180, 400))))
        assertTrue(boards.saveFileMarkup(board, node, mapOf(1 to ink, 2 to ink)))
        val target = mapOf("canvasId" to board, "version" to requireNotNull(boards.currentVersion(board)), "nodeId" to node,
            "objectId" to id, "sourceVersion" to version, "page" to 2)
        rejects("halo_canvas_show_page", target + ("page" to 3))
        rejects("halo_canvas_show_page", target + ("sourceVersion" to "old"))
        val shown = saved("halo_canvas_show_page", target)
        assertEquals(2, shown.getInt("displayPage"))
        rejects("halo_canvas_show_page", target)
        val card = saved("halo_canvas_get", mapOf("canvasId" to board)).getJSONArray("nodes").getJSONObject(0)
        assertEquals(2, card.getInt("displayPage"))
        assertFalse(card.getString("text").contains("halo-markup:"))
        val markup = CanvasFileMarkupCodec.merge("Pages.pdf", mapOf(1 to ink, 2 to ink))
        val pinned = CanvasFileMarkupCodec.merge(markup, emptyMap(), displayPage = 2)
        assertEquals(mapOf(1 to ink, 2 to ink), CanvasFileMarkupCodec.decode(pinned).pages)
        assertEquals(2, CanvasFileMarkupCodec.decode(CanvasFileMarkupCodec.merge(pinned, mapOf(1 to ""))).displayPage)
        assertTrue(boards.saveFileMarkup(board, node, mapOf(1 to ""), expectedText = pinned, expectedFileVersion = version))
        assertEquals(version, files.getFile(file.objectId)?.version)
        boards.manualEdit(board, setOf(node), "Lock")
        rejects("halo_canvas_show_page", target + mapOf("page" to 1, "version" to requireNotNull(boards.currentVersion(board))))
    }

    private fun checkCaptions() {
        val original = VideoCaptions.read(5000, "1\n00:00:00,200 --> 00:00:01,100\nFirst cue\n\n2\n00:00:01,500 --> 00:00:02,200\nSecond cue\n")
        val cut = original.project(500, 3000, true, VideoCaptionFormat.WEBVTT)
        assertEquals(1, cut.crossing)
        assertEquals(0L, cut.cues.first().startMs)
        assertEquals(600L, cut.cues.first().endMs)
        assertEquals(cut.cues, VideoCaptions.read(2500, cut.encode()).cues)
        val strict = original.project(500, 3000, false, VideoCaptionFormat.SRT)
        assertEquals(1, strict.cues.size)
        assertEquals(strict.cues, VideoCaptions.read(2500, strict.encode()).cues)
        assertTrue(runCatching { original.shift(-300) }.isFailure)
    }
}
