package com.halo.app.wasm

import com.halo.app.data.workspace.WorkspaceActionIds
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import org.json.JSONObject

/** No execute operation, free-form payload, consent, or output in the assistant contract. */
internal class ScriptReviewTools(private val owner: ScriptReviewOwner,
    private val requestedOperation: suspend (RunToolScope, ToolExecutionContext) -> String?,
    private val remote: () -> (() -> Boolean)?) : ToolExecutor {
    override fun definitions() = names.map { name ->
        val fields = mapOf("conversationId" to id, "turnId" to id) +
            (if (name != STATUS) mapOf("sourceVersion" to version) else emptyMap()) +
            (if (name == CANCEL || name in sourceActions) mapOf("reviewId" to reviewId) else emptyMap()) +
            (if (name in sourceActions) mapOf("editVersion" to reviewId) else emptyMap()) +
            (if (name == EDIT) mapOf("text" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 32768)) else emptyMap())
        ToolDefinition(name, name, when (name) {
            STATUS -> "Check script status for an exact answer turn in this conversation. Returns revision and review metadata only."
            REVIEW -> "Prepare local review of the single fenced Python, JavaScript, C, C++, Rust or Go program in this exact answer. Use the version from script status. Does not run or confirm it."
            EDIT -> "Replace the working source in the exact open review with explicitly requested literal text. Does not change chat history or run code."
            COPY -> "Copy the exact applied script review revision to the system clipboard. Replaces the clipboard; never copies input or output."
            EXPORT -> "Export the exact applied script review revision as one local Workspace source file. Not external sharing or execution."
            else -> "Cancel the exact local script review from script status. Does not assert that a running command had no effect."
        }, obj(fields))
    }
    override suspend fun execute(toolCall: ToolCall) = execute(toolCall, ToolExecutionContext())
    override suspend fun execute(toolCall: ToolCall, context: ToolExecutionContext): ToolExecutionResult {
        val name = toolCall.functionName
        fun reject() = ToolExecutionResult.Rejected(toolCall.id, name, "Current approved review or exact active turn unavailable. Check script status; do not replay.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
        val scope = currentCoroutineContext()[RunToolScope] ?: return reject()
        val requested = requestedOperation(scope, context) ?: return reject()
        if (requested !in names || (name != STATUS && name != requested)) return reject()
        val lease = if (scope.targetIsLocal) ({ true }) else remote() ?: return reject()
        val args = toolCall.arguments
        val chat = args["conversationId"] as? String ?: return reject()
        val turn = args["turnId"] as? String ?: return reject()
        val definition = definitions().find { it.name == name } ?: return reject()
        if (!lease() || !context.exactApproval || context.conversationId != chat || !WorkspaceActionIds.isValid(chat) || !WorkspaceActionIds.isValid(turn) ||
            args.keys != (definition.parameters["properties"] as Map<*, *>).keys) return reject()
        var changed = false
        try {
            val script = owner.source(chat, turn)
            if (!lease() || (name != STATUS && script.version != args["sourceVersion"])) return reject()
            val review = when (name) {
                REVIEW -> owner.open(script, script.version, lease).also { changed = true }
                else -> owner.status(script)
            }
            var resultingReview = review
            var output: com.halo.app.data.workspace.WorkspaceFile? = null
            val state = when (name) {
                in sourceActions -> {
                    if (review == null || review.id != args["reviewId"] || review.editVersion != args["editVersion"] || !lease()) return reject()
                    when (name) {
                        EDIT -> { resultingReview = owner.edit(review, args["text"] as? String ?: return reject()); changed = true; "SOURCE_EDITED" }
                        COPY -> { changed = true; owner.copy(review); "SOURCE_COPIED" }
                        else -> { changed = true; output = owner.export(review, lease); "SOURCE_EXPORTED" }
                    }
                }
                CANCEL -> {
                    if (review == null || review.id != args["reviewId"] || !owner.dismiss(review.id)) return reject()
                    changed = true; "REVIEW_CLOSED"
                }
                else -> review?.outcome?.name ?: if (review == null) "NO_REVIEW" else if (review.started) "IN_PROGRESS" else "AWAITING_LOCAL_CONSENT"
            }
            check(lease()); owner.source(chat, turn).also { check(it.version == script.version) }
            check(lease())
            val result = JSONObject().put("schemaVersion", 1).put("conversationId", chat).put("turnId", turn)
                .put("sourceVersion", script.version).put("state", state).put("qualified", script.language.bundled && sandboxAvailable())
            resultingReview?.let { result.put("reviewId", it.id).put("editVersion", it.editVersion) }
            output?.let { result.put("outputId", it.objectId.value).put("fileVersion", it.version).put("bytes", it.sizeBytes) }
            return ToolExecutionResult.Success(toolCall.id, name, result.toString(), if (changed) ActionTruth.CONFIRMED else ActionTruth.ACKNOWLEDGED)
        } catch (c: CancellationException) { throw c } catch (_: Exception) {
            return if (!changed) reject() else ToolExecutionResult.Failed(toolCall.id, name, "Review change unconfirmed. Check status; never retry automatically.", completionUnknown = true, failureKind = ToolFailureKind.UNKNOWN)
        }
    }
    companion object {
        const val STATUS = "halo_script_status"
        const val REVIEW = "halo_script_review"
        const val CANCEL = "halo_script_cancel"
        const val EDIT = "halo_script_edit"
        const val COPY = "halo_script_copy"
        const val EXPORT = "halo_script_export"
        private val sourceActions = setOf(EDIT, COPY, EXPORT)
        val names = setOf(STATUS, REVIEW, CANCEL) + sourceActions
        private val id = mapOf("type" to "string", "pattern" to WorkspaceActionIds.PATTERN)
        private val reviewId = mapOf("type" to "string", "pattern" to "^[a-f0-9-]{36}$")
        private val version = mapOf("type" to "string", "pattern" to "^[a-f0-9]{64}$")
        private fun obj(fields: Map<String, Any>, required: List<String> = fields.keys.toList()) = mapOf("type" to "object", "properties" to fields, "required" to required, "additionalProperties" to false)
        fun operability(name: String) = ToolOperability(version = 1, capabilityId = CapabilityId("host.saved_chats"), owner = "ScriptReviewOwner / active Room turn",
            operation = when (name) { REVIEW -> ToolOperation.CREATE; CANCEL, EDIT, COPY -> ToolOperation.EDIT; EXPORT -> ToolOperation.EXPORT; else -> ToolOperation.QUERY }, resultEncoding = ToolResultEncoding.JSON,
            resultSchema = obj(mapOf("schemaVersion" to mapOf("enum" to listOf(1)), "state" to mapOf("enum" to CommandOutcome.entries.map { it.name } + listOf("SOURCE_EDITED", "SOURCE_COPIED", "SOURCE_EXPORTED", "REVIEW_CLOSED", "NO_REVIEW", "IN_PROGRESS", "AWAITING_LOCAL_CONSENT")), "conversationId" to id, "turnId" to id, "sourceVersion" to version, "reviewId" to reviewId, "editVersion" to reviewId, "outputId" to id, "fileVersion" to mapOf("type" to "string", "maxLength" to 200), "bytes" to mapOf("type" to "integer", "maximum" to 32768), "qualified" to mapOf("type" to "boolean")), listOf("schemaVersion", "state", "conversationId", "turnId", "sourceVersion", "qualified") + (if (name in sourceActions) listOf("reviewId", "editVersion") else emptyList()) + (if (name == EXPORT) listOf("outputId", "fileVersion", "bytes") else emptyList())),
            sourceVersionArguments = if (name == STATUS) emptySet() else if (name in sourceActions) setOf("sourceVersion", "editVersion") else setOf("sourceVersion"), resultIdFields = setOf("conversationId", "turnId", "sourceVersion") + (if (name == EXPORT) setOf("outputId") else emptySet()),
            limitations = setOf("A review is volatile, not evidence of display or execution. Only the local user can consent to exact source and input."))
    }
}
