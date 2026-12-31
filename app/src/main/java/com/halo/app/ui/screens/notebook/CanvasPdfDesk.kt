package com.halo.app.ui.screens.notebook

import androidx.compose.runtime.*
import com.halo.app.context.*
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.toolkit.HaloRecordAuthority
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** Exists only for the lifetime of the attached editor. The preview and both save paths use
 * these exact bytes. Only the existing page-by-page proof UI can mark the review as ready. */
internal class CanvasPdfProof(val ticket: CanvasPrintTicket, val authority: HaloRecordAuthority, val archive: Boolean,
    val bytes: ByteArray, val digest: String, val requestedByLocalAi: Boolean?) {
    val token = UUID.randomUUID().toString()
    val fits get() = bytes.size in 8..32 * 1024 * 1024
    var reviewed by mutableStateOf(false)
    var saved by mutableStateOf<WorkspaceFile?>(null)
    fun stamp() = CanvasPdfStamp(token, digest, ticket.pages.size, ticket.resolution, archive,
        reviewed && fits && saved == null, saved?.objectId?.value, saved?.version)
}

internal class CanvasPdfDesk(private val editor: CanvasEditorViewModel,
    private val permits: suspend (String, Boolean) -> Boolean) {
    var open by mutableStateOf(false)
    var proof by mutableStateOf<CanvasPdfProof?>(null)
        private set
    var rendering by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var external by mutableStateOf(false)
    val busy get() = rendering || saving || external
    private var epoch = 0L
    @Volatile private var foreground = false
    fun visible(value: Boolean) { foreground = value }

    private fun checkForeground(local: Boolean?) {
        if (local != null) requireCanvasWorkflow(foreground, "Resume this Canvas before asking to print")
    }
    private val context get() = Graph.applicationContext
    fun dismiss() {
        epoch++
        open = false
        proof = null
        external = false
    }
    fun reset() {
        if (!busy) { proof = null; epoch++ }
    }

    private suspend fun access(ticket: CanvasPrintTicket, local: Boolean?) {
        if (local != null) {
            requireCanvasWorkflow(permits(editor.canvasId, local), "Canvas access changed")
            for (id in ticket.dependencies)
                requireCanvasWorkflow(permits(id, local), "A print source is unavailable to this assistant")
        }
    }

    suspend fun check(current: CanvasPdfProof, local: Boolean? = null, guard: () -> Unit = {}) {
        checkForeground(local)
        guard()
        current.authority.verify(context, Graph.haloPause)
        requireCanvasWorkflow(proof === current && open, "Canvas PDF review closed")
        editor.checkPrintTicket(current.ticket)
        checkForeground(local)
        access(current.ticket, current.requestedByLocalAi)
        if (local != current.requestedByLocalAi) access(current.ticket, local)
        currentCoroutineContext().ensureActive()
        guard()
        current.authority.verify(context, Graph.haloPause)
        checkForeground(local)
        requireCanvasWorkflow(proof === current && open, "Canvas PDF review changed")
    }

    suspend fun status(local: Boolean): CanvasPdfStamp? {
        if (!foreground || busy) return null
        val current = proof ?: return null
        return try {
            check(current, local)
            current.stamp().takeUnless { busy }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    suspend fun prepare(plan: CanvasPdfPlan, version: String? = null, local: Boolean? = null, guard: () -> Unit = {},
        expected: CanvasEditorUiState = editor.uiState.value): CanvasPdfProof {
        checkForeground(local)
        requireCanvasWorkflow(!busy && proof == null && (local == null || !open), "Finish the open print review first")
        requireCanvasWorkflow(!plan.labels || plan.connections, "Connection labels require connections")
        guard()
        val starting = epoch
        rendering = true
        try {
            val authority = HaloRecordAuthority.current(Graph.haloPause)
            authority.verify(context, Graph.haloPause)
            val ticket = editor.printTicket(expected, plan.frameIds, plan.pictures, plan.connections,
                plan.resolution, CanvasLinkStyle.valueOf(plan.style), plan.labels)
            requireCanvasWorkflow(version == null || version == ticket.version, "Canvas changed before preview")
            suspend fun verify() {
                currentCoroutineContext().ensureActive()
                guard()
                checkForeground(local)
                requireCanvasWorkflow(starting == epoch, "Canvas print review closed")
                authority.verify(context, Graph.haloPause)
                editor.checkPrintTicket(ticket)
                access(ticket, local)
                checkForeground(local)
                guard()
                requireCanvasWorkflow(starting == epoch, "Canvas print review changed")
            }
            verify()
            val bytes = ticket.render(context, editor::printAttachment, plan.archive, Graph.studioService::renderPrintPage) {
                verify()
            }
            val digest = digest(bytes)
            verify()
            return CanvasPdfProof(ticket, authority, plan.archive, bytes, digest, local).also {
                proof = it
                open = true
            }
        } catch (_: OutOfMemoryError) {
            throw CanvasWorkflowConflict("Try fewer Canvas pages or a smaller resolution")
        } finally { rendering = false }
    }

    suspend fun save(current: CanvasPdfProof, local: Boolean? = null, guard: () -> Unit = {}) {
        checkForeground(local)
        requireCanvasWorkflow(!busy && current.reviewed && current.fits && current.saved == null,
            "Review every page and check the size before saving one local PDF")
        saving = true
        try {
            check(current, local, guard)
            requireCanvasWorkflow(digest(current.bytes) == current.digest, "Canvas print content changed")
            val ticket = current.ticket
            val data = JSONObject().put("operation", "canvas-pages-v1").put("canvasPdfRequest", current.token)
                .put("archive", current.archive).put("resolution", ticket.resolution)
                .put("frames", JSONArray(ticket.pages.map { it.frame.id }))
                .put("artboards", JSONArray(ticket.posters.values.map { poster ->
                    JSONObject().put("nodeId", poster.frame.nodeId).put("projectId", poster.projectId)
                        .put("revision", poster.revision)
                })).put("sha256", current.digest).put("images", ticket.images)
                .put("connections", ticket.connectors).put("labels", ticket.linkLabels)
            val file = Graph.workspaceFileRepository.createManagedFile(
                if (current.archive) "Halo-Canvas-archive.pdf" else "Halo-Canvas.pdf",
                "application/pdf", current.bytes, editor.canvasId, ticket.version, data.toString(),
                published = { output ->
                    check(current, local, guard)
                    require(output.sha256 == current.digest)
                    Graph.workspaceMediaAiPolicy.protectCopy(output.objectId.value, ticket.dependencies + editor.canvasId)
                    guard()
                    checkForeground(local)
                }) {
                    check(current, local, guard)
                    requireCanvasWorkflow(Graph.appDatabase.workspaceContextDao()
                        .handoffResults("%\"canvasPdfRequest\":\"${current.token}\"%").isEmpty(), "This proof was already saved")
                    checkForeground(local)
                }
            current.saved = file
        } catch (_: OutOfMemoryError) {
            throw CanvasWorkflowConflict("Check the saved copy before making a smaller PDF")
        } finally { saving = false }
    }

    private suspend fun digest(bytes: ByteArray): String = withContext(Dispatchers.Default) {
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}
