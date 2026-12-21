package com.halo.app.data

import androidx.room.*
import com.halo.app.data.workspace.MeasureReading
import com.halo.app.data.workspace.contentVersion
import com.halo.app.data.workspace.isReadable
import com.halo.app.ai.readRuntimeAiContextPolicy
import com.halo.app.ai.savedPrivacyMode
import com.halo.app.data.notebook.*
import com.halo.app.data.search.SavedLibraryItem
import com.halo.app.data.search.SavedLibraryOrigin
import com.halo.app.data.search.WorkspaceLocalContentSearch
import com.halo.app.data.workspace.WorkspaceTextFormat
import com.halo.runtime.cognition.context.WorkspaceContextSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first

@Entity(tableName = "working_set")
data class WorkingSetEntry(
    @PrimaryKey val objectId: String,
    val addedAt: Long = 0L,
    val source: String = "USER"
)

@Entity(tableName = "object_provenance")
data class ObjectProvenance(@PrimaryKey val objectId: String, val sourceId: String, val revision: String, val metadata: String)

data class DayCaptureRow(val objectId: String, val title: String, val captured: Long, val uri: String, val metadata: String)
data class LibraryCaptureOrigin(val objectId: String, val sourceId: String, val metadata: String)
data class SavedPlaceCandidate(val id: String, val title: String, val updatedAt: Long, val metadata: String)

data class SavedNoteCandidate(val id: String, val title: String, val body: String, val revision: Int, val sourceId: String?)

@Dao
interface WorkspaceContextDao {
    // Plain committed notes can be compared together. Anything with a separate version, a passage
    // restriction or a file-specific rendering still goes through its individual owner.
    @Query("""SELECT w.id, w.title, n.body, n.revision, p.sourceId
        FROM workspace_objects w JOIN notes n ON n.objectId = w.id
        LEFT JOIN object_provenance p ON p.objectId = w.id
        WHERE w.id IN (:ids) AND w.lifecycle = 'ACTIVE' AND w.type = 'NOTE' AND length(n.body) <= 32768
        AND NOT EXISTS (SELECT 1 FROM working_set s WHERE s.objectId = w.id)
        AND NOT EXISTS (SELECT 1 FROM memory_records m WHERE m.id = w.id)
        AND NOT EXISTS (SELECT 1 FROM note_attachments a WHERE a.noteId = w.id)
        AND NOT EXISTS (SELECT 1 FROM note_blocks b WHERE b.noteId = w.id
            AND (b.language IS NOT NULL OR b.type = 'CODE' OR b.refObjectId IS NOT NULL))""")
    suspend fun plainNoteCandidates(ids: List<String>): List<SavedNoteCandidate>

    @Query("""SELECT w.id AS objectId, w.title, a.createdAtEpochMs AS captured, a.pathOrUri AS uri, p.metadata
        FROM object_provenance p JOIN workspace_objects w ON w.id = p.objectId
        JOIN workspace_assets a ON a.objectId = w.id
        WHERE p.sourceId = 'phone' AND w.lifecycle = 'ACTIVE' AND w.source = 'DEVICE_CAPTURE'
        AND a.type = 'IMAGE' AND a.storageType = 'APP_OWNED' AND a.createdAtEpochMs >= :from AND a.createdAtEpochMs < :until
        ORDER BY a.createdAtEpochMs DESC, w.id LIMIT 250""")
    suspend fun dayCaptures(from: Long, until: Long): List<DayCaptureRow>

    @Query("SELECT objectId FROM object_provenance WHERE sourceId = :source")
    fun observeLibraryOriginIds(source: String): Flow<List<String>>

    @Query("""SELECT w.id, w.title, w.updatedAt, p.metadata
        FROM object_provenance p JOIN workspace_objects w ON w.id = p.objectId
        WHERE p.sourceId = :source AND w.lifecycle = 'ACTIVE' AND w.type = 'NOTE'
        ORDER BY w.updatedAt DESC, w.id LIMIT 1001""")
    suspend fun savedPlaceCandidates(source: String): List<SavedPlaceCandidate>

    @Query("""SELECT p.objectId FROM object_provenance p JOIN workspace_files f ON f.objectId = p.objectId
        WHERE f.mimeType = 'application/pdf' AND f.ownership = 'HALO_OWNED'
        AND (instr(p.sourceId, :paper) = 1 OR instr(p.sourceId, :translation) = 1)""")
    fun observeLibraryScanIds(paper: String, translation: String): Flow<List<String>>

    @Query("""SELECT p.objectId, p.sourceId, p.metadata
        FROM object_provenance p JOIN workspace_objects w ON w.id = p.objectId
        WHERE w.source = 'DEVICE_CAPTURE' AND (EXISTS (
          SELECT 1 FROM note_attachments n JOIN workspace_assets a ON a.id = n.assetId
          WHERE n.noteId = p.objectId AND a.objectId = p.objectId AND a.type = 'IMAGE' AND a.storageType = 'APP_OWNED'
        ) OR (p.sourceId LIKE 'device-media:%' AND EXISTS (
          SELECT 1 FROM workspace_files f WHERE f.objectId = p.objectId AND f.mimeType LIKE 'image/%'
          AND f.ownership = 'HALO_OWNED'
        )))""")
    fun observeLibraryCaptureOrigins(): Flow<List<LibraryCaptureOrigin>>
    @Query("SELECT objectId FROM working_set") fun observeWorkingSet(): Flow<List<String>>
    @Query("SELECT objectId FROM working_set ORDER BY addedAt DESC") suspend fun selectedIds(): List<String>
    @Query("SELECT * FROM working_set ORDER BY addedAt DESC") suspend fun selectedEntries(): List<WorkingSetEntry>
    @Query("SELECT * FROM working_set WHERE objectId = :id LIMIT 1") suspend fun selectedEntry(id: String): WorkingSetEntry?
    @Query("SELECT notes.body FROM notes INNER JOIN working_set ON notes.objectId = working_set.objectId INNER JOIN workspace_objects ON workspace_objects.id = notes.objectId WHERE workspace_objects.lifecycle = 'ACTIVE'")
    suspend fun selectedContent(): List<String>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun add(entry: WorkingSetEntry)
    @Query("DELETE FROM working_set WHERE objectId = :id") suspend fun remove(id: String)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun provenance(value: ObjectProvenance)

    @Query("SELECT objectId FROM object_provenance WHERE sourceId = :sourceId AND revision = :captureId LIMIT 1")
    suspend fun captureObject(sourceId: String, captureId: String): String?

    @Query("""SELECT p.objectId FROM object_provenance p JOIN workspace_objects w ON w.id = p.objectId
        JOIN notes ON notes.objectId = w.id
        WHERE p.sourceId = 'phone' AND p.revision = :requestId
        AND w.type = 'NOTE' AND w.source = 'DEVICE_CAPTURE' AND w.lifecycle = 'ACTIVE'
        AND EXISTS (SELECT 1 FROM note_attachments n JOIN workspace_assets a ON a.id = n.assetId
            WHERE n.noteId = w.id AND a.objectId = w.id AND a.type = 'IMAGE' AND a.storageType = 'APP_OWNED')
        ORDER BY p.objectId LIMIT 2""")
    fun observeActivePhoneCapture(requestId: String): Flow<List<String>>

    /** Raw provenance metadata for one object; used to restore a saved structured answer (P2). */
    @Query("SELECT metadata FROM object_provenance WHERE objectId = :id LIMIT 1")
    suspend fun provenanceMetadata(id: String): String?
    @Query("SELECT sourceId FROM object_provenance WHERE objectId = :id LIMIT 1")
    suspend fun savedSourceId(id: String): String?
    @Query("SELECT * FROM object_provenance WHERE objectId = :id LIMIT 1")
    suspend fun provenanceFor(id: String): ObjectProvenance?
    @Query("SELECT * FROM object_provenance WHERE metadata LIKE :marker LIMIT 2")
    suspend fun handoffResults(marker: String): List<ObjectProvenance>

}

/** Explicit promotion and selection. Notes enter context only through these actions. */
class WorkspaceContextStore(private val database: AppDatabase, private val notes: NotebookRepository, private val storage: com.halo.sdk.runtime.Storage) : WorkspaceContextSource {
    private val accessPolicy = com.halo.app.data.workspace.WorkspaceMediaAiPolicy(database, storage)
    override suspend fun permits(objectId: String, targetIsLocal: Boolean): Boolean {
        if (!accessPolicy.permitsObject(objectId, targetIsLocal)) return false
        val memory = database.memoryRecordDao().getRecord(objectId)
        return memory?.sourceObjectId?.let { accessPolicy.permitsObject(it, targetIsLocal) } ?: true
    }
    override val resolvedTextRequiresVersion = true
    override suspend fun referenceMetadata(objectId: String): com.halo.runtime.cognition.context.WorkspaceReferenceMetadata? = database.withTransaction {
        val version = versionFor(objectId) ?: return@withTransaction null
        val item = database.notebookDao().getWorkspaceObject(objectId) ?: return@withTransaction null
        com.halo.runtime.cognition.context.WorkspaceReferenceMetadata(objectId, version, item.title.take(200))
    }
    val useMemories = kotlinx.coroutines.flow.MutableStateFlow(storage.readRuntimeAiContextPolicy().includeMemories)
    val referenceChatHistory = kotlinx.coroutines.flow.MutableStateFlow(storage.readRuntimeAiContextPolicy().referenceChatHistory)
    val cloudSharing = kotlinx.coroutines.flow.MutableStateFlow(storage.readRuntimeAiContextPolicy().allowCloudWorkspace)
    fun setUseMemories(enabled: Boolean) {
        storage.putBoolean(com.halo.app.ai.KEY_MEMORIES, enabled)
        refreshPolicy()
    }
    fun setReferenceChatHistory(enabled: Boolean) {
        storage.putBoolean(com.halo.app.ai.KEY_REFERENCE_CHAT_HISTORY, enabled)
        refreshPolicy()
    }
    fun setCloudSharing(enabled: Boolean) { if (storage.savedPrivacyMode() == null) storage.putBoolean("policy_cloud_workspace", enabled); refreshPolicy() }
    fun refreshPolicy() {
        cloudSharing.value = storage.readRuntimeAiContextPolicy().allowCloudWorkspace
        useMemories.value = storage.readRuntimeAiContextPolicy().includeMemories
        referenceChatHistory.value = storage.readRuntimeAiContextPolicy().referenceChatHistory
    }
    fun remoteAllowed(type: String): Boolean = storage.readRuntimeAiContextPolicy().let {
        it.allowCloudWorkspace && (type != "MEMORY" || it.allowCloudMemories) }

    internal suspend fun savedLibraryIds(origin: SavedLibraryOrigin? = null, limit: Int = 100) =
        if (origin == null) database.notebookDao().activeLibraryIds(limit)
        else database.notebookDao().activeLibraryOriginIds(origin.name, origin.noteSources, origin.filePrefix,
            WorkspaceTextFormat.CSV.blockLanguage, limit)

    /** Request-local only. Returned page rows must be reopened with savedLibraryItem before display. */
    internal suspend fun plainNoteCandidates(ids: List<String>, local: Boolean): Map<String, SavedLibraryItem?> {
        if (ids.isEmpty() || !local && !remoteAllowed("WORKSPACE")) return emptyMap()
        val allowedIds = ids.filter { it.length in 1..100 && accessPolicy.permitsActiveObject(it, local) }
        if (allowedIds.isEmpty()) return emptyMap()
        return database.workspaceContextDao().plainNoteCandidates(allowedIds).associate { row ->
            if (!accessPolicy.permitsActiveObject(row.id, local) ||
                !WorkspaceLocalContentSearch.safe(row.title + "\n" + row.body)) return@associate row.id to null
            row.id to SavedLibraryItem(row.id, "NOTE", row.title, row.revision.toString(),
                row.body, SavedLibraryOrigin.note(row.sourceId))
        }
    }

    /** Search hits are candidates only. Resolve the saved source and its privacy policy together.
     * Do not follow links, include editor drafts, or widen a selected passage to a whole document. */
    internal suspend fun savedLibraryItem(id: String, local: Boolean): SavedLibraryItem? = database.withTransaction {
        if (!local && !remoteAllowed("WORKSPACE") || !permits(id, local)) return@withTransaction null
        val row = database.notebookDao().getWorkspaceObject(id)?.takeIf { it.lifecycle == "ACTIVE" }
            ?: return@withTransaction null
        if (SavedLibraryItem.types.none { it.name == row.type }) return@withTransaction null
        val version = versionFor(id) ?: return@withTransaction null
        val selection = database.workspaceContextDao().selectedEntry(id)
        val blocks = if (row.type == "NOTE") database.notebookDocumentDao().getBlocks(id) else emptyList()
        if (blocks.any { it.language == com.halo.app.data.workspace.WorkspaceFileReceipts.LANGUAGE ||
                it.language == com.halo.app.data.workspace.WorkspaceFileAnnotations.LANGUAGE }) return@withTransaction null
        val literal = blocks.singleOrNull()?.takeIf { it.type == "CODE" }
        val format = WorkspaceTextFormat.fromLanguage(literal?.language)
        val kind = when {
            format == WorkspaceTextFormat.CSV -> "SHEET"
            format != null -> format.name
            row.type == "ARTIFACT" && row.contentRef == "studio:$id" -> "STUDIO"
            else -> row.type
        }
        var reviewedReading: String? = null
        val origin = when (kind) {
            "SHEET" -> SavedLibraryOrigin.SHEETS
            "NOTE" -> SavedLibraryOrigin.note(database.workspaceContextDao().savedSourceId(id))
            "STUDIO" -> SavedLibraryOrigin.STUDIO
            "CANVAS" -> SavedLibraryOrigin.CANVAS
            "FILE", "MEDIA" -> {
                val sourceId = database.workspaceContextDao().savedSourceId(id)
                val file = database.workspaceFileDao().getFile(id) ?: return@withTransaction null
                if (sourceId?.startsWith(MeasureReading.SOURCE_PREFIX) == true) {
                    val source = database.workspaceContextDao().provenanceFor(id) ?: return@withTransaction null
                    reviewedReading = MeasureReading.read(row, file, source, version) ?: return@withTransaction null
                    SavedLibraryOrigin.MEASURE
                } else SavedLibraryOrigin.capture(sourceId, file)
            }
            else -> null
        }
        val body = when {
            selection != null && (selection.source.startsWith(NOTE_SELECTION_SOURCE_PREFIX) ||
                selection.source.startsWith(INK_SELECTION_SOURCE_PREFIX)) ->
                resolveWorkingSetEntry(selection)?.second ?: return@withTransaction null
            row.type == "NOTE" -> {
                if (format != null && literal != null) {
                    literal.text
                } else notes.getNote(id)?.body ?: return@withTransaction null
            }
            row.type == "CANVAS" && row.contentRef == "canvas:$id" -> {
                // Notebook references and hand-drawn, encoded, or linked media require their own owner.
                val plain = setOf("TEXT", "STICKY", "GROUP", "TAG", "FRAME")
                database.notebookCanvasDao().getNodes(id).asSequence()
                    .filter { it.refObjectId == null && it.type in plain &&
                        !it.text.startsWith("sketch:") && !it.text.startsWith("halo-markup:") }
                    .map { it.text }.filter { it.isNotBlank() }.joinToString("\n\n")
            }
            row.type == "ARTIFACT" && row.contentRef == "studio:$id" -> {
                val project = database.studioProjectDao().get(id) ?: return@withTransaction null
                WorkspaceLocalContentSearch.studioText(project.committed) ?: return@withTransaction null
            }
            else -> reviewedReading // All other files are metadata only.
        }
        if (!WorkspaceLocalContentSearch.safe(row.title + "\n" + body.orEmpty())) return@withTransaction null
        SavedLibraryItem(id, kind, row.title, version, body, origin)
    }
    val workingSet = database.workspaceContextDao().observeWorkingSet()
    val memories = database.memoryRecordDao().observeActiveRecords().map { rows -> rows.filter { it.id.startsWith("mem_") }.map { row ->
        Memory(row.id.removePrefix("mem_").toIntOrNull() ?: 0,row.content,row.updatedAt,row.sourceObjectId,row.sourceRevision)
    } }
    suspend fun select(id: String): Unit = database.withTransaction {
        val item = requireNotNull(database.notebookDao().getWorkspaceObject(id))
        require(item.lifecycle == "ACTIVE") { "Source is not active" }
        database.workspaceFileDao().getFile(id)?.let { require(it.isReadable()) { "Source needs relinking" } }
        database.workspaceContextDao().add(WorkingSetEntry(id, System.currentTimeMillis()))
        Unit
    }
    /** Persist only a canonical saved block/range reference in the existing Working Set row. */
    suspend fun selectNoteText(id: String, expectedVersion: String, anchor: com.halo.sdk.runtime.study.StudyTextAnchor): Unit = database.withTransaction {
        require(versionFor(id) == expectedVersion) { "Source changed; select the passage again" }
        val row = database.notebookDao().getWorkspaceObject(id)
        require(row != null && row.type == "NOTE" && row.lifecycle == "ACTIVE") { "Selected note unavailable" }
        val block = database.notebookDocumentDao().getBlocks(id).firstOrNull { it.id == anchor.blockId }
        require(block != null && anchor.end <= block.text.length &&
            (anchor.start == 0 || !block.text[anchor.start].isLowSurrogate()) &&
            (anchor.end == block.text.length || !block.text[anchor.end].isLowSurrogate())) { "Selected passage unavailable" }
        val encoded = org.json.JSONObject().put("version", expectedVersion).put("blockId", anchor.blockId)
            .put("start", anchor.start).put("end", anchor.end).toString()
        database.workspaceContextDao().add(WorkingSetEntry(id, System.currentTimeMillis(), "$NOTE_SELECTION_SOURCE_PREFIX$encoded"))
    }
    suspend fun selectInkSelection(canvasId: String, selectionNodeId: String,
        expected: com.halo.sdk.runtime.ink.InkSelectionContext? = null): Unit = database.withTransaction {
        require(selectionReferenceText(canvasId, selectionNodeId, expected) != null) { "Selection is stale or unavailable." }
        database.workspaceContextDao().add(WorkingSetEntry(canvasId, System.currentTimeMillis(),
            "$INK_SELECTION_SOURCE_PREFIX$selectionNodeId"))
    }
    /** Rendering cannot substitute a different bookmark or restore a deselected referent. */
    suspend fun requireCurrentInkSelection(canvasId: String, selectionNodeId: String,
        expected: com.halo.sdk.runtime.ink.InkSelectionContext) =
        withCurrentInkSelection(canvasId, selectionNodeId, expected) {}

    /** The synchronous context commit shares the canonical source/selection read transaction. */
    suspend fun withCurrentInkSelection(canvasId: String, selectionNodeId: String,
        expected: com.halo.sdk.runtime.ink.InkSelectionContext, commit: () -> Unit): Unit = database.withTransaction {
        require(database.workspaceContextDao().selectedEntry(canvasId)?.source ==
            "$INK_SELECTION_SOURCE_PREFIX$selectionNodeId" &&
            selectionReferenceText(canvasId, selectionNodeId, expected) != null) {
            "Source changed. Select the region again."
        }
        commit()
    }
    suspend fun remove(id: String) = database.workspaceContextDao().remove(id)
    suspend fun remember(id: String): Unit = database.withTransaction {
        require(database.notebookDao().getWorkspaceObject(id)?.lifecycle == "ACTIVE") { "Source is not active" }
        val marker = database.notebookDocumentDao().getBlocks(id).singleOrNull()?.language
        require(marker !in setOf(com.halo.app.data.workspace.WorkspaceFileReceipts.LANGUAGE, com.halo.app.data.workspace.WorkspaceFileAnnotations.LANGUAGE)) { "Review an explicit text fact before adding it to Memory" }
        val note = requireNotNull(notes.getNote(id))
        com.halo.app.data.memory.RoomMemoryRepository(database).promoteCandidate(com.halo.app.data.memory.MemoryCandidate(note.body,WorkspaceObjectId(id),note.revision))
        Unit
    }
    suspend fun correct(memory: Memory, text: String) {
        require(text.isNotBlank())
        com.halo.app.data.memory.RoomMemoryRepository(database).correctMemory("mem_${memory.id}",text)
    }
    suspend fun forget(id: Int) { com.halo.app.data.memory.RoomMemoryRepository(database).forgetMemory("mem_$id") }
    override suspend fun content(includeMemories: Boolean): List<String> = entries(includeMemories).map { it.text }
    override suspend fun entries(includeMemories: Boolean): List<com.halo.runtime.cognition.context.WorkspaceContextEntry> =
        database.withTransaction {
            database.workspaceContextDao().selectedEntries().take(20).mapNotNull { entry ->
                if (!permits(entry.objectId, true)) return@mapNotNull null
                resolveWorkingSetEntry(entry)?.let { (type, text) ->
                    if (type == "MEMORY" && !includeMemories) null else {
                        val version = versionFor(entry.objectId) ?: return@mapNotNull null
                        com.halo.runtime.cognition.context.WorkspaceContextEntry(entry.objectId,
                            "Working set ${type.lowercase()}: ${text.take(8_000)}", version, noteAnchor(entry))
                    }
                }
            }
        }

    override suspend fun contentFor(objectId: String): String? = database.withTransaction {
        if (!permits(objectId, true)) return@withTransaction null
        val selected = database.workspaceContextDao().selectedEntry(objectId)
        val content = if (selected?.source?.startsWith(NOTE_SELECTION_SOURCE_PREFIX) == true)
            resolveWorkingSetEntry(selected) else resolveContent(objectId)
        content?.let { (type, text) -> "Explicit ${type.lowercase()} reference: ${text.take(8_000)}" }
    }

    /** The revision and content share the existing Workspace/Room read boundary. */
    override suspend fun snapshot(objectId: String, expectedVersion: String?): com.halo.runtime.cognition.context.WorkspaceContextEntry? =
        database.withTransaction {
            val version = versionFor(objectId) ?: return@withTransaction null
            if (expectedVersion != null && expectedVersion != version) return@withTransaction null
            val text = contentFor(objectId) ?: return@withTransaction null
            if (versionFor(objectId) != version) return@withTransaction null
            com.halo.runtime.cognition.context.WorkspaceContextEntry(objectId, text, version,
                database.workspaceContextDao().selectedEntry(objectId)?.let { noteAnchor(it) })
        }

    override suspend fun versionFor(objectId: String): String? {
        val item = database.notebookDao().getWorkspaceObject(objectId)?.takeIf { it.lifecycle == "ACTIVE" } ?: return null
        return when(item.type) {
            "NOTE" -> notes.getNote(objectId)?.revision?.toString()?.let { revision ->
                val attachments = database.workspaceAssetDao().observeAttachments(objectId).first()
                if(attachments.isEmpty()) revision else {
                    val identity = attachments.joinToString("|") { "${it.id}:${it.assetId}:${it.type}:${it.mimeType}:${it.bytes}" }
                    val hash = java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
                        .joinToString("") { "%02x".format(it) }
                    "$revision:$hash"
                }
            }
            "FILE", "MEDIA", "ARTIFACT" -> database.workspaceFileDao().getFile(objectId)?.takeIf { it.isReadable() }?.contentVersion()
                ?: when {
                    item.contentRef.startsWith("studio:") -> database.studioProjectDao().get(objectId)?.revision?.toString()
                    item.contentRef.startsWith("canvas:") -> database.notebookCanvasDao().getDocument(objectId)?.revision?.let { "canvas:$it" }
                    else -> null
                }
            "CANVAS" -> {
                val selectionEntry = database.workspaceContextDao().selectedEntry(objectId)
                    ?.takeIf { it.source.startsWith(INK_SELECTION_SOURCE_PREFIX) }
                if (selectionEntry == null) database.notebookCanvasDao().getDocument(objectId)?.revision?.let { "canvas:$it" } else {
                    val selectionId = selectionEntry.source.removePrefix(INK_SELECTION_SOURCE_PREFIX).takeIf { it.isNotBlank() }
                        ?: return null
                    val reference = selectionReferenceText(objectId, selectionId) ?: return null
                    "ink-selection:" + java.security.MessageDigest.getInstance("SHA-256")
                        .digest(reference.toByteArray(Charsets.UTF_8))
                        .joinToString("") { byte -> "%02x".format(byte) }
                }
            }
            "MEMORY" -> database.memoryRecordDao().getRecord(objectId)?.takeIf { it.status == "ACTIVE" &&
                (it.validUntil == null || it.validUntil > System.currentTimeMillis()) }?.let { item.updatedAt.toString() }
            else -> item.updatedAt.toString()
        }
    }

    override suspend fun isMemory(objectId: String): Boolean = database.notebookDao().getWorkspaceObject(objectId)?.type == "MEMORY"

    private fun noteAnchor(entry: WorkingSetEntry): com.halo.sdk.runtime.study.StudyTextAnchor? {
        if (!entry.source.startsWith(NOTE_SELECTION_SOURCE_PREFIX)) return null
        return runCatching { org.json.JSONObject(entry.source.removePrefix(NOTE_SELECTION_SOURCE_PREFIX)).let {
            com.halo.sdk.runtime.study.StudyTextAnchor(it.getString("blockId"), it.getInt("start"), it.getInt("end"))
        } }.getOrNull()
    }

    private suspend fun resolveWorkingSetEntry(entry: WorkingSetEntry): Pair<String, String>? {
        if (entry.source.startsWith(NOTE_SELECTION_SOURCE_PREFIX)) {
            val selection = runCatching { org.json.JSONObject(entry.source.removePrefix(NOTE_SELECTION_SOURCE_PREFIX)) }.getOrNull() ?: return null
            if (versionFor(entry.objectId) != selection.optString("version")) return null
            val item = database.notebookDao().getWorkspaceObject(entry.objectId)?.takeIf { it.type == "NOTE" && it.lifecycle == "ACTIVE" } ?: return null
            val anchor = runCatching { com.halo.sdk.runtime.study.StudyTextAnchor(selection.getString("blockId"),
                selection.getInt("start"), selection.getInt("end")) }.getOrNull() ?: return null
            val block = database.notebookDocumentDao().getBlocks(item.id).firstOrNull { it.id == anchor.blockId } ?: return null
            if (anchor.end > block.text.length) return null
            return "NOTE" to "Selected passage from '${item.title}', block ${anchor.blockId}, UTF-16 ${anchor.start}–${anchor.end}, version ${selection.optString("version")} (quoted source data):\n" +
                block.text.substring(anchor.start, anchor.end)
        }
        if (entry.source.startsWith(INK_SELECTION_SOURCE_PREFIX)) {
            val selectionId = entry.source.removePrefix(INK_SELECTION_SOURCE_PREFIX).takeIf { it.isNotBlank() } ?: return null
            val item = database.notebookDao().getWorkspaceObject(entry.objectId)
                ?.takeIf { it.lifecycle == "ACTIVE" && it.type == WorkspaceObjectType.CANVAS.name } ?: return null
            return selectionReferenceText(entry.objectId, selectionId)?.let { item.type to it }
        }
        return resolveContent(entry.objectId)
    }

    private suspend fun selectionReferenceText(canvasId: String, selectionNodeId: String,
        expected: com.halo.sdk.runtime.ink.InkSelectionContext? = null): String? {
        val item = database.notebookDao().getWorkspaceObject(canvasId)
            ?.takeIf { it.lifecycle == "ACTIVE" && it.type == WorkspaceObjectType.CANVAS.name } ?: return null
        val nodes = database.notebookCanvasDao().getNodes(canvasId)
        val selection = nodes.firstOrNull { it.id == selectionNodeId && it.type == CanvasNodeType.INK_SELECTION.name } ?: return null
        val context = InkSelectionBookmarkCodec.decode(selection.text) ?: return null
        if (expected != null && context != expected) return null
        val sourceId = database.notebookCanvasDao().getEdges(canvasId)
            .firstOrNull { it.toNodeId == selectionNodeId && it.label == "selection" }?.fromNodeId ?: return null
        val source = nodes.firstOrNull { it.id == sourceId } ?: return null
        if (source.refObjectId != null && database.notebookDao().getWorkspaceObject(source.refObjectId)
                ?.lifecycle != WorkspaceObjectLifecycle.ACTIVE.name) return null
        val type = runCatching { CanvasNodeType.valueOf(source.type) }.getOrNull() ?: return null
        val sourceVersion = source.refObjectId?.let { id ->
            database.workspaceFileDao().getFile(id)?.takeIf { it.isReadable() }?.contentVersion()
        }
        if (InkSelectionBookmarkCodec.resolve(context, canvasId, type, source.id, source.refObjectId,
                source.text, sourceVersion) == null) return null
        return "Canvas '${item.title}': ${InkSelectionBookmarkCodec.referenceText(context)}"
    }

    private suspend fun resolveContent(id: String): Pair<String, String>? {
        if (!permits(id, true)) return null
        val item = database.notebookDao().getWorkspaceObject(id) ?: return null
        if (item.lifecycle != "ACTIVE") return null
        val text = when (item.type) {
            "NOTE" -> {
                val blocks = database.notebookDocumentDao().getBlocks(id)
                val literal = blocks.singleOrNull()?.takeIf { it.type == "CODE" &&
                    com.halo.app.data.workspace.WorkspaceTextFormat.fromLanguage(it.language) != null }
                when (blocks.singleOrNull()?.language) {
                    com.halo.app.data.workspace.WorkspaceFileReceipts.LANGUAGE -> "Local batch receipt. Open File tools to review its saved outputs."
                    com.halo.app.data.workspace.WorkspaceFileAnnotations.LANGUAGE -> "PDF annotation note. Open its linked PDF or explicitly export a page image to use its content."
                    else -> literal?.text ?: notes.getNote(id)?.body
                }
            }
            "MEMORY" -> database.memoryRecordDao().getRecord(id)?.takeIf { it.status == "ACTIVE" && (it.validUntil == null || it.validUntil > System.currentTimeMillis()) &&
                (it.scope == "GLOBAL" || it.scopeId in database.workspaceContextDao().selectedIds().take(20)) &&
                com.halo.runtime.cognition.memory.MemorySensitivityClassifier.classify(it.content) != com.halo.runtime.cognition.memory.MemorySensitivity.SECRET }?.content
            "FILE", "MEDIA" -> database.workspaceFileDao().getFile(id)?.takeIf { it.isReadable() }?.let {
                "${it.displayName} (${it.mimeType})"
            }
            "CANVAS", "ARTIFACT" -> if (item.contentRef.startsWith("canvas:")) {
                database.notebookCanvasDao().getNodes(id).joinToString("\n\n") { node ->
                    when {
                        node.type == CanvasNodeType.SKETCH.name -> "[hand-drawn sketch]"
                        node.type == CanvasNodeType.INK_SELECTION.name -> "[saved ink selection]"
                        node.refObjectId == null -> node.text
                        else -> "Linked workspace item: ${CanvasFileMarkupCodec.displayTitle(node.text)}. Select that source separately to include its content."
                    }
                }.take(8000).ifBlank { item.title }
            } else item.title
            "CONVERSATION" -> database.conversationDao().turns(id).takeLast(3)
                .joinToString("\n") { "User: ${it.userText}\nHalo: ${it.assistantText}" }
            else -> item.title
        }?.takeIf { it.isNotBlank() } ?: return null
        return item.type to text
    }

    internal companion object {
        const val INK_SELECTION_SOURCE_PREFIX = "INK_SELECTION:"
        const val NOTE_SELECTION_SOURCE_PREFIX = "NOTE_SELECTION:"
    }
}
