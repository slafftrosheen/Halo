package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.cross.TextDesk
import com.halo.app.data.notebook.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.ui.toolkit.HaloRecordAuthority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun NotePassageReview(
    passage: NotePassage, state: NoteEditorUiState, model: NoteEditorViewModel, choices: List<WorkspaceObject>,
    close: () -> Unit, open: (String, String) -> Unit, study: () -> Unit,
) = key(passage) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var desk by remember { mutableStateOf<Int?>(null) }
    var choose by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf(state.title.take(80)) }
    var query by remember { mutableStateOf("") }
    var board by remember { mutableStateOf<String?>(null) }
    var targetVersion by remember(board) { mutableStateOf<String?>(null) }
    var failed by remember(board) { mutableStateOf(false) }
    var copied by remember { mutableStateOf<CanvasPassageReceipt?>(null) }
    var busy by remember { mutableStateOf(false) }
    val boards = remember(choices) { choices.filter { it.type == WorkspaceObjectType.CANVAS } }
    val fresh = state.status == SaveStatus.SAVED && model.selectedPassage() == passage
    val selected = boards.firstOrNull { it.id.value == board }
    val receipt = copied
    val ready = fresh && if (board == null) name.isNotBlank() else selected != null && targetVersion != null
    LaunchedEffect(board) {
        val destination = board ?: return@LaunchedEffect
        try {
            targetVersion = model.destinationVersion(destination)
            failed = targetVersion == null
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    val tab = desk
    if (tab != null && fresh && Graph.crossToolsAvailable) {
        TextDesk(passage.text, initialTab = tab) { desk = null }
    } else EditorReview(stringResource(if (receipt != null) R.string.editor_passage_done else R.string.editor_passage), close,
        confirm = when {
            receipt != null -> stringResource(R.string.editor_passage_open)
            choose -> stringResource(R.string.editor_passage_add)
            else -> null
        }, enabled = receipt != null || ready, busy = busy,
        dismissLabel = if (receipt != null) stringResource(R.string.editor_return_to_text) else null,
        onApply = {
            if (receipt != null) {
                close()
                open(receipt.canvasId, receipt.nodeId)
            } else {
                val destination = board
                val version = targetVersion
                val title = name.trim().takeIf { destination == null }
                busy = true
                failed = false
                scope.launch {
                    try {
                        val authority = HaloRecordAuthority.current(Graph.haloPause)
                        copied = model.copyPassage(passage, destination, version, title) {
                            authority.verify(context, Graph.haloPause)
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { failed = true }
                    finally { busy = false }
                }
            }
        }) {
        if (receipt != null) {
            Text(selected?.title ?: name, style = MaterialTheme.typography.titleMedium)
        } else {
            if (!fresh) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            if (failed) Text(stringResource(R.string.editor_passage_unavailable), color = MaterialTheme.colorScheme.error)
            if (!busy && !choose) {
                EditorStrip {
                    FilledTonalButton({ choose = true }, enabled = fresh) { Text(stringResource(R.string.editor_passage_add)) }
                    OutlinedButton({ close(); study() }, enabled = fresh) { Text(uiText("Study")) }
                }
                if (Graph.crossToolsAvailable) {
                    EditorStrip {
                        OutlinedButton({ desk = 1 }, enabled = fresh) { Text(stringResource(R.string.editor_passage_practice)) }
                        OutlinedButton({ desk = 3 }, enabled = fresh && passage.text.length <= 420) {
                            Text(stringResource(R.string.editor_passage_quote))
                        }
                    }
                    if (passage.text.length > 420) Text(stringResource(R.string.editor_passage_max),
                        style = MaterialTheme.typography.bodySmall)
                }
            } else if (!busy) {
                Text(stringResource(R.string.editor_passage_help), style = MaterialTheme.typography.bodyMedium)
                EditorStrip {
                    TextButton({ choose = false }) { Text(uiText("Back")) }
                    FilterChip(board == null, { board = null }, label = { Text(stringResource(R.string.editor_passage_new)) })
                }
                if (board == null) OutlinedTextField(name, { name = it.take(80) }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text(uiText("Title")) })
                else Text(selected?.title ?: stringResource(R.string.editor_changed), style = MaterialTheme.typography.titleMedium)
                if (boards.isNotEmpty()) {
                    Text(stringResource(R.string.editor_passage_where), style = MaterialTheme.typography.titleSmall)
                    if (boards.size > 6) OutlinedTextField(query, { query = it.take(120) },
                        Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.editor_passage_search)) })
                    EditorResultPage(boards.filter { it.title.contains(query.trim(), ignoreCase = true) }) { candidate ->
                        FilterChip(board == candidate.id.value, { board = candidate.id.value },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), label = { Text(candidate.title) })
                    }
                }
            }
        }
        SelectedTextPreview(passage.block.text, passage.range)
    }
}
