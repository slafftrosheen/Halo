package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.*

@Composable
internal fun NoteMergeReview(
    model: NoteMerge, state: NoteEditorUiState, close: () -> Unit, refresh: () -> Unit,
    compare: () -> Unit, save: (NoteMergePlan) -> Unit,
) {
    val preview = model.preview
    val ids = model.differences
    var index by remember(preview) { mutableIntStateOf(ids.indexOfFirst { it == preview.anchor?.blockId }.coerceAtLeast(0)) }
    var local by remember(preview) { mutableStateOf(false) }
    var choices by remember(preview) { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var review by remember(preview) { mutableStateOf(false) }
    val result = remember(preview, choices, local) { model.combine(local, choices) }
    val fresh = preview.matches(state) && preview.anchor == state.selection
    val saved = stringResource(R.string.editor_combine_saved)
    val draft = stringResource(R.string.editor_combine_local)
    EditorReview(stringResource(R.string.editor_combine_note), close,
        confirm = stringResource(if (review) R.string.editor_combine_save else R.string.editor_combine_ready),
        enabled = fresh && result != null, onApply = {
            if (review) save(NoteMergePlan(preview, local, choices)) else review = true
        }) {
        when {
            !fresh -> {
                Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
                if (state.conflict != null) OutlinedButton(refresh) { Text(stringResource(R.string.editor_refresh)) }
            }
            review && result != null -> {
                OutlinedButton({ review = false }) { Text(stringResource(R.string.editor_combine_edit)) }
                Text(stringResource(R.string.editor_combine_hint))
                MergePageSummary(result.title, result.page)
                Text(stringResource(R.string.editor_combine_size, result.blocks.size), style = MaterialTheme.typography.labelLarge)
                EditorResultPage(result.blocks) { block ->
                    MergeBlock(block)
                    HorizontalDivider()
                }
            }
            else -> {
                TextButton(compare) { Text(stringResource(R.string.editor_compare_versions)) }
                Text(stringResource(R.string.editor_combine_base), style = MaterialTheme.typography.titleSmall)
                EditorStrip {
                    FilterChip(!local, { local = false }, label = { Text(saved) })
                    FilterChip(local, { local = true }, label = { Text(draft) })
                }
                if (local) MergePageSummary(preview.title, preview.page)
                else MergePageSummary(preview.conflict.storedTitle, preview.conflict.storedPage ?: preview.page)
                ids.getOrNull(index)?.let { id ->
                    HorizontalDivider()
                    Text(stringResource(R.string.editor_combine_choices), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.editor_combine_progress, choices.size, ids.size),
                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    LinearProgressIndicator(progress = { choices.size.toFloat() / ids.size }, modifier = Modifier.fillMaxWidth())
                    EditorStrip {
                        TextButton({ index-- }, enabled = index > 0) { Text(uiText("Previous")) }
                        Text("${index + 1} / ${ids.size}")
                        TextButton({ index++ }, enabled = index < ids.lastIndex) { Text(uiText("Next")) }
                    }
                    val a = preview.saved[id]
                    val b = preview.local[id]
                    key(id) {
                        EditorCompare(saved, draft) { useMine -> MergeBlock(if (useMine) b else a) }
                    }
                    val omit = stringResource(R.string.editor_combine_drop)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(choices[id] == false, { choices = choices + (id to false) },
                            label = { Text(if (a == null) omit else uiText("Use stored")) })
                        FilterChip(choices[id] == true, { choices = choices + (id to true) },
                            label = { Text(if (b == null) omit else uiText("Keep mine")) })
                    }
                    if (choices.size < ids.size) OutlinedButton({
                        val next = (1..ids.size).firstOrNull { ids[(index + it) % ids.size] !in choices }
                        if (next != null) index = (index + next) % ids.size
                    }, enabled = id in choices) { Text(stringResource(R.string.editor_combine_next)) }
                }
                if (choices.size == ids.size && result == null) Text(
                    stringResource(R.string.editor_combine_error, DocumentReducer.MAX_BLOCKS), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
internal fun MergePageSummary(title: String, page: NotePageSettings) {
    Text(title, style = MaterialTheme.typography.titleMedium)
    Text(listOf(page.size.label, uiText(if (page.landscape) "Landscape" else "Portrait"),
        uiText("Margins: %1\$.1f cm", page.marginMm / 10f),
        uiText("Columns") + " ${page.columns}", uiText(page.pageNumbers.label)).joinToString("   ·   "),
        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (page.trackChanges) Text(uiText("Track changes"), style = MaterialTheme.typography.labelMedium)
    NotePageFurniture(page, true)
    NotePageFurniture(page, false)
}

@Composable
internal fun MergeBlock(block: NoteBlock?) {
    if (block == null) {
        Text(stringResource(R.string.editor_combine_omit), color = MaterialTheme.colorScheme.error)
        return
    }
    val style = block.presentation
    val check = if (block.type == NoteBlockType.CHECKLIST) (if (block.checked) "☑ " else "☐ ") else ""
    Text("${block.position + 1}  ·  $check" + uiText(block.type.label), style = MaterialTheme.typography.labelLarge)
    SelectedTextPreview(block.text, null)
    val details = listOfNotNull(block.refObjectId, block.language, style.alignment?.let { uiText(it.label) },
        style.spacing?.let { uiText("Line spacing: %1\$.1f", it / 10f) },
        style.drawing?.let { uiText("Drawing") }).joinToString("  ·  ")
    if (details.isNotEmpty()) Text(details, style = MaterialTheme.typography.bodySmall)
    style.change?.let { change ->
        val label = when (change.kind) {
            NoteChangeKind.INSERTION -> uiText("Insert")
            NoteChangeKind.DELETION -> uiText("Delete")
            NoteChangeKind.TEXT -> stringResource(R.string.editor_before)
        }
        Text(uiText("Track changes") + "  ·  " + label, color = MaterialTheme.colorScheme.primary)
        if (change.before.isNotBlank()) SelectedTextPreview(change.before, null)
    }
    if (style.comments.isNotEmpty() || style.fonts.isNotEmpty()) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                style.fonts.forEach { span ->
                    Text("${span.start + 1}–${span.end}  ·  ${span.font}  ·  ${span.size}", style = MaterialTheme.typography.labelSmall)
                }
                style.comments.forEach { comment ->
                    Text((if (comment.resolved) "✓ " else "") + comment.author + "  ·  " + comment.quote,
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(comment.text, style = MaterialTheme.typography.bodyMedium)
                    comment.replies.forEach { reply ->
                        Text(reply.author + "  ·  " + reply.text, Modifier.padding(start = 12.dp),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
