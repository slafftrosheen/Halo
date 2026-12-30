package com.halo.app.ui.screens.notebook

import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.WorkspaceTextFormat

/** The two documents have no trusted common ancestor. Every content difference needs a decision. */
internal class NoteMerge(val preview: NoteConflictPreview) {
    private val saved = preview.conflict.storedBlocks
    private val local = preview.mine
    private fun structured(blocks: List<NoteBlock>, index: Map<String, NoteBlock>): Boolean {
        if (index.size != blocks.size || index.keys.any { it.isBlank() }) return false
        return blocks.singleOrNull()?.let { it.type == NoteBlockType.CODE &&
            WorkspaceTextFormat.fromLanguage(it.language) != null } != true
    }

    val differences = preview.changes.filter { id ->
        preview.local[id]?.withPosition(0) != preview.saved[id]?.withPosition(0)
    }
    val available = preview.source == null && preview.conflict.storedPage != null &&
        structured(saved, preview.saved) && structured(local, preview.local) &&
        (differences.isNotEmpty() || saved != local || preview.page != preview.conflict.storedPage)

    /** Unmatched runs precede their next shared neighbour. Trailing runs follow the last shared one. */
    private fun ordered(base: List<NoteBlock>, other: List<NoteBlock>): List<String> {
        val ids = base.mapTo(hashSetOf()) { it.id }
        val before = mutableMapOf<String, List<String>>()
        var after: String? = null
        var pending = mutableListOf<String>()
        for (block in other) {
            if (block.id !in ids) pending.add(block.id) else {
                if (pending.isNotEmpty()) before[block.id] = pending
                pending = mutableListOf()
                after = block.id
            }
        }
        return buildList {
            for (block in base) {
                addAll(before[block.id].orEmpty())
                add(block.id)
                if (block.id == after) addAll(pending)
            }
            if (after == null) addAll(pending)
        }
    }

    fun combine(localLayout: Boolean, decisions: Map<String, Boolean>): NoteMergeResult? {
        if (!available || decisions.size != differences.size || !decisions.keys.containsAll(differences)) return null
        val order = if (localLayout) ordered(local, saved) else ordered(saved, local)
        val chosen = order.mapNotNull { id ->
            if (decisions[id] ?: localLayout) preview.local[id] else preview.saved[id]
        }.mapIndexed { position, block -> block.withPosition(position) }
        if (chosen.isEmpty() || chosen.size > DocumentReducer.MAX_BLOCKS ||
            DocumentReducer.normalize(chosen) != chosen) return null
        val title = if (localLayout) preview.title else preview.conflict.storedTitle
        val base = if (localLayout) local else saved
        val projected = title.isBlank() || title == NotebookDocumentCodec.deriveTitle(base)
        val finalTitle = if (projected) NotebookDocumentCodec.deriveTitle(chosen) else title.trim().take(120)
        return NoteMergeResult(chosen, finalTitle, if (localLayout) preview.page else preview.conflict.storedPage ?: return null)
    }
}

internal data class NoteMergeResult(val blocks: List<NoteBlock>, val title: String, val page: NotePageSettings)

internal data class NoteMergePlan(
    val preview: NoteConflictPreview, val localLayout: Boolean, val decisions: Map<String, Boolean>,
) {
    fun reviewed(current: NoteEditorUiState): NoteMergeResult? {
        if (!preview.matches(current) || current.sourceDirty || current.selection != preview.anchor) return null
        return NoteMerge(preview).combine(localLayout, decisions)
    }
}
