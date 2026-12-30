package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.EditorCompare
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip

@Composable
internal fun NoteCleanupReview(
    target: NoteCleanupTarget, current: NoteCleanupTarget?, saved: Boolean,
    refresh: (NoteCleanupTarget) -> Unit, close: () -> Unit, apply: (NoteCleanup) -> Boolean,
) {
    var kind by remember { mutableStateOf(NoteCleanup.CLEAN) }
    var refused by remember(target) { mutableStateOf(false) }
    val replacement = remember(target, kind) { target.block.cleanup(target.range, kind) }
    val fresh = current == target && !refused
    val changed = replacement != null && replacement.text != target.block.text
    EditorReview(stringResource(R.string.editor_text_cleanup), close,
        confirm = stringResource(if (target.selection.isEmpty) R.string.editor_replace_block else R.string.editor_replace_range),
        enabled = fresh && saved && changed, onApply = { if (apply(kind)) close() else refused = true }) {
        Text(uiText(target.block.type.label) + "  ·  " +
            stringResource(if (target.selection.isEmpty) R.string.editor_block else R.string.editor_range),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        EditorStrip {
            NoteCleanup.entries.forEach { pass ->
                val label = when (pass) {
                    NoteCleanup.CLEAN -> R.string.editor_clean_spacing
                    NoteCleanup.JOIN -> R.string.editor_join_lines
                    NoteCleanup.UNIQUE -> R.string.editor_unique_lines
                    NoteCleanup.SORT -> R.string.editor_sort_lines
                    NoteCleanup.UPPER -> R.string.editor_upper
                    NoteCleanup.LOWER -> R.string.editor_lower
                }
                FilterChip(kind == pass, { kind = pass }, label = { Text(stringResource(label)) })
            }
        }
        EditorCompare { after ->
            val edit = replacement.takeIf { after }
            key(kind, after, target) {
                SelectedTextPreview(edit?.text ?: target.block.text, edit?.selection ?: target.range)
            }
        }
        when {
            !fresh -> {
                Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
                if (current != null && current.block.id == target.block.id && saved) {
                    OutlinedButton({ refused = false; refresh(current) }) { Text(stringResource(R.string.editor_review_again)) }
                }
            }
            !saved -> Text(stringResource(R.string.editor_saving))
            replacement == null -> Text(stringResource(R.string.editor_text_limit))
            !changed -> Text(stringResource(R.string.editor_text_same))
            else -> Text(stringResource(R.string.editor_text_source), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun SelectedTextPreview(text: String, range: DocumentSelection?) {
    val colors = MaterialTheme.colorScheme
    val snippet = buildAnnotatedString {
        if (range == null) append(text) else {
            var left = (range.start - 54).coerceAtLeast(0)
            var right = (range.end + 54).coerceAtMost(text.length)
            if (left > 0 && text.getOrNull(left)?.isLowSurrogate() == true) left--
            if (right < text.length && text[right].isLowSurrogate()) right++
            if (left > 0) append("…")
            append(text.substring(left, range.start))
            withStyle(SpanStyle(background = colors.primaryContainer, color = colors.onPrimaryContainer)) {
                append(text.substring(range.start, range.end))
            }
            append(text.substring(range.end, right))
            if (right < text.length) append("…")
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = colors.surfaceContainerHigh) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SelectionContainer {
                Text(snippet, Modifier.heightIn(min = 60.dp, max = 208.dp).verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodyMedium)
            }
            Text(stringResource(R.string.editor_chars, range?.let { it.end - it.start } ?: text.length),
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
    }
}

internal data class NoteConflictPreview(
    val conflict: DocumentConflict, val mine: List<NoteBlock>, val revision: Long, val anchor: DocumentSelection?,
    val title: String, val source: String?, val page: NotePageSettings,
) {
    val local = mine.associateBy { it.id }
    val saved = conflict.storedBlocks.associateBy { it.id }
    val changes = (local.keys + saved.keys).filter { local[it] != saved[it] }
    fun matches(state: NoteEditorUiState) = state.status == SaveStatus.CONFLICT && state.conflict == conflict &&
        state.blocks == mine && state.revision == revision && state.title == title && state.pageSettings == page &&
        state.sourceDraft.takeIf { state.mode == EditorMode.SOURCE && state.sourceDirty } == source
}

internal fun NoteEditorUiState.conflictPreview() = conflict?.let {
    NoteConflictPreview(it, blocks, revision, selection, title, sourceDraft.takeIf { mode == EditorMode.SOURCE && sourceDirty }, pageSettings)
}

@Composable
internal fun NoteConflictReview(
    preview: NoteConflictPreview, state: NoteEditorUiState, close: () -> Unit, refresh: () -> Unit,
    combine: (NoteMergePlan) -> Unit, resolve: (Boolean) -> Unit,
) {
    var index by remember(preview) { mutableIntStateOf(preview.changes.indexOfFirst { it == preview.anchor?.blockId }.coerceAtLeast(0)) }
    var keep by remember(preview) { mutableStateOf<Boolean?>(null) }
    val merge = remember(preview) { NoteMerge(preview) }
    var combining by remember(preview) { mutableStateOf(false) }
    if (combining) {
        key(preview) { NoteMergeReview(merge, state, close, refresh, { combining = false }, combine) }
        return
    }
    val fresh = preview.matches(state)
    val ids = preview.changes
    val blockId = ids.getOrNull(index)
    val mine = uiText("Keep mine")
    val saved = uiText("Use stored")
    EditorReview(stringResource(R.string.editor_compare_versions), close,
        confirm = if (keep == true) mine else if (keep == false) saved else uiText("Apply"),
        enabled = fresh && keep != null, onApply = { keep?.let(resolve) }) {
        if (ids.isNotEmpty()) {
            EditorStrip {
                Text(stringResource(R.string.editor_changes, ids.size), style = MaterialTheme.typography.titleSmall)
                TextButton({ index-- }, enabled = index > 0) { Text(uiText("Previous")) }
                Text("${index + 1} / ${ids.size}")
                TextButton({ index++ }, enabled = index < ids.lastIndex) { Text(uiText("Next")) }
            }
        }
        EditorCompare(stringResource(R.string.editor_stored_note, preview.conflict.storedRevision),
            stringResource(R.string.editor_local_note, preview.revision)) { local ->
            val block = blockId?.let { if (local) preview.local[it] else preview.saved[it] }
            val page = if (local) preview.page else preview.conflict.storedPage
            val title = if (local) preview.title else preview.conflict.storedTitle
            key(index, local) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (page != null && preview.page != preview.conflict.storedPage) {
                    NotePageFurniture(page, top = true)
                    NotePageFurniture(page, top = false)
                }
                when {
                    block != null -> MergeBlock(block)
                    blockId != null -> Text(stringResource(R.string.editor_not_in_version))
                    else -> SelectedTextPreview(NotebookDocumentCodec.plainText(if (local) preview.mine else preview.conflict.storedBlocks), null)
                }
                if (local && preview.source != null) {
                    Text(uiText("Source"), style = MaterialTheme.typography.labelMedium)
                    SelectedTextPreview(preview.source, null)
                }
            }
        }
        if (!fresh) {
            Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            if (state.conflict != null) OutlinedButton(refresh) { Text(stringResource(R.string.editor_refresh)) }
        } else {
            if (merge.available) OutlinedButton({ combining = true }) {
                Text(stringResource(R.string.editor_combine_note))
            }
            EditorStrip {
                FilterChip(keep == true, { keep = true }, label = { Text(mine) })
                FilterChip(keep == false, { keep = false }, label = { Text(saved) })
            }
            keep?.let { Text(stringResource(if (it) R.string.editor_conflict_keep else R.string.editor_conflict_discard)) }
        }
    }
}

/** Keep the action that restores the editor outside the scrolling portion. */
@Composable
internal fun NoteContextStrip(
    state: NoteEditorUiState, focused: Boolean, compact: Boolean, enabled: Boolean,
    onFocus: () -> Unit, onFormat: () -> Unit, onCleanup: (() -> Unit)?, onInsert: () -> Unit,
    onAssist: () -> Unit, onRead: (() -> Unit)?, onComment: () -> Unit, onFont: () -> Unit,
    onPassage: (() -> Unit)?, onBold: () -> Unit, onHighlight: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onTools: () -> Unit, onFind: (Boolean) -> Unit,
) {
    val selection = state.selection
    val block = state.blocks.firstOrNull { it.id == selection?.blockId && !it.isPendingDeletion() }
    val span = selection?.let { it.start != it.end } == true && block != null
    val label = stringResource(if (span) R.string.editor_range else R.string.editor_block_actions)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.large) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics { paneTitle = label },
            verticalAlignment = Alignment.CenterVertically) {
            if (focused) TextButton(onClick = onFocus, modifier = Modifier.widthIn(max = 106.dp)) {
                Text(stringResource(R.string.editor_controls), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            key(span, focused) {
                EditorStrip(Modifier.weight(1f)) {
                    if (compact) {
                        IconButton(onUndo, enabled = enabled && state.canUndo) { HaloIcon(R.drawable.halo_ic_undo, uiText("Undo")) }
                        IconButton(onRedo, enabled = enabled && state.canRedo) { HaloIcon(R.drawable.halo_ic_redo, uiText("Redo")) }
                    }
                    if (span && onPassage != null) {
                        FilledTonalButton(onPassage, enabled = enabled && state.status == SaveStatus.SAVED) {
                            Text(stringResource(R.string.editor_passage))
                        }
                    }
                    if (block != null) {
                        FilledTonalButton(onClick = onFormat, enabled = enabled) {
                            Text(if (span) stringResource(R.string.z6_sheet_format) else uiText(block.type.label))
                        }
                        if (onCleanup != null) OutlinedButton(onClick = onCleanup, enabled = enabled) {
                            Text(stringResource(R.string.editor_text_cleanup))
                        }
                    }
                    if (!span) TextButton(onInsert, enabled = enabled) { Text(stringResource(R.string.zone5_insert)) }
                    if (span) {
                        IconButton(onBold, enabled = enabled) { HaloIcon(R.drawable.halo_ic_bold, uiText("Bold")) }
                        TextButton(onHighlight, enabled = enabled) { Text(uiText("Highlight")) }
                        TextButton(onFont, enabled = enabled) { Text(uiText("Font size")) }
                    }
                    if (block != null) TextButton(onComment, enabled = enabled) { Text(uiText("Comments")) }
                    if (onRead != null) TextButton(onRead) {
                        Text(if (block == null) uiText("Read") else stringResource(if (span) R.string.editor_read_selected else R.string.editor_read_from))
                    }
                    TextButton(onClick = { onFind(span) }) {
                        Text(if (span) stringResource(R.string.editor_note_search_span) else uiText("Find"))
                    }
                    if (span && block != null && selection != null) {
                        val counts = remember(block.text, selection) {
                            val range = selection.normalized(block.text.length)
                            val text = block.text.substring(range.start, range.end)
                            Regex("\\S+").findAll(text).count() to text.codePointCount(0, text.length)
                        }
                        Text(stringResource(R.string.editor_note_stats_range, counts.first, counts.second),
                            style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(onAssist, enabled = enabled) { Text(uiText("Ask halo")) }
                    if (!focused) TextButton(onFocus) { Text(stringResource(R.string.editor_note_focus)) }
                }
            }
            if (compact) TextButton(onTools) { Text(uiText("Tools")) }
        }
    }
}

internal data class NoteChapter(val id: String, val title: String, val start: Int, val endExclusive: Int)

internal fun noteChapters(blocks: List<NoteBlock>): List<NoteChapter> {
    val headings = blocks.indices.filter { blocks[it].type.isHeading && !blocks[it].isPendingDeletion() }
    return headings.mapIndexed { i, start ->
        NoteChapter(blocks[start].id, blocks[start].text, start, headings.getOrNull(i + 1) ?: blocks.size)
    }
}

internal fun chapterText(blocks: List<NoteBlock>, selected: String?): String {
    val chapter = selected?.let { id -> noteChapters(blocks).firstOrNull { it.id == id } }
    val slice = if (chapter == null) blocks else blocks.subList(chapter.start, chapter.endExclusive)
    return NotebookDocumentCodec.plainText(slice.filterNot { it.isPendingDeletion() })
}

@Composable
internal fun PinnedNoteReading(
    state: NoteEditorUiState, noteId: String, scroll: androidx.compose.foundation.ScrollState,
    selectedChapter: String?, onChapter: (String?) -> Unit,
    request: Boolean, consume: () -> Unit, openChapters: () -> Unit,
) {
    val chapters = remember(state.blocks) { noteChapters(state.blocks) }
    val index = chapters.indexOfFirst { it.id == selectedChapter }
    val current = chapters.getOrNull(index)
    val text = remember(state.blocks, current) { chapterText(state.blocks, current?.id) }
    val progress by remember(scroll) { derivedStateOf {
        when (scroll.maxValue) {
            0, Int.MAX_VALUE -> 0
            else -> (100L * scroll.value / scroll.maxValue).toInt().coerceIn(0, 100)
        }
    } }
    LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
    if (text.isNotBlank() && LocalNotePresentation.current.readBack) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().heightIn(max = (maxHeight * .42f).coerceIn(64.dp, 210.dp))
                .verticalScroll(rememberScrollState())) {
                NoteReadBack(noteId, text, current?.id, request, consume) {
                    if (chapters.isNotEmpty()) {
                        val label = current?.let { "${index + 1} / ${chapters.size}  " + it.title.ifBlank {
                            stringResource(R.string.editor_chapter)
                        } } ?: stringResource(R.string.editor_read_whole)
                        FilterChip(current != null, openChapters, label = {
                            Text(label, Modifier.widthIn(max = 172.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        })
                        if (current != null) {
                            TextButton({ onChapter(chapters.getOrNull(index - 1)?.id) }, enabled = index > 0) {
                                Text(stringResource(R.string.editor_read_section_prev))
                            }
                            TextButton({ onChapter(chapters.getOrNull(index + 1)?.id) }, enabled = index < chapters.lastIndex) {
                                Text(stringResource(R.string.editor_read_section_next))
                            }
                        }
                    }
                    if (scroll.maxValue > 0) Text(stringResource(R.string.editor_progress, progress), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    } else if (request) LaunchedEffect(Unit) { consume() }
}
