package com.halo.app.ui.screens.notebook

import android.text.format.DateFormat
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.*
import java.util.Date
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@Composable
internal fun NoteHistoryPanel(
    review: NoteHistoryReview, state: NoteEditorUiState, model: NoteEditorViewModel, candidates: List<WorkspaceObject>,
) {
    val context = LocalContext.current
    val current = state.canCompare && model.matchesHistory(review)
    val restoring = review.restore
    val partial = review.selected.isNotEmpty()
    val result = if (current && !review.other) review.restored() else null
    val label = when {
        result == null -> null
        restoring -> stringResource(if (partial) R.string.editor_history_apply_some else R.string.editor_history_apply)
        partial -> stringResource(R.string.editor_history_partial, review.selected.size)
        else -> stringResource(R.string.editor_history_preview)
    }
    fun close() {
        if (review.restore && current) review.restore = false else model.historyReview.value = null
    }
    key(review, restoring) {
        EditorReview(stringResource(R.string.editor_compare_versions), ::close, confirm = label,
            enabled = result != null, onApply = {
                if (model.matchesHistory(review)) {
                    if (review.restore) model.restoreHistory(review) else review.restore = true
                }
            }) {
            if (!current) {
                Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
                TextButton(model::openHistory, enabled = state.canCompare) { Text(uiText("Refresh")) }
                return@EditorReview
            }
            if (restoring && result != null) {
                Text(stringResource(if (partial) R.string.editor_history_partial_check else R.string.editor_history_check))
                MergePageSummary(result.title, result.pageSettings)
                val blocks = if (partial) result.blocks.filter { it.id in review.selected } else result.blocks
                Text(stringResource(R.string.editor_combine_size, blocks.size), style = MaterialTheme.typography.labelLarge)
                EditorResultPage(blocks) { block ->
                    HorizontalDivider()
                    MergeBlock(block)
                }
                return@EditorReview
            }
            EditorStrip {
                FilterChip(!review.other, { review.other = false }, label = { Text(stringResource(R.string.editor_history_edits)) })
                FilterChip(review.other, { review.other = true }, label = { Text(stringResource(R.string.editor_history_files)) })
            }
            if (review.other) {
                OtherNoteComparison(review, candidates, model)
            } else {
                HistoryPosition(review)
                Text(stringResource(R.string.editor_history_explain), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (review.mark == null) {
                    OutlinedButton({
                        if (model.matchesHistory(review)) {
                            model.markHistory(review, false)
                            Toast.makeText(context, R.string.editor_history_saved, Toast.LENGTH_SHORT).show()
                        }
                    }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.editor_history_mark)) }
                } else TextButton({ model.markHistory(review, true) }) { Text(stringResource(R.string.editor_history_remove)) }
                review.earlier?.let { previous ->
                    HistoryChanges(previous.version, review.current.version, review)
                }
            }
        }
    }
}

@Composable
private fun HistoryPosition(review: NoteHistoryReview) {
    val past = review.history
    if (past.isEmpty() && review.mark == null) {
        Text(stringResource(R.string.editor_history_empty))
        return
    }
    if (review.mark != null) EditorStrip {
        FilterChip(review.index == -1, { review.choose(-1) }, label = { Text(stringResource(R.string.editor_history_marked)) })
        if (past.isNotEmpty()) FilterChip(review.index >= 0, { review.choose(0) },
            label = { Text(stringResource(R.string.editor_history_latest)) })
    }
    val version = review.earlier ?: return
    val timestamp = DateFormat.getTimeFormat(LocalContext.current).format(Date(version.recordedAt))
    if (review.index < 0) Text(timestamp, style = MaterialTheme.typography.labelLarge) else {
        Text(stringResource(R.string.editor_history_step, past.size - review.index, past.size, timestamp),
            style = MaterialTheme.typography.titleSmall)
        if (past.size > 1) {
            var progress by remember(review.index) { mutableFloatStateOf((past.lastIndex - review.index).toFloat()) }
            Slider(progress, { progress = it }, valueRange = 0f..past.lastIndex.toFloat(),
                steps = if (past.size < 18) past.size - 2 else 0,
                onValueChangeFinished = { review.choose(past.lastIndex - progress.roundToInt()) })
            EditorStrip {
                TextButton({ review.choose(review.index + 1) }, enabled = review.index < past.lastIndex) {
                    Text(stringResource(R.string.editor_history_older))
                }
                TextButton({ review.choose(review.index - 1) }, enabled = review.index > 0) {
                    Text(stringResource(R.string.editor_history_newer))
                }
            }
        }
    }
}

@Composable
private fun OtherNoteComparison(
    review: NoteHistoryReview, candidates: List<WorkspaceObject>, model: NoteEditorViewModel,
) {
    val selected = review.otherId
    val choices = remember(candidates, model) {
        candidates.filter { it.type == WorkspaceObjectType.NOTE && it.id.value != model.noteId }
    }
    Text(stringResource(R.string.editor_history_other_help), style = MaterialTheme.typography.bodyMedium)
    if (selected == null) {
        HaloTextField(review.query, { review.query = it }, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
            singleLine = true, maxChars = 160, label = { Text(stringResource(R.string.editor_history_search)) })
        val found = choices.filter { it.title.contains(review.query.trim(), ignoreCase = true) }
        if (found.isEmpty()) Text(stringResource(R.string.editor_history_no_match))
        EditorResultPage(found) { item ->
            TextButton({ review.otherId = item.id.value }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(item.title.ifBlank { uiText("Untitled note") }, Modifier.weight(1f))
            }
        }
        return
    }
    TextButton({ review.otherId = null }) { Text(stringResource(R.string.editor_history_choose)) }
    if (choices.none { it.id.value == selected }) {
        Text(stringResource(R.string.editor_history_missing), color = MaterialTheme.colorScheme.error)
        return
    }
    key(selected) {
        val saved by remember(selected) {
            model.compareSaved(selected).catch { emit(null) }.map { false to it }
        }.collectAsStateWithLifecycle(initialValue = true to null)
        val note = saved.second
        if (saved.first) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if (note == null) Text(stringResource(R.string.editor_history_missing), color = MaterialTheme.colorScheme.error)
        else {
            Text(note.title, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.editor_history_watch, note.revision), style = MaterialTheme.typography.labelLarge)
            HistoryChanges(review.current.version, NoteVersion(note), null)
        }
    }
}

@Composable
private fun HistoryChanges(first: NoteVersion, second: NoteVersion, review: NoteHistoryReview?) {
    key(first, second, review) {
        val computed by produceState<NoteComparison?>(null) {
            value = withContext(Dispatchers.Default) { NoteComparison(first, second, sameNote = review != null) }
        }
        val comparison = computed
        if (comparison == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            HistoryDifferenceList(first, second, comparison, review)
        }
    }
}

@Composable
private fun HistoryDifferenceList(
    first: NoteVersion, second: NoteVersion, comparison: NoteComparison, review: NoteHistoryReview?,
) {
    val before = stringResource(if (review == null) R.string.editor_history_here else R.string.editor_history_earlier)
    val after = stringResource(if (review == null) R.string.editor_history_files else R.string.editor_history_here)
    HorizontalDivider()
    if (!comparison.changed) {
        Text(stringResource(R.string.editor_history_same))
        return
    }
    if (comparison.titleChanged || comparison.pageChanged) {
        EditorCompare(before, after) { next ->
            val version = if (next) second else first
            MergePageSummary(version.title, version.page)
        }
    }
    Text(stringResource(R.string.editor_changes, comparison.changes.size), style = MaterialTheme.typography.titleSmall)
    if (review != null && comparison.changes.any { it.before != null && it.after != null && it.kind != NoteDelta.MOVED })
        Text(stringResource(R.string.editor_history_partial_help), style = MaterialTheme.typography.bodySmall)
    EditorResultPage(comparison.changes) { change ->
        HorizontalDivider()
        val label = when (change.kind) {
            NoteDelta.ADDED -> R.string.editor_history_added
            NoteDelta.REMOVED -> R.string.editor_history_removed
            NoteDelta.EDITED -> R.string.editor_history_updated
            NoteDelta.MOVED -> R.string.editor_history_moved
            NoteDelta.FORMATTING -> R.string.editor_history_format
            NoteDelta.REVIEW -> R.string.editor_history_comments
        }
        Text(stringResource(label), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        EditorCompare(before, after) { next ->
            val block = if (next) change.after else change.before
            if (block != null) MergeBlock(block)
            else Text(stringResource(R.string.editor_history_no_block), style = MaterialTheme.typography.bodyMedium)
        }
        if (review != null && change.before != null && change.after != null && change.kind != NoteDelta.MOVED) {
            val id = change.before.id
            val checked = id in review.selected
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked,
                role = Role.Checkbox, onValueChange = { on ->
                    review.selected = if (on) review.selected + id else review.selected - id
                }), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Checkbox(checked, null)
                Text(stringResource(R.string.editor_history_selected), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
