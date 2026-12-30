package com.halo.app.ui.everyday

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.everyday.organizer.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip

@Composable
internal fun PlannerSubtasks(
    state: OrganizerPageState, close: () -> Unit, open: (String) -> Unit, add: (String?) -> Unit,
    complete: (OrganizerRecord) -> Unit,
) {
    var search by rememberSaveable { mutableStateOf("") }
    var hideDone by rememberSaveable { mutableStateOf(false) }
    val parent = state.selected?.takeIf { it.kind == OrganizerKind.TASK && it.status == OrganizerStatus.ACTIVE }
    val children = state.subtasks.filter { it.parentId == parent?.id && it.kind == OrganizerKind.TASK }
    val done = children.count { it.status == OrganizerStatus.COMPLETED }
    EditorReview(stringResource(if (parent != null) R.string.editor_subtasks else R.string.editor_plan_children), close,
        confirm = if (parent == null) uiText("Add task") else uiText("Add subtask"), busy = state.busy,
        enabled = !state.kids && !state.loading && state.error == null, onApply = { close(); add(parent?.id) }) {
        state.error?.let { EverydayMessage(it, true) }
        if (parent == null) {
            if (state.parentTasks.isEmpty()) Text(stringResource(R.string.editor_plan_no_tasks))
            else {
                OutlinedTextField(search, { search = it.take(200) }, modifier = Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text(uiText("Find a parent task")) })
                val matching = state.parentTasks.filter { it.title.contains(search.trim(), true) }
                if (matching.isEmpty()) Text(uiText("No matches"))
                EditorResultPage(matching) { task ->
                    OutlinedButton({ open(task.id) }, Modifier.fillMaxWidth(), enabled = !state.busy) { Text(task.title) }
                }
            }
        } else {
            Text(parent.title, style = MaterialTheme.typography.titleMedium)
            if (children.isNotEmpty()) {
                Text(stringResource(R.string.editor_plan_subtasks, done, children.size),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelLarge)
                LinearProgressIndicator(progress = { done.toFloat() / children.size }, modifier = Modifier.fillMaxWidth())
                EditorStrip {
                    FilterChip(!hideDone, { hideDone = false }, label = { Text(uiText("All")) })
                    FilterChip(hideDone, { hideDone = true }, label = { Text(stringResource(R.string.note_nav_remaining)) })
                }
                EditorResultPage(children.filterNot { hideDone && it.status == OrganizerStatus.COMPLETED }) { child ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (child.repeat == null) Checkbox(child.status == OrganizerStatus.COMPLETED,
                            { complete(child) }, modifier = Modifier.semantics { contentDescription = child.title }, enabled = !state.busy)
                        TextButton({ close(); open(child.id) }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !state.busy) {
                            Text(child.title)
                        }
                    }
                }
            }
        }
    }
}
