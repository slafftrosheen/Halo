package com.halo.app.ui.workspace

import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.halo.app.ui.icons.HaloIcon
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.ui.instruments.editorLabel
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.ui.screens.notebook.CanvasAnnotatedFilePreview
import com.halo.app.ui.screens.notebook.InkMode
import com.halo.sdk.runtime.ink.InkCodec
import com.halo.sdk.runtime.ink.InkDocument
import com.halo.app.language.uiText
import com.halo.app.ui.zone5.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class StudioLayerEdit(val revision: Long, val layer: StudioLayer, val adding: Boolean = false,
    val geometryFirst: Boolean = false)
private data class StudioVersionPreview(val baseRevision: Long, val version: StudioProjectVersion)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StudioScreen(viewModel: StudioViewModel, onBack: () -> Unit, onOpenOutput: (WorkspaceFile) -> Unit,
    onInsertOutput: (WorkspaceFile) -> Unit, onCamera: (StudioProject) -> Unit, onAiDraft: (StudioProject) -> Unit,
    onRecoverCamera: ((StudioProject) -> Unit)? = null, externalBusy: Boolean = false,
    onOpenCanvas: ((String) -> Unit)? = null, canvasLibrary: Boolean = false,
    onSwitchLibrary: (() -> Unit)? = null, onOpenPoster: ((String) -> Unit)? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val canvases by viewModel.canvases.collectAsStateWithLifecycle()
    val posters = if (canvasLibrary && onOpenPoster != null) remember(viewModel) {
        viewModel.service.projects.observePosters()
    }.collectAsStateWithLifecycle(emptyList()).value else emptyList()
    val library by viewModel.libraryStatus.collectAsStateWithLifecycle()
    val images by viewModel.images.collectAsStateWithLifecycle()
    val latestPixelSelection by viewModel.service.pixelSelection.collectAsStateWithLifecycle()
    val busy = state.busy || externalBusy
    val project = state.project
    val projectId = project?.id
    val projectRevision = project?.revision
    val projectTitle = project?.title
    val document = project?.session?.current
    val selectedLayerId = document?.selectedLayerId
    val hasLayers = document != null && document.layers.isNotEmpty()
    val pixelSelection = latestPixelSelection?.takeIf { it.projectId == projectId && it.projectRevision == projectRevision }
    val context = LocalContext.current
    val lookOwner = remember(context.applicationContext) { studioAppearanceOwner(context) }
    var studioLook by rememberToolAppearance(lookOwner)
    var lookDraft by remember { mutableStateOf<StudioAppearance?>(null) }
    val appearance = lookDraft ?: studioLook?.current ?: StudioAppearance()
    val scope = rememberCoroutineScope()
    fun customize() {
        if (!busy && !canvasLibrary) lookDraft = studioLook?.current
    }
    val editPageLabel = stringResource(R.string.alive_tool_edit_page)
    val studioSettingsLabel = stringResource(R.string.alive_studio_look)
    val lookSnapshot = studioLook
    if (lookSnapshot != null && lookDraft != null) {
        ToolLookDialog(R.string.alive_studio_look, lookSnapshot, appearance, { lookDraft = it },
            onApply = {
                studioLook = lookOwner.apply(lookSnapshot, appearance)
                lookDraft = null
            }, onDismiss = { lookDraft = null }, preview = { StudioAppearancePreview(appearance.paper) }) {
            StudioAppearanceControls(appearance) { lookDraft = it }
        }
    }
    DisposableEffect(viewModel, projectId) {
        val token = projectId?.let(viewModel.service::attachProject)
        onDispose { token?.let(viewModel.service::detachProject) }
    }
    val defaultName = stringResource(R.string.studio_new_project)
    var exportReview by remember(projectId) { mutableStateOf<StudioExportRequest?>(null) }
    fun reviewExport(kind: StudioOutput) { project?.let { exportReview = StudioExportRequest(it, kind) } }
    var focused by rememberSaveable(projectId) { mutableStateOf(false) }
    var projectColors by remember(projectId) { mutableStateOf(false) }
    val colorTools = com.halo.app.cross.canUseScenarios()
    LaunchedEffect(colorTools) { if (!colorTools) projectColors = false }
    var discardTarget by remember(projectId) { mutableStateOf<StudioProject?>(null) }
    val requestDiscard: () -> Unit = { if (!busy) discardTarget = viewModel.state.value.project }
    var naming by rememberSaveable(projectId) { mutableStateOf<String?>(null) }
    var startPreset by rememberSaveable(projectId) { mutableStateOf(StudioPreset.BLANK) }
    var namingTitle by rememberSaveable(projectId) { mutableStateOf("") }
    var namingRevision by rememberSaveable(projectId) { mutableStateOf<Long?>(null) }
    fun nameProject(mode: String) {
        viewModel.state.value.project?.let { current ->
            namingTitle = current.title; namingRevision = current.revision; naming = mode
        }
    }
    var editing by remember(projectId) { mutableStateOf<StudioLayerEdit?>(null) }
    var background by remember(projectId) { mutableStateOf<StudioProject?>(null) }
    var transforms by remember(projectId) { mutableStateOf<StudioProject?>(null) }
    var cropOnly by remember(projectId) { mutableStateOf(false) }
    var choosingShape by remember(projectId) { mutableStateOf(false) }
    var combineRevision by remember(projectId) { mutableStateOf<Long?>(null) }
    var vectorEditing by remember(projectId) { mutableStateOf<Triple<Long, StudioLayer?, StudioShape>?>(null) }
    var moveTarget by remember(projectId) { mutableStateOf<Pair<StudioProject, StudioLayer>?>(null) }
    var eyedropper by remember(projectId) { mutableStateOf<StudioProject?>(null) }
    var fillTarget by remember(projectId) { mutableStateOf<StudioProject?>(null) }
    var retouchTarget by remember(projectId) { mutableStateOf<RetouchReview?>(null) }
    var toneTarget by remember(projectId) { mutableStateOf<ToneReview?>(null) }
    var pixelTarget by remember(projectId) { mutableStateOf<Triple<StudioProject, StudioPixelTool, StudioPixelSelection?>?>(null) }
    var eraseTarget by remember(projectId) { mutableStateOf<StudioPixelSelection?>(null) }
    var wheelOpen by remember(projectId) { mutableStateOf(false) }
    var symmetryOpen by remember(projectId) { mutableStateOf(false) }
    var paletteOpen by remember(projectId) { mutableStateOf(false) }
    var referenceOpen by remember(projectId) { mutableStateOf(false) }
    var referenceId by rememberSaveable(projectId) { mutableStateOf<String?>(null) }
    var referenceVersion by rememberSaveable(projectId) { mutableStateOf<String?>(null) }
    var referencePickOwner by rememberSaveable { mutableStateOf<String?>(null) }
    var referenceOpacity by rememberSaveable(projectId) { mutableFloatStateOf(.8f) }
    var referenceOnTop by rememberSaveable(projectId) { mutableStateOf(true) }
    val pinnedReference = images.firstOrNull { it.objectId.value == referenceId && it.version == referenceVersion }
    fun unpinReference() { referenceId = null; referenceVersion = null }
    fun pinReference(file: WorkspaceFile) {
        referenceId = file.objectId.value; referenceVersion = file.version; referenceOpen = false
    }
    var swatches by rememberSaveable { mutableStateOf("") }
    var pendingPigment by remember(projectId) { mutableStateOf<Int?>(null) }
    var lightTarget by remember(projectId) { mutableStateOf<Pair<StudioProject, StudioLayer>?>(null) }
    var stackTarget by remember(projectId) { mutableStateOf<StackTarget?>(null) }
    var layers by remember(projectId) { mutableStateOf(false) }
    var addingLayer by remember(projectId) { mutableStateOf(false) }
    var removingLayer by remember(projectId) { mutableStateOf<StudioLayerEdit?>(null) }
    val librarySection = if (canvasLibrary) "canvases" else "projects"
    val showingBoards = canvasLibrary
    var titleFilter by rememberSaveable(librarySection) { mutableStateOf("") }
    var orderByName by rememberSaveable(librarySection) { mutableStateOf(false) }
    val libraryLocale = LocalConfiguration.current.locales[0]
    val libraryItems = remember(showingBoards, projects, canvases) {
        if (showingBoards) canvases.map { StudioLibraryItem(it.id.value, it.title, it.updatedAt) }
        else projects.map { StudioLibraryItem(it.id, it.title, it.updatedAt) }
    }
    val matchingItems = remember(libraryItems, titleFilter, orderByName, libraryLocale) {
        studioLibraryRows(libraryItems, titleFilter, orderByName, libraryLocale)
    }
    var historyOpen by remember(projectId) { mutableStateOf(false) }
    var versionPreview by remember(projectId) { mutableStateOf<StudioVersionPreview?>(null) }
    var restoring by remember(projectId) { mutableStateOf(false) }
    var importing by remember(projectId) { mutableStateOf(false) }
    var pendingInk by remember(projectId) { mutableStateOf<String?>(null) }
    val activeInk by viewModel.drawing.collectAsStateWithLifecycle()
    val turningFrame by viewModel.turningFrame.collectAsStateWithLifecycle()
    var inkMode by rememberSaveable(projectId) { mutableStateOf(InkMode.DRAW) }
    var pickerProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    var pickerProjectRevision by rememberSaveable { mutableStateOf<Long?>(null) }
    var importBaseRevision by remember(projectId) { mutableStateOf<Long?>(null) }
    var handoff by remember(projectId) { mutableStateOf<Pair<String, String>?>(null) }
    val showVersions: () -> Unit = { historyOpen = true; viewModel.versions() }
    val shellOwnsOrb = com.halo.app.ui.presence.LocalShellHaloOrb.current
    val drawName = stringResource(R.string.studio_draw)
    val pencilName = uiText("Pencil")
    val textName = stringResource(R.string.studio_text)
    val pictureName = stringResource(R.string.alive_studio_picture)
    val rectangleName = stringResource(R.string.studio_rectangle)
    fun speakTool(name: String) {
        if (studioLook?.current?.speakTools != true) return
        scope.launch {
            val graph = com.halo.app.di.ManualDependencyGraph
            val fields = com.halo.app.ui.components.VoiceFieldCancellation
            val ticket = fields.epoch.value
            val provenance = withContext(Dispatchers.IO) {
                com.halo.app.audio.readingProvenance(com.halo.sdk.provider.RemoteDataCategory.TEXT)
            }
            if (ticket != fields.epoch.value || fields.activeFields.value.isNotEmpty() ||
                graph.haloSpeechOutputCoordinator.playbackActive.value ||
                graph.readAloud.state.value?.preparing == true) return@launch
            graph.readAloud.start("studio-tool", name, graph.speechSynthesisRegistry.selector.ttsSelection.value.id,
                cloudApproved = provenance != null, language = null, remoteProvenance = provenance)
        }
    }
    fun openInk(mode: InkMode, pencil: Boolean = false, preset: StudioPigment? = null,
        symmetry: StudioSymmetry? = null, newLayer: Boolean = false) {
        val current = viewModel.state.value.project ?: return
        if (busy) return
        val page = current.session.current
        val frame = page.layers.find { it.id == page.selectedLayerId && it.group?.cel != null }
        if (!newLayer && frame != null && (!frame.inPicture || frame.editLocked || frame.kind != StudioLayerKind.INK)) {
            if (frame.group?.locked == true) layers = true
            else stackTarget = StackTarget(current, frame, StudioStackTool.FRAMES)
            return
        }
        val selected = page.layers.find {
            !newLayer && it.id == page.selectedLayerId && it.kind == StudioLayerKind.INK && !it.editLocked &&
                (frame != null || (mode != InkMode.DRAW || it.pencil == pencil) && preset == null) &&
                (symmetry == null || symmetry == it.symmetry)
        }
        if (selected != null) {
            inkMode = mode
            val session = viewModel.startInk(current.revision, selected.id) ?: return
            if (frame != null && mode == InkMode.DRAW && (preset != null || pencil != selected.pencil)) {
                val id = if (pencil) "sketch.hb-pencil" else "ink.brush-pen"
                val brush = com.halo.app.data.workspace.InkBrushPresets.drawingBrushes().find { it.id == id }
                val width = preset?.width ?: if (pencil) 1 else 5
                session.brush.style = brush?.style(preset?.color ?: selected.color, (width * 1000).coerceIn(1200, 80000), 1000)
            }
        } else if (mode == InkMode.DRAW && current.session.current.layers.size < StudioDocument.MAX_LAYERS) {
            inkMode = mode
            val ratio = current.session.current.width * 1000 / current.session.current.height
            val layer = StudioLayer(name = if (pencil) pencilName else drawName, kind = StudioLayerKind.INK,
                color = preset?.color ?: 0xff18203a.toInt(), strokeWidth = preset?.width ?: if (pencil) 1 else 5,
                ink = InkCodec.encode(InkDocument(aspectMilli = ratio.takeIf { it in 125..8000 } ?: 0)), pencil = pencil, symmetry = symmetry)
            viewModel.command(current.revision, StudioCommand.Add(layer)); pendingInk = layer.id
        }
    }
    fun draw() { speakTool(drawName); openInk(InkMode.DRAW, preset = pendingPigment?.let { StudioPigment(it, 5) }); pendingPigment = null }
    fun openCrop() {
        cropOnly = true
        transforms = viewModel.state.value.project
    }
    fun openImageTransforms() {
        cropOnly = false
        transforms = viewModel.state.value.project
    }
    fun add(kind: StudioLayerKind, name: String) {
        val current = viewModel.state.value.project ?: return
        if (!busy) {
            speakTool(name)
            editing = StudioLayerEdit(current.revision, StudioLayer(name = name, kind = kind,
                bounds = StudioRect(100, 100, 800, 300)), true)
        }
    }
    fun pickPicture() {
        if (!busy) viewModel.state.value.project?.let {
            speakTool(pictureName)
            importBaseRevision = it.revision
            importing = true
        }
    }
    val pageOwner = ShellPageOwner(if (canvasLibrary) "canvases" else "studio", projectId, "${projectRevision}:${selectedLayerId}:$librarySection",
        canonicalSourceVersion = projectRevision?.toString(),
        statusLabel = project?.let { stringResource(when {
            state.operation == StudioOperation.SAVE -> R.string.work_saving
            state.operation == StudioOperation.EXPORT -> R.string.work_exporting
            state.busy -> R.string.work_keeping
            it.hasUnsavedChanges -> R.string.work_draft_kept
            else -> R.string.zone5_saved_state
        }) },
        selectionIds = listOfNotNull(selectedLayerId),
        helpDescription = stringResource(R.string.zone5_help_studio),
        guidanceBlocked = stackTarget != null || exportReview != null || lookDraft != null || discardTarget != null || busy || state.error || state.loading || naming != null || addingLayer || editing != null || importing ||
            background != null || transforms != null || choosingShape || combineRevision != null || projectColors || vectorEditing != null || moveTarget != null || eyedropper != null ||
            fillTarget != null || retouchTarget != null || toneTarget != null || pixelTarget != null || eraseTarget != null || wheelOpen || symmetryOpen || paletteOpen ||
            referenceOpen || lightTarget != null || layers || removingLayer != null || historyOpen || activeInk != null || state.aiReview || state.output != null,
        completedGuideIds = buildSet {
            if (project != null) add("studio-new.v1")
            if (hasLayers) add("studio-layer.v1")
            if (canvases.isNotEmpty()) add("canvas-new.v1")
        },
        helpSteps = if (canvasLibrary) emptyList() else listOf(
            com.halo.app.ui.presence.ShellGuideStep("studio-new.v1", "page.studio.new", stringResource(R.string.zone5_help_create), project != null),
            com.halo.app.ui.presence.ShellGuideStep("studio-layer.v1", "page.studio.add-layer", stringResource(R.string.zone5_guide_studio_layer), hasLayers),
            com.halo.app.ui.presence.ShellGuideStep("studio-save.v1", "page.studio.save", stringResource(R.string.zone5_help_save_version), project != null && !project.hasUnsavedChanges),
            com.halo.app.ui.presence.ShellGuideStep("studio-export.v1", "page.studio.export", stringResource(R.string.zone5_help_make_copy), project != null && state.exportedSource == "${project.id}:${project.revision}")),
        nextStep = if (!busy && !state.loading && !state.error && naming == null && !addingLayer && editing == null &&
            !importing && background == null && transforms == null && !layers && !historyOpen && activeInk == null &&
            (project != null && !hasLayers || project == null &&
                (if (canvasLibrary) !library.canvasesLoading && !library.canvasesError && canvases.isEmpty()
                 else !library.projectsLoading && !library.projectsError && projects.isEmpty())))
            com.halo.app.ui.presence.ShellNextStep(if (project != null) "studio-layer.v1" else if (canvasLibrary) "canvas-new.v1" else "studio-new.v1",
                if (project != null) "page.studio.add-layer" else if (canvasLibrary) "page.studio.new-canvas" else "page.studio.new",
                stringResource(if (project != null) R.string.zone5_guide_studio_layer else if (canvasLibrary) R.string.zone5_guide_canvas_new else R.string.zone5_guide_studio)) else null,
        canonicalToolIds = if (project == null && librarySection == "canvases") listOf("halo_canvas_create", "halo_canvas_get", "halo_studio_create", "halo_studio_list")
            else listOf("halo_studio_current", "halo_studio_get", "halo_studio_list", "halo_studio_create", "halo_studio_edit", "halo_studio_save", "halo_studio_export"),
        activeToolId = if (project == null) librarySection else "project",
        defaultDisabledActionReason = stringResource(if (state.loading) R.string.action_loading else R.string.action_wait),
        disabledActionReasons = mapOf(
            "page.studio.new-canvas" to stringResource(if (busy) R.string.action_wait else if (state.loading) R.string.action_loading else R.string.zone5_host_unavailable),
            "page.studio.save" to stringResource(if (busy) R.string.action_wait else R.string.action_no_changes),
            "page.studio.discard" to stringResource(if (busy) R.string.action_wait else R.string.action_no_changes),
            "page.studio.undo" to stringResource(if (busy) R.string.action_wait else R.string.action_no_undo),
            "page.studio.redo" to stringResource(if (busy) R.string.action_wait else R.string.action_no_redo)))
    val editPage = ShellPageAction("page.studio.appearance", editPageLabel, HaloGlyph.APPEARANCE,
        !busy && studioLook != null, ::customize)
    val actions = if (project == null) listOf(
            if (librarySection == "canvases") ShellPageAction("page.studio.new-canvas", uiText("New canvas"), HaloGlyph.NOTE,
                !busy && !state.loading && onOpenCanvas != null) { naming = "canvas" }
            else ShellPageAction("page.studio.new", stringResource(R.string.studio_new_project), HaloGlyph.NOTE, !busy && !state.loading) { naming = "new" },
        ) else listOf(
            ShellPageAction("page.studio.add-layer", stringResource(R.string.zone5_add_layer), HaloGlyph.NOTE, !busy) { addingLayer = true },
            ShellPageAction("page.studio.layers", stringResource(R.string.studio_layers), HaloGlyph.NOTE, !busy) { layers = true },
            ShellPageAction("page.studio.export", uiText("Export project"), HaloGlyph.FILE, !busy) { reviewExport(StudioOutput.PNG) },
            ShellPageAction("page.studio.versions", stringResource(R.string.studio_versions), HaloGlyph.ACTIVITY, !busy, showVersions),
            ShellPageAction("page.studio.rename", uiText("Rename"), HaloGlyph.NOTE, !busy) { nameProject("rename") },
            ShellPageAction("page.studio.save", stringResource(R.string.studio_save), HaloGlyph.NOTE, !busy && project.hasUnsavedChanges) { viewModel.save() },
            ShellPageAction("page.studio.undo", uiText("Undo"), HaloGlyph.PREVIOUS, !busy && project.session.undo.isNotEmpty()) { viewModel.edit(project.revision, "undo") },
            ShellPageAction("page.studio.redo", uiText("Redo"), HaloGlyph.NEXT, !busy && project.session.redo.isNotEmpty()) { viewModel.edit(project.revision, "redo") },
            ShellPageAction("page.studio.image", stringResource(R.string.studio_import_image), HaloGlyph.FILE, !busy, ::pickPicture),
            ShellPageAction("page.studio.camera", stringResource(if (onRecoverCamera == null) R.string.studio_camera else R.string.studio_recover_photo), HaloGlyph.SEE, !busy) {
                if (onRecoverCamera == null) onCamera(project) else onRecoverCamera(project)
            },
            ShellPageAction("page.studio.draw", drawName, HaloGlyph.NOTE, !busy, ::draw),
            ShellPageAction("page.studio.text", textName, HaloGlyph.NOTE, !busy) { add(StudioLayerKind.TEXT, textName) },
            ShellPageAction("page.studio.shape", uiText("Vector studio"), HaloGlyph.TOOL, !busy) { choosingShape = true },
            ShellPageAction("page.studio.transform", stringResource(R.string.studio_transforms), HaloGlyph.TOOL, !busy, ::openImageTransforms),
            ShellPageAction("page.studio.background", stringResource(R.string.studio_background), HaloGlyph.APPEARANCE, !busy) { background = project },
            ShellPageAction("page.studio.ai", stringResource(R.string.studio_ai), HaloGlyph.THINK, !busy) { onAiDraft(project) },
            ShellPageAction("page.studio.continue", stringResource(R.string.link53_continue), HaloGlyph.FILE, !busy) {
                handoff = project.id to project.revision.toString()
            },
            ShellPageAction("page.studio.new", stringResource(R.string.studio_presets), HaloGlyph.NOTE, !busy) { naming = "new" },
            ShellPageAction("page.studio.copy", stringResource(R.string.studio_save_as), HaloGlyph.FILE, !busy) { nameProject("copy") },
            ShellPageAction("page.studio.export-jpeg", stringResource(R.string.studio_export_jpeg), HaloGlyph.FILE, !busy) { reviewExport(StudioOutput.JPEG) },
            ShellPageAction("page.studio.discard", stringResource(R.string.studio_discard), HaloGlyph.TRASH,
                !busy && project.hasUnsavedChanges, requestDiscard),
        )
    val preferredIds = appearance.favorites.map { "page.studio." + it.action }
    val sortedActions = if (project == null) actions else actions.sortedBy { action ->
        preferredIds.indexOf(action.id).takeIf { it >= 0 } ?: Int.MAX_VALUE
    }
    BindShellPageActions(pageOwner, if (canvasLibrary) sortedActions else sortedActions + editPage)
    stackTarget?.let { target ->
        val fresh = projectId == target.project.id && projectRevision == target.project.revision &&
            project?.session?.current?.layers?.contains(target.layer) == true
        StudioStackReview(viewModel.service, target, fresh, busy, { stackTarget = null }) { command ->
            if (fresh && !busy) {
                stackTarget = null
                viewModel.command(target.project.revision, command)
            }
        }
    }
    exportReview?.let { request ->
        val target = request.source
        StudioExportReview(viewModel.service, request, projectId == target.id && projectRevision == target.revision,
            busy, close = { exportReview = null }) { output, includeHidden, includeSources, proof ->
            exportReview = null
            if (proof != null) viewModel.publishProof(target, proof)
            else viewModel.exportProject(requireNotNull(output.project), target, includeHidden, includeSources)
        }
    }
    discardTarget?.let { target ->
        StudioAlertDialog(onDismissRequest = { discardTarget = null },
            title = { Text(stringResource(R.string.studio_discard_confirm)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(target.title)
                Text(stringResource(R.string.studio_discard_effect))
                if (projectRevision != target.revision) Text(stringResource(R.string.studio_recovery_changed))
            } },
            confirmButton = { TextButton(onClick = {
                viewModel.discardDraft(target.id, target.revision); discardTarget = null
            }, enabled = !busy && projectId == target.id && projectRevision == target.revision) { Text(stringResource(R.string.studio_discard)) } },
            dismissButton = { TextButton(onClick = { discardTarget = null }) { Text(uiText("Cancel")) } })
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val targetId = pickerProjectId; val targetRevision = pickerProjectRevision
        pickerProjectId = null; pickerProjectRevision = null
        if (uri != null) {
            val current = viewModel.state.value.project
            if (current != null && targetId != null && targetRevision != null && current.id == targetId && current.revision == targetRevision) viewModel.importUri(uri, current)
            else viewModel.reportError(StudioOperation.IMPORT, StudioFailureReason.CHANGED)
        }
    }
    val pickLayered = rememberStudioLayerPicker(viewModel, project == null && !canvasLibrary, busy || state.loading)
    var restoreLease by rememberSaveable { mutableStateOf<Long?>(null) }
    var restoreDxf by rememberSaveable { mutableStateOf(false) }
    val restoredTitle = uiText("Restored Studio project")
    val importedDxfTitle = uiText("Imported DXF")
    val packagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val lease = restoreLease
        restoreLease = null
        if (uri != null && lease != null && viewModel.state.value.project == null && !viewModel.state.value.busy) {
            viewModel.restoreProjectFile(uri, if (restoreDxf) importedDxfTitle else restoredTitle, restoreDxf) {
                val graph = com.halo.app.di.ManualDependencyGraph
                graph.kidsPreferences.requireAdultAction(lease)
                graph.haloPause.requireActive()
            }
        }
    }
    val referencePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val owner = referencePickOwner
        referencePickOwner = null
        if (uri != null && owner != null) viewModel.importReference(uri, owner, ::pinReference)
    }
    BackHandler(project != null && lookDraft == null && activeInk == null) { if (focused) focused = false else if (!busy) viewModel.closeProject() }
    LaunchedEffect(projectRevision, pendingInk, state.error) {
        val id = pendingInk
        if (project != null && id != null && project.session.current.layers.any { it.id == id }) {
            viewModel.startInk(project.revision, id); pendingInk = null
        } else if (state.error) pendingInk = null
    }
    LaunchedEffect(restoring, state.busy, state.error) {
        if (restoring && !state.busy) {
            restoring = false
            if (!state.error) { versionPreview = null; historyOpen = false }
        }
    }
    if (shellOwnsOrb) com.halo.app.ui.presence.BindShellUtilityBand(pageOwner, includesStatus = project != null) {
        com.halo.app.ui.screens.notebook.ToolZoneHeader(projectTitle ?: stringResource(if (canvasLibrary) R.string.zone5_tool_canvas else R.string.zone5_tool_studio),
            onBack = { if (focused) focused = false else if (project != null) viewModel.closeProject() else onBack() }, enabled = !busy,
            onTitleClick = if (project != null) ({ nameProject("rename") }) else null,
            subtitle = project?.let { pageOwner.statusLabel + " · " + stringResource(R.string.zone5_graphics_dimensions,
                it.session.current.width, it.session.current.height, it.session.current.layers.size) },
            onTitleLongClick = (::customize).takeIf { !canvasLibrary && studioLook != null }) {
                if (project != null) IconButton(onClick = viewModel::save, enabled = !busy && project.hasUnsavedChanges) {
                    val saveLabel = stringResource(R.string.studio_save)
                    Box(Modifier.semantics { contentDescription = saveLabel }) { Zone5Icon("action_save", HaloGlyph.NOTE, Modifier.size(24.dp)) }
                }
                if (project != null) StudioOverflowMenu(busy, project.hasUnsavedChanges,
                    onBackground = { background = project }, onPresets = { naming = "new" },
                    onSaveAs = { nameProject("copy") }, onVersions = showVersions,
                    onDiscard = requestDiscard,
                    onExportPng = { reviewExport(StudioOutput.PNG) },
                    onExportJpeg = { reviewExport(StudioOutput.JPEG) },
                    onAiDraft = { onAiDraft(project) },
                    onVectorExport = { reviewExport(StudioOutput.HALO) }, onCustomize = { if (studioLook != null) customize() })
        }
    }
    Scaffold(containerColor = com.halo.app.ui.theme.haloWorkspaceBackground(), topBar = {
        if (!shellOwnsOrb) TopAppBar(title = { Text(projectTitle ?: stringResource(if (canvasLibrary) R.string.zone5_tool_canvas else R.string.zone5_tool_studio), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = { if (focused) focused = false else if (project != null) viewModel.closeProject() else onBack() }, enabled = !busy) {
                HaloIcon(R.drawable.ic_halo_action_back, stringResource(R.string.studio_close))
            } }, actions = {
                if (project != null) IconButton(onClick = viewModel::save, enabled = !busy && project.hasUnsavedChanges) {
                    HaloIcon(R.drawable.ic_halo_action_save, stringResource(R.string.studio_save))
                }
                if (project != null) StudioOverflowMenu(busy, project.hasUnsavedChanges,
                    onBackground = { background = project }, onPresets = { naming = "new" },
                    onSaveAs = { nameProject("copy") }, onVersions = showVersions,
                    onDiscard = requestDiscard,
                    onExportPng = { reviewExport(StudioOutput.PNG) },
                    onExportJpeg = { reviewExport(StudioOutput.JPEG) },
                    onAiDraft = { onAiDraft(project) },
                    onVectorExport = { reviewExport(StudioOutput.HALO) }, onCustomize = { if (studioLook != null) customize() })
                if (project == null && !canvasLibrary) TextButton(onClick = ::customize,
                    enabled = !busy && studioLook != null) { Text(studioSettingsLabel) }
            })
    }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (project != null) Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 8.dp).testTag("studio-content")) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                StudioRecoveryNotice(state, viewModel::retry, viewModel::dismissError)
                val document = project.session.current
                val selectedLayer = document.layers.firstOrNull { it.id == document.selectedLayerId && !it.editLocked }
                val selectedInk = selectedLayer?.kind == StudioLayerKind.INK
                val animatedInk = selectedInk && selectedLayer?.group?.cel != null
                val selectedBrush = selectedInk && selectedLayer?.pencil == false
                val canAdd = document.layers.size < StudioDocument.MAX_LAYERS
                val ready = !busy && pendingInk == null
                val imageLayer = document.layers.firstOrNull { it.id == document.selectedLayerId && it.kind == StudioLayerKind.IMAGE && it.inPicture && !it.editLocked }
                val hasArtwork = document.background ushr 24 != 0 || document.layers.any { it.inPicture }
                val editablePixels = selectedLayer != null && selectedLayer.inPicture
                StudioDeskHeading(document, focused, { focused = !focused }, ready, pendingPigment,
                    colors = if (colorTools) ({ projectColors = true }) else null,
                    export = { reviewExport(StudioOutput.PNG) })
                if (pixelSelection != null) {
                    val selectionName = uiText("Pixel selection")
                    StudioSelectedPixelActions(
                        ready, canAdd, editablePixels,
                        onCopy = { viewModel.applyPixels(project.revision, StudioPixelEdit.Apply(StudioPixelOperation.COPY, selectionName), pixelSelection) },
                        onErase = { eraseTarget = pixelSelection },
                        onClear = { viewModel.edit(project.revision, "clear_pixel_selection") },
                    )
                }
                StudioWorkbench(viewModel.service, project, !ready, ::draw, { add(StudioLayerKind.TEXT, textName) },
                    { choosingShape = true }, ::pickPicture,
                    { layers = true }, ::openImageTransforms,
                    { id -> viewModel.command(project.revision, document.chooseLayer(id)) },
                    { layer -> if (layer.group?.locked == true) layers = true else editing = StudioLayerEdit(project.revision, layer) },
                    Modifier.weight(1f),
                    appearance = appearance, focused = focused, onUndo = { viewModel.edit(project.revision, "undo") },
                    onRedo = { viewModel.edit(project.revision, "redo") },
                    pixelSelection = pixelSelection?.mask, reference = {
                        pinnedReference?.let { file ->
                            StudioReferenceOverlay(file, referenceOpacity, ::unpinReference, Modifier.align(Alignment.TopEnd).padding(6.dp))
                        }
                    })
                if (!focused) HaloInstrumentBar("studio", mapOf(
                    "studio.move" to HaloInstrumentAction({ selectedLayer?.let { moveTarget = project to it } }, ready && selectedLayer != null),
                    "studio.rectangle_ellipse_select" to HaloInstrumentAction({ pixelTarget = Triple(project, StudioPixelTool.MARQUEE, pixelSelection) }, ready),
                    "studio.lasso" to HaloInstrumentAction({ pixelTarget = Triple(project, StudioPixelTool.LASSO, pixelSelection) }, ready),
                    "studio.select_sky" to HaloInstrumentAction({ pixelTarget = Triple(project, StudioPixelTool.SKY, pixelSelection) },
                        ready && hasArtwork, unavailableReason = R.string.editor_studio_need_art),
                    "studio.colour_range" to HaloInstrumentAction({ pixelTarget = Triple(project, StudioPixelTool.RANGE, pixelSelection) },
                        ready && hasArtwork, unavailableReason = R.string.editor_studio_need_art),
                    "studio.refine_edge" to HaloInstrumentAction({ pixelTarget = Triple(project, StudioPixelTool.REFINE, pixelSelection) },
                        ready && pixelSelection != null, unavailableReason = R.string.editor_studio_need_mask),
                    "studio.magic_wand" to HaloInstrumentAction({ pixelTarget = Triple(project, StudioPixelTool.WAND, pixelSelection) }, ready && hasArtwork),
                    "studio.select_subject" to HaloInstrumentAction({ pixelTarget = Triple(project, StudioPixelTool.SUBJECT, pixelSelection) }, ready && hasArtwork),
                    "studio.brush" to HaloInstrumentAction(::draw, ready && (canAdd || animatedInk || selectedBrush && pendingPigment == null), working = pendingInk != null),
                    "studio.pencil" to HaloInstrumentAction({
                        openInk(InkMode.DRAW, pencil = true, preset = pendingPigment?.let { StudioPigment(it, 1) }); pendingPigment = null
                    }, ready && (canAdd || animatedInk || selectedInk && selectedLayer?.pencil == true && pendingPigment == null)),
                    "studio.eraser" to HaloInstrumentAction({ openInk(InkMode.ERASE) }, ready && selectedInk),
                    "studio.smudge_blend" to HaloInstrumentAction({ pixelTarget = Triple(project, StudioPixelTool.SMUDGE, pixelSelection) }, ready && editablePixels),
                    "studio.fill" to HaloInstrumentAction({ fillTarget = project }, ready && canAdd),
                    "studio.eyedropper" to HaloInstrumentAction({ eyedropper = project }, ready && document.layers.isNotEmpty() && canAdd),
                    "studio.colour_wheel_triangle" to HaloInstrumentAction({ wheelOpen = true }, ready && canAdd),
                    "studio.shapes" to HaloInstrumentAction({ choosingShape = true }, ready && (canAdd ||
                        document.layers.any { it.kind == StudioLayerKind.RECTANGLE || it.kind == StudioLayerKind.ELLIPSE })),
                    "studio.text" to HaloInstrumentAction({ add(StudioLayerKind.TEXT, textName) }, ready && canAdd),
                    "studio.transform" to HaloInstrumentAction({ selectedLayer?.let { editing = StudioLayerEdit(project.revision, it, geometryFirst = true) } }, ready && selectedLayer != null),
                    "studio.crop" to HaloInstrumentAction(::openCrop, ready && !document.fixedPoster),
                    "studio.layers_panel" to HaloInstrumentAction({ layers = true }, ready),
                    "studio.export_copy" to HaloInstrumentAction({ reviewExport(StudioOutput.PNG) }, ready),
                    "studio.symmetry" to HaloInstrumentAction({ symmetryOpen = true }, ready && canAdd),
                    "studio.reference_image" to HaloInstrumentAction({ referenceOpen = true }, ready, selected = pinnedReference != null),
                    "studio.history" to HaloInstrumentAction(showVersions, ready),
                    "studio.quick_palette" to HaloInstrumentAction({ paletteOpen = true }, ready && canAdd),
                    "studio.fix_the_light_halo" to HaloInstrumentAction({ imageLayer?.let { lightTarget = project to it } }, ready && canAdd && imageLayer != null),
                ) + studioLayerActions(project, ready) { stackTarget = it } + StudioToneTool.entries.associate { mode ->
                    mode.key to HaloInstrumentAction({
                        imageLayer?.let { toneTarget = ToneReview(project, it, mode) }
                    }, ready && imageLayer != null && editablePixels, unavailableReason = R.string.editor_studio_tone_layer)
                } + StudioRetouchKind.entries.associate { kind ->
                    kind.instrument to HaloInstrumentAction({
                        selectedLayer?.let { retouchTarget = RetouchReview(project, it, kind, pixelSelection) }
                    }, ready && canAdd && editablePixels, unavailableReason = if (!canAdd)
                        R.string.editor_studio_limit else R.string.editor_studio_need_layer)
                }, primary = "studio.brush")
            } else LazyColumn(Modifier.fillMaxSize().testTag("studio-content"), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.loading) item { CircularProgressIndicator(); Text(stringResource(R.string.studio_loading)) }
                if (state.error) item { StudioRecoveryNotice(state, viewModel::retry, viewModel::dismissError) }
                if (!state.loading) item("studio-library-heading") {
                    val empty = if (showingBoards) !library.canvasesLoading && !library.canvasesError && canvases.isEmpty()
                        else !library.projectsLoading && !library.projectsError && projects.isEmpty()
                    StudioLibraryHeader(showingBoards, empty, !busy, onSwitchLibrary)
                }
                if (!state.loading) item("studio-create") {
                    Button(onClick = { naming = if (showingBoards) "canvas" else "new" },
                        enabled = !busy && (!showingBoards || onOpenCanvas != null),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Zone5Icon("action_add", HaloGlyph.ACTION, Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (showingBoards) stringResource(R.string.studio_new_board) else stringResource(R.string.studio_new_project))
                    }
                }
                if (showingBoards && !state.loading && onOpenPoster != null) {
                    item("new-poster") {
                        OutlinedButton(onClick = { naming = "poster" }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.canvas_new_poster))
                        }
                    }
                    if (posters.isNotEmpty()) item("poster-heading") { Text(stringResource(R.string.canvas_saved_posters)) }
                    items(posters, key = { "poster:${it.id}" }) { row ->
                        StudioLibraryRow(StudioLibraryItem(row.id, row.title, row.updatedAt), false, !busy) { onOpenPoster(row.id) }
                    }
                }
                if (project == null && !state.loading && librarySection == "canvases") {
                    item {
                        if (library.canvasesLoading && canvases.isEmpty()) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(uiText("Loading…")) }
                        if (library.canvasesError) {
                            Text(stringResource(R.string.studio_error), color = MaterialTheme.colorScheme.error)
                            TextButton(viewModel::retryLibrary) { Text(uiText("Try again")) }
                        }
                        if (onOpenCanvas == null) Text(stringResource(R.string.zone5_host_unavailable))
                    }
                } else if (project == null && !state.loading) {
                    item {
                        if (!shellOwnsOrb) Text(stringResource(R.string.studio_local), style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = pickLayered, enabled = !busy,
                                modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.desk_import_layered))
                            }
                            listOf(false, true).forEach { dxf ->
                                OutlinedButton(onClick = {
                                    val graph = com.halo.app.di.ManualDependencyGraph
                                    restoreLease = runCatching { graph.kidsPreferences.adultActionRevision() }.getOrNull()
                                    if (restoreLease != null && !graph.isHaloPaused()) {
                                        restoreDxf = dxf
                                        try {
                                            packagePicker.launch(if (dxf) arrayOf("application/dxf", "application/x-dxf",
                                                "image/vnd.dxf", "text/plain", "application/octet-stream")
                                                else arrayOf("application/zip", "application/octet-stream"))
                                        } catch (_: android.content.ActivityNotFoundException) {
                                            restoreLease = null
                                            viewModel.reportError(StudioOperation.IMPORT)
                                        }
                                    } else {
                                        restoreLease = null
                                        viewModel.reportError(StudioOperation.IMPORT, StudioFailureReason.ACCESS)
                                    }
                                }, enabled = !busy, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(uiText(if (dxf) "Open DXF" else "Open Halo project"))
                                }
                            }
                        }
                        if (library.projectsLoading && projects.isEmpty()) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(uiText("Loading…")) }
                        if (library.projectsError) {
                            Text(stringResource(R.string.studio_error), color = MaterialTheme.colorScheme.error)
                            TextButton(viewModel::retryLibrary) { Text(uiText("Try again")) }
                        }
                    }
                }
                if (!showingBoards && !state.loading && !library.projectsLoading && !library.projectsError && projects.isEmpty()) {
                    item("studio-start-templates") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(stringResource(R.string.studio_presets), style = MaterialTheme.typography.titleMedium)
                            StudioTemplateChoices(viewModel.service, defaultName, null, enabled = !busy) { preset ->
                                startPreset = preset
                                naming = "new"
                            }
                        }
                    }
                }
                if (!state.loading && libraryItems.isNotEmpty()) {
                    item("studio-filter") {
                        StudioLibraryFilter(showingBoards, titleFilter, { titleFilter = it }, orderByName,
                            { orderByName = it }, matchingItems.size)
                    }
                    items(matchingItems, key = { "recent:${it.id}" }) { entry ->
                        StudioLibraryRow(entry, showingBoards, !busy && (!showingBoards || onOpenCanvas != null)) {
                            if (showingBoards) onOpenCanvas?.invoke(entry.id) else viewModel.open(entry.id)
                        }
                    }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (!showingBoards && !state.loading) item("studio-limits") { StudioLibraryLimits() }
            }
        }
    }
    naming?.let { mode ->
        if (mode == "new") StudioCreateDialog(viewModel.service, defaultName, { title, preset ->
            viewModel.create(title, preset); naming = null; startPreset = StudioPreset.BLANK
        }, { naming = null; startPreset = StudioPreset.BLANK }, initialPreset = startPreset)
        else if (mode == "poster") StudioNameDialog(stringResource(R.string.canvas_poster), { title ->
            viewModel.createPoster(title); naming = null
        }, { naming = null }, enabled = !busy, title = stringResource(R.string.canvas_new_poster))
        else if (mode == "canvas") StudioCanvasNameDialog({ title -> viewModel.createCanvas(title); naming = null }, { naming = null })
        else StudioNameDialog(namingTitle, { title ->
            val live = viewModel.state.value.project
            if (live?.id == projectId && live?.revision == namingRevision) {
                if (mode == "rename") viewModel.rename(title) else viewModel.saveAs(title)
                naming = null
            } else viewModel.reportError()
        }, { naming = null }, enabled = !busy && project != null && project.revision == namingRevision,
            title = if (mode == "rename") uiText("Rename") else stringResource(R.string.studio_project_name))
    }
    handoff?.let { (id, revision) -> WorkspaceContinueSheet(id, revision) { handoff = null } }
    if (projectColors && colorTools && document != null) {
        com.halo.app.ui.zone6.Zone6ButtonSheet(editorLabel("Project colors"), { projectColors = false }) {
            Column(Modifier.fillMaxWidth().heightIn(max = 540.dp).verticalScroll(rememberScrollState()).padding(16.dp)) {
                val colors = (listOfNotNull(pendingPigment) + document.layers.asReversed().map { it.color } +
                    listOf(document.background, 0xFFF7F4EE.toInt(), 0xFF18203A.toInt())).distinct()
                com.halo.app.cross.ColorWorkbench(colors, null, export = false,
                    usePigment = if (busy || document.layers.size >= StudioDocument.MAX_LAYERS) null else { color ->
                        pendingPigment = color
                        swatches = studioRecentPigments(swatches, color)
                        projectColors = false
                    })
            }
        }
    }
    if (choosingShape && project != null) com.halo.app.ui.zone6.Zone6ButtonSheet(uiText("Vector studio"), { choosingShape = false }) {
        val ellipseName = stringResource(R.string.studio_ellipse)
        val canAdd = !busy && project.session.current.layers.size < StudioDocument.MAX_LAYERS
        FilledTonalButton(onClick = {
            choosingShape = false
            vectorEditing = Triple(project.revision, null, StudioShape.ROUNDED_RECT)
        }, enabled = canAdd, modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("New vector shape")) }
        TextButton({ choosingShape = false; add(StudioLayerKind.RECTANGLE, rectangleName) }, enabled = canAdd) { Text(rectangleName) }
        TextButton({ choosingShape = false; add(StudioLayerKind.ELLIPSE, ellipseName) }, enabled = canAdd) { Text(ellipseName) }
        val selectedShape = project.session.current.layers.firstOrNull {
            it.id == project.session.current.selectedLayerId && !it.editLocked &&
                it.kind in setOf(StudioLayerKind.RECTANGLE, StudioLayerKind.ELLIPSE)
        }
        if (selectedShape != null) TextButton(onClick = {
            choosingShape = false
            vectorEditing = Triple(project.revision, selectedShape,
                selectedShape.vector?.shape ?: if (selectedShape.kind == StudioLayerKind.ELLIPSE) StudioShape.ELLIPSE else StudioShape.ROUNDED_RECT)
        }, enabled = !busy) { Text(uiText("Edit selected shape")) }
        if (project.session.current.layers.count { it.canCombineShape() } >= 2) TextButton(onClick = {
            choosingShape = false
            combineRevision = project.revision
        }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Combine shapes")) }
    }
    combineRevision?.let { revision ->
        val current = project?.takeIf { it.revision == revision }
        if (current != null && !busy) StudioCombineShapesDialog(current.session.current, onApply = { command ->
            combineRevision = null
            viewModel.command(revision, command)
        }, onDismiss = { combineRevision = null })
        else LaunchedEffect(revision) { combineRevision = null }
    }
    vectorEditing?.let { (revision, layer, shape) ->
        val current = project?.takeIf { it.revision == revision }
        if (current != null) StudioVectorDialog(current.session.current, layer, shape, onApply = { updated ->
            viewModel.command(revision, if (layer == null) StudioCommand.Add(updated) else StudioCommand.Replace(updated))
            vectorEditing = null
        }, onDismiss = { vectorEditing = null })
        else LaunchedEffect(revision) { vectorEditing = null }
    }
    moveTarget?.let { (snapshot, layer) ->
        StudioMoveDialog(snapshot.session.current, layer, projectId == snapshot.id && projectRevision == snapshot.revision && !busy && !layer.editLocked,
            onApply = { viewModel.command(snapshot.revision, it); moveTarget = null }, onDismiss = { moveTarget = null })
    }
    eyedropper?.let { snapshot ->
        StudioEyedropperDialog(viewModel.service, snapshot.session.current, projectRevision == snapshot.revision && !busy, { color ->
            pendingPigment = color
            swatches = studioRecentPigments(swatches, color)
            eyedropper = null
        }, { eyedropper = null })
    }
    fillTarget?.let { snapshot ->
        val name = uiText("Fill")
        StudioFillDialog(viewModel.service, snapshot.session.current, pendingPigment ?: 0xff18203a.toInt(), projectRevision == snapshot.revision && !busy,
            onApply = { request -> viewModel.fill(snapshot.revision, request, name); fillTarget = null }, onDismiss = { fillTarget = null })
    }
    retouchTarget?.let { review ->
        StudioRetouchReview(viewModel, review, appearance.leftHanded,
            current = projectId == review.snapshot.id && projectRevision == review.snapshot.revision &&
                review.selection === pixelSelection && !busy) { retouchTarget = null }
    }
    toneTarget?.let { review ->
        StudioToneReview(viewModel, review, appearance.leftHanded,
            current = projectId == review.project.id && projectRevision == review.project.revision && !busy) { toneTarget = null }
    }
    pixelTarget?.let { (snapshot, tool, originalMask) ->
        StudioPixelInstrumentDialog(viewModel, snapshot, tool, originalMask,
            originalMask === pixelSelection && projectRevision == snapshot.revision && projectId == snapshot.id && !busy, onDismiss = { pixelTarget = null })
    }
    eraseTarget?.let { target ->
        StudioErasePixelConfirmation(enabled = !busy && target === pixelSelection,
            onErase = {
                viewModel.applyPixels(target.projectRevision, StudioPixelEdit.Apply(StudioPixelOperation.ERASE), target)
                eraseTarget = null
            }, onDismiss = { eraseTarget = null })
    }
    if (wheelOpen) StudioColourWheel(pendingPigment ?: 0xff18203a.toInt(), swatches, { color ->
        pendingPigment = color; swatches = studioRecentPigments(swatches, color); wheelOpen = false
    }, { wheelOpen = false })
    if (symmetryOpen) StudioSymmetryDialog({ symmetry ->
        openInk(InkMode.DRAW, preset = pendingPigment?.let { StudioPigment(it, 5) }, symmetry = symmetry)
        pendingPigment = null; symmetryOpen = false
    }, { symmetryOpen = false })
    if (referenceOpen && project != null) StudioReferenceDialog(images, pinnedReference, referenceOpacity, referenceOnTop,
        loading = busy || library.imagesLoading,
        onOpacity = { referenceOpacity = it }, onAlwaysOnTop = { referenceOnTop = it }, onChoose = ::pinReference,
        onBrowse = { referencePickOwner = project.id; referencePicker.launch(arrayOf("image/*")) },
        onRemove = ::unpinReference, onDismiss = { referenceOpen = false })
    if (paletteOpen) StudioQuickPaletteDialog(swatches, pendingPigment, project != null && !busy, { pigment ->
        swatches = studioRecentPigments(swatches, pigment.color)
        pendingPigment = null
        paletteOpen = false
        openInk(InkMode.DRAW, preset = pigment, newLayer = true)
    }, { paletteOpen = false })
    lightTarget?.let { (snapshot, layer) ->
        StudioLightDialog(viewModel.service, snapshot.session.current, layer, projectRevision == snapshot.revision && !busy,
            onApply = { viewModel.command(snapshot.revision, it); lightTarget = null }, onDismiss = { lightTarget = null })
    }
    if (addingLayer && project != null) ModalBottomSheet(onDismissRequest = { addingLayer = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.zone5_choose_layer), style = MaterialTheme.typography.titleLarge)
            Zone5ActionButton(stringResource(R.string.studio_import_image), "action_import", !busy, Modifier.fillMaxWidth()) {
                addingLayer = false; importBaseRevision = project.revision; importing = true
            }
            val textName = stringResource(R.string.studio_text)
            val rectangleName = stringResource(R.string.studio_rectangle)
            val ellipseName = stringResource(R.string.studio_ellipse)
            val drawName = stringResource(R.string.studio_draw)
            listOf(Triple(StudioLayerKind.TEXT, textName, "studio_text"), Triple(StudioLayerKind.RECTANGLE, rectangleName, "studio_shapes"),
                Triple(StudioLayerKind.ELLIPSE, ellipseName, "studio_shapes")).forEach { (kind, name, icon) ->
                Zone5ActionButton(name, icon, !busy, Modifier.fillMaxWidth()) {
                    addingLayer = false; editing = StudioLayerEdit(project.revision,
                        StudioLayer(name = name, kind = kind, bounds = StudioRect(100, 100, 800, 300)), true)
                }
            }
            Zone5ActionButton(drawName, "studio_draw", !busy, Modifier.fillMaxWidth()) {
                addingLayer = false; draw()
            }
        }
    }
    background?.let { snapshot -> StudioBackgroundDialog(snapshot.session.current.background,
        { viewModel.command(snapshot.revision, StudioCommand.Background(it)) }, { background = null }) }
    editing?.let { draft -> StudioLayerDialog(draft.layer, applyLayer@{ updated ->
        if (!draft.adding && updated == draft.layer) return@applyLayer
        val command = if (draft.adding) StudioCommand.Add(updated) else if (draft.layer.locked && !updated.locked)
            StudioCommand.Batch(listOf(StudioCommand.Replace(draft.layer.copy(locked = false)), StudioCommand.Replace(updated)))
            else StudioCommand.Replace(updated)
        viewModel.command(draft.revision, command)
    }, { editing = null }, geometryFirst = draft.geometryFirst, fixedPoster = document?.fixedPoster == true,
        current = !busy && projectRevision == draft.revision) }
    transforms?.let { draft -> StudioTransformDialog(viewModel.service, draft.session.current,
        { viewModel.command(draft.revision, it) }, { transforms = null }, cropOnly = cropOnly) }
    if (layers && project != null) com.halo.app.ui.zone6.Zone6ButtonSheet(
        stringResource(R.string.z6_sheet_layers), { layers = false }) {
        StudioLayerPanel(project, busy, images, onCommand = { viewModel.command(project.revision, it) },
            onAdd = { layers = false; addingLayer = true },
            onEdit = { layer -> layers = false; editing = StudioLayerEdit(project.revision, layer) },
            onPosition = { layer -> layers = false; moveTarget = project to layer },
            onRemove = { layer -> layers = false; removingLayer = StudioLayerEdit(project.revision, layer) },
            undo = { viewModel.edit(project.revision, "undo") },
            redo = { viewModel.edit(project.revision, "redo") }, service = viewModel.service) {
            StudioDocumentPreview(viewModel.service, project.session.current, Modifier.fillMaxWidth().height(104.dp))
        }
    }
    removingLayer?.let { target ->
        val valid = !busy && projectRevision == target.revision &&
            project.session.current.layers.any { it == target.layer && !it.editLocked }
        StudioAlertDialog(onDismissRequest = { removingLayer = null },
            title = { Text(stringResource(R.string.studio_remove)) },
            text = { Column {
                Text(if (valid) target.layer.name else stringResource(R.string.zone5_document_changed))
                if (valid && target.layer.group != null) Text(stringResource(R.string.desk_frame_remove))
            } },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.command(target.revision, StudioCommand.Remove(target.layer.id))
                    removingLayer = null
                }, enabled = valid) { Text(uiText("Delete"), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removingLayer = null }) { Text(uiText("Cancel")) } })
    }
    if (importing) ModalBottomSheet(onDismissRequest = { importing = false }) {
        val valid = project != null && project.revision == importBaseRevision
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            if (!valid) Text(stringResource(R.string.zone5_document_changed))
            Button(onClick = {
                pickerProjectId = projectId; pickerProjectRevision = importBaseRevision
                importing = false; picker.launch(arrayOf("image/*"))
            }, enabled = !busy && valid) { Text(stringResource(R.string.studio_import_image)) }
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                if (library.imagesLoading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (library.imagesError) item {
                    Text(stringResource(R.string.zone5_unavailable), color = MaterialTheme.colorScheme.error)
                    Zone5ActionButton(uiText("Try again"), "action_refresh", onClick = viewModel::retryLibrary)
                } else if (images.isEmpty()) item { Text(stringResource(R.string.zone5_no_images)) }
                items(images, key = { it.objectId.value }) { image ->
                    ListItem(headlineContent = { Text(image.displayName, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        leadingContent = { CanvasAnnotatedFilePreview(image, "", Modifier.size(48.dp), maxDimension = 128) },
                        modifier = Modifier.clickable(enabled = !busy && valid) { project?.takeIf { it.revision == importBaseRevision }?.let { target ->
                            viewModel.importExisting(image.objectId.value, requireNotNull(image.version), target)
                        }; importing = false })
                }
            }
        }
    }
    if (historyOpen) StudioAlertDialog(onDismissRequest = { if (!busy) { historyOpen = false; viewModel.dismissVersions() } },
        title = { Text(stringResource(R.string.studio_versions)) }, text = {
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                if (!state.versionsLoaded && !state.error) item { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(uiText("Loading…")) }
                if (state.error) item { StudioRecoveryNotice(state, viewModel::retry, viewModel::dismissError) }
                if (state.versionsLoaded && state.versions.isEmpty()) item { Text(stringResource(R.string.zone5_no_versions)) }
                items(state.versions, key = { it.revision }) { version -> TextButton(onClick = { project?.let { versionPreview = StudioVersionPreview(it.revision, version) } }, enabled = !busy) {
                    Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(version.savedAt)))
                } }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = { historyOpen = false; viewModel.dismissVersions() }, enabled = !busy) { Text(stringResource(R.string.studio_close)) } })
    versionPreview?.let { target ->
        val document = remember(target.version) { runCatching { StudioDocumentCodec.decode(target.version.document) }.getOrNull() }
        val valid = !busy && projectId == target.version.objectId && projectRevision == target.baseRevision && document != null
        StudioAlertDialog(onDismissRequest = { if (!busy) versionPreview = null },
            title = { Text(stringResource(R.string.studio_versions)) }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(target.version.savedAt)))
                    document?.let { StudioDocumentPreview(viewModel.service, it, Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 300.dp)) }
                    if (!valid && !busy) Text(stringResource(R.string.zone5_document_changed))
                    StudioRecoveryNotice(state, viewModel::retry, viewModel::dismissError)
                }
            }, confirmButton = { TextButton(onClick = {
                restoring = viewModel.restore(target.version.revision, target.baseRevision, target.version.objectId)
            }, enabled = valid) { Text(stringResource(R.string.studio_restore)) } },
            dismissButton = { TextButton(onClick = { versionPreview = null }, enabled = !busy) { Text(stringResource(R.string.studio_cancel)) } })
    }
    state.output?.let { output ->
        val layered = StudioProjectFormat.entries.firstOrNull { it.canReopen && it.mime == output.mimeType }
        StudioAlertDialog(onDismissRequest = viewModel::dismissOutput,
        title = { Text(stringResource(R.string.studio_output_saved)) }, text = { Column { Text(output.displayName); WorkspaceExportButton(output); WorkspaceContinueButton(output.objectId.value, output.version) } },
        confirmButton = {
            if (layered != null) FilledTonalButton(onClick = { viewModel.openLayeredCopy(output, layered) }, enabled = !busy) {
                Text(stringResource(R.string.desk_open_as_project))
            } else TextButton(onClick = { viewModel.dismissOutput(); onOpenOutput(output) }) {
                Text(stringResource(R.string.studio_open_output))
            }
        },
        dismissButton = { if (layered != null || output.mimeType in setOf("image/png", "image/jpeg", "application/pdf")) TextButton(onClick = {
            viewModel.dismissOutput(); onInsertOutput(output)
        }) { Text(stringResource(R.string.studio_insert_canvas)) } }) }
    activeInk?.let { session -> key(session) { StudioInkDialog(viewModel.service, session, {
        viewModel.saveInkCopy(session, defaultName)
    }, { discard -> viewModel.closeDrawing(session, discard) }, initialMode = inkMode, turning = turningFrame || busy,
        actionFailed = state.failure?.operation in setOf(StudioOperation.COPY, StudioOperation.EDIT),
        onFrame = { change -> inkMode = InkMode.DRAW; viewModel.turnFrame(session, change) }, reference = {
        if (referenceOnTop) pinnedReference?.let { file ->
            StudioReferenceOverlay(file, referenceOpacity, ::unpinReference, Modifier.align(Alignment.TopEnd).padding(4.dp))
        }
    }) } }
}

@Composable
private fun StudioCanvasNameDialog(onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    var title by rememberSaveable { mutableStateOf("") }
    StudioAlertDialog(onDismissRequest = onDismiss, title = { Text(uiText("New canvas")) }, text = {
        OutlinedTextField(title, { title = it.take(160) }, label = { Text(uiText("Title")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    }, confirmButton = { TextButton(onClick = { onCreate(title.trim()) }, enabled = title.trim().isNotEmpty()) { Text(uiText("Create")) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.studio_cancel)) } })
}

@Composable
internal fun StudioNameDialog(initial: String, onApply: (String) -> Unit, onDismiss: () -> Unit,
    enabled: Boolean = true, title: String = "") {
    var value by rememberSaveable(initial) { mutableStateOf(initial) }
    StudioAlertDialog(onDismissRequest = onDismiss, title = { Text(title.ifBlank { stringResource(R.string.studio_project_name) }) },
        text = { Column {
            OutlinedTextField(value, { value = it.take(120) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            if (!enabled) Text(stringResource(R.string.zone5_document_changed))
        } },
        confirmButton = { TextButton(onClick = { onApply(value) }, enabled = enabled && value.isNotBlank()) { Text(stringResource(R.string.studio_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.studio_cancel)) } })
}
