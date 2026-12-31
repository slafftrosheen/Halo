package com.halo.app.ui.screens.notebook

import com.halo.app.data.notebook.isPendingDeletion

import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.zone5.Zone5InstrumentHeading
import com.halo.app.ui.zone5.Zone5ActionButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.rememberModalBottomSheetState
import com.halo.app.ui.zone5.Zone5Icon
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar

import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloVoiceTextActions
import com.halo.app.R
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.presence.HaloSignalFace
import com.halo.app.ui.presence.HaloSignalPresentation

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import com.halo.app.ui.components.HaloAlertDialog as AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.data.notebook.DocumentSelection
import com.halo.app.data.notebook.DocumentCommand
import com.halo.app.data.notebook.NotebookDocumentCodec
import com.halo.app.data.notebook.InlineStyle
import com.halo.app.data.notebook.NoteBlock
import com.halo.app.data.notebook.NoteTable
import com.halo.app.data.notebook.editableTable
import com.halo.app.data.notebook.NoteBlockType
import com.halo.app.data.notebook.canCleanText
import com.halo.app.data.notebook.NoteInsertKind
import com.halo.app.data.notebook.WorkspaceLifecycle
import com.halo.app.data.notebook.WorkspaceObject
import com.halo.app.data.workspace.NoteAttachment
import com.halo.app.ui.presence.HaloSignalGlyph
import com.halo.app.ui.presence.HaloSignalKind
import com.halo.app.ui.theme.HaloPastelBlue
import com.halo.app.ui.theme.HaloPastelMint
import com.halo.app.ui.theme.HaloPastelPink
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.widthIn

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun NoteEditorScreen(
    viewModel: NoteEditorViewModel,
    onBack: () -> Unit,
    onOpenStudy: (String) -> Unit = {},
    onOpenCanvas: (String, String) -> Unit = { _, _ -> },
    onStartStudySetup: ((String?, com.halo.sdk.runtime.study.StudySessionSource) -> Unit)? = null,
    onReviewMemory: (String) -> Unit = {},
    onOpenStudio: ((String, String) -> Unit)? = null,
    onOpenOffice: ((String) -> Unit)? = null,
    onSheetRoute: ((String, Long, Int, IntArray) -> Unit)? = null,
    onExportCopy: (suspend (String, Long, com.halo.app.data.workspace.WorkspaceTextFormat) -> com.halo.app.data.workspace.WorkspaceFile)? = null,
    onExportReadingCopy: (suspend (String, Long, String) -> com.halo.app.data.workspace.WorkspaceFile)? = null,
    onExportPaginatedNote: (suspend (String, Long, Boolean, Int?, Int?) -> com.halo.app.data.workspace.WorkspaceFile)? = null,
) {
    LaunchedEffect(viewModel) { viewModel.memoryReviewEvents.collect { onReviewMemory(it) } }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val appearanceStore = remember(context.applicationContext) { NotePresentationStore(context) }
    var noteAppearance by remember(appearanceStore) { mutableStateOf(NotePresentation()) }
    var appearanceReady by remember(appearanceStore) { mutableStateOf(false) }
    var showNoteAppearance by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(appearanceStore) {
        try { noteAppearance = appearanceStore.load() }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { /* Existing appearance remains usable when preferences cannot be restored. */ }
        appearanceReady = true
    }
    var toolsExpanded by androidx.compose.runtime.saveable.rememberSaveable(viewModel) { mutableStateOf(false) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val editScroll = rememberSaveable(viewModel.noteId, saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        androidx.compose.foundation.lazy.LazyListState()
    }
    val readScroll = rememberSaveable(viewModel.noteId, saver = androidx.compose.foundation.ScrollState.Saver) {
        androidx.compose.foundation.ScrollState(0)
    }
    val readOffsets = remember(viewModel.noteId, state.mode) { mutableStateMapOf<String, Int>() }
    var exportDialog by rememberSaveable(viewModel.noteId) { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var exportFailed by remember { mutableStateOf(false) }
    var exportedRevision by rememberSaveable(viewModel.noteId) { mutableStateOf<Long?>(null) }
    var exported by remember { mutableStateOf<com.halo.app.data.workspace.WorkspaceFile?>(null) }
    var pdfRevision by remember(viewModel.noteId) { mutableStateOf<Long?>(null) }
    var epub by remember(viewModel.noteId) { mutableStateOf<NoteEditorUiState?>(null) }
    var insertReview by remember(viewModel.noteId) { mutableStateOf<Pair<NoteInsertKind, NoteEditorUiState>?>(null) }
    val startEpub = {
        val current = viewModel.uiState.value
        if (!exporting && current.status == SaveStatus.SAVED && !current.isGenerating && !current.sourceDirty) {
            exportFailed = false
            epub = current
        }
    }
    var pdfExportReview by remember(viewModel.noteId) { mutableStateOf(false) }
    var noteReview by remember(viewModel.noteId) { mutableStateOf<NoteReviewRequest?>(null) }
    val openNoteReview: (NoteReviewInstrument, String?) -> Unit = { instrument, preferredBlock ->
        val current = viewModel.uiState.value
        noteReview = NoteReviewRequest(instrument, current.noteInstrumentTarget(preferredBlock), current.pageSettings)
    }
    val exitScope = rememberCoroutineScope()
    var leaving by remember(viewModel) { mutableStateOf(false) }
    val leaveSafely: () -> Unit = {
        if (!leaving) {
            leaving = true
            exitScope.launch {
                try { if (viewModel.keepBeforeLeaving()) onBack() }
                finally { leaving = false }
            }
        }
    }

    val literalFileFormat = state.blocks.singleOrNull()?.takeIf { it.type == NoteBlockType.CODE }
        ?.let { com.halo.app.data.workspace.WorkspaceTextFormat.fromLanguage(it.language) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val referenceCandidates by viewModel.referenceCandidates.collectAsStateWithLifecycle()

    val deskDensity = androidx.compose.ui.platform.LocalDensity.current
    var deskWidth by remember { mutableStateOf(0) }
    val outlineWidth = (274f * deskDensity.fontScale.coerceIn(1f, 1.28f)).dp
    val hasSideRoom = with(deskDensity) { deskWidth.toDp() >= outlineWidth + 456.dp }
    var showOutline by rememberSaveable(viewModel.noteId) { mutableStateOf(false) }
    var startWithTasks by rememberSaveable(viewModel.noteId) { mutableStateOf(false) }
    val canNavigateNote = state.mode != EditorMode.SOURCE && literalFileFormat == null &&
        state.status !in setOf(SaveStatus.LOADING, SaveStatus.MISSING)
    val openNavigator: (Boolean) -> Unit = { tasks ->
        startWithTasks = tasks
        showOutline = true
    }
    var showTemplates by remember(viewModel.noteId) { mutableStateOf(false) }
    val tableReview by viewModel.tableReview
    val tableOutput by viewModel.tableOutput
    val sectionReview by viewModel.sectionReview
    var dictationRequest by remember(viewModel.noteId) { mutableStateOf(0L) }
    var readRequest by remember(viewModel.noteId) { mutableStateOf(0L) }
    var chapter by rememberSaveable(viewModel.noteId) { mutableStateOf<String?>(null) }
    var chapterJump by remember(viewModel.noteId) { mutableStateOf<String?>(null) }
    var playChapter by remember(viewModel.noteId) { mutableStateOf(false) }
    val chooseChapter: (String?) -> Unit = { id ->
        chapter = id
        if (!hasSideRoom) showOutline = false
        chapterJump = id
        if (id == null) scope.launch { readScroll.scrollTo(0) }
    }
    LaunchedEffect(state.mode, state.blocks, chapterJump) {
        if (state.mode != EditorMode.READ) {
            playChapter = false
            chapterJump = null
        } else {
            if (chapter != null && state.blocks.none { it.id == chapter && it.type.isHeading && !it.isPendingDeletion() }) chapter = null
            val target = chapterJump
            if (target != null && state.blocks.any { it.id == target && !it.isPendingDeletion() }) {
                readScroll.scrollTo(snapshotFlow { readOffsets[target] }.filterNotNull().first())
            }
            chapterJump = null
        }
    }
    var dictationTarget by remember(viewModel.noteId) { mutableStateOf<NoteEditorUiState?>(null) }
    var passageReview by remember(viewModel.noteId) { mutableStateOf<com.halo.app.data.notebook.NotePassage?>(null) }
    var cleanupReview by remember(viewModel.noteId) { mutableStateOf<NoteCleanupTarget?>(null) }
    val historyReview by viewModel.historyReview
    var conflictReview by remember(viewModel.noteId) { mutableStateOf<NoteConflictPreview?>(null) }
    var focusMode by rememberSaveable(viewModel.noteId) { mutableStateOf(false) }
    var browseTools by remember(viewModel.noteId) { mutableStateOf(false) }
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val imeVisible = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    val focused = focusMode && literalFileFormat == null && state.mode != EditorMode.SOURCE
    val compactEditor = focused || (imeVisible && literalFileFormat == null && state.mode == EditorMode.EDIT)
    val cleanupTarget = viewModel.cleanupTarget()
    LaunchedEffect(state.mode) {
        if (state.mode == EditorMode.READ) keyboard?.hide()
        if (state.mode == EditorMode.SOURCE) focusMode = false
    }
    var insertTarget by remember(viewModel.noteId) { mutableStateOf<NoteInsertTarget?>(null) }
    var captureTarget by remember(viewModel.noteId) { mutableStateOf<NoteInsertTarget?>(null) }
    val insertSession = viewModel.inserts
    var drawingTarget by insertSession.drawing
    var existingDrawingTarget by insertSession.existingDrawing
    var drawingBoard by insertSession.drawingBoard
    val savingDrawing by insertSession.saving
    var failedDrawing by insertSession.failed
    var imageTarget by insertSession.image
    var scanTarget by insertSession.scan
    var linkTarget by remember(viewModel.noteId) { mutableStateOf<NoteInsertTarget?>(null) }
    var insertFeedback by remember(viewModel.noteId) { mutableStateOf<String?>(null) }
    var importFeedback by insertSession.feedback
    val insertingFile by insertSession.importing
    var referenceTarget by insertSession.reference
    val showReferencePicker = referenceTarget != null
    var relinkBlockId by insertSession.relink
    var showFindBar by rememberSaveable(viewModel.noteId) { mutableStateOf(false) }
    LaunchedEffect(state.mode) { if (state.mode == EditorMode.SOURCE) showFindBar = false }
    val searchTarget = if (showFindBar && state.canFindInDocument) state.currentMatch else null
    LaunchedEffect(searchTarget, state.mode) {
        val target = searchTarget ?: return@LaunchedEffect
        when (state.mode) {
            EditorMode.READ -> readScroll.scrollTo(snapshotFlow { readOffsets[target.blockId] }.filterNotNull().first())
            EditorMode.EDIT -> state.noteListIndex(target.blockId, toolsExpanded && literalFileFormat == null)?.let { index ->
                val layout = editScroll.layoutInfo
                val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
                if (item == null || item.offset < layout.viewportStartOffset || item.offset + item.size > layout.viewportEndOffset) {
                    editScroll.scrollToItem(index)
                }
            }
            EditorMode.SOURCE -> Unit
        }
    }
    var showImageStudio by remember { mutableStateOf(false) }
    var showAssistMenu by remember { mutableStateOf(false) }
    var showHaloSheet by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var titleDraft by remember(state.title) { mutableStateOf(state.title) }
    var confirmTrash by remember { mutableStateOf(false) }
    var studyError by remember { mutableStateOf<String?>(null) }
    val shellOwnsOrb = com.halo.app.ui.presence.LocalShellHaloOrb.current
    var pendingMode by remember(viewModel.noteId) { mutableStateOf<Triple<EditorMode, String, Long>?>(null) }
    val requestMode: (EditorMode) -> Unit = { mode ->
        val current = viewModel.uiState.value
        if (current.sourceDirty && mode != EditorMode.SOURCE) pendingMode = Triple(mode, current.sourceDraft, current.revision)
        else viewModel.setMode(mode)
    }
    val insertEnabled = state.canReplaceMatches && state.recoveryCandidate == null && literalFileFormat == null && !insertingFile && !savingDrawing && state.status != SaveStatus.FAILED
    val familyReady by com.halo.app.di.ManualDependencyGraph.kidsPreferences.loadedState.collectAsStateWithLifecycle()
    val childDrawing by com.halo.app.di.ManualDependencyGraph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val canDraw = insertEnabled && familyReady && !childDrawing
    fun currentInsertTarget() = viewModel.insertTarget()
    fun canInsertAt(target: NoteInsertTarget) = viewModel.accepts(target) && !insertingFile && !savingDrawing
    val pageOwner = ShellPageOwner("note", viewModel.noteId, "${state.revision}:${state.status}:${state.blocks.hashCode()}:${state.mode}:${state.selection}",
        canonicalSourceVersion = state.revision.toString().takeIf { state.status == SaveStatus.SAVED },
        selectionIds = listOfNotNull(state.selection?.blockId),
        helpDescription = stringResource(R.string.zone5_help_note),
        guidanceBlocked = historyReview != null || viewModel.assistance.visible || insertReview != null || epub != null || passageReview != null || cleanupReview != null || conflictReview != null || showOutline || pendingMode != null || noteReview != null || state.isGenerating || exporting || exportDialog || pdfExportReview ||
            exported != null || state.status in setOf(SaveStatus.LOADING, SaveStatus.FAILED, SaveStatus.CONFLICT, SaveStatus.MISSING, SaveStatus.TRASHED) ||
            insertTarget != null || captureTarget != null || drawingTarget != null || existingDrawingTarget != null || linkTarget != null || tableReview != null || tableOutput != null || sectionReview != null || showTemplates || insertingFile || insertSession.scanReview.value != null || insertFeedback != null || showRename || toolsExpanded || showHaloSheet || showAssistMenu || showReferencePicker || showFindBar || showImageStudio || showNoteAppearance,
        completedGuideIds = if (state.displayBody.isNotBlank() && (state.draftKept || state.status == SaveStatus.SAVED)) setOf("note-insert.v1", "library-new.v1") else emptySet(),
        helpSteps = listOf(
            com.halo.app.ui.presence.ShellGuideStep("note-insert.v1", "page.note.insert", stringResource(R.string.zone5_guide_note), state.displayBody.isNotBlank() && (state.draftKept || state.status == SaveStatus.SAVED)),
            com.halo.app.ui.presence.ShellGuideStep("note-read.v1", "page.note.view-read", uiText("Read"), state.mode == EditorMode.READ),
            com.halo.app.ui.presence.ShellGuideStep("note-export.v1", "page.note.export", stringResource(R.string.zone5_help_make_copy), exportedRevision == state.revision && state.status == SaveStatus.SAVED)),
        nextStep = if (insertEnabled && state.displayBody.isBlank() && insertTarget == null && !showRename && !toolsExpanded &&
            !showHaloSheet && !showAssistMenu && !showReferencePicker && !showFindBar && !showImageStudio && !showNoteAppearance)
            com.halo.app.ui.presence.ShellNextStep("note-insert.v1", "page.note.insert", stringResource(R.string.zone5_guide_note)) else null,
        canonicalToolIds = listOf("halo_note_get", "halo_note_read_block", "halo_note_to_canvas", "halo_note_insert_block", "halo_note_edit_block",
            "halo_note_replace_content", "halo_note_rename"),
        defaultDisabledActionReason = stringResource(when {
            state.status == SaveStatus.LOADING -> R.string.action_loading
            state.status == SaveStatus.MISSING -> R.string.action_missing
            state.status == SaveStatus.CONFLICT -> R.string.action_conflict
            state.status == SaveStatus.TRASHED -> R.string.action_readonly
            state.mode == EditorMode.SOURCE -> R.string.action_source_mode
            state.mode == EditorMode.READ -> R.string.zone5_edit_first
            else -> R.string.action_wait
        }),
        disabledActionReasons = buildMap {
            if (state.isEditable) put("page.note.insert", stringResource(when {
                literalFileFormat != null -> R.string.zone5_literal_format
                state.isGenerating -> R.string.action_wait
                else -> R.string.zone5_edit_first
            }))
            put("page.note.export", stringResource(when {
                onExportCopy == null -> R.string.zone5_host_unavailable
                state.status == SaveStatus.LOADING -> R.string.action_loading
                state.status == SaveStatus.MISSING -> R.string.action_missing
                exporting || state.isGenerating -> R.string.action_wait
                state.mode == EditorMode.SOURCE -> R.string.action_source_mode
                else -> R.string.zone5_save_first
            }))
            put("page.note.undo", stringResource(if (state.isGenerating) R.string.action_wait else R.string.action_no_undo))
            put("page.note.redo", stringResource(if (state.isGenerating) R.string.action_wait else R.string.action_no_redo))
        })
    var formatOpen by remember(viewModel) { mutableStateOf(false) }
    var instrumentFormat by remember(viewModel) { mutableStateOf<String?>(null) }
    var formatLink by remember(viewModel) { mutableStateOf(false) }
    BindShellPageActions(pageOwner, listOf(
        ShellPageAction("page.note.format", stringResource(R.string.z6_sheet_format), HaloGlyph.TOOL, insertEnabled) {
            instrumentFormat = null; formatOpen = true
        },
        ShellPageAction("page.note.insert", stringResource(R.string.zone5_insert), HaloGlyph.NOTE, insertEnabled) {
            val current = viewModel.uiState.value
            if (current.isEditable && current.mode == EditorMode.EDIT && !current.isGenerating)
                insertTarget = currentInsertTarget()
        },
        ShellPageAction("page.note.outline", stringResource(R.string.note_nav_title), HaloGlyph.NOTE, canNavigateNote) { openNavigator(false) },
        ShellPageAction("page.note.find", if (state.canReplaceMatches) uiText("Find and replace") else uiText("Find"),
            HaloGlyph.SEARCH, state.canFindInDocument) { showFindBar = !showFindBar },
        ShellPageAction("page.note.rename", "Rename", HaloGlyph.NOTE, state.isEditable) { titleDraft = state.title; showRename = true },
        ShellPageAction("page.note.assist", "Think with halo", HaloGlyph.TOOL, state.isEditable) { showHaloSheet = true },
        ShellPageAction("page.note.export", stringResource(R.string.note_export_copy), HaloGlyph.FILE,
            onExportCopy != null && state.status == SaveStatus.SAVED && state.mode != EditorMode.SOURCE && !state.isGenerating && !exporting) {
            val current = viewModel.uiState.value
            if (current.status == SaveStatus.SAVED && current.mode != EditorMode.SOURCE && !current.isGenerating) exportDialog = true
        },
        ShellPageAction("page.note.tools", "More tools", HaloGlyph.TOOL) { toolsExpanded = true },
        ShellPageAction("page.note.appearance", stringResource(R.string.coach_edit_page), HaloGlyph.APPEARANCE,
            appearanceReady && !state.isGenerating) { showNoteAppearance = true },
        ShellPageAction("page.note.undo", "Undo", HaloGlyph.PREVIOUS, state.canChangeHistory && state.canUndo, viewModel::undo),
        ShellPageAction("page.note.redo", "Redo", HaloGlyph.NEXT, state.canChangeHistory && state.canRedo, viewModel::redo),
        ShellPageAction("page.note.view-read", "Read", HaloGlyph.READ_MODE, state.status !in setOf(SaveStatus.LOADING, SaveStatus.MISSING)) { requestMode(EditorMode.READ) },
        ShellPageAction("page.note.view-edit", "Edit", HaloGlyph.NOTE,
            state.status !in setOf(SaveStatus.LOADING, SaveStatus.MISSING, SaveStatus.TRASHED) && !state.isGenerating) { requestMode(EditorMode.EDIT) },
    ))

    pendingMode?.let { target ->
        val current = state.mode == EditorMode.SOURCE && state.sourceDraft == target.second && state.revision == target.third
        AlertDialog(onDismissRequest = { pendingMode = null },
            title = { Text(stringResource(R.string.note_discard_source_title)) },
            text = { Text(stringResource(if (current) R.string.note_discard_source_effect else R.string.action_source_changed)) },
            confirmButton = { TextButton(onClick = {
                if (viewModel.uiState.value.let { it.mode == EditorMode.SOURCE && it.sourceDraft == target.second && it.revision == target.third })
                    viewModel.setMode(target.first)
                pendingMode = null
            }, enabled = current) { Text(uiText("Discard")) } },
            dismissButton = { TextButton(onClick = { pendingMode = null }) { Text(uiText("Cancel")) } })
    }
    if (shellOwnsOrb) com.halo.app.ui.presence.BindShellUtilityBand(pageOwner) {
        ToolZoneHeader(workspaceDisplayTitle(state.title, state.displayBody, uiText("Untitled note")),
            onBack = leaveSafely,
            subtitle = uiText(noteSaveLabel(state)),
            onTitleClick = if (state.isEditable) ({ titleDraft = state.title; showRename = true }) else null) {
            val renameLabel = uiText("Rename")
            IconButton(onClick = { titleDraft = state.title; showRename = true }, enabled = state.isEditable, modifier = Modifier.size(48.dp)) {
                Box(Modifier.semantics { contentDescription = renameLabel }) { Zone5Icon("action_rename", HaloGlyph.NOTE, Modifier.size(24.dp)) }
            }
            if (state.mode == EditorMode.EDIT && noteAppearance.readBack && state.displayBody.isNotBlank())
                com.halo.app.ui.components.HaloReadAloud(state.displayBody, compact = true, sourceIds = setOf(viewModel.noteId))
        }
    }

    if (showImageStudio) viewModel.imageStudio?.let { studio ->
        com.halo.app.ui.workspace.WorkspaceImageDialog(studio) { showImageStudio = false }
    }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::addAttachment)
    }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.pickedImage(context, uri, scan = false)
    }
    val scanPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        viewModel.pickedImage(context, uri, scan = true)
    }
    insertSession.scanReview.value?.let { review -> NoteScanReview(review, state, viewModel) }
    val drawingLabel = stringResource(R.string.mk13_block_drawing)
    LaunchedEffect(familyReady, childDrawing) {
        if (familyReady && childDrawing) {
            insertSession.clearDrawing()
            insertSession.saved.value = null
            viewModel.tableOutput.value = null
        }
    }
    if (familyReady && !childDrawing) NoteSketchSession(viewModel, drawingLabel, onOpenCanvas)
    existingDrawingTarget?.takeIf { familyReady && !childDrawing }?.let { target ->
        val board = drawingBoard
        if (board == null) com.halo.app.ui.workspace.WorkspaceObjectPicker(
            candidates = referenceCandidates.filter { it.type == com.halo.app.data.notebook.WorkspaceObjectType.CANVAS },
            title = "Choose a board", onPick = { drawingBoard = it }, onDismiss = insertSession::clearDrawing,
        ) else NoteDrawingPicker(board.id.value, savingDrawing, failedDrawing, onPick = { node ->
            viewModel.saveDrawing(target, drawingLabel, canvasId = board.id.value, nodeId = node)
        }, onBack = { if (!savingDrawing) { drawingBoard = null; failedDrawing = false } })
    }
    val canTransfer = familyReady && !childDrawing && onSheetRoute != null && onExportCopy != null
    if (canTransfer && onSheetRoute != null) tableOutput?.let { NoteTableCopyReview(viewModel, state, it, onSheetRoute) }
    tableReview?.let { draft ->
        NoteTableReview(viewModel, state, draft, insertEnabled, canTransfer) { anchor ->
            val fresh = viewModel.uiState.value
            fresh.noteListIndex(anchor, toolsExpanded)?.let { index ->
                scope.launch { androidx.compose.runtime.withFrameNanos { }; editScroll.scrollToItem(index) }
            }
        }
    }
    sectionReview?.let { NoteSectionReview(viewModel, it, insertEnabled) }
    if (showTemplates) NoteInstrumentTemplates { template ->
        showTemplates = false
        if (template != null) {
            val current = viewModel.uiState.value
            if (current.isEditable && current.mode == EditorMode.EDIT && !current.isGenerating) {
                val blocks = NotebookDocumentCodec.parse(template) { java.util.UUID.randomUUID().toString() }.blocks
                val next = current.withTemplate(blocks)
                if (next.size <= com.halo.app.data.notebook.DocumentReducer.MAX_BLOCKS)
                    viewModel.dispatch(DocumentCommand.ReplaceAll(next))
                else insertFeedback = context.getString(R.string.editor_insert_limit)
            }
        }
    }
    captureTarget?.let { target ->
        InboxCaptureDialog(onInsertMemo = { id ->
            if (!canInsertAt(target)) false
            else {
                viewModel.insertReference(id, null, target.after)
                true
            }
        }, onDismiss = { captureTarget = null })
    }
    linkTarget?.let { target ->
        LinkDialog(onConfirm = { url ->
            if (canInsertAt(target)) viewModel.insertBlock(target.after, text = "[$url]($url)")
            else insertFeedback = context.getString(R.string.editor_changed)
            linkTarget = null
        }, onDismiss = { linkTarget = null })
    }
    importFeedback?.let { message ->
        AlertDialog(
            onDismissRequest = { importFeedback = null },
            title = { Text(stringResource(R.string.z6_sheet_insert)) },
            text = { Text(stringResource(message)) },
            confirmButton = { TextButton(onClick = { importFeedback = null }) { Text(uiText("Done")) } },
        )
    }
    insertFeedback?.let { message ->
        AlertDialog(
            onDismissRequest = { insertFeedback = null },
            title = { Text(stringResource(R.string.z6_sheet_insert)) },
            text = { Text(uiText(message)) },
            confirmButton = { TextButton(onClick = { insertFeedback = null }) { Text(uiText("Done")) } },
        )
    }
    val formatTitle = when (instrumentFormat) {
        "paragraph" -> uiText("Paragraph styles")
        "emphasis" -> uiText("Bold, italic, underline")
        "lists" -> uiText("Lists")
        else -> stringResource(R.string.z6_sheet_format)
    }
    if (formatOpen) com.halo.app.ui.zone6.Zone6ButtonSheet(formatTitle, { formatOpen = false }) {
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val block = state.blocks.firstOrNull { it.id == state.selection?.blockId } ?: state.blocks.lastOrNull()
            val ready = insertEnabled && block != null
            if (instrumentFormat == null || instrumentFormat == "paragraph") FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    Triple("Title", NoteBlockType.HEADING, MaterialTheme.typography.headlineSmall),
                    Triple("Heading", NoteBlockType.HEADING_2, MaterialTheme.typography.titleMedium),
                    Triple("Body", NoteBlockType.PARAGRAPH, MaterialTheme.typography.bodyMedium),
                    Triple("Small", NoteBlockType.HEADING_3, MaterialTheme.typography.bodySmall),
                    Triple("Quote", NoteBlockType.QUOTE, MaterialTheme.typography.bodyMedium),
                ).forEach { (label, type, style) ->
                    androidx.compose.material3.FilterChip(block?.type == type,
                        { block?.let { viewModel.changeBlockType(it.id, type) } }, enabled = ready,
                        label = { Text(uiText(label), style = style) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            if (instrumentFormat == null || instrumentFormat == "emphasis") FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Bold" to InlineStyle.BOLD, "Italic" to InlineStyle.ITALIC, "Underline" to InlineStyle.UNDERLINE,
                    "Highlight" to InlineStyle.HIGHLIGHT).filter { instrumentFormat == null || it.second != InlineStyle.HIGHLIGHT }
                    .forEach { (label, style) ->
                        TextButton(onClick = { viewModel.toggleInlineStyle(style) },
                            enabled = insertEnabled && state.selection != null, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(uiText(label))
                        }
                    }
                if (instrumentFormat == null) TextButton(onClick = { formatOpen = false; formatLink = true }, enabled = ready && state.selection != null,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Add link")) }
            }
            if (instrumentFormat == null || instrumentFormat == "lists") FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(NoteBlockType.QUOTE, NoteBlockType.CODE, NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST,
                    NoteBlockType.CHECKLIST).filter { instrumentFormat == null || it.isList }.forEach { type ->
                    TextButton(onClick = { block?.let { viewModel.changeBlockType(it.id, type) } },
                        enabled = ready, modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText(type.label)) }
                }
                if (instrumentFormat == "lists") {
                    TextButton(onClick = { block?.let { viewModel.indentBlock(it.id, -1) } }, enabled = ready && (block?.indent ?: 0) > 0) { Text(uiText("Outdent")) }
                    TextButton(onClick = { block?.let { viewModel.indentBlock(it.id, 1) } }, enabled = ready && (block?.type?.isList == true)) { Text(uiText("Indent")) }
                }
            }
        }
    }
    if (formatLink) LinkDialog(
        onConfirm = { url -> formatLink = false; viewModel.insertLink(url) },
        onDismiss = { formatLink = false },
    )
    insertTarget?.let { target ->
        val valid = insertEnabled && canInsertAt(target)
        com.halo.app.ui.zone6.Zone6ButtonSheet(stringResource(R.string.z6_sheet_insert), { insertTarget = null }) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.z6_sheet_insert_sub), style = MaterialTheme.typography.bodySmall)
                if (!valid) Text(stringResource(R.string.zone5_document_changed), color = MaterialTheme.colorScheme.onSurfaceVariant)
                fun insert(type: NoteBlockType, text: String = "") {
                    if (canInsertAt(target)) viewModel.insertBlock(target.after, type, text)
                    insertTarget = null
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Zone5ActionButton(uiText("Heading 1"), "action_add", valid) { insert(NoteBlockType.HEADING) }
                    Zone5ActionButton(uiText("Heading 2"), "action_add", valid) { insert(NoteBlockType.HEADING_2) }
                    Zone5ActionButton(uiText("Checklist"), "action_add", valid) { insert(NoteBlockType.CHECKLIST) }
                    Zone5ActionButton(uiText("Table"), "action_add", valid) {
                        insertTarget = null
                        viewModel.openTable(target = target)
                    }
                    if (canDraw) Zone5ActionButton(drawingLabel, "action_add", valid) {
                        insertTarget = null
                        failedDrawing = false
                        drawingTarget = target
                    }
                    if (canDraw) Zone5ActionButton(stringResource(R.string.mk13_link_drawing), "action_link", valid) {
                        insertTarget = null
                        failedDrawing = false
                        existingDrawingTarget = target
                    }
                    Zone5ActionButton(uiText("Image"), "action_attach", valid) {
                        insertTarget = null
                        imageTarget = target
                        imagePicker.launch(arrayOf("image/*"))
                    }
                    Zone5ActionButton(uiText("Scan text"), "action_search", valid) {
                        insertTarget = null
                        scanTarget = target
                        scanPicker.launch(arrayOf("image/*"))
                    }
                    Zone5ActionButton(uiText("Voice memo"), "action_mic", valid) {
                        insertTarget = null
                        captureTarget = target
                    }
                    Zone5ActionButton(uiText("Link"), "action_link", valid) {
                        insertTarget = null
                        linkTarget = target
                    }
                    Zone5ActionButton(uiText("Quote"), "action_add", valid) { insert(NoteBlockType.QUOTE) }
                    Zone5ActionButton(uiText("Link a workspace item"), "action_link", valid) {
                        insertTarget = null
                        relinkBlockId = null
                        referenceTarget = target
                    }
                }
                Zone5ActionButton(stringResource(R.string.z6_sheet_insert_draft), "action_tools", valid, Modifier.fillMaxWidth()) {
                    insertTarget = null
                    showHaloSheet = true
                }
                Text(stringResource(R.string.z6_sheet_insert_draft_note), style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) viewModel.flush()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            viewModel.flush()
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Predicted-back and system back go through the same durable flush before leaving the note.
    BackHandler(enabled = true, onBack = leaveSafely)
    BackHandler(enabled = focused && !imeVisible) { focusMode = false }
    BackHandler(enabled = canNavigateNote && showOutline && hasSideRoom && !showFindBar) { showOutline = false }
    fun closeFind() {
        showFindBar = false
        viewModel.setFindOptions(viewModel.uiState.value.findOptions.clearScope())
    }
    BackHandler(enabled = showFindBar, onBack = ::closeFind)

    val startStudy: (String?) -> Unit = remember(viewModel, onOpenStudy, onStartStudySetup) {
        { passage ->
            if (onStartStudySetup != null) {
                // The source must be durably saved before Study reads it.
                // A failed/conflicted note stays in the editor for recovery.
                scope.launch {
                    val source = viewModel.studySetupSource()
                    if (source != null) onStartStudySetup(passage, source)
                    else studyError = "Your selected passage changed. Select it again before starting Study."
                }
            } else {
                scope.launch {
                    when (val result = viewModel.startStudy(passage)) {
                        is StudyHandoff.Started -> onOpenStudy(result.sessionId)
                        is StudyHandoff.Unavailable -> studyError = result.message
                    }
                }
            }
        }
    }

    val navigatorVisible = showOutline && canNavigateNote
    val navigator: @Composable () -> Unit = {
            NoteNavigator(state, startWithTasks, editTasks = insertEnabled && state.conflict == null,
                onCheck = { task, checked ->
                    val current = viewModel.uiState.value
                    if (current.isEditable && !current.isGenerating && current.conflict == null &&
                        current.blocks.any { it == task && !it.isPendingDeletion() }) {
                        viewModel.setBlockChecked(task.id, checked)
                    }
                },
                onJump = { id ->
                    if (!hasSideRoom) showOutline = false
                    val current = viewModel.uiState.value
                    if (current.mode == EditorMode.READ) {
                        if (current.blocks.any { it.id == id && it.type.isHeading }) chooseChapter(id)
                        else chapterJump = id
                    } else current.noteListIndex(id, toolsExpanded)?.let { index ->
                        viewModel.setSelection(DocumentSelection(id, 0, 0))
                        scope.launch { editScroll.scrollToItem(index) }
                    }
                },
                onDismiss = { showOutline = false }, readChapter = chapter,
                onReadAll = if (state.mode == EditorMode.READ && noteAppearance.readBack) ({ chooseChapter(null) }) else null,
                docked = hasSideRoom,
                onOrganize = if (insertEnabled) ({ id ->
                    if (!hasSideRoom) showOutline = false
                    viewModel.reviewSection(id)
                }) else null)
    }
    val navigationPanel: @Composable () -> Unit = {
        com.halo.app.ui.instruments.EditorDock(stringResource(R.string.note_nav_title), { showOutline = false },
            Modifier.width(outlineWidth)) { navigator() }
    }

    EditorWorkspaceLayout(
        modifier = Modifier
            .fillMaxSize().onSizeChanged { deskWidth = it.width }
            .background(com.halo.app.ui.theme.haloWorkspaceBackground())
            .padding(horizontal = 12.dp, vertical = 6.dp)
            // Keep the selection toolbar directly above the keyboard instead of under it.
            .then(if (shellOwnsOrb) Modifier else Modifier.imePadding()),
        available = state.status != SaveStatus.MISSING,
        dockAtStart = noteAppearance.leftHanded,
        dock = if (navigatorVisible && hasSideRoom) navigationPanel else null,
        gutter = 10.dp,
        dialogs = {
            if (navigatorVisible && !hasSideRoom && deskWidth > 0) {
                ModalBottomSheet(onDismissRequest = { showOutline = false },
                    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { navigator() }
            }
            referenceTarget?.let { target ->
                val targetBlockId = relinkBlockId
                com.halo.app.ui.workspace.WorkspaceObjectPicker(
                    candidates = referenceCandidates,
                    onPick = { objectRef ->
                        referenceTarget = null
                        relinkBlockId = null
                        when {
                            !canInsertAt(target) -> insertFeedback = context.getString(R.string.editor_changed)
                            targetBlockId != null -> viewModel.relinkReference(targetBlockId, objectRef.id.value, objectRef.title)
                            state.blocks.size >= com.halo.app.data.notebook.DocumentReducer.MAX_BLOCKS ->
                                insertFeedback = context.getString(R.string.editor_insert_limit)
                            else -> viewModel.insertReference(objectRef.id.value, objectRef.title, target.after)
                        }
                    },
                    onDismiss = {
                        referenceTarget = null
                        relinkBlockId = null
                    },
                )
            }
            studyError?.let { message ->
                AlertDialog(
                    onDismissRequest = { studyError = null },
                    title = { Text(uiText("Study unavailable")) },
                    text = { Text(uiText(message)) },
                    confirmButton = { TextButton(onClick = { studyError = null }) { Text(uiText("OK")) } },
                )
            }

            if (showRename) AlertDialog(
                onDismissRequest = { showRename = false },
                title = { Text(uiText("Rename")) },
                text = {
                    HaloTextField(
                        value = titleDraft,
                        onValueChange = { titleDraft = it.take(160) },
                        singleLine = true,
                        label = { Text(uiText("Title")) },
                        modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.SHORT, maxChars = 160, compactSpeechSetup = true)
                },
                confirmButton = {
                    TextButton(
                        enabled = state.isEditable && titleDraft.trim().isNotBlank(),
                        onClick = {
                            val candidate = titleDraft.trim()
                            showRename = false
                            if (candidate != state.title) viewModel.renameTitle(candidate)
                        }
                    ) { Text(uiText("Save")) }
                },
                dismissButton = {
                    TextButton(onClick = { showRename = false }) { Text(uiText("Cancel")) }
                }
            )
            if (confirmTrash) AlertDialog(onDismissRequest = { confirmTrash = false },
                title = { Text(uiText("Move to trash")) },
                text = { Text(uiText("You can restore them from the Trash filter.")) },
                confirmButton = { TextButton(onClick = { confirmTrash = false; viewModel.moveToTrash() }) { Text(uiText("Move to trash")) } },
                dismissButton = { TextButton(onClick = { confirmTrash = false }) { Text(uiText("Cancel")) } })
            if (showHaloSheet) androidx.compose.material3.ModalBottomSheet(onDismissRequest = { showHaloSheet = false }) {
                Column(Modifier.fillMaxWidth().heightIn(max = 680.dp).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        // Neutral Open Ring identifies Halo; it does not imply that inference started.
                        HaloSignalFace(HaloSignalPresentation(reducedMotion = true), size = 48.dp,
                            contentDescription = uiText("halo"))
                        Text(uiText("Think with halo"), style = MaterialTheme.typography.titleLarge)
                    }
                    NoteHaloAction("Ask halo", HaloGlyph.THINK,
                        enabled = state.isEditable && !state.isGenerating) {
                        showHaloSheet = false
                        showAssistMenu = true
                    }
                    if (state.lifecycle == WorkspaceLifecycle.ACTIVE) com.halo.app.ui.workspace.WorkspaceContinueButton(viewModel.noteId,
                        enabled = state.status == SaveStatus.SAVED && !state.isGenerating)
                    NoteHaloAction("Study this note", HaloGlyph.NOTE) {
                        showHaloSheet = false
                        startStudy(null)
                    }
                    if (state.lifecycle == WorkspaceLifecycle.ACTIVE) {
                        NoteHaloAction("Remember in halo", HaloGlyph.MEMORY) {
                            showHaloSheet = false
                            viewModel.rememberNote()
                        }
                    }
                    if (viewModel.imageStudio != null) NoteHaloAction(
                        "Create an image", HaloGlyph.CAMERA, enabled = !state.isGenerating) {
                        showHaloSheet = false
                        viewModel.imageStudio?.prepare()
                        showImageStudio = true
                    }
                    NoteHaloAction("Use in conversation", HaloGlyph.CONVERSATION) {
                        showHaloSheet = false
                        viewModel.useInConversation()
                    }
                    HorizontalDivider(Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outlineVariant)
                    if (state.isEditable) NoteHaloAction("Find and replace", HaloGlyph.SEARCH) {
                        showHaloSheet = false
                        viewModel.setMode(EditorMode.EDIT)
                        showFindBar = true
                    }
                    if (state.lifecycle == WorkspaceLifecycle.ACTIVE) {
                        NoteHaloAction("Archive", HaloGlyph.STORAGE) {
                            showHaloSheet = false
                            viewModel.archive()
                        }
                    } else {
                        NoteHaloAction("Restore", HaloGlyph.STORAGE) {
                            showHaloSheet = false
                            viewModel.restore()
                        }
                    }
                    if (state.lifecycle != WorkspaceLifecycle.TRASHED) {
                        NoteHaloAction("Move to trash", HaloGlyph.TRASH, destructive = true) {
                            showHaloSheet = false
                            confirmTrash = true
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        },
        menus = {
            if (showAssistMenu) NoteDraftPrompt(viewModel, state) { showAssistMenu = false }
            if (toolsExpanded) com.halo.app.ui.zone6.Zone6ButtonSheet(stringResource(R.string.z6_sheet_more), { toolsExpanded = false }) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.zone5_group_view), style = MaterialTheme.typography.titleSmall)
                    ModeToggle(state.mode, requestMode, allowSource = literalFileFormat == null)
                    TextButton(onClick = { toolsExpanded = false; showNoteAppearance = true }, enabled = appearanceReady,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(HaloGlyph.APPEARANCE, null, Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.note_look_title))
                    }
                    HorizontalDivider()
                    Text(stringResource(R.string.zone5_group_edit), style = MaterialTheme.typography.titleSmall)
                    EditorToolbar(state, canNavigateNote, { toolsExpanded = false; openNavigator(false) }, { toolsExpanded = false; showFindBar = !showFindBar },
                        viewModel::undo, viewModel::redo)
                    if (state.mode == EditorMode.EDIT && state.isEditable) NoteFocusDock(state, viewModel,
                        onAdd = { filePicker.launch(arrayOf("image/*", "application/pdf", "text/*", "audio/*", "video/*")) },
                        onHalo = { toolsExpanded = false; showHaloSheet = true },
                        dictation = noteAppearance.dictation,
                        onExport = onExportCopy?.let { ({
                            if (viewModel.uiState.value.status == SaveStatus.SAVED) { toolsExpanded = false; exportDialog = true }
                        }) })
                    if (state.mode == EditorMode.EDIT && state.isEditable && state.selection?.let { it.start != it.end } == true)
                        SelectionToolbar(state, viewModel,
                            onPickReference = { toolsExpanded = false; relinkBlockId = null; referenceTarget = currentInsertTarget() },
                            onAssist = { toolsExpanded = false; showHaloSheet = true }, onStudyPassage = { startStudy(null) },
                            onAttach = { filePicker.launch(arrayOf("image/*", "application/pdf", "text/*", "audio/*", "video/*")) })
                    Spacer(Modifier.height(24.dp))
                }
            }
            if (showNoteAppearance && appearanceReady) NotePresentationSheet(noteAppearance, onApply = { chosen ->
                appearanceStore.save(chosen)
                noteAppearance = chosen
            }, onDismiss = { showNoteAppearance = false })
        },
        heading = {
            if (shellOwnsOrb && !compactEditor) Zone5InstrumentHeading(
                if (literalFileFormat == null) uiText("Notes") else stringResource(R.string.file52_title),
                "tool_notes",
                workspaceDisplayTitle(state.title, state.displayBody, uiText("Untitled note")),
                state = literalFileFormat?.let { stringResource(R.string.zone5_literal_format) })
            if (!shellOwnsOrb && !compactEditor) EditorWorkspaceHeader(workspaceDisplayTitle(state.title, state.displayBody, uiText("Untitled note")), toolsExpanded,
                onToggle = { toolsExpanded = !toolsExpanded },
                onBack = leaveSafely, onHalo = { showHaloSheet = true },
                subtitle = when (literalFileFormat) {
                    com.halo.app.data.workspace.WorkspaceTextFormat.TXT -> stringResource(R.string.file52_text)
                    com.halo.app.data.workspace.WorkspaceTextFormat.MARKDOWN -> stringResource(R.string.file52_markdown)
                    com.halo.app.data.workspace.WorkspaceTextFormat.CSV -> stringResource(R.string.file52_csv)
                    else -> uiText("Your note")
                },
                onTitleClick = if (state.isEditable) ({ titleDraft = state.title; showRename = true }) else null,
                fallbackTitle = uiText("Untitled note"), readText = state.displayBody.takeIf { state.mode == EditorMode.EDIT && noteAppearance.readBack })
            if (state.status == SaveStatus.MISSING) {
                MissingNoteState(onBack, Modifier.weight(1f))
            }
        },
        instruments = {
            if (literalFileFormat == null && state.status != SaveStatus.LOADING) {
                val localSpeechReady by com.halo.app.di.ManualDependencyGraph.speechRecognitionAvailability.collectAsStateWithLifecycle()
                val blockSelected = state.selection != null || state.blocks.isNotEmpty()
                val noteTarget = state.noteInstrumentTarget()
                val canRead = noteAppearance.readBack && state.mode != EditorMode.SOURCE && state.displayBody.isNotBlank()
                val canExport = onExportCopy != null && state.status == SaveStatus.SAVED && state.mode != EditorMode.SOURCE && !state.isGenerating && !exporting
                if (shellOwnsOrb && !showFindBar && !compactEditor && state.mode == EditorMode.EDIT) {
                    EditorToolbar(state, canNavigateNote, { openNavigator(false) }, { showFindBar = true },
                        viewModel::undo, viewModel::redo, showStatus = true)
                }
                val excerpt = state.selection?.let { selection ->
                    state.blocks.firstOrNull { it.id == selection.blockId }?.let { block ->
                        val range = selection.normalized(block.text.length)
                        if (range.isEmpty) null else block.text.substring(range.start, range.end)
                    }
                }
                val deskSource = excerpt ?: state.displayBody
                val canStructure = insertEnabled && state.status == SaveStatus.SAVED && state.blocks.isNotEmpty() &&
                    !state.recoveryPending && state.recoveryCandidate == null
                val canPublish = canExport && onExportReadingCopy != null && state.blocks.any { !it.isPendingDeletion() && it.text.isNotBlank() }
                if (!showFindBar) HaloInstrumentBar("notes", mapOf(
                    "notes.footnotes" to HaloInstrumentAction({ insertReview = NoteInsertKind.FOOTNOTE to state }, canStructure &&
                        (state.blocks.firstOrNull { it.id == state.selection?.blockId } ?: state.blocks.lastOrNull())?.type !in
                            setOf(NoteBlockType.REFERENCE, NoteBlockType.DIVIDER, NoteBlockType.CODE)),
                    "notes.equations" to HaloInstrumentAction({ insertReview = NoteInsertKind.EQUATION to state }, canStructure),
                    "notes.table_of_contents" to HaloInstrumentAction({ insertReview = NoteInsertKind.CONTENTS to state }, canStructure && state.outline.isNotEmpty(),
                        unavailableReason = if (state.outline.isEmpty()) R.string.editor_heading_needed else R.string.editor_need_saved),
                    "notes.epub_export" to HaloInstrumentAction(startEpub, canPublish, working = exporting && epub != null, unavailableReason = R.string.editor_need_saved),
                    "notes.styles_panel" to HaloInstrumentAction({ instrumentFormat = null; formatOpen = true }, insertEnabled && blockSelected),
                    "notes.focus_mode" to HaloInstrumentAction({ focusMode = true }, state.mode != EditorMode.SOURCE),
                    "notes.columns" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.PAGE, null) }, insertEnabled),
                    "notes.headers_footers" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.FURNITURE, null) }, insertEnabled),
                    "notes.version_compare" to HaloInstrumentAction({
                        val live = viewModel.uiState.value
                        if (live.conflict != null) conflictReview = live.conflictPreview() else viewModel.openHistory()
                    }, state.conflict != null || state.canCompare, selected = historyReview != null || conflictReview != null,
                        unavailableReason = R.string.editor_need_saved),
                    "notes.suggest_mode" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.TRACK_CHANGES, null) },
                        insertEnabled, selected = state.pageSettings.trackChanges),
                    "notes.read_aloud_chapters" to HaloInstrumentAction({
                        requestMode(EditorMode.READ)
                        openNavigator(false)
                    }, canRead && state.outline.isNotEmpty(), unavailableReason = if (state.outline.isEmpty()) R.string.editor_chapters_need else R.string.editor_read_need),
                    "notes.draw" to HaloInstrumentAction({
                        failedDrawing = false
                        drawingTarget = currentInsertTarget()
                    }, canDraw),
                    "notes.font_size" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.FONT, null) },
                        insertEnabled && noteTarget?.selection?.isEmpty == false, unavailableReason = R.string.editor_need_range),
                    "notes.align_spacing" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.PARAGRAPH, null) },
                        insertEnabled && noteTarget != null),
                    "notes.header_footer_page_numbers" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.FURNITURE, null) }, insertEnabled),
                    "notes.page_setup" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.PAGE, null) }, insertEnabled),
                    "notes.comments" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.COMMENTS, null) },
                        state.mode != EditorMode.SOURCE && noteTarget != null),
                    "notes.track_changes" to HaloInstrumentAction({ openNoteReview(NoteReviewInstrument.TRACK_CHANGES, null) },
                        state.mode != EditorMode.SOURCE, selected = state.pageSettings.trackChanges),
                    "notes.paragraph_styles" to HaloInstrumentAction({ instrumentFormat = "paragraph"; formatOpen = true }, insertEnabled && blockSelected),
                    "notes.bold_italic_underline" to HaloInstrumentAction({ instrumentFormat = "emphasis"; formatOpen = true }, insertEnabled && state.selection != null),
                    "notes.highlight" to HaloInstrumentAction({ viewModel.toggleInlineStyle(InlineStyle.HIGHLIGHT) }, insertEnabled && state.selection != null),
                    "notes.lists" to HaloInstrumentAction({ instrumentFormat = "lists"; formatOpen = true }, insertEnabled && blockSelected),
                    "notes.insert_picture" to HaloInstrumentAction({ imageTarget = currentInsertTarget(); imagePicker.launch(arrayOf("image/*")) }, insertEnabled, working = insertingFile),
                    "notes.table" to HaloInstrumentAction({
                        val here = state.blocks.firstOrNull { it.id == state.selection?.blockId && it.editableTable() != null }
                        viewModel.openTable(here)
                    }, insertEnabled),
                    "notes.organize_sections" to HaloInstrumentAction({ viewModel.reviewSection() },
                        insertEnabled && state.outline.isNotEmpty(), selected = sectionReview != null,
                        unavailableReason = if (state.outline.isEmpty()) R.string.editor_heading_needed else R.string.editor_need_saved),
                    "notes.link" to HaloInstrumentAction({ if (viewModel.uiState.value.selection != null) formatLink = true else linkTarget = currentInsertTarget() }, insertEnabled),
                    "notes.spelling_easier_words" to HaloInstrumentAction({ showAssistMenu = true }, insertEnabled && state.displayBody.isNotBlank(), working = state.isGenerating),
                    "notes.find_replace" to HaloInstrumentAction({ showFindBar = !showFindBar }, state.canFindInDocument, selected = showFindBar),
                    "notes.outline" to HaloInstrumentAction({ openNavigator(false) }, canNavigateNote),
                    "notes.read_aloud" to HaloInstrumentAction({
                        if (state.mode == EditorMode.READ) playChapter = true else readRequest++
                    }, canRead, unavailableReason = R.string.editor_read_need),
                    "notes.dictate" to HaloInstrumentAction({
                        if (localSpeechReady) {
                            dictationTarget = viewModel.uiState.value
                            dictationRequest++
                        } else {
                            com.halo.app.di.ManualDependencyGraph.requestedHaloScreen.value = "settings/voice/input"
                        }
                    }, insertEnabled && noteAppearance.dictation),
                    "notes.templates" to HaloInstrumentAction({ showTemplates = true }, insertEnabled),
                    "notes.export" to HaloInstrumentAction({ exportDialog = true }, canExport, working = exporting),
                ), primary = if (state.mode == EditorMode.READ) "notes.outline" else "notes.paragraph_styles", selectionOnly = excerpt != null,
                    showQuickActions = !compactEditor, openToolsRequested = browseTools, onToolsOpened = { browseTools = false },
                    textSource = if (state.mode != EditorMode.SOURCE && !state.isGenerating && deskSource.isNotBlank())
                        ({ deskSource }) else null)
                val selection = state.selection
                val readFromSelection = remember(state.blocks, state.mode, selection) {
                    val selectedIndex = state.blocks.indexOfFirst { it.id == selection?.blockId }
                    if (state.mode == EditorMode.EDIT && selection != null && selectedIndex >= 0) {
                        val first = state.blocks[selectedIndex]
                        val range = selection.normalized(first.text.length)
                        if (!range.isEmpty) first.text.substring(range.start, range.end)
                        else NotebookDocumentCodec.plainText((listOf(first.copy(text = first.text.substring(range.start))) +
                            state.blocks.drop(selectedIndex + 1)).filterNot { it.isPendingDeletion() })
                    } else NotebookDocumentCodec.plainText(state.blocks.filterNot { it.isPendingDeletion() })
                }
                val changedMessage = stringResource(R.string.editor_dictation_changed)
                HaloVoiceTextActions(text = "", onText = { spoken ->
                    val expected = dictationTarget
                    dictationTarget = null
                    if (expected == null || !viewModel.applyDictation(expected, spoken)) insertFeedback = changedMessage
                }, enabled = !state.isGenerating, allowDictation = insertEnabled && noteAppearance.dictation && localSpeechReady,
                    dictationRequest = dictationRequest, onRequestConsumed = { dictationRequest = 0 },
                    readText = readFromSelection.takeIf { canRead && state.mode == EditorMode.EDIT }, readRequest = readRequest, onReadRequestConsumed = { readRequest = 0 },
                    readSourceIds = setOf(viewModel.noteId), showReadAction = false, fieldContent = {})
            }
        },
        notices = {
            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            com.halo.app.ui.fx.HaloEventMoment(state.appliedDraftEvent, com.halo.app.ui.fx.HaloPackageMoment.APPLY_DRAFT, Modifier.size(80.dp))
            state.notice?.let { notice ->
                StatusBanner(
                    notice, MaterialTheme.colorScheme.secondaryContainer,
                    onUndo = if (notice == "Draft applied to your note. You can undo this change." &&
                        state.canChangeHistory && state.canUndo) viewModel::undo else null,
                    onDismiss = viewModel::clearNotice,
                )
            }
            if (insertingFile) {
                androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.editor_insert_processing), style = MaterialTheme.typography.bodySmall)
            }
            state.recoveryCandidate?.let { candidate ->
                RecoveryBanner(
                    preview = candidate,
                    onApply = viewModel::applyRecoveryCandidate,
                    onDiscard = viewModel::discardRecoveryCandidate,
                )
            }
            if (state.conflict != null) {
                ConflictBanner { conflictReview = viewModel.uiState.value.conflictPreview() }
            }
            if (state.status == SaveStatus.FAILED) {
                StatusBanner(stringResource(if (state.draftKept) R.string.note_save_failed_kept else R.string.note_save_failed_unkept), MaterialTheme.colorScheme.errorContainer, onRetry = viewModel::retrySave)
            }
            NoteDraftControl(state, viewModel)

            if (!compactEditor && onSheetRoute != null && state.status == SaveStatus.SAVED && !state.sourceDirty && !state.isGenerating) {
                ReportSourceBar(viewModel.noteId, state.revision, onSheetRoute,
                    if (onExportPaginatedNote != null && !exporting && state.mode != EditorMode.SOURCE) ({
                        pdfRevision = state.revision
                        exportFailed = false
                        pdfExportReview = true
                    }) else null)
            }
            if (showFindBar && state.canFindInDocument) {
                NoteFindBar(state, viewModel::setFindQuery, viewModel::findPrevious, viewModel::findNext,
                    viewModel::setReplaceText, viewModel::replaceActiveMatch, viewModel::replaceAllMatches,
                    onClose = ::closeFind,
                    options = viewModel::setFindOptions, review = viewModel::replaceReviewed)
            }
        },
        content = {
            Column(Modifier.weight(1f).fillMaxSize()) {
                CompositionLocalProvider(LocalNotePresentation provides noteAppearance) {
                    when (state.mode) {
                        EditorMode.SOURCE -> SourceModeEditor(state, viewModel) { requestMode(EditorMode.EDIT) }
                        EditorMode.READ -> ReadModeView(state, readScroll, viewModel.noteId, Modifier.weight(1f), onOpenCanvas, openNavigator, readOffsets,
                            chapter, chooseChapter, playChapter, { playChapter = false }) {
                            openNoteReview(NoteReviewInstrument.COMMENTS, it)
                        }
                        EditorMode.EDIT -> EditModeView(
                            state = state,
                            listState = editScroll,
                            onTemplates = if (insertEnabled && !showFindBar) ({ showTemplates = true }) else null,
                            onNavigate = openNavigator,
                            onFind = { scoped -> viewModel.findSelection(scoped); showFindBar = true },
                            onOpenComments = { openNoteReview(NoteReviewInstrument.COMMENTS, it) },
                            tableEnabled = insertEnabled,
                            viewModel = viewModel,
                            showTools = toolsExpanded && literalFileFormat == null,
                            onImage = { attachment -> viewModel.imageStudio?.prepare(attachment); showImageStudio = true },
                            onStudio = onOpenStudio,
                            onAddAttachment = { filePicker.launch(arrayOf("image/*", "application/pdf", "text/*", "audio/*", "video/*")) },
                            onPickReference = {
                                relinkBlockId = null
                                referenceTarget = currentInsertTarget()
                            },
                            onPickExistingReference = { blockId ->
                                relinkBlockId = blockId
                                referenceTarget = currentInsertTarget()
                            },
                            onAssist = { showAssistMenu = true },
                            onStudyPassage = { passage -> startStudy(passage) },
                            context = context,
                            onOpenCanvas = onOpenCanvas,
                        )
                    }
                }
            }
        },
        bottomBar = {
            if (focused && state.mode == EditorMode.READ) {
                com.halo.app.ui.instruments.EditorStrip {
                    TextButton(onClick = { focusMode = false }) { Text(stringResource(R.string.editor_controls)) }
                    TextButton(onClick = { openNavigator(false) }) { Text(uiText("Outline")) }
                    TextButton(onClick = { requestMode(EditorMode.EDIT) }) { Text(uiText("Edit")) }
                }
            }
            val contextVisible = literalFileFormat == null && state.mode == EditorMode.EDIT && !showFindBar && !toolsExpanded &&
                (compactEditor || state.selection != null)
            if (contextVisible) {
                NoteContextStrip(state, focused, compactEditor, insertEnabled,
                    onFocus = { focusMode = !focusMode }, onFormat = { instrumentFormat = null; formatOpen = true },
                    onCleanup = cleanupTarget?.let { target -> ({ cleanupReview = target }) },
                    onInsert = { insertTarget = currentInsertTarget() }, onAssist = { showAssistMenu = true },
                    onRead = if (noteAppearance.readBack && state.displayBody.isNotBlank()) ({ readRequest++ }) else null,
                    onComment = { openNoteReview(NoteReviewInstrument.COMMENTS, state.selection?.blockId) },
                    onFont = { openNoteReview(NoteReviewInstrument.FONT, state.selection?.blockId) },
                    onPassage = if (familyReady && !childDrawing) ({
                        val passage = viewModel.selectedPassage()
                        if (passage == null) insertFeedback = context.getString(R.string.editor_passage_size)
                        else { keyboard?.hide(); passageReview = passage }
                    }) else null,
                    onBold = { viewModel.toggleInlineStyle(InlineStyle.BOLD) },
                    onHighlight = { viewModel.toggleInlineStyle(InlineStyle.HIGHLIGHT) },
                    onUndo = viewModel::undo, onRedo = viewModel::redo,
                    onFind = { scoped -> viewModel.findSelection(scoped); showFindBar = true },
                    onTools = { keyboard?.hide(); browseTools = true })
            }
            if (!contextVisible && !shellOwnsOrb && state.mode == EditorMode.EDIT && state.isEditable) NoteFocusDock(state, viewModel,
                onAdd = { filePicker.launch(arrayOf("image/*", "application/pdf", "text/*", "audio/*", "video/*")) },
                onHalo = { showHaloSheet = true },
                dictation = noteAppearance.dictation,
                onExport = onExportCopy?.let { ({
                    if (viewModel.uiState.value.status == SaveStatus.SAVED) exportDialog = true
                }) })
            if (!shellOwnsOrb && !compactEditor || state.status in setOf(SaveStatus.CONFLICT, SaveStatus.FAILED, SaveStatus.MISSING, SaveStatus.TRASHED)) EditorStatusBar(state)
        },
        reviews = {
            if (familyReady && !childDrawing) passageReview?.let { passage ->
                NotePassageReview(passage, state, viewModel, referenceCandidates, { passageReview = null }, onOpenCanvas,
                    study = { startStudy(null) })
            }
            cleanupReview?.let { target ->
                NoteCleanupReview(target, cleanupTarget, state.status == SaveStatus.SAVED,
                    refresh = { cleanupReview = it }, close = { cleanupReview = null },
                    apply = { viewModel.applyCleanup(target, it) })
            }
            historyReview?.let { review -> NoteHistoryPanel(review, state, viewModel, referenceCandidates) }
            conflictReview?.let { preview ->
                NoteConflictReview(preview, state, close = { conflictReview = null },
                    refresh = { conflictReview = viewModel.uiState.value.conflictPreview() },
                    combine = { plan ->
                        if (plan.reviewed(viewModel.uiState.value) != null) {
                            viewModel.combineOnConflict(plan)
                            conflictReview = null
                        }
                    }) { keepMine ->
                    if (preview.matches(viewModel.uiState.value)) {
                        if (keepMine) viewModel.keepLocalOnConflict() else viewModel.useStoredOnConflict()
                        conflictReview = null
                    }
                }
            }
            val advancedNote = noteReview
            if (advancedNote != null) NoteReviewDialogs(advancedNote, state, viewModel) { noteReview = null }
            insertReview?.let { (kind, expected) ->
                NoteInsertReview(kind, expected, state, { insertReview = null }) { viewModel.insertReviewed(expected, it) }
            }
            if (onExportReadingCopy != null) epub?.let { expected ->
                NoteEpubReview(expected, state, exporting, exportFailed, { epub = null; exportFailed = false }) { language ->
                    exporting = true
                    exportFailed = false
                    scope.launch {
                        try {
                            check(viewModel.flushBeforeStudy())
                            val current = viewModel.uiState.value
                            check(current.revision == expected.revision && current.blocks == expected.blocks &&
                                current.title == expected.title && !current.sourceDirty)
                            exported = onExportReadingCopy(viewModel.noteId, expected.revision, language)
                            exportedRevision = expected.revision
                            exportDialog = false
                            epub = null
                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (_: Exception) { exportFailed = true }
                        finally { exporting = false }
                    }
                }
            }
            if (exportDialog && onExportCopy != null && !pdfExportReview && epub == null) {
                NoteCopyChoices(viewModel, state, literalFileFormat, exporting, exportFailed, canTransfer,
                    onClose = { exportDialog = false; exportFailed = false },
                    onEpub = startEpub.takeIf { onExportReadingCopy != null },
                    onPdf = if (onExportPaginatedNote == null) null else ({
                        pdfRevision = state.revision
                        exportFailed = false
                        pdfExportReview = true
                    }), onCopy = { sourceRevision, format ->
                        if (!exporting) {
                            exporting = true
                            exportFailed = false
                            scope.launch {
                                try {
                                    check(viewModel.flushBeforeStudy() && viewModel.uiState.value.revision == sourceRevision)
                                    exported = onExportCopy(viewModel.noteId, sourceRevision, format)
                                    exportedRevision = sourceRevision
                                    exportDialog = false
                                } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                catch (_: Exception) { exportFailed = true }
                                finally { exporting = false }
                            }
                        }
                    })
            }
            if (pdfExportReview && onExportPaginatedNote != null) NotePdfExportDialog(exporting, exportFailed,
                onApply = { comments, first, last ->
                    exporting = true
                    exportFailed = false
                    scope.launch {
                        try {
                            check(viewModel.flushBeforeStudy())
                            val sourceRevision = requireNotNull(pdfRevision)
                            check(viewModel.uiState.value.revision == sourceRevision)
                            exported = onExportPaginatedNote(viewModel.noteId, sourceRevision, comments, first, last)
                            exportedRevision = sourceRevision
                            exportDialog = false
                            pdfExportReview = false
                        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                        catch (_: Exception) { exportFailed = true }
                        finally { exporting = false }
                    }
                }, onDismiss = { if (!exporting) { pdfExportReview = false; exportFailed = false } })
            exported?.let { file ->
                com.halo.app.ui.instruments.EditorReview(stringResource(R.string.file52_output_saved), { exported = null }) {
                    Text(file.displayName)
                    com.halo.app.ui.workspace.WorkspaceExportButton(file)
                    com.halo.app.ui.workspace.WorkspaceContinueButton(file.objectId.value, file.version)
                    if (onOpenOffice != null) OutlinedButton({ exported = null; onOpenOffice(file.objectId.value) },
                        Modifier.fillMaxWidth()) { Text(uiText("Open copy")) }
                }
            }
        },
    )
}

/** A single discoverable Halo action surface; destructive actions remain explicit. */
@Composable
internal fun NoteHaloAction(
    label: String,
    glyph: HaloGlyph,
    enabled: Boolean = true,
    destructive: Boolean = false,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        // A destructive menu entry is not a runtime failure. Its confirmation
        // dialog carries the destructive semantics; red remains for real errors.
        shape = com.halo.app.ui.design.HaloShapes.card,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(
            if (destructive) 2.dp else 1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HaloIcon(glyph, contentDescription = null,
                modifier = Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface)
            Text(uiText(label), style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Toolbar and headers
// ---------------------------------------------------------------------------------------------

@Composable
internal fun EditorToolbar(
    state: NoteEditorUiState,
    canNavigateNote: Boolean,
    onToggleOutline: () -> Unit,
    onToggleFind: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    showStatus: Boolean = false,
) {
    val bar = if (showStatus) Modifier.fillMaxWidth()
        .background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.large)
        .padding(start = 12.dp, end = 4.dp) else Modifier.fillMaxWidth()
    Row(bar, horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (showStatus) {
            Text(uiText(noteSaveLabel(state)), modifier = Modifier.weight(1f),
                color = when (state.status) {
                    SaveStatus.FAILED, SaveStatus.CONFLICT -> MaterialTheme.colorScheme.error
                    SaveStatus.SAVED -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }, style = MaterialTheme.typography.labelMedium)
        }
        if (state.isEditable) {
            IconButton(onClick = onUndo, enabled = state.canChangeHistory && state.canUndo, modifier = Modifier.size(48.dp)) {
                HaloIcon(R.drawable.halo_ic_undo,
                    contentDescription = uiText("Undo"))
            }
            IconButton(onClick = onRedo, enabled = state.canChangeHistory && state.canRedo, modifier = Modifier.size(48.dp)) {
                HaloIcon(R.drawable.halo_ic_redo,
                    contentDescription = uiText("Redo"))
            }
        }
        IconButton(onClick = onToggleOutline, enabled = canNavigateNote, modifier = Modifier.size(48.dp)) {
            HaloIcon(R.drawable.halo_ic_bullet_list,
                contentDescription = uiText("Outline"))
        }
        IconButton(onClick = onToggleFind, enabled = state.canFindInDocument, modifier = Modifier.size(48.dp)) {
            HaloIcon(R.drawable.halo_ic_find_replace,
                contentDescription = if (state.canReplaceMatches) uiText("Find and replace") else uiText("Find"))
        }
    }
}

/** Exactly one mode switch, sized for touch and screen readers. Read does not reveal editing controls. */
@Composable
internal fun ModeToggle(mode: EditorMode, onModeChange: (EditorMode) -> Unit, allowSource: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        EditorMode.entries.filter { allowSource || it != EditorMode.SOURCE }.forEach { entry ->
            val active = entry == mode
            Surface(
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).selectable(
                    selected = active,
                    role = Role.RadioButton,
                    onClick = { onModeChange(entry) }
                ),
                shape = com.halo.app.ui.design.HaloShapes.control,
                color = if (active) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    contentAlignment = Alignment.Center) {
                    Text(
                        text = uiText(when (entry) {
                            EditorMode.EDIT -> "Edit"
                            EditorMode.READ -> "Read"
                            EditorMode.SOURCE -> "Plain text view"
                        }),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusBanner(
    message: String,
    container: androidx.compose.ui.graphics.Color,
    onRetry: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    onUndo: (() -> Unit)? = null,
) {
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = com.halo.app.ui.design.HaloShapes.control,
        color = container,
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            onRetry?.let { retry -> TextButton(onClick = retry) { Text(uiText("Retry")) } }
            onUndo?.let { undo -> TextButton(onClick = undo,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Undo")) } }
            onDismiss?.let { dismiss ->
                IconButton(onClick = dismiss) { HaloIcon(R.drawable.halo_ic_close, contentDescription = uiText("Dismiss")) }
            }
        }
    }
}

@Composable
private fun RecoveryBanner(preview: String, onApply: () -> Unit, onDiscard: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = com.halo.app.ui.design.HaloShapes.control,
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(uiText("Unsaved text found"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(preview.take(240), style = MaterialTheme.typography.bodySmall, maxLines = 4)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onApply) { Text(uiText("Apply")) }
                TextButton(onClick = onDiscard) { Text(uiText("Discard")) }
            }
        }
    }
}

@Composable
private fun ConflictBanner(onCompare: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = com.halo.app.ui.design.HaloShapes.control,
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(uiText("Save conflict"), style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                uiText("This note changed elsewhere. Your unsaved changes are still here."),
                style = MaterialTheme.typography.bodySmall,
            )
            TextButton(onClick = onCompare) { Text(stringResource(R.string.editor_compare_versions)) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Modes
// ---------------------------------------------------------------------------------------------

@Composable
private fun ColumnScope.EditModeView(
    state: NoteEditorUiState,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onTemplates: (() -> Unit)?,
    onNavigate: (Boolean) -> Unit,
    onFind: (Boolean) -> Unit,
    showTools: Boolean,
    viewModel: NoteEditorViewModel,
    onAddAttachment: () -> Unit,
    onImage: (NoteAttachment?) -> Unit,
    onStudio: ((String, String) -> Unit)?,
    onPickReference: () -> Unit,
    onPickExistingReference: (String) -> Unit,
    onAssist: () -> Unit,
    onStudyPassage: (String?) -> Unit,
    context: android.content.Context,
    onOpenCanvas: (String, String) -> Unit,
    onOpenComments: (String) -> Unit,
    tableEnabled: Boolean,
) {
    val enabled = state.isEditable
    val appearance = LocalNotePresentation.current
    val inkCanvasTarget = remember(state.body) { com.halo.app.data.notebook.InkSelectionStudyMaterial.canvasTarget(state.body) }
    val markers = remember(state.blocks) { noteListMarkers(state.blocks) }
    val starter = if (!showTools && onTemplates != null) state.blankStarterBlock() else null

    // Offscreen rows cannot consume a focus request until the lazy list composes them.
    // Leave the scroll position alone when the target is already on screen.
    LaunchedEffect(state.focusRequest?.token) {
        val request = state.focusRequest ?: return@LaunchedEffect
        val index = state.noteListIndex(request.blockId, showTools) ?: return@LaunchedEffect
        // A split may still be waiting for its first layout. Let a newly visible field
        // handle focus itself instead of pinning every new line to the top of the page.
        androidx.compose.runtime.withFrameNanos { }
        if (viewModel.uiState.value.focusRequest == request &&
            listState.layoutInfo.visibleItemsInfo.none { it.key == request.blockId }) {
            listState.scrollToItem(index)
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth().weight(1f)
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .7f), MaterialTheme.shapes.large)
            .notePaper(appearance.paper, MaterialTheme.colorScheme.outline.copy(alpha = .22f)),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (state.hasNoteControls(showTools)) item(key = "editor-controls") {
            Column {
    inkCanvasTarget?.let { (canvasId, selectionId) ->
        TextButton(onClick = { onOpenCanvas(canvasId, selectionId) }) {
            Text(uiText("Open original Canvas"))
        }
    }
    if (showTools) SelectionToolbar(
        state = state,
        viewModel = viewModel,
        onPickReference = onPickReference,
        onAssist = onAssist,
        onStudyPassage = {
            val selection = state.selection
            val block = selection?.let { selected -> state.blocks.firstOrNull { it.id == selected.blockId } }
            val passage = if (selection != null && block != null) {
                val range = selection.normalized(block.text.length)
                block.text.substring(range.start, range.end).trim()
            } else {
                ""
            }
            onStudyPassage(
                passage.takeIf { it.isNotBlank() }
                    ?.let { "Understand this passage of my note: ${it.take(600)}" }
            )
        },
    )

    if (showTools && viewModel.imageStudio != null) TextButton(onClick = { onImage(null) }, enabled = enabled && !state.isGenerating) { Text(uiText("Create an image")) }

    if (showTools) TextButton(onClick=viewModel::useInConversation) { Text(uiText("Use in conversation")) }
    if (showTools && state.attachments.count { it.type == "IMAGE" } == 1) {
        TextButton(onClick = { viewModel.reviewCaptureImage() }) { Text(uiText("Review image with halo")) }
    }
    if (state.attachments.isNotEmpty()) {
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            items(state.attachments, key = NoteAttachment::id) { attachment ->
                AttachmentCard(
                    attachment = attachment,
                    onOpen = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW)
                                    .setDataAndType(Uri.parse(attachment.pathOrUri), attachment.mimeType)
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            )
                        }
                    },
                    onRemove = { viewModel.removeAttachment(attachment.id) },
                    onEdit = { onImage(attachment) },
                    onStudio = onStudio?.let { open -> { open(attachment.noteId, attachment.id) } },
                )
            }
        }
    }
    state.attachmentError?.let { error ->
        Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }

    if (showTools) Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = onAddAttachment,
            enabled = enabled && !state.isAddingAttachment,
            shape = com.halo.app.ui.design.HaloShapes.control,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                HaloIcon(R.drawable.halo_ic_attach, contentDescription = uiText("Add file"), modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text(uiText("Attach"), style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.width(8.dp))
        Surface(
            onClick = onPickReference,
            enabled = enabled,
            shape = com.halo.app.ui.design.HaloShapes.control,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                HaloIcon(R.drawable.halo_ic_link, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.size(6.dp))
                Text(uiText("Insert object"), style = MaterialTheme.typography.labelMedium)
            }
        }
        Spacer(Modifier.weight(1f))
        if (state.isGenerating) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(uiText("halo is writing…"), style = MaterialTheme.typography.labelSmall)
        }
    }

            }
        }
        if (state.status == SaveStatus.LOADING) item(key = "loading") {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        item(key = "page-header") {
            NoteNavigatorShortcuts(state.blocks, onNavigate)
            NotePageFurniture(state.pageSettings, top = true)
        }
        items(state.blocks, key = NoteBlock::id) { block ->
            Column {
            NoteInlineReview(block)
            if (!block.isPendingDeletion()) {
            val table = remember(block) { block.editableTable() }
            var sourceMode by rememberSaveable(block.id) { mutableStateOf(false) }
            val focusTable = state.focusRequest?.blockId == block.id
            if (table != null && focusTable) LaunchedEffect(block.id, state.focusRequest) { sourceMode = true }
            if (table != null) {
                com.halo.app.ui.instruments.EditorStrip {
                    FilledTonalButton(onClick = { viewModel.openTable(block) }, enabled = tableEnabled) {
                        Text(stringResource(R.string.desk_edit_table))
                    }
                    TextButton(onClick = { sourceMode = !sourceMode }) { Text(if (sourceMode) uiText("Table") else "Markdown") }
                    TextButton(onClick = { viewModel.insertBlock(block.id) }, enabled = tableEnabled) {
                        Text(stringResource(R.string.desk_below_table))
                    }
                }
            }
            if (table != null && !sourceMode && !focusTable) {
                NoteInstrumentTable(table, select = if (tableEnabled) ({ cell -> viewModel.openTable(block, cell) }) else null)
            } else NoteBlockEditor(
                block = block,
                marker = markers[block.id],
                showTools = showTools,
                enabled = enabled,
                canMoveUp = block.position > 0,
                canMoveDown = block.position < state.blocks.lastIndex,
                canRemove = state.blocks.size > 1,
                focusRequest = state.focusRequest?.takeIf { it.blockId == block.id },
                onFocusHandled = viewModel::consumeFocusRequest,
                onTextChange = { viewModel.updateBlock(block.id, it) },
                currentText = { viewModel.uiState.value.blocks.firstOrNull { it.id == block.id }?.text },
                onSelectionChange = { start, end ->
                    viewModel.setSelection(DocumentSelection(block.id, start, end))
                },
                onShortcut = { event ->
                    val current = viewModel.uiState.value
                    val range = current.selection?.takeIf { it.blockId == block.id }
                    if (current.canReplaceMatches && range != null && !current.recoveryPending &&
                        !block.isPendingDeletion() && (event.isCtrlPressed || event.isMetaPressed) && !event.isAltPressed) {
                        val action: (() -> Unit)? = when (event.keyCode) {
                            android.view.KeyEvent.KEYCODE_Z -> if (event.isShiftPressed) viewModel::redo else viewModel::undo
                            android.view.KeyEvent.KEYCODE_Y -> viewModel::redo
                            android.view.KeyEvent.KEYCODE_F -> ({ onFind(event.isShiftPressed) })
                            android.view.KeyEvent.KEYCODE_O -> if (event.isShiftPressed) ({ onNavigate(false) }) else null
                            android.view.KeyEvent.KEYCODE_S -> viewModel::flush
                            android.view.KeyEvent.KEYCODE_B -> if (!range.isEmpty && block.canCleanText()) ({
                                viewModel.toggleInlineStyle(InlineStyle.BOLD)
                            }) else null
                            android.view.KeyEvent.KEYCODE_I -> if (!range.isEmpty && block.canCleanText()) ({
                                viewModel.toggleInlineStyle(InlineStyle.ITALIC)
                            }) else null
                            else -> null
                        }
                        if (action != null && event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) action()
                        action != null
                    } else false
                },
                onNewlineSplit = { offset -> viewModel.splitBlock(block.id, offset) },
                onBackspaceAtStart = { viewModel.mergeIntoPrevious(block.id) },
                onTypeChange = { viewModel.changeBlockType(block.id, it) },
                onCheckedChange = { viewModel.setBlockChecked(block.id, it) },
                onMoveUp = { viewModel.moveBlock(block.id, -1) },
                onMoveDown = { viewModel.moveBlock(block.id, 1) },
                onIndent = { viewModel.indentBlock(block.id, it) },
                onRemove = { viewModel.removeBlock(block.id) },
                onDuplicate = { viewModel.duplicateBlock(block.id) },
                onAddBelow = { viewModel.insertBlock(block.id) },
                unlinkedReference = block.id in state.unlinkedReferenceIds && com.halo.app.ui.notes.v13.NoteDrawing.target(block) == null,
                onRelink = { onPickExistingReference(block.id) },
            )
            }
            if (!block.isPendingDeletion()) LinkedNoteDrawing(block, onOpenCanvas)
            NoteAnchoredCommentMarkers(block) { onOpenComments(block.id) }
            if (starter?.id == block.id && onTemplates != null) {
                NoteWritingStarters(
                    onList = { viewModel.startList(block.id, it) },
                    onTemplates = onTemplates,
                )
            }
            }
        }
        item(key = "page-footer") { NotePageFurniture(state.pageSettings, top = false) }

    }
}

@Composable
private fun SelectionToolbar(
    state: NoteEditorUiState,
    viewModel: NoteEditorViewModel,
    onPickReference: () -> Unit,
    onAssist: () -> Unit,
    onStudyPassage: () -> Unit,
    onAttach: (() -> Unit)? = null,
) {
    var linkDialog by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = com.halo.app.ui.design.HaloShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val hasSelection = state.selection != null
        IconButton(onClick = viewModel::undo, enabled = state.canChangeHistory && state.canUndo) { HaloIcon(R.drawable.halo_ic_undo, uiText("Undo")) }
        IconButton(onClick = viewModel::redo, enabled = state.canChangeHistory && state.canRedo) { HaloIcon(R.drawable.halo_ic_redo, uiText("Redo")) }
        if (onAttach != null) IconButton(onClick = onAttach) { HaloIcon(R.drawable.halo_ic_attach, uiText("Attach")) }
        IconButton(onClick = { viewModel.toggleInlineStyle(InlineStyle.BOLD) }, enabled = hasSelection) {
            HaloIcon(R.drawable.halo_ic_bold, contentDescription = uiText("Bold"))
        }
        IconButton(onClick = { viewModel.toggleInlineStyle(InlineStyle.ITALIC) }, enabled = hasSelection) {
            HaloIcon(R.drawable.halo_ic_italic, contentDescription = uiText("Italic"))
        }
        IconButton(onClick = { viewModel.toggleInlineStyle(InlineStyle.STRIKE) }, enabled = hasSelection) {
            HaloIcon(R.drawable.halo_control_strikethrough, contentDescription = uiText("Strikethrough"))
        }
        IconButton(onClick = { linkDialog = true }, enabled = hasSelection) {
            HaloIcon(R.drawable.halo_ic_link, contentDescription = uiText("Add link"))
        }
        Spacer(Modifier.width(4.dp))
        BlockTypeQuickButtons(enabled = hasSelection) { type ->
            viewModel.convertSelectionTo(type)
        }
        Spacer(Modifier.width(4.dp))
        TextButton(onClick = onPickReference) { Text(uiText("Object")) }
        TextButton(onClick = onAssist) { Text(uiText("Ask halo")) }
        TextButton(onClick = onStudyPassage) { Text(uiText("Study")) }
    }
    }
    if (linkDialog) {
        LinkDialog(
            onConfirm = { url ->
                linkDialog = false
                viewModel.insertLink(url)
            },
            onDismiss = { linkDialog = false },
        )
    }
}

@Composable
internal fun BlockTypeQuickButtons(enabled: Boolean, onPick: (NoteBlockType) -> Unit) {
    val quick = listOf(
        NoteBlockType.HEADING, NoteBlockType.HEADING_2, NoteBlockType.HEADING_3,
        NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST, NoteBlockType.CHECKLIST,
        NoteBlockType.QUOTE, NoteBlockType.CODE,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        quick.forEach { type ->
            val label = uiText(type.label)
            val icon = when (type) {
                NoteBlockType.BULLET_LIST -> R.drawable.ic_halo_office_bullets
                NoteBlockType.CHECKLIST -> R.drawable.ic_halo_office_checklist
                NoteBlockType.CODE -> R.drawable.halo_ic_code
                else -> null
            }
            if (icon != null) {
                IconButton(onClick = { onPick(type) }, enabled = enabled, modifier = Modifier.size(48.dp)) {
                    HaloIcon(icon, label)
                }
            } else {
                TextButton(onClick = { onPick(type) }, enabled = enabled,
                    modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = label }) {
                    Text(if (type.isHeading) "H${type.headingLevel}" else label, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun LinkDialog(onConfirm: (String) -> Unit, onDismiss: () -> Unit) {
    var url by remember { mutableStateOf("https://") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(uiText("Add link")) },
        text = {
            HaloTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                label = { Text(uiText("URL")) }, kind = VoiceFieldKind.URL_ID)
        },
        confirmButton = {
            TextButton(onClick = { if (url.isNotBlank()) onConfirm(url.trim()) }) { Text(uiText("Insert")) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiText("Cancel")) } },
    )
}

@Composable
private fun ColumnScope.SourceModeEditor(state: NoteEditorUiState, viewModel: NoteEditorViewModel, onCancel: () -> Unit) {
    Column(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.background)) {
        Text(
            uiText("Markdown source. Applying converts it back into blocks."),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.sourceLossy) {
            Surface(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                shape = com.halo.app.ui.design.HaloShapes.control,
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Column(Modifier.padding(10.dp)) {
                    Text(uiText("Some syntax is not representable"), style = MaterialTheme.typography.titleSmall)
                    Text(
                        state.sourcePreservedLines.take(4).joinToString("\n").ifBlank { "Tables, math and raw HTML are kept as literal text." },
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 6,
                    )
                    Text(uiText("Applying will keep the text but normalise its formatting."), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        BasicTextField(
            value = state.sourceDraft,
            onValueChange = viewModel::updateSourceDraft,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = FontFamily.Monospace,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary),
            modifier = Modifier.fillMaxWidth().weight(1f),
        )
        HaloVoiceTextActions(text=state.sourceDraft,onText=viewModel::updateSourceDraft,
            maxChars=12000,enabled=state.status!=SaveStatus.LOADING,
            readText=state.sourceDraft, compactSpeechSetup = true, speechSetupLabel = uiText("Set up voice"))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { viewModel.applySource(force = false) }) { Text(uiText("Apply to note")) }
            TextButton(onClick = { viewModel.applySource(force = true) }) { Text(uiText("Apply anyway")) }
            TextButton(onClick = onCancel) { Text(uiText("Cancel")) }
        }
    }
}

@Composable
private fun ReadModeView(state: NoteEditorUiState, scrollState: androidx.compose.foundation.ScrollState,
    noteId: String, modifier: Modifier = Modifier, onOpenCanvas: (String, String) -> Unit,
    onNavigate: (Boolean) -> Unit, readOffsets: MutableMap<String, Int>,
    chapter: String?, chooseChapter: (String?) -> Unit, request: Boolean, consume: () -> Unit, onOpenComments: (String) -> Unit) {
    val appearance = LocalNotePresentation.current
    val markers = remember(state.blocks) { noteListMarkers(state.blocks) }
    Column(modifier.fillMaxWidth()) {
    PinnedNoteReading(state, noteId, scrollState, chapter, chooseChapter, request, consume) { onNavigate(false) }
    Column(Modifier.fillMaxWidth().weight(1f).background(MaterialTheme.colorScheme.background)
        .notePaper(appearance.paper, MaterialTheme.colorScheme.outline.copy(alpha = .22f))
        .verticalScroll(scrollState).padding(bottom = 20.dp)) {
        NoteNavigatorShortcuts(state.blocks, onNavigate)
        /*
         * MINING-P2-001 Part O: when this object was saved from a structured assistant answer, show
         * how it looked at capture time. It is a read-only view of the original presentation; the note
         * below it stays an ordinary editable document, and the payload never enters the body.
         */
        state.structuredResult?.let { presentation ->
            Column(Modifier.padding(bottom = 12.dp)) {
                Text(
                    uiText("Saved from Halo · original presentation"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                com.halo.app.interaction.StructuredPresentationRenderer(presentation = presentation)
            }
        }
        if (state.blocks.isEmpty()) {
            Text(uiText("This note is empty."), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        NotePageFurniture(state.pageSettings, top = true)
        state.blocks.forEach { block ->
            if (!block.isPendingDeletion()) {
                Column(Modifier.onPlaced { readOffsets[block.id] = it.positionInParent().y.toInt() }) {
                    ReadBlock(block, markers[block.id])
                    LinkedNoteDrawing(block, onOpenCanvas)
                }
            }
            NoteAnchoredCommentMarkers(block) { onOpenComments(block.id) }
        }
        NotePageFurniture(state.pageSettings, top = false)
    }
    }
}

@Composable
private fun ReadBlock(block: NoteBlock, marker: String?) {
    val indent = 16.dp * block.indent
    val appearance = LocalNotePresentation.current
    val body = noteParagraphStyle(appearance.textStyle(MaterialTheme.typography.bodyMedium), block.presentation)
    val styles = noteStyledRanges(block)
    when (block.type) {
        NoteBlockType.DIVIDER -> {
            Spacer(Modifier.height(6.dp))
            HorizontalDivider()
            Spacer(Modifier.height(6.dp))
        }
        NoteBlockType.CODE -> Surface(
            Modifier.fillMaxWidth().padding(start = indent, top = 4.dp, bottom = 4.dp),
            shape = com.halo.app.ui.design.HaloShapes.control,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Text(
                block.text,
                Modifier.padding(10.dp),
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = if (com.halo.app.data.workspace.WorkspaceTextFormat.fromLanguage(block.language) ==
                    com.halo.app.data.workspace.WorkspaceTextFormat.TXT) FontFamily.Default else FontFamily.Monospace),
            )
        }
        NoteBlockType.QUOTE -> Row(Modifier.padding(start = indent, top = 4.dp, bottom = 4.dp)) {
            Box(Modifier.width(3.dp).height(38.dp).background(MaterialTheme.colorScheme.primary))
            Spacer(Modifier.width(8.dp))
            Text(renderInline(block.text, MaterialTheme.colorScheme.primary, styles), Modifier.weight(1f), style = body, fontStyle = FontStyle.Italic)
        }
        NoteBlockType.REFERENCE -> Surface(
            Modifier.padding(start = indent, top = 4.dp, bottom = 4.dp)
                .heightIn(min = if (appearance.easyView) 50.dp else 0.dp),
            shape = com.halo.app.ui.design.HaloShapes.control,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                HaloSignalGlyph(kind = HaloSignalKind.FILE, size = 16.dp)
                Spacer(Modifier.width(6.dp))
                Text(
                    block.text.ifBlank { block.refObjectId.orEmpty() },
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        NoteBlockType.CHECKLIST -> Row(
            Modifier.padding(start = indent, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val checkedLabel = uiText("Checked")
            val uncheckedLabel = stringResource(R.string.notebook_unchecked)
            Checkbox(checked = block.checked, onCheckedChange = null,
                modifier = Modifier.semantics {
                    contentDescription = if (block.checked) checkedLabel else uncheckedLabel
                })
            Spacer(Modifier.width(8.dp))
            Text(renderInline(block.text, MaterialTheme.colorScheme.primary, styles), Modifier.weight(1f), style = body)
        }
        NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST -> Row(
            Modifier.padding(start = indent, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                marker.orEmpty(),
                style = body,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(8.dp))
            Text(renderInline(block.text, MaterialTheme.colorScheme.primary, styles), Modifier.weight(1f), style = body)
        }
        else -> {
            val table = remember(block) { if (block.type == NoteBlockType.PARAGRAPH) NoteTable.parse(block.text) else null }
            if (table != null) NoteInstrumentTable(table)
            else Text(
            text = renderInline(block.text.ifBlank { " " }, MaterialTheme.colorScheme.primary, styles),
            style = noteParagraphStyle(appearance.textStyle(when (block.type) {
                NoteBlockType.HEADING -> MaterialTheme.typography.headlineSmall
                NoteBlockType.HEADING_2 -> MaterialTheme.typography.titleLarge
                NoteBlockType.HEADING_3 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.bodyLarge
            }, heading = block.type.isHeading), block.presentation),
            fontWeight = if (block.type.isHeading) FontWeight.SemiBold else FontWeight.Normal,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Block editor
// ---------------------------------------------------------------------------------------------

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun NoteBlockEditor(
    block: NoteBlock,
    marker: String?,
    showTools: Boolean,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canRemove: Boolean,
    focusRequest: EditorFocusRequest?,
    onFocusHandled: (Long) -> Unit,
    onTextChange: (String) -> Unit,
    currentText: () -> String?,
    onSelectionChange: (Int, Int) -> Unit,
    onShortcut: (android.view.KeyEvent) -> Boolean,
    onNewlineSplit: (Int) -> Boolean,
    onBackspaceAtStart: () -> Unit,
    onTypeChange: (NoteBlockType) -> Unit,
    onCheckedChange: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onIndent: (Int) -> Unit,
    onRemove: () -> Unit,
    onDuplicate: () -> Unit,
    onAddBelow: () -> Unit,
    unlinkedReference: Boolean,
    onRelink: () -> Unit,
) {
    var typeMenu by remember(block.id) { mutableStateOf(false) }
    val appearance = LocalNotePresentation.current
    val focusRequester = remember(block.id) { FocusRequester() }
    val haptics = LocalHapticFeedback.current
    var fieldValue by remember(block.id) { mutableStateOf(TextFieldValue(block.text)) }
    val input = remember(block.id) { NoteFieldInputSession() }
    fun enter() {
        input.split(fieldValue) { line ->
            if (line.text != fieldValue.text) onTextChange(line.text)
            fieldValue = line
            onNewlineSplit(line.selection.end)
        }
    }

    // External updates (AI apply, undo, source conversion) replace the field content, but a local
    // edit echo must not reset the caret.
    LaunchedEffect(block.text) {
        // Lifecycle collection may deliver an older local edit after the next keystroke.
        // Only the current owner value can replace text; undo and AI edits remain authoritative.
        fieldValue = reconcileNoteField(fieldValue, block.text, currentText())
    }
    LaunchedEffect(focusRequest?.token) {
        val request = focusRequest ?: return@LaunchedEffect
        runCatching {
            val text = currentText() ?: fieldValue.text
            fieldValue = TextFieldValue(text, TextRange(request.offset.coerceIn(0, text.length), request.end.coerceIn(0, text.length)))
            focusRequester.requestFocus()
        }
        onFocusHandled(request.token)
    }

    Surface(
        modifier = Modifier.fillMaxWidth().padding(start = 16.dp * block.indent),
        shape = com.halo.app.ui.design.HaloShapes.control,
        color = when (block.type) {
            NoteBlockType.CODE -> MaterialTheme.colorScheme.surfaceVariant
            NoteBlockType.QUOTE -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.34f)
            else -> Color.Transparent
        },
        border = if (showTools || block.type in setOf(NoteBlockType.CODE, NoteBlockType.QUOTE, NoteBlockType.REFERENCE))
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f)) else null,
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (showTools) FlowRow(
                Modifier.fillMaxWidth(),
            ) {
                Box {
                    TextButton(onClick = { typeMenu = true }, enabled = enabled,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(uiText(block.type.label))
                        HaloIcon(R.drawable.ic_halo_action_down, null, Modifier.size(20.dp))
                    }
                    DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                        NoteBlockType.entries.forEach { type ->
                            DropdownMenuItem(
                                text = { Text(uiText(type.label)) },
                                onClick = {
                                    typeMenu = false
                                    onTypeChange(type)
                                },
                            )
                        }
                    }
                }
                if (block.type.isList) {
                    IconButton(onClick = { onIndent(-1) }, enabled = enabled && block.indent > 0, modifier = Modifier.size(48.dp)) {
                        HaloIcon(R.drawable.halo_control_indent_decrease, stringResource(R.string.notebook_indent_less))
                    }
                    IconButton(
                        onClick = { onIndent(1) },
                        enabled = enabled && block.indent < 3,
                        modifier = Modifier.size(48.dp),
                    ) {
                        HaloIcon(R.drawable.halo_control_indent_increase, stringResource(R.string.notebook_indent_more))
                    }
                }
                IconButton(onClick = onMoveUp, enabled = enabled && canMoveUp, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.ic_halo_action_up, contentDescription = uiText("Move block up"), modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = onMoveDown, enabled = enabled && canMoveDown, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.ic_halo_action_down, contentDescription = uiText("Move block down"), modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = onDuplicate, enabled = enabled, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.ic_halo_action_duplicate, contentDescription = uiText("Duplicate block"), modifier = Modifier.size(24.dp))
                }
                IconButton(onClick = onRemove, enabled = enabled && canRemove, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_ic_trash, contentDescription = uiText("Delete block"), modifier = Modifier.size(24.dp))
                }
            }
            if (unlinkedReference) {
                Surface(
                    Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    shape = com.halo.app.ui.design.HaloShapes.control,
                    color = MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(
                        Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            uiText("This reference has no target in the workspace."),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onRelink, enabled = enabled) { Text(uiText("Relink")) }
                    }
                }
            }
            Row(modifier = Modifier.heightIn(min = if (appearance.easyView && block.type == NoteBlockType.CHECKLIST) 50.dp else 0.dp),
                verticalAlignment = Alignment.Top) {
                if (marker != null) {
                    Text(
                        marker,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp, end = 4.dp),
                        style = appearance.textStyle(MaterialTheme.typography.bodyLarge.copy(lineHeight = 25.sp)),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (block.type == NoteBlockType.CHECKLIST) {
                    Checkbox(
                        checked = block.checked,
                        onCheckedChange = { checked ->
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onCheckedChange(checked)
                        },
                        enabled = enabled,
                    )
                }
                BasicTextField(
                    value = fieldValue,
                    onValueChange = { value ->
                        if (!input.acceptsEdits()) return@BasicTextField
                        if (block.type != NoteBlockType.CODE && fieldValue.isEnterEdit(value)) {
                            enter()
                            return@BasicTextField
                        }
                        val deletedEverythingFromStart = value.text.isEmpty() &&
                            fieldValue.text.isNotEmpty() &&
                            fieldValue.selection.start == 0 && fieldValue.selection.end == 0
                        if (deletedEverythingFromStart) {
                            onBackspaceAtStart()
                            return@BasicTextField
                        }
                        fieldValue = value
                        onTextChange(value.text)
                        onSelectionChange(value.selection.start, value.selection.end)
                    },
                    enabled = enabled,
                    visualTransformation = noteEditorTransformation(block),
                    textStyle = noteParagraphStyle(when (block.type) {
                        NoteBlockType.HEADING -> MaterialTheme.typography.headlineSmall.copy(color = MaterialTheme.colorScheme.onBackground)
                        NoteBlockType.HEADING_2 -> MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onBackground)
                        NoteBlockType.HEADING_3 -> MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onBackground)
                        NoteBlockType.CODE -> MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                            fontFamily = if (com.halo.app.data.workspace.WorkspaceTextFormat.fromLanguage(block.language) ==
                                com.halo.app.data.workspace.WorkspaceTextFormat.TXT) FontFamily.Default else FontFamily.Monospace,
                        )
                        else -> appearance.textStyle(MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onBackground,
                            lineHeight = 25.sp,
                        ))
                    }, block.presentation),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.secondary),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 8.dp)
                        .focusRequester(focusRequester)
                        .onPreviewKeyEvent { key ->
                            val event = key.nativeKeyEvent
                            if (enabled && onShortcut(event)) return@onPreviewKeyEvent true
                            if (!enabled || block.type == NoteBlockType.CODE ||
                                (event.keyCode != android.view.KeyEvent.KEYCODE_ENTER &&
                                    event.keyCode != android.view.KeyEvent.KEYCODE_NUMPAD_ENTER)
                            ) return@onPreviewKeyEvent false
                            // Handling the key before BasicTextField avoids a transient newline
                            // being committed again when the IME finishes composing on blur.
                            if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) enter()
                            true
                        }
                        .onFocusChanged { focus ->
                            input.focusChanged(focus.isFocused)
                            // Tapping an empty line doesn't fire onValueChange. Formatting
                            // and insertion should still target the line that has the caret.
                            if (focus.isFocused) onSelectionChange(fieldValue.selection.start, fieldValue.selection.end)
                        },
                    decorationBox = { inner ->
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                            if (block.text.isEmpty()) {
                                Text(
                                    if (com.halo.app.data.workspace.WorkspaceTextFormat.fromLanguage(block.language) != null)
                                        stringResource(R.string.file52_document_text) else uiText(placeholderFor(block.type)),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        }
                    },
                )
            }
            if (showTools && (appearance.dictation || appearance.readBack)) {
                HaloVoiceTextActions(text=block.text,onText=onTextChange,
                    enabled=enabled,readText=block.text.takeIf { appearance.readBack },maxChars=12000,
                    allowDictation = appearance.dictation, compactSpeechSetup = true, speechSetupLabel = uiText("Set up voice"),
                    appendSeparator=" ")
            }
            if (showTools) Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onAddBelow, enabled = enabled) {
                    HaloIcon(R.drawable.halo_ic_add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(6.dp))
                    Text(uiText("Add block"))
                }
            }
        }
    }
}

private fun placeholderFor(type: NoteBlockType): String = when (type) {
    NoteBlockType.HEADING -> "Heading"
    NoteBlockType.HEADING_2 -> "Section"
    NoteBlockType.HEADING_3 -> "Sub-section"
    NoteBlockType.CHECKLIST -> "To-do"
    NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST -> "List item"
    NoteBlockType.QUOTE -> "Quote"
    NoteBlockType.CODE -> "Code"
    NoteBlockType.REFERENCE -> "Reference"
    NoteBlockType.DIVIDER -> "—"
    NoteBlockType.PARAGRAPH -> "Write something…"
}

// ---------------------------------------------------------------------------------------------
// Attachments and pickers
// ---------------------------------------------------------------------------------------------

@Composable
private fun AttachmentCard(attachment: NoteAttachment, onOpen: () -> Unit, onRemove: () -> Unit, onEdit: () -> Unit, onStudio: (() -> Unit)?) {
    Surface(
        modifier = Modifier.width(if (attachment.type == "IMAGE") 248.dp else 220.dp),
        shape = com.halo.app.ui.design.HaloShapes.control,
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column {
            if (attachment.type == "IMAGE") {
                AttachmentImage(attachment)
            }
            if (attachment.type == "IMAGE") {
                onStudio?.let { open -> TextButton(onClick = open) { Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.studio_open_in)) } }
                TextButton(onClick = onEdit) { Text(uiText("Edit with AI")) }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HaloIcon(R.drawable.ic_halo_type_file, contentDescription = null, modifier = Modifier.size(32.dp))
                    Column(Modifier.weight(1f)) {
                        Text(attachment.displayName ?: "Attached file", style = MaterialTheme.typography.titleSmall, maxLines = 2)
                        Text(
                            attachment.mimeType.substringAfterLast('/').uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    attachment.displayName ?: uiText("Attachment"),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onRemove, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_ic_trash, contentDescription = uiText("Remove attachment"), modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable
private fun AttachmentImage(attachment: NoteAttachment) {
    com.halo.app.ui.workspace.WorkspaceAttachmentPreview(attachment,
        Modifier.fillMaxWidth().height(170.dp))
}


// ---------------------------------------------------------------------------------------------
// Status bar and helpers
// ---------------------------------------------------------------------------------------------

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun noteSaveLabel(state: NoteEditorUiState): String = when (state.status) {
        SaveStatus.LOADING -> "Loading…"
        SaveStatus.SAVING -> stringResource(if (state.draftKept) R.string.work_draft_kept else R.string.work_editing)
        SaveStatus.SAVED -> stringResource(if (state.sourceDirty) R.string.work_draft_kept else R.string.brand_note_saved_on_phone)
        SaveStatus.CONFLICT -> uiText("Conflict")
        SaveStatus.FAILED -> "Could not save"
        SaveStatus.MISSING -> "Unavailable"
        SaveStatus.TRASHED -> "In trash — editing disabled"
    }

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun EditorStatusBar(state: NoteEditorUiState) {
    val motion = com.halo.app.ui.instruments.HaloInstrumentMotion.level()
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.animation.Crossfade(state.status,
            animationSpec = com.halo.app.ui.instruments.HaloInstrumentMotion.spec(160, motion), label = "Note save status") { status ->
            val label = noteSaveLabel(state.copy(status = status))
            val color = when (status) {
                SaveStatus.LOADING -> MaterialTheme.colorScheme.onSurfaceVariant
                SaveStatus.SAVING -> MaterialTheme.colorScheme.primary
                SaveStatus.SAVED -> MaterialTheme.colorScheme.tertiary
                SaveStatus.CONFLICT, SaveStatus.FAILED, SaveStatus.MISSING, SaveStatus.TRASHED -> MaterialTheme.colorScheme.error
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (status == SaveStatus.SAVED) HaloIcon(HaloGlyph.LOCAL, null, Modifier.size(18.dp), tint = color)
                else Box(Modifier.size(8.dp).background(color, RoundedCornerShape(3.dp)))
                Text(uiText(label), style = MaterialTheme.typography.labelMedium, color = color,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        Text(
            pluralStringResource(R.plurals.note_word_count, state.wordCount, state.wordCount),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MissingNoteState(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(onClick = onBack, shape = com.halo.app.ui.design.HaloShapes.card, color = MaterialTheme.colorScheme.tertiaryContainer) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(uiText("Note unavailable"), style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(6.dp))
                Text(uiText("This note was deleted or is no longer available. Tap to return."),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Minimal inline markdown renderer for the block surface. */
@Composable
private fun renderInline(text: String, linkColor: androidx.compose.ui.graphics.Color,
    ranges: List<AnnotatedString.Range<SpanStyle>> = emptyList()): AnnotatedString {
    val highlight = MaterialTheme.colorScheme.tertiaryContainer
    return buildAnnotatedString {
        fun appendStyled(from: Int, to: Int) {
            val offset = length
            append(text.substring(from, to))
            ranges.forEach { range ->
                val first = maxOf(range.start, from)
                val last = minOf(range.end, to)
                if (first < last) addStyle(range.item, offset + first - from, offset + last - from)
            }
        }
        var index = 0
        while (index < text.length) {
            when {
                text.startsWith("**", index) -> {
                    val end = text.indexOf("**", index + 2)
                    if (end > index) {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { appendStyled(index + 2, end) }
                        index = end + 2
                    } else {
                        appendStyled(index, index + 1); index++
                    }
                }
                text.startsWith("==", index) -> {
                    val end = text.indexOf("==", index + 2)
                    if (end > index + 2) {
                        withStyle(SpanStyle(background = highlight)) { appendStyled(index + 2, end) }
                        index = end + 2
                    } else {
                        appendStyled(index, index + 1)
                        index++
                    }
                }
                text.startsWith("~~", index) -> {
                    val end = text.indexOf("~~", index + 2)
                    if (end > index) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                            appendStyled(index + 2, end)
                        }
                        index = end + 2
                    } else {
                        appendStyled(index, index + 1); index++
                    }
                }
                text.startsWith("<u>", index) -> {
                    val end = text.indexOf("</u>", index + 3)
                    if (end >= index + 3) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) {
                            appendStyled(index + 3, end)
                        }
                        index = end + 4
                    } else {
                        appendStyled(index, index + 1); index++
                    }
                }
                text[index] == '`' -> {
                    val end = text.indexOf('`', index + 1)
                    if (end > index) {
                        withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { appendStyled(index + 1, end) }
                        index = end + 1
                    } else {
                        appendStyled(index, index + 1); index++
                    }
                }
                text[index] == '*' -> {
                    val end = text.indexOf('*', index + 1)
                    if (end > index) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { appendStyled(index + 1, end) }
                        index = end + 1
                    } else {
                        appendStyled(index, index + 1); index++
                    }
                }
                text[index] == '[' -> {
                    val labelEnd = text.indexOf("](", index)
                    val urlEnd = if (labelEnd > index) text.indexOf(')', labelEnd) else -1
                    if (labelEnd > index && urlEnd > labelEnd) {
                        withStyle(SpanStyle(color = linkColor)) {
                            appendStyled(index + 1, labelEnd)
                        }
                        index = urlEnd + 1
                    } else {
                        appendStyled(index, index + 1); index++
                    }
                }
                else -> {
                    var end = index + 1
                    while (end < text.length && text[end] !in "*=~<`[") end++
                    appendStyled(index, end)
                    index = end
                }
            }
        }
    }
}


/** NB02: the six daily editing actions remain above the keyboard. */
@Composable
private fun NoteFocusDock(state: NoteEditorUiState, viewModel: NoteEditorViewModel,
    onAdd: () -> Unit, onHalo: () -> Unit, onExport: (() -> Unit)? = null, dictation: Boolean = true) {
    Surface(shape = com.halo.app.ui.design.HaloShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Zone5ActionButton(uiText("Undo"), "action_undo", state.canChangeHistory && state.canUndo, onClick = viewModel::undo)
            Zone5ActionButton(uiText("Redo"), "action_redo", state.canChangeHistory && state.canRedo, onClick = viewModel::redo)
            onExport?.let { export -> Zone5ActionButton(uiText("Export"), "action_export",
                state.status == SaveStatus.SAVED && !state.isGenerating, onClick = export) }
            val literal = state.blocks.singleOrNull()?.let { com.halo.app.data.workspace.WorkspaceTextFormat.fromLanguage(it.language) } != null
            if (!literal) {
            ToolZoneHeaderAction("page.note.insert") { NoteBlockAddMenu(onBlock = { type ->
                viewModel.insertBlock(state.selection?.blockId ?: state.blocks.lastOrNull()?.id, type)
            }, onAttachment = onAdd) }
            TextButton(onClick = { viewModel.toggleInlineStyle(InlineStyle.BOLD) }, enabled = state.selection != null,
                modifier = Modifier.heightIn(min = 48.dp)) {
                HaloIcon(R.drawable.halo_ic_bold, null, Modifier.size(24.dp)); Spacer(Modifier.width(8.dp)); Text(uiText("Bold"))
            }
            Zone5ActionButton(uiText("List"), "office_bullets", state.selection != null) { viewModel.convertSelectionTo(NoteBlockType.BULLET_LIST) }
            }
            if (dictation) HaloVoiceTextActions(text = "", onText = viewModel::addDictatedParagraph,
                enabled = !state.isGenerating, maxChars = 12000,
                allowLongDictation = true, guideDictation = true, teachNoteDictation = true,
                fieldContent = { control -> control() })
            Zone5ActionButton(uiText("Ask halo"), "cognition_think", onClick = onHalo)
        }
    }
}

/** Existing document commands own insertion; opening the menu never mutates the note. */
@Composable
internal fun NoteBlockAddMenu(onBlock: (NoteBlockType) -> Unit, onAttachment: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = uiText("Add block")
    Box {
        IconButton(onClick = { expanded = true }) {
            Box(Modifier.semantics { contentDescription = label }) { Zone5Icon("action_add", HaloGlyph.NOTE, Modifier.size(24.dp)) }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            listOf(NoteBlockType.PARAGRAPH, NoteBlockType.HEADING, NoteBlockType.BULLET_LIST,
                NoteBlockType.NUMBERED_LIST, NoteBlockType.CHECKLIST, NoteBlockType.QUOTE,
                NoteBlockType.CODE, NoteBlockType.DIVIDER).forEach { type ->
                DropdownMenuItem(text = { Text(uiText(type.label)) }, onClick = {
                    expanded = false
                    onBlock(type)
                })
            }
            DropdownMenuItem(text = { Text(uiText("Attach")) }, onClick = {
                expanded = false
                onAttachment()
            })
        }
    }
}
