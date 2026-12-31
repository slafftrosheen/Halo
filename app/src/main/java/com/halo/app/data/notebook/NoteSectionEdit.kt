package com.halo.app.data.notebook

internal enum class NoteSectionAction { EARLIER, LATER, PROMOTE, DEMOTE, DUPLICATE }

internal data class NoteSectionEdit(
    val section: NotebookSectionTools.Section, val action: NoteSectionAction, val before: List<NoteBlock>,
    val after: List<NoteBlock>, val focusId: String,
) {
    val result get() = after.first { it.id == focusId }

    companion object {
        /** A chapter always carries its descendants, ordinary links, checklists and formatting.
         * Promoting a middle child places it AFTER the rest of its parent. This prevents silently
         * adopting the following siblings. Demotion needs a preceding sibling to be its new parent. */
        fun prepare(blocks: List<NoteBlock>, headingId: String, action: NoteSectionAction,
            newId: () -> String): NoteSectionEdit? {
            val sections = NotebookSectionTools.sections(blocks)
            val item = sections.firstOrNull { it.headingId == headingId } ?: return null
            val start = item.start
            val end = item.endExclusive
            val body = blocks.subList(start, end)
            if (body.any { it.isPendingDeletion() }) return null
            val previous = sections.lastOrNull { it.endExclusive == start && it.level == item.level }
            val next = sections.firstOrNull { it.start == end && it.level == item.level }
            val parent = sections.lastOrNull { it.start < start && it.endExclusive >= end && it.level < item.level }
            val result = blocks.toMutableList()
            var focus = item.headingId
            fun shift(delta: Int): List<NoteBlock> = body.map { block ->
                if (!block.type.isHeading) block
                else block.copy(type = block.type.withHeadingLevel(block.type.headingLevel + delta))
            }
            when (action) {
                NoteSectionAction.EARLIER -> {
                    if (previous == null || blocks.subList(previous.start, start).any { it.isPendingDeletion() }) return null
                    result.subList(start, end).clear()
                    result.addAll(previous.start, body)
                }
                NoteSectionAction.LATER -> {
                    if (next == null || blocks.subList(end, next.endExclusive).any { it.isPendingDeletion() }) return null
                    result.subList(start, end).clear()
                    result.addAll(next.endExclusive - body.size, body)
                }
                NoteSectionAction.DEMOTE -> {
                    if (previous == null || blocks[previous.start].isPendingDeletion() ||
                        body.any { it.type.headingLevel >= 3 }) return null
                    result.subList(start, end).clear()
                    result.addAll(start, shift(1))
                }
                NoteSectionAction.PROMOTE -> {
                    if (parent == null || parent.level + 1 != item.level ||
                        blocks.subList(parent.start, parent.endExclusive).any { it.isPendingDeletion() }) return null
                    result.subList(start, end).clear()
                    result.addAll(parent.endExclusive - body.size, shift(-1))
                }
                NoteSectionAction.DUPLICATE -> {
                    if (blocks.size + body.size > DocumentReducer.MAX_BLOCKS ||
                        body.sumOf { it.text.length.toLong() } > 500_000L) return null
                    val copied = body.map { block ->
                        block.copy(id = newId(), presentation = block.presentation.copy(comments = emptyList(), change = null))
                    }
                    focus = copied.first().id
                    result.addAll(end, copied)
                }
            }
            if (result.mapTo(hashSetOf()) { it.id }.size != result.size) return null
            val normalized = DocumentReducer.normalize(result)
            return NoteSectionEdit(item, action, blocks, normalized, focus)
        }
    }
}
