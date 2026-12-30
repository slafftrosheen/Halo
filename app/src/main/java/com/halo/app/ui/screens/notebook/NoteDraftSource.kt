package com.halo.app.ui.screens.notebook

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.halo.app.data.notebook.DocumentCommand
import com.halo.app.data.notebook.DocumentOperation
import com.halo.app.data.notebook.DocumentReducer
import com.halo.app.data.notebook.DocumentSelection
import com.halo.app.data.notebook.NoteBlock
import com.halo.app.data.notebook.NoteBlockType
import com.halo.app.data.notebook.ProposalPlacement
import com.halo.app.data.notebook.WorkspaceLifecycle
import com.halo.app.data.notebook.isPendingDeletion
import com.halo.app.data.workspace.WorkspaceTextFormat

internal val DocumentOperation.needsPassage: Boolean
    get() = placement == ProposalPlacement.REPLACE_SELECTION ||
        this == DocumentOperation.EXPLAIN || this == DocumentOperation.TRANSLATE

private fun NoteBlock.canSupplyDraft() = refObjectId == null && !isPendingDeletion() &&
    presentation.drawing == null && type != NoteBlockType.DIVIDER && type != NoteBlockType.REFERENCE

internal fun NoteEditorUiState.draftRange(): DocumentSelection? {
    val selected = selection ?: return null
    val block = blocks.singleOrNull { it.id == selected.blockId && it.canSupplyDraft() } ?: return null
    val text = block.text
    fun boundary(i: Int) = i in 0..text.length &&
        (i == 0 || i == text.length || !(text[i - 1].isHighSurrogate() && text[i].isLowSurrogate()))
    if (!boundary(selected.start) || !boundary(selected.end)) return null
    val range = selected.normalized(text.length)
    return range.takeIf { it.end - it.start in 1..NoteDraftSource.LIMIT &&
        text.substring(it.start, it.end).isNotBlank() }
}

/** A prompt owns its exact revision, in-memory edit and UTF-16 boundaries until review ends. */
internal class NoteDraftSource private constructor(
    private val saved: NoteEditorUiState,
    private val edit: Long,
    val operation: DocumentOperation,
    val text: String,
    val anchor: String?,
    val range: DocumentSelection?,
) {
    val revision = saved.revision
    private val literal = saved.blocks.singleOrNull()?.takeIf {
        it.type == NoteBlockType.CODE && WorkspaceTextFormat.fromLanguage(it.language) != null
    }
    val placement = when {
        operation.placement == ProposalPlacement.REPLACE_SELECTION -> ProposalPlacement.REPLACE_SELECTION
        literal != null || anchor == null -> ProposalPlacement.APPEND_AT_END
        else -> operation.placement
    }

    fun current(state: NoteEditorUiState, sequence: Long): Boolean =
        state.isEditable && state.lifecycle == WorkspaceLifecycle.ACTIVE && state.status == SaveStatus.SAVED &&
            state.conflict == null && !state.recoveryPending && state.recoveryCandidate == null &&
            revision == state.revision && sequence == edit && saved.blocks == state.blocks &&
            saved.title == state.title && saved.pageSettings == state.pageSettings && saved.selection == state.selection

    fun command(content: String): DocumentCommand? {
        if (content.isBlank() || content.length > LIMIT) return null
        if (placement == ProposalPlacement.REPLACE_SELECTION) {
            val selection = range ?: return null
            val block = saved.blocks.singleOrNull { it.id == selection.blockId } ?: return null
            val next = block.text.replaceRange(selection.start, selection.end, content)
            if (next.length > LIMIT || next == block.text) return null
            return DocumentCommand.SetText(block.id, next)
        }
        if (literal != null) {
            val separator = if (literal.text.isEmpty() || literal.text.endsWith('\n')) "" else "\n"
            val next = literal.text + separator + content
            if (next.length > LIMIT) return null
            return DocumentCommand.SetText(literal.id, next)
        }
        if (saved.blocks.size >= DocumentReducer.MAX_BLOCKS) return null
        val after = if (placement == ProposalPlacement.APPEND_AT_END) saved.blocks.lastOrNull()?.id else anchor
        return DocumentCommand.InsertBlock(after, NoteBlockType.PARAGRAPH, content)
    }

    companion object {
        const val LIMIT = 12_000

        fun capture(state: NoteEditorUiState, sequence: Long, operation: DocumentOperation): NoteDraftSource? {
            val selected = state.selection
            val range = state.draftRange()
            // Never widen an invalid selection into permission to send the entire note.
            if (range == null && (operation.needsPassage || selected != null && selected.start != selected.end)) return null
            val anchor = selected?.blockId?.also { id ->
                if (state.blocks.none { it.id == id && it.canSupplyDraft() }) return null
            }
            val text = if (range != null) {
                state.blocks.first { it.id == range.blockId }.text.substring(range.start, range.end)
            } else buildString {
                for (block in state.blocks) {
                    if (!block.canSupplyDraft() || block.text.isBlank()) continue
                    if (isNotEmpty()) append("\n\n")
                    if (block.text.length > LIMIT - length) return null
                    append(block.text)
                }
            }
            if (text.isBlank()) return null
            return NoteDraftSource(state.copy(proposal = null), sequence, operation, text, anchor, range)
                .takeIf { it.current(state, sequence) }
        }
    }
}

/** Never place note contents, model outputs or selection snapshots in a saved-state bundle. */
internal class NoteAssistanceSession {
    var localOnly by mutableStateOf(false)
    var credit by mutableStateOf<EditorDraftCredit?>(null)
    var source by mutableStateOf<NoteDraftSource?>(null)
    var visible by mutableStateOf(false)
    var saving by mutableStateOf(false)
    var error by mutableStateOf<Int?>(null)

    fun close() {
        credit = null
        source = null
        visible = false
        error = null
    }
}
