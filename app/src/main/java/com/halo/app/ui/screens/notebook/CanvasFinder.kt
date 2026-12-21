package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.search.WorkspaceSearchHit
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** Moving the viewport must never toggle a multi-selection or leave a stale single-card action target. */
internal fun CanvasEditorUiState.withFinderTarget(id: String): CanvasEditorUiState =
    if (selectionMode || nodes.none { it.id == id }) this
    else copy(selectedNodeId = id, selectedNodeIds = setOf(id))

private enum class FinderScope(val title: Int, val types: Set<WorkspaceObjectType>) {
    ALL(R.string.canvas_find_all, emptySet()),
    NOTES(R.string.canvas_find_notes, setOf(WorkspaceObjectType.NOTE)),
    FILES(R.string.canvas_find_files, setOf(WorkspaceObjectType.FILE, WorkspaceObjectType.MEDIA)),
}

internal data class CanvasFinderRow(val card: CanvasNode, val preview: String?)

/** Only display current cards and snippets from the workspace search owner, in relevance order. */
internal fun canvasFinderRows(cards: List<CanvasNode>, hits: List<WorkspaceSearchHit>): List<CanvasFinderRow> {
    val index = cards.associateBy { it.id }
    return hits.distinctBy { it.nodeId }.mapNotNull { hit ->
        val card = index[hit.nodeId] ?: return@mapNotNull null
        if (card.refObjectId != hit.sourceObjectId) return@mapNotNull null
        val preview = when (card.type) {
            CanvasNodeType.SKETCH, CanvasNodeType.INK_SELECTION, CanvasNodeType.COMMENT, CanvasNodeType.SHAPE -> null
            else -> hit.snippet?.lineSequence()?.map { it.trim() }?.filter { it.isNotBlank() }?.joinToString(" · ")
        }
        CanvasFinderRow(card, preview)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CanvasFinder(
    state: CanvasEditorUiState,
    search: suspend (String, Set<WorkspaceObjectType>) -> List<WorkspaceSearchHit>,
    onDismiss: () -> Unit,
    onJump: (String) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var scope by rememberSaveable { mutableStateOf(FinderScope.ALL) }
    val term = query.trim()
    var retry by remember(term, scope, state.nodes, state.references, state.saveState) { mutableIntStateOf(0) }
    val references = remember(state.references) { state.references.associateBy { it.id.value } }
    // Replacing the result state immediately removes stale rows during the debounce window.
    val results = key(term, scope, state.nodes, state.references, state.saveState, retry) {
        produceState<Result<List<CanvasFinderRow>>?>(null) {
            if (term.isEmpty()) {
                val rows = state.nodes.asSequence()
                    .filter { scope == FinderScope.ALL || references[it.refObjectId]?.type in scope.types }
                    .sortedWith(compareBy<CanvasNode> { it.y }.thenBy { it.x }.thenBy { it.id })
                    .map { CanvasFinderRow(it, null) }.toList()
                value = Result.success(rows)
            } else {
                // Debounce typing only. A deliberate retry should show the new result immediately.
                if (retry == 0) delay(225)
                value = try {
                    Result.success(canvasFinderRows(state.nodes, search(term, scope.types)))
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Result.failure(error)
                }
            }
        }
    }.value
    val rows = results?.getOrNull().orEmpty()
    LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.9f).imePadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item("controls") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.canvas_find_title),
                    modifier = Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.canvas_find_close)) }
            }
            HaloTextField(query, { query = it.take(160) }, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.canvas_find_query)) }, singleLine = true,
                kind = VoiceFieldKind.SEARCH, clearable = true, maxChars = 160)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FinderScope.entries.forEach { choice ->
                    FilterChip(scope == choice, { scope = choice }, modifier = Modifier.heightIn(min = 48.dp),
                        label = { Text(stringResource(choice.title)) })
                }
            }
        }
        item("status") {
            Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
                when {
                    results == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    results.isFailure -> {
                        Text(stringResource(R.string.canvas_find_failed))
                        OutlinedButton(onClick = { retry++ }) { Text(stringResource(R.string.canvas_find_retry)) }
                    }
                    rows.isEmpty() -> {
                        Text(stringResource(if (state.nodes.isEmpty()) R.string.canvas_find_empty else R.string.canvas_find_none))
                        if (scope != FinderScope.ALL || term.isNotEmpty()) {
                            OutlinedButton(onClick = { scope = FinderScope.ALL; query = "" }) {
                                Text(stringResource(R.string.canvas_find_reset))
                            }
                        }
                    }
                    else -> Text(stringResource(R.string.canvas_find_jump, rows.size),
                        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        items(rows, key = { "card:" + it.card.id }) { row ->
            val card = row.card
            val title = canvasListTitle(card, references[card.refObjectId]?.title)
            Surface(onClick = { onJump(card.id) }, modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                Row(Modifier.heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CanvasKindIcon(card, CanvasAppearance())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(canvasKindName(card.type), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(title.lineSequence().first(), maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall)
                        row.preview?.takeIf { it.isNotBlank() && it != title.lineSequence().first() }?.let {
                            Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
