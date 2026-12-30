package com.halo.app.ui.screens.notebook

import com.halo.app.data.notebook.CanvasCardText
import com.halo.app.data.notebook.CanvasMoveUndo
import com.halo.app.data.notebook.CanvasUndoSnapshot
import com.halo.app.data.notebook.NotebookCanvasRepository
import kotlinx.coroutines.CancellationException

/**
 * Per-board session history. A continuous drag is one small entry even across multiple disk saves.
 * Snapshots are bounded both by count and by approximate retained size. The newest edit can always
 * be undone on its own. Data from a board is never written to preferences or the saved-state bundle.
 */
internal class CanvasHistory {
    private sealed interface Step {
        val cost: Long
        data class Board(val snapshot: CanvasUndoSnapshot) : Step {
            override val cost = snapshot.nodes.sumOf { 256L + it.text.length * 2L } +
                snapshot.edges.sumOf { 184L + (it.label?.length ?: 0) * 2L }
        }
        data class Text(val edit: CanvasCardText, val at: Long) : Step {
            override val cost = 192L + (edit.before.length + edit.after.length) * 2L
        }
        data class Move(val movement: CanvasMoveUndo) : Step {
            override val cost = 192L * movement.origin.size
        }
    }

    private val past = ArrayDeque<Step>()
    private val future = ArrayDeque<Step>()
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    val lastMove get() = (past.lastOrNull() as? Step.Move)?.movement

    fun clear() { past.clear(); future.clear() }

    private fun trim(recent: ArrayDeque<Step>) {
        val other = if (recent === past) future else past
        var cost = past.sumOf { it.cost } + future.sumOf { it.cost }
        while (past.size + future.size > 1 && (cost > 6L * 1024 * 1024 || past.size + future.size > 16)) {
            val oldest = if (recent.size > 1) recent else other
            cost -= oldest.removeFirst().cost
        }
    }

    fun record(snapshot: CanvasUndoSnapshot) {
        future.clear()
        past.addLast(Step.Board(snapshot))
        trim(past)
    }

    fun text(change: CanvasCardText, now: Long) {
        future.clear()
        val previous = (past.lastOrNull() as? Step.Text)?.takeIf {
            now - it.at in 0L..1200L && it.edit.id == change.id && it.edit.kind == change.kind &&
                it.edit.after == change.before
        }
        val combined = if (previous != null) {
            past.removeLast()
            change.copy(before = previous.edit.before)
        } else change
        if (combined.before != combined.after) past.addLast(Step.Text(combined, now))
        trim(past)
    }

    fun move(next: CanvasMoveUndo?, continuing: Boolean) {
        future.clear()
        if (continuing && lastMove != null) past.removeLast()
        if (next != null) past.addLast(Step.Move(next))
        trim(past)
    }

    /** Throws on a concurrent change, leaving the board untouched and invalidating stale history. */
    suspend fun exchange(repository: NotebookCanvasRepository, id: String, redo: Boolean): CanvasUndoSnapshot? {
        val from = if (redo) future else past
        val to = if (redo) past else future
        val step = from.lastOrNull() ?: return null
        try {
            val inverse = when (step) {
                is Step.Board -> Step.Board(repository.exchangeBoard(id, step.snapshot))
                is Step.Move, is Step.Text -> {
                    val before = from.getOrNull(from.lastIndex - 1) as? Step.Board
                    val rebound = if (step is Step.Move) repository.reverseMove(id, step.movement, before?.snapshot)
                        else repository.reverseCardText(id, (step as Step.Text).edit, before?.snapshot)
                    if (before != null) {
                        if (rebound != null) from[from.lastIndex - 1] = Step.Board(rebound)
                        else while (from.size > 1) from.removeFirst()
                    }
                    if (step is Step.Move) Step.Move(step.movement.copy(origin = step.movement.destination, destination = step.movement.origin))
                    else Step.Text((step as Step.Text).edit.reversed(), -2_000L)
                }
            }
            check(from.lastOrNull() === step) { "Canvas changed" }
            from.removeLast()
            to.addLast(inverse)
            trim(to)
            return (step as? Step.Board)?.snapshot
        } catch (e: CancellationException) { throw e }
        catch (e: IllegalStateException) {
            if (e.message?.startsWith("Canvas changed") == true) clear()
            throw e
        }
    }
}
