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
import androidx.compose.ui.text.input.KeyboardType

@Composable
internal fun ProjectPathDialog(files: List<String>, contents: String?, busy: Boolean, error: Int,
    close: () -> Unit, create: (String) -> Unit) {
    var path by remember { mutableStateOf("") }
    val name = path.trim()
    val valid = projectNewPath(name, files)
    EditorReview(stringResource(if (contents == null) R.string.project_add else R.string.editor_project_copy), close,
        confirm = stringResource(R.string.project_write), enabled = valid, busy = busy, onApply = { create(name) }) {
        OutlinedTextField(path, { path = it.take(512) }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
            label = { Text(stringResource(R.string.project_filename)) },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        Text(stringResource(if (valid || path.isBlank()) R.string.editor_project_files_hint else R.string.editor_project_path_bad),
            style = MaterialTheme.typography.bodyMedium)
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (contents != null) {
            Text(stringResource(R.string.editor_project_bytes, contents.toByteArray().size))
            Text(contents, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
internal fun ProjectDraftReview(buffer: ProjectBuffer, reset: Boolean, busy: Boolean, error: Int,
    onClose: () -> Unit, onSave: (ProjectStore.Document, TextFieldValue) -> Unit) {
    val original = remember { buffer.base }
    val edit = remember { buffer.edit }
    val stale = buffer.base !== original || buffer.edit != edit
    val diff by produceState<List<LineChange>?>(null) {
        value = withContext(Dispatchers.Default) {
            if (reset) changedLines(edit.text, original.text) else changedLines(original.text, edit.text)
        }
    }
    val title = stringResource(if (reset) R.string.project_reset else R.string.project_write)
    EditorReview(stringResource(R.string.editor_project_check), onClose, title, enabled = !stale && !diff.isNullOrEmpty(),
        busy = busy, onApply = {
            if (reset) {
                buffer.set(TextFieldValue(original.text, edit.selection))
                onClose()
            } else onSave(original, edit)
        }) {
        Text(original.path, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (stale) Text(stringResource(R.string.editor_project_load_error), color = MaterialTheme.colorScheme.error)
        if (!reset) Text(stringResource(R.string.editor_project_save_note))
        val lines = diff
        if (lines == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else ProjectDiffReview(lines)
    }
}

@Composable
internal fun ProjectDiffReview(changes: List<LineChange>) {
    if (changes.isEmpty()) {
        Text(stringResource(R.string.editor_project_unchanged))
        return
    }
    val added = changes.count { it.new != null }
    Text("+$added  −${changes.size - added}", fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.titleMedium)
    EditorResultPage(changes) { line ->
        val positive = line.new != null
        Surface(Modifier.fillMaxWidth(), color = if (positive) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.small) {
            SelectionContainer {
                Text((line.new?.let { "+$it" } ?: "−${line.old}") + "  " + line.value.replace("\r", "␍"),
                    Modifier.padding(8.dp), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
    }
}

@Composable
internal fun ProjectGoToLine(buffer: ProjectBuffer, close: () -> Unit) {
    val text = buffer.edit.text
    var line by remember { mutableStateOf("") }
    val pos = projectLineAt(text, line.toIntOrNull() ?: 0)
    val definitions = remember(text) { projectDeclarations(text) }
    var filter by remember { mutableStateOf("") }
    EditorReview(stringResource(R.string.editor_project_line), close, uiText("Go"),
        enabled = pos != null, onApply = { if (pos != null) { buffer.set(TextFieldValue(text, pos)); buffer.focusRequest = true; close() } }) {
        OutlinedTextField(line, { line = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.editor_project_line_no)) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        Text(stringResource(R.string.editor_project_line_count, line.toIntOrNull() ?: 1, text.count { it == '\n' } + 1))
        if (pos != null) Text(text.substring(pos.min, pos.max), fontFamily = FontFamily.Monospace)
        if (definitions.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.editor_project_symbols), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.editor_project_symbol_hint), style = MaterialTheme.typography.bodySmall)
            if (definitions.size > 6) OutlinedTextField(filter, { filter = it.take(128) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.editor_project_symbol_filter)) }, singleLine = true)
            val shown = remember(filter, definitions) { definitions.filter { it.title.contains(filter.trim(), true) } }
            if (shown.isEmpty()) Text(uiText("No matches"))
            EditorResultPage(shown) { result ->
                TextButton(onClick = {
                    val at = projectLineAt(text, result.line)
                    if (at != null && text == buffer.edit.text) {
                        buffer.set(TextFieldValue(text, at))
                        buffer.focusRequest = true
                        close()
                    }
                }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(result.line.toString(), fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.width(10.dp))
                    Text(result.title, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        fontFamily = FontFamily.Monospace)
                }
            }
        }
    }
}

@Composable
internal fun ProjectFindDialog(buffer: ProjectBuffer, close: () -> Unit) {
    val original = remember { buffer.edit }
    val text = original.text
    val selected = original.selection
    var scope by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(text.substring(selected.min, selected.max).takeIf { it.length <= 120 }.orEmpty()) }
    var replacement by remember { mutableStateOf("") }
    var exact by remember { mutableStateOf(true) }
    var replacing by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    val matches = remember(scope, query, exact) {
        if (scope) projectOccurrences(text.substring(selected.min, selected.max), query, exact).map { it + selected.min }
        else projectOccurrences(text, query, exact)
    }
    var index by remember(matches) { mutableIntStateOf(matches.indexOfFirst { it >= selected.min }.coerceAtLeast(0)) }
    val at = matches.getOrNull(index)
    val next = remember(matches, index, query, all, replacement, replacing) {
        if (at == null) null
        else if (!replacing) TextFieldValue(text, TextRange(at, at + query.length))
        else projectReplacement(text, query, replacement, if (all) matches else listOf(at))
    }
    val diff = key(next, replacing) {
        produceState<List<LineChange>?>(null) {
            if (next != null && replacing) {
                delay(120)
                value = withContext(Dispatchers.Default) { changedLines(text, next.text) }
            }
        }.value
    }
    EditorReview(stringResource(R.string.editor_project_find_open), close, confirm = when {
        !replacing -> uiText("Select")
        all -> stringResource(R.string.editor_project_replace_all)
        else -> stringResource(R.string.editor_project_replace)
    }, enabled = buffer.edit == original && next != null && (!replacing || !diff.isNullOrEmpty()), onApply = {
        if (next != null && buffer.edit == original) { buffer.set(next); buffer.focusRequest = true; close() }
    }) {
        OutlinedTextField(query, { query = it.take(512) }, Modifier.fillMaxWidth(), maxLines = 4,
            label = { Text(uiText("Find")) }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
        EditorStrip {
            FilterChip(exact, { exact = !exact }, label = { Text(uiText("Match case")) })
            if (!selected.collapsed) FilterChip(scope, { scope = !scope }, label = { Text(stringResource(R.string.editor_project_selected)) })
            FilterChip(replacing, { replacing = !replacing }, label = { Text(stringResource(R.string.editor_project_replace)) })
        }
        if (at == null) {
            if (query.isNotEmpty()) Text(uiText("No matches"))
        } else {
            EditorStrip {
                Text("${index + 1} / ${matches.size}", fontFamily = FontFamily.Monospace)
                OutlinedButton({ index = (index - 1 + matches.size) % matches.size }, enabled = matches.size > 1) {
                    Text(uiText("Previous"))
                }
                OutlinedButton({ index = (index + 1) % matches.size }, enabled = matches.size > 1) { Text(uiText("Next")) }
            }
            Text(text.substring((at - 64).coerceAtLeast(0), (at + query.length + 96).coerceAtMost(text.length)),
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyMedium)
            if (replacing) {
                OutlinedTextField(replacement, { replacement = it.take(1024) }, Modifier.fillMaxWidth(), maxLines = 5,
                    label = { Text(stringResource(R.string.editor_project_replace)) },
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                FilterChip(all, { all = !all }, label = { Text(stringResource(R.string.editor_project_replace_all) + " · ${matches.size}") })
                if (next == null) Text(stringResource(R.string.editor_project_bad_length), color = MaterialTheme.colorScheme.error)
                else if (diff == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else ProjectDiffReview(diff)
            }
        }
    }
}
