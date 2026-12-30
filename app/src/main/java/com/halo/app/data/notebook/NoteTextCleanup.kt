package com.halo.app.data.notebook

import com.halo.app.cross.TextPass
import com.halo.app.cross.cleanExcerpt
import java.util.Locale

internal enum class NoteCleanup { CLEAN, JOIN, UNIQUE, SORT, UPPER, LOWER }

internal fun NoteBlock.canCleanText() = !isPendingDeletion() && refObjectId == null &&
    type !in setOf(NoteBlockType.DIVIDER, NoteBlockType.REFERENCE, NoteBlockType.CODE) &&
    text.length in 1..12000 && text.isNotBlank()

/** Exact UTF-16 offsets are shared with the saved-block tool and Android TextFieldValue. */
internal fun NoteBlock.cleanup(range: DocumentSelection, kind: NoteCleanup): InlineEdit? {
    if (!canCleanText() || range.blockId != id || range.isEmpty || range.normalized(text.length) != range) return null
    fun boundary(i: Int) = i == 0 || i == text.length || !(text[i - 1].isHighSurrogate() && text[i].isLowSurrogate())
    if (!boundary(range.start) || !boundary(range.end)) return null
    val original = text.substring(range.start, range.end)
    if (original.isBlank()) return null
    val core = when (kind) {
        NoteCleanup.UPPER -> original.uppercase(Locale.ROOT)
        NoteCleanup.LOWER -> original.lowercase(Locale.ROOT)
        NoteCleanup.CLEAN -> cleanExcerpt(original, TextPass.CLEAN).result
        NoteCleanup.JOIN -> cleanExcerpt(original, TextPass.CLEAN).result.replace('\n', ' ')
        NoteCleanup.UNIQUE -> cleanExcerpt(original, TextPass.UNIQUE).result
        NoteCleanup.SORT -> cleanExcerpt(original, TextPass.SORT).result
    }
    // A selected leading/trailing space may be the only separator between two words.
    val replacement = if (kind == NoteCleanup.LOWER || kind == NoteCleanup.UPPER) core else buildString {
        if (range.start > 0) append(original.takeWhile(Char::isWhitespace))
        append(core)
        if (range.end < text.length) append(original.takeLastWhile(Char::isWhitespace))
    }
    val next = text.replaceRange(range.start, range.end, replacement)
    if (next.length > 12000 || next.isBlank()) return null
    return InlineEdit(next, range.copy(end = range.start + replacement.length))
}

internal data class NotePassage(val noteId: String, val revision: Long, val block: NoteBlock, val range: DocumentSelection) {
    val text: String
    init {
        require(block.id == range.blockId && range.normalized(block.text.length) == range && !range.isEmpty)
        require(!block.isPendingDeletion() && block.refObjectId == null &&
            block.type !in setOf(NoteBlockType.DIVIDER, NoteBlockType.REFERENCE) && block.language?.startsWith("halo-") != true)
        val raw = block.text
        require(listOf(range.start, range.end).none { i ->
            i > 0 && i < raw.length && raw[i - 1].isHighSurrogate() && raw[i].isLowSurrogate()
        })
        text = raw.substring(range.start, range.end)
        require(text.isNotBlank() && text.length <= 8000)
    }
}

internal data class CanvasPassageReceipt(
    val canvasId: String, val canvasVersion: String, val nodeId: String, val sourceNodeId: String,
)
