package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.memory.MemoryScope
import com.halo.app.data.memory.memoryPageTag
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.runtime.cognition.memory.MemoryRetriever

private val groupLabels = mapOf(
    MemoryGroup.ALL to R.string.learnhub_mem_all, MemoryGroup.PREFERENCES to R.string.learnhub_mem_preferences,
    MemoryGroup.PEOPLE to R.string.learnhub_mem_people, MemoryGroup.PROJECTS to R.string.learnhub_mem_projects,
    MemoryGroup.DEVICES to R.string.learnhub_mem_devices, MemoryGroup.FACTS to R.string.learnhub_mem_facts,
    MemoryGroup.OTHER to R.string.learnhub_mem_other,
)
private val scopeLabels = mapOf(
    null to R.string.learnhub_mem_places, MemoryScope.GLOBAL to R.string.learnhub_mem_everywhere,
    MemoryScope.PROJECT to R.string.learnhub_mem_projects, MemoryScope.DEVICE to R.string.learnhub_mem_devices,
    MemoryScope.WORKSPACE_OBJECT to R.string.learnhub_mem_workspace,
)
private val sortLabels = mapOf(
    MemorySort.UPDATED to R.string.learnhub_mem_updated, MemorySort.USED to R.string.learnhub_mem_used,
    MemorySort.LAST_USED to R.string.learnhub_mem_last,
)

internal fun MemoryHubState.canShowMatches(search: String) = !loading && error == null && search == query

/** Metadata can outlive a page. Only offer tags on pages in the current, safe browse set. */
internal fun MemoryHubState.tagCompletions(search: String): List<String> {
    if (!canShowMatches(search) || pageMetadata.tags.isEmpty()) return emptyList()
    val text = search.trim()
    val prefix = when {
        text.isEmpty() || text == "#" -> ""
        !text.startsWith('#') -> return emptyList()
        else -> runCatching { memoryPageTag(text).first }.getOrNull() ?: return emptyList()
    }
    val visible = pages.asSequence()
        .filter { group.includes(it.kind) && (scope == null || scope == it.scope) }
        .map { it.id }.toSet()
    return pageMetadata.tags.asSequence()
        .filter { it.memoryId in visible && it.key.startsWith(prefix) && it.key != prefix }
        .distinctBy { it.key }.sortedBy { it.key }.take(5).map { it.label }.toList()
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryBrowseControls(
    state: MemoryHubState, query: String, onQuery: (String) -> Unit, onFocus: (Boolean) -> Unit,
    onGroup: (MemoryGroup) -> Unit, onScope: (MemoryScope?) -> Unit, onOrder: (MemorySort) -> Unit,
    onClear: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val tagSearch = query.trimStart().startsWith('#')
    val completions = remember(state, query, expanded) {
        if (tagSearch || expanded) state.tagCompletions(query) else emptyList()
    }
    val ready = state.canShowMatches(query)
    val filters = listOfNotNull(
        groupLabels[state.group].takeIf { state.group != MemoryGroup.ALL },
        scopeLabels[state.scope].takeIf { state.scope != null },
        sortLabels[state.sort].takeIf { query.isBlank() && state.sort != MemorySort.UPDATED },
    )
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        HaloTextField(query, { onQuery(it.take(MemoryRetriever.MAX_QUERY_CHARS)) }, VoiceFieldKind.SEARCH,
            Modifier.fillMaxWidth().onFocusChanged { onFocus(it.hasFocus) }, clearable = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); expanded = false }),
            maxChars = MemoryRetriever.MAX_QUERY_CHARS, label = { Text(stringResource(R.string.personal_memory_search)) },
            leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp)) })
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(expanded, { focus.clearFocus(); expanded = !expanded }, leadingIcon = {
                HaloIcon(R.drawable.halo_ic_filter, null, Modifier.size(18.dp))
            }, label = {
                Text(if (filters.isEmpty()) stringResource(R.string.learnhub_mem_filters)
                    else stringResource(R.string.learnhub_mem_active, filters.size))
            })
            if (ready && state.items.isNotEmpty()) {
                Text(stringResource(R.string.learnhub_mem_count, state.items.size),
                    modifier = Modifier.align(Alignment.CenterVertically).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (completions.isNotEmpty()) {
            Text(stringResource(R.string.personal_memory_tags), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                completions.forEach { label ->
                    AssistChip(onClick = {
                        focus.clearFocus()
                        expanded = false
                        onQuery("#$label")
                    }, label = { Text("#$label") })
                }
            }
        }
        if (expanded) {
            MemoryChoices(R.string.learnhub_mem_type, groupLabels, state.group, onGroup)
            MemoryChoices(R.string.learnhub_mem_scope, scopeLabels, state.scope, onScope)
            if (query.isBlank()) MemoryChoices(R.string.learnhub_mem_sort, sortLabels, state.sort, onOrder)
            FilledTonalButton(onClick = { expanded = false }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.learnhub_mem_show))
            }
        } else if (filters.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.group != MemoryGroup.ALL) ActiveMemoryFilter(R.string.learnhub_mem_type,
                    groupLabels.getValue(state.group)) { onGroup(MemoryGroup.ALL) }
                if (state.scope != null) ActiveMemoryFilter(R.string.learnhub_mem_scope,
                    scopeLabels.getValue(state.scope)) { onScope(null) }
                if (query.isBlank() && state.sort != MemorySort.UPDATED) ActiveMemoryFilter(R.string.learnhub_mem_sort,
                    sortLabels.getValue(state.sort)) { onOrder(MemorySort.UPDATED) }
            }
        }
        if (filters.isNotEmpty() || query.isNotBlank()) {
            if (ready && state.items.isEmpty() && completions.isEmpty() &&
                (query.isNotBlank() || state.group != MemoryGroup.ALL || state.scope != null)) {
                Text(stringResource(R.string.learnhub_mem_empty), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Text(stringResource(when {
                    tagSearch -> R.string.personal_memory_tag_hint
                    state.group != MemoryGroup.ALL || state.scope != null -> R.string.personal_memory_filter_hint
                    else -> R.string.personal_memory_query_hint
                }), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { expanded = false; onClear() }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.learnhub_mem_reset))
            }
        }
    }
}

@Composable
private fun ActiveMemoryFilter(category: Int, label: Int, clear: () -> Unit) {
    InputChip(selected = true, onClick = clear,
        label = { Text(stringResource(category) + " · " + stringResource(label)) },
        trailingIcon = {
            HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.personal_memory_remove_filter), Modifier.size(18.dp))
        })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> MemoryChoices(title: Int, choices: Map<T, Int>, selected: T, select: (T) -> Unit) {
    Text(stringResource(title), style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        choices.forEach { (value, label) ->
            FilterChip(value == selected, { select(value) }, label = { Text(stringResource(label)) })
        }
    }
}
