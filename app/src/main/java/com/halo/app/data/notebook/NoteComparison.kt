package com.halo.app.data.notebook

/** No attachment reads. A reference is compared as a block, never followed into another item. */
internal data class NoteVersion(
    val title: String, val blocks: List<NoteBlock>, val page: NotePageSettings,
) {
    constructor(note: NotebookDocument) : this(note.title, note.blocks, note.pageSettings)
}

internal enum class NoteDelta { ADDED, REMOVED, EDITED, MOVED, FORMATTING, REVIEW }

internal data class NoteDifference(val before: NoteBlock?, val after: NoteBlock?, val moved: Boolean = false) {
    val kind: NoteDelta
        get() = when {
            before == null -> NoteDelta.ADDED
            after == null -> NoteDelta.REMOVED
            before.text != after.text || before.checked != after.checked || before.language != after.language ||
                before.presentation.drawing != after.presentation.drawing || before.refObjectId != after.refObjectId -> NoteDelta.EDITED
            before.presentation.comments != after.presentation.comments || before.presentation.change != after.presentation.change ->
                NoteDelta.REVIEW
            moved && before.copy(position = 0) == after.copy(position = 0) -> NoteDelta.MOVED
            else -> NoteDelta.FORMATTING
        }
}

/** Align unchanged runs so a leading insertion never marks every following paragraph as edited.
 * Editor snapshots share stable IDs. Independent saved notes have unrelated IDs and align by content.
 * Dynamic programming stores one short per pair, capped at 2,001 × 2,001 by the document owner. */
internal class NoteComparison(
    val before: NoteVersion, val after: NoteVersion, sameNote: Boolean,
) {
    val titleChanged = before.title != after.title
    val pageChanged = before.page != after.page
    val changes: List<NoteDifference> = align(before.blocks, after.blocks, sameNote)
    val changed: Boolean get() = titleChanged || pageChanged || changes.isNotEmpty()

    private fun align(left: List<NoteBlock>, right: List<NoteBlock>, sameNote: Boolean): List<NoteDifference> {
        require(left.size <= DocumentReducer.MAX_BLOCKS && right.size <= DocumentReducer.MAX_BLOCKS)
        if (left == right) return emptyList()
        val leftIds = left.associateBy { it.id }
        val rightIds = right.associateBy { it.id }
        require(leftIds.size == left.size && rightIds.size == right.size)
        val symbols = HashMap<Any, Int>()
        fun code(block: NoteBlock): Int {
            val symbol: Any = if (sameNote) block.id else block.text to block.refObjectId
            return symbols.getOrPut(symbol) { symbols.size }
        }
        val a = IntArray(left.size) { code(left[it]) }
        val b = IntArray(right.size) { code(right[it]) }
        val width = b.size + 1
        val lengths = ShortArray((a.size + 1) * width)
        for (i in a.indices.reversed()) {
            val row = i * width
            for (j in b.indices.reversed()) {
                val at = row + j
                lengths[at] = if (a[i] == b[j]) (lengths[at + width + 1] + 1).toShort()
                    else maxOf(lengths[at + width], lengths[at + 1])
            }
        }
        var x = 0
        var y = 0
        val result = mutableListOf<NoteDifference>()
        fun addPair(prior: NoteBlock, next: NoteBlock, moved: Boolean) {
            if (moved || prior.copy(id = next.id, position = next.position) != next)
                result.add(NoteDifference(prior, next, moved))
        }
        while (x < a.size || y < b.size) {
            if (x < a.size && y < b.size && a[x] == b[y]) {
                addPair(left[x++], right[y++], false)
                continue
            }
            val from = x
            val to = y
            while (x < a.size || y < b.size) {
                if (x < a.size && y < b.size && a[x] == b[y]) break
                val at = x * width + y
                if (y == b.size || x < a.size && lengths[at + width] >= lengths[at + 1]) x++ else y++
            }
            if (sameNote) {
                for (i in from until x) {
                    if (left[i].id !in rightIds) result.add(NoteDifference(left[i], null))
                }
                for (j in to until y) {
                    val old = leftIds[right[j].id]
                    if (old == null) result.add(NoteDifference(null, right[j]))
                    else addPair(old, right[j], true)
                }
            } else {
                for (delta in 0 until maxOf(x - from, y - to)) {
                    val previous = if (from + delta < x) left[from + delta] else null
                    val current = if (to + delta < y) right[to + delta] else null
                    result.add(NoteDifference(previous, current))
                }
            }
        }
        return result
    }
}
