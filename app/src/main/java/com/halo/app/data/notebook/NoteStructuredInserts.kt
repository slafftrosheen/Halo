package com.halo.app.data.notebook

/** Ordinary editable blocks. Footnotes use portable Markdown and contents is an explicit snapshot. */
internal enum class NoteInsertKind { FOOTNOTE, EQUATION, CONTENTS }

internal data class NoteInsertion(
    val blocks: List<NoteBlock>, val anchor: String, val offset: Int,
    val marker: String?, val body: String, val kind: NoteInsertKind,
) {
    val anchoredText = marker?.let { token ->
        val text = blocks.first { it.id == anchor }.text
        text.replaceRange(offset, offset, token)
    }

    fun command(newId: () -> String): DocumentCommand {
        val edited = anchoredText?.let { text ->
            DocumentReducer.apply(blocks, DocumentCommand.SetText(anchor, text), newId).blocks
        } ?: blocks
        val after = if (marker != null) null else anchor
        val inserted = DocumentReducer.apply(edited, DocumentCommand.InsertBlock(after, NoteBlockType.PARAGRAPH, body), newId)
        require(inserted.blocks.size == blocks.size + 1)
        return DocumentCommand.ReplaceAll(inserted.blocks)
    }
}

internal fun noteInsertion(
    blocks: List<NoteBlock>, anchor: String, offset: Int, kind: NoteInsertKind, value: String,
): NoteInsertion? {
    if (blocks.size >= DocumentReducer.MAX_BLOCKS) return null
    val current = blocks.firstOrNull { it.id == anchor && !it.isPendingDeletion() } ?: return null
    if (offset !in 0..current.text.length || (offset > 0 && offset < current.text.length &&
        current.text[offset - 1].isHighSurrogate() && current.text[offset].isLowSurrogate())) return null
    val input = value.trim()
    if (input.length > 2000 || input.contains('\u0000')) return null
    var marker: String? = null
    val body = when (kind) {
        NoteInsertKind.FOOTNOTE -> {
            if (input.isEmpty() || current.refObjectId != null ||
                current.type in setOf(NoteBlockType.CODE, NoteBlockType.REFERENCE, NoteBlockType.DIVIDER)) return null
            val pattern = Regex("""\[\^(\d{1,5})]""")
            val taken = blocks.flatMap { block -> pattern.findAll(block.text).map { it.groupValues[1].toInt() } }.toSet()
            val n = (1..99999).firstOrNull { it !in taken } ?: return null
            marker = "[^$n]"
            if (current.text.length + marker.length > 12000) return null
            "$marker: " + input.lines().joinToString("\n    ")
        }
        NoteInsertKind.EQUATION -> input.takeIf { it.isNotEmpty() } ?: return null
        NoteInsertKind.CONTENTS -> {
            if (input.isNotEmpty()) return null
            val entries = blocks.filter { it.type.isHeading && it.text.isNotBlank() && !it.isPendingDeletion() }
            if (entries.isEmpty()) return null
            val levels = IntArray(3)
            val root = entries.minOf { it.type.headingLevel }
            val list = StringBuilder()
            for (heading in entries) {
                val depth = heading.type.headingLevel - root
                levels[depth]++
                for (i in depth + 1..2) levels[i] = 0
                if (list.isNotEmpty()) list.append('\n')
                val number = levels.take(depth + 1).filter { it > 0 }.joinToString(".")
                list.append("  ".repeat(depth)).append(number).append("  ").append(heading.text.lines().joinToString(" ").trim())
                if (list.length > 12000) return null
            }
            list.toString()
        }
    }
    return NoteInsertion(blocks, anchor, offset, marker, body, kind)
}
