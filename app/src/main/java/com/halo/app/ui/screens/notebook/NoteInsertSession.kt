package com.halo.app.ui.screens.notebook

import androidx.compose.runtime.mutableStateOf
import com.halo.app.data.notebook.NoteBlock
import com.halo.app.data.notebook.NotePageSettings
import com.halo.app.data.notebook.WorkspaceObject
import com.halo.app.data.notebook.isPendingDeletion

/** Hold the actual immutable input while a picker is away. An autosave of this same draft is fine. */
internal class NoteInsertTarget(
    state: NoteEditorUiState,
    private val sequence: Long,
    val after: String? = state.selection?.blockId ?: state.blocks.lastOrNull()?.id,
) {
    private val blocks: List<NoteBlock> = state.blocks
    private val page: NotePageSettings = state.pageSettings
    private val revision = state.revision
    private val autosaving = state.status == SaveStatus.SAVING

    fun accepts(state: NoteEditorUiState, editSequence: Long): Boolean =
        state.canReplaceMatches && state.recoveryCandidate == null && state.status != SaveStatus.FAILED &&
            sequence == editSequence && (revision == state.revision ||
            (autosaving && state.status == SaveStatus.SAVED && state.revision == revision + 1)) &&
            blocks == state.blocks && page == state.pageSettings &&
            (after == null || blocks.any { it.id == after && !it.isPendingDeletion() })
}

/** Retained by this note's view model. Ink and block snapshots must never go in the Activity bundle. */
internal class NoteInsertSession {
    val reference = mutableStateOf<NoteInsertTarget?>(null)
    val relink = mutableStateOf<String?>(null)
    val image = mutableStateOf<NoteInsertTarget?>(null)
    val scan = mutableStateOf<NoteInsertTarget?>(null)
    val importing = mutableStateOf(false)
    val scanReview = mutableStateOf<NoteScanDraft?>(null)
    val feedback = mutableStateOf<Int?>(null)
    val drawing = mutableStateOf<NoteInsertTarget?>(null)
    val existingDrawing = mutableStateOf<NoteInsertTarget?>(null)
    val drawingBoard = mutableStateOf<WorkspaceObject?>(null)
    val saving = mutableStateOf(false)
    val failed = mutableStateOf(false)
    var sheets: List<String> = emptyList()
    val review = mutableStateOf(false)
    val separateFailed = mutableStateOf(false)
    val saved = mutableStateOf<Pair<String, String>?>(null)

    fun clearDrawing() {
        review.value = false
        separateFailed.value = false
        drawing.value = null
        existingDrawing.value = null
        drawingBoard.value = null
        failed.value = false
        sheets = emptyList()
    }
}
