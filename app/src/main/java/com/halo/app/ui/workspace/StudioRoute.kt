package com.halo.app.ui.workspace

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.halo.app.R
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.di.ManualDependencyGraph as Graph

/** Host composition only: the route assembles existing camera/provider/navigation owners. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioRoute(projectId: String?, sourceId: String?, attachmentId: String?, returnCanvasId: String?,
    savedState: SavedStateHandle, onBack: () -> Unit, onOpenFile: (String) -> Unit,
    onOpenCanvas: (String, String?) -> Unit, sourceVersion: String? = null, handoffId: String? = null, canvasLibrary: Boolean = false,
    onSwitchLibrary: (() -> Unit)? = null, onOpenPoster: ((String) -> Unit)? = null) {
    val model: StudioViewModel = viewModel(key = "studio", factory = StudioViewModel.Factory(Graph.studioService,
        Graph.workspaceFileRepository, Graph.workspaceImageService, Graph.notebookAssetRepository, projectId, savedState))
    if (canvasLibrary) {
        LaunchedEffect(model) { model.openedCanvases.collect { id -> onOpenCanvas(id, null) } }
        LaunchedEffect(model, onOpenPoster) { if (onOpenPoster != null) model.openedPosters.collect { onOpenPoster(it) } }
        StudioScreen(model, onBack, {}, {}, {}, {}, canvasLibrary = true, onSwitchLibrary = onSwitchLibrary, onOpenPoster = onOpenPoster,
            onOpenCanvas = { id -> onOpenCanvas(id, null) })
        return
    }
    val state by model.state.collectAsStateWithLifecycle()
    val camera = rememberStudioCamera(model, Graph.captures, Graph.notebookAssetRepository)
    val placing = model.placement.value
    val defaultName = stringResource(R.string.studio_new_project)
    val aiTitle = stringResource(R.string.studio_ai)
    val uiRequest by Graph.studioService.uiRequests.pending.collectAsStateWithLifecycle()
    LaunchedEffect(uiRequest?.id, state.busy, camera.busy, state.aiReview, placing) {
        val request = uiRequest
        if (request != null && placing == null && !state.busy && !camera.busy && !state.aiReview) {
            Graph.studioService.uiRequests.claim(request.id)?.let { model.acceptUiRequest(it, aiTitle) }
        }
    }
    LaunchedEffect(model, sourceId, attachmentId, sourceVersion, handoffId) {
        sourceId?.let { id ->
            val source = Graph.workspaceRepository.get(WorkspaceObjectId(id))
            if (source == null) model.reportError(StudioOperation.IMPORT)
            else model.openSource(id, attachmentId, source.title.take(120).ifBlank { defaultName }, sourceVersion, handoffId)
        }
    }
    LaunchedEffect(model) { model.openedCanvases.collect { id -> onOpenCanvas(id, null) } }
    StudioScreen(model, onBack, { onOpenFile(it.objectId.value) }, { output ->
        model.reviewPlacement(output, returnCanvasId)
    }, camera.take, { project -> model.prepareAi(project, aiTitle) },
        onRecoverCamera = camera.retry.takeIf { camera.recoveryAvailable }, externalBusy = camera.busy,
        onSwitchLibrary = onSwitchLibrary.takeIf {
            projectId == null && sourceId == null && attachmentId == null && returnCanvasId == null &&
                sourceVersion == null && handoffId == null
        },
        onOpenCanvas = { id -> onOpenCanvas(id, null) })
    if (state.aiReview) WorkspaceImageDialog(model.imageStudio, saveLabel = stringResource(R.string.studio_keep_copy),
        scopeLabel = stringResource(R.string.studio_ai_copy_scope), dismissLabel = stringResource(R.string.studio_discard_proposal)) { model.dismissAi() }
    if (placing != null) StudioPlacementReview(model, placing, state, onOpenCanvas)
}
