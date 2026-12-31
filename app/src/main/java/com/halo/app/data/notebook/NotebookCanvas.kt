package com.halo.app.data.notebook

import com.halo.app.data.workspace.contentVersion
import com.halo.app.data.workspace.isReadable

import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.withTransaction
import com.halo.app.data.AppDatabase
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

enum class CanvasNodeType { TEXT, NOTE, IMAGE, FILE, SKETCH, INK_SELECTION, GROUP, TAG, STICKY, SHAPE, FRAME, COMMENT }

@Entity(
    tableName = "canvas_documents",
    foreignKeys = [
        ForeignKey(
            entity = WorkspaceObjectEntity::class,
            parentColumns = ["id"], childColumns = ["objectId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CanvasDocumentEntity(
    @PrimaryKey val objectId: String,
    val viewportX: Float,
    val viewportY: Float,
    val viewportScale: Float,
    val revision: Int,
)

@Entity(
    tableName = "canvas_nodes",
    foreignKeys = [
        ForeignKey(
            entity = CanvasDocumentEntity::class,
            parentColumns = ["objectId"], childColumns = ["canvasId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("canvasId"), Index("refObjectId")],
)
data class CanvasNodeEntity(
    @PrimaryKey val id: String,
    val canvasId: String,
    val type: String,
    val refObjectId: String?,
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val zIndex: Int,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    @ColumnInfo(defaultValue = "0") val locked: Boolean = false,
)

@Entity(
    tableName = "canvas_edges",
    foreignKeys = [
        ForeignKey(
            entity = CanvasDocumentEntity::class,
            parentColumns = ["objectId"], childColumns = ["canvasId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("canvasId"), Index("fromNodeId"), Index("toNodeId")],
)
data class CanvasEdgeEntity(
    @PrimaryKey val id: String,
    val canvasId: String,
    val fromNodeId: String,
    val toNodeId: String,
    val label: String?,
    val createdAtEpochMs: Long,
)

data class CanvasNode(
    val id: String,
    val type: CanvasNodeType,
    val refObjectId: String?,
    val text: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val zIndex: Int,
    val revision: Long = 0,
    val locked: Boolean = false,
)

data class CanvasEdge(val id: String, val fromNodeId: String, val toNodeId: String, val label: String?)

/** A link review is valid for one edge and the exact endpoints that were shown. */
data class CanvasConnectionTarget(val edge: CanvasEdge, val from: CanvasNode, val to: CanvasNode) {
    fun matches(nodes: List<CanvasNode>, edges: List<CanvasEdge>): Boolean =
        from.id == edge.fromNodeId && to.id == edge.toNodeId && from.id != to.id &&
            edge in edges && from in nodes && to in nodes

    fun other(id: String): CanvasNode? = when (id) {
        from.id -> to
        to.id -> from
        else -> null
    }
}

/** Shared saved/editor drag semantics: explicit group membership wins over spatial fallback. */
fun canvasDragTargets(nodes: List<CanvasNode>, edges: List<CanvasEdge>, selectedIds: Set<String>): Set<String> {
    val targets = selectedIds.toMutableSet()
    val containers = nodes.filter { it.type.isCanvasContainer() && it.refObjectId == null }.associateBy(CanvasNode::id)
    val pending = ArrayDeque(selectedIds)
    while (pending.isNotEmpty()) {
        val group = containers[pending.removeFirst()] ?: continue
        val explicit = edges.filter { it.fromNodeId == group.id && it.label == "group" }.map { it.toNodeId }
        val members = explicit.ifEmpty { nodes.filter { !it.type.isCanvasContainer() && group.containsCenter(it) }.map { it.id } }
        for (id in members) if (targets.add(id) && id in containers) pending.add(id)
    }
    return targets
}

fun canvasLockedIds(nodes: List<CanvasNode>, edges: List<CanvasEdge>): Set<String> =
    canvasDragTargets(nodes, edges, nodes.filter(CanvasNode::locked).mapTo(hashSetOf(), CanvasNode::id))

internal fun CanvasNodeEntity.toCanvasNode(): CanvasNode = CanvasNode(
    id, runCatching { CanvasNodeType.valueOf(type) }.getOrDefault(CanvasNodeType.TEXT),
    refObjectId, text, x, y, width, height, zIndex, updatedAtEpochMs, locked,
)

data class NotebookCanvas(
    val id: String,
    val title: String,
    val viewportX: Float,
    val viewportY: Float,
    val viewportScale: Float,
    val nodes: List<CanvasNode>,
    val edges: List<CanvasEdge>,
)

data class CanvasImageSearchSource(
    val canvasId: String,
    val nodeId: String,
    val objectId: String,
    val canvasTitle: String,
    val displayName: String,
    val mimeType: String,
)

@Dao
interface NotebookCanvasDao {
    @Query(
        """
        SELECT n.canvasId AS canvasId, n.id AS nodeId, f.objectId AS objectId,
               c.title AS canvasTitle, f.displayName AS displayName, f.mimeType AS mimeType
        FROM canvas_nodes n
        INNER JOIN workspace_objects c ON c.id = n.canvasId
        INNER JOIN workspace_objects source ON source.id = n.refObjectId
        INNER JOIN workspace_files f ON f.objectId = source.id
        WHERE n.type = 'IMAGE' AND c.type = 'CANVAS' AND c.lifecycle = 'ACTIVE'
          AND source.lifecycle = 'ACTIVE' AND source.type IN ('FILE', 'MEDIA')
          AND LOWER(f.mimeType) IN ('image/png', 'image/jpeg')
        ORDER BY n.updatedAtEpochMs DESC
        LIMIT 256
        """
    )
    fun observeImageSearchSources(): Flow<List<CanvasImageSearchSource>>

    @Query("DELETE FROM canvas_edges WHERE canvasId = :canvasId")
    suspend fun clearEdges(canvasId: String)
    @Query("DELETE FROM canvas_nodes WHERE canvasId = :canvasId")
    suspend fun clearNodes(canvasId: String)
    @Query("UPDATE canvas_nodes SET width = :width, height = :height WHERE id = :nodeId AND canvasId = :canvasId")
    suspend fun resizeNode(canvasId: String, nodeId: String, width: Float, height: Float)
    @Query("UPDATE canvas_nodes SET zIndex = :zIndex WHERE id = :nodeId AND canvasId = :canvasId")
    suspend fun layerNode(canvasId: String, nodeId: String, zIndex: Int)
    @Query("SELECT * FROM workspace_objects WHERE id = :canvasId LIMIT 1")
    fun observeWorkspaceObject(canvasId: String): Flow<WorkspaceObjectEntity?>

    @Query("SELECT * FROM canvas_documents WHERE objectId = :canvasId LIMIT 1")
    fun observeDocument(canvasId: String): Flow<CanvasDocumentEntity?>

    @Query("SELECT * FROM canvas_documents WHERE objectId = :canvasId LIMIT 1")
    suspend fun getDocument(canvasId: String): CanvasDocumentEntity?

    @Query("SELECT * FROM canvas_nodes WHERE canvasId = :canvasId ORDER BY zIndex ASC, createdAtEpochMs ASC, id ASC")
    fun observeNodes(canvasId: String): Flow<List<CanvasNodeEntity>>

    @Query("SELECT * FROM canvas_edges WHERE canvasId = :canvasId ORDER BY createdAtEpochMs ASC")
    fun observeEdges(canvasId: String): Flow<List<CanvasEdgeEntity>>

    @Query("SELECT * FROM canvas_nodes WHERE canvasId = :canvasId ORDER BY zIndex ASC, createdAtEpochMs ASC, id ASC")
    suspend fun getNodes(canvasId: String): List<CanvasNodeEntity>

    @Query("SELECT * FROM canvas_nodes WHERE canvasId=:canvasId AND id=:nodeId LIMIT 1")
    suspend fun getNode(canvasId: String, nodeId: String): CanvasNodeEntity?


    @Query("SELECT * FROM canvas_edges WHERE canvasId = :canvasId")
    suspend fun getEdges(canvasId: String): List<CanvasEdgeEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertEdge(entity: CanvasEdgeEntity)

    @Query("DELETE FROM canvas_edges WHERE canvasId = :canvasId AND (fromNodeId = :nodeId OR toNodeId = :nodeId)")
    suspend fun deleteNodeEdges(canvasId: String, nodeId: String)

    @Query("DELETE FROM canvas_edges WHERE canvasId = :canvasId AND id = :edgeId")
    suspend fun deleteEdge(canvasId: String, edgeId: String): Int

    @Query("UPDATE canvas_documents SET revision = revision + 1 WHERE objectId = :canvasId")
    suspend fun touchDocument(canvasId: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertDocument(entity: CanvasDocumentEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertNode(entity: CanvasNodeEntity)

    @Query("UPDATE canvas_nodes SET text = :text, updatedAtEpochMs = :updatedAt WHERE id = :nodeId AND canvasId = :canvasId")
    suspend fun updateNodeText(canvasId: String, nodeId: String, text: String, updatedAt: Long): Int

    @Query("UPDATE canvas_nodes SET x = :x, y = :y, updatedAtEpochMs = :updatedAt WHERE id = :nodeId AND canvasId = :canvasId")
    suspend fun updateNodePosition(canvasId: String, nodeId: String, x: Float, y: Float, updatedAt: Long): Int

    @Query("UPDATE canvas_nodes SET locked = :locked, updatedAtEpochMs = :updatedAt WHERE id = :nodeId AND canvasId = :canvasId")
    suspend fun updateNodeLock(canvasId: String, nodeId: String, locked: Boolean, updatedAt: Long): Int

    @Query("DELETE FROM canvas_nodes WHERE id = :nodeId AND canvasId = :canvasId")
    suspend fun deleteNode(canvasId: String, nodeId: String): Int

    @Query("UPDATE canvas_documents SET viewportX = :x, viewportY = :y, viewportScale = :scale, revision = revision + 1 WHERE objectId = :canvasId")
    suspend fun updateViewport(canvasId: String, x: Float, y: Float, scale: Float): Int

}

class NotebookCanvasRepository(
    private val database: AppDatabase,
    private val canvasDao: NotebookCanvasDao,
    private val notebookDao: NotebookDao,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val remoteInkActivation: com.halo.sdk.runtime.ink.InkActivationPolicy = com.halo.sdk.runtime.ink.InkActivationPolicy.QUALIFICATION_PENDING,
) {
    suspend fun drawingDraft(canvasId: String): CanvasDrawingDraft? = database.withTransaction {
        val size = notebookDao.canvasDraftLength(canvasId) ?: return@withTransaction null
        if (size !in 1..CanvasDrawingDraft.MAX_STORED_CHARS) return@withTransaction null
        // The row stays atomic. Read bounded slices so a full drawing fits Android's CursorWindow.
        val encoded = StringBuilder(size)
        val chunkSize = 128 * 1024
        for (start in 1..size step chunkSize) {
            encoded.append(notebookDao.canvasDraftSlice(canvasId, start, chunkSize) ?: return@withTransaction null)
        }
        CanvasDrawingDraft.decode(encoded.toString())
    }
    suspend fun saveDrawingDraft(canvasId: String, draft: CanvasDrawingDraft) = database.withTransaction {
        requireWritable(canvasId)
        notebookDao.upsertDraft(NoteDraftEntity(canvasId, "", now(), structureJson = draft.encode()))
    }
    /** A slow stroke must not evict an unrelated or independently updated recovery draft. */
    internal suspend fun keepDrawingIfCurrent(canvasId: String, expected: CanvasDrawingDraft?, next: CanvasDrawingDraft) =
        database.withTransaction {
            requireWritable(canvasId)
            val actual = drawingDraft(canvasId)
            if (actual == next) return@withTransaction true
            if (actual != expected || (actual != null && !actual.matchesSource(next.nodeId, next.kind,
                    next.original, next.fileVersion))) return@withTransaction false
            saveDrawingDraft(canvasId, next)
            true
        }

    /** Detach only the reviewed ink. Never silently rerender the current version of a different source. */
    internal suspend fun recoverDrawing(canvasId: String, expected: CanvasDrawingDraft, x: Float, y: Float) =
        recordBoardEdit(canvasId) {
            require(drawingDraft(canvasId) == expected)
            val pages = expected.markedSheets()
            require(pages.isNotEmpty())
            val first = pages.chunked(com.halo.app.ui.canvas.v13.InkSheets.MAX_SHEETS).mapIndexed { index, batch ->
                saveDrawingSheets(canvasId, null, null, x + index * 376f, y, batch).first
            }.first()
            check(clearDrawingDraft(canvasId, expected))
            first
        }

    suspend fun clearDrawingDraft(canvasId: String) = notebookDao.deleteLegacyDraft(canvasId)
    /** Clear the exact editor receipt and payload; identical ink from a newer edit is not consumed. */
    suspend fun clearDrawingDraft(canvasId: String, expected: CanvasDrawingDraft): Boolean = database.withTransaction {
        if (drawingDraft(canvasId) != expected) return@withTransaction false
        notebookDao.deleteLegacyDraft(canvasId) == 1
    }
    suspend fun snapshot(canvasId: String): Pair<List<CanvasNodeEntity>, List<CanvasEdgeEntity>> = database.withTransaction {
        canvasDao.getNodes(canvasId) to canvasDao.getEdges(canvasId)
    }
    suspend fun currentVersion(canvasId: String): String? = database.withTransaction {
        if (notebookDao.getWorkspaceObject(canvasId)?.lifecycle != "ACTIVE") return@withTransaction null
        canvasDao.getDocument(canvasId)?.revision?.let { "canvas:$it" }
    }
    /** Shared optimistic transaction for existing editor workflows creating source-linked results. */
    suspend fun <T> withExpectedVersion(canvasId: String, expectedVersion: String, guard: () -> Unit = {},
        action: suspend () -> T): T = database.withTransaction {
        requireWritable(canvasId)
        check(currentVersion(canvasId) == expectedVersion) { "Canvas changed. Review it again." }
        guard()
        action().also { guard() }
    }
    suspend fun sourceObjectVersion(objectId: String): String? {
        val objectRow = notebookDao.getWorkspaceObject(objectId)?.takeIf { it.lifecycle == "ACTIVE" } ?: return null
        val note = notebookDao.getNote(objectId)
        val file = database.workspaceFileDao().getFile(objectId)
        return "${objectRow.updatedAt}:${note?.revision}:${file?.sha256}:${file?.modifiedAt}"
    }
    suspend fun addReferences(canvasId: String, ids: List<String>) = database.withTransaction {
        require(ids.size <= 32)
        val existing = canvasDao.getNodes(canvasId).mapNotNull { it.refObjectId }.toSet()
        ids.distinct().filterNot { it in existing }.forEachIndexed { index, id -> addReference(canvasId, id, index * 280f, 0f) }
    }
    suspend fun tagNodes(canvasId: String, ids: Set<String>, label: String): Pair<String, CanvasUndoSnapshot> = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val selected = nodes.filter { it.id in ids }
        require(selected.size == ids.size && selected.isNotEmpty())
        val tag = addTagNode(canvasId, selected.minOf { it.x }, selected.minOf { it.y } - 115f, label)
        selected.forEach { connect(canvasId, it.id, tag, "tag") }
        tag to boardUndo(nodes, edges, canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))
    }
    suspend fun connectNodes(canvasId: String, ids: Set<String>, to: String, label: String): CanvasUndoSnapshot = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        require(ids.isNotEmpty())
        val fixed = lockedIds(nodes, edges)
        require(to !in fixed && ids.none { it in fixed })
        val relation = label.connectionLabel()
        ids.filter { it != to }.forEach { connect(canvasId, it, to, relation) }
        boardUndo(nodes, edges, canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))
    }

    suspend fun applyOrganization(proposal: CanvasOrganizationProposal): CanvasUndoSnapshot? = database.withTransaction {
        proposal.validate()
        val canvasId = proposal.canvasId
        requireWritable(canvasId)
        // Stable operation ids make a repeated approval/retry a no-op after process recreation.
        val receipt = "organization:${proposal.id}"
        val receiptMetadata = database.workspaceContextDao().provenanceMetadata(canvasId)
        val receipts = receiptMetadata?.let { runCatching { org.json.JSONObject(it).optJSONArray("organizationReceipts") }.getOrNull() }
        val receiptIds = receipts?.let { array -> (0 until array.length()).map(array::getString) }.orEmpty()
        if (proposal.id in receiptIds || database.workspaceContextDao().captureObject(canvasId, receipt) != null) return@withTransaction null
        val (beforeNodes, beforeEdges) = snapshot(canvasId)
        check(proposal.sourceEdgesFingerprint == null || proposal.sourceEdgesFingerprint == canvasEdgesFingerprint(
            beforeEdges.filter { it.fromNodeId in proposal.sourceFingerprints || it.toNodeId in proposal.sourceFingerprints })) { "Source connections changed. Create a new preview." }
        val domain = beforeNodes.associate { it.id to it.toCanvasNode() }
        val prohibited = lockedIds(beforeNodes, beforeEdges)
        require(proposal.groups.flatMap { it.memberIds }.none { it in prohibited }) { "Unlock these objects first." }
        check(proposal.sourceFingerprints.all { (id, fingerprint) -> domain[id]?.let(::canvasNodeFingerprint) == fingerprint }) { "Source cards changed. Create a new preview." }
        check(proposal.sourceObjectVersions.all { (id, revision) -> sourceObjectVersion(id) == revision }) { "Source items changed. Create a new preview." }
        val originX = proposal.sourceFingerprints.keys.mapNotNull(domain::get).minOf { it.x }
        val originY = proposal.sourceFingerprints.keys.mapNotNull(domain::get).minOf { it.y }
        val stamp = now()
        val regrouped = proposal.groups.flatMap { it.memberIds }.toSet()
        beforeEdges.filter { it.label == "group" && it.toNodeId in regrouped }.forEach { canvasDao.deleteEdge(canvasId, it.id) }
        val rowHeight = proposal.groups.maxOf { group -> group.memberIds.sumOf { domain.getValue(it).height.toDouble() + 28.0 }.toFloat() + 100f }
        proposal.groups.forEachIndexed { index, group ->
            val groupId = "${proposal.id}:group:$index"
            val x = originX + index % 3 * 560f
            val y = originY + index / 3 * (rowHeight + 40f)
            val height = (group.memberIds.sumOf { domain.getValue(it).height.toDouble() + 28.0 }.toFloat() + 80f).coerceAtLeast(340f)
            canvasDao.insertNode(CanvasNodeEntity(groupId, canvasId, "GROUP", null, group.title, x, y,
                520f, height, -1, stamp, stamp))
            var memberY = y + 64f
            group.memberIds.forEach { memberId ->
                val member = domain.getValue(memberId)
                check(canvasDao.updateNodePosition(canvasId, memberId, x + 28f, memberY, stamp) == 1)
                memberY += member.height + 28f
                canvasDao.insertEdge(CanvasEdgeEntity("${proposal.id}:member:$memberId", canvasId, groupId, memberId, "group", stamp))
            }
        }
        // The receipt is durable even when users opt out of the linked checklist note.
        val priorProvenance = database.workspaceContextDao().provenanceFor(canvasId)
        val metadata = receiptMetadata?.let { runCatching { org.json.JSONObject(it) }.getOrNull() } ?: org.json.JSONObject()
        metadata.put("organizationReceipts", org.json.JSONArray((receiptIds + proposal.id).takeLast(128)))
        database.workspaceContextDao().provenance(com.halo.app.data.ObjectProvenance(canvasId,
            priorProvenance?.sourceId ?: canvasId, priorProvenance?.revision ?: receipt, metadata.toString()))
        if (proposal.createLinkedNote) {
            val noteId = "${proposal.id}:project-note"
            val body = buildString {
                proposal.groups.forEach { group ->
                    append("## ").append(group.title).append('\n')
                    group.memberIds.forEach { id ->
                        val node = domain.getValue(id)
                        append("- ").append(when (node.type) {
                            CanvasNodeType.SKETCH -> "[Sketch]"
                            CanvasNodeType.INK_SELECTION -> "[Saved ink selection]"
                            CanvasNodeType.SHAPE -> CanvasVisualShape.decode(node.text)?.label ?: "Shape"
                            else -> CanvasFileMarkupCodec.displayTitle(node.text).take(300)
                        }).append('\n')
                        append("  Source: ").append(node.refObjectId ?: "canvas:$canvasId#${node.id}").append('\n')
                    }
                }
                if (proposal.nextSteps.isNotEmpty()) { append("\n## Approved next steps\n"); proposal.nextSteps.forEach { append("- [ ] ").append(it).append('\n') } }
            }
            notebookDao.insertNoteObject(WorkspaceObjectEntity(noteId, "NOTE", notebookDao.getWorkspaceObject(canvasId)!!.title,
                stamp, stamp, WorkspaceObjectSource.USER_CREATED.name, "ACTIVE", true, "READY", "note:$noteId"), NoteEntity(noteId, body, 1))
            database.workspaceContextDao().provenance(com.halo.app.data.ObjectProvenance(noteId, canvasId, receipt, "Approved project checklist"))
            addReference(canvasId, noteId, originX, originY - 220f)
        }
        touch(canvasId)
        boardUndo(beforeNodes, beforeEdges, canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))
    }

    internal suspend fun <T> recordBoardEdit(canvasId: String, edit: suspend () -> T): Pair<T, CanvasUndoSnapshot?> =
        database.withTransaction {
            requireWritable(canvasId)
            val (before, links) = snapshot(canvasId)
            val result = edit()
            val (after, updated) = snapshot(canvasId)
            result to if (before == after && links == updated) null else boardUndo(before, links, after, updated)
        }

    suspend fun undo(canvasId: String, snapshot: CanvasUndoSnapshot) {
        exchangeBoard(canvasId, snapshot)
    }

    /** Restore and construct the inverse under the same lock. No other edit can enter the redo record. */
    internal suspend fun exchangeBoard(canvasId: String, expected: CanvasUndoSnapshot): CanvasUndoSnapshot =
        database.withTransaction {
            requireWritable(canvasId)
            val (current, links) = snapshot(canvasId)
            check(boardFingerprint(current, links) == expected.afterFingerprint) { "Canvas changed. Undo would overwrite newer edits." }
            require(expected.nodes.all { it.canvasId == canvasId } && expected.edges.all { it.canvasId == canvasId })
            canvasDao.clearEdges(canvasId)
            canvasDao.clearNodes(canvasId)
            expected.nodes.forEach { canvasDao.insertNode(it) }
            expected.edges.forEach { canvasDao.insertEdge(it) }
            touch(canvasId)
            boardUndo(current, links, expected.nodes, expected.edges)
        }

    /** A drag never recreates a deleted card or restores an old text or attachment over new content. */
    internal suspend fun reverseMove(
        canvasId: String, move: CanvasMoveUndo, preceding: CanvasUndoSnapshot? = null,
    ): CanvasUndoSnapshot? = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val positions = nodes.filter { it.id in move.destination }.associate { it.id to it.toCanvasNode().bounds() }
        check(positions == move.destination && lockedIds(nodes, edges).none { it in positions }) { "Canvas changed" }
        if (move.bindings != null) {
            check(moveOrigins(canvasId, positions.keys).mapValues { it.value.binding } == move.bindings) { "Canvas changed" }
        }
        check(moveNodes(canvasId, move.origin.mapValues { (_, box) -> box.x to box.y }))
        rebindHistory(canvasId, preceding)
    }

    private suspend fun rebindHistory(canvasId: String, preceding: CanvasUndoSnapshot?): CanvasUndoSnapshot? {
        if (preceding?.contentFingerprint == null) return null
        val (nodes, edges) = snapshot(canvasId)
        return if (historyContents(nodes, edges) == preceding.contentFingerprint)
            preceding.copy(afterFingerprint = boardFingerprint(nodes, edges)) else null
    }

    internal suspend fun reverseCardText(
        canvasId: String, edit: CanvasCardText, preceding: CanvasUndoSnapshot?,
    ): CanvasUndoSnapshot? = database.withTransaction {
        requireWritable(canvasId)
        val current = canvasDao.getNode(canvasId, edit.id)?.toCanvasNode()
        check(edit.accepts(current) && current?.text == edit.after) { "Canvas changed" }
        check(updateText(canvasId, edit.id, edit.before, edit.after)) { "Canvas changed" }
        rebindHistory(canvasId, preceding)
    }

    /** Locks on a surrounding frame/group count too. Validate in the writer's transaction. */
    internal suspend fun keepReviewedRewrite(
        canvasId: String, id: String, original: String, text: String,
    ): CanvasUndoSnapshot {
        require(original.length in 1..12_000 && text.isNotBlank() && text.length <= 40_000 && original != text)
        val (_, undo) = recordBoardEdit(canvasId) {
            val (nodes, edges) = snapshot(canvasId)
            val card = nodes.singleOrNull { it.id == id }
            check(card != null && card.type == CanvasNodeType.TEXT.name && card.refObjectId == null &&
                card.text == original && id !in lockedIds(nodes, edges)) { "Canvas changed" }
            check(updateText(canvasId, id, text, original)) { "Canvas changed" }
        }
        return checkNotNull(undo)
    }

    /** A cancelled UI save can already have committed. An identical value is a successful readback. */
    internal suspend fun saveCardText(canvasId: String, edit: CanvasCardText): CanvasCardConflict? =
        database.withTransaction {
            requireWritable(canvasId)
            val actual = canvasDao.getNode(canvasId, edit.id)?.toCanvasNode()
            when {
                !edit.accepts(actual) -> CanvasCardConflict(edit, actual)
                actual?.text == edit.after -> null
                actual?.text != edit.before -> CanvasCardConflict(edit, actual)
                else -> {
                    check(updateText(canvasId, edit.id, edit.after, edit.before)) { "Canvas changed" }
                    null
                }
            }
        }

    internal suspend fun resolveCardText(
        canvasId: String, conflict: CanvasCardConflict, decision: CanvasCardDecision, insertion: Pair<Float, Float>,
    ): Pair<String?, CanvasUndoSnapshot?> = recordBoardEdit(canvasId) {
        val edit = conflict.edit
        val original = canvasDao.getNode(canvasId, edit.id)?.toCanvasNode()
        check(original == conflict.stored) { "Canvas changed" }
        when (decision) {
            CanvasCardDecision.STORED -> original?.id
            CanvasCardDecision.SEPARATE -> {
                require(edit.after.isNotBlank())
                addTextNode(canvasId, insertion.first, insertion.second, edit.after)
            }
            CanvasCardDecision.LOCAL -> {
                check(edit.accepts(original) && updateText(canvasId, edit.id, edit.after, requireNotNull(original).text))
                edit.id
            }
        }
    }

    internal suspend fun applyGeometry(canvasId: String, plan: CanvasGeometry): CanvasUndoSnapshot = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val current = canvasGeometry(nodes.map(CanvasNodeEntity::toCanvasNode),
            edges.map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) }, plan.root, plan.bounds, plan.anchors)
        check(current == plan) { "Canvas changed" }
        val stamp = now()
        for ((id, box) in plan.targets) {
            val previous = plan.before.getValue(id)
            if (previous.bounds() == box) continue
            if (previous.width != box.width || previous.height != box.height) {
                canvasDao.resizeNode(canvasId, id, box.width, box.height)
            }
            check(canvasDao.updateNodePosition(canvasId, id, box.x, box.y, stamp) == 1)
        }
        touch(canvasId)
        boardUndo(nodes, edges, canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))
    }

    internal suspend fun applyTidyLayout(canvasId: String, plan: CanvasTidyPlan): CanvasUndoSnapshot = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val current = canvasTidyPlan(nodes.map(CanvasNodeEntity::toCanvasNode),
            edges.map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) }, plan.selection, plan.layout, plan.gap)
        check(current == plan && current.movedIds.isNotEmpty()) { "Canvas changed" }
        val stamp = now()
        current.movedIds.forEach { id ->
            val target = current.targets.getValue(id)
            check(canvasDao.updateNodePosition(canvasId, id, target.x, target.y, stamp) == 1)
        }
        touch(canvasId)
        boardUndo(nodes, edges, canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))
    }

    internal suspend fun applyLayerOrder(canvasId: String, plan: CanvasLayerPlan): CanvasUndoSnapshot =
        database.withTransaction {
            requireWritable(canvasId)
            val (nodes, edges) = snapshot(canvasId)
            val live = nodes.map(CanvasNodeEntity::toCanvasNode)
            val links = edges.map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) }
            check(plan.current(live, links)) { "Canvas changed" }
            val targets = checkNotNull(plan.targets())
            val locked = canvasLockedIds(live, links)
            require(plan.changed && targets.isNotEmpty() && targets.keys.none { it in locked })
            for ((id, z) in targets) canvasDao.layerNode(canvasId, id, z)
            val saved = canvasDao.getNodes(canvasId)
            val band = saved.filter { it.toCanvasNode().type.isCanvasContainer() == plan.containers }
            check(band.map { it.id } == plan.after.map { it.id }) { "Canvas changed" }
            touch(canvasId)
            boardUndo(nodes, edges, saved, edges)
        }

    suspend fun manualEdit(canvasId: String, ids: Set<String>, action: String, expectedCards: List<CanvasNode>? = null): CanvasUndoSnapshot = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        require(ids.isNotEmpty() && ids.all { id -> nodes.any { it.id == id } })
        val selected = nodes.filter { it.id in ids }
        if (expectedCards != null) check(selected.map(CanvasNodeEntity::toCanvasNode).toSet() == expectedCards.toSet()) { "Canvas changed" }
        if (action != "Lock" && action != "Unlock") {
            val prohibited = lockedIds(nodes, edges)
            require(ids.none { it in prohibited }) { "Unlock these objects first." }
        }
        when (action) {
            "Lock", "Unlock" -> {
                val stamp = now()
                selected.forEach { check(canvasDao.updateNodeLock(canvasId, it.id, action == "Lock", stamp) == 1) }
            }
            "Group selection" -> {
                require(selected.size >= 2 && selected.none { it.type == CanvasNodeType.COMMENT.name })
                val stamp = now()
                val groupId = newId()
                val x = selected.minOf { it.x } - 22f
                val y = selected.minOf { it.y } - 58f
                val width = selected.maxOf { it.x + it.width } - x + 22f
                val height = selected.maxOf { it.y + it.height } - y + 22f
                canvasDao.insertNode(CanvasNodeEntity(groupId, canvasId, CanvasNodeType.GROUP.name, null,
                    "", x, y, width, height, -1, stamp, stamp))
                edges.filter { it.label == "group" && it.toNodeId in ids }.forEach { canvasDao.deleteEdge(canvasId, it.id) }
                selected.forEach { canvasDao.insertEdge(CanvasEdgeEntity(newId(), canvasId, groupId, it.id, "group", stamp)) }
            }
            "Clear" -> selected.forEach { canvasDao.deleteNodeEdges(canvasId, it.id); canvasDao.deleteNode(canvasId, it.id) }
            "Ungroup" -> selected.filter { it.type == "GROUP" }.forEach { canvasDao.deleteNodeEdges(canvasId, it.id); canvasDao.deleteNode(canvasId, it.id) }
            "Arrange" -> selected.forEachIndexed { index, node -> canvasDao.updateNodePosition(canvasId, node.id,
                selected.minOf { it.x } + index % 3 * 280f, selected.minOf { it.y } + index / 3 * 320f, now()) }
            "Align left", "Align center", "Align right", "Align top", "Align middle", "Align bottom" -> {
                val left = selected.minOf { it.x }
                val right = selected.maxOf { it.x + it.width }
                val top = selected.minOf { it.y }
                val bottom = selected.maxOf { it.y + it.height }
                val stamp = now()
                selected.forEach { node ->
                    val x = when (action) {
                        "Align left" -> left
                        "Align center" -> (left + right - node.width) / 2f
                        "Align right" -> right - node.width
                        else -> node.x
                    }
                    val y = when (action) {
                        "Align top" -> top
                        "Align middle" -> (top + bottom - node.height) / 2f
                        "Align bottom" -> bottom - node.height
                        else -> node.y
                    }
                    canvasDao.updateNodePosition(canvasId, node.id, x, y, stamp)
                }
            }
            "Distribute horizontally", "Distribute vertically" -> {
                val horizontal = action == "Distribute horizontally"
                val ordered = selected.sortedBy { if (horizontal) it.x else it.y }
                require(ordered.size >= 3)
                val start = if (horizontal) ordered.first().x else ordered.first().y
                val end = if (horizontal) ordered.last().x else ordered.last().y
                val step = (end - start) / (ordered.size - 1)
                val stamp = now()
                ordered.forEachIndexed { index, node ->
                    val offset = start + index * step
                    canvasDao.updateNodePosition(canvasId, node.id, if (horizontal) offset else node.x,
                        if (horizontal) node.y else offset, stamp)
                }
            }
            "Bring forward" -> selected.forEachIndexed { index, node -> canvasDao.layerNode(canvasId, node.id, (nodes.maxOfOrNull { it.zIndex } ?: 0) + index + 1) }
            else -> error("Unknown local operation")
        }
        touch(canvasId)
        boardUndo(nodes, edges, canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))
    }
    fun observe(canvasId: String): Flow<NotebookCanvas?> = combine(
        canvasDao.observeDocument(canvasId),
        canvasDao.observeNodes(canvasId),
        canvasDao.observeEdges(canvasId),
        canvasDao.observeWorkspaceObject(canvasId),
    ) { document, nodes, edges, workspace ->
        document ?: return@combine null
        workspace ?: return@combine null
        if (workspace.lifecycle != WorkspaceObjectLifecycle.ACTIVE.name) return@combine null
        NotebookCanvas(
            id = canvasId,
            title = workspace.title,
            viewportX = document.viewportX,
            viewportY = document.viewportY,
            viewportScale = document.viewportScale,
            nodes = nodes.map(CanvasNodeEntity::toCanvasNode),
            edges = edges.map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) },
        )
    }

    fun observeImageSearchSources(): Flow<List<CanvasImageSearchSource>> = canvasDao.observeImageSearchSources()

    suspend fun create(title: String = "Untitled canvas", inInbox: Boolean = true): String {
        val id = newId()
        val timestamp = now()
        database.withTransaction {
            notebookDao.insertObject(WorkspaceObjectEntity(
                id = id, type = WorkspaceObjectType.CANVAS.name,
                title = title, createdAt = timestamp, updatedAt = timestamp,
                source = WorkspaceObjectSource.USER_CREATED.name,
                lifecycle = WorkspaceObjectLifecycle.ACTIVE.name,
                inInbox = inInbox, indexingState = "READY", contentRef = "canvas:$id",
            ))
            canvasDao.insertDocument(CanvasDocumentEntity(id, 0f, 0f, 1f, 1))
        }
        return id
    }

    internal suspend fun createRoomPlan(title: String, plan: CanvasRoomPlan, guard: () -> Unit = {}): CanvasRoomReceipt =
        database.withTransaction {
            guard()
            require(title.isNotBlank() && title.length <= 160 && plan.schedule.size in 1..8)
            val encoded = plan.shape.encode()
            require(CanvasVisualShape.decode(encoded) == plan.shape)
            val board = create(title.trim())
            addNode(board, CanvasNodeType.FRAME, null, title.take(80), 0f, 0f, 704f to 532f)
            val id = addNode(board, CanvasNodeType.SHAPE, null, encoded, 14f, 56f, 448f to 448f)
            addNode(board, CanvasNodeType.TEXT, null, plan.schedule.first() + "\n\n" + plan.summary,
                480f, 56f, 206f to 448f)
            plan.schedule.drop(1).chunked(3).forEachIndexed { index, columns ->
                val x = 736f * (index + 1)
                addNode(board, CanvasNodeType.FRAME, null, "${title.take(72)} · ${index + 2}", x, 0f, 704f to 532f)
                columns.forEachIndexed { n, text ->
                    addNode(board, CanvasNodeType.TEXT, null, text, x + 16f + 228f * n, 56f, 210f to 448f)
                }
            }
            val version = checkNotNull(currentVersion(board))
            guard()
            CanvasRoomReceipt(board, id, version)
        }

    internal data class ArtworkPlacement(val canvasId: String, val canvasVersion: String, val nodeId: String)

    /** The board and the exact saved artwork must still be active together. Creating a destination
     * is part of this transaction, so a failed placement never leaves an empty board behind. */
    internal suspend fun placeArtwork(
        sourceId: String, version: String, image: Boolean, canvasId: String?, canvasVersion: String?,
        title: String?, requestId: String?, guard: () -> Unit = {}, protect: (String) -> Unit = {},
    ): ArtworkPlacement = database.withTransaction {
        guard()
        val file = requireNotNull(database.workspaceFileDao().getFile(sourceId))
        require(file.isReadable() && file.contentVersion() == version && file.sha256 == version)
        require(notebookDao.getWorkspaceObject(sourceId)?.lifecycle == WorkspaceLifecycle.ACTIVE.name)
        val newBoard = canvasId == null
        val destination = if (canvasId == null) {
            require(canvasVersion == null && title != null && title.isNotBlank() && title.length <= 120 &&
                title.none(Char::isISOControl))
            require(!requestId.isNullOrEmpty() && UUID.fromString(requestId).toString() == requestId)
            require(database.workspaceContextDao().handoffResults("%\"artworkPlacement\":\"$requestId\"%").isEmpty())
            create(title.trim())
        } else {
            require(title == null && requestId == null && canvasVersion != null)
            check(currentVersion(canvasId) == canvasVersion) { "Canvas changed" }
            canvasId
        }
        requireWritable(destination)
        val cards = canvasDao.getNodes(destination)
        val right = cards.maxOfOrNull { it.x + it.width }?.plus(24f) ?: 0f
        val bottom = cards.maxOfOrNull { it.y + it.height }?.plus(24f) ?: 0f
        val x = if (right <= 99760f) right else 0f
        val y = if (right <= 99760f) cards.minOfOrNull { it.y } ?: 0f else bottom
        require(x in -100000f..99760f && y in -100000f..99720f)
        val node = addReference(destination, sourceId, x, y, image, canvasVersion)
        if (newBoard) {
            protect(destination)
            val data = org.json.JSONObject().put("operation", "studio-board-v1")
                .put("artworkPlacement", requestId).put("nodeId", node)
            database.workspaceContextDao().provenance(com.halo.app.data.ObjectProvenance(destination, sourceId, version, data.toString()))
        }
        guard()
        ArtworkPlacement(destination, checkNotNull(currentVersion(destination)), node)
    }

    /** A linked source and an independent excerpt are a single operation, including optional board creation. */
    internal suspend fun placeNotePassage(
        documents: NotebookDocumentRepository, passage: NotePassage, canvasId: String?, canvasVersion: String?,
        title: String?, guard: () -> Unit = {},
    ): CanvasPassageReceipt = database.withTransaction {
        guard()
        val document = requireNotNull(documents.load(passage.noteId))
        check(document.isWritable && document.revision == passage.revision &&
            document.blocks.any { it == passage.block } && notebookDao.getDraft(passage.noteId) == null) { "Source changed" }
        val destination = if (canvasId == null) {
            require(canvasVersion == null && title != null && title.isNotBlank() && title.length <= 80)
            create(title.trim())
        } else {
            require(title == null && canvasVersion != null)
            check(currentVersion(canvasId) == canvasVersion) { "Canvas changed" }
            canvasId
        }
        requireWritable(destination)
        val cards = canvasDao.getNodes(destination)
        val x = cards.maxOfOrNull { it.x + it.width + 32f } ?: 0f
        val y = cards.minOfOrNull { it.y } ?: 0f
        require(x in -100000f..99400f && y in -100000f..100000f)
        val source = cards.firstOrNull { it.type == CanvasNodeType.NOTE.name && it.refObjectId == passage.noteId }?.id
            ?: addNode(destination, CanvasNodeType.NOTE, passage.noteId, document.title.take(120), x, y)
        val left = if (cards.any { it.id == source }) x else x + 268f
        val text = addNode(destination, CanvasNodeType.TEXT, null, passage.text, left, y, 300f to 210f)
        connect(destination, source, text, "excerpt · ${passage.range.start}–${passage.range.end}")
        guard()
        CanvasPassageReceipt(destination, checkNotNull(currentVersion(destination)), text, source)
    }

    suspend fun rename(canvasId: String, title: String): Boolean = database.withTransaction {
        requireWritable(canvasId)
        require(title.trim().isNotEmpty())
        val changed = notebookDao.updateTitle(canvasId, title.trim().take(160), now()) == 1
        if (changed) canvasDao.touchDocument(canvasId)
        changed
    }

    private suspend fun requireWritable(canvasId: String) {
        require(notebookDao.getWorkspaceObject(canvasId)?.lifecycle == WorkspaceObjectLifecycle.ACTIVE.name)
    }

    private suspend fun touch(canvasId: String) {
        val item = notebookDao.getWorkspaceObject(canvasId) ?: return
        notebookDao.updateTitle(canvasId, item.title, now())
        canvasDao.touchDocument(canvasId)
    }

    suspend fun addTextNode(canvasId: String, x: Float, y: Float, text: String = ""): String =
        addNode(canvasId, CanvasNodeType.TEXT, null, text, x, y)

    suspend fun addStickyNode(canvasId: String, x: Float, y: Float): String =
        addNode(canvasId, CanvasNodeType.STICKY, null, "", x, y)

    suspend fun addVisualShape(canvasId: String, x: Float, y: Float, shape: CanvasVisualShape): String =
        addNode(canvasId, CanvasNodeType.SHAPE, null, shape.encode(), x, y, 188f to 132f)

    internal suspend fun saveVector(
        canvasId: String, request: CanvasVectorSource, shape: CanvasVisualShape,
        insertion: Pair<Float, Float>, guard: () -> Unit = {},
    ): Pair<CanvasNode, CanvasUndoSnapshot> = database.withTransaction {
        guard()
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val byId = nodes.associateBy { it.id }
        val fixed = lockedIds(nodes, edges)
        check(request.cards.all { it.id !in fixed && byId[it.id]?.toCanvasNode() == it }) { "Canvas changed" }
        val vector = requireNotNull(shape.vector)
        val original = if (request.editing) CanvasVectorSource.edit(request.cards.single())
            else CanvasVectorSource.derive(vector.kind, request.cards)
        require(original == request && vector.kind == request.vector.kind)
        require(vector.parts == request.vector.parts)
        if (vector.kind != CanvasVectorKind.TRACE) require(vector.paths == request.vector.paths)
        val box = request.box
        require(vector.drawable(box.width, box.height))
        val encoded = shape.encode()
        require(CanvasVisualShape.decode(encoded) == shape)
        val id = if (request.editing) {
            val target = request.cards.single()
            check(encoded != target.text && updateText(canvasId, target.id, encoded, target.text)) { "Canvas changed" }
            target.id
        } else {
            val (x, y) = if (request.cards.isEmpty()) insertion else box.x to box.y
            addNode(canvasId, CanvasNodeType.SHAPE, null, encoded, x, y, box.width to box.height)
        }
        guard()
        val current = canvasDao.getNodes(canvasId)
        current.single { it.id == id }.toCanvasNode() to
            boardUndo(nodes, edges, current, canvasDao.getEdges(canvasId))
    }

    suspend fun addFrame(canvasId: String, x: Float, y: Float, title: String, preset: CanvasFramePreset): String =
        addNode(canvasId, CanvasNodeType.FRAME, null, title.take(80), x, y, preset.width to preset.height)

    /** Group is a persistent spatial zone. Moving it moves cards currently inside its bounds. */
    suspend fun addGroupNode(canvasId: String, x: Float, y: Float, title: String): String =
        addNode(canvasId, CanvasNodeType.GROUP, null, title.trim().ifBlank { "Group" }.take(80), x, y)

    suspend fun addReviewPin(canvasId: String, x: Float, y: Float, pin: CanvasReviewPin): String {
        require(pin.valid())
        return addNode(canvasId, CanvasNodeType.COMMENT, null, pin.encode(), x, y, 48f to 48f)
    }

    suspend fun updateReviewPin(canvasId: String, nodeId: String, current: String, pin: CanvasReviewPin): Boolean =
        database.withTransaction {
            requireWritable(canvasId)
            require(pin.valid())
            val node = requireNotNull(canvasDao.getNode(canvasId, nodeId))
            require(node.type == CanvasNodeType.COMMENT.name && node.text == current) { "The comment changed. Open it again." }
            val updated = canvasDao.updateNodeText(canvasId, nodeId, pin.encode(), now()) == 1
            if (updated) touch(canvasId)
            updated
        }

    /** A reusable-looking, editable label card; the tagged card links to it with edge label 'tag'. */
    suspend fun addTagNode(canvasId: String, x: Float, y: Float, title: String): String {
        val value = title.trim().trimStart('#').trim()
        require(value.isNotEmpty())
        return addNode(canvasId, CanvasNodeType.TAG, null, value.take(50), x, y)
    }

    /** Sketch strokes are versioned text in the existing node row; no schema migration. */
    suspend fun addSketchNode(canvasId: String, x: Float, y: Float, strokes: String): String {
        require(CanvasSketchCodec.decode(strokes).isNotEmpty())
        return addNode(canvasId, CanvasNodeType.SKETCH, null, strokes, x, y)
    }

    /** Append ordinary sketch cards in a single board edit and preserve the existing board undo. */
    internal suspend fun saveDrawingSheets(canvasId: String, anchor: String?, original: String?, x: Float, y: Float,
        sheets: List<String>): Pair<String, CanvasUndoSnapshot> = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val label = com.halo.app.ui.canvas.v13.InkSheets.CONTINUES_LABEL
        val maxSheets = com.halo.app.ui.canvas.v13.InkSheets.MAX_SHEETS
        require(sheets.size in 1..maxSheets)
        val existing = anchor?.let { id ->
            requireNotNull(nodes.firstOrNull { it.id == id && it.type == CanvasNodeType.SKETCH.name }).also {
                check(it.text == original && it.id !in lockedIds(nodes, edges)) { "Sketch changed" }
                if (sheets.size > 1) check(edges.none { edge -> edge.label == label && edge.fromNodeId == id })
            }
        }
        val chain = mutableSetOf<String>()
        var previousId = existing?.id
        while (previousId != null) {
            val currentId = previousId
            check(chain.add(currentId))
            previousId = edges.firstOrNull { it.label == label && it.toNodeId == currentId }?.fromNodeId
        }
        require(chain.size + sheets.size - (if (existing == null) 0 else 1) <= maxSheets)
        val first = if (existing == null) addSketchNode(canvasId, x, y, sheets.first()) else {
            check(updateText(canvasId, existing.id, sheets.first(), original))
            existing.id
        }
        if (sheets.size == 1) return@withTransaction first to
            boardUndo(nodes, edges, canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))
        var last = first
        val added = sheets.drop(1).mapIndexed { index, ink ->
            val next = addSketchNode(canvasId, existing?.x ?: x,
                (existing?.y ?: y) + (existing?.height ?: 280f) + 32f + index * 312f, ink)
            connect(canvasId, last, next, label)
            last = next
            next
        }
        val existingGroup = edges.firstOrNull { it.label == "group" && it.toNodeId == first }?.let { membership ->
            nodes.firstOrNull { it.id == membership.fromNodeId && it.type == CanvasNodeType.GROUP.name }
        }
        if (existingGroup == null) manualEdit(canvasId, (listOf(first) + added).toSet(), "Group selection")
        else {
            added.forEach { connect(canvasId, existingGroup.id, it, "group") }
            val members = canvasDao.getNodes(canvasId).filter { it.id in added }
            val width = maxOf(existingGroup.width, members.maxOf { it.x + it.width } - existingGroup.x + 22f)
            val height = maxOf(existingGroup.height, members.maxOf { it.y + it.height } - existingGroup.y + 22f)
            canvasDao.resizeNode(canvasId, existingGroup.id, width, height)
            touch(canvasId)
        }
        first to boardUndo(nodes, edges, canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))
    }

    /** Persist only the explicit selection reference; source strokes remain in their original card. */
    suspend fun addInkSelection(canvasId: String, context: com.halo.sdk.runtime.ink.InkSelectionContext): String = database.withTransaction {
        requireWritable(canvasId)
        require(context.workspaceObjectId == canvasId) { "Only selections from saved Canvas sketches can be bookmarked yet." }
        require(context.workspaceObjectId.length <= com.halo.sdk.runtime.ink.InkSelectionContext.MAX_REFERENCE_LENGTH)
        val nodes = canvasDao.getNodes(canvasId)
        val source = nodes.firstOrNull { it.id == context.pageId && it.type == CanvasNodeType.SKETCH.name }
        requireNotNull(source) { "Selection source is no longer on this Canvas." }
        require(InkSelectionBookmarkCodec.resolve(context, canvasId, CanvasNodeType.SKETCH, source.id,
            source.refObjectId, source.text) != null) {
            "Source changed. Select the region again."
        }
        val id = insertInkSelectionBookmark(canvasId, source, context, nodes)
        touch(canvasId)
        id
    }

    private suspend fun insertInkSelectionBookmark(
        canvasId: String,
        source: CanvasNodeEntity,
        context: com.halo.sdk.runtime.ink.InkSelectionContext,
        currentNodes: List<CanvasNodeEntity>,
    ): String {
        val id = newId()
        val stamp = now()
        val payload = InkSelectionBookmarkCodec.encode(context)
        val layer = (currentNodes.maxOfOrNull { it.zIndex } ?: -1) + 1
        canvasDao.insertNode(CanvasNodeEntity(id, canvasId, CanvasNodeType.INK_SELECTION.name, null, payload,
            source.x + source.width + 32f, source.y, 220f, 150f, layer, stamp, stamp))
        canvasDao.insertEdge(CanvasEdgeEntity(newId(), canvasId, source.id, id, "selection", stamp))
        return id
    }

    /** Capture the board and source owners before decoding. A placement never consumes the source. */
    internal suspend fun imagePlacement(canvasId: String, cards: Map<String, String>): CanvasImagePlacement = database.withTransaction {
        requireWritable(canvasId)
        require(cards.size in 1..6)
        val nodes = canvasDao.getNodes(canvasId).associateBy { it.id }
        check(cards.all { (id, source) -> nodes[id]?.refObjectId == source }) { "Canvas changed" }
        CanvasImagePlacement(canvasId, checkNotNull(currentVersion(canvasId)), cards.toMap(),
            cards.values.distinct().associateWith { checkNotNull(sourceObjectVersion(it)) { "Source changed" } })
    }

    /** Undo removes the placement and links together. The exported Notebook item remains independently owned. */
    internal suspend fun placeImage(target: CanvasImagePlacement, noteId: String, label: String, x: Float, y: Float):
        Pair<String, CanvasUndoSnapshot> = withExpectedVersion(target.boardId, target.boardVersion) {
        val board = target.boardId
        check(imagePlacement(board, target.sources) == target) { "Source changed" }
        require(noteId !in target.sources.values && database.workspaceAssetDao().hasImageAttachment(noteId))
        val (nodes, edges) = snapshot(board)
        val id = addReference(board, noteId, x, y, image = true)
        target.sources.keys.forEach { connect(board, it, id, label) }
        id to boardUndo(nodes, edges, canvasDao.getNodes(board), canvasDao.getEdges(board))
    }

    suspend fun addReference(canvasId: String, objectId: String, x: Float, y: Float, image: Boolean = false, expectedCanvasVersion: String? = null): String = database.withTransaction {
        if (expectedCanvasVersion != null) check(canvasDao.getDocument(canvasId)?.revision?.let { "canvas:$it" } == expectedCanvasVersion) { "Canvas changed" }
        require(objectId != canvasId)
        val item = requireNotNull(notebookDao.getWorkspaceObject(objectId))
        require(item.lifecycle == WorkspaceObjectLifecycle.ACTIVE.name)
        val type = when (item.type) {
            WorkspaceObjectType.NOTE.name -> CanvasNodeType.NOTE
            WorkspaceObjectType.MEDIA.name -> CanvasNodeType.IMAGE
            else -> CanvasNodeType.FILE
        }
        val imageSource = image || if (item.type == WorkspaceObjectType.NOTE.name)
            database.workspaceAssetDao().hasImageAttachment(objectId)
        else notebookDao.getAssetsForObject(objectId).any { it.type == "IMAGE" }
        addNode(canvasId, if (imageSource) CanvasNodeType.IMAGE else type, objectId, item.title, x, y)
    }

    /** A linked FRAME contains only the Studio workspace identity, never artwork or layer state. */
    internal suspend fun linkPoster(canvasId: String, projectId: String, title: String): String = database.withTransaction {
        val nodes = canvasDao.getNodes(canvasId)
        nodes.firstOrNull { it.type == CanvasNodeType.FRAME.name && it.refObjectId == projectId }?.id
            ?: addNode(canvasId, CanvasNodeType.FRAME, projectId, title.take(80),
                nodes.maxOfOrNull { it.x + it.width + 24f } ?: 0f, 0f, 270f to 360f)
    }

    internal suspend fun requirePosterFrame(canvasId: String, nodeId: String, projectId: String) {
        val node = requireNotNull(canvasDao.getNode(canvasId, nodeId))
        require(node.type == CanvasNodeType.FRAME.name && node.refObjectId == projectId)
    }

    private suspend fun addNode(canvasId: String, type: CanvasNodeType, reference: String?, text: String, x: Float, y: Float,
        dimensions: Pair<Float, Float>? = null): String = database.withTransaction {
        val item = requireNotNull(notebookDao.getWorkspaceObject(canvasId))
        require(item.lifecycle == WorkspaceObjectLifecycle.ACTIVE.name)
        require(x.isFinite() && y.isFinite())
        val id = newId()
        val timestamp = now()
        val layer = (canvasDao.getNodes(canvasId).maxOfOrNull { it.zIndex } ?: -1) + 1
        canvasDao.insertNode(CanvasNodeEntity(id, canvasId, type.name, reference, text, x, y,
            dimensions?.first ?: if (type == CanvasNodeType.GROUP) 460f else if (type == CanvasNodeType.TAG) 168f else 240f,
            dimensions?.second ?: when (type) {
                CanvasNodeType.GROUP -> 340f
                CanvasNodeType.TAG -> 96f
                CanvasNodeType.IMAGE, CanvasNodeType.SKETCH, CanvasNodeType.FILE -> 280f
                else -> 150f
            }, layer, timestamp, timestamp))
        touch(canvasId)
        id
    }

    internal suspend fun duplicatePage(canvasId: String, plan: CanvasPageCopy, title: String): CanvasNode =
        database.withTransaction {
            requireWritable(canvasId)
            val (rows, saved) = snapshot(canvasId)
            val nodes = rows.map(CanvasNodeEntity::toCanvasNode)
            val edges = saved.map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) }
            check(plan.current(nodes, edges)) { "Canvas changed. Review it again." }
            val live = checkNotNull(CanvasPageCopy.plan(nodes, edges, plan.source.id, plan.placement))
            val caption = title.frameTitle()
            for (reference in live.page.mapNotNull { it.refObjectId }.distinct()) {
                check(notebookDao.getWorkspaceObject(reference)?.lifecycle == WorkspaceObjectLifecycle.ACTIVE.name) {
                    "Source unavailable. Review the referenced cards."
                }
            }
            val nowMs = now()
            val map = live.page.associate { it.id to newId() }
            val originals = rows.associateBy { it.id }
            var layer = rows.maxOf { it.zIndex }
            for (item in live.page) {
                val row = originals.getValue(item.id)
                canvasDao.insertNode(row.copy(id = map.getValue(item.id),
                    text = if (item.id == live.source.id) caption else item.text,
                    x = item.x + live.dx, y = item.y + live.dy, zIndex = ++layer,
                    createdAtEpochMs = nowMs, updatedAtEpochMs = nowMs))
            }
            for (link in live.links) {
                canvasDao.insertEdge(CanvasEdgeEntity(newId(), canvasId, map.getValue(link.fromNodeId),
                    map.getValue(link.toNodeId), link.label, nowMs))
            }
            val id = map.getValue(live.source.id)
            val copy = checkNotNull(canvasDao.getNode(canvasId, id)).toCanvasNode()
            val contents = copy.pageCards(canvasDao.getNodes(canvasId).map(CanvasNodeEntity::toCanvasNode))
            check(contents.map { it.id } == live.page.filterNot { it.type.isCanvasContainer() }.map { map.getValue(it.id) })
            touch(canvasId)
            copy
        }

    internal suspend fun renameFrame(canvasId: String, frame: CanvasNode, title: String) = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val name = title.frameTitle()
        require(frame.type == CanvasNodeType.FRAME && frame.refObjectId == null && name != frame.text)
        check(nodes.any { it.id == frame.id && it.toCanvasNode() == frame } &&
            frame.id !in lockedIds(nodes, edges)) { "Canvas changed. Review it again." }
        check(canvasDao.updateNodeText(canvasId, frame.id, name, now()) == 1)
        touch(canvasId)
    }

    internal suspend fun changeConnection(canvasId: String, edit: CanvasLinkEdit): CanvasEdge = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val proposed = checkNotNull(edit.proposed(nodes.map(CanvasNodeEntity::toCanvasNode),
            edges.map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) })) { "Canvas changed. Review it again." }
        val original = edges.single { it.id == proposed.id }
        check(canvasDao.deleteEdge(canvasId, original.id) == 1)
        canvasDao.insertEdge(original.copy(fromNodeId = proposed.fromNodeId, toNodeId = proposed.toNodeId,
            label = proposed.label))
        touch(canvasId)
        proposed
    }

    /** User-drawn connections share the board lock policy. Structural links use their own operations. */
    internal suspend fun linkCards(canvasId: String, from: String, to: String, label: String,
        expected: Pair<CanvasNode, CanvasNode>? = null): String =
        database.withTransaction {
            val (nodes, edges) = snapshot(canvasId)
            val fixed = lockedIds(nodes, edges)
            require(from !in fixed && to !in fixed)
            if (expected != null) {
                val (first, last) = expected
                check(first.id == from && last.id == to && first in nodes.map(CanvasNodeEntity::toCanvasNode) &&
                    last in nodes.map(CanvasNodeEntity::toCanvasNode) && edges.none { it.fromNodeId == from && it.toNodeId == to }) {
                    "Canvas changed. Review it again."
                }
            }
            connect(canvasId, from, to, label.connectionLabel())
        }

    suspend fun duplicateNode(canvasId: String, nodeId: String): String = database.withTransaction {
        val node = requireNotNull(canvasDao.getNodes(canvasId).firstOrNull { it.id == nodeId })
        val type = CanvasNodeType.valueOf(node.type)
        require(type != CanvasNodeType.FRAME || node.refObjectId == null) { "This poster is already linked on the board." }
        val dimensions = (node.width to node.height).takeIf { type == CanvasNodeType.FRAME || type == CanvasNodeType.SHAPE }
        addNode(canvasId, type, node.refObjectId, node.text, node.x + 32f, node.y + 32f, dimensions)
    }

    suspend fun connect(canvasId: String, from: String, to: String, label: String?): String = database.withTransaction {
        requireWritable(canvasId)
        require(from != to)
        val nodes = canvasDao.getNodes(canvasId).map { it.id }.toSet()
        require(from in nodes && to in nodes)
        val existing = canvasDao.getEdges(canvasId).firstOrNull { it.fromNodeId == from && it.toNodeId == to }
        if (existing != null) return@withTransaction existing.id
        val id = newId()
        canvasDao.insertEdge(CanvasEdgeEntity(id, canvasId, from, to, label?.trim()?.take(100)?.takeIf { it.isNotEmpty() }, now()))
        touch(canvasId)
        id
    }

    suspend fun disconnect(canvasId: String, edgeId: String, expected: CanvasConnectionTarget? = null): Boolean = database.withTransaction {
        requireWritable(canvasId)
        val (nodes, edges) = snapshot(canvasId)
        val edge = edges.singleOrNull { it.id == edgeId } ?: return@withTransaction false
        if (expected != null) {
            check(expected.edge.id == edgeId && expected.matches(nodes.map(CanvasNodeEntity::toCanvasNode),
                listOf(CanvasEdge(edge.id, edge.fromNodeId, edge.toNodeId, edge.label)))) {
                "Canvas changed. Review it again."
            }
        }
        // Removing a group link changes which cards move with it. Both endpoints must be editable.
        val fixed = lockedIds(nodes, edges)
        check(edge.fromNodeId !in fixed && edge.toNodeId !in fixed) { "Source is locked" }
        val changed = canvasDao.deleteEdge(canvasId, edgeId) == 1
        if (changed) touch(canvasId)
        changed
    }

    suspend fun updateText(canvasId: String, nodeId: String, text: String, expectedText: String? = null): Boolean = database.withTransaction {
        requireWritable(canvasId)
        val node = canvasDao.getNodes(canvasId).firstOrNull { it.id == nodeId } ?: return@withTransaction false
        if (node.refObjectId != null || node.type == CanvasNodeType.COMMENT.name) return@withTransaction false
        check(expectedText == null || node.text == expectedText) { "Source changed. Review it again." }
        // Clearing the final stroke is a valid edit; corrupt input must still fail closed.
        if (node.type == CanvasNodeType.SKETCH.name) require(com.halo.sdk.runtime.ink.InkCodec.decode(text) != null)
        if (node.type == CanvasNodeType.SHAPE.name) require(CanvasVisualShape.decode(text) != null)
        val changed = canvasDao.updateNodeText(canvasId, nodeId, text, now()) == 1
        if (changed) touch(canvasId)
        changed
    }

    /** Exact board + node content version, valid only for an active local sketch. */
    suspend fun remoteInkSnapshot(canvasId: String, nodeId: String): Pair<String, com.halo.sdk.runtime.ink.InkDocument>? = database.withTransaction {
        val revision = remoteInkRevision(canvasId, nodeId) ?: return@withTransaction null
        val node = canvasDao.getNode(canvasId, nodeId) ?: return@withTransaction null
        val ink = com.halo.sdk.runtime.ink.InkCodec.decode(node.text) ?: return@withTransaction null
        revision to ink
    }

    suspend fun remoteInkSelectionIsCurrent(session: com.halo.sdk.runtime.ink.InkSession, expectedRevision: String,
        selection: com.halo.sdk.runtime.ink.InkSelectionContext): Boolean = database.withTransaction {
        if (!remoteInkActivation.enabled() || remoteInkRevision(session.boardId, session.documentId) != expectedRevision)
            return@withTransaction false
        val node = canvasDao.getNode(session.boardId, session.documentId) ?: return@withTransaction false
        InkSelectionBookmarkCodec.resolve(selection, session.boardId, CanvasNodeType.SKETCH, node.id, null, node.text) != null
    }

    suspend fun remoteInkRevision(canvasId: String, nodeId: String): String? = database.withTransaction {
        if (notebookDao.getWorkspaceObject(canvasId)?.lifecycle != WorkspaceObjectLifecycle.ACTIVE.name)
            return@withTransaction null
        // A local editor recovery draft is newer local intent even before its board save.
        // Keep it intact and require explicit recovery before accepting remote checkpoints.
        if (notebookDao.getDraft(canvasId) != null) return@withTransaction null
        val node = canvasDao.getNode(canvasId, nodeId) ?: return@withTransaction null
        if (node.type != CanvasNodeType.SKETCH.name || node.refObjectId != null) return@withTransaction null
        val board = canvasDao.getDocument(canvasId) ?: return@withTransaction null
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(node.text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        "ink-${board.revision}-$digest"
    }

    /** Ink and its retry receipt are committed together in the existing canonical Canvas DB. */
    suspend fun commitRemoteInk(request: com.halo.sdk.runtime.ink.InkCheckpointRequest): com.halo.sdk.runtime.ink.InkReceiveReceipt =
        database.withTransaction {
            fun receipt(status: com.halo.sdk.runtime.ink.InkReceiveStatus, revision: String? = null) =
                com.halo.sdk.runtime.ink.InkReceiveReceipt(status, revision)
            if (!remoteInkActivation.enabled()) return@withTransaction receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.DISABLED)
            val canvasId = request.session.boardId
            val nodeId = request.session.documentId
            val revision = remoteInkRevision(canvasId, nodeId)
                ?: return@withTransaction receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.CONFLICT)
            val provenance = database.workspaceContextDao().provenanceFor(canvasId)
            // Never replace unreadable provenance with empty metadata.
            val metadata = provenance?.metadata?.let { org.json.JSONObject(it) } ?: org.json.JSONObject()
            val receipts = metadata.optJSONObject("remoteInkReceiptsV1") ?: org.json.JSONObject()
            val previous = receipts.optJSONObject(nodeId)
            if (previous != null && previous.optString("session") == request.session.sessionId) {
                val sequence = previous.getLong("sequence")
                if (request.sequence == sequence) {
                    return@withTransaction if (previous.getString("digest") == request.payloadSha256)
                        receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.DUPLICATE, previous.getString("revision"))
                    else receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.CONFLICT)
                }
                if (request.sequence < sequence) return@withTransaction receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.CONFLICT)
            }
            if (revision != request.expectedRevision) return@withTransaction receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.CONFLICT)
            val board = requireNotNull(canvasDao.getDocument(canvasId))
            if (board.revision == Int.MAX_VALUE) return@withTransaction receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.CONFLICT)
            // Bound retained metadata; deleted cards do not keep an unbounded receipt journal.
            val liveNodes = canvasDao.getNodes(canvasId).map { it.id }.toSet()
            receipts.keys().asSequence().toList().filterNot { it in liveNodes }.forEach(receipts::remove)
            if (!receipts.has(nodeId) && receipts.length() >= 256)
                return@withTransaction receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.STORAGE_UNAVAILABLE)
            val text = com.halo.sdk.runtime.ink.InkCodec.encode(request.document)
            check(canvasDao.updateNodeText(canvasId, nodeId, text, now()) == 1)
            touch(canvasId)
            val nextRevision = requireNotNull(remoteInkRevision(canvasId, nodeId))
            receipts.put(nodeId, org.json.JSONObject().put("session", request.session.sessionId)
                .put("sequence", request.sequence).put("digest", request.payloadSha256).put("revision", nextRevision))
            metadata.put("remoteInkReceiptsV1", receipts)
            database.workspaceContextDao().provenance(com.halo.app.data.ObjectProvenance(canvasId,
                provenance?.sourceId ?: canvasId, provenance?.revision ?: nextRevision, metadata.toString()))
            receipt(com.halo.sdk.runtime.ink.InkReceiveStatus.SAVED, nextRevision)
        }

    /** The same saved result as the editor's Clear + Save, without inventing pen gestures. */
    suspend fun clearSketch(canvasId: String, nodeId: String): Boolean = database.withTransaction {
        requireWritable(canvasId)
        val node = requireNotNull(canvasDao.getNode(canvasId, nodeId)) { "Sketch unavailable" }
        require(node.type == CanvasNodeType.SKETCH.name && node.refObjectId == null) { "Local sketch required" }
        val ink = requireNotNull(com.halo.sdk.runtime.ink.InkCodec.decode(node.text)) { "Sketch format unavailable" }
        if (ink.strokes.isEmpty()) return@withTransaction false
        check(updateText(canvasId, nodeId, com.halo.sdk.runtime.ink.InkCodec.encode(ink.copy(strokes = emptyList())), node.text))
        true
    }

    /** Set the card's visible page without losing ink, unlocking it or rewriting its source. */
    internal suspend fun showPdfPage(canvasId: String, nodeId: String, expectedText: String,
        page: com.halo.app.data.workspace.CanvasPdfPage): Boolean = database.withTransaction {
        requireWritable(canvasId)
        val nodes = canvasDao.getNodes(canvasId)
        val card = requireNotNull(nodes.singleOrNull { it.id == nodeId })
        require(card.type in setOf(CanvasNodeType.FILE.name, CanvasNodeType.IMAGE.name))
        check(card.refObjectId == page.file.objectId && card.text == expectedText) { "Source changed" }
        check(nodeId !in lockedIds(nodes, canvasDao.getEdges(canvasId))) { "Source is locked" }
        check(drawingDraft(canvasId)?.nodeId != nodeId) { "Annotations changed" }
        val file = requireNotNull(database.workspaceFileDao().getFile(page.file.objectId))
        check(notebookDao.getWorkspaceObject(page.file.objectId)?.lifecycle == "ACTIVE" && file.isReadable() &&
            file.mimeType == "application/pdf" && file.contentVersion() == page.file.version) { "Source changed" }
        require(page.number in 1..minOf(9999, page.count))
        val next = CanvasFileMarkupCodec.merge(expectedText, emptyMap(), displayPage = page.number)
        if (next == expectedText) return@withTransaction false
        check(canvasDao.updateNodeText(canvasId, nodeId, next, now()) == 1)
        touch(canvasId)
        true
    }

    /** Keep imported PDF/image original bytes unchanged; only card-local marks are saved. */
    suspend fun saveFileMarkup(canvasId: String, nodeId: String, pages: Map<Int, String>, expectedText: String? = null,
        expectedFileVersion: String? = null, selection: com.halo.sdk.runtime.ink.InkSelectionContext? = null,
        expectedSourceId: String? = null): Boolean = database.withTransaction {
        requireWritable(canvasId)
        val node = canvasDao.getNodes(canvasId).firstOrNull { it.id == nodeId } ?: return@withTransaction false
        if (node.refObjectId == null || node.type !in setOf(CanvasNodeType.FILE.name, CanvasNodeType.IMAGE.name)) return@withTransaction false
        check(nodeId !in lockedIds(canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))) { "Source is locked" }
        check(expectedSourceId == null || node.refObjectId == expectedSourceId) { "Source changed" }
        check(expectedText == null || node.text == expectedText) { "Annotations changed. Reopen the source before saving." }
        val file = database.workspaceFileDao().getFile(node.refObjectId)
        check(notebookDao.getWorkspaceObject(node.refObjectId)?.lifecycle == "ACTIVE" && file?.isReadable() == true) { "Source unavailable" }
        val currentFileVersion = requireNotNull(file).contentVersion()
        if (expectedFileVersion != null) check(expectedFileVersion == currentFileVersion) { "Source file changed. Reopen it before saving." }
        val text = CanvasFileMarkupCodec.merge(node.text, pages)
        if (selection != null) {
            check(selection.workspaceObjectId == node.refObjectId) { "Selection belongs to a different source." }
            val pageNumber = selection.pageId?.removePrefix("page-")?.toIntOrNull()
                ?.takeIf { it in 1..9999 } ?: error("Selection page is invalid.")
            val baseRevision = expectedFileVersion ?: currentFileVersion ?: error("Source version is unavailable.")
            require(InkSelectionBookmarkCodec.resolve(selection, canvasId, CanvasNodeType.valueOf(node.type), node.id,
                node.refObjectId, text, baseRevision) != null) {
                "Source changed. Select the region again."
            }
        }
        val changed = canvasDao.updateNodeText(canvasId, nodeId, text, now()) == 1
        if (selection != null) {
            check(changed) { "Could not save the annotated source." }
            insertInkSelectionBookmark(canvasId, node, selection, canvasDao.getNodes(canvasId))
        }
        if (changed) touch(canvasId)
        changed
    }

    /** A group drag is one transaction, including every explicitly selected member. */
    suspend fun saveEditorPending(canvasId: String, texts: Map<String, String>, positions: Map<String, Pair<Float, Float>>,
        viewport: Triple<Float, Float, Float>?, expectedText: Map<String, String> = emptyMap()) = database.withTransaction {
        requireWritable(canvasId)
        // A removed card is never recreated by a late lifecycle flush.
        val current = canvasDao.getNodes(canvasId).associateBy { it.id }
        val ids = current.keys
        texts.filterKeys { it in ids }.forEach { (id, text) ->
            val previous = expectedText[id]
            if (previous == null || current[id]?.text == previous) updateText(canvasId, id, text, previous)
        }
        moveNodes(canvasId, positions.filterKeys { it in ids })
        viewport?.let { saveViewport(canvasId, it.first, it.second, it.third) }
    }

    internal suspend fun moveOrigins(canvasId: String, ids: Set<String>): Map<String, CanvasMoveStart> {
        val (nodes, edges) = snapshot(canvasId)
        return canvasMoveStarts(nodes.map { it.toCanvasNode() },
            edges.map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) }, ids)
    }

    /** A delayed drag always compares all members of the gesture in the same transaction. */
    internal suspend fun moveIfCurrent(
        canvasId: String, expected: Map<String, CanvasMoveStart>, positions: Map<String, Pair<Float, Float>>,
    ): Boolean = database.withTransaction {
        requireWritable(canvasId)
        if (expected.keys != positions.keys || expected.values.any { it.binding.locked } ||
            moveOrigins(canvasId, positions.keys) != expected) return@withTransaction false
        moveNodes(canvasId, positions)
    }

    suspend fun moveNodes(canvasId: String, positions: Map<String, Pair<Float, Float>>): Boolean = database.withTransaction {
        requireWritable(canvasId)
        val nodes = canvasDao.getNodes(canvasId)
        val available = nodes.mapTo(hashSetOf(), CanvasNodeEntity::id)
        require(positions.keys.all { it in available })
        if (positions.isEmpty()) return@withTransaction true
        val prohibited = lockedIds(nodes, canvasDao.getEdges(canvasId))
        require(positions.keys.none { it in prohibited }) { "Unlock these objects first." }
        val stamp = now()
        positions.forEach { (id, point) ->
            require(point.first.isFinite() && point.second.isFinite())
            check(canvasDao.updateNodePosition(canvasId, id, point.first, point.second, stamp) == 1)
        }
        if (positions.isNotEmpty()) touch(canvasId)
        true
    }

    suspend fun moveNode(canvasId: String, nodeId: String, x: Float, y: Float): Boolean = database.withTransaction {
        requireWritable(canvasId)
        require(x.isFinite() && y.isFinite())
        val nodes = canvasDao.getNodes(canvasId)
        val root = nodes.firstOrNull { it.id == nodeId } ?: return@withTransaction false
        val domain = nodes.map(CanvasNodeEntity::toCanvasNode)
        val edges = canvasDao.getEdges(canvasId).map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) }
        val targets = canvasDragTargets(domain, edges, setOf(nodeId))
        val dx = x - root.x
        val dy = y - root.y
        moveNodes(canvasId, nodes.filter { it.id in targets }.associate {
            it.id to if (it.id == nodeId) (x to y) else (it.x + dx to it.y + dy)
        })
    }

    suspend fun deleteNode(canvasId: String, nodeId: String): Boolean = database.withTransaction {
        requireWritable(canvasId)
        require(nodeId !in lockedIds(canvasDao.getNodes(canvasId), canvasDao.getEdges(canvasId))) { "Unlock these objects first." }
        canvasDao.deleteNodeEdges(canvasId, nodeId)
        val changed = canvasDao.deleteNode(canvasId, nodeId) == 1
        if (changed) touch(canvasId)
        changed
    }

    private fun lockedIds(nodes: List<CanvasNodeEntity>, edges: List<CanvasEdgeEntity>): Set<String> =
        canvasLockedIds(nodes.map(CanvasNodeEntity::toCanvasNode), edges.map { CanvasEdge(it.id, it.fromNodeId, it.toNodeId, it.label) })

    suspend fun saveViewport(canvasId: String, x: Float, y: Float, scale: Float): Boolean {
        require(x.isFinite() && y.isFinite() && scale.isFinite())
        return canvasDao.updateViewport(canvasId, x, y, scale.coerceIn(0.35f, 2.5f)) == 1
    }

    /** Reviewed text is a normal Inbox note, with durable provenance and a reference card. */
    suspend fun saveReviewedText(canvasId: String, sourceNodeId: String, expectedText: String,
        text: String, kind: String, operationId: String, expectedFileVersion: String? = null): String = database.withTransaction {
        requireWritable(canvasId)
        require(text.isNotBlank() && text.length <= 12_000)
        val prior = canvasDao.getNodes(canvasId).firstOrNull { it.id == operationId }
        if (prior != null) return@withTransaction prior.id
        val source = requireNotNull(canvasDao.getNodes(canvasId).firstOrNull { it.id == sourceNodeId }) { "Source removed" }
        check(source.text == expectedText) { "Source changed. Review it again." }
        val sourceId = source.refObjectId ?: source.id
        if (source.refObjectId != null) {
            check(notebookDao.getWorkspaceObject(source.refObjectId)?.lifecycle == "ACTIVE") { "Source unavailable" }
            val file = database.workspaceFileDao().getFile(source.refObjectId)
            check(expectedFileVersion == null || expectedFileVersion == (file?.contentVersion())) { "Source file changed" }
        }
        val noteId = "$operationId:note"
        val timestamp = now()
        notebookDao.insertNoteObject(WorkspaceObjectEntity(noteId, "NOTE", "$kind · ${if (source.type == "SKETCH") "Sketch" else CanvasFileMarkupCodec.displayTitle(source.text).take(80)}",
            timestamp, timestamp, WorkspaceObjectSource.USER_CREATED.name, "ACTIVE", true, "READY", "note:$noteId"),
            NoteEntity(noteId, text, 1))
        database.workspaceContextDao().provenance(com.halo.app.data.ObjectProvenance(noteId, sourceId,
            expectedFileVersion ?: source.updatedAtEpochMs.toString(), org.json.JSONObject()
                .put("kind", kind).put("sourceNodeId", sourceNodeId).put("canvasId", canvasId)
                .put("sourceDigest", java.security.MessageDigest.getInstance("SHA-256").digest(source.text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) })
                .put("reviewedAt", timestamp).put("sourceCreatedAt", source.createdAtEpochMs).toString()))
        canvasDao.insertNode(CanvasNodeEntity(operationId, canvasId, CanvasNodeType.NOTE.name, noteId, kind,
            source.x + source.width + 28f, source.y, 240f, 150f, source.zIndex + 1, timestamp, timestamp))
        connect(canvasId, source.id, operationId, kind)
        touch(canvasId)
        operationId
    }
}

internal data class CanvasImagePlacement(
    val boardId: String, val boardVersion: String, val sources: Map<String, String>, val versions: Map<String, String>,
)
