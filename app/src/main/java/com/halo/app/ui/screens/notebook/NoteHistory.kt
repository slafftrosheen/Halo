package com.halo.app.ui.screens.notebook

import androidx.compose.runtime.*
import com.halo.app.data.notebook.*

/** A session checkpoint is an immutable reference to existing editor blocks. It is never a new file. */
internal data class NoteEditState(
    val blocks: List<NoteBlock>, val pageSettings: NotePageSettings, val selection: DocumentSelection?,
    val title: String, val recordedAt: Long = System.currentTimeMillis(),
) {
    val version: NoteVersion get() = NoteVersion(title, blocks, pageSettings)
}

internal fun NoteEditorUiState.editState() = NoteEditState(blocks, pageSettings, selection, title)
internal val NoteEditorUiState.canCompare: Boolean
    get() = canReplaceMatches && lifecycle == WorkspaceLifecycle.ACTIVE && status == SaveStatus.SAVED &&
        recoveryCandidate == null && !sourceDirty && blocks.isNotEmpty()

internal class NoteHistoryReview(
    state: NoteEditorUiState, private val sequence: Long,
    val history: List<NoteEditState>, val mark: NoteEditState?,
) {
    val current = state.editState()
    private val revision = state.revision
    var index by mutableIntStateOf(if (mark != null) -1 else 0)
    var other by mutableStateOf(false)
    var otherId by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var restore by mutableStateOf(false)
    var selected by mutableStateOf(emptySet<String>())

    fun choose(next: Int) {
        if (next == index) return
        index = next
        selected = emptySet()
        restore = false
    }

    val earlier: NoteEditState? get() = if (index < 0) mark else history.getOrNull(index)

    fun current(state: NoteEditorUiState, editSequence: Long): Boolean =
        state.canCompare && revision == state.revision && sequence == editSequence &&
            current.title == state.title && current.blocks == state.blocks && current.pageSettings == state.pageSettings

    /** Partial restore only replaces explicitly selected blocks that still have the same identity.
     * Deletions, insertions and order changes require the separate full-restore confirmation. */
    fun restored(): NoteEditState? {
        val old = earlier ?: return null
        if (other || old.version == current.version) return null
        if (selected.isEmpty()) return old
        val byId = old.blocks.associateBy { it.id }
        var count = 0
        val next = current.blocks.map { block ->
            if (block.id !in selected) block else {
                val previous = byId[block.id]?.withPosition(block.position) ?: return null
                if (previous == block) return null
                count++
                previous
            }
        }
        if (count != selected.size || DocumentReducer.normalize(next) != next) return null
        val title = if (current.title == NotebookDocumentCodec.deriveTitle(current.blocks))
            NotebookDocumentCodec.deriveTitle(next) else current.title
        return current.copy(title = title, blocks = next)
    }
}

/** Only adjacent individual keystrokes share an Undo step. Paste, dictation and format commands are barriers. */
internal class NoteTypingRun {
    private var lastId: String? = null
    private var lastSequence = -1L
    private var lastTime = 0L
    private var lastPosition = -1
    private var removing = false

    fun reset() { lastId = null }

    fun continues(block: NoteBlock, next: String, sequence: Long, now: Long): Boolean {
        val previous = block.text
        val cut = previous.length > next.length
        val shorter = if (cut) next else previous
        val longer = if (cut) previous else next
        val length = longer.length - shorter.length
        if (length !in 1..2) { reset(); return false }
        var at = 0
        while (at < shorter.length && shorter[at] == longer[at]) at++
        if (!longer.regionMatches(at + length, shorter, at, shorter.length - at) ||
            longer[at] == '\n' || longer[at] == '\r' || Character.charCount(Character.codePointAt(longer, at)) != length) {
            reset()
            return false
        }
        val joins = lastId == block.id && sequence == lastSequence + 1 && now - lastTime in 0L..1_100L &&
            cut == removing && if (cut) at == lastPosition || at + length == lastPosition else at == lastPosition
        lastId = block.id
        lastSequence = sequence
        lastPosition = if (cut) at else at + length
        removing = cut
        lastTime = now
        return joins
    }
}
