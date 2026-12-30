package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.wasm.*
import kotlinx.coroutines.*
import androidx.compose.ui.semantics.clearAndSetSemantics

internal enum class ProjectReviewTab(val label: Int) {
    CHANGES(R.string.editor_project_working), COMMITS(R.string.editor_project_history),
    LIBRARIES(R.string.editor_project_manifest), OUTPUT(R.string.editor_project_build_log),
}

internal data class ProjectBuildLog(val source: String, val snapshot: CodeProject, val outcome: CommandOutcome, val output: String)

@Composable
internal fun ProjectReviewDeck(
    store: ProjectStore, folder: ProjectStore.Folder, allowed: () -> Boolean,
    buffers: ProjectBuffers, initial: ProjectReviewTab, log: ProjectBuildLog?,
    onClose: () -> Unit, onOpen: (String) -> Unit, onControl: (Int) -> Unit, onDrafts: () -> Unit,
) {
    var tab by remember { mutableStateOf(initial) }
    var attempt by remember { mutableIntStateOf(0) }
    val result = key(folder, attempt) {
        produceState<Result<ProjectReviewData>?>(null) {
            value = withContext(Dispatchers.IO) { runCatching { store.reviewData(folder, allowed) } }
        }.value
    }
    val data = result?.getOrNull()
    val drafts = buffers.changed
    EditorReview(stringResource(R.string.editor_project_review), onClose) {
        EditorStrip {
            for (item in ProjectReviewTab.entries) FilterChip(item == tab, { tab = item },
                label = { Text(stringResource(item.label)) })
        }
        if (drafts.isNotEmpty()) {
            FilledTonalButton(onDrafts) { Text(stringResource(R.string.editor_project_review_drafts)) }
            Text(stringResource(R.string.editor_project_save_first), style = MaterialTheme.typography.bodySmall)
            EditorStrip {
                for (draft in drafts) OutlinedButton({ onOpen(draft.base.path) }) {
                    Text("● " + draft.base.path, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (tab == ProjectReviewTab.OUTPUT) {
            ProjectOutput(log)
            return@EditorReview
        }
        if (result == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@EditorReview
        }
        EditorStrip {
            TextButton({ attempt++ }) { Text(stringResource(R.string.git_refresh)) }
            val dependencies = tab == ProjectReviewTab.LIBRARIES
            OutlinedButton({ onControl(if (dependencies) 2 else 1) }, enabled = drafts.isEmpty()) {
                Text(stringResource(if (dependencies) R.string.git_libraries else R.string.git_changes))
            }
        }
        if (data == null) {
            Text(stringResource(R.string.editor_project_load_error), color = MaterialTheme.colorScheme.error)
            return@EditorReview
        }
        val state = data.git
        if (tab == ProjectReviewTab.LIBRARIES) {
            ProjectDependencyReview(data, onOpen)
        } else if (state == null) {
            Text(stringResource(R.string.git_stale), color = MaterialTheme.colorScheme.error)
        } else {
            Text(listOfNotNull(state.branch, state.head?.take(10)).joinToString(" · "), fontFamily = FontFamily.Monospace)
            when (tab) {
                ProjectReviewTab.CHANGES -> ProjectSavedDiff(folder, state, allowed)
                ProjectReviewTab.COMMITS -> {
                    Text(stringResource(R.string.editor_project_history_hint), style = MaterialTheme.typography.bodySmall)
                    val entries = data.commits
                    if (entries == null) Text(stringResource(R.string.editor_project_load_error), color = MaterialTheme.colorScheme.error)
                    else if (entries.isEmpty()) Text(stringResource(R.string.editor_project_history_empty))
                    else EditorResultPage(entries) { entry ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(entry.subject.ifBlank { "—" }, style = MaterialTheme.typography.titleSmall)
                            SelectionContainer {
                                Text(entry.id, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                else -> Unit
            }
        }
    }
}

@Composable
internal fun ProjectSavedDiff(folder: ProjectStore.Folder, git: LocalGit.State, allowed: () -> Boolean) {
    if (git.clean) {
        Text(stringResource(R.string.git_clean))
        return
    }
    var query by remember(git) { mutableStateOf("") }
    var selected by remember(git) { mutableStateOf<String?>(null) }
    val target = selected
    if (target == null) {
        Text(stringResource(R.string.git_changed, git.changes.size), style = MaterialTheme.typography.titleMedium)
        if (git.changes.size > 8) OutlinedTextField(query, { query = it.take(128) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.project_find)) })
        val entries = remember(query, git) { git.changes.filter { it.contains(query.trim(), true) } }
        if (entries.isEmpty()) Text(uiText("No matches"))
        EditorResultPage(entries) { path ->
            val mark = when (path) {
                !in git.base -> "+"
                !in git.work -> "−"
                else -> "Δ"
            }
            OutlinedButton({ selected = path }, modifier = Modifier.fillMaxWidth()) {
                Text("$mark  $path", Modifier.fillMaxWidth(), fontFamily = FontFamily.Monospace)
            }
        }
    } else {
        TextButton({ selected = null }) { Text("‹ " + stringResource(R.string.editor_project_working)) }
        Text(target, style = MaterialTheme.typography.titleSmall, fontFamily = FontFamily.Monospace)
        val result = key(git, target) {
            produceState<Result<List<LineChange>?>?>(null) {
                value = withContext(Dispatchers.IO) { runCatching { LocalGit(folder.directory, allowed).reviewDiff(git, target) } }
            }.value
        }
        val changes = result?.getOrNull()
        when {
            result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            result.isFailure -> Text(stringResource(R.string.git_stale), color = MaterialTheme.colorScheme.error)
            changes == null -> Text(stringResource(R.string.editor_project_diff_large))
            else -> ProjectDiffReview(changes)
        }
    }
}

@Composable
private fun ProjectDependencyReview(data: ProjectReviewData, open: (String) -> Unit) {
    val pins = data.pins
    if (pins == null) Text(stringResource(R.string.pkg_invalid), color = MaterialTheme.colorScheme.error)
    else SourceStatus(pins)
    if (data.manifests.isEmpty()) Text(stringResource(R.string.editor_project_no_manifest))
    for (manifest in data.manifests) {
        HorizontalDivider()
        Text(manifest.path, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Monospace)
        if (manifest.invalid) Text(stringResource(R.string.pkg_formats), color = MaterialTheme.colorScheme.error)
        manifest.specs?.let { requests ->
            if (requests.isEmpty()) Text(stringResource(R.string.pkg_empty))
            for (request in requests) Text(request.label, fontFamily = FontFamily.Monospace)
        }
        var expanded by remember(manifest) { mutableStateOf(false) }
        EditorStrip {
            TextButton({ expanded = !expanded }) { Text(uiText(if (expanded) "Hide" else "Preview")) }
            OutlinedButton({ open(manifest.path) }) { Text(stringResource(R.string.editor_project_jump)) }
        }
        if (expanded) SelectionContainer {
            Text(manifest.text, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}

@Composable
private fun ProjectOutput(log: ProjectBuildLog?) {
    if (log == null) {
        Text(stringResource(R.string.editor_project_empty_log))
        Text(stringResource(R.string.editor_project_build_help), style = MaterialTheme.typography.bodySmall)
        return
    }
    Text(log.source, fontFamily = FontFamily.Monospace)
    Text(uiText(log.outcome.recovery), style = MaterialTheme.typography.titleMedium)
    if (log.output.isNotEmpty()) {
        // Use the same plain output boundary as the execution review. No links, commands or assistant context.
        Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.medium) {
            Text(log.output, Modifier.fillMaxWidth().padding(12.dp).clearAndSetSemantics { },
                fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
        }
    }
    val project = log.snapshot
    Text(stringResource(R.string.editor_project_build_items, project.files.size, project.files.values.sumOf { it.toByteArray().size }))
    var path by remember(log) { mutableStateOf(project.entry) }
    ProjectTabs(project.files.keys.toList(), path) { path = it }
    Text(project.files.getValue(path), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
}
