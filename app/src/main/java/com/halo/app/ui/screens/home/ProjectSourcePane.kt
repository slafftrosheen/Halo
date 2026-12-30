package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.wasm.*
import kotlinx.coroutines.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight

internal enum class ProjectEditCommand { DRAFTS, FIND, LINE, SAVE, RESET, COPY, COMPARE, BUILD, TREE, CLOSE_TAB }

@Composable
internal fun ProjectTree(
    files: List<String>, expanded: Set<String>, query: String, buffers: ProjectBuffers, enabled: Boolean,
    onFilter: (String) -> Unit, onExpand: (String) -> Unit, onOpen: (String) -> Unit,
    onSearch: () -> Unit, onCreate: () -> Unit, returnToCode: (() -> Unit)?,
) {
    val tree = remember(files, expanded, query) { projectPaths(files, expanded, query) }
    val list = rememberLazyListState()
    val current = buffers.active?.base?.path
    LaunchedEffect(current, query) {
        val index = tree.indexOfFirst { it.path == current }
        if (index >= 0 && query.isBlank()) list.scrollToItem(index) else list.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        EditorStrip {
            if (returnToCode != null) FilledTonalButton(returnToCode, enabled = enabled) { Text(stringResource(R.string.editor_project_edit)) }
            OutlinedButton(onCreate, enabled = enabled) { Text("+ " + stringResource(R.string.project_add)) }
            TextButton(onSearch, enabled = enabled) { Text(stringResource(R.string.editor_project_search)) }
        }
        OutlinedTextField(query, { onFilter(it.take(160)) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.project_find)) }, trailingIcon = {
                if (query.isNotEmpty()) TextButton({ onFilter("") }) { Text(uiText("Clear")) }
            })
        if (tree.isEmpty()) Text(stringResource(R.string.editor_project_no_files), style = MaterialTheme.typography.bodyMedium)
        LazyColumn(Modifier.weight(1f), state = list) {
            items(tree, key = { it.path }) { row ->
                val selected = !row.directory && row.path == current
                val modified = buffers.tabs.any { it.base.path == row.path && it.dirty }
                Surface(selected = selected, onClick = {
                    if (row.directory) onExpand(row.path) else onOpen(row.path)
                }, enabled = enabled && (!row.directory || query.isBlank()),
                    shape = MaterialTheme.shapes.medium, color = if (selected) MaterialTheme.colorScheme.secondaryContainer
                        else MaterialTheme.colorScheme.surface) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .padding(start = (6 + row.level.coerceAtMost(5) * 10).dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        val mark = when {
                            row.directory -> if (query.isNotBlank() || row.path in expanded) "⌄" else "›"
                            modified -> "●"
                            projectManifest(row.path) -> "≡"
                            else -> "·"
                        }
                        Text(mark, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        Text(if (query.isBlank()) row.name else row.path, Modifier.weight(1f), maxLines = 3,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                            fontFamily = if (row.directory) FontFamily.Default else FontFamily.Monospace,
                            fontWeight = if (row.directory || selected) FontWeight.SemiBold else FontWeight.Normal)
                        if (row.directory) Text(row.count.toString(), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

private val keywords = Regex("""\b(?:as|async|await|break|case|catch|char|class|const|continue|def|do|double|else|enum|except|export|false|False|final|float|fn|for|from|fun|func|function|go|if|impl|import|in|int|interface|let|long|match|mod|mut|new|null|None|package|pass|private|pub|public|raise|return|self|static|str|struct|switch|throw|trait|true|True|try|type|use|val|var|void|while|with|yield)\b""")
private val literals = Regex("""//[^\n]*|#[^\n]*|"[^"\n]*"|'[^'\n]*'|\b[0-9]+(?:\.[0-9]+)?\b""")

private class ProjectSyntax(val accent: Color, val literal: Color, val muted: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val result = AnnotatedString.Builder(text)
        val raw = text.text
        keywords.findAll(raw).take(1800).forEach {
            result.addStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
        }
        literals.findAll(raw).take(1800).forEach {
            result.addStyle(SpanStyle(color = if (it.value[0] == '#' || it.value.startsWith("//")) muted else literal),
                it.range.first, it.range.last + 1)
        }
        return TransformedText(result.toAnnotatedString(), OffsetMapping.Identity)
    }
}

@Composable
internal fun ProjectSourcePane(
    buffer: ProjectBuffer, tabs: ProjectBuffers, enabled: Boolean, compact: Boolean, treeVisible: Boolean,
    onTab: (ProjectBuffer) -> Unit, command: (ProjectEditCommand) -> Unit,
) {
    val doc = buffer.base
    val input = buffer.edit
    val colors = MaterialTheme.colorScheme
    val syntax = remember(colors) { ProjectSyntax(colors.primary, colors.tertiary, colors.onSurfaceVariant) }
    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    val extension = doc.path.substringAfterLast('.')
    val lang = CommandLanguage.entries.firstOrNull { it.extension == extension }
    val highlight = buffer.highlight ?: (lang != null || projectManifest(doc.path))
    val indent = tabs.indent && (lang != null || prefixForIndent(extension))
    val line = remember(input.selection, input.text) {
        val pos = input.selection.start
        val before = input.text.take(pos)
        "${before.count { it == '\n' } + 1}:${pos - before.lastIndexOf('\n')}"
    }
    val bytes = remember(input.text) { sourceBytes(input.text) }
    val valid = bytes != null && bytes <= SOURCE_LIMIT
    val prefix = when (extension) {
        "py", "toml", "sh", "yaml", "yml", "rb", "ini", "properties" -> "#"
        "sql", "lua" -> "--"
        "js", "ts", "tsx", "jsx", "kt", "java", "rs", "c", "cpp", "go", "h", "hpp", "cs", "swift", "php" -> "//"
        else -> null
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (!compact && tabs.tabs.size > 1) EditorStrip {
            for (tab in tabs.tabs) {
                val path = tab.base.path
                val name = if (tabs.tabs.count { it.base.path.substringAfterLast('/') == path.substringAfterLast('/') } > 1)
                    path else path.substringAfterLast('/')
                FilterChip(tab === buffer, { onTab(tab) }, enabled = enabled, label = {
                    Text((if (tab.dirty) "● " else "") + name, Modifier.widthIn(max = 220.dp),
                        fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                })
            }
        }
        EditorStrip {
            if (!treeVisible) TextButton({ command(ProjectEditCommand.TREE) }, enabled = enabled) {
                Text(stringResource(R.string.project_tree))
            }
            if (buffer.dirty) FilledTonalButton({ command(ProjectEditCommand.SAVE) }, enabled = enabled && valid) {
                Text(stringResource(R.string.project_write))
            }
            if (lang != null && !buffer.dirty) FilledTonalButton({ command(ProjectEditCommand.BUILD) },
                enabled = enabled && tabs.changed.isEmpty()) { Text(stringResource(R.string.project_review)) }
            TextButton({ command(ProjectEditCommand.LINE) }, enabled = enabled) { Text(line, fontFamily = FontFamily.Monospace) }
            TextButton({ command(ProjectEditCommand.FIND) }, enabled = enabled) { Text(stringResource(R.string.editor_project_find_open)) }
            TextButton(buffer::undo, enabled = enabled && buffer.canUndo) { Text(stringResource(R.string.editor_project_undo)) }
            TextButton(buffer::redo, enabled = enabled && buffer.canRedo) { Text(stringResource(R.string.editor_project_redo)) }
            TextButton({ command(ProjectEditCommand.COMPARE) }, enabled = enabled) { Text(uiText("Compare files")) }
            if (buffer.dirty) TextButton({ command(ProjectEditCommand.RESET) }, enabled = enabled) { Text(stringResource(R.string.project_reset)) }
            TextButton({ command(ProjectEditCommand.COPY) }, enabled = enabled && valid) { Text(stringResource(R.string.editor_project_copy)) }
            if (lang != null || prefixForIndent(extension)) FilterChip(indent, { tabs.indent = !tabs.indent }, enabled = enabled,
                label = { Text(stringResource(R.string.editor_project_auto_indent)) })
            FilterChip(tabs.pairs, { tabs.pairs = !tabs.pairs }, enabled = enabled,
                label = { Text(stringResource(R.string.editor_project_pairs)) })
            FilterChip(highlight, { buffer.highlight = !highlight }, enabled = enabled,
                label = { Text(stringResource(R.string.editor_project_highlight)) })
            TextButton({ command(ProjectEditCommand.CLOSE_TAB) }, enabled = enabled && !buffer.dirty) {
                Text(stringResource(R.string.editor_project_close_tab))
            }
        }
        ProjectSourceField(buffer, Modifier.fillMaxWidth().weight(1f), enabled, valid, mono,
            if (highlight) syntax else VisualTransformation.None, indent) {
            buffer.sourceKey(it, tabs, prefix, onTab, command)
        }
        if (!valid) Text(stringResource(R.string.editor_project_bad_length), color = colors.error)
        EditorStrip {
            TextButton({ buffer.set(input.editLines(ProjectLineEdit.INDENT)) }, enabled = enabled) {
                Text(stringResource(R.string.editor_project_indent))
            }
            TextButton({ buffer.set(input.editLines(ProjectLineEdit.OUTDENT)) }, enabled = enabled) {
                Text(stringResource(R.string.editor_project_outdent))
            }
            if (prefix != null) TextButton({ buffer.set(input.editLines(ProjectLineEdit.COMMENT, prefix)) }, enabled = enabled) {
                Text(prefix + " " + stringResource(R.string.editor_project_comment))
            }
            for (symbol in listOf("    ", "(", ")", "[", "]", "{", "}", "=", ":", ";", "_", "\"", "'", "/", "\\")) {
                TextButton(enabled = enabled, onClick = { buffer.set(if (tabs.pairs) input.insertSymbol(symbol) else input.insertCode(symbol)) },
                    modifier = Modifier.widthIn(min = 48.dp), contentPadding = PaddingValues(8.dp)) {
                    Text(if (symbol.isBlank()) "⇥" else symbol, style = mono)
                }
            }
        }
    }
}
