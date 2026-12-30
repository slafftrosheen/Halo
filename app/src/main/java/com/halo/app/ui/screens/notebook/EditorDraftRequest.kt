package com.halo.app.ui.screens.notebook

import com.halo.app.R
import com.halo.app.data.search.WorkspaceLocalContentSearch
import com.halo.sdk.provider.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class EditorDraftCredit(val provider: String, val model: String, val local: Boolean)
internal data class EditorDraftAnswer(val text: String, val credit: EditorDraftCredit)

internal class DraftUnavailable(val reason: Int) : Exception()

/** One request boundary for plain editor text. No tools, attachment lookup or chat token broadcast. */
internal suspend fun requestEditorDraft(
    router: AiProviderRouter,
    prompt: String,
    sources: List<String>,
    cloud: () -> Boolean,
    permits: suspend (String, Boolean) -> Boolean,
    current: () -> Boolean,
): EditorDraftAnswer {
    val permission = R.string.editor_ai_permission
    val policy = router.remoteDispatchRevision
    val settings = router.configurationRevision
    if (sources.isEmpty() || !WorkspaceLocalContentSearch.safe(prompt) || !sources.all { permits(it, true) }) {
        throw DraftUnavailable(permission)
    }
    val request = AiRequest(text = prompt, toolUseMode = ToolUseMode.NONE, publishStreamingTokens = false)
    val workload = AiWorkloadSpec(
        kind = AiWorkloadKind.DOCUMENT_CONTEXT, requiredCapabilities = setOf(AiCapability.TEXT),
        allowRemote = cloud() && sources.all { permits(it, false) }, allowFallback = false,
    )
    val target = router.resolveExecutionTarget(request, workload)
    val local = target.model.executionLocation == AiExecutionLocation.ON_DEVICE && target.provider.isLocal
    suspend fun verify() {
        if ((!local && (!workload.allowRemote || !cloud())) || !sources.all { permits(it, local) } ||
            policy != router.remoteDispatchRevision || settings != router.configurationRevision) {
            throw DraftUnavailable(permission)
        }
        currentCoroutineContext().ensureActive()
    }
    verify()
    if (!current()) throw DraftUnavailable(R.string.editor_ai_not_ready)
    val selected = AiModelRef(target.providerId, target.modelId)
    val result = router.execute(
        request, workload.copy(pinnedTarget = selected, allowRemote = !local && workload.allowRemote),
        AiContext(remoteDataCategories = setOf(RemoteDataCategory.TEXT, RemoteDataCategory.WORKSPACE)),
    )
    verify()
    val content = result.text.trim()
    if (content.length > 40_000 || result.finishReason?.lowercase() in setOf("length", "max_tokens", "max_output_tokens")) {
        throw DraftUnavailable(R.string.editor_ai_try_shorter)
    }
    if (result.toolCalls.isNotEmpty() || content.isBlank() || result.providerId != target.providerId) {
        throw DraftUnavailable(R.string.editor_ai_failed)
    }
    return EditorDraftAnswer(content,
        EditorDraftCredit(target.providerId, result.resolvedModelId ?: target.modelId, local))
}
