@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.halo.app.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.notebook.NotebookCanvasRepository
import com.halo.app.data.studio.keepsHidden
import com.halo.app.data.studio.studioProjectType
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.*
import com.halo.app.ui.screens.notebook.CanvasAnnotatedFilePreview
import com.halo.app.ui.toolkit.HaloRecordAuthority
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/** Remember the reviewed file, not just its ID. Rotation cannot substitute newer artwork. */
internal class StudioPlacement(val file: WorkspaceFile, initial: String?) {
    private val lease = HaloRecordAuthority.current(Graph.haloPause)
    val request = UUID.randomUUID().toString()
    var target by mutableStateOf(initial)
    var creating by mutableStateOf(false)
    var title by mutableStateOf(file.displayName.substringBeforeLast('.').take(120).dropLastWhile { it.isHighSurrogate() })
    var search by mutableStateOf("")
    var receipt by mutableStateOf<NotebookCanvasRepository.ArtworkPlacement?>(null)
    fun verify() = lease.verify(Graph.applicationContext, Graph.haloPause)
}

@Composable
internal fun StudioPlacementReview(model: StudioViewModel, draft: StudioPlacement, state: StudioUiState,
    open: (String, String?) -> Unit) {
    val boards by model.canvases.collectAsStateWithLifecycle()
    val library by model.libraryStatus.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current = draft.target
    val board = boards.firstOrNull { it.id.value == current }
    val receipt = draft.receipt
    val busy = state.busy || receipt != null
    var reload by remember { mutableIntStateOf(0) }
    var preview by remember(draft) { mutableStateOf(false) }
    var unavailable by remember(current, reload) { mutableStateOf(false) }
    val version = key(draft, current, reload) {
        produceState<String?>(null) {
            if (current != null) try {
                draft.verify()
                value = model.service.boardVersion(current)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { unavailable = true }
        }
    }.value
    LaunchedEffect(receipt, lifecycle, state.busy) {
        if (receipt != null && !state.busy) {
            lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
            if (model.placement.value === draft) {
                model.placement.value = null
                open(receipt.canvasId, receipt.nodeId)
            }
        }
    }
    val ready = preview && !busy && if (draft.creating) draft.title.isNotBlank() && current == null
        else board != null && version != null && !unavailable
    EditorReview(stringResource(R.string.studio_insert_canvas),
        { if (!busy) { model.placement.value = null; model.dismissError() } },
        if (draft.creating) stringResource(R.string.desk_create_place) else uiText("Insert"),
        enabled = ready, busy = busy,
        onApply = { if (ready && draft.target == current) model.placeArtwork(draft, version) }) {
        Text(draft.file.displayName, style = MaterialTheme.typography.titleMedium, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            CanvasAnnotatedFilePreview(draft.file, "", Modifier.fillMaxWidth().height(154.dp),
                onPageCount = { preview = true })
        }
        Text(stringResource(if (draft.file.studioProjectType()?.keepsHidden == true)
            R.string.desk_place_layers else R.string.desk_place_snapshot), style = MaterialTheme.typography.bodyMedium)
        EditorActions {
            FilterChip(!draft.creating, { draft.creating = false }, enabled = !busy,
                label = { Text(stringResource(R.string.desk_choose_canvas)) }, modifier = Modifier.heightIn(min = 48.dp))
            FilterChip(draft.creating, { draft.creating = true; draft.target = null }, enabled = !busy,
                label = { Text(uiText("New canvas")) }, modifier = Modifier.heightIn(min = 48.dp))
        }
        if (draft.creating) {
            HaloTextField(draft.title, { draft.title = it.filterNot(Char::isISOControl) }, enabled = !busy,
                label = { Text(uiText("Title")) }, singleLine = true, clearable = true, maxChars = 120,
                kind = VoiceFieldKind.SHORT, modifier = Modifier.fillMaxWidth())
        } else {
            if (library.canvasesLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (board != null) Text(board.title, style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary)
            if (boards.isEmpty() && !library.canvasesLoading && !library.canvasesError)
                Text(stringResource(R.string.studio_no_canvas))
            if (boards.size > 5 || draft.search.isNotEmpty())
                HaloTextField(draft.search, { draft.search = it }, kind = VoiceFieldKind.SHORT, maxChars = 120,
                    singleLine = true, enabled = !busy, clearable = true, label = { Text(uiText("Search")) },
                    modifier = Modifier.fillMaxWidth())
            val shown = boards.filter { it.title.contains(draft.search.trim(), ignoreCase = true) }
            if (shown.isEmpty() && draft.search.isNotBlank()) Text(stringResource(R.string.desk_no_board_match))
            EditorResultPage(shown) { item ->
                FilterChip(current == item.id.value, {
                    draft.target = item.id.value
                    model.dismissError()
                    reload++
                }, enabled = !busy, label = { Text(item.title) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp))
            }
        }
        if (unavailable || library.canvasesError && !draft.creating || state.failure?.operation == StudioOperation.INSERT) {
            Text(stringResource(R.string.desk_place_failed), color = MaterialTheme.colorScheme.error)
            TextButton({ model.dismissError(); model.retryLibrary(); reload++ }, enabled = !busy) {
                Text(uiText("Refresh"))
            }
        }
    }
}
