package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.runtime.cognition.workload.SemanticReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive

// A fresh identity is important when someone edits and resubmits the same words.
private class SubmittedQuery(val term: String)

internal data class RelatedSourceMatch(val id: String, val excerpts: List<String>)

/** Keep the service ranking and one card per source. Never combine excerpts from different revisions. */
internal fun relatedMatches(hits: List<SemanticReference>, visible: Set<String>): List<RelatedSourceMatch> =
    hits.asSequence().filter {
        it.workspace == "personal" && it.score.isFinite() && it.sourceId in visible && relatedSourceKind(it.sourceId) != null
    }.take(8).groupBy { it.sourceId }.map { (id, entries) ->
        val revision = entries.first().sourceVersion
        RelatedSourceMatch(id, entries.filter { it.sourceVersion == revision }
            .map { it.excerpt.trim().take(1024) }.filter { it.isNotBlank() }.distinct())
    }

/** Only an explicit Search starts embedding. Leaving this pane cancels its request. */
@Composable
internal fun NotebookRelatedResults(
    choices: List<LocalSearchSourceChoice>,
    approved: Set<String>,
    search: suspend (String) -> List<SemanticReference>,
    open: (String) -> Unit,
    manage: () -> Unit,
    modifier: Modifier = Modifier,
    queryState: MutableState<String> = remember { mutableStateOf("") },
    librarySearch: ((String?) -> Unit)? = null,
    loadingSources: Boolean = false,
    failedSources: Boolean = false,
    manageSelected: () -> Unit = manage,
    repliesEnabled: Boolean = false,
) {
    val focus = LocalFocusManager.current
    val visible = remember(choices, approved) { choices.filter { it.id in approved }.associateBy { it.id } }
    val usable = !loadingSources && !failedSources && visible.isNotEmpty()
    var query by queryState
    // Keep the draft, cancel the request and discard excerpts if the approved set changes.
    var request by remember(approved, visible, usable) { mutableStateOf<SubmittedQuery?>(null) }
    var results by remember(approved, visible, usable) { mutableStateOf<List<RelatedSourceMatch>?>(null) }
    var error by remember(approved, visible, usable) { mutableStateOf<String?>(null) }
    var stopped by remember(approved, visible, usable) { mutableStateOf(false) }
    var expandedScope by remember(approved) { mutableStateOf(false) }
    val currentSearch by rememberUpdatedState(search)
    fun edit(text: String) {
        request = null
        results = null
        error = null
        stopped = false
        query = text.take(4096)
    }
    fun submit() {
        if (request != null || query.isBlank() || !usable) return
        focus.clearFocus()
        expandedScope = false
        stopped = false
        error = null
        results = null
        request = SubmittedQuery(query.trim())
    }
    val pending = request
    LaunchedEffect(pending) {
        val active = pending ?: return@LaunchedEffect
        try {
            val hits = currentSearch(active.term)
            ensureActive()
            if (request === active) results = relatedMatches(hits, visible.keys)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (request === active) error = localSearchUserErrorMessage(failure)
        } finally {
            if (request === active) request = null
        }
    }

    val rows = results
    val running = pending != null
    val failure = error
    LazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 16.dp)) {
        item("scope") {
            FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                val toggle = stringResource(if (expandedScope) R.string.related_picker_hide else R.string.related_picker_show)
                Row(Modifier.heightIn(min = 48.dp)
                    .clickable(onClickLabel = toggle, role = Role.Button, enabled = usable) {
                        focus.clearFocus()
                        expandedScope = !expandedScope
                    }, verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.related_scope, approved.size), modifier = Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (usable) HaloIcon(R.drawable.halo_ic_chevron_down, null,
                        Modifier.size(20.dp).rotate(if (expandedScope) 180f else 0f))
                }
                TextButton(onClick = { focus.clearFocus(); manage() }, modifier = Modifier.heightIn(min = 48.dp)) {
                    HaloIcon(HaloGlyph.SETTINGS, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.related_settings))
                }
            }
        }
        if (expandedScope && usable) item("selected") {
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Text(stringResource(if (repliesEnabled) R.string.related_picker_replies_on else R.string.related_picker_replies_off),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    visible.values.take(4).forEach { RelatedSourceTitle(it) }
                    if (visible.size > 4) TextButton(onClick = manageSelected, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.related_picker_see_all, visible.size))
                    }
                }
            }
        }
        if (usable && visible.size < approved.size) item("unavailable") {
            Text(stringResource(R.string.related_picker_unavailable, approved.size - visible.size),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item("query") {
            HaloTextField(query, ::edit, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.related_query)) },
                clearable = true, maxChars = 4096,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }))
        }
        item("submit") {
            val target = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            if (running) {
                OutlinedButton(onClick = { request = null; stopped = true }, modifier = target) {
                    Text(uiText("Stop"))
                }
            } else {
                Button(onClick = ::submit, enabled = usable && query.isNotBlank(), modifier = target) {
                    HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (failure == null) uiText("Find related content") else uiText("Try again"))
                }
            }
        }
        item("status") {
            Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (running || loadingSources) LinearProgressIndicator(Modifier.fillMaxWidth())
                val message = when {
                    loadingSources -> uiText("Loading…")
                    failedSources -> stringResource(R.string.related_sources_error)
                    !usable -> stringResource(R.string.related_picker_choose_again)
                    running -> uiText("Working locally…")
                    failure != null -> localSearchErrorCopy(failure)
                    stopped -> stringResource(R.string.related_picker_stopped)
                    rows == null -> stringResource(R.string.related_hint)
                    rows.isEmpty() -> stringResource(R.string.related_no_results)
                    else -> stringResource(R.string.related_found, rows.size)
                }
                Text(message, style = MaterialTheme.typography.bodyMedium,
                    color = if (failure == null && !failedSources) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
            }
        }
        if (librarySearch != null && !loadingSources && (!usable || failure != null || rows?.isEmpty() == true)) {
            item("library") {
                val words = query.trim().takeIf { it.length in 1..500 }
                RelatedLibrarySearchButton(enabled = true, reuseQuery = words != null) {
                    focus.clearFocus()
                    librarySearch(words)
                }
            }
        }
        items(rows.orEmpty(), key = { "hit:" + it.id }) { hit ->
            val source = visible[hit.id] ?: return@items
            val action = uiText("Open source")
            val excerpts = hit.excerpts.filterNot { it == source.title }
            var expanded by remember(hit) { mutableStateOf(false) }
            var clipped by remember(hit) { mutableStateOf(false) }
            Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()) {
                Column {
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClickLabel = action) {
                        if (results === rows && hit.id in approved) open(hit.id)
                    }.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            RelatedSourceTitle(source)
                            if (expanded) excerpts.forEachIndexed { index, text ->
                                if (index != 0) HorizontalDivider(Modifier.padding(vertical = 6.dp))
                                Text(text, style = MaterialTheme.typography.bodyMedium)
                            } else excerpts.firstOrNull()?.let { text ->
                                Text(text, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    onTextLayout = { clipped = it.hasVisualOverflow })
                            }
                        }
                        HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(20.dp))
                    }
                    if (expanded || clipped || excerpts.size > 1) TextButton(onClick = { expanded = !expanded },
                        modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 4.dp)) {
                        Text(when {
                            expanded -> stringResource(R.string.related_picker_collapse)
                            excerpts.size > 1 -> stringResource(R.string.related_picker_passages, excerpts.size)
                            else -> stringResource(R.string.related_picker_expand)
                        })
                    }
                }
            }
        }
    }
}
