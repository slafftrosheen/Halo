package com.halo.app.ui.screens.notebook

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
import com.halo.app.R
import com.halo.app.cross.ExportCopy
import com.halo.app.data.memory.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.*
import com.halo.app.ui.toolkit.HaloRecordAuthority

internal enum class FactTask(val titleId: Int) {
    SOURCE(R.string.editor_facts_source), PIN(R.string.editor_facts_pin),
    FORGET(R.string.editor_facts_forget), EXPORT(R.string.editor_facts_export)
}

/** The review holds the exact rows shown, never a query that can match new facts later. */
@Composable
internal fun MemoryFactReview(task: FactTask, state: MemoryHubState, model: MemoryHubViewModel, busy: Boolean,
                             close: () -> Unit, open: (String) -> Unit) {
    val context = LocalContext.current.applicationContext
    val owner = remember { runCatching { HaloRecordAuthority.current(Graph.haloPause) }.getOrNull() }
    fun verify() = requireNotNull(owner).verify(context, Graph.haloPause)
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf(listOf<MemoryUiItem>()) }
    var reviewing by remember { mutableStateOf(false) }
    var writing by remember { mutableStateOf(false) }
    val browsing = task == FactTask.SOURCE || task == FactTask.PIN
    val pins = remember(state.pageMetadata) { state.pageMetadata.pinnedIds() }
    val limit = if (task == FactTask.FORGET) 12 else 100
    val chosen = selected.map { it.record }
    val valid = !state.loading && chosen.isNotEmpty() &&
        chosen.all { fact -> fact.matchesReview(state.pages.firstOrNull { it.id == fact.id }) }
    val matches = remember(state.items, state.pageMetadata, query) {
        val filter = query.trim().removePrefix("#")
        state.items.filter { item ->
            filter.isBlank() || item.record.content.contains(filter, ignoreCase = true) ||
                state.pageMetadata.tagsOf(item.record.id).any { it.label.contains(filter, ignoreCase = true) }
        }
    }
    val frozen = busy || writing
    EditorReview(stringResource(task.titleId), close,
        confirm = when {
            browsing || reviewing && task == FactTask.EXPORT -> null
            reviewing -> stringResource(R.string.editor_facts_final, selected.size)
            else -> stringResource(R.string.editor_facts_review, selected.size)
        }, enabled = valid && owner != null, busy = frozen, onApply = {
            if (!reviewing) reviewing = true
            else if (task == FactTask.FORGET) model.forgetReviewed(chosen, ::verify, close)
        }) {
        if (reviewing) {
            OutlinedButton({ reviewing = false }, enabled = !frozen) { Text(stringResource(R.string.editor_facts_reselect)) }
            Text(stringResource(if (task == FactTask.FORGET) R.string.editor_facts_lost else R.string.editor_facts_text),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            HaloTextField(query, { query = it }, enabled = !frozen, clearable = true, kind = VoiceFieldKind.SEARCH,
                maxChars = 100, label = { Text(uiText("Search memory")) }, modifier = Modifier.fillMaxWidth())
            Text(stringResource(R.string.editor_facts_visible, state.items.size), style = MaterialTheme.typography.bodySmall)
            if (task == FactTask.PIN) Text(stringResource(R.string.editor_facts_pinned))
            if (task == FactTask.FORGET) Text(stringResource(R.string.editor_facts_lost))
            if (matches.isEmpty()) Text(stringResource(R.string.editor_facts_none))
        }
        state.error?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error) }
        if (!valid && chosen.isNotEmpty()) {
            Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            TextButton({ selected = emptyList(); reviewing = false }, enabled = !frozen) { Text(stringResource(R.string.editor_refresh)) }
        }
        EditorResultPage(if (reviewing) selected else matches) { item ->
            val fact = item.record
            val checked = selected.any { it.record.id == fact.id }
            val enabled = !frozen && (checked || selected.size < limit)
            val pick = if (browsing || reviewing) Modifier else Modifier.toggleable(checked, enabled, Role.Checkbox) {
                selected = if (it) selected + item else selected.filterNot { old -> old.record.id == fact.id }
            }
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                color = if (checked && !reviewing) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(pick.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                    if (!browsing && !reviewing) Checkbox(checked, null, enabled = enabled)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val copy = memoryDetailCopy(item)
                        Text(copy.scope + " · " + localizedMemoryDate(fact.updatedAt), style = MaterialTheme.typography.labelMedium)
                        Text(fact.content, style = MaterialTheme.typography.bodyLarge)
                        if (task == FactTask.SOURCE) {
                            Text(copy.origin + " · " + copy.confirmation, style = MaterialTheme.typography.bodyMedium)
                            fact.evidence.map { it.kind }.distinct().forEach { kind ->
                                Text(uiText(MemoryPresentation.evidence(kind)), style = MaterialTheme.typography.labelLarge)
                            }
                            TextButton({ close(); open(fact.id) }, enabled = !frozen) { Text(stringResource(R.string.editor_facts_open)) }
                        }
                        if (task == FactTask.PIN) {
                            val pinned = fact.id in pins
                            FilterChip(pinned, { model.tagPage(fact, MEMORY_PIN, !pinned) }, enabled = !frozen,
                                label = { Text(stringResource(if (pinned) R.string.editor_facts_do_unpin else R.string.editor_facts_do_pin)) })
                        }
                    }
                }
            }
        }
        if (reviewing && task == FactTask.EXPORT) {
            val bytes = remember(chosen) { chosen.joinToString("\n\n") { it.content }.toByteArray() }
            ExportCopy(bytes.takeIf { valid }, "Halo memories.txt", "text/plain", checkSource = ::verify,
                checkBoundary = { model.verifyFacts(chosen) }, onBusy = { writing = it })
        }
    }
}
