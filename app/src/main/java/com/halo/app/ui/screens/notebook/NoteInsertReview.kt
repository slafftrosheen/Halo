package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.NoteEpub
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.ui.instruments.EditorResultPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun NoteInsertReview(
    kind: NoteInsertKind, expected: NoteEditorUiState, current: NoteEditorUiState,
    onClose: () -> Unit, onSave: (NoteInsertion) -> Boolean,
) {
    val block = expected.selection?.let { range -> expected.blocks.firstOrNull { it.id == range.blockId } }
        ?: expected.blocks.lastOrNull { !it.isPendingDeletion() }
    val start = block?.let { expected.selection?.normalized(it.text.length)?.end ?: it.text.length } ?: 0
    var field by remember(expected, kind) { mutableStateOf(TextFieldValue()) }
    var refused by remember { mutableStateOf(false) }
    val fresh = current.canReplaceMatches && current.blocks == expected.blocks && current.selection == expected.selection &&
        current.revision == expected.revision && !refused
    val plan = remember(expected, field.text, kind) { block?.let { noteInsertion(expected.blocks, it.id, start, kind, field.text) } }
    val (heading, detail) = when (kind) {
        NoteInsertKind.EQUATION -> R.string.editor_equation to R.string.editor_equation_detail
        NoteInsertKind.FOOTNOTE -> R.string.editor_footnote to R.string.editor_footnote_detail
        NoteInsertKind.CONTENTS -> R.string.editor_contents to R.string.editor_contents_detail
    }
    EditorReview(stringResource(heading), onClose, stringResource(R.string.zone5_insert),
        enabled = fresh && current.status == SaveStatus.SAVED && plan != null,
        onApply = { if (plan != null && onSave(plan)) onClose() else refused = true }) {
        Text(stringResource(detail), style = MaterialTheme.typography.bodyMedium)
        if (kind != NoteInsertKind.CONTENTS) {
            OutlinedTextField(field, { if (it.text.length <= 2000) field = it }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(heading)) }, minLines = 2, maxLines = 4)
        }
        if (kind == NoteInsertKind.EQUATION) {
            val presets = listOf("√()", "÷", "×", "±", "²", "³", "ⁿ", "₁", "₂", "π", "∞", "∑", "∫", "Δ", "θ", "≤", "≥", "≠", "≈", "→")
            listOf(presets.take(10), presets.drop(10)).forEach { symbols ->
                EditorStrip {
                    symbols.forEach { symbol ->
                        OutlinedButton(onClick = {
                            val range = field.selection
                            val text = field.text.replaceRange(range.min, range.max, symbol)
                            if (text.length <= 2000) field = TextFieldValue(text,
                                TextRange(range.min + symbol.length - if (symbol.endsWith(")")) 1 else 0))
                        }, modifier = Modifier.widthIn(min = 48.dp), contentPadding = PaddingValues(10.dp)) {
                            Text(symbol, style = MaterialTheme.typography.titleLarge)
                        }
                    }
                }
            }
        }
        when {
            !fresh -> Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            plan != null -> {
                if (plan.marker != null && plan.anchoredText != null) {
                    SelectedTextPreview(plan.anchoredText, DocumentSelection(plan.anchor, start, start + plan.marker.length))
                }
                Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Text(plan.body, Modifier.padding(12.dp).heightIn(max = 212.dp).verticalScroll(rememberScrollState()),
                        style = if (kind == NoteInsertKind.EQUATION) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyMedium)
                }
            }
            kind == NoteInsertKind.CONTENTS && current.outline.isEmpty() -> Text(stringResource(R.string.editor_heading_needed))
            field.text.isNotBlank() || kind == NoteInsertKind.CONTENTS -> Text(stringResource(R.string.editor_missing_insert))
        }
    }
}

@Composable
internal fun NoteEpubReview(
    expected: NoteEditorUiState, current: NoteEditorUiState, busy: Boolean, failed: Boolean,
    onClose: () -> Unit, onExport: (String) -> Unit,
) {
    val projection by produceState<Result<NoteEpub.Book>?>(null, expected.blocks, expected.title) {
        value = withContext(Dispatchers.Default) { runCatching { NoteEpub.project(expected.title, expected.blocks) } }
    }
    val book = projection?.getOrNull()
    val chapters = remember(book) { book?.parts.orEmpty().filter { it.type.isHeading } }
    var read by remember { mutableStateOf(false) }
    var language by remember { mutableStateOf("und") }
    val valid = expected.title == current.title && expected.revision == current.revision && expected.blocks == current.blocks &&
        current.status == SaveStatus.SAVED && !current.sourceDirty && !current.isGenerating
    EditorReview(stringResource(R.string.editor_epub_export), onClose, uiText("Export"), enabled = valid && book != null,
        busy = busy, onApply = { onExport(language) }) {
        Text(book?.title ?: uiText("Untitled note"), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.editor_epub_detail), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.editor_epub_language), style = MaterialTheme.typography.labelLarge)
        EditorStrip {
            NoteEpub.languages.forEach { tag ->
                val label = if (tag == "und") stringResource(R.string.editor_unknown_language)
                    else Locale.forLanguageTag(tag).let { it.getDisplayLanguage(it) }
                FilterChip(language == tag, { language = tag }, enabled = !busy, label = { Text(label) })
            }
        }
        if (chapters.isNotEmpty() && !read) {
            Text(stringResource(R.string.editor_chapters) + "  ·  " + chapters.size, style = MaterialTheme.typography.titleSmall)
            EditorResultPage(chapters.withIndex().toList()) { (index, chapter) ->
                Text("${index + 1}  " + chapter.text, Modifier.padding(vertical = 4.dp),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        when {
            projection == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            book == null -> Text(stringResource(R.string.editor_epub_fail), color = MaterialTheme.colorScheme.error)
            else -> {
                FilterChip(read, { read = !read }, label = { Text(stringResource(R.string.editor_epub_proof)) })
                if (read) EditorResultPage(book.parts) { part ->
                    if (part.type == NoteBlockType.DIVIDER) HorizontalDivider() else {
                        Text(uiText(part.type.label), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        SelectedTextPreview(part.text, null)
                    }
                }
            }
        }
        if (!valid || failed) Text(stringResource(if (valid) R.string.note_export_failed else R.string.editor_changed),
            color = MaterialTheme.colorScheme.error)
    }
}
