package com.halo.app.ui.screens.notebook

import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.data.notebook.canvasLockedIds

/** The preview and the request share this complete, bounded projection. Stable object IDs stay local. */
internal data class CanvasDraftInput(
    val action: String,
    val ids: List<String>,
    val links: List<String>,
    val text: String,
) {
    val rewrite: String? get() = ids.singleOrNull()?.takeIf { action == "Rewrite" }
    fun current(state: CanvasEditorUiState) = create(state, action, ids.toSet()) == this

    companion object {
        const val LIMIT = 12_000

        fun create(state: CanvasEditorUiState, action: String, scope: Set<String>): CanvasDraftInput? {
            if (scope.isEmpty() || action !in canvasAiActions) return null
            val nodes = state.nodes.filter { it.id in scope }
            if (nodes.size != scope.size) return null
            if (action == "Rewrite") {
                val card = nodes.singleOrNull() ?: return null
                if (!canvasRewriteIsAvailable(card.type, card.refObjectId != null, card.text) ||
                    card.id in canvasLockedIds(state.nodes, state.edges)) return null
                return CanvasDraftInput(action, listOf(card.id), emptyList(), card.text)
            }
            val numbers = nodes.mapIndexed { index, card -> card.id to index + 1 }.toMap()
            val source = buildString {
                nodes.forEachIndexed { index, card ->
                    val label = card.readableText()
                    if (label.length > LIMIT - length) return null
                    append(index + 1).append(". ").appendLine(label)
                }
                for (edge in state.edges) {
                    val from = numbers[edge.fromNodeId] ?: continue
                    val to = numbers[edge.toNodeId] ?: continue
                    val label = edge.label.orEmpty()
                    if (label.length > LIMIT - length) return null
                    append(from).append(" → ").append(to).append("  ").appendLine(label)
                }
                if (length > LIMIT) return null
            }
            return CanvasDraftInput(action, nodes.map { it.id }, nodes.mapNotNull { it.refObjectId }.distinct(), source)
        }
    }
}

internal fun CanvasEditorUiState.acceptsDraft(draft: CanvasAiDraft): Boolean {
    val id = draft.nodeId ?: return true
    val current = nodes.singleOrNull { it.id == id } ?: return false
    return current.type == CanvasNodeType.TEXT && current.refObjectId == null && current.text == draft.original &&
        id !in canvasLockedIds(nodes, edges)
}
