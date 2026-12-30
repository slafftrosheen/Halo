package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.data.notebook.*
import com.halo.app.ui.instruments.EditorCompare
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteFindBar(state: NoteEditorUiState, onQuery: (String) -> Unit, previous: () -> Unit,
    next: () -> Unit, onReplaceText: (String) -> Unit, replace: () -> Unit, replaceAll: () -> Unit, onClose: () -> Unit,
    options: ((NoteFindOptions) -> Unit)? = null,
    review: ((NoteEditorUiState, List<DocumentSelection>) -> Boolean)? = null,
) {
    var replaceExpanded by rememberSaveable { mutableStateOf(false) }
    var confirming by remember(state.blocks, state.revision, state.findQuery, state.replaceText,
        state.findOptions, state.canReplaceMatches) { mutableStateOf<List<DocumentSelection>?>(null) }
    val focus = remember { FocusRequester() }
    val replacement = remember { FocusRequester() }
    val showReplacement = replaceExpanded && state.canReplaceMatches
    val match = state.currentMatch
    val overLimit = state.matches.size > DocumentSearch.REVIEW_LIMIT
    val editable = match != null && state.blocks.any { it.id == match.blockId && it.acceptsReplacement() }
    val canApply = remember(showReplacement, state.blocks, match, state.replaceText) {
        showReplacement && editable && match != null &&
            DocumentSearch.prepare(state.blocks, listOf(match), state.replaceText) != null
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        // Keep Close and the two actions reachable without scrolling past a focused field.
        // On very short screens let the entire form scroll as a single unit.
        BoxWithConstraints(Modifier.heightIn(max = 320.dp).fillMaxWidth()) {
            val scrollAll = maxHeight < 224.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.4f
            val scroll = rememberScrollState()
            LaunchedEffect(showReplacement) {
                withFrameNanos { }
                if (showReplacement) replacement.requestFocus() else focus.requestFocus()
            }
            Column(Modifier.fillMaxWidth().then(if (scrollAll) Modifier.verticalScroll(scroll) else Modifier)
                .padding(horizontal = 10.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HaloTextField(state.findQuery, onQuery, modifier = Modifier.weight(1f).focusRequester(focus), singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (state.matches.size > 1) next() }),
                        label = { Text(uiText("Find")) }, kind = VoiceFieldKind.SEARCH, clearable = true)
                    IconButton(onClick = onClose) {
                        HaloIcon(R.drawable.ic_halo_action_close, uiText("Close find"))
                    }
                }
                Column(if (scrollAll) Modifier else Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
                    if (options != null) {
                        val filters = state.findOptions
                        val range = state.selection
                        val block = state.blocks.singleOrNull { it.id == range?.blockId && !it.isPendingDeletion() }
                        val pinned = filters.scope != null
                        EditorStrip {
                            if (pinned || block != null && range != null && range.start != range.end) {
                                FilterChip(pinned, onClick = {
                                    if (pinned) options(filters.clearScope())
                                    else if (block != null && range != null) options(filters.copy(
                                        scope = range.normalized(block.text.length), source = block.text))
                                }, label = { Text(stringResource(R.string.editor_note_scope)) })
                            }
                            FilterChip(filters.matchCase, { options(filters.copy(matchCase = !filters.matchCase)) },
                                label = { Text(stringResource(R.string.editor_note_case)) })
                            FilterChip(filters.wholeWords, { options(filters.copy(wholeWords = !filters.wholeWords)) },
                                label = { Text(stringResource(R.string.editor_note_words)) })
                        }
                        if (!filters.current(state.blocks)) Text(stringResource(R.string.editor_note_scope_stale),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (state.findQuery.isNotBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (match == null) uiText("No matches") else stringResource(R.string.note_find_position,
                                state.currentMatchIndex + 1, state.matches.size),
                                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelLarge)
                            IconButton(onClick = previous, enabled = state.matches.size > 1) {
                                HaloIcon(R.drawable.ic_halo_action_up, uiText("Previous match"))
                            }
                            IconButton(onClick = next, enabled = state.matches.size > 1) {
                                HaloIcon(R.drawable.ic_halo_action_down, uiText("Next match"))
                            }
                        }
                        if (match != null) {
                            val text = state.blocks.first { it.id == match.blockId }.text
                            val start = if (match.start <= 40) 0 else
                                text.offsetByCodePoints(match.start, -minOf(20, text.codePointCount(0, match.start)))
                            val end = text.offsetByCodePoints(match.end, minOf(40, text.codePointCount(match.end, text.length)))
                            val snippet = buildAnnotatedString {
                                if (start > 0) append("…")
                                append(text.substring(start, match.start))
                                withStyle(SpanStyle(background = MaterialTheme.colorScheme.primaryContainer,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer)) { append(text.substring(match.start, match.end)) }
                                append(text.substring(match.end, end))
                                if (end < text.length) append("…")
                            }
                            Text(snippet, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (state.canReplaceMatches) {
                        TextButton(onClick = { replaceExpanded = !replaceExpanded }) {
                            HaloIcon(if (replaceExpanded) R.drawable.ic_halo_action_up else R.drawable.ic_halo_action_down, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (replaceExpanded) stringResource(R.string.note_find_hide_replace) else uiText("Replace with"))
                        }
                    }
                    if (showReplacement) {
                        HaloTextField(state.replaceText, onReplaceText,
                            modifier = Modifier.fillMaxWidth().focusRequester(replacement),
                            label = { Text(uiText("Replace with")) }, kind = VoiceFieldKind.SEARCH, clearable = true)
                        if (match != null && state.replaceText.isEmpty()) {
                            Text(stringResource(R.string.notebook_empty_replacement), Modifier.padding(vertical = 6.dp),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (overLimit || match != null && !canApply) Text(stringResource(when {
                            overLimit -> R.string.editor_note_replace_long
                            !editable -> R.string.editor_note_replace_ref
                            else -> R.string.editor_note_replace_limit
                        }), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                if (showReplacement) {
                    HorizontalDivider()
                    EditorStrip {
                        FilledTonalButton(onClick = {
                            if (match != null && state.replaceText.isEmpty()) confirming = listOf(match)
                            else replace()
                        }, enabled = canApply, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(if (state.replaceText.isEmpty()) uiText("Remove") else uiText("Replace"))
                        }
                        TextButton(onClick = { confirming = state.matches }, enabled = match != null && !overLimit,
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.note_find_replace_all))
                        }
                    }
                }
            }
        }
    }
    confirming?.let { hits ->
        NoteReplacementReview(state, hits, allowSubset = review != null, close = { confirming = null }) { selected ->
            if (review != null) {
                if (review(state, selected)) confirming = null
            } else {
                confirming = null
                if (hits == state.matches) replaceAll() else replace()
            }
        }
    }
}

private fun NoteBlock.acceptsReplacement() = !isPendingDeletion() && type != NoteBlockType.REFERENCE &&
    refObjectId == null && language?.startsWith("halo-") != true

@Composable
private fun NoteReplacementReview(
    state: NoteEditorUiState, hits: List<DocumentSelection>, allowSubset: Boolean,
    close: () -> Unit, apply: (List<DocumentSelection>) -> Unit,
) {
    val source = remember(state.blocks) { state.blocks.associateBy(NoteBlock::id) }
    val available = remember(hits, source) { hits.filter { source[it.blockId]?.acceptsReplacement() == true } }
    var excluded by remember(hits) { mutableStateOf(emptySet<DocumentSelection>()) }
    val included = remember(excluded, available) { available.filterNot { it in excluded } }
    val edits = remember(state.blocks, state.replaceText, included) {
        DocumentSearch.prepare(state.blocks, included, state.replaceText)
    }
    val after = remember(edits) { edits?.blocks?.associateBy(NoteBlock::id).orEmpty() }
    val rows = remember(hits) { hits.withIndex().toList() }
    val removing = state.replaceText.isEmpty()
    val title = when {
        hits.size > 1 -> R.string.note_find_replace_all
        removing -> R.string.editor_note_remove_one
        else -> R.string.editor_note_change_one
    }
    EditorReview(stringResource(title), close, if (removing) uiText("Remove") else uiText("Replace"),
        enabled = edits != null && edits.blocks != state.blocks, onApply = { apply(included) }) {
        Text(stringResource(R.string.editor_note_replace_n, included.size, hits.size),
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        if (allowSubset && available.size > 1) Text(stringResource(if (removing) R.string.editor_note_delete_checked
            else R.string.editor_note_change_checked))
        if (included.isNotEmpty() && edits == null) Text(stringResource(R.string.editor_note_replace_limit),
            color = MaterialTheme.colorScheme.error)
        if (allowSubset && available.size > 1) EditorStrip {
            TextButton(onClick = { excluded = emptySet() }) { Text(uiText("Select all")) }
            TextButton(onClick = { excluded = available.toSet() }) { Text(uiText("Clear")) }
        }
        EditorResultPage(rows) { (index, hit) ->
            val block = source.getValue(hit.blockId)
            val editable = block.acceptsReplacement()
            val active = editable && hit !in excluded
            val label = stringResource(R.string.editor_note_replace_match, index + 1, block.position + 1)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (allowSubset) Checkbox(active, onCheckedChange = {
                    excluded = if (it) excluded - hit else excluded + hit
                }, enabled = editable, modifier = Modifier.semantics { contentDescription = label })
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            }
            if (!editable) Text(stringResource(R.string.editor_note_replace_ref), style = MaterialTheme.typography.bodySmall)
            val changed = edits?.ranges?.get(hit)
            if (active && changed != null) EditorCompare { showAfter ->
                if (showAfter) SelectedTextPreview(after.getValue(hit.blockId).text, changed)
                else SelectedTextPreview(block.text, hit)
            } else SelectedTextPreview(block.text, hit)
        }
    }
}
