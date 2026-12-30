package com.halo.app.ui.screens.home

import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.halo.app.wasm.ProjectStore

internal const val SOURCE_LIMIT = 32768
private const val OPEN_LIMIT = 12

internal fun sourceBytes(text: String): Int? {
    if (text.length > SOURCE_LIMIT || '\u0000' in text) return null
    return runCatching { text.encodeToByteArray(throwOnInvalidSequence = true).size }.getOrNull()
}

/** Ephemeral buffers live only as long as the authenticated project desk. Never save sources in navigation state. */
@Stable
internal class ProjectBuffer(initial: ProjectStore.Document) {
    var base by mutableStateOf(initial)
        private set
    var edit by mutableStateOf(TextFieldValue(initial.text))
        private set
    val dirty get() = edit.text != base.text
    val scroll = androidx.compose.foundation.ScrollState(0)
    var highlight by mutableStateOf<Boolean?>(null)
    var focusRequest by mutableStateOf(false)
    private val undo = mutableStateListOf<TextFieldValue>()
    private val redo = mutableStateListOf<TextFieldValue>()
    val canUndo get() = undo.isNotEmpty()
    val canRedo get() = redo.isNotEmpty()
    private var lastChange = 0L

    fun set(next: TextFieldValue, typing: Boolean = false) {
        if (next.text.length > SOURCE_LIMIT + 1 && next.text.length >= edit.text.length) return
        if (next.text != edit.text) {
            val now = System.nanoTime()
            val merge = typing && lastChange != 0L && now - lastChange in 0..650_000_000L &&
                kotlin.math.abs(next.text.length - edit.text.length) == 1 && edit.selection.collapsed &&
                next.selection.collapsed && kotlin.math.abs(edit.selection.start - next.selection.start) <= 1
            if (!merge || undo.isEmpty()) {
                if (undo.size >= 24) undo.removeAt(0)
                undo.add(edit.copy(composition = null))
            }
            lastChange = if (typing) now else 0L
            redo.clear()
        } else if (edit.selection != next.selection) lastChange = 0L
        edit = next
    }

    fun undo() {
        if (undo.isEmpty()) return
        redo.add(edit.copy(composition = null))
        edit = undo.removeAt(undo.lastIndex)
        lastChange = 0
    }

    fun redo() {
        if (redo.isEmpty()) return
        undo.add(edit.copy(composition = null))
        edit = redo.removeAt(redo.lastIndex)
        lastChange = 0
    }

    fun saved(doc: ProjectStore.Document) {
        require(doc.path == base.path && doc.folder.directory == base.folder.directory && doc.text == edit.text)
        base = doc
        lastChange = 0
    }
}

@Stable
internal class ProjectBuffers {
    var indent by mutableStateOf(true)
    var pairs by mutableStateOf(true)
    val tabs = mutableStateListOf<ProjectBuffer>()
    var active by mutableStateOf<ProjectBuffer?>(null)
        private set
    val changed get() = tabs.filter { it.dirty }
    fun canOpen(path: String) = tabs.size < OPEN_LIMIT || tabs.any { !it.dirty || it.base.path == path }
    fun show(buffer: ProjectBuffer) {
        require(buffer in tabs)
        active = buffer
    }
    fun open(doc: ProjectStore.Document, focus: TextRange? = null): ProjectBuffer {
        val existing = tabs.firstOrNull { it.base.path == doc.path }
        val buffer = if (existing != null && existing.base.text == doc.text) existing else {
            check(existing?.dirty != true)
            if (existing != null) tabs.remove(existing)
            if (tabs.size == OPEN_LIMIT) tabs.remove(tabs.first { !it.dirty })
            ProjectBuffer(doc).also { tabs.add(it) }
        }
        active = buffer
        if (focus != null && !buffer.dirty) buffer.set(buffer.edit.copy(selection = focus, composition = null))
        return buffer
    }
    fun close(buffer: ProjectBuffer) {
        require(!buffer.dirty)
        val index = tabs.indexOf(buffer)
        if (index < 0) return
        tabs.removeAt(index)
        if (active == buffer) active = tabs.getOrNull(index) ?: tabs.lastOrNull()
    }
    /** A branch switch can replace the whole working tree. Retain positions only for byte-identical sources. */
    fun refresh(fresh: List<ProjectStore.Document>) {
        require(changed.isEmpty())
        val sources = fresh.associateBy { it.path }
        tabs.toList().forEach { tab ->
            val file = sources[tab.base.path]
            if (file == null || file.text != tab.base.text) close(tab) else tab.saved(file)
        }
    }
}

internal fun TextFieldValue.insertCode(value: String): TextFieldValue {
    val result = text.replaceRange(selection.min, selection.max, value)
    return TextFieldValue(result, TextRange(selection.min + value.length))
}

internal enum class ProjectLineEdit { INDENT, OUTDENT, COMMENT }

internal fun TextFieldValue.editLines(action: ProjectLineEdit, comment: String = "//"): TextFieldValue {
    val start = text.lastIndexOf('\n', selection.min - 1) + 1
    val last = (selection.max - if (selection.collapsed) 0 else 1).coerceAtLeast(start)
    val end = text.indexOf('\n', last).takeIf { it >= 0 } ?: text.length
    val lines = text.substring(start, end).split('\n')
    val uncomment = lines.filter(String::isNotBlank).all { it.trimStart().startsWith(comment) }
    val result = lines.joinToString("\n") { line ->
        when (action) {
            ProjectLineEdit.INDENT -> "    $line"
            ProjectLineEdit.OUTDENT -> if (line.startsWith('\t')) line.drop(1)
                else line.drop(line.take(4).takeWhile { it == ' ' }.length)
            ProjectLineEdit.COMMENT -> {
                val at = line.indexOfFirst { !it.isWhitespace() }
                when {
                    at < 0 -> line
                    uncomment -> line.take(at) + line.drop(at + comment.length).removePrefix(" ")
                    else -> line.take(at) + comment + " " + line.drop(at)
                }
            }
        }
    }
    val range = if (!selection.collapsed) TextRange(start, start + result.length)
        else TextRange((selection.start + result.length - (end - start)).coerceIn(start, start + result.length))
    return TextFieldValue(text.replaceRange(start, end, result), range)
}

internal fun projectLineAt(text: String, line: Int): TextRange? {
    if (line !in 1..text.length + 1) return null
    var offset = 0
    repeat(line - 1) {
        offset = text.indexOf('\n', offset) + 1
        if (offset == 0) return null
    }
    val end = text.indexOf('\n', offset).takeIf { it >= 0 } ?: text.length
    return TextRange(offset, if (end > offset && text[end - 1] == '\r') end - 1 else end)
}

internal fun projectOccurrences(value: String, query: String, exact: Boolean): List<Int> {
    if (query.isEmpty()) return emptyList()
    val found = mutableListOf<Int>()
    var at = 0
    while (at < value.length) {
        val next = value.indexOf(query, at, ignoreCase = !exact)
        if (next < 0) break
        found += next
        at = next + query.length
    }
    return found
}

internal fun projectReplacement(source: String, query: String, replace: String, positions: List<Int>): TextFieldValue? {
    if (query.isEmpty() || positions.isEmpty() ||
        source.length + positions.size.toLong() * (replace.length - query.length) > SOURCE_LIMIT) return null
    val text = buildString {
        var offset = 0
        for (start in positions) {
            if (start < offset || !source.regionMatches(start, query, 0, query.length, true)) return null
            append(source, offset, start)
            append(replace)
            offset = start + query.length
        }
        append(source, offset, source.length)
    }
    if ((sourceBytes(text) ?: Int.MAX_VALUE) > SOURCE_LIMIT) return null
    return TextFieldValue(text, TextRange(positions.first(), positions.first() + replace.length))
}

/** Preserve the source file's line convention and the current indentation for a typed newline. */
internal fun TextFieldValue.withProjectIndent(next: TextFieldValue, extension: String): TextFieldValue {
    if (composition != null || next.composition != null || !selection.collapsed || !next.selection.collapsed ||
        next.text.length != text.length + 1 || next.selection.start != selection.start + 1 ||
        next.text.getOrNull(selection.start) != '\n' || next.text.removeRange(selection.start, selection.start + 1) != text)
        return next
    val start = text.lastIndexOf('\n', selection.start - 1) + 1
    val line = text.substring(start, selection.start)
    val indent = line.takeWhile { it == ' ' || it == '\t' }.take(256)
    val more = line.trimEnd().let { it.endsWith('{') || it.endsWith('[') || it.endsWith('(') ||
        extension == "py" && it.endsWith(':') }
    val step = if (indent.startsWith('\t') || extension == "go") "\t"
        else if (extension in setOf("js", "ts", "tsx", "jsx", "html", "css", "json", "yaml", "yml")) "  "
        else "    "
    val breakAt = text.indexOf('\n')
    val eol = if (breakAt > 0 && text[breakAt - 1] == '\r') "\r\n" else "\n"
    val inner = eol + indent + if (more) step else ""
    val pair = when (line.lastOrNull()) { '{' -> '}'; '(' -> ')'; '[' -> ']'; else -> null }
    val tail = if (pair != null && text.getOrNull(selection.start) == pair) eol + indent else ""
    val result = text.replaceRange(selection.start, selection.start, inner + tail)
    return if ((sourceBytes(result) ?: Int.MAX_VALUE) <= SOURCE_LIMIT)
        TextFieldValue(result, TextRange(selection.start + inner.length)) else next
}

internal fun TextFieldValue.insertSymbol(symbol: String): TextFieldValue {
    val end = when (symbol) {
        "(" -> ")"; "[" -> "]"; "{" -> "}"; "\"" -> "\""; "'" -> "'"
        else -> return insertCode(symbol)
    }
    val raw = text.substring(selection.min, selection.max)
    return TextFieldValue(text.replaceRange(selection.min, selection.max, symbol + raw + end),
        TextRange(selection.start + 1, selection.end + 1))
}

internal fun prefixForIndent(extension: String) = extension in setOf(
    "rs", "go", "ts", "tsx", "jsx", "kt", "java", "swift", "json", "css", "html", "yaml", "yml", "h", "hpp",
)

internal fun projectStarts(text: String): IntArray {
    val starts = IntArray(1 + text.count { it == '\n' })
    var row = 1
    text.forEachIndexed { index, c -> if (c == '\n') starts[row++] = index + 1 }
    return starts
}

internal data class ProjectDeclaration(val line: Int, val title: String)

private val projectDeclaration = Regex(
    """^(?:(?:public|pub|protected|private|internal|open|export|default|final|abstract|async|static|override|suspend|inline|unsafe|sealed|data)\s+)*(?:(?:class|object|fun|fn|func|function|def|trait|type|enum|impl|struct|interface|record|namespace|package|module|const|let|var|val)\s+\S+|(?:unsigned\s+)?(?:void|int|long|float|double|char|short|bool|string|auto)\s+[*&]*\w+\s*\()"""
)

/** Deliberately a local line index, never imports, loads, or evaluates project code. */
internal fun projectDeclarations(source: String): List<ProjectDeclaration> =
    source.lineSequence().mapIndexedNotNull { i, raw ->
        val title = raw.trim().take(240).trimEnd(Char::isHighSurrogate)
        if (projectDeclaration.containsMatchIn(title)) ProjectDeclaration(i + 1, title) else null
    }.toList()
