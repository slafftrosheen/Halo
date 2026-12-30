package com.halo.app.data.notebook

/** A change inside a pinned range must never widen it to a whole document search. */
data class NoteFindOptions(
    val matchCase: Boolean = false,
    val wholeWords: Boolean = false,
    val scope: DocumentSelection? = null,
    val source: String? = null,
) {
    fun current(blocks: List<NoteBlock>): Boolean {
        val pinned = scope ?: return true
        val block = blocks.singleOrNull { it.id == pinned.blockId && !it.isPendingDeletion() } ?: return false
        return block.text == source && pinned.normalized(block.text.length) == pinned && !pinned.isEmpty
    }
    fun clearScope() = copy(scope = null, source = null)
}

internal data class NoteReplaceResult(
    val blocks: List<NoteBlock>,
    val ranges: Map<DocumentSelection, DocumentSelection>,
)

object DocumentSearch {
    const val REVIEW_LIMIT = 20000

    private fun isWord(codePoint: Int) = Character.isLetterOrDigit(codePoint) || when (Character.getType(codePoint)) {
        Character.CONNECTOR_PUNCTUATION.toInt(), Character.NON_SPACING_MARK.toInt(),
        Character.COMBINING_SPACING_MARK.toInt(), Character.ENCLOSING_MARK.toInt() -> true
        else -> false
    }

    private fun String.boundary(index: Int) = index == 0 || index == length ||
        !(this[index - 1].isHighSurrogate() && this[index].isLowSurrogate())

    /** Case folding the entire source would change offsets in e.g. İstanbul. Always search the original text. */
    fun find(blocks: List<NoteBlock>, query: String, options: NoteFindOptions = NoteFindOptions(),
        limit: Int = Int.MAX_VALUE): List<DocumentSelection> {
        if (query.isEmpty() || !options.current(blocks) || limit <= 0) return emptyList()
        val hits = mutableListOf<DocumentSelection>()
        val scope = options.scope
        for (block in blocks) {
            if (block.isPendingDeletion() || scope != null && scope.blockId != block.id) continue
            val text = block.text
            var from = scope?.start ?: 0
            val last = (scope?.end ?: text.length) - query.length
            while (from <= last) {
                val index = text.indexOf(query, from, ignoreCase = !options.matchCase)
                if (index < 0 || index > last) break
                val end = index + query.length
                if (text.boundary(index) && text.boundary(end) && (!options.wholeWords ||
                        ((index == 0 || !isWord(text.codePointBefore(index))) &&
                        (end == text.length || !isWord(text.codePointAt(end)))))) {
                    hits += DocumentSelection(block.id, index, end)
                    if (hits.size == limit) return hits
                    from = end
                } else from = index + 1
            }
        }
        return hits
    }

    fun replaceAll(blocks: List<NoteBlock>, query: String, replacement: String): List<NoteBlock> =
        prepare(blocks, find(blocks, query, limit = REVIEW_LIMIT + 1), replacement)?.blocks ?: blocks

    /** Exact non-overlapping UTF-16 ranges obtained from find(), with one final string allocation per block. */
    internal fun prepare(blocks: List<NoteBlock>, hits: List<DocumentSelection>, value: String): NoteReplaceResult? {
        if (hits.size !in 1..REVIEW_LIMIT || value.length > 12000 || value.indices.any { i ->
                value[i].isHighSurrogate() && value.getOrNull(i + 1)?.isLowSurrogate() != true ||
                    value[i].isLowSurrogate() && value.getOrNull(i - 1)?.isHighSurrogate() != true
            }) return null
        val edits = hits.groupBy(DocumentSelection::blockId)
        val mapped = linkedMapOf<DocumentSelection, DocumentSelection>()
        var extra = 0L
        val updated = blocks.map { block ->
            val ranges = edits[block.id] ?: return@map block
            if (block.isPendingDeletion() || block.type == NoteBlockType.REFERENCE ||
                block.language?.startsWith("halo-") == true || block.refObjectId != null) return null
            val text = block.text
            val delta = ranges.size.toLong() * value.length - ranges.sumOf { (it.end - it.start).toLong() }
            extra += maxOf(0L, delta)
            if (extra > 1_000_000L || text.length + delta > maxOf(12000, text.length) &&
                (block.type != NoteBlockType.CODE || text.length + delta > 1_000_000L)) return null
            var from = 0
            val next = StringBuilder()
            for (hit in ranges) {
                if (hit.start < from || hit.end > text.length || hit.isEmpty ||
                    !text.boundary(hit.start) || !text.boundary(hit.end)) return null
                next.append(text, from, hit.start)
                mapped[hit] = hit.copy(start = next.length, end = next.length + value.length)
                next.append(value)
                from = hit.end
            }
            next.append(text, from, text.length)
            val result = next.toString()
            if (result == text) return@map block
            // A comment or font between two hits must continue to refer to the unchanged words in between.
            fun anchor(position: Int, end: Boolean): Int {
                val index = ranges.binarySearchBy(position) { it.start }
                if (index >= 0) return mapped.getValue(ranges[index]).start
                val previous = ranges.getOrNull(-index - 2) ?: return position
                val after = mapped.getValue(previous)
                if (position >= previous.end) return after.end + (position - previous.end)
                return if (end) after.end else after.start
            }
            val fonts = block.presentation.fonts.map {
                it.copy(start = anchor(it.start, false), end = anchor(it.end, true))
            }.filter { it.inRange(result.length) }
            val comments = block.presentation.comments.map {
                it.copy(start = anchor(it.start, false).coerceIn(0, result.length),
                    end = anchor(it.end, true).coerceIn(0, result.length))
            }
            block.copy(text = result, presentation = block.presentation.copy(fonts = fonts, comments = comments))
        }
        return if (mapped.size == hits.size) NoteReplaceResult(updated, mapped) else null
    }
}
