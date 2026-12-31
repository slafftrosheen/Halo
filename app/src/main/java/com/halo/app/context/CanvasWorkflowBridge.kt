package com.halo.app.context

import kotlinx.coroutines.*
import java.util.UUID

data class CanvasWorkflowStatus(val canvasId: String, val version: String, val busy: Boolean,
    val reviewedDraftToken: String? = null, val draftHash: String? = null, val draftCharacters: Int = 0,
    val sourceNodeId: String? = null, val sourceFileVersion: String? = null)
data class CanvasWorkflowReceipt(val canvasId: String, val version: String, val phase: String,
    val noteId: String? = null, val nodeId: String? = null, val edgeId: String? = null,
    val reviewedDraftToken: String? = null, val draftHash: String? = null, val draftCharacters: Int = 0,
    val navigationTarget: String? = null, val print: CanvasPdfStamp? = null)

/** A local image-only PDF. Never carries board text, URIs or document bytes. */
data class CanvasPdfStamp(val token: String, val digest: String, val pages: Int, val resolution: Int,
    val archive: Boolean, val canSave: Boolean, val objectId: String? = null, val fileVersion: String? = null)
data class CanvasPdfPlan(val frameIds: List<String>, val resolution: Int, val archive: Boolean,
    val pictures: Boolean, val connections: Boolean, val labels: Boolean, val style: String)
class CanvasWorkflowConflict(message: String) : IllegalStateException(message)
fun requireCanvasWorkflow(value: Boolean, message: String) { if (!value) throw CanvasWorkflowConflict(message) }

/** Awaitable operations implemented by the existing active Canvas editor owner, never a second edit executor. */
interface CanvasWorkflowHost {
    val workflowCanvasId: String
    suspend fun workflowStatus(): CanvasWorkflowStatus
    suspend fun workflowPdfStatus(local: Boolean): CanvasPdfStamp? = null
    suspend fun workflowPdfPreview(version: String, plan: CanvasPdfPlan, local: Boolean, guard: () -> Unit): CanvasWorkflowReceipt =
        throw CanvasWorkflowConflict("Canvas print preview is unavailable")
    suspend fun workflowPdfSave(version: String, token: String, hash: String, local: Boolean, guard: () -> Unit): CanvasWorkflowReceipt =
        throw CanvasWorkflowConflict("Canvas print preview is unavailable")
    fun releasePdfReview() = Unit
    suspend fun workflowPalette(version: String, nodeId: String, fileVersion: String, guard: () -> Unit): CanvasWorkflowReceipt
    suspend fun workflowTranscribe(version: String, nodeId: String, fileVersion: String, guard: () -> Unit): CanvasWorkflowReceipt
    suspend fun workflowReviewedText(version: String, token: String, draftHash: String, action: String, text: String?, guard: () -> Unit): CanvasWorkflowReceipt
    suspend fun workflowExport(version: String, startStudy: Boolean, guard: () -> Unit): CanvasWorkflowReceipt
}

/** Active-view lease only. Domain work runs in the caller's existing turn coroutine. */
class CanvasWorkflowBridge {
    private class Binding(val host: CanvasWorkflowHost) { val jobs = mutableSetOf<Job>() }
    private val lock = Any()
    private val bindings = linkedMapOf<String, Binding>()
    fun attach(host: CanvasWorkflowHost): String = synchronized(lock) {
        UUID.randomUUID().toString().also { bindings[it] = Binding(host) }
    }
    fun detach(token: String) {
        val (owner, jobs) = synchronized(lock) {
            val binding = bindings.remove(token) ?: return
            binding.host to binding.jobs.toList()
        }
        owner.releasePdfReview()
        jobs.forEach { it.cancel(CancellationException("Canvas view closed")) }
    }
    suspend fun <T> withHost(canvasId: String?, block: suspend (CanvasWorkflowHost, () -> Unit) -> T): T = coroutineScope {
        val job = requireNotNull(currentCoroutineContext()[Job])
        val selected = synchronized(lock) {
            val values = bindings.values.filter { canvasId == null || it.host.workflowCanvasId == canvasId }
            requireCanvasWorkflow(values.size == 1, "Open one matching Canvas view before requesting this workflow.")
            values.single().also { it.jobs += job }
        }
        val guard: () -> Unit = {
            job.ensureActive()
            synchronized(lock) { requireCanvasWorkflow(bindings.values.count { it.host.workflowCanvasId == selected.host.workflowCanvasId } == 1 &&
                bindings.values.any { it === selected }, "Canvas view changed or closed") }
        }
        try { guard(); block(selected.host, guard) }
        finally { synchronized(lock) { selected.jobs.remove(job) } }
    }
}
