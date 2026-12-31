package com.halo.app.data.workspace

import android.content.Context
import androidx.room.withTransaction
import com.halo.app.data.AppDatabase
import com.halo.app.data.ObjectProvenance
import com.halo.app.data.notebook.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.coroutineContext

data class WorkspaceTextDocument(val document: NotebookDocument, val format: WorkspaceTextFormat, val block: NoteBlock) {
    val id get() = document.noteId
    val revision get() = document.revision
    val text get() = block.text
}

/** Literal-file adapter onto the existing canonical note document and managed-file owners. */
class WorkspaceTextDocuments(private val context: Context, private val database: AppDatabase,
    private val notes: NotebookRepository, val documents: NotebookDocumentRepository,
    private val files: WorkspaceFileRepository, private val workspace: WorkspaceRepository,
    private val sheetPolicy: WorkspaceMediaAiPolicy? = null) {
    private fun protectCopy(source: String, target: String) {
        sheetPolicy?.protectCopy(target, listOf(source))
    }
    internal val sheetReports = WorkspaceSheetReports(database, this, notes, sheetPolicy)
    private val versions = WorkspaceFileVersions(files, workspace)
    private val sheetRanges by lazy { context.applicationContext.getSharedPreferences("halo_sheet_ranges_v1", Context.MODE_PRIVATE) }
    private val sheetRules by lazy { context.applicationContext.getSharedPreferences("halo_sheet_entry_rules_v1", Context.MODE_PRIVATE) }
    data class HistoryStatus(val canUndo: Boolean = false, val canRedo: Boolean = false)
    private data class History(val revision: Long, val undo: List<String>, val redo: List<String>)
    private val historyLock = Any()
    private val history = linkedMapOf<String, History>()
    fun historyStatus(id: String, revision: Long): HistoryStatus = synchronized(historyLock) {
        history[id]?.takeIf { it.revision == revision }?.let { HistoryStatus(it.undo.isNotEmpty(), it.redo.isNotEmpty()) } ?: HistoryStatus()
    }
    private fun bounded(values: List<String>): List<String> {
        var result = values.takeLast(16)
        while (result.sumOf { it.length.toLong() } > 1_000_000) result = result.drop(1)
        return result
    }
    private fun remember(before: WorkspaceTextDocument, after: WorkspaceTextDocument) = synchronized(historyLock) {
        val previous = history.remove(before.id)?.takeIf { it.revision == before.revision }
        history[before.id] = History(after.revision, bounded(previous?.undo.orEmpty() + before.text), emptyList())
        while (history.size > 8) history.remove(history.keys.first())
    }

    private fun adapt(document: NotebookDocument?): WorkspaceTextDocument? {
        document ?: return null
        if (document.lifecycle != WorkspaceLifecycle.ACTIVE) return null
        val block = document.blocks.singleOrNull()?.takeIf { it.type == NoteBlockType.CODE } ?: return null
        val format = WorkspaceTextFormat.fromLanguage(block.language) ?: return null
        WorkspaceTextEncoding.validate(block.text)
        return WorkspaceTextDocument(document, format, block)
    }
    fun observe(id: String): Flow<WorkspaceTextDocument?> = documents.observe(id).map(::adapt)
    internal suspend fun createReviewedScan(title: String, csv: WorkspaceCsv, header: Boolean, column: Int,
        original: ScanOriginal?, request: String, authorize: () -> Unit): WorkspaceTextDocument = database.withTransaction {
        authorize()
        require(UUID.fromString(request).toString() == request)
        csv.requireValid()
        require(column in 0 until csv.rows.maxOf { it.size } && csv.rows.size > (if (header) 1 else 0))
        require(csv.rows.flatten().none { it.trimStart().startsWith('=') })
        require(csv.rows.flatten().any { it.isNotBlank() })
        original?.checkCurrent(database, sheetPolicy)
        check(database.workspaceContextDao().handoffResults("%\"scanRequest\":\"$request\"%").isEmpty())
        val saved = create(title, WorkspaceTextFormat.CSV, csv.encode())
        sheetPolicy?.setAccess(saved.id, WorkspaceAiAccess.LOCAL_ONLY)
        val source = ScanSheetSource(original, column, header, saved.revision)
        database.workspaceContextDao().provenance(source.provenance(saved.id, request))
        original?.checkCurrent(database, sheetPolicy)
        authorize()
        saved
    }

    internal suspend fun scanOrigin(sheetId: String): ScanSheetSource? =
        database.workspaceContextDao().provenanceFor(sheetId)?.let { ScanSheetSource.read(it) }

    internal suspend fun scanPhoto(sheetId: String, revision: Long): String = database.withTransaction {
        current(sheetId, revision)
        val original = requireNotNull(scanOrigin(sheetId)?.original)
        original.checkCurrent(database, sheetPolicy)
        original.noteId
    }
    internal fun observeSheetIds(): Flow<List<String>> =
        database.notebookDocumentDao().observeSingleCodeNoteIds(WorkspaceTextFormat.CSV.blockLanguage)
    suspend fun get(id: String): WorkspaceTextDocument? = adapt(documents.load(id))
    private fun validate(format: WorkspaceTextFormat, text: String) {
        WorkspaceTextEncoding.validate(text)
        if (format == WorkspaceTextFormat.CSV) WorkspaceCsv.parse(text)
    }
    suspend fun create(title: String, format: WorkspaceTextFormat, text: String = ""): WorkspaceTextDocument = database.withTransaction {
        require(title.isNotBlank() && title.length <= 120)
        validate(format, text)
        val note = notes.createNote(title = title)
        val block = NoteBlock(UUID.randomUUID().toString(), 0, NoteBlockType.CODE, text, language = format.blockLanguage)
        check(documents.commit(note.id, 1, listOf(block), title) is CommitOutcome.Committed) { "Cannot create document" }
        requireNotNull(get(note.id))
    }
    suspend fun current(id: String, expectedRevision: Long): WorkspaceTextDocument = requireNotNull(get(id)).also {
        check(it.revision == expectedRevision) { "Document changed. Reopen it before editing." }
    }
    suspend fun replace(id: String, expectedRevision: Long, text: String): WorkspaceTextDocument = database.withTransaction {
        val current = current(id, expectedRevision)
        validate(current.format, text)
        check(documents.apply(id, expectedRevision, DocumentCommand.SetText(current.block.id, text)) is CommitOutcome.Committed) {
            "Document changed or could not be saved"
        }
        requireNotNull(get(id)).also { remember(current, it) }
    }
    suspend fun undo(id: String, expectedRevision: Long): WorkspaceTextDocument = historyStep(id, expectedRevision, true)
    suspend fun redo(id: String, expectedRevision: Long): WorkspaceTextDocument = historyStep(id, expectedRevision, false)
    private suspend fun historyStep(id: String, expectedRevision: Long, undo: Boolean): WorkspaceTextDocument = database.withTransaction {
        val before = current(id, expectedRevision)
        val previous = synchronized(historyLock) { requireNotNull(history[id]?.takeIf { it.revision == expectedRevision }) }
        val target = (if (undo) previous.undo else previous.redo).lastOrNull() ?: error("No session history")
        WorkspaceTextEncoding.validate(target)
        check(documents.apply(id, expectedRevision, DocumentCommand.SetText(before.block.id, target)) is CommitOutcome.Committed)
        val after = requireNotNull(get(id))
        synchronized(historyLock) {
            history[id] = if (undo) History(after.revision, previous.undo.dropLast(1), bounded(previous.redo + before.text))
                else History(after.revision, bounded(previous.undo + before.text), previous.redo.dropLast(1))
        }
        after
    }
    suspend fun replaceRange(id: String, expectedRevision: Long, start: Int, end: Int, expectedText: String,
        replacement: String): WorkspaceTextDocument = database.withTransaction {
        val before = current(id, expectedRevision)
        require(start in 0..before.text.length && end in start..before.text.length)
        require(before.text.substring(start, end) == expectedText) { "Selected text changed" }
        replace(id, expectedRevision, before.text.replaceRange(start, end, replacement))
    }
    suspend fun editCsv(id: String, expectedRevision: Long, command: WorkspaceCsvCommand): WorkspaceTextDocument = database.withTransaction {
        val current = current(id, expectedRevision)
        require(current.format == WorkspaceTextFormat.CSV)
        val table = WorkspaceCsv.parse(current.text)
        val changed = when (command) {
            is WorkspaceCsvCommand.SplitText -> table.splitText(command).output
            is WorkspaceCsvCommand.SetCell -> table.set(command.row, command.column, command.value)
            is WorkspaceCsvCommand.SortRows -> table.sortRows(command.column, command.header, command.descending)
            is WorkspaceCsvCommand.AddRow -> table.insertRow(table.rows.size)
            is WorkspaceCsvCommand.InsertRow -> table.insertRow(command.index)
            is WorkspaceCsvCommand.DeleteRow -> table.deleteRow(command.index)
            is WorkspaceCsvCommand.InsertColumn -> table.insertColumn(command.index)
            is WorkspaceCsvCommand.DeleteColumn -> table.deleteColumn(command.index)
            is WorkspaceCsvCommand.FillDown -> table.fillDown(command.firstRow, command.lastRow, command.firstColumn, command.lastColumn)
            is WorkspaceCsvCommand.RemoveDuplicates -> table.removeDuplicates(command.column, command.header)
            is WorkspaceCsvCommand.AddTotal -> table.insertRow(table.rows.size).set(table.rows.size, command.column, command.formula)
        }
        sheetEntryRule(id)?.let { rule ->
            val changedRows = when (command) {
                is WorkspaceCsvCommand.SetCell -> if (command.column == rule.column) command.row..command.row else IntRange.EMPTY
                is WorkspaceCsvCommand.FillDown -> if (rule.column in command.firstColumn..command.lastColumn)
                    (command.firstRow + 1)..command.lastRow else IntRange.EMPTY
                is WorkspaceCsvCommand.AddTotal -> if (command.column == rule.column) table.rows.size..table.rows.size else IntRange.EMPTY
                else -> IntRange.EMPTY
            }
            if (!changedRows.isEmpty()) {
                val formulas = HaloSheetFormulas(changed)
                require(changedRows.all { row -> rule.header && row == 0 || rule.accepts(formulas.display(row, rule.column)) }) { "The entry does not match this column's rule" }
            }
        }
        replace(id, expectedRevision, changed.encode())
    }
    internal fun sheetBookmarks(id: String): List<SheetBookmark> {
        val saved = sheetRanges.getString(id, null) ?: return emptyList()
        val ranges = org.json.JSONArray(saved)
        return List(ranges.length()) { index ->
            val item = ranges.getJSONObject(index)
            SheetBookmark(item.getString("name"), item.getInt("firstRow"), item.getInt("lastRow"),
                item.getInt("firstColumn"), item.getInt("lastColumn"))
        }
    }

    /** Ranges bookmark addresses on this device. They never rewrite cells or follow a sorted value. */
    internal suspend fun updateSheetBookmark(id: String, expectedRevision: Long, bookmark: SheetBookmark, remove: Boolean) =
        database.withTransaction {
            val current = current(id, expectedRevision)
            require(current.format == WorkspaceTextFormat.CSV)
            val before = sheetBookmarks(id)
            val after = if (remove) {
                require(bookmark in before)
                before - bookmark
            } else {
                require(before.size < 32 && before.none { it.name.equals(bookmark.name, ignoreCase = true) })
                require(bookmark.fits(WorkspaceCsv.parse(current.text)))
                before + bookmark
            }
            val editor = sheetRanges.edit()
            if (after.isEmpty()) editor.remove(id)
            else editor.putString(id, org.json.JSONArray(after.map { it.json() }).toString())
            check(editor.commit())
            current
        }

    internal fun sheetEntryRule(id: String): HaloSheetEntryRule? = HaloSheetEntryRule.decode(sheetRules.getString(id, null))

    internal suspend fun setSheetEntryRule(id: String, expectedRevision: Long, rule: HaloSheetEntryRule?) = database.withTransaction {
        val current = current(id, expectedRevision)
        require(current.format == WorkspaceTextFormat.CSV)
        if (rule != null) require(rule.valid() && rule.column < WorkspaceCsv.parse(current.text).rows.maxOf { it.size })
        val editor = sheetRules.edit()
        if (rule == null) editor.remove(id) else editor.putString(id, rule.encode())
        check(editor.commit())
    }
    suspend fun import(sourceId: String, expectedVersion: String): WorkspaceTextDocument {
        val original = requireSource(sourceId, expectedVersion)
        val format = requireNotNull(WorkspaceTextFormat.fromFile(original.displayName, original.mimeType)) { "Unsupported text format" }
        val source = files.pinLocalCopy(WorkspaceObjectId(sourceId), expectedVersion, WorkspaceTextEncoding.MAX_BYTES.toLong())
        // The file owner compares the observed version under its shared relink/copy lock.
        val bytes = readBounded(source)
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        require(sha == source.sha256)
        val text = WorkspaceTextEncoding.decode(bytes)
        validate(format, text)
        return database.withTransaction {
            requireSource(sourceId, requireNotNull(source.version))
            val document = create(source.displayName.take(120), format, text)
            protectCopy(sourceId, document.id)
            database.workspaceContextDao().provenance(ObjectProvenance(document.id, sourceId, requireNotNull(source.version),
                JSONObject().put("operation", "file-document-import").put("format", format.name)
                    .put("blockId", document.block.id).put("encoding", "UTF-8").toString()))
            document
        }
    }
    suspend fun export(id: String, expectedRevision: Long, format: WorkspaceTextFormat? = null): WorkspaceFile {
        val current = current(id, expectedRevision)
        val target = format ?: current.format
        // CSV conversion must be explicit valid CSV, never a guessed split that discards quoted fields.
        validate(target, current.text)
        val bytes = WorkspaceTextEncoding.encode(current.text)
        val name = current.document.title.take(100).let { if (it.endsWith("." + target.extension, true)) it else it + "." + target.extension }
        return files.createManagedFile(name, target.mime, bytes, id, expectedRevision.toString(),
            JSONObject().put("operation", "file-document-export").put("format", target.name)
                .put("blockId", current.block.id).put("encoding", "UTF-8").toString(), published = { protectCopy(id, it.objectId.value) }) {
            val observed = current(id, expectedRevision)
            check(observed.block == current.block)
        }
    }
    /** Explicit conversion of an ordinary rich note; managed literal-file blocks use exact export instead. */
    suspend fun exportNote(id: String, expectedRevision: Long, format: WorkspaceTextFormat): WorkspaceFile {
        get(id)?.let { return export(id, expectedRevision, format) }
        val document = requireNotNull(documents.load(id))
        require(document.lifecycle == WorkspaceLifecycle.ACTIVE && document.revision == expectedRevision)
        val table = if (format != WorkspaceTextFormat.CSV) null else {
            val origin = requireNotNull(database.workspaceContextDao().provenanceFor(id))
            val metadata = JSONObject(origin.metadata)
            require(metadata.getString("operation") == "sheet-chart-report-v1")
            document.blocks.single { it.id == metadata.getString("tableBlockId") && it.type == NoteBlockType.CODE && it.language == "csv" && !it.isPendingDeletion() }
                .also { block -> WorkspaceCsv.parse(block.text).also { require(it.rows.size >= 2 && it.rows.all { row -> row.size == 2 }) } }
        }
        val text = table?.text ?: if (document.blocks.isEmpty()) requireNotNull(notes.getNote(id)).body
            else if (format == WorkspaceTextFormat.MARKDOWN) NotebookDocumentCodec.serialize(document.blocks)
            else NotebookDocumentCodec.plainText(document.blocks)
        val bytes = WorkspaceTextEncoding.encode(text)
        return files.createManagedFile(document.title.take(100) + "." + format.extension, format.mime, bytes, id,
            expectedRevision.toString(), JSONObject().put("operation", "file-note-export").put("format", format.name)
                .put("projection", true).put("tableBlockId", table?.id).toString(), published = { protectCopy(id, it.objectId.value) }) {
            val current = requireNotNull(documents.load(id))
            require(current.lifecycle == WorkspaceLifecycle.ACTIVE && current.revision == expectedRevision)
        }
    }

    internal suspend fun previewRangeNote(selection: SheetNoteSelection): SheetNoteTransfer {
        val sheet = current(selection.noteId, selection.revision)
        require(sheet.format == WorkspaceTextFormat.CSV && sheet.document.lifecycle == WorkspaceLifecycle.ACTIVE)
        return withContext(Dispatchers.Default) { selection.project(WorkspaceCsv.parse(sheet.text)) }
    }

    /** One exact proof produces one new note. A lost receipt may be recovered without overwriting
     * an edited note, disclosing a private output, or writing the table a second time. */
    internal suspend fun saveRangeNote(selection: SheetNoteSelection, proof: String, access: suspend (String) -> Unit):
        SheetNoteReceipt {
        access(selection.noteId)
        val transfer = previewRangeNote(selection)
        require(transfer.proof == proof)
        return database.withTransaction {
            access(selection.noteId)
            val source = current(selection.noteId, selection.revision)
            require(source.format == WorkspaceTextFormat.CSV && source.document.lifecycle == WorkspaceLifecycle.ACTIVE)
            val past = database.workspaceContextDao().handoffResults("%\"sheetRangeProof\":\"$proof\"%")
            if (past.isNotEmpty()) {
                val match = past.single()
                check(match.sourceId == selection.noteId && match.revision == selection.revision.toString())
                access(match.objectId)
                val previous = requireNotNull(documents.load(match.objectId))
                val blockId = JSONObject(match.metadata).getString("tableBlockId")
                check(previous.lifecycle == WorkspaceLifecycle.ACTIVE &&
                    previous.blocks.singleOrNull { it.id == blockId }?.editableTable() == transfer.table)
                access(selection.noteId)
                return@withTransaction SheetNoteReceipt(previous.noteId, previous.revision, blockId, false)
            }
            val note = notes.createNote(title = selection.title)
            val block = NoteBlock(UUID.randomUUID().toString(), 0, NoteBlockType.PARAGRAPH, transfer.table.markdown)
            check(documents.commit(note.id, 1, listOf(block), selection.title) is CommitOutcome.Committed)
            val saved = requireNotNull(documents.load(note.id))
            check(saved.lifecycle == WorkspaceLifecycle.ACTIVE && saved.blocks.single().id == block.id &&
                saved.blocks.single().editableTable() == transfer.table)
            protectCopy(selection.noteId, note.id)
            database.workspaceContextDao().provenance(ObjectProvenance(note.id, selection.noteId,
                selection.revision.toString(), transfer.metadata(block.id)))
            access(selection.noteId)
            SheetNoteReceipt(saved.noteId, saved.revision, block.id, true)
        }
    }

    private suspend fun tableSource(id: String, revision: Long, blockId: String, request: String): Pair<NotebookDocument, NoteTableTransfer> {
        require(UUID.fromString(request).toString() == request && WorkspaceActionIds.isValid(blockId))
        val document = requireNotNull(documents.load(id))
        require(document.lifecycle == WorkspaceLifecycle.ACTIVE && document.revision == revision && adapt(document) == null)
        val table = requireNotNull(document.blocks.single { it.id == blockId }.editableTable())
        val transfer = NoteTableTransfer.from(table)
        require(transfer.rows.any { row -> row.any { it.isNotBlank() } })
        return document to transfer
    }

    private suspend fun newTableRequest(request: String) {
        check(database.workspaceContextDao().handoffResults("%\"noteTableRequest\":\"$request\"%").isEmpty())
    }

    internal suspend fun createTableSheet(id: String, revision: Long, blockId: String, title: String, request: String,
        access: suspend () -> Unit): WorkspaceTextDocument = database.withTransaction {
        access()
        val (_, table) = tableSource(id, revision, blockId, request)
        newTableRequest(request)
        val sheet = create(title, WorkspaceTextFormat.CSV, table.csv)
        check(sheet.text == table.csv)
        protectCopy(id, sheet.id)
        database.workspaceContextDao().provenance(ObjectProvenance(sheet.id, id, revision.toString(),
            table.metadata(blockId, request, true)))
        access()
        sheet
    }

    internal suspend fun exportTable(id: String, revision: Long, blockId: String, request: String,
        access: suspend () -> Unit): WorkspaceFile {
        access()
        val (document, table) = tableSource(id, revision, blockId, request)
        val name = document.title.take(96).trimEnd().ifBlank { "Halo" } + ".csv"
        return files.createManagedFile(name, WorkspaceTextFormat.CSV.mime, WorkspaceTextEncoding.encode(table.csv),
            id, revision.toString(), table.metadata(blockId, request, false),
            published = { protectCopy(id, it.objectId.value); access() }) {
            access()
            newTableRequest(request)
            check(documents.load(id) == document)
        }
    }

    suspend fun exportReadingCopy(id: String, expectedRevision: Long, language: String): WorkspaceFile {
        val document = requireNotNull(documents.load(id))
        require(document.lifecycle == WorkspaceLifecycle.ACTIVE && document.revision == expectedRevision && adapt(document) == null)
        val (title, bytes) = withContext(Dispatchers.Default) {
            val book = NoteEpub.project(document.title, document.blocks)
            book.title to NoteEpub.encode(book, language)
        }
        return files.createManagedFile(title.take(100) + ".epub", NoteEpub.MIME, bytes, id,
            expectedRevision.toString(), JSONObject().put("operation", "file-note-export")
                .put("format", "EPUB").put("language", language).put("projection", true).toString(),
            published = { protectCopy(id, it.objectId.value) }) {
            val current = requireNotNull(documents.load(id))
            require(current == document && current.lifecycle == WorkspaceLifecycle.ACTIVE)
        }
    }

    suspend fun exportPaginatedNote(id: String, expectedRevision: Long, includeComments: Boolean,
        firstPage: Int?, lastPage: Int?): WorkspaceFile {
        val document = requireNotNull(documents.load(id))
        require(document.lifecycle == WorkspaceLifecycle.ACTIVE && document.revision == expectedRevision && adapt(document) == null)
        val snapshot = try { sheetReports.compare(id) }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { null } // Detached notes keep their original printable blocks.
        val bytes = withContext(Dispatchers.Default) {
            NotePdfDocument(context).render(document, includeComments, firstPage, lastPage, snapshot)
        }
        return files.createManagedFile(document.title.take(100) + ".pdf", "application/pdf", bytes, id,
            expectedRevision.toString(), JSONObject().put("operation", "file-note-layout-export")
                .put("format", "PDF").put("projection", true).put("includeComments", includeComments)
                .put("firstPage", firstPage ?: JSONObject.NULL).put("lastPage", lastPage ?: JSONObject.NULL).toString(), published = { protectCopy(id, it.objectId.value) }) {
            val current = requireNotNull(documents.load(id))
            require(current.lifecycle == WorkspaceLifecycle.ACTIVE && current.revision == expectedRevision)
        }
    }
    suspend fun requireSource(id: String, version: String): WorkspaceFile = versions.current(WorkspaceFileVersion(id, version))
    private suspend fun readBounded(file: WorkspaceFile): ByteArray = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(file.uri).use { input ->
            requireNotNull(input)
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                coroutineContext.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                require(output.size() + count <= WorkspaceTextEncoding.MAX_BYTES)
                output.write(buffer, 0, count)
            }
            output.toByteArray()
        }
    }
}

sealed interface WorkspaceCsvCommand {
    data class SplitText(val column: Int, val rows: Set<Int>, val delimiter: String) : WorkspaceCsvCommand
    data class SetCell(val row: Int, val column: Int, val value: String) : WorkspaceCsvCommand
    data object AddRow : WorkspaceCsvCommand
    data class SortRows(val column: Int, val header: Boolean, val descending: Boolean) : WorkspaceCsvCommand
    data class InsertRow(val index: Int) : WorkspaceCsvCommand
    data class DeleteRow(val index: Int) : WorkspaceCsvCommand
    data class InsertColumn(val index: Int) : WorkspaceCsvCommand
    data class DeleteColumn(val index: Int) : WorkspaceCsvCommand
    data class FillDown(val firstRow: Int, val lastRow: Int, val firstColumn: Int, val lastColumn: Int) : WorkspaceCsvCommand
    data class RemoveDuplicates(val column: Int?, val header: Boolean) : WorkspaceCsvCommand
    data class AddTotal(val column: Int, val formula: String) : WorkspaceCsvCommand
}
