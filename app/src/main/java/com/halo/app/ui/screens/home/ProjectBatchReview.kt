package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.wasm.ProjectStore
import kotlinx.coroutines.*

@Composable
internal fun ProjectBatchReview(
    store: ProjectStore, folder: ProjectStore.Folder, buffers: ProjectBuffers, allowed: () -> Boolean,
    busy: Boolean, error: Int, close: () -> Unit, save: (ProjectStore.ChangeReview) -> Unit,
) {
    val drafts = remember(folder) { buffers.changed.map { ProjectStore.Edit(it.base, it.edit.text) } }
    val valid = remember(drafts) { drafts.filter { (sourceBytes(it.replacement) ?: Int.MAX_VALUE) <= SOURCE_LIMIT } }
    var selected by remember(drafts) { mutableStateOf(valid) }
    var attempt by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(valid.firstOrNull()) }
    val result = key(selected, attempt) {
        produceState<Result<ProjectStore.ChangeReview>?>(null) {
            if (selected.isNotEmpty()) {
                val frozen = selected
                value = withContext(Dispatchers.IO) {
                    runCatching { store.reviewChanges(folder, frozen, allowed) }
                }
            }
        }.value
    }
    val review = result?.getOrNull()
    val current = selected.all { edit ->
        buffers.tabs.any { it.base === edit.source && it.edit.text == edit.replacement }
    }
    EditorReview(stringResource(R.string.editor_project_review_drafts), close,
        stringResource(R.string.editor_project_review_save, selected.size),
        enabled = current && review != null && review.edits == selected,
        busy = busy, onApply = { if (review != null && allowed() && current) save(review) }) {
        Text(stringResource(R.string.editor_project_save_scope), style = MaterialTheme.typography.bodyMedium)
        if (error != 0 || !current || result?.isFailure == true) {
            Text(stringResource(R.string.editor_project_save_conflict), color = MaterialTheme.colorScheme.error)
        }
        EditorStrip {
            TextButton({ selected = valid }, enabled = selected != valid && !busy) { Text(uiText("Select all")) }
            TextButton({ selected = emptyList() }, enabled = selected.isNotEmpty() && !busy) { Text(uiText("Clear")) }
            if (result?.isFailure == true) OutlinedButton({ attempt++ }, enabled = !busy) {
                Text(stringResource(R.string.git_refresh))
            }
        }
        if (selected.isNotEmpty() && result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (review != null) Text(listOfNotNull(review.snapshot.branch, review.snapshot.head?.take(8)).joinToString(" · "),
            fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelLarge)
        for (edit in drafts) key(edit) {
            val path = edit.source.path
            val show = expanded === edit
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = edit in selected, onCheckedChange = { include ->
                    selected = if (include) valid.filter { it in selected || it === edit } else selected - edit
                }, enabled = !busy && edit in valid, modifier = Modifier.semantics { contentDescription = path })
                TextButton({ expanded = if (show) null else edit }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(path, Modifier.weight(1f), fontFamily = FontFamily.Monospace)
                    com.halo.app.ui.icons.HaloIcon(if (show) R.drawable.ic_halo_action_up else R.drawable.ic_halo_action_down, null)
                }
            }
            if (edit !in valid) Text(stringResource(R.string.editor_project_bad_length), color = MaterialTheme.colorScheme.error)
            if (show) {
                val changes by produceState<List<com.halo.app.wasm.LineChange>?>(null, edit) {
                    value = withContext(Dispatchers.Default) { com.halo.app.wasm.changedLines(edit.source.text, edit.replacement) }
                }
                val diff = changes
                if (diff == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else ProjectDiffReview(diff)
            }
        }
    }
}
