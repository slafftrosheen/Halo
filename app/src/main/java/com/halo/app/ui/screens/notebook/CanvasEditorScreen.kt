package com.halo.app.ui.screens.notebook

import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.zone5.Zone5ActionButton
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar
import com.halo.app.ui.zone6.BindHaloGestureAlternative
import com.halo.app.ui.zone6.HaloGesture
import com.halo.app.ui.zone6.LocalHaloPageGuidance
import com.halo.app.ui.zone6.haloGestureAnchor
import com.halo.app.ui.workspace.ToolLookDialog
import com.halo.app.ui.workspace.rememberToolAppearance
import com.halo.app.R

import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloVoiceTextActions
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.launch
import com.halo.app.data.notebook.CanvasFileMarkupCodec
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.data.notebook.CanvasVisualShape
import com.halo.app.data.notebook.CanvasVectorKind
import com.halo.app.data.notebook.CanvasVectorSource
import com.halo.app.data.notebook.CanvasReviewPin
import com.halo.app.data.notebook.canvasLockedIds
import com.halo.app.data.notebook.isCanvasContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import com.halo.app.ui.fx.rememberHaloReducedMotion
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import com.halo.app.data.notebook.CanvasConnectionTarget
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.ui.design.HaloScreenHeader
import com.halo.app.ui.design.HaloFocusAction
import com.halo.app.ui.design.HaloEmptyState
import com.halo.app.ui.design.HaloProgressPresentation
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.fx.haloDraftBorder
import com.halo.app.ui.fx.HaloFxAnimation
import com.halo.app.ui.fx.HaloFxMoment
import kotlinx.coroutines.delay
import com.halo.app.data.notebook.CanvasNode
import kotlin.math.roundToInt

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CanvasEditorScreen(viewModel: CanvasEditorViewModel, focusNodeId: String? = null,
    onOpenStudio: ((String, String?) -> Unit)? = null, kidsMode: Boolean = false, onBack: () -> Unit) {
    var toolsExpanded by rememberSaveable(viewModel.canvasId) { mutableStateOf(false) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var requestedList by rememberSaveable(viewModel.canvasId) { mutableStateOf<Boolean?>(null) }
    val layerReview by viewModel.layerReview
    var editingCardId by remember(viewModel.canvasId) { mutableStateOf<String?>(null) }
    var showLayers by rememberSaveable(viewModel.canvasId) { mutableStateOf(false) }
    val touchExploration = canvasTouchExplorationEnabled()
    val viewMode = com.halo.app.ui.theme.rememberVisualPreferences().viewMode
    val easyView = viewMode == com.halo.app.ui.theme.HaloViewMode.EASY
    val depth = when (viewMode) {
        com.halo.app.ui.theme.HaloViewMode.EASY -> com.halo.app.ui.canvas.v13.Depth.SIMPLE
        com.halo.app.ui.theme.HaloViewMode.STANDARD -> com.halo.app.ui.canvas.v13.Depth.STANDARD
        com.halo.app.ui.theme.HaloViewMode.COMPACT -> com.halo.app.ui.canvas.v13.Depth.PRO
    }
    val context = LocalContext.current
    val guidance = LocalHaloPageGuidance.current
    val currentGuidance by rememberUpdatedState(guidance)
    val appearanceOwner = remember(viewModel.canvasId, context.applicationContext) { canvasAppearanceOwner(context, viewModel.canvasId) }
    var savedAppearance by rememberToolAppearance(appearanceOwner)
    var appearanceDraft by remember(viewModel.canvasId) { mutableStateOf<CanvasAppearance?>(null) }
    val appearance = appearanceDraft ?: savedAppearance?.current ?: CanvasAppearance()
    val canCustomize = !kidsMode && !state.loading && !state.missing && savedAppearance != null
    fun customize() {
        if (canCustomize) appearanceDraft = savedAppearance?.current
    }
    val showAsList = requestedList ?: (appearance.openAsList || easyView || touchExploration)
    val remoteInk = com.halo.app.di.ManualDependencyGraph.deviceSessionManager.ink
    val remoteSessions by remoteInk.sessions.collectAsStateWithLifecycle()
    val remotePreviews by remoteInk.previews.collectAsStateWithLifecycle()
    LaunchedEffect(remoteSessions.isNotEmpty()) {
        if (remoteSessions.isNotEmpty()) while (true) { delay(1000); remoteInk.refresh() }
    }
    var requestedPreviewId by remember(viewModel.canvasId) { mutableStateOf<String?>(null) }
    LaunchedEffect(state.selectedNodeId) { requestedPreviewId = state.selectedNodeId }
    var observedOrganizationCommit by remember(viewModel.canvasId) {
        mutableLongStateOf(state.organizationCommitRevision)
    }
    var showArrangeMoment by remember(viewModel.canvasId) { mutableStateOf(false) }
    LaunchedEffect(state.organizationCommitRevision) {
        val revision = state.organizationCommitRevision
        val newlyCommitted = canvasArrangeShouldPlay(observedOrganizationCommit, revision)
        observedOrganizationCommit = revision
        if (newlyCommitted) {
            showArrangeMoment = true
            delay(1000L)
            showArrangeMoment = false
        }
    }
    val reducedCanvasMotion = rememberHaloReducedMotion()
    // Shared per-card motion values let graph edges follow their cards.
    // Values are logical board coordinates, not screen pixels: panning/zooming
    // and manual dragging retain their direct, zero-latency behavior.
    val cardMotion = remember(viewModel.canvasId) {
        mutableStateMapOf<String, CanvasCardMotion>()
    }
    LaunchedEffect(state.nodes, state.organizingMotionNodeIds, reducedCanvasMotion) {
        val validIds = state.nodes.mapTo(mutableSetOf()) { it.id }
        cardMotion.keys.toList().filterNot { it in validIds }.forEach { cardMotion.remove(it) }
        for (node in state.nodes) {
            val motion = cardMotion.getOrPut(node.id) { CanvasCardMotion(node.x, node.y) }
            val glide = canvasCardShouldGlide(
                node.id, state.organizingMotionNodeIds, reducedCanvasMotion,
            )
            launch {
                if (glide) motion.x.animateTo(node.x, tween(durationMillis = 560))
                else motion.x.snapTo(node.x)
            }
            launch {
                if (glide) motion.y.animateTo(node.y, tween(durationMillis = 560))
                else motion.y.snapTo(node.y)
            }
        }
    }
    val boardEditingEnabled = state.canEditBoard()
    var groupSelection by remember(viewModel.canvasId) { mutableStateOf<Set<String>?>(null) }
    var reviewIndex by remember(viewModel.canvasId) { mutableStateOf(false) }
    var pinPlacing by remember(viewModel.canvasId) { mutableStateOf(false) }
    var pinPosition by remember(viewModel.canvasId) { mutableStateOf<Offset?>(null) }
    var reviewPinId by remember(viewModel.canvasId) { mutableStateOf<String?>(null) }
    val lockedIds = remember(state.nodes, state.edges) { canvasLockedIds(state.nodes, state.edges) }
    // Dismiss stale action menus if a background operation takes ownership of the board.
    // Saveable drafts remain intact and can be resumed when the board is ready.
    val memoReadiness by viewModel.memoReadiness.collectAsStateWithLifecycle()
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = .31f)
    val edgeColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.66f)
    val linkPaper = MaterialTheme.colorScheme.surfaceContainerHighest.toArgb()
    val linkInk = MaterialTheme.colorScheme.onSurface.toArgb()
    val guideTone = com.halo.app.ui.theme.brandAccent(
        androidx.compose.foundation.isSystemInDarkTheme(), com.halo.app.ui.theme.HaloAccent.LILAC).ink
    var frameDialog by remember(viewModel.canvasId) { mutableStateOf(false) }
    var designFrame by remember(viewModel.canvasId) { mutableStateOf<CanvasNode?>(null) }
    if (frameDialog && !kidsMode && boardEditingEnabled) CanvasPosterFrameDialog(viewModel.canvasId, designFrame) { frameDialog = false }
    var showImageStudio by remember { mutableStateOf(false) }
    var showAi by rememberSaveable { mutableStateOf(false) }
    var draftReviewOpen by rememberSaveable(viewModel.canvasId) { mutableStateOf(true) }
    val leaveBoard: () -> Unit = {
        val current = viewModel.uiState.value
        when {
            current.aiKeeping -> Unit
            current.aiDraft != null && !current.missing -> draftReviewOpen = true
            else -> {
                if (current.aiBusy) viewModel.discardAi()
                viewModel.leave(onBack)
            }
        }
    }
    BackHandler(onBack = leaveBoard)
    LaunchedEffect(state.aiDraftRevision) { if (state.aiDraft != null) draftReviewOpen = true }
    var previousGeneratedDraft by remember(viewModel.canvasId) {
        mutableLongStateOf(state.aiDraftRevision)
    }
    var showDraftDrawOn by remember(viewModel.canvasId) { mutableStateOf(false) }
    LaunchedEffect(state.aiDraftRevision) {
        val revision = state.aiDraftRevision
        val arrived = canvasDraftDrawOnShouldPlay(
            previousGeneratedDraft, revision, state.aiDraft != null,
        )
        previousGeneratedDraft = revision
        if (arrived) {
            showDraftDrawOn = true
            delay(900L) // supplied Draw-on: once, never a working-loop
            showDraftDrawOn = false
        }
    }
    var menu by remember { mutableStateOf(false) }
    var arrangeTarget by remember(viewModel.canvasId) { mutableStateOf<Pair<Set<String>, CanvasEditorUiState>?>(null) }
    var layoutRequest by remember(viewModel.canvasId) { mutableStateOf<CanvasLayoutRequest?>(null) }
    // NB04: one contextual suggestion, never an automatic graph mutation.
    // The user must have explicitly selected four cards. Dismissing this
    // suggestion leaves the cards and selection untouched.
    var dismissedGroupSuggestion by rememberSaveable(viewModel.canvasId) {
        mutableStateOf("")
    }
    var rename by rememberSaveable { mutableStateOf(false) }
    var title by rememberSaveable { mutableStateOf("") }
    var picker by remember { mutableStateOf(false) }
    var insertMenu by remember { mutableStateOf(false) }
    var cardMenu by remember { mutableStateOf(false) }
    val cardDraft by viewModel.cardDraft.collectAsStateWithLifecycle()
    LaunchedEffect(boardEditingEnabled) { if (!boardEditingEnabled) cardMenu = false }
    var inboxCapture by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var connecting by remember(viewModel) { mutableStateOf(false) }
    var connectionFrom by remember(viewModel) { mutableStateOf<String?>(null) }
    var connectionTo by remember(viewModel) { mutableStateOf<String?>(null) }
    var connectionPointer by remember(viewModel) { mutableStateOf<Offset?>(null) }
    var chooseConnectionLabel by remember(viewModel) { mutableStateOf(false) }
    fun endConnect() {
        connecting = false
        connectionFrom = null
        connectionTo = null
        connectionPointer = null
        chooseConnectionLabel = false
    }
    fun startConnect(from: String? = state.selectedNodeId) {
        if (!boardEditingEnabled || state.nodes.size < 2) return
        connecting = true
        connectionFrom = from
        connectionTo = null
        connectionPointer = null
    }
    fun chooseConnectionNode(id: String) {
        if (connectionFrom == null) connectionFrom = id
        else if (id != connectionFrom) connectionTo = id
    }
    if (!showAsList && !kidsMode && boardEditingEnabled && state.nodes.size > 1) {
        BindHaloGestureAlternative(HaloGesture.CANVAS_LINK) { startConnect() }
    }
    var pairReview by remember { mutableStateOf(false) }
    var revisingLine by remember(viewModel) { mutableStateOf<CanvasConnectionTarget?>(null) }
    LaunchedEffect(state.selectedNodeIds) {
        if (state.selectedNodeIds.size != 2) pairReview = false
    }
    LaunchedEffect(boardEditingEnabled, state.nodes.map { it.id }) {
        if (connecting && (!boardEditingEnabled || listOfNotNull(connectionFrom, connectionTo).any { id ->
                state.nodes.none { it.id == id }
            })) endConnect()
    }
    BackHandler(connecting && !chooseConnectionLabel) { endConnect() }
    var removing by remember(viewModel.canvasId) { mutableStateOf<List<CanvasNode>?>(null) }
    var boardWidth by remember { mutableStateOf(0) }
    var boardHeight by remember { mutableStateOf(0) }
    var focused by rememberSaveable(focusNodeId) { mutableStateOf(false) }
    LaunchedEffect(focusNodeId, state.loading, boardWidth, boardHeight, showAsList) {
        if (!focused && !state.loading && (showAsList || boardWidth > 0 && boardHeight > 0) && focusNodeId != null) {
            if (showAsList) viewModel.selectNode(focusNodeId) else viewModel.focusNode(focusNodeId)
            focused = true
        }
    }
    val selected = state.nodes.firstOrNull { it.id == state.selectedNodeId }
    val lifecycleOwner = LocalLifecycleOwner.current
    val inkSession = viewModel.inkSession
    val sketchOpen = inkSession.active?.kind == "sketch"
    fun startSketch(card: CanvasNode? = null) = inkSession.open(card, viewModel.uiState.value.drawingDraft)
    fun annotate(card: CanvasNode, version: String?) =
        inkSession.open(card, viewModel.uiState.value.drawingDraft, annotate = true, version = version)
    var stitchSources by remember { mutableStateOf<List<Pair<String, com.halo.app.data.workspace.CanvasStitchSource>>>(emptyList()) }
    var stitchPickerIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var searchOpen by rememberSaveable(viewModel.canvasId) { mutableStateOf(false) }
    var listJump by remember(viewModel.canvasId) { mutableStateOf<String?>(null) }
    var navigationControls by rememberSaveable(viewModel.canvasId) { mutableStateOf(false) }
    var handMode by rememberSaveable(viewModel.canvasId) { mutableStateOf(false) }
    var minimapOpen by remember(viewModel.canvasId) { mutableStateOf(false) }
    var minimapJump by remember(viewModel.canvasId) { mutableStateOf<String?>(null) }
    var minimapFit by remember(viewModel.canvasId) { mutableStateOf(false) }
    var shapeOpen by remember(viewModel.canvasId) { mutableStateOf(false) }
    var pathRequest by remember(viewModel.canvasId) { mutableStateOf<CanvasVectorSource?>(null) }
    var shapeTarget by remember(viewModel.canvasId) { mutableStateOf<CanvasNode?>(null) }
    var frameOpen by remember(viewModel.canvasId) { mutableStateOf(false) }
    val printDesk = viewModel.printDesk
    val printOpen = printDesk.open
    LaunchedEffect(kidsMode, printDesk) { if (kidsMode) printDesk.dismiss() }
    var pageCopy by remember(viewModel.canvasId) { mutableStateOf<PageEdit?>(null) }
    var artboards by remember(viewModel.canvasId) { mutableStateOf(false) }
    var geometry by remember(viewModel.canvasId) { mutableStateOf<CanvasNode?>(null) }
    var presenting by remember(viewModel.canvasId) { mutableStateOf(false) }
    var inspected by remember(viewModel.canvasId) { mutableStateOf<List<CanvasNode>?>(null) }
    var pinInspector by rememberSaveable(viewModel.canvasId) { mutableStateOf(false) }
    var deskWidth by remember { mutableStateOf(0) }
    val inspectorWidth = (292f * density.fontScale.coerceIn(1f, 1.24f)).dp
    val hasSideRoom = with(density) { deskWidth.toDp() >= 444.dp + inspectorWidth }
    val allowSideTools = !kidsMode && !connecting && !state.loading && !state.missing
    val dockActive = hasSideRoom && allowSideTools && (showLayers || pinInspector)
    val boardFocus = remember(viewModel.canvasId) { FocusRequester() }
    var surfaceFocused by remember { mutableStateOf(false) }
    val allowKeys = !kidsMode && !connecting && !showAsList && !touchExploration && !pinPlacing
    fun inspectSelection() {
        val live = viewModel.uiState.value
        if (!kidsMode && live.canEditBoard() && !connecting) {
            showLayers = false
            if (hasSideRoom) pinInspector = true
            else inspected = live.nodes.filter { it.id in live.selectedNodeIds }.takeIf { it.isNotEmpty() }
        }
    }
    var autoFocusNewText by remember(viewModel.canvasId) { mutableStateOf<String?>(null) }
    var selectionStart by remember(viewModel.canvasId) { mutableStateOf<Offset?>(null) }
    var selectionEnd by remember(viewModel.canvasId) { mutableStateOf<Offset?>(null) }
    val shellOwnsOrb = com.halo.app.ui.presence.LocalShellHaloOrb.current
    val pageOwner = ShellPageOwner("canvas", viewModel.canvasId,
        "${state.nodes.hashCode()}:${state.edges.hashCode()}:${state.selectedNodeIds.sorted()}:${state.selectedNodeId}",
        selectionIds = state.selectedNodeIds.ifEmpty { setOfNotNull(state.selectedNodeId) }.sorted(),
        statusLabel = when {
            connecting -> stringResource(com.halo.app.R.string.z6_connect_mode)
            state.loading -> uiText("Loading…")
            state.missing -> uiText("Canvas unavailable")
            state.saveState == CanvasSaveState.FAILED -> stringResource(com.halo.app.R.string.canvas_save_failed)
            state.saveState == CanvasSaveState.SAVING -> stringResource(com.halo.app.R.string.canvas_save_saving)
            state.saveState == CanvasSaveState.EDITING -> stringResource(com.halo.app.R.string.canvas_save_editing)
            !boardEditingEnabled -> uiText("Updating...")
            state.aiDraft != null || state.textDraft != null || state.drawingDraft != null -> stringResource(com.halo.app.R.string.canvas_review_draft)
            showAsList -> stringResource(com.halo.app.R.string.canvas_presentation_list)
            else -> stringResource(com.halo.app.R.string.zone5_saved_state)
        },
        helpDescription = stringResource(com.halo.app.R.string.zone5_help_canvas),
        guidanceBlocked = layerReview != null || connecting || appearanceDraft != null || navigationControls || minimapOpen || shapeOpen || printOpen || pathRequest != null ||
            frameOpen || artboards || pageCopy != null || geometry != null || presenting || inspected != null || layoutRequest != null || arrangeTarget != null ||
            groupSelection != null || reviewIndex || pinPlacing ||
            pinPosition != null || reviewPinId != null || !boardEditingEnabled || insertMenu || cardDraft != null || picker || showAi ||
            state.aiDraft != null || menu || toolsExpanded || searchOpen || inkSession.active != null || inkSession.review != null || showImageStudio,
        completedGuideIds = if (!state.loading && !state.missing && state.nodes.isNotEmpty()) setOf("canvas-add.v1", "canvas-new.v1") else emptySet(),
        helpSteps = listOf(com.halo.app.ui.presence.ShellGuideStep("canvas-add.v1", "page.canvas.add", stringResource(com.halo.app.R.string.zone5_guide_canvas), !state.loading && !state.missing && state.nodes.isNotEmpty())),
        nextStep = if (boardEditingEnabled && state.nodes.isEmpty() && !insertMenu && cardDraft == null && !picker && !showAi && state.aiDraft == null &&
            !menu && !toolsExpanded && !searchOpen && inkSession.active == null && inkSession.review == null && !showImageStudio)
            com.halo.app.ui.presence.ShellNextStep("canvas-add.v1", "page.canvas.add", stringResource(com.halo.app.R.string.zone5_guide_canvas)) else null,
        canonicalToolIds = listOf("halo_canvas_current", "halo_canvas_get", "halo_canvas_add_text", "halo_canvas_vector", "halo_canvas_arrange",
            "halo_canvas_edit_text", "halo_canvas_show_page", "halo_canvas_export_note", "halo_canvas_pdf_preview", "halo_canvas_pdf_save"),
        defaultDisabledActionReason = stringResource(when {
            state.loading -> com.halo.app.R.string.action_loading
            state.missing -> com.halo.app.R.string.action_missing
            else -> com.halo.app.R.string.action_wait
        }),
        disabledActionReasons = buildMap {
            if (!state.loading && !state.missing) {
                if (boardEditingEnabled && state.nodes.isEmpty()) {
                    put("page.canvas.arrange", uiText("Nothing in this view"))
                    put("page.canvas.export", uiText("Nothing in this view"))
                }
                if (state.nodes.isEmpty()) put("page.canvas.fit", uiText("Nothing in this view"))
                if (boardEditingEnabled && !state.redoAvailable) put("page.canvas.redo", stringResource(R.string.action_no_redo))
                if (boardEditingEnabled && !state.undoAvailable) put("page.canvas.undo", stringResource(com.halo.app.R.string.action_no_undo))
            }
        })
    BindShellPageActions(pageOwner, if (connecting) listOf(
        ShellPageAction("page.canvas.done-connect", uiText("Done"), HaloGlyph.SUCCESS, connectionFrom != null && connectionTo != null) {
            chooseConnectionLabel = true
        },
        ShellPageAction("page.canvas.cancel-connect", uiText("Cancel"), HaloGlyph.STOP) { endConnect() },
    ) else (if (state.saveState == CanvasSaveState.FAILED) listOf(
        ShellPageAction("page.canvas.retry-save", stringResource(com.halo.app.R.string.canvas_save_retry), HaloGlyph.NOTE) {
            viewModel.persistPending()
        }) else emptyList()) + listOf(
        ShellPageAction("page.canvas.add", "Add card", HaloGlyph.NOTE, boardEditingEnabled) { insertMenu = true },
        ShellPageAction("page.canvas.connect", "Connect", HaloGlyph.TOOL, boardEditingEnabled && state.nodes.size > 1) { startConnect() },
        ShellPageAction("page.canvas.arrange", stringResource(com.halo.app.R.string.zone5_arrange), HaloGlyph.TOOL,
            boardEditingEnabled && state.nodes.isNotEmpty()) {
            val current = viewModel.uiState.value
            arrangeTarget = current.selectedNodeIds.ifEmpty { setOfNotNull(current.selectedNodeId) } to current
        },
        ShellPageAction("page.canvas.fit", "Fit all cards", HaloGlyph.NOTE,
            !showAsList && state.nodes.isNotEmpty() && !state.loading && !state.missing) { viewModel.fitToContent() },
        ShellPageAction("page.canvas.view-layout", stringResource(
            if (showAsList) com.halo.app.R.string.canvas_presentation_show_board else com.halo.app.R.string.canvas_presentation_show_list
        ), HaloGlyph.NOTE, !state.loading && !state.missing) { requestedList = !showAsList },
        ShellPageAction("page.canvas.view-navigation", stringResource(com.halo.app.R.string.canvas_view_controls), HaloGlyph.TOOL,
            !state.loading && !state.missing) { requestedList = false; navigationControls = true },
        ShellPageAction("page.canvas.options", "Tools", HaloGlyph.ACTION, !state.loading && !state.missing) { menu = true },
        ShellPageAction("page.canvas.appearance", stringResource(R.string.alive_tool_edit_page), HaloGlyph.APPEARANCE,
            canCustomize, ::customize),
        ShellPageAction("page.canvas.find", stringResource(R.string.canvas_find_title), HaloGlyph.SEARCH, !state.loading && !state.missing) { searchOpen = true },
        ShellPageAction("page.canvas.tools", "More tools", HaloGlyph.TOOL) { toolsExpanded = !toolsExpanded },
        ShellPageAction("page.canvas.undo", "Undo", HaloGlyph.PREVIOUS, boardEditingEnabled && state.undoAvailable) { viewModel.undo() },
        ShellPageAction("page.canvas.redo", "Redo", HaloGlyph.NEXT, boardEditingEnabled && state.redoAvailable) { viewModel.redo() },
        ShellPageAction("page.canvas.export", "Export to note", HaloGlyph.FILE, boardEditingEnabled && state.nodes.isNotEmpty()) { viewModel.exportToNote() },
        ShellPageAction("page.canvas.rename", "Rename", HaloGlyph.NOTE, boardEditingEnabled) { title = state.title; rename = true },
        ShellPageAction("page.canvas.view-select", if (state.selectionMode) "Done selecting" else "Select cards", HaloGlyph.TOOL,
            boardEditingEnabled, viewModel::toggleSelectionMode),
    ))
    if (shellOwnsOrb) com.halo.app.ui.presence.BindShellUtilityBand(pageOwner, includesStatus = true) {
        ToolZoneHeader(state.title, onBack = leaveBoard, subtitle = pageOwner.statusLabel,
            onTitleLongClick = (::customize).takeIf { canCustomize }) {
            ToolZoneHeaderAction("page.canvas.options") {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(48.dp)) {
                    com.halo.app.ui.icons.HaloIcon(HaloGlyph.TOOL, uiText("Tools"))
                }
            }
        }
    }
    val canvasLook = savedAppearance
    if (canvasLook != null && appearanceDraft != null) {
        ToolLookDialog(R.string.alive_canvas_look, canvasLook, appearance, { appearanceDraft = it },
            onApply = {
                savedAppearance = appearanceOwner.apply(canvasLook, appearance)
                if (appearance.openAsList != canvasLook.current.openAsList) requestedList = null
                appearanceDraft = null
            }, onDismiss = { appearanceDraft = null }, preview = { CanvasAppearancePreview(appearance) }) {
            CanvasAppearanceControls(appearance, state.selectedNodeId) { appearanceDraft = it }
        }
    }
    if (navigationControls) CanvasNavigationDialog(state, onPan = { x, y ->
        viewModel.transform(x * density.density, y * density.density, 1f)
    }, onZoom = { factor -> viewModel.transform(0f, 0f, factor, boardWidth / 2f, boardHeight / 2f) },
        onMove = { x, y -> viewModel.uiState.value.let { current ->
            (if (current.selectionMode) current.selectedNodeIds.firstOrNull() else current.selectedNodeId)?.let {
                viewModel.moveNode(it, x * current.viewportScale, y * current.viewportScale)
            }
        } }, onFit = viewModel::fitToContent, onReset = viewModel::resetViewport,
        onDismiss = { navigationControls = false }, kidsMode = kidsMode)
    if (searchOpen && !state.loading && !state.missing) {
        ModalBottomSheet(onDismissRequest = { searchOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            CanvasFinder(state, viewModel::searchCanvas, onDismiss = { searchOpen = false }) { id ->
                val current = viewModel.uiState.value
                if (current.nodes.any { it.id == id } && !current.missing && !connecting) {
                    if (showAsList) {
                        if (!current.selectionMode) viewModel.selectNode(id)
                        listJump = id
                    } else viewModel.focusNode(id)
                    searchOpen = false
                }
            }
        }
    }
    var recognizing by remember { mutableStateOf(false) }
    var groupDialog by remember { mutableStateOf(false) }
    groupSelection?.let { ids ->
        val selection = state.nodes.filter { it.id in ids }
        CanvasGroupInstruments(selection, lockedIds, onAction = { action ->
            viewModel.manualSelectionActionOn(action, ids)
            groupSelection = null
        }, onDismiss = { groupSelection = null })
    }
    if (reviewIndex) {
        CanvasReviewIndex(state.nodes, boardEditingEnabled, onPlace = {
            reviewIndex = false
            requestedList = false
            handMode = false
            pinPlacing = true
        }, onOpen = { node ->
            reviewIndex = false
            reviewPinId = node.id
        }, onDismiss = { reviewIndex = false })
    }
    val commentPosition = pinPosition
    if (commentPosition != null) {
        CanvasReviewPinDialog(null, boardEditingEnabled, onChange = { pin ->
            viewModel.addReviewPin(commentPosition.x, commentPosition.y, pin) { id ->
                pinPosition = null
                reviewPinId = id
            }
        }, onDismiss = { pinPosition = null })
    } else {
        val reviewNode = state.nodes.firstOrNull { it.id == reviewPinId && it.type == CanvasNodeType.COMMENT }
        val reviewPin = reviewNode?.let { CanvasReviewPin.decode(it.text) }
        if (reviewNode != null && reviewPin != null) {
            key(reviewNode.id, reviewNode.revision) {
                CanvasReviewPinDialog(reviewPin, boardEditingEnabled, onChange = { pin ->
                    viewModel.updateReviewPin(reviewNode, pin) { }
                }, onDismiss = { reviewPinId = null })
            }
        }
    }
    BackHandler(enabled = pinPlacing) { pinPlacing = false }
    var groupTitle by rememberSaveable { mutableStateOf("") }
    var tagDialog by remember { mutableStateOf(false) }
    var tagTitle by rememberSaveable { mutableStateOf("") }

    cardDraft?.let { draft ->
        CanvasTextCardDialog(draft, state, viewModel::editTextCard, viewModel::cancelTextCard) { viewModel.saveTextCard() }
    }

    fun runCardTool(cards: List<CanvasNode>, action: CanvasCardAction) {
        if (cards.isEmpty() || kidsMode || connecting) return
        run {
            val ids = cards.mapTo(linkedSetOf()) { it.id }
            val live = viewModel.uiState.value
            if (live.canEditBoard() && live.selectedNodeIds == ids && live.nodes.filter { it.id in ids } == cards) {
                val card = cards.first()
                val file = card.refObjectId?.let(live.files::get)
                inspected = null
                when (action) {
                    CanvasCardAction.EDIT -> when (card.type) {
                        CanvasNodeType.SKETCH -> { startSketch(card) }
                        CanvasNodeType.SHAPE -> {
                            val vector = CanvasVectorSource.edit(card)
                            if (vector != null) pathRequest = vector
                            else { shapeTarget = card; shapeOpen = true }
                        }
                        else -> viewModel.openTextCard(card)
                    }
                    CanvasCardAction.TRACE -> pathRequest = CanvasVectorSource.derive(CanvasVectorKind.TRACE, cards)
                    CanvasCardAction.STROKE -> pathRequest = CanvasVectorSource.derive(CanvasVectorKind.STROKE, cards)
                    CanvasCardAction.LETTERING -> pathRequest = CanvasVectorSource.derive(CanvasVectorKind.LETTERING, cards)
                    CanvasCardAction.JOIN -> pathRequest = CanvasVectorSource.derive(CanvasVectorKind.COMBINE, cards)
                    CanvasCardAction.DIMENSION -> pathRequest = CanvasVectorSource.derive(CanvasVectorKind.DIMENSION, cards)
                    CanvasCardAction.POSITION -> geometry = card
                    CanvasCardAction.OPEN -> viewModel.openReference(card.id)
                    CanvasCardAction.REVIEW_POSTER -> { designFrame = card; frameDialog = true }
                    CanvasCardAction.IMAGE -> if (file != null) viewModel.photoEdit.value = CanvasFileEdit(card.id, file)
                    CanvasCardAction.PALETTE -> if (file != null) viewModel.saveImagePalette(card.id, file.version)
                    CanvasCardAction.PDF -> if (file != null) viewModel.pdfEdit.value = CanvasFileEdit(card.id, file)
                    CanvasCardAction.MARK -> if (file != null) {
                        annotate(card, file.version)
                    }
                    CanvasCardAction.TRANSCRIPT -> viewModel.writeTranscript(card.id)
                    CanvasCardAction.COMBINE -> stitchPickerIds = ids
                    CanvasCardAction.GROUP -> groupSelection = ids
                    CanvasCardAction.LAYOUT, CanvasCardAction.ALIGN -> layoutRequest = CanvasLayoutRequest(ids, action == CanvasCardAction.ALIGN)
                    CanvasCardAction.CONNECT -> if (ids.size == 2) pairReview = true else startConnect(card.id)
                    CanvasCardAction.ORDER -> viewModel.reviewLayers(ids)
                    CanvasCardAction.DUPLICATE -> viewModel.duplicateSelected()
                    CanvasCardAction.REMOVE -> removing = cards
                    CanvasCardAction.MORE -> { toolsExpanded = true; cardMenu = true }
                }
            }
        }
    }
    inspected?.takeUnless { kidsMode || connecting }?.let { cards ->
        CanvasSelectionInspector(state, cards, lockedIds, close = { inspected = null }) { runCardTool(cards, it) }
    }
    fun selectLayer(node: CanvasNode) {
        if (node.type == CanvasNodeType.COMMENT && !state.selectionMode) {
            if (!hasSideRoom) showLayers = false
            reviewPinId = node.id
        }
        else if (showAsList || state.selectionMode) {
            viewModel.selectNode(node.id)
            if (showAsList) listJump = node.id
        } else viewModel.focusNode(node.id)
    }
    BackHandler(enabled = dockActive && !sketchOpen && !pinPlacing && !presenting && appearanceDraft == null) {
        showLayers = false
        pinInspector = false
    }
    fun openLayerOrder() {
        editingCardId = null
        viewModel.reviewLayers(state.layerSelection)
    }
    fun followLayer() {
        if (showAsList) listJump = state.selectedNodeId else viewModel.fitSelection()
        if (!hasSideRoom) showLayers = false
    }
    layerReview?.let { session -> CanvasLayerReview(state, viewModel, session) }
    if (showLayers && layerReview == null && allowSideTools && deskWidth > 0 && !hasSideRoom) {
        ModalBottomSheet(onDismissRequest = { showLayers = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            CanvasLayers(state, lockedIds, Modifier.fillMaxWidth().fillMaxHeight(.85f).imePadding(),
                { showLayers = false }, ::selectLayer, ::openLayerOrder, ::followLayer)
        }
    }
    val toolsPane: @Composable () -> Unit = {
        if (showLayers) CanvasLayers(state, lockedIds, Modifier.width(inspectorWidth), { showLayers = false }, ::selectLayer, ::openLayerOrder, ::followLayer)
        else CanvasInspectorPane(state, lockedIds, Modifier.width(inspectorWidth), { pinInspector = false },
            if (showAsList) null else viewModel::fitSelection, ::runCardTool)
    }
    layoutRequest?.let { request ->
        CanvasLayoutDialog(state, request.selection, onDismiss = { layoutRequest = null }, startAlignment = request.align, startStack = request.stack) { plan ->
            layoutRequest = null
            viewModel.applyTidyLayout(plan, fit = !showAsList)
        }
    }
    arrangeTarget?.let { target ->
        val currentIds = state.selectedNodeIds.ifEmpty { setOfNotNull(state.selectedNodeId) }
        fun sameBoard(live: CanvasEditorUiState) =
            live.nodes == target.second.nodes && live.edges == target.second.edges && live.canEditBoard()
        val valid = boardEditingEnabled && sameBoard(state) && currentIds == target.first
        fun applyCurrent(action: () -> Unit) {
            val live = viewModel.uiState.value
            if (valid && sameBoard(live) && live.selectedNodeIds.ifEmpty { setOfNotNull(live.selectedNodeId) } == target.first) {
                arrangeTarget = null; action()
            }
        }
        ModalBottomSheet(onDismissRequest = { arrangeTarget = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(com.halo.app.R.string.zone5_arrange), style = MaterialTheme.typography.titleLarge)
                if (!valid) Text(stringResource(com.halo.app.R.string.zone5_document_changed))
                if (target.first.size == 1 && selected?.type == CanvasNodeType.FRAME && selected.refObjectId == null) {
                    Zone5ActionButton(stringResource(R.string.editor_inside_frame), "studio_align", valid, Modifier.fillMaxWidth()) {
                        applyCurrent { layoutRequest = CanvasLayoutRequest(target.first) }
                    }
                }
                if (target.first.size >= 2) {
                    Zone5ActionButton(stringResource(R.string.canvas_tidy_selection), "studio_align", valid, Modifier.fillMaxWidth()) {
                        applyCurrent { layoutRequest = CanvasLayoutRequest(target.first) }
                    }
                }
                Zone5ActionButton(stringResource(R.string.canvas_tidy_board), "studio_align", valid && state.nodes.size >= 2, Modifier.fillMaxWidth()) {
                    applyCurrent { layoutRequest = CanvasLayoutRequest() }
                }
                HorizontalDivider()
                Zone5ActionButton(uiText("Organize whole board"), "action_organize", valid, Modifier.fillMaxWidth()) {
                    applyCurrent { viewModel.organize(wholeBoard = true, ai = false) }
                }
                Zone5ActionButton(uiText("Organize selected"), "studio_align", valid && target.first.isNotEmpty(), Modifier.fillMaxWidth()) {
                    applyCurrent { viewModel.organize(wholeBoard = false, ai = false) }
                }
                Zone5ActionButton(uiText("Create group"), "studio_group", valid && target.first.size >= 2, Modifier.fillMaxWidth()) {
                    applyCurrent { viewModel.organize(wholeBoard = false, ai = false) }
                }
                Zone5ActionButton(stringResource(R.string.editor_layer_order), "action_up", valid && target.first.isNotEmpty(), Modifier.fillMaxWidth()) {
                    applyCurrent { viewModel.reviewLayers(target.first) }
                }
                Zone5ActionButton(uiText("Ungroup"), "studio_ungroup", valid && selected?.type == CanvasNodeType.GROUP, Modifier.fillMaxWidth()) {
                    applyCurrent { viewModel.manualSelectionAction("Ungroup") }
                }
            }
        }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importSource(uri)
    }

    EditorWorkspaceLayout(
        modifier = Modifier.fillMaxSize()
            .background(com.halo.app.ui.theme.haloWorkspaceBackground())
            .then(if (shellOwnsOrb) Modifier else Modifier.imePadding()),
        dockAtStart = appearance.leftHanded,
        dock = if (dockActive) toolsPane else null,
        deskModifier = Modifier.onSizeChanged { deskWidth = it.width }
            .background(MaterialTheme.colorScheme.surfaceContainerLow),
        dialogs = {
            if (minimapOpen) CanvasMinimapSheet(state.nodes, { id ->
                requestedList = false; minimapJump = id; minimapOpen = false
            }, onFit = { requestedList = false; minimapFit = true; minimapOpen = false }, onDismiss = { minimapOpen = false })
            LaunchedEffect(showAsList, boardWidth, boardHeight, minimapJump, minimapFit) {
                if (!showAsList && boardWidth > 0 && boardHeight > 0) {
                    minimapJump?.let(viewModel::focusNode)
                    if (minimapFit) viewModel.fitToContent()
                    minimapJump = null; minimapFit = false
                }
            }
            pathRequest?.takeUnless { kidsMode || connecting }?.let { draft ->
                CanvasVectorReview(draft, state, { pathRequest = null }) { shape, complete ->
                    viewModel.applyVector(draft, shape, complete)
                }
            }
            if (shapeOpen) CanvasShapeDialog(shapeTarget?.let { CanvasVisualShape.decode(it.text) } ?: CanvasVisualShape(),
                editing = shapeTarget != null, ready = boardEditingEnabled && shapeTarget?.let { state.nodes.firstOrNull { node -> node.id == it.id } == it } != false,
                onApply = { shape ->
                    val existing = shapeTarget
                    if (existing == null) viewModel.addShape(shape) else viewModel.updateShape(existing, shape)
                    shapeTarget = null; shapeOpen = false
                }, onDismiss = { shapeTarget = null; shapeOpen = false })
            if (frameOpen) CanvasFrameDialog(boardEditingEnabled, onInsert = { title, preset ->
                requestedList = false
                handMode = false
                viewModel.addFrame(title, preset)
                frameOpen = false
            }, onDismiss = { frameOpen = false })
            if (!kidsMode) pageCopy?.let { edit ->
                CanvasPageEdit(viewModel, state, appearance.links, edit, { pageCopy = null }, {
                    pageCopy = null
                    handMode = false
                    requestedList = false
                })
            }
            if (!kidsMode && printOpen) CanvasPrintReview(viewModel, state, appearance.links, close = printDesk::dismiss)
            if (!kidsMode && artboards) CanvasArtboards(viewModel, state, appearance.links, close = { artboards = false },
                copied = { handMode = false; requestedList = false },
                print = { artboards = false; printDesk.open = true }, add = {
                artboards = false; frameOpen = true
            }) { id, play ->
                artboards = false
                handMode = false
                requestedList = false
                viewModel.focusNode(id)
                if (play) presenting = true else viewModel.fitSelection()
            }
            if (!kidsMode) geometry?.let { node ->
                CanvasPositionReview(node, state, { geometry = null }) { plan ->
                    geometry = null
                    viewModel.applyGeometry(plan)
                }
            }
            if (!kidsMode && presenting) CanvasPresentDialog(state, viewModel.canvasId, appearance.links) { presenting = false }
            DisposableEffect(viewModel, lifecycleOwner) {
                com.halo.app.di.ManualDependencyGraph.activeCanvasForCapture.value = viewModel.canvasId
                val desk = viewModel.printDesk
                desk.visible(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> desk.visible(true)
                        Lifecycle.Event.ON_PAUSE -> desk.visible(false)
                        Lifecycle.Event.ON_STOP -> viewModel.persistPending()
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    desk.visible(false)
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    viewModel.persistPending()
                    if (com.halo.app.di.ManualDependencyGraph.activeCanvasForCapture.value == viewModel.canvasId)
                        com.halo.app.di.ManualDependencyGraph.activeCanvasForCapture.value = null
                }
            }
            if (inboxCapture) InboxCaptureDialog(viewModel.canvasId) { inboxCapture = false }
            if (insertMenu) AlertDialog(
                onDismissRequest = { insertMenu = false },
                title = { Text(uiText("Add to Canvas")) },
                text = {
                    // NB04: one Add entry point invokes the existing durable card,
                    // recorder, picker and image owners; none is a mocked attachment.
                    Column(Modifier.fillMaxWidth().heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { insertMenu = false; viewModel.openTextCard() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) { Text(uiText("Add text card")) }
                        OutlinedButton(
                            onClick = {
                                insertMenu = false
                                startSketch()
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) { Text(uiText("Sketch")) }
                        OutlinedButton(
                            onClick = { insertMenu = false; inboxCapture = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) { Text(uiText("Photo or voice memo")) }
                        OutlinedButton(
                            onClick = { insertMenu = false; picker = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) { Text(uiText("Link a workspace item")) }
                        OutlinedButton(
                            onClick = { insertMenu = false; filePicker.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) { Text(uiText("Add a file or PDF")) }
                        OutlinedButton(onClick = { insertMenu = false; groupDialog = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(uiText("Group")) }
                        if (!kidsMode) OutlinedButton(onClick = { insertMenu = false; designFrame = null; frameDialog = true },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.poster_frame_add)) }
                        if (viewModel.imageStudio != null) OutlinedButton(
                            onClick = {
                                insertMenu = false
                                viewModel.imageStudio?.prepare()
                                showImageStudio = true
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        ) { Text(uiText("Create an image")) }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { insertMenu = false }) { Text(uiText("Cancel")) }
                }
            )
            CanvasOrganizationDialog(viewModel, state)
            var boardAnchor by rememberSaveable(viewModel.canvasId) { mutableStateOf<FloatArray?>(null) }
            LaunchedEffect(sketchOpen, showAsList, boardWidth, boardHeight, state.loading) {
                if (showAsList || state.loading || boardWidth <= 0 || boardHeight <= 0) return@LaunchedEffect
                if (sketchOpen && boardAnchor == null) {
                    val scale = state.viewportScale * density.density
                    boardAnchor = floatArrayOf((boardWidth * .5f - state.viewportX) / scale,
                        (boardHeight * .5f - state.viewportY) / scale, state.viewportScale, state.viewportX, state.viewportY)
                } else if (!sketchOpen) {
                    boardAnchor?.let(viewModel::restoreSketchView)
                    boardAnchor = null
                }
            }
            CanvasInkEditor(viewModel, state, lockedIds)

            if (groupDialog) AlertDialog(
                onDismissRequest = { groupDialog = false },
                title = { Text(uiText("Create group")) },
                text = { HaloTextField(groupTitle, { groupTitle = it.take(80) },
                    label = { Text(uiText("Group title")) }, singleLine = true, kind = VoiceFieldKind.SHORT, maxChars = 80) },
                confirmButton = { com.halo.app.ui.components.HaloActionButton(onClick = { viewModel.addGroup(groupTitle); groupDialog = false; groupTitle = "" },
                    enabled = groupTitle.isNotBlank()) { Text(uiText("Create group")) } },
                dismissButton = { TextButton(onClick = { groupDialog = false }) { Text(uiText("Cancel")) } },
            )
            if (tagDialog) AlertDialog(
                onDismissRequest = { tagDialog = false },
                title = { Text(uiText("Tag selected")) },
                text = { HaloTextField(tagTitle, { tagTitle = it.take(50) },
                    label = { Text(uiText("Tag name")) }, singleLine = true, kind = VoiceFieldKind.SHORT, maxChars = 50) },
                confirmButton = { com.halo.app.ui.components.HaloActionButton(onClick = { viewModel.tagSelected(tagTitle); tagDialog = false; tagTitle = "" },
                    enabled = tagTitle.trim().trimStart('#').isNotBlank()) { Text(uiText("Add tag")) } },
                dismissButton = { TextButton(onClick = { tagDialog = false }) { Text(uiText("Cancel")) } },
            )
            CanvasPhotoDesk(viewModel, state)
            if (stitchPickerIds.isNotEmpty()) {
                CanvasStitchSourcePicker(
                    viewModel = viewModel,
                    nodeIds = stitchPickerIds,
                    onChoose = { chosen -> stitchSources = chosen; stitchPickerIds = emptySet() },
                    onDismiss = { stitchPickerIds = emptySet() },
                )
            }
            if (stitchSources.isNotEmpty()) {
                CanvasImageStitchDialog(
                    sources = stitchSources,
                    busy = state.imageToolBusy,
                    onSave = { recipe, ordered ->
                        viewModel.saveCombinedImages(ordered, recipe) { stitchSources = emptyList() }
                    },
                    onDismiss = { if (!state.imageToolBusy) stitchSources = emptyList() },
                )
            }
            state.textDraft?.let { draft ->
                AlertDialog(
                    onDismissRequest = viewModel::discardRecognizedDraft,
                    title = { Text(uiText(if (draft.sourceKind == "Transcript") "Review transcript" else "Review recognized text")) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(uiText("Edit before adding this searchable text card."),
                                style = MaterialTheme.typography.bodySmall)
                            HaloTextField(draft.text, viewModel::editRecognizedDraft,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 340.dp), kind = VoiceFieldKind.TEXT)

                        }
                    },
                    confirmButton = {
                        com.halo.app.ui.components.HaloActionButton(onClick = viewModel::saveRecognizedDraft, enabled = draft.text.isNotBlank()) {
                            Text(uiText("Add text card"))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = viewModel::discardRecognizedDraft) { Text(uiText("Discard")) }
                    },
                )
            }
            if (showImageStudio) viewModel.imageStudio?.let { studio ->
                com.halo.app.ui.workspace.WorkspaceImageDialog(studio) { showImageStudio = false }
            }
            if (showAi) {
                if (state.aiDraft != null) {
                    LaunchedEffect(viewModel) {
                        showAi = false
                        draftReviewOpen = true
                    }
                } else CanvasDraftPrompt(viewModel, state) { showAi = false }
            }
            state.aiDraft?.let { draft ->
                if (draftReviewOpen) key(state.aiDraftRevision) {
                    CanvasAiDraftReview(
                        draft = draft,
                        busy = !boardEditingEnabled,
                        showDrawOnMoment = showDraftDrawOn,
                        onEdit = viewModel::editAi,
                        onKeep = viewModel::applyAi,
                        onDiscard = viewModel::discardAiDraft,
                        onRegenerate = viewModel::regenerateAi,
                        onSeparate = viewModel::keepAiCopy,
                        onClose = { draftReviewOpen = false },
                        onStop = if (state.aiBusy) viewModel::discardAi else null,
                        credit = viewModel.draftCredit,
                        saving = state.aiKeeping,
                        issue = state.aiIssue,
                        stale = !state.acceptsDraft(draft),
                        source = viewModel.draftInputText(),
                        canRegenerate = remember(state.nodes, state.edges, state.aiDraftRevision) { viewModel.canRegenerate(state) },
                    )
                }
            }

            revisingLine?.let { target ->
                CanvasLineReview(state, target.from, target.to, lockedIds, viewModel, target) { revisingLine = null }
            }
            if (pairReview && state.selectedNodeIds.size == 2) {
                val pair = state.nodes.filter { it.id in state.selectedNodeIds }
                if (pair.size == 2) CanvasLineReview(state, pair[0], pair[1], lockedIds, viewModel) { pairReview = false }
            }
            if (rename) AlertDialog(onDismissRequest = { rename = false }, title = { Text(uiText("Rename canvas")) },
                text = { HaloTextField(title, { title = it.take(160) }, singleLine = true, label = { Text(uiText("Title")) }, kind = VoiceFieldKind.SHORT, maxChars = 160) },
                confirmButton = { TextButton(enabled = title.isNotBlank(), onClick = { viewModel.rename(title); rename = false }) { Text(uiText("Save")) } },
                dismissButton = { TextButton(onClick = { rename = false }) { Text(uiText("Cancel")) } })
            removing?.let { cards ->
                val ids = cards.mapTo(hashSetOf()) { it.id }
                val valid = state.canEditBoard() && state.selectedNodeIds == ids && state.nodes.filter { it.id in ids } == cards &&
                    ids.none { it in lockedIds }
                AlertDialog(onDismissRequest = { removing = null }, title = { Text(uiText("Remove selected cards?")) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.editor_selected_count, cards.size))
                            Text(if (valid) uiText("Its connections will also be removed. Linked source items stay in Workspace.")
                                else stringResource(R.string.editor_changed))
                        }
                    },
                    confirmButton = { TextButton(enabled = valid, onClick = {
                        viewModel.manualSelectionActionOn("Clear", ids, cards)
                        removing = null
                    }) { Text(uiText("Delete")) } },
                    dismissButton = { TextButton(onClick = { removing = null }) { Text(uiText("Cancel")) } })
            }
            if (picker) AlertDialog(onDismissRequest = { picker = false }, title = { Text(uiText("Link a workspace item")) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HaloTextField(query, { query = it }, label = { Text(uiText("Search items")) }, singleLine = true, kind = VoiceFieldKind.SEARCH)
                        val matches = remember(state.references, query) { state.references.filter { it.title.contains(query, true) } }
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            if (matches.isEmpty()) item { Text(uiText("No matching items. Create a note or import a file in Workspace first.")) }
                            items(matches, key = { it.id.value }) { item ->
                                TextButton(onClick = { viewModel.addReference(item.id.value); picker = false; query = "" }) {
                                    Column(Modifier.fillMaxWidth()) { Text(item.title.ifBlank { uiText("Untitled") }); Text(uiText(when (item.type) { com.halo.app.data.notebook.WorkspaceObjectType.CONVERSATION -> "Saved chat"; else -> item.type.name.lowercase().replaceFirstChar { it.uppercase() } }), style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                    }
                }, confirmButton = { TextButton(onClick = { picker = false }) { Text(uiText("Done")) } })
            if (chooseConnectionLabel && connectionFrom != null && connectionTo != null) {
                val from = state.nodes.firstOrNull { it.id == connectionFrom }
                val to = state.nodes.firstOrNull { it.id == connectionTo }
                if (from != null && to != null) CanvasLineReview(state, from, to, lockedIds, viewModel) { endConnect() }
            }
        },
        menus = {
            if (menu) {
                com.halo.app.ui.zone6.Zone6ButtonSheet(stringResource(com.halo.app.R.string.z6_sheet_more), { menu = false }) {
                    Column(Modifier.fillMaxWidth().widthIn(max = 640.dp)
                            .verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(uiText("More tools"), style = MaterialTheme.typography.titleLarge,
                            modifier = Modifier.padding(bottom = 8.dp))
                        Text(stringResource(com.halo.app.R.string.zone5_group_edit), style = MaterialTheme.typography.titleSmall)
                        CanvasSheetAction("Organize whole board", com.halo.app.R.drawable.ic_halo_action_organize,
                            enabled = boardEditingEnabled && state.nodes.isNotEmpty()) {
                            menu = false; viewModel.organize(wholeBoard = true)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(vertical = 4.dp))
                        Text(stringResource(com.halo.app.R.string.zone5_group_view), style = MaterialTheme.typography.titleSmall)
                        if (canCustomize) TextButton(onClick = { menu = false; customize() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.alive_canvas_look))
                        }
                        CanvasSheetAction(stringResource(R.string.canvas_find_title), com.halo.app.R.drawable.ic_halo_action_search,
                            enabled = !connecting && !state.loading && !state.missing) {
                            menu = false; searchOpen = true
                        }
                        CanvasSheetAction("Fit all cards", com.halo.app.R.drawable.ic_halo_canvas_fit,
                            enabled = state.nodes.isNotEmpty() && !state.loading && !state.missing) {
                            menu = false; viewModel.fitToContent()
                        }
                        HorizontalDivider()
                        Text(stringResource(com.halo.app.R.string.zone5_group_file), style = MaterialTheme.typography.titleSmall)
                        CanvasSheetAction("Export to note", com.halo.app.R.drawable.ic_halo_action_export,
                            enabled = boardEditingEnabled && state.nodes.isNotEmpty()) {
                            menu = false; viewModel.exportToNote()
                        }
                        CanvasSheetAction("Rename", com.halo.app.R.drawable.ic_halo_action_rename,
                            enabled = boardEditingEnabled) {
                            menu = false; title = state.title; rename = true
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(vertical = 4.dp))
                        Text(stringResource(com.halo.app.R.string.zone5_group_more), style = MaterialTheme.typography.titleSmall)
                        CanvasSheetAction("Study this canvas", com.halo.app.R.drawable.ic_halo_tool_study,
                            enabled = boardEditingEnabled && state.nodes.isNotEmpty()) {
                            menu = false; viewModel.exportToNote(startStudy = true)
                        }
                        CanvasSheetAction("Think with halo", com.halo.app.R.drawable.ic_halo_cognition_think,
                            enabled = boardEditingEnabled) { menu = false; showAi = true }
                        CanvasSheetAction("Ask halo to organize", com.halo.app.R.drawable.halo_ic_ai_organize,
                            enabled = boardEditingEnabled && state.nodes.isNotEmpty()) {
                            menu = false; viewModel.organize(wholeBoard = state.selectedNodeIds.isEmpty(), ai = true)
                        }
                        CanvasSheetAction("Create an image", com.halo.app.R.drawable.halo_ic_create_image,
                            enabled = boardEditingEnabled && viewModel.imageStudio != null) {
                            menu = false; viewModel.imageStudio?.prepare(); showImageStudio = true
                        }
                        state.images[selected?.refObjectId]?.let { image ->
                            CanvasSheetAction("Edit image with AI", com.halo.app.R.drawable.halo_ic_image,
                                enabled = boardEditingEnabled && viewModel.imageStudio != null) {
                                menu = false; viewModel.imageStudio?.prepare(image); showImageStudio = true
                            }
                        }
                        CanvasSheetAction("Reset view", com.halo.app.R.drawable.halo_ic_fit_all) {
                            menu = false; viewModel.resetViewport()
                        }
                        CanvasSheetAction("More tools", com.halo.app.R.drawable.halo_ic_more) {
                            menu = false; toolsExpanded = !toolsExpanded
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                }
            }

            if (toolsExpanded) ModalBottomSheet(onDismissRequest = { toolsExpanded = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp)) {

                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText("More tools"), modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium)
                    TextButton(onClick = { toolsExpanded = false }) { Text(uiText("Done")) }
                }
                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box {
                        HaloFocusAction(uiText("Card actions"), HaloGlyph.ACTION, enabled = selected != null && boardEditingEnabled,
                            onClick = { cardMenu = true }, active = selected != null,
                            style = if (selected != null) com.halo.app.ui.components.HaloActionStyle.PRIMARY else com.halo.app.ui.components.HaloActionStyle.SECONDARY)
                        DropdownMenu(cardMenu, { cardMenu = false }) {
                    if (selected != null) {
                        if (selected.type == CanvasNodeType.SKETCH) {
                            TextButton(onClick = { startSketch(selected) }) { Text(uiText("Edit sketch")) }
                            TextButton(onClick = {
                                if (!recognizing) {
                                    recognizing = true
                                    val snapshot = selected.text
                                    val id = selected.id
                                    scope.launch {
                                        try {
                                            val found = CanvasSketchOcr.recognize(snapshot)
                                            viewModel.recognizedDraft(id, "Handwriting OCR", found, snapshot)
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                        catch (_: Exception) {
                                            viewModel.recognizedDraft(id, "Handwriting OCR", "")
                                        } finally { recognizing = false }
                                    }
                                }
                            }, enabled = !recognizing) { Text(uiText("Recognize handwriting")) }
                        }
                        val selectedFile = selected.refObjectId?.let { state.files[it] }
                        selected.refObjectId?.let { id -> com.halo.app.ui.workspace.WorkspaceContinueButton(id, selectedFile?.version,
                            enabled = !state.importing && !state.imageToolBusy) }
                        if (selectedFile?.isCanvasPhoto() == true) {
                            if (onOpenStudio == null) TextButton(onClick = {
                                cardMenu = false
                                viewModel.photoEdit.value = CanvasFileEdit(selected.id, selectedFile)
                            }) { Text(uiText("Image tools")) }
                            TextButton(onClick = {
                                cardMenu = false
                                viewModel.saveImagePalette(selected.id, selectedFile.version)
                            }, enabled = !state.importing && !state.imageToolBusy) { Text(uiText("Extract color palette")) }
                        }
                        if (selectedFile?.isCanvasVisualSource() != true && onOpenStudio != null) {
                            selected.refObjectId?.let { state.images[it] }?.takeIf { it.type == "IMAGE" }?.let { attachment ->
                                TextButton(onClick = { cardMenu = false; onOpenStudio(attachment.noteId, attachment.id) }) {
                                    Text(stringResource(com.halo.app.R.string.studio_open_in))
                                }
                            }
                        }
                        if (selectedFile?.mimeType == "application/pdf") {
                            TextButton(onClick = { cardMenu = false; viewModel.pdfEdit.value = CanvasFileEdit(selected.id, selectedFile) },
                                enabled = !state.imageToolBusy) { Text(uiText("Extract PDF pages")) }
                        }
                        if (selectedFile?.isCanvasVisualSource() == true) {
                            val cardPage = remember(selected.text, selectedFile.mimeType) {
                                if (selectedFile.mimeType == "application/pdf") CanvasFileMarkupCodec.decode(selected.text).displayPage else 1
                            }
                            val ocrLabel = stringResource(R.string.desk_ocr_label, cardPage)
                            TextButton(onClick = { annotate(selected, selectedFile.version) }) { Text(uiText("Annotate")) }
                            TextButton(onClick = {
                                val id = selected.id
                                val original = selected.text
                                recognizing = true
                                scope.launch {
                                    try {
                                        val text = CanvasSketchOcr.recognizeSource(context, selectedFile, cardPage)
                                        viewModel.recognizedDraft(id, ocrLabel, text, original, selectedFile.version)
                                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                    catch (_: Exception) { viewModel.recognizedDraft(id, ocrLabel, "") }
                                    finally { recognizing = false }
                                }
                            }, enabled = !recognizing) { Text(stringResource(R.string.desk_ocr_page, cardPage)) }
                            Text(uiText("Local OCR reads Latin script, including Latvian. Cyrillic and handwriting may be unreadable. Review against the source."), Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                        if (selectedFile?.mimeType?.startsWith("audio/") == true) {
                            Text(uiText("Local speech: %1\$s · %2\$s · %3\$s", uiText(memoReadiness.modelName), if (memoReadiness.language == "auto") uiText("Automatic") else memoReadiness.language, uiText(memoReadiness.phase)), Modifier.padding(12.dp))
                            Text(uiText("Use an M4A or WAV recording up to two minutes and 12 MB. If recognition is unavailable, write a transcript."), Modifier.padding(12.dp))
                            TextButton(onClick = { viewModel.transcribeFile(selected.id) },
                                enabled = !state.transcribing && memoReadiness.phase in setOf("Ready", "Installed")) { Text(uiText("Transcribe locally")) }
                            TextButton(onClick = { viewModel.writeTranscript(selected.id) }) { Text(uiText("Write transcript")) }
                        }
                        TextButton(onClick = { tagDialog = true }) { Text(uiText("Tag selected")) }
                        TextButton(onClick = { viewModel.duplicateSelected() }) { Text(uiText("Duplicate")) }
                        TextButton(onClick = { toolsExpanded = false; cardMenu = false; startConnect(selected.id) }, enabled = state.nodes.size > 1) { Text(uiText("Connect")) }
                        TextButton(onClick = {
                            cardMenu = false
                            toolsExpanded = false
                            layoutRequest = CanvasLayoutRequest(state.selectedNodeIds)
                        }, enabled = state.selectedNodeIds.size >= 2) { Text(uiText("Arrange selected")) }
                        TextButton(onClick = {
                            cardMenu = false
                            toolsExpanded = false
                            openLayerOrder()
                        }, enabled = boardEditingEnabled) { Text(stringResource(R.string.editor_layer_order)) }
                        TextButton(onClick = { viewModel.manualSelectionAction("Ungroup") }, enabled = selected.type == CanvasNodeType.GROUP) { Text(uiText("Ungroup")) }
                        TextButton(onClick = { removing = state.nodes.filter { it.id in state.selectedNodeIds }; cardMenu = false; toolsExpanded = false }) { Text(uiText("Remove selected cards")) }
                    }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = viewModel::toggleSelectionMode, enabled = boardEditingEnabled) { Text(uiText(if (state.selectionMode) "Done selecting" else "Select cards")) }
                    if (state.selectedNodeIds.size in 1..6) {
                        val selection = state.nodes.filter { it.id in state.selectedNodeIds }
                        val mayContainImages = selection.any { node ->
                            node.refObjectId?.let { ref ->
                                state.files[ref]?.isCanvasPhoto() == true ||
                                    state.images[ref]?.type == "IMAGE" ||
                                    state.references.any { it.id.value == ref &&
                                        it.type == com.halo.app.data.notebook.WorkspaceObjectType.NOTE }
                            } == true
                        }
                        if (mayContainImages) {
                            TextButton(onClick = { stitchPickerIds = state.selectedNodeIds.toSet() },
                                enabled = !state.imageToolBusy && !state.importing && !state.loading && !state.missing) {
                                Text(uiText("Combine images"))
                            }
                        }
                    }
                    if (state.selectedNodeIds.isNotEmpty()) TextButton(onClick = { viewModel.organize() }, enabled = boardEditingEnabled) { Text(uiText("Organize selected")) }
                    TextButton(onClick = { viewModel.undo() }, enabled = boardEditingEnabled && state.undoAvailable) { Text(uiText("Undo")) }
                    TextButton(onClick = { viewModel.redo() }, enabled = boardEditingEnabled && state.redoAvailable) { Text(uiText("Redo")) }
                    state.drawingDraft?.let { draft -> TextButton(onClick = { inkSession.review = draft }) {
                        Text(uiText("Resume drawing"))
                    } }
                }
                Text(uiText(if (state.selectedNodeIds.isEmpty()) "Tap a card to select. Hold and drag to move. Pinch to zoom; drag the background to pan." else "Selected cards: %1\$d", state.selectedNodeIds.size),
                    Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                com.halo.app.ui.components.HaloReadAloud(
                    state.nodes.sortedWith(compareBy({ it.y }, { it.x })).map { it.readableText() }.filter { it.isNotBlank() }
                        .plus(state.edges.mapNotNull { it.label?.takeIf(String::isNotBlank) }).joinToString("\n\n"),
                    label = "Read this canvas")
                // The selected card is the explicit voice-edit target. Never dictate into
                // an arbitrary card when multiple cards are selected or one is linked.
                val voiceCard = state.nodes.firstOrNull { node ->
                    node.id == state.selectedNodeId && node.canEditListText()
                }
                if (voiceCard != null && state.selectedNodeIds.size <= 1 && !state.selectionMode) {
                    Column(Modifier.fillMaxWidth().padding(horizontal=16.dp)) {
                        androidx.compose.runtime.key(voiceCard.id) {
                            HaloVoiceTextActions(
                                text=voiceCard.text,
                                onText={ viewModel.updateNodeText(voiceCard.id,
                                    it.take(if(voiceCard.type==CanvasNodeType.GROUP) 80 else if(voiceCard.type==CanvasNodeType.TAG) 50 else 12000)) },
                                enabled=boardEditingEnabled,
                                readText=voiceCard.text,
                                maxChars=if(voiceCard.type==CanvasNodeType.GROUP) 80 else if(voiceCard.type==CanvasNodeType.TAG) 50 else 12000,
                                appendDictation=voiceCard.type!=CanvasNodeType.GROUP && voiceCard.type!=CanvasNodeType.TAG,
                                compactSpeechSetup = true,
                            )
                        }
                    }
                }
                }
            }
        },
        heading = {
            if (!shellOwnsOrb) EditorWorkspaceHeader(state.title, menu,
                onToggle = { menu = true }, onBack = leaveBoard,
                onHalo = if (com.halo.app.ui.presence.LocalShellHaloOrb.current) null else ({ showAi = true }),
                haloEnabled = boardEditingEnabled)
            if (!state.loading && !state.missing) CanvasBoardModeSwitch(showAsList,
                onFind = if (!kidsMode && !connecting && state.nodes.isNotEmpty()) ({ searchOpen = true }) else null,
                onFit = if (!kidsMode && !showAsList && shellOwnsOrb && !connecting && state.nodes.isNotEmpty()) viewModel::fitToContent else null,
                onInspect = if (!kidsMode && !connecting && boardEditingEnabled && selected != null) ::inspectSelection else null,
                onPresent = if (!kidsMode && !connecting && state.nodes.any { it.type == CanvasNodeType.FRAME }) ({ presenting = true }) else null,
                onNavigation = if (!kidsMode && !connecting && !showAsList && state.nodes.isNotEmpty()) ({ navigationControls = true }) else null,
                onRedo = if (!kidsMode && !connecting && boardEditingEnabled && state.redoAvailable) ({ viewModel.redo() }) else null,
                onUndo = if (!kidsMode && !connecting && boardEditingEnabled && state.undoAvailable) ({ viewModel.undo() }) else null,
            ) { requestedList = it }
        },
        instruments = {
            if (!state.loading && !state.missing) {
                val canAct = boardEditingEnabled && !connecting
                fun addSticky() {
                    requestedList = false
                    handMode = false
                    if (state.selectionMode) viewModel.toggleSelectionMode()
                    viewModel.addTextNode(sticky = true) { id -> autoFocusNewText = id }
                }
                val vectorSources = remember(state.nodes, state.selectedNodeIds, lockedIds) {
                    val cards = state.nodes.filter { it.id in state.selectedNodeIds }
                    if (cards.any { it.id in lockedIds }) emptyMap()
                    else CanvasVectorKind.entries.associateWith { CanvasVectorSource.derive(it, cards) }
                }
                fun pathAction(kind: CanvasVectorKind, reason: Int): HaloInstrumentAction {
                    val request = vectorSources[kind]
                    return HaloInstrumentAction({ handMode = false; pathRequest = request },
                        canAct && !kidsMode && request != null, unavailableReason = reason.takeIf { request == null })
                }
                val instrumentActions = mapOf(
                    "canvas.shape_builder" to pathAction(CanvasVectorKind.COMBINE, R.string.editor_vector_need_pair),
                    "canvas.text_on_path" to pathAction(CanvasVectorKind.LETTERING, R.string.editor_vector_need_line),
                    "canvas.brush_on_path" to pathAction(CanvasVectorKind.STROKE, R.string.editor_vector_need_line),
                    "canvas.make_vector" to pathAction(CanvasVectorKind.TRACE, R.string.editor_vector_need_sketch),
                    "canvas.dimension" to pathAction(CanvasVectorKind.DIMENSION, R.string.editor_vector_need_one),
                    "canvas.select" to HaloInstrumentAction({ if (!handMode || !state.selectionMode) viewModel.toggleSelectionMode(); handMode = false }, canAct, selected = state.selectionMode && !handMode),
                    "canvas.hand_pan" to HaloInstrumentAction({
                        requestedList = false
                        handMode = !handMode
                    }, !connecting, selected = handMode && !showAsList),
                    "canvas.sticky_note" to HaloInstrumentAction({ addSticky() }, canAct, working = state.addingNode),
                    "canvas.shape" to HaloInstrumentAction({ requestedList = false; handMode = false; shapeTarget = null; shapeOpen = true }, canAct),
                    "canvas.text" to HaloInstrumentAction({ viewModel.openTextCard() }, canAct, working = cardDraft?.saving == true),
                    "canvas.connector" to HaloInstrumentAction({ handMode = false; startConnect() }, canAct && state.nodes.size > 1, selected = connecting,
                        unavailableReason = R.string.editor_canvas_need_board_pair.takeIf { state.nodes.size < 2 }),
                    "canvas.pen_highlighter" to HaloInstrumentAction({ startSketch() }, canAct),
                    "canvas.picture_file" to HaloInstrumentAction({ filePicker.launch(arrayOf("*/*")) }, canAct, working = state.importing),
                    "canvas.frame" to HaloInstrumentAction({ frameOpen = true }, canAct),
                    "canvas.group_lock" to HaloInstrumentAction({
                        groupSelection = state.selectedNodeIds.ifEmpty { setOfNotNull(state.selectedNodeId) }
                    }, canAct && state.selectedNodeId != null, selected = state.selectedNodeId?.let { it in lockedIds } == true,
                        unavailableReason = R.string.editor_canvas_need_card.takeIf { state.selectedNodeId == null }),
                    "canvas.comments" to HaloInstrumentAction({ reviewIndex = true }, !connecting,
                        selected = reviewIndex || pinPlacing || reviewPinId != null),
                    "canvas.align_distribute" to HaloInstrumentAction({ layoutRequest = CanvasLayoutRequest(state.selectedNodeIds, true) },
                        canAct && (state.selectedNodeIds.size >= 2 || selected?.type == CanvasNodeType.FRAME && selected.refObjectId == null),
                        unavailableReason = R.string.editor_canvas_need_align.takeIf { canAct }),
                    "canvas.properties_panel" to HaloInstrumentAction(::inspectSelection, canAct && selected != null, selected = inspected != null || dockActive && pinInspector,
                        unavailableReason = R.string.editor_canvas_need_card.takeIf { selected == null }),
                    "canvas.constraints" to HaloInstrumentAction({ geometry = selected }, canAct &&
                        selected != null && selected.type.isCanvasContainer() && selected.refObjectId == null &&
                        state.selectedNodeIds.size == 1 && selected.id !in lockedIds,
                        unavailableReason = R.string.editor_canvas_need_resize.takeIf { canAct }),
                    "canvas.typed_input" to HaloInstrumentAction({ geometry = selected }, canAct &&
                        selected != null && state.selectedNodeIds.size == 1 && selected.id !in lockedIds,
                        unavailableReason = R.string.editor_vector_need_one.takeIf { canAct }),
                    "canvas.stacks" to HaloInstrumentAction({ layoutRequest = CanvasLayoutRequest(state.selectedNodeIds, stack = true) },
                        canAct && state.selectedNodeIds.size >= 2, unavailableReason = R.string.editor_canvas_need_pair.takeIf { canAct }),
                    "canvas.print_sets" to HaloInstrumentAction({ printDesk.open = true }, canAct && !kidsMode &&
                        state.saveState == CanvasSaveState.SAVED && canvasPrintFrames(state).isNotEmpty(), selected = printOpen,
                        unavailableReason = if (canvasPrintFrames(state).isEmpty()) R.string.editor_print_need else R.string.editor_saving),
                    "canvas.copy_page" to HaloInstrumentAction({ selected?.let { pageCopy = PageEdit(it, true) } },
                        canAct && !kidsMode && selected != null && selected.type == CanvasNodeType.FRAME &&
                            selected.refObjectId == null && selected.id !in lockedIds && state.selectedNodeIds.size == 1 &&
                            state.saveState == CanvasSaveState.SAVED,
                        unavailableReason = R.string.desk_choose_page, selected = pageCopy != null),
                    "canvas.artboards" to HaloInstrumentAction({ artboards = true }, !connecting, selected = artboards),
                    "canvas.minimap" to HaloInstrumentAction({ minimapOpen = true }, state.nodes.isNotEmpty() && !connecting,
                        unavailableReason = R.string.editor_canvas_need_object.takeIf { state.nodes.isEmpty() }),
                    "canvas.layers_panel" to HaloInstrumentAction({ pinInspector = false; showLayers = !showLayers }, !connecting && !kidsMode,
                        selected = showLayers),
                    "canvas.present" to HaloInstrumentAction({ presenting = true }, !connecting && state.nodes.any { it.type == CanvasNodeType.FRAME }, selected = presenting,
                        unavailableReason = R.string.editor_canvas_need_frame.takeUnless { connecting }),
                )
                val verbs = com.halo.app.ui.canvas.v13.CanvasPlain.bar(depth, kidsMode)
                if (kidsMode) FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    verbs.forEach { verb ->
                        val (label, instrument) = when (verb) {
                            com.halo.app.ui.canvas.v13.CanvasVerb.WRITE -> R.string.mk13_canvas_write to "canvas.text"
                            com.halo.app.ui.canvas.v13.CanvasVerb.DRAW -> R.string.mk13_canvas_draw to "canvas.pen_highlighter"
                            com.halo.app.ui.canvas.v13.CanvasVerb.PICTURE -> R.string.mk13_canvas_picture to "canvas.picture_file"
                            com.halo.app.ui.canvas.v13.CanvasVerb.SHAPE -> R.string.mk13_canvas_shape to "canvas.shape"
                            com.halo.app.ui.canvas.v13.CanvasVerb.CONNECT -> R.string.mk13_canvas_connect to "canvas.connector"
                        }
                        val action = instrumentActions.getValue(instrument)
                        TextButton(action.run, enabled = action.enabled && !action.working, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(label))
                        }
                    }
                }
                if (!kidsMode) {
                    val textCards = state.nodes.filter {
                        (if (state.selectionMode) it.id in state.selectedNodeIds else it.id == state.selectedNodeId) &&
                            it.type in setOf(CanvasNodeType.TEXT, CanvasNodeType.STICKY) && it.text.isNotBlank()
                    }
                    HaloInstrumentBar("canvas", instrumentActions, primary = "canvas.pen_highlighter",
                        selectionOnly = true, textSource = if (!connecting && textCards.isNotEmpty())
                            ({ textCards.joinToString("\n\n") { it.text } }) else null)
                    if (state.selectionMode && !handMode && !connecting) CanvasSelectionBar(
                        count = state.selectedNodeIds.size, total = state.nodes.size, enabled = canAct,
                        onSelectAll = viewModel::selectAll, onClear = { viewModel.selectNode(null) },
                        onArrange = { arrangeTarget = state.selectedNodeIds to state },
                        onInspect = ::inspectSelection, onFit = if (!showAsList) viewModel::fitSelection else null,
                        onDone = viewModel::toggleSelectionMode,
                    )
                }
            }
        },
        notices = {
            if (!shellOwnsOrb && !showAsList) Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(com.halo.app.R.string.canvas_count_zoom_summary,
                        pluralStringResource(com.halo.app.R.plurals.canvas_card_count, state.nodes.size, state.nodes.size),
                        pluralStringResource(com.halo.app.R.plurals.canvas_connection_count, state.edges.size, state.edges.size),
                        (state.viewportScale * 100).roundToInt()),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state.nodes.isNotEmpty()) {
                    TextButton(
                        onClick = viewModel::fitToContent,
                        enabled = !state.loading && !state.missing,
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(uiText("Fit all cards")) }
                }
            }
            if (state.transcribing) Row(Modifier.padding(horizontal = 16.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Text(uiText("Transcribing locally…"), Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = viewModel::cancelTranscription) { Text(uiText("Cancel")) }
            }
            if (recognizing) Row(Modifier.padding(horizontal = 16.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Text(uiText("Recognizing handwriting…"), Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (state.imageToolBusy) Row(Modifier.padding(horizontal = 16.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Text(uiText("Processing image locally…"), Modifier.padding(start = 12.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
            if (state.importing) Row(Modifier.padding(horizontal = 16.dp)) {
                CircularProgressIndicator(Modifier.size(20.dp))
                Text(uiText("Importing into Workspace…"), Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodySmall)
            }
            if (!shellOwnsOrb && state.selectionMode && state.selectedNodeIds.size == 2 && boardEditingEnabled)
                TextButton(onClick = { pairReview = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(uiText("Connect selected cards"))
                }
            if (state.aiBusy) Row(Modifier.padding(horizontal = 16.dp)) { Text(uiText("halo is thinking..."), Modifier.weight(1f)); TextButton(onClick = viewModel::discardAi) { Text(uiText("Cancel")) } }
            val selectedSignature = state.selectedNodeIds.sorted().joinToString("|")
            if (state.selectionMode && state.selectedNodeIds.size == 4 &&
                state.organization == null && boardEditingEnabled &&
                selectedSignature != dismissedGroupSuggestion) {
                Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = com.halo.app.ui.design.HaloShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                    FlowRow(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(uiText("Group these four cards?"),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.align(Alignment.CenterVertically))
                        TextButton(onClick = { viewModel.organize(wholeBoard = false, ai = false) },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(uiText("Review group"))
                        }
                        TextButton(onClick = { dismissedGroupSuggestion = selectedSignature },
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(uiText("Not now"))
                        }
                    }
                }
            }
            if (state.hasTextConflict) CanvasCardConflictReview(viewModel, state)
            else if (state.hasMoveConflict) CanvasMoveConflictReview(viewModel, state)
            if (state.aiDraft == null) state.aiIssue?.let { issue ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(issue), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
                    IconButton(onClick = viewModel::clearAiIssue) { HaloIcon(R.drawable.halo_ic_close, uiText("Dismiss")) }
                }
            }
            state.notice?.let { notice ->
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText(notice), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = viewModel::clearNotice) { Text(uiText("Dismiss")) }
                }
            }
            if (state.exporting) HaloProgressPresentation(uiText("Saving to Notebook…"), Modifier.padding(horizontal = 16.dp))
            if (connecting) {
                val source = state.nodes.firstOrNull { it.id == connectionFrom }
                val hint = if (source == null) uiText("Choose the first card")
                    else stringResource(com.halo.app.R.string.z6_connect_hint, source.readableText().take(60).ifBlank { uiText("Untitled card") })
                Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth().padding(8.dp).semantics {
                        liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite
                    }) {
                    Text(hint, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                if (showAsList) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = ::endConnect, modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Cancel")) }
                    Button(onClick = {
                        chooseConnectionLabel = true
                    }, enabled = boardEditingEnabled && connectionFrom != null && connectionTo != null,
                        modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Done")) }
                }
            }
            HorizontalDivider()
        },
        content = {
            Box(Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                if (showAsList && !state.loading && !state.missing) {
                    if (state.nodes.isEmpty()) CanvasEmptyStarter(
                        modifier = Modifier.align(Alignment.Center).padding(24.dp),
                        enabled = boardEditingEnabled,
                        onText = { viewModel.openTextCard() },
                        onImport = { insertMenu = true },
                        onHalo = { showAi = true }
                    ) else CanvasBoardList(state, if (connecting) setOfNotNull(connectionFrom, connectionTo) else null,
                        boardEditingEnabled,
                        onSelect = { id ->
                            if (connecting) { if (boardEditingEnabled) chooseConnectionNode(id) }
                            else if (!state.selectionMode && state.nodes.any { it.id == id && it.type == CanvasNodeType.COMMENT }) reviewPinId = id
                            else viewModel.selectNode(id)
                        },
                        onEdit = viewModel::openTextCard,
                        onCardActions = { id ->
                            if (viewModel.uiState.value.canEditBoard() && !kidsMode) {
                                if (id !in state.selectedNodeIds) viewModel.selectNode(id)
                                inspectSelection()
                            }
                        },
                        onOpenSource = { viewModel.openReference(it) },
                        onReviewPoster = if (kidsMode) null else { node -> designFrame = node; frameDialog = true },
                        onShowOnBoard = { id ->
                            requestedList = false
                            minimapJump = id
                        },
                        onFollowLink = { id ->
                            viewModel.selectNode(id)
                            listJump = id
                        },
                        appearance = appearance,
                        jumpTo = listJump,
                        onJumpHandled = { listJump = null },
                        modifier = Modifier.fillMaxSize()
                    )
                } else Box(Modifier.matchParentSize().haloGestureAnchor(HaloGesture.CANVAS_LINK)
                    .focusRequester(boardFocus).onFocusChanged { surfaceFocused = it.isFocused }
                    .onPreviewKeyEvent { allowKeys && surfaceFocused &&
                        viewModel.boardKey(it.nativeKeyEvent, { searchOpen = true }, ::inspectSelection) }
                    .focusable(enabled = allowKeys).onSizeChanged {
                    boardWidth = it.width; boardHeight = it.height
                    viewModel.measureViewport(it.width.toFloat(), it.height.toFloat(), density.density, dockActive)
                }.pointerInput(viewModel, connecting, density, state.selectionMode, handMode) {
                    if (connecting) {
                        var origin: String? = null
                        fun cardAt(position: Offset): String? {
                            val board = viewModel.uiState.value
                            if (!board.canEditBoard()) return null
                            val scale = board.viewportScale
                            val point = with(density) { Offset(((position.x - board.viewportX) / scale).toDp().value,
                                ((position.y - board.viewportY) / scale).toDp().value) }
                            return board.nodes.filter { card ->
                                val x = cardMotion[card.id]?.x?.value ?: card.x
                                val y = cardMotion[card.id]?.y?.value ?: card.y
                                point.x in x..(x + card.width) && point.y in y..(y + card.height)
                            }.maxWithOrNull(canvasPaintOrder(null))?.id
                        }
                        detectDragGestures(
                            onDragStart = { position ->
                                origin = cardAt(position)?.takeIf { connectionFrom == null || connectionFrom == it }
                                origin?.let { source ->
                                    connectionFrom = source
                                    connectionTo = null
                                    connectionPointer = position
                                    currentGuidance?.gestureUsed(HaloGesture.CANVAS_LINK)
                                }
                            },
                            onDragEnd = {
                                val source = origin
                                val target = connectionPointer?.let(::cardAt)
                                if (source != null && target != source && target != null) chooseConnectionNode(target)
                                connectionPointer = null
                                origin = null
                            },
                            onDragCancel = {
                                connectionPointer = null
                                origin = null
                            },
                        ) { change, _ ->
                            if (origin != null) {
                                change.consume()
                                connectionPointer = change.position
                            }
                        }
                    } else if (state.selectionMode && !handMode) detectDragGestures(
                        onDragStart = { point -> selectionStart = point; selectionEnd = point },
                        onDragEnd = {
                            val from = selectionStart
                            val to = selectionEnd
                            if (from != null && to != null) {
                                val view = viewModel.uiState.value
                                val scale = view.viewportScale * density.density
                                viewModel.selectInBounds((minOf(from.x, to.x) - view.viewportX) / scale,
                                    (minOf(from.y, to.y) - view.viewportY) / scale, (maxOf(from.x, to.x) - view.viewportX) / scale,
                                    (maxOf(from.y, to.y) - view.viewportY) / scale)
                            }
                            selectionStart = null; selectionEnd = null
                        }, onDragCancel = { selectionStart = null; selectionEnd = null },
                    ) { change, _ -> change.consume(); selectionEnd = change.position }
                    else detectTransformGestures { center, pan, zoom, _ ->
                        viewModel.transform(pan.x, pan.y, zoom, center.x, center.y)
                    }
                }) {
                    Canvas(Modifier.fillMaxSize()) {
                        // Keep the grid aligned to card positions and thin it out at low zoom.
                        var spacing = 32.dp.toPx() * state.viewportScale.coerceAtLeast(.1f)
                        while (spacing < 16.dp.toPx()) spacing *= 2
                        val dotRadius = .9.dp.toPx()
                        var x = ((state.viewportX % spacing) + spacing) % spacing
                        while (x < size.width) {
                            var y = ((state.viewportY % spacing) + spacing) % spacing
                            while (y < size.height) {
                                drawCircle(gridColor, dotRadius, Offset(x, y))
                                y += spacing
                            }
                            x += spacing
                        }
                        val nodes = state.nodes.associateBy { it.id }
                        fun anchor(node: CanvasNode): Offset {
                            val position = cardMotion[node.id]
                            return Offset(
                                ((position?.x?.value ?: node.x) + node.width / 2).dp.toPx() * state.viewportScale + state.viewportX,
                                ((position?.y?.value ?: node.y) + node.height / 2).dp.toPx() * state.viewportScale + state.viewportY,
                            )
                        }
                        if (connecting) {
                            val start = connectionFrom?.let(nodes::get)?.let(::anchor)
                            val end = connectionTo?.let(nodes::get)?.let(::anchor) ?: connectionPointer
                            if (start != null && end != null) drawLine(guideTone, start, end, 2.dp.toPx(),
                                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())))
                        }
                        val factor = 1.dp.toPx() * state.viewportScale
                        val wires = CanvasLinkPainter(drawContext.canvas.nativeCanvas, appearance.links,
                            factor.coerceIn(.75.dp.toPx(), 1.35.dp.toPx()), edgeColor.toArgb(), linkPaper, linkInk,
                            state.viewportScale >= .65f, fontScale)
                        fun cardBox(node: CanvasNode): android.graphics.RectF {
                            val c = anchor(node)
                            val w = node.width * factor / 2
                            val h = node.height * factor / 2
                            return android.graphics.RectF(c.x - w, c.y - h, c.x + w, c.y + h)
                        }
                        for (edge in state.edges) {
                            val from = nodes[edge.fromNodeId] ?: continue
                            val to = nodes[edge.toNodeId] ?: continue
                            val first = cardBox(from)
                            val last = cardBox(to)
                            if (minOf(first.left, last.left) > size.width || minOf(first.top, last.top) > size.height ||
                                maxOf(first.right, last.right) < 0 || maxOf(first.bottom, last.bottom) < 0) continue
                            wires.connect(edge, first, last, from.id in state.selectedNodeIds || to.id in state.selectedNodeIds)
                        }
                    }
                    when {
                        state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        state.missing -> HaloEmptyState(uiText("Canvas unavailable"), uiText("Return to Notebook to choose another canvas. Your other items are unchanged."), HaloGlyph.NOTE,
                            modifier = Modifier.align(Alignment.Center))
                        state.nodes.isEmpty() -> CanvasEmptyStarter(
                            modifier = Modifier.align(Alignment.Center).padding(24.dp),
                            enabled = boardEditingEnabled,
                            onText = { viewModel.openTextCard() },
                            onImport = { insertMenu = true },
                            onHalo = { showAi = true }
                        )
                    }
                    val previewCandidates = state.nodes.mapNotNull { node ->
                        when (node.type) {
                            CanvasNodeType.GROUP, CanvasNodeType.FRAME, CanvasNodeType.SHAPE, CanvasNodeType.TAG, CanvasNodeType.SKETCH, CanvasNodeType.INK_SELECTION -> return@mapNotNull null
                            else -> Unit
                        }
                        val ref = node.refObjectId ?: return@mapNotNull null
                        val source = canvasMediaSource(state.images[ref], state.files[ref])
                        if (source.attachment == null && source.file?.isCanvasPreviewAvailable() != true)
                            return@mapNotNull null
                        val motion = cardMotion[node.id]
                        CanvasPreviewCandidate(node.id,
                            with(density) { ((motion?.x?.value ?: node.x).dp * state.viewportScale).toPx() } + state.viewportX,
                            with(density) { ((motion?.y?.value ?: node.y).dp * state.viewportScale).toPx() } + state.viewportY,
                            with(density) { (node.width * state.viewportScale).dp.toPx() },
                            with(density) { (node.height * state.viewportScale).dp.toPx() }, node.zIndex)
                    }
                    val admittedPreviews = admittedCanvasPreviews(previewCandidates, boardWidth.toFloat(),
                        boardHeight.toFloat(), requestedPreviewId ?: state.selectedNodeId)
                    // Only a live text caret floats above peers. Selecting or moving a layer preserves its saved depth.
                    val floating = editingCardId?.takeIf { it == state.selectedNodeId && !connecting && !showLayers &&
                        layerReview == null && !state.selectionMode && !handMode }
                    state.nodes.sortedWith(canvasPaintOrder(floating)).forEach { node ->
                        key(node.id) {
                            val position = cardMotion[node.id]
                            val x = with(density) { ((position?.x?.value ?: node.x).dp * state.viewportScale).toPx() } + state.viewportX
                            val y = with(density) { ((position?.y?.value ?: node.y).dp * state.viewportScale).toPx() } + state.viewportY
                            val width = node.width * state.viewportScale
                            val height = node.height * state.viewportScale
                            val visible = x + with(density) { width.dp.toPx() } >= 0 && y + with(density) { height.dp.toPx() } >= 0 && x <= boardWidth && y <= boardHeight
                            val cardSelected = if (connecting) node.id == connectionFrom || node.id == connectionTo
                                else if (state.selectionMode) node.id in state.selectedNodeIds else node.id == state.selectedNodeId
                            val selectCard: () -> Unit = {
                                if (allowKeys) boardFocus.requestFocus()
                                if (!state.selectionMode && node.type == CanvasNodeType.COMMENT) reviewPinId = node.id
                                else if (connecting) chooseConnectionNode(node.id)
                                else viewModel.selectNode(node.id)
                            }
                            val selectLabel = stringResource(if (state.selectionMode && cardSelected) com.halo.app.R.string.canvas_deselect_card else com.halo.app.R.string.canvas_select_card)
                            if (visible && !state.loading && !state.missing) CanvasCardFrame(
                                width = node.width, height = node.height, scale = state.viewportScale,
                                modifier = Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.pointerInput(node.id, state.viewportScale, boardEditingEnabled, connecting, appearance.snap, handMode, node.id in lockedIds) {
                                        if (boardEditingEnabled && !connecting && !handMode && node.id !in lockedIds) detectDragGesturesAfterLongPress(
                                            onDragStart = { viewModel.beginDrag(node.id) },
                                            onDragEnd = {
                                                if (appearance.snap) viewModel.snapMovedCard(node.id)
                                                viewModel.finishDrag()
                                            },
                                            onDragCancel = viewModel::finishDrag,
                                        ) { change, drag ->
                                            change.consume()
                                            viewModel.moveNode(node.id, with(density) { drag.x.toDp().value }, with(density) { drag.y.toDp().value })
                                        }
                                    },
                            ) {
                            Surface(
                                modifier = Modifier.fillMaxSize().semantics {
                                    this.selected = cardSelected
                                    if (!handMode) onClick(label = selectLabel) { selectCard(); true }
                                },
                                onClick = { if (!handMode) selectCard() },
                                shape = if (node.type == CanvasNodeType.STICKY) RoundedCornerShape(6.dp) else MaterialTheme.shapes.large,
                                shadowElevation = when {
                                    node.type == CanvasNodeType.SHAPE || node.type.isCanvasContainer() -> 0.dp
                                    cardSelected -> 4.dp
                                    else -> 1.dp
                                },
                                color = if (node.type == CanvasNodeType.SHAPE) androidx.compose.ui.graphics.Color.Transparent else canvasCardColor(appearance, node,
                                    node.refObjectId?.let { it in state.images || state.files[it]?.isCanvasVisualSource() == true } == true),
                                border = if (node.type == CanvasNodeType.SHAPE && !cardSelected) null else BorderStroke(
                                    if (cardSelected) 2.dp else 1.dp,
                                    if (cardSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                if (node.type == CanvasNodeType.COMMENT) {
                                    CanvasReviewPinIcon(CanvasReviewPin.decode(node.text), Modifier.fillMaxSize())
                                } else if (node.type == CanvasNodeType.SHAPE) {
                                    CanvasVisualShapeContent(CanvasVisualShape.decode(node.text) ?: CanvasVisualShape(), Modifier.fillMaxSize(), node.width)
                                } else if (node.type.isCanvasContainer() || node.type == CanvasNodeType.TAG) Column(
                                    Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(when {
                                        node.isLinkedPosterFrame -> stringResource(R.string.poster_frame_kind)
                                        node.type == CanvasNodeType.GROUP -> uiText("Group title")
                                        node.type == CanvasNodeType.FRAME -> uiText("Frame")
                                        else -> uiText("Tag card")
                                    },
                                        style = MaterialTheme.typography.labelSmall)
                                    if (node.id in lockedIds) Text(uiText("Position locked"), style = MaterialTheme.typography.labelSmall)
                                    if (node.isLinkedPosterFrame && !kidsMode) {
                                        PosterFrameReviewButton(node, node.text, boardEditingEnabled) { designFrame = it; frameDialog = true }
                                    }
                                    if (state.selectionMode || handMode || node.refObjectId != null) Text(node.text, style = MaterialTheme.typography.titleMedium)
                                    else BasicTextField(node.text, { viewModel.updateNodeText(node.id, it.take(if (node.type.isCanvasContainer()) 80 else 50)) },
                                        readOnly = !boardEditingEnabled,
                                        textStyle = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
                                    if (node.type == CanvasNodeType.GROUP) Text(
                                        uiText("Drag this zone to move enclosed cards."),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                else if (node.type == CanvasNodeType.INK_SELECTION) Column(
                                    Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    val sourceNode = state.edges.firstOrNull { it.toNodeId == node.id && it.label == "selection" }
                                        ?.fromNodeId?.let { sourceId -> state.nodes.firstOrNull { it.id == sourceId } }
                                    val sourceVersion = sourceNode?.refObjectId?.let { id -> state.files[id]?.version ?: state.files[id]?.sha256 }
                                    val selectionCurrent = node.inkSelectionIsCurrent(sourceNode, viewModel.canvasId, sourceVersion)
                                    val selectionCanRender = selectionCurrent && sourceNode?.type in
                                        setOf(CanvasNodeType.SKETCH, CanvasNodeType.FILE, CanvasNodeType.IMAGE)
                                    val selectionContext = node.inkSelectionContext().takeIf { selectionCurrent }
                                    val selectedInkMarkup = if (sourceNode != null && selectionContext != null) when (sourceNode.type) {
                                        CanvasNodeType.SKETCH -> sourceNode.text
                                        CanvasNodeType.FILE, CanvasNodeType.IMAGE -> selectionContext.pageId
                                            ?.removePrefix("page-")?.toIntOrNull()?.let { page ->
                                                CanvasFileMarkupCodec.decode(sourceNode.text).pages[page]
                                            }
                                        else -> null
                                    } else null
                                    Text(uiText("Ink selection"), style = MaterialTheme.typography.labelSmall)
                                    Text(uiText("%1\$d strokes", node.inkSelectionStrokeCount() ?: 0),
                                        style = MaterialTheme.typography.bodyMedium)
                                    if (selectionContext != null && selectedInkMarkup != null) {
                                        Text(uiText(if (sourceNode?.type == CanvasNodeType.SKETCH) "Selected marks preview" else "Selected page marks preview (source page not shown)"),
                                            style = MaterialTheme.typography.labelSmall)
                                        CanvasSketchPreview(selectedInkMarkup, Modifier.fillMaxWidth().height(104.dp), selectionContext)
                                    }
                                    Text(uiText(if (selectionCurrent) "Selection source is unchanged." else "Source changed; select the region again."),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (selectionCurrent) Text(uiText("Working set uses this region reference instead of the whole Canvas; marks stay local and unrecognized."),
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    TextButton(onClick = {
                                        sourceNode?.let { source ->
                                            if (source.type == CanvasNodeType.SKETCH) {
                                                viewModel.selectNode(source.id); startSketch(source)
                                            } else viewModel.openReference(source.id)
                                        }
                                    }, enabled = sourceNode != null) { Text(uiText("Open linked source")) }
                                    TextButton(onClick = { viewModel.addInkSelectionToWorkingSet(node.id) },
                                        enabled = selectionCurrent) { Text(uiText("Add selection to working set")) }
                                    TextButton(onClick = { viewModel.askAboutInkSelection(node.id) },
                                        enabled = selectionCurrent) { Text(uiText("Ask about selection")) }
                                    val studyMaterialTitle = uiText("Selected ink region")
                                    val studyGoal = uiText("Study the selected region")
                                    TextButton(onClick = { viewModel.studyInkSelection(
                                        node.id,
                                        studyMaterialTitle,
                                        studyGoal) },
                                        enabled = selectionCanRender) { Text(uiText("Study this selection")) }
                                }
                                else if (node.type == CanvasNodeType.SKETCH) Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(uiText("Sketch"), style = MaterialTheme.typography.labelSmall)
                                    val remoteSession = remoteSessions.firstOrNull { it.boardId == viewModel.canvasId && it.documentId == node.id }
                                    CanvasSketchPreview(node.text, Modifier.fillMaxWidth().weight(1f),
                                        ephemeralStroke = remoteSession?.let { remotePreviews[it.sessionId] })
                                    TextButton(onClick = { viewModel.selectNode(node.id); startSketch(node) }) {
                                        Text(uiText("Edit sketch"))
                                    }
                                }
                                else if (node.refObjectId == null && (state.selectionMode || handMode)) {
                                    CanvasTextCardDecoration(node, cardSelected, Modifier.fillMaxSize().padding(14.dp)) {
                                        Text(node.text, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                else if (node.refObjectId == null) {
                                    val textFocus = remember(node.id) { FocusRequester() }
                                    LaunchedEffect(autoFocusNewText, state.selectedNodeId, state.addingNode) {
                                        if (autoFocusNewText == node.id && state.selectedNodeId == node.id && !state.addingNode) {
                                            textFocus.requestFocus()
                                            autoFocusNewText = null
                                        }
                                    }
                                    BasicTextField(
                                    value = node.text,
                                    readOnly = !boardEditingEnabled,
                                    onValueChange = { viewModel.updateNodeText(node.id, it) },
                                    modifier = Modifier.fillMaxSize().padding(14.dp).focusRequester(textFocus)
                                        .onFocusChanged {
                                            if (it.isFocused && !state.selectionMode) {
                                                editingCardId = node.id
                                                viewModel.selectNode(node.id)
                                            } else if (editingCardId == node.id) editingCardId = null
                                        },
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                    decorationBox = { inner -> CanvasTextCardDecoration(node, cardSelected, content = inner) },
                                    )
                                }
                                else if (state.images[node.refObjectId] != null || state.files[node.refObjectId]?.isCanvasVisualSource() == true) {
                                    val reference = state.references.firstOrNull { it.id.value == node.refObjectId }
                                    val attachment = state.images[node.refObjectId]
                                    val file = state.files[node.refObjectId]
                                    CanvasMediaCard(reference?.title ?: attachment?.displayName ?: file?.displayName ?: uiText("Image"),
                                        attachment, file, node.text, previewEnabled = node.id in admittedPreviews,
                                        canOpenSource = reference != null,
                                        onSelect = { requestedPreviewId = node.id; viewModel.selectNode(node.id) },
                                        onOpenSource = { viewModel.openReference(node.id) },
                                        onShowPage = file?.version?.takeIf {
                                            file.mimeType == "application/pdf" && boardEditingEnabled && node.id !in lockedIds &&
                                                state.drawingDraft?.nodeId != node.id
                                        }?.let { version -> { page -> viewModel.showPdfPage(node, version, page); Unit } })
                                }
                                else Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val reference = state.references.firstOrNull { it.id.value == node.refObjectId }
                                    val localFile = state.files[node.refObjectId]
                                    Text(uiText(when {
                                        state.images[node.refObjectId] != null || localFile?.isCanvasVisualSource() == true && localFile.mimeType != "application/pdf" -> "Image"
                                        localFile?.mimeType?.startsWith("audio/") == true -> "Audio file"
                                        localFile?.mimeType == "application/pdf" -> "PDF document"
                                        else -> reference?.let(::workspaceTypeLabel) ?: "Source unavailable"
                                    }), style = MaterialTheme.typography.labelSmall)
                                    Text(reference?.title ?: CanvasFileMarkupCodec.displayTitle(node.text), style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                    if (localFile?.mimeType?.startsWith("audio/") == true) {
                                        CanvasLocalAudioPlayer(localFile)
                                    }
                                    TextButton(onClick = { viewModel.openReference(node.id) }, enabled = reference != null) { Text(uiText("Open source")) }
                                }
                            }
                            }
                        }
                    }
                }
                if (pinPlacing && boardEditingEnabled) CanvasPickPin(
                    onPosition = { position ->
                        val board = viewModel.uiState.value
                        val scale = (board.viewportScale * density.density).coerceAtLeast(.1f)
                        pinPosition = Offset((position.x - board.viewportX) / scale, (position.y - board.viewportY) / scale)
                        pinPlacing = false
                    }, onCancel = { pinPlacing = false }, modifier = Modifier.matchParentSize(),
                )
                val selectionInk = MaterialTheme.colorScheme.primary
                if (selectionStart != null && selectionEnd != null && state.selectionMode) Canvas(Modifier.matchParentSize()) {
                    val from = selectionStart ?: return@Canvas
                    val to = selectionEnd ?: return@Canvas
                    val origin = Offset(minOf(from.x, to.x), minOf(from.y, to.y))
                    val extent = androidx.compose.ui.geometry.Size(kotlin.math.abs(from.x - to.x), kotlin.math.abs(from.y - to.y))
                    drawRect(selectionInk.copy(alpha = .10f), origin, extent)
                    drawRect(selectionInk, origin, extent, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
                }
                // An unapproved draft is a board overlay, never a persisted CanvasNode.
                // It stays visible when the editor sheet is dismissed and disappears
                // immediately after an explicit Keep or Discard.
                if (showArrangeMoment) {
                    HaloFxAnimation(
                        moment = HaloFxMoment.CANVAS_ARRANGE,
                        modifier = Modifier.align(Alignment.TopCenter)
                            .padding(top = 16.dp).size(112.dp),
                    )
                }
                if (state.aiDraft != null && !draftReviewOpen) {
                    CanvasInlineDraftCard(
                        draft = state.aiDraft!!,
                        busy = !boardEditingEnabled,
                        modifier = Modifier.align(Alignment.TopCenter).padding(12.dp),
                        compact = boardWidth < 610f * density.density || boardHeight < 540f * density.density ||
                            density.fontScale > 1.25f || state.aiDraft!!.nodeId != null,
                        onReview = { draftReviewOpen = true },
                        onKeep = viewModel::applyAi,
                        onDiscard = viewModel::discardAiDraft,
                    )
                }
                if (allowSideTools && !showAsList && !pinPlacing && selectionStart == null &&
                    state.aiDraft == null && state.nodes.isNotEmpty() && boardHeight > 214f * density.density &&
                    boardWidth > 186f * density.density && !WindowInsets.isImeVisible) {
                    CanvasScaleControl(state.viewportScale,
                        Modifier.align(if (appearance.leftHanded) Alignment.TopStart else Alignment.TopEnd).padding(10.dp),
                        compact = boardWidth < 470f * density.density || density.fontScale > 1.4f,
                        zoom = viewModel::scaleAtCenter, controls = { navigationControls = true })
                }
            }
        },
        bottomBar = {
            if (allowSideTools && selected != null && !state.selectionMode && !pinPlacing &&
                !WindowInsets.isImeVisible && state.aiDraft == null) {
                CanvasConnections(state, selected, lockedIds,
                    onFollow = { id ->
                        if (showAsList) {
                            viewModel.selectNode(id)
                            listJump = id
                        } else viewModel.focusNode(id)
                    },
                    onOpen = { viewModel.openReference(it) },
                    onRemove = { viewModel.removeConnection(it) }, onEdit = { revisingLine = it })
            }
            // Editing commands are not actionable while a file, model draft or export
            // is mutating the board. Selection/viewport are preserved on suspension.
            if (!shellOwnsOrb) CanvasBrandDock(enabled = boardEditingEnabled, haloThinking = state.aiBusy,
                selecting = state.selectionMode, onSelect = viewModel::toggleSelectionMode,
                onText = { viewModel.openTextCard() },
                onSketch = { startSketch() },
                onLink = { picker = true }, onGroup = { groupDialog = true },
                onImport = { filePicker.launch(arrayOf("*/*")) }, onHalo = { showAi = true })
        },
    )
}

/** Selection uses ordinary Text so the card Surface receives body taps without opening an editor. */
@Composable
private fun CanvasTextCardDecoration(node: CanvasNode, selected: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val ink = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HaloIcon(com.halo.app.R.drawable.halo_ic_card, contentDescription = null,
                modifier = Modifier.size(16.dp), tint = ink)
            Text(canvasKindName(node.type), style = MaterialTheme.typography.labelMedium, color = ink)
            if (selected) {
                Spacer(Modifier.weight(1f))
                com.halo.app.ui.icons.HaloIcon(HaloGlyph.SUCCESS, null, Modifier.size(16.dp), tint = ink)
            }
        }
        Box {
            if (node.text.isBlank()) Text(uiText("Write an idea..."), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium)
            content()
        }
    }
}

/** A card glides only when an approved organization really changed its position.
 * Never interpolate drag, zoom, pan, imported content or reduced-motion screens.
 */
internal fun canvasCardShouldGlide(
    id: String,
    organizingNodeIds: Set<String>,
    reducedMotion: Boolean,
): Boolean = !reducedMotion && id in organizingNodeIds

private class CanvasCardMotion(x: Float, y: Float) {
    val x = Animatable(x)
    val y = Animatable(y)
}

/** A preview, replay or restored editor must never trigger a saved-arrangement FX. */
internal fun canvasArrangeShouldPlay(previousRevision: Long, revision: Long): Boolean =
    revision > previousRevision && previousRevision >= 0L

/** Only a newly generated provisional proposal receives the supplied Draw-on.
 * Review reopening, editing and restoring an existing draft are not new events.
 */
internal fun canvasDraftDrawOnShouldPlay(
    previousRevision: Long, nextRevision: Long, draftAvailable: Boolean,
): Boolean = draftAvailable && nextRevision > previousRevision

/**
 * DevKit v1.2 Round 2: an empty board should invite a real first action, not
 * leave users to discover the toolbar before they can start.
 */
@Composable
internal fun CanvasEmptyStarter(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onText: () -> Unit,
    onImport: () -> Unit,
    onHalo: () -> Unit,
) {
    val shell = com.halo.app.ui.presence.LocalShellHaloOrb.current
    Column(
        modifier = modifier.widthIn(max = 360.dp).verticalScroll(rememberScrollState())
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp)).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (shell) Box(Modifier.size(132.dp, 72.dp), contentAlignment = Alignment.Center) {
            val colors = MaterialTheme.colorScheme
            HaloIcon(R.drawable.halo_ic_sketch, null, Modifier.offset(x = (-33).dp).rotate(-12f)
                .background(colors.tertiaryContainer, RoundedCornerShape(12.dp)).padding(10.dp).size(28.dp),
                tint = colors.onTertiaryContainer)
            HaloIcon(R.drawable.halo_ic_card, null, Modifier.offset(x = 33.dp).rotate(12f)
                .background(colors.secondaryContainer, RoundedCornerShape(12.dp)).padding(10.dp).size(28.dp),
                tint = colors.onSecondaryContainer)
            HaloIcon(R.drawable.halo_ic_canvas, null, Modifier.offset(y = 3.dp)
                .background(colors.primary, RoundedCornerShape(14.dp)).padding(12.dp).size(32.dp), tint = colors.onPrimary)
        } else com.halo.app.ui.presence.HaloSignalFace(
            presentation = com.halo.app.ui.presence.HaloSignalPresentation(
                label = "Ready", reducedMotion = true),
            size = 80.dp, contentDescription = uiText("Think with halo"),
        )
        Text(uiText("Make room for your ideas"), style = MaterialTheme.typography.titleMedium,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(
            if (shell) stringResource(R.string.canvas_first_card_hint)
            else uiText("Add cards, link your notes and connect what belongs together."),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (!shell) com.halo.app.ui.components.HaloActionButton(onClick = onText, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(uiText("Add text card"))
        }
        if (!shell) OutlinedButton(onClick = onImport, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(stringResource(com.halo.app.R.string.brand_canvas_import_choice))
        }
        if (!shell) OutlinedButton(onClick = onHalo, enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
            Text(uiText("Think with halo"))
        }
    }
}

/** The tool dock is icon-only before translated labels become unreadably truncated. */
internal fun canvasDockLabelsVisible(fontScale: Float): Boolean = fontScale < 1.3f

@Composable
internal fun CanvasBrandDock(enabled: Boolean, selecting: Boolean, onSelect: () -> Unit,
    onText: () -> Unit, onSketch: () -> Unit, onLink: () -> Unit, onGroup: () -> Unit,
    onImport: () -> Unit, onHalo: () -> Unit, haloThinking: Boolean = false) {
    val showLabels = com.halo.app.ui.presence.LocalShellHaloOrb.current || canvasDockLabelsVisible(LocalDensity.current.fontScale)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
        shape = com.halo.app.ui.design.HaloShapes.hero,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val actions = listOf(
                    Triple(if (selecting) "Done selecting" else "Select", com.halo.app.R.drawable.ic_halo_action_select, onSelect),
                    Triple("Text", com.halo.app.R.drawable.ic_halo_office_edit_text, onText),
                    Triple("Sketch", com.halo.app.R.drawable.ic_halo_studio_draw, onSketch),
                    Triple("Link", com.halo.app.R.drawable.ic_halo_action_link, onLink),
                    Triple("Group", com.halo.app.R.drawable.ic_halo_studio_group, onGroup),
                    Triple("Import", com.halo.app.R.drawable.ic_halo_action_import, onImport))
                actions.forEachIndexed { index, (label, icon, action) ->
                    val active = selecting && index == 0
                    val spokenLabel = uiText(label)
                    val visualLabel = if (active) "Done" else label
                    Surface(onClick = action, enabled = enabled,
                        modifier = Modifier.heightIn(min = 56.dp)
                            .semantics { contentDescription = spokenLabel },
                        shape = com.halo.app.ui.design.HaloShapes.pill,
                        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
                            else MaterialTheme.colorScheme.surfaceContainerLow,
                        contentColor = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant)) {
                        Column(Modifier.widthIn(min = if (showLabels) 60.dp else 48.dp).padding(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            HaloIcon(icon, contentDescription = null, modifier = Modifier.size(24.dp))
                            if (showLabels) {
                                Text(uiText(visualLabel), style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
            if (!com.halo.app.ui.presence.LocalShellHaloOrb.current) com.halo.app.ui.presence.HaloSignalFace(com.halo.app.ui.presence.HaloSignalPresentation(
                    state = if (haloThinking) com.halo.app.ui.presence.HaloSignalState.THINKING else com.halo.app.ui.presence.HaloSignalState.IDLE,
                    label = if (haloThinking) "Thinking" else "Ready"),
                size = 58.dp, contentDescription = uiText("Think with halo"), onClick = if (enabled) onHalo else null)
        }
    }
}

/** Round 2 page 39: all canvas-level actions live in one scannable bottom sheet. */
@Composable
internal fun CanvasSheetAction(
    label: String,
    icon: Int,
    enabled: Boolean = true,
    accent: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = if (accent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.20f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (accent) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HaloIcon(icon, contentDescription = null,
                modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Text(uiText(label), modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

/** Round 2 Canvas: the AI task is one mutually exclusive choice.
 * Selecting a different task never runs inference or commits a draft.
 */
internal val canvasAiActions = listOf("Review", "Expand", "Rewrite")

/** Linked source cards are owned by their original Notebook editors; only
 * an editable, nonempty Canvas TEXT card can receive a proposed rewrite.
 */
internal fun canvasRewriteIsAvailable(
    type: CanvasNodeType?, linkedSource: Boolean, text: String?,
): Boolean = type == CanvasNodeType.TEXT && !linkedSource && !text.isNullOrBlank() && text.length <= CanvasDraftInput.LIMIT

@Composable
internal fun CanvasAiActionPicker(
    selected: String,
    onAction: (String) -> Unit,
    rewriteAvailable: Boolean = true,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = com.halo.app.ui.design.HaloShapes.pill,
        color = scheme.surfaceContainer,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            canvasAiActions.forEach { action ->
                val isSelected = action == selected
                Surface(
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                        .selectable(
                            selected = isSelected,
                            enabled = action != "Rewrite" || rewriteAvailable,
                            role = Role.RadioButton,
                            onClick = { onAction(action) },
                        ),
                    shape = com.halo.app.ui.design.HaloShapes.pill,
                    color = if (isSelected) scheme.primaryContainer
                        else androidx.compose.ui.graphics.Color.Transparent,
                ) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp),
                        contentAlignment = Alignment.Center) {
                        Text(uiText(action), style = MaterialTheme.typography.labelMedium,
                            color = if (action == "Rewrite" && !rewriteAvailable)
                                scheme.onSurfaceVariant.copy(alpha = .55f)
                            else if (isSelected) scheme.onPrimaryContainer else scheme.onSurface,
                            maxLines = 2,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
}

// Closing the comparison leaves the draft in the screen owner until an explicit decision.
@Composable
internal fun CanvasAiDraftReview(
    draft: CanvasAiDraft,
    busy: Boolean,
    onEdit: (String) -> Unit,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
    onRegenerate: () -> Unit,
    modifier: Modifier = Modifier,
    showDrawOnMoment: Boolean = false,
    onSeparate: (() -> Unit)? = null,
    onClose: () -> Unit = {},
    onStop: (() -> Unit)? = null,
    credit: EditorDraftCredit? = null,
    saving: Boolean = false,
    issue: Int? = null,
    stale: Boolean = false,
    source: String? = draft.original,
    canRegenerate: Boolean = true,
) {
    val valid = !busy && draft.text.isNotBlank()
    val unchanged = draft.text == draft.original
    com.halo.app.ui.instruments.EditorReview(
        stringResource(R.string.editor_ai_draft), onClose, uiText("Keep"),
        enabled = valid && !stale && !unchanged, busy = saving, onApply = onKeep,
    ) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showDrawOnMoment) HaloFxAnimation(HaloFxMoment.DRAFT_DRAWON, modifier = Modifier.size(44.dp))
            else HaloIcon(R.drawable.halo_ic_ai_draft, null, Modifier.size(26.dp),
                tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(uiText(if (draft.nodeId == null) "Add as card" else "Apply to card"),
                    style = MaterialTheme.typography.titleMedium)
                Text(uiText("Proposed by halo · not saved"), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary)
                credit?.let { CreditLine(it) }
            }
        }
        if (onStop != null) {
            androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = onStop) { Text(stringResource(R.string.editor_ai_cancel)) }
        }
        DraftComparison(source, stringResource(if (draft.nodeId == null) R.string.editor_ai_payload
            else R.string.editor_ai_original), draft.text, busy, onEdit)
        val message = issue ?: when {
            stale -> R.string.editor_ai_card_changed
            unchanged -> R.string.editor_ai_no_change
            !canRegenerate -> R.string.editor_ai_reselect
            else -> null
        }
        message?.let {
            Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
        }
        if (onSeparate != null && draft.nodeId != null) {
            OutlinedButton(onClick = onSeparate, enabled = valid,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.editor_ai_keep_card))
            }
        }
        DraftDecision(busy, canRegenerate, onRegenerate, onDiscard)
    }
}

// The preview belongs to the view only; calling Keep is the sole path to a
// persisted node. A pending rewrite also remains separate from its source card.
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun CanvasInlineDraftCard(
    draft: CanvasAiDraft,
    busy: Boolean,
    onReview: () -> Unit,
    onKeep: () -> Unit,
    onDiscard: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    if (compact) {
        Surface(modifier = modifier.widthIn(max = 386.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = com.halo.app.ui.design.HaloShapes.card, tonalElevation = 4.dp) {
            TextButton(onClick = onReview, modifier = Modifier.heightIn(min = 48.dp)) {
                HaloIcon(R.drawable.halo_ic_ai_draft, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.editor_ai_draft))
            }
        }
        return
    }
    Surface(
        modifier = modifier.fillMaxWidth(.86f).widthIn(max = 300.dp)
            .haloDraftBorder(visible = true, color = MaterialTheme.colorScheme.primary),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HaloIcon(com.halo.app.R.drawable.halo_ic_ai_draft,
                    contentDescription = null, modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(uiText("Review AI draft"), style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface)
                    Text(uiText("Proposed by halo · not saved"),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(draft.text, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            TextButton(onClick = onReview, enabled = !busy,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(uiText("Review"))
            }
            FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                maxItemsInEachRow = if (LocalDensity.current.fontScale >= 1.5f) 1 else 2) {
                TextButton(onClick = onDiscard, enabled = !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(uiText("Discard")) }
                com.halo.app.ui.components.HaloActionButton(onClick = onKeep, enabled = !busy && draft.text.isNotBlank(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(uiText("Keep")) }
            }
        }
    }
}
