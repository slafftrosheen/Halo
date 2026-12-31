package com.halo.app.ui.workspace

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.*
import com.halo.app.data.studio.studioProjectType
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.screens.notebook.*
import com.halo.app.ui.zone5.Zone5InstrumentHeading
import com.halo.app.ui.zone5.Zone5ActionButton
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.language.uiText

private data class FileToolImageSelection(val minimum: Int, val sources: List<WorkspaceFile>)

/** Progressive manual controls onto the same use cases and expected revisions as the file action contract. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun WorkspaceFileToolsScreen(model: WorkspaceFileToolsViewModel, onBack: () -> Unit,
    onOpenNote: (String) -> Unit, onOpenFile: (String) -> Unit, onOpenStudio: (WorkspaceFileVersion?) -> Unit,
    onStudy: (String) -> Unit, onOpenSheets: (String, String) -> Unit, onAttach: (WorkspaceFileToolsObject) -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val objects by model.objects.collectAsStateWithLifecycle()
    val files by model.files.collectAsStateWithLifecycle()
    val library by model.libraryStatus.collectAsStateWithLifecycle()
    val active = objects.mapTo(HashSet()) { it.id.value }
    val availableImages = files.filter { it.objectId.value in active && it.studioProjectType() == null && it.mimeType.startsWith("image/") && it.version != null &&
        it.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL) }.take(100)
    val selected = state.selected
    val busy = state.busy
    val enabled = !busy && !state.loading
    var libraryQuery by rememberSaveable { mutableStateOf("") }
    var fileFilter by rememberSaveable { mutableStateOf(FileWorkspaceFilter.ALL) }
    var byName by rememberSaveable { mutableStateOf(false) }
    val locale = LocalConfiguration.current.locales[0]
    val sheetIds by model.sheetIds.collectAsStateWithLifecycle()
    val index = remember(objects, files, sheetIds) { fileWorkspaceIndex(objects, files, sheetIds) }
    val matches = remember(index, libraryQuery, fileFilter, byName, locale) {
        fileWorkspaceMatches(index, libraryQuery, fileFilter, byName, locale)
    }
    val libraryList = rememberLazyListState()
    val detailList = rememberLazyListState()
    LaunchedEffect(selected?.id, state.error, state.cancelled) {
        if (selected != null || state.error || state.cancelled) detailList.scrollToItem(0)
    }
    var creating by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf<FileToolImageSelection?>(null) }
    var pdfEdit by model.pdfEdit
    var videoEdit by model.videoEdit
    var imageEdit by model.photoEdit
    var collage by remember { mutableStateOf<List<WorkspaceFile>?>(null) }
    var extracting by model.extracting
    var table by remember(selected?.id) { mutableStateOf(false) }
    var ink by model.inkEdit
    var moreFormats by remember { mutableStateOf(false) }
    var exportSource by remember { mutableStateOf<WorkspaceFileToolsObject?>(null) }
    var pendingEditor by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val batchTitle = stringResource(R.string.file52_batch_receipt)
    val annotationTitle = stringResource(R.string.file52_annotation_name)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(model::importFile) }
    val importFile = { picker.launch(arrayOf("text/*", "image/*", "video/*", "application/pdf", "application/zip", "application/octet-stream")) }
    val shellOwnsOrb = com.halo.app.ui.presence.LocalShellHaloOrb.current
    val sourceAvailable = state.file?.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)
    val canExport = enabled && selected != null && when (selected.kind) {
        WorkspaceFileToolsKind.NOTE -> true
        WorkspaceFileToolsKind.TEXT_DOCUMENT -> state.text != null
        WorkspaceFileToolsKind.FILE -> sourceAvailable && state.file?.let {
            it.objectId.value == selected.id && it.version == selected.version &&
                (it.studioProjectType() == null && it.mimeType.startsWith("image/") || it.mimeType == "application/pdf" || it.mimeType in videoTypes)
        } == true
        WorkspaceFileToolsKind.PDF_ANNOTATIONS -> sourceAvailable && state.annotations != null && state.file?.version == state.annotations?.source?.version
        WorkspaceFileToolsKind.BATCH_RECEIPT -> false
    }
    val openExport: () -> Unit = {
        if (canExport && selected != null) when (selected.kind) {
            WorkspaceFileToolsKind.FILE -> state.file?.let { file ->
                when {
                    file.mimeType == "application/pdf" -> model.reviewPdf(file)
                    file.mimeType in videoTypes -> model.reviewVideo(file)
                    else -> imageEdit = FileToolImageEdit(listOf(file), false)
                }
            }
            else -> exportSource = selected
        }
    }
    var sourceToolsOpen by remember(selected?.id) { mutableStateOf(false) }
    val sourceActions: @Composable (WorkspaceFileToolsObject) -> Unit = { source ->
        Text(stringResource(R.string.zone5_group_add), style = MaterialTheme.typography.titleSmall)
FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { onAttach(source) }, enabled = !busy) { Text(stringResource(R.string.file52_attach_canvas)) }
                        if (source.kind != WorkspaceFileToolsKind.BATCH_RECEIPT) TextButton(onClick = {
                            if (source.kind == WorkspaceFileToolsKind.PDF_ANNOTATIONS) state.annotations?.source?.objectId?.let(onStudy) else onStudy(source.id)
                        }, enabled = !busy && (source.kind != WorkspaceFileToolsKind.PDF_ANNOTATIONS || state.annotations != null)) { Text(stringResource(R.string.file52_attach_study)) }
                    }
        com.halo.app.ui.workspace.WorkspaceContinueButton(source.id,
            if (source.kind == WorkspaceFileToolsKind.FILE) source.version else null, enabled = !busy)
        HorizontalDivider()
        Text(stringResource(R.string.zone5_group_edit), style = MaterialTheme.typography.titleSmall)
        when (source.kind) {
            WorkspaceFileToolsKind.TEXT_DOCUMENT -> state.text?.let { document ->
FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onOpenNote(document.id) }, enabled = !busy) { Text(stringResource(R.string.file52_edit_text)) }
                            if (document.format == WorkspaceTextFormat.CSV) OutlinedButton(onClick = { table = true }, enabled = !busy) { Text(stringResource(R.string.file52_edit_table)) }
                            TextButton(onClick = { model.exportText(source, document.format) }, enabled = !busy) { Text(stringResource(when (document.format) {
                                WorkspaceTextFormat.TXT -> R.string.file52_export_txt; WorkspaceTextFormat.MARKDOWN -> R.string.file52_export_md; WorkspaceTextFormat.CSV -> R.string.file52_export_csv
                            })) }
                            TextButton(onClick = { model.undoText(document) }, enabled = !busy && state.textHistory.canUndo) { Text(stringResource(R.string.file52_undo)) }
                            TextButton(onClick = { model.redoText(document) }, enabled = !busy && state.textHistory.canRedo) { Text(stringResource(R.string.file52_redo)) }
                        }
            }
            WorkspaceFileToolsKind.NOTE -> {
FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onOpenNote(source.id) }, enabled = !busy) { Text(stringResource(R.string.file52_edit_text)) }
                            TextButton(onClick = { model.exportText(source, WorkspaceTextFormat.TXT) }, enabled = !busy) { Text(stringResource(R.string.file52_export_txt)) }
                            TextButton(onClick = { model.exportText(source, WorkspaceTextFormat.MARKDOWN) }, enabled = !busy) { Text(stringResource(R.string.file52_export_md)) }
                        }
            }
            WorkspaceFileToolsKind.FILE -> state.file?.let { file ->
                val available = file.objectId.value == source.id && file.version == source.version &&
                    file.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)
FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onOpenFile(file.objectId.value) }, enabled = !busy) { Text(stringResource(R.string.file52_open_original)) }
                            if (WorkspaceTextFormat.fromFile(file.displayName, file.mimeType) != null) Button(onClick = { model.importText(file) }, enabled = !busy && available) { Text(stringResource(R.string.file52_edit_text)) }
                            else if (file.studioProjectType() != null) {
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    if (file.ownership != ContentOwnership.HALO_OWNED)
                                        Text(stringResource(R.string.desk_source_keep), style = MaterialTheme.typography.bodySmall)
                                    Button(onClick = {
                                        sourceToolsOpen = false
                                        model.openStudioSource(file, onOpenStudio)
                                    }, enabled = !busy && available && file.version != null, modifier = Modifier.heightIn(min = 48.dp)) {
                                        Text(stringResource(R.string.desk_open_as_project))
                                    }
                                }
                            } else if (file.mimeType.startsWith("image/")) {
                                Button(onClick = { imageEdit = FileToolImageEdit(listOf(file), false) }, enabled = !busy && available) { Text(stringResource(R.string.file52_convert_image)) }
                                TextButton(onClick = { model.openStudioSource(file, onOpenStudio) }, enabled = !busy && available) { Text(stringResource(R.string.file52_create_image)) }
                            } else if (file.mimeType in videoTypes) {
                                Button(onClick = { sourceToolsOpen = false; model.reviewVideo(file) }, enabled = !busy && available) {
                                    Text(stringResource(R.string.editor_video_trim))
                                }
                            } else if (file.mimeType == "application/pdf") {
                                Button(onClick = { sourceToolsOpen = false; model.reviewPdf(file) }, enabled = !busy && available) {
                    Text(stringResource(R.string.editor_pdf_make))
                }
                OutlinedButton(onClick = { sourceToolsOpen = false; extracting = file }, enabled = !busy && available) { Text(stringResource(R.string.file52_pdf_extract)) }
                                TextButton(onClick = { model.createAnnotations(file, (file.displayName.take(80) + " · " + annotationTitle).take(120)) }, enabled = !busy && available) { Text(stringResource(R.string.file52_annotate_pdf)) }
                            } else Text(stringResource(R.string.file52_unsupported), style = MaterialTheme.typography.bodySmall)
                        }
            }
            WorkspaceFileToolsKind.PDF_ANNOTATIONS -> state.annotations?.let { note ->
                val file = state.file
                val recovered = state.recovery
                val stale = recovered != null && recovered.baseRevision != note.revision
FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                runCatching {
                                    val draft = recovered?.takeIf { it.baseRevision == note.revision }?.blocks?.singleOrNull()?.let { block ->
                                    require(block.id == note.block.id && block.language == WorkspaceFileAnnotations.LANGUAGE)
                                    val marks = CanvasFileMarkupCodec.decode(block.text)
                                    require(CanvasFileMarkupCodec.merge(marks.title, marks.pages) == block.text)
                                    CanvasDrawingDraft(null, "annotation", note.block.text,
                                        pages = (note.markup.pages.keys + marks.pages.keys).associateWith { marks.pages[it].orEmpty() }, fileVersion = note.source.version)
                                }
                                    FileToolInkEdit(note, requireNotNull(file), draft)
                                }.onSuccess { ink = it }.onFailure { model.reportError() }
                            }, enabled = !busy && file != null && !stale) { Text(stringResource(R.string.file52_annotate)) }
                            TextButton(onClick = { onOpenFile(note.source.objectId) }, enabled = !busy) { Text(stringResource(R.string.file52_open_original)) }
                            if (stale) TextButton(onClick = { onOpenNote(note.id) }, enabled = !busy) { Text(stringResource(R.string.file52_open_editor)) }
                            for (page in note.markup.pages.keys.sorted().ifEmpty { listOf(1) }) TextButton(onClick = { model.exportAnnotation(note, page) }, enabled = !busy && file != null) {
                                Text(stringResource(R.string.file52_export_page, page))
                            }
                        }
            }
            WorkspaceFileToolsKind.BATCH_RECEIPT -> Unit
        }
    }
    val imageActions: @Composable () -> Unit = {
FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { choosing = FileToolImageSelection(1, availableImages.toList()) }, enabled = !busy && availableImages.isNotEmpty()) { Text(stringResource(R.string.file52_image_batch)) }
                    OutlinedButton(onClick = { choosing = FileToolImageSelection(2, availableImages.toList()) }, enabled = !busy && availableImages.size >= 2) { Text(stringResource(R.string.file52_collage)) }
                }
    }
    val pageOwner = com.halo.app.ui.presence.ShellPageOwner("file_tools", selected?.id,
        "${selected?.version}:${state.file?.version}:${state.text?.revision}:${state.annotations?.revision}",
        canonicalSourceVersion = selected?.takeIf { it.kind == WorkspaceFileToolsKind.FILE }?.version,
        helpDescription = stringResource(R.string.zone5_help_files_description),
        guidanceBlocked = busy || state.loading || state.error || creating || sourceToolsOpen || choosing != null || imageEdit != null || videoEdit != null ||
            collage != null || extracting != null || pdfEdit != null || table || ink != null || exportSource != null,
        completedGuideIds = if (selected != null && !state.loading && !state.error) setOf("notes-open.v1") else emptySet(),
        helpSteps = listOf(com.halo.app.ui.presence.ShellGuideStep("notes-open.v1", "page.office.open", stringResource(R.string.zone5_guide_office), selected != null && !state.loading && !state.error)),
        nextStep = if (selected == null && !busy && !state.loading && !state.error && !creating && !sourceToolsOpen)
            com.halo.app.ui.presence.ShellNextStep("notes-open.v1", "page.office.open", stringResource(R.string.zone5_guide_office)) else null,
        canonicalToolIds = listOf("halo_file_tool_capabilities", "halo_get_file_metadata", "halo_text_get", "halo_text_export", "halo_pdf_annotation_get"),
        defaultDisabledActionReason = stringResource(R.string.action_wait),
        disabledActionReasons = mapOf(
            "page.office.study" to stringResource(if (busy) R.string.action_wait else R.string.action_source_unavailable),
            "page.office.export" to stringResource(when {
                busy -> R.string.action_wait
                state.loading -> R.string.action_loading
                selected == null -> R.string.zone5_select_export
                selected.kind in setOf(WorkspaceFileToolsKind.FILE, WorkspaceFileToolsKind.PDF_ANNOTATIONS) && !sourceAvailable -> R.string.action_source_unavailable
                selected.kind == WorkspaceFileToolsKind.PDF_ANNOTATIONS && state.annotations == null -> R.string.action_source_unavailable
                selected.kind == WorkspaceFileToolsKind.PDF_ANNOTATIONS && state.file?.version != state.annotations?.source?.version -> R.string.action_source_changed
                selected.kind == WorkspaceFileToolsKind.TEXT_DOCUMENT && state.text == null -> R.string.action_source_unavailable
                selected.kind == WorkspaceFileToolsKind.FILE && state.file?.mimeType?.startsWith("text/") == true -> R.string.zone5_edit_text_first
                else -> R.string.zone5_select_export
            })))
    com.halo.app.ui.presence.BindShellPageActions(pageOwner, buildList {
        add(com.halo.app.ui.presence.ShellPageAction("page.office.new", stringResource(R.string.file52_new_document), com.halo.app.ui.icons.HaloGlyph.NOTE, enabled) { creating = true })
        add(com.halo.app.ui.presence.ShellPageAction("page.office.open", stringResource(R.string.file52_open_file), com.halo.app.ui.icons.HaloGlyph.FILE, enabled, importFile))
        add(com.halo.app.ui.presence.ShellPageAction("page.office.export", uiText("Export"), HaloGlyph.FILE, canExport, openExport))
        add(com.halo.app.ui.presence.ShellPageAction("page.office.graphics", stringResource(R.string.file52_create_image), com.halo.app.ui.icons.HaloGlyph.APPEARANCE, !busy) { onOpenStudio(null) })
        add(com.halo.app.ui.presence.ShellPageAction("page.office.tools", uiText("More tools"), HaloGlyph.TOOL, enabled) { sourceToolsOpen = true })
        if (selected != null) {
            if (selected.kind in setOf(WorkspaceFileToolsKind.NOTE, WorkspaceFileToolsKind.TEXT_DOCUMENT))
                add(com.halo.app.ui.presence.ShellPageAction("page.office.edit", stringResource(R.string.file52_edit_text), HaloGlyph.NOTE, !busy) { onOpenNote(selected.id) })
            if (selected.kind != WorkspaceFileToolsKind.BATCH_RECEIPT) add(com.halo.app.ui.presence.ShellPageAction(
                "page.office.study", stringResource(R.string.file52_attach_study), com.halo.app.ui.icons.HaloGlyph.QUESTION,
                !busy && (selected.kind != WorkspaceFileToolsKind.PDF_ANNOTATIONS || state.annotations != null)) {
                onStudy(if (selected.kind == WorkspaceFileToolsKind.PDF_ANNOTATIONS) requireNotNull(state.annotations).source.objectId else selected.id)
            })
            add(com.halo.app.ui.presence.ShellPageAction("page.office.attach", stringResource(R.string.file52_attach_canvas), com.halo.app.ui.icons.HaloGlyph.FILE, !busy) { onAttach(selected) })
        }
    })
    if (shellOwnsOrb) com.halo.app.ui.presence.BindShellUtilityBand(pageOwner) {
        com.halo.app.ui.screens.notebook.ToolZoneHeader(selected?.title ?: stringResource(R.string.zone5_tool_notes),
            onBack = { if (selected != null) model.closeSelection() else onBack() }, enabled = !busy)
    }
    BackHandler(enabled = selected != null && !busy) { model.closeSelection() }
    BackHandler(enabled = busy) { }
    // A source change dismisses its old preview; it never grants a fresh version to an in-progress edit.
    LaunchedEffect(state.file?.objectId, state.file?.version, state.file?.uri, state.annotations?.source, state.error, busy) {
        if (busy) return@LaunchedEffect
        val current = ink
        if (current != null && (state.file?.objectId != current.file.objectId || state.file?.version != current.file.version || state.file?.uri != current.file.uri)) ink = null
        val edit = imageEdit
        if (edit != null && !edit.batch && (edit.sources.single().objectId != state.file?.objectId ||
            edit.sources.single().version != state.file?.version || edit.sources.single().uri != state.file?.uri)) imageEdit = null
    }
    LaunchedEffect(files, objects) {
        fun stale(sources: List<WorkspaceFile>) = sources.any { source ->
            source.objectId.value !in active || files.none { it.objectId == source.objectId && it.version == source.version &&
                it.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL) }
        }
        if (imageEdit?.let { it.batch && stale(it.sources) } == true) imageEdit = null
        if (collage?.let(::stale) == true) collage = null
    }
    LaunchedEffect(selected?.id, selected?.kind, pendingEditor, busy, state.loading, state.error, state.cancelled) {
        val id = pendingEditor
        if (id != null && enabled && !state.error && !state.cancelled && selected?.id == id) {
            pendingEditor = null
            if (fileWorkspaceStep(state) == FileWorkspaceStep.TABLE) {
                model.closeSelection()
                onOpenSheets(id, selected.version)
            } else if (selected.kind in setOf(WorkspaceFileToolsKind.NOTE, WorkspaceFileToolsKind.TEXT_DOCUMENT) &&
                state.text?.format != WorkspaceTextFormat.CSV) {
                model.closeSelection()
                onOpenNote(id)
            }
        } else if (!busy && (state.error || state.cancelled)) pendingEditor = null
    }
    LaunchedEffect(selected?.id, selected?.version) { sourceToolsOpen = false }
    if (sourceToolsOpen) ModalBottomSheet(onDismissRequest = { sourceToolsOpen = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(uiText("More tools"), style = MaterialTheme.typography.titleLarge)
            selected?.let { sourceActions(it) }
            HorizontalDivider()
            Text(stringResource(R.string.file52_choose_images), style = MaterialTheme.typography.titleSmall)
            imageActions()
            if (availableImages.isEmpty()) Text(stringResource(R.string.file_flow_import_hint),
                style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { sourceToolsOpen = false; onOpenStudio(null) }, enabled = enabled) {
                Text(stringResource(R.string.file52_create_image))
            }
        }
    }
    Scaffold(containerColor = com.halo.app.ui.theme.haloWorkspaceBackground(), topBar = {
        if (!shellOwnsOrb) TopAppBar(title = { Text(stringResource(R.string.file52_title)) }, navigationIcon = {
            IconButton(onClick = { if (selected != null) model.closeSelection() else onBack() }, enabled = !busy) {
                HaloIcon(R.drawable.ic_halo_action_back, stringResource(R.string.file52_back))
            }
        })
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).testTag("file-tools-content"),
            state = if (selected != null || state.loading || state.error || state.cancelled) detailList else libraryList,
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                if (shellOwnsOrb) Zone5InstrumentHeading(stringResource(R.string.zone5_tool_notes), "tool_notes", selected?.title,
                    state = if (selected == null) stringResource(R.string.zone5_office_kinds) else stringResource(R.string.file52_local_scope))
                if (!shellOwnsOrb) Text(stringResource(R.string.file52_local_scope), style = MaterialTheme.typography.bodyMedium)
            }
            if (selected == null && !state.loading) item("start") {
                FileWorkspaceStart(enabled, onNew = { creating = true }, onImport = importFile, onTools = { sourceToolsOpen = true })
            }
            if (busy) item {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.file52_busy))
                TextButton(onClick = model::cancelOperation) { Text(stringResource(R.string.file52_cancel_operation)) }
            }
            if (state.loading) item { CircularProgressIndicator() }
            if (state.error || state.cancelled) item {
                Text(fileToolFailureText(state), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = MaterialTheme.colorScheme.error)
                if (state.failure?.operation == FileToolOperation.OPEN && state.failure?.interrupted == false) {
                    model.selectedObjectId?.let { id ->
                        TextButton(onClick = { pendingEditor = null; model.open(id) }, enabled = enabled) {
                            Text(stringResource(R.string.file_flow_retry))
                        }
                    }
                }
                model.selectedObjectId?.takeIf { id -> objects.any { it.id.value == id && it.type == WorkspaceObjectType.NOTE } }?.let { id ->
                    TextButton(onClick = { onOpenNote(id) }, enabled = !busy) { Text(stringResource(R.string.file52_open_editor)) }
                }
                model.selectedObjectId?.takeIf { id -> objects.any { it.id.value == id && it.type == WorkspaceObjectType.FILE } }?.let { id ->
                    TextButton(onClick = { onOpenFile(id) }, enabled = !busy) { Text(stringResource(R.string.file52_open_original)) }
                }
                TextButton(onClick = model::dismissError, enabled = !busy) { Text(stringResource(R.string.file52_close)) }
            }
            selected?.let { source ->
                item("selection") {
                    if (!shellOwnsOrb) Text(source.title, style = MaterialTheme.typography.headlineSmall)
                    val next = fileWorkspaceStep(state)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (next != null) Button(enabled = enabled, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                            when (next) {
                                FileWorkspaceStep.EDIT -> onOpenNote(source.id)
                                FileWorkspaceStep.TABLE -> onOpenSheets(source.id, source.version)
                                FileWorkspaceStep.COPY -> state.file?.let(model::importText)
                                FileWorkspaceStep.IMAGE, FileWorkspaceStep.PDF, FileWorkspaceStep.VIDEO -> openExport()
                                FileWorkspaceStep.OPEN -> onOpenFile(source.id)
                            }
                        }) { Text(stringResource(next.label)) }
                        if (source.kind == WorkspaceFileToolsKind.FILE && next != FileWorkspaceStep.OPEN) {
                            OutlinedButton(onClick = { onOpenFile(source.id) }, enabled = enabled,
                                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.file_flow_open)) }
                        }
                        if (canExport && source.kind != WorkspaceFileToolsKind.FILE) {
                            OutlinedButton(onClick = openExport, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(stringResource(R.string.file_flow_export))
                            }
                        }
                        TextButton(onClick = { sourceToolsOpen = true }, enabled = enabled,
                            modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.file_flow_more)) }
                        TextButton(onClick = model::closeSelection, enabled = !busy,
                            modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.file_flow_back)) }
                    }
                }
                when (source.kind) {
                    WorkspaceFileToolsKind.TEXT_DOCUMENT -> state.text?.let { document -> item {
                        Text(fileToolFormatName(document.format), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(if (document.format == WorkspaceTextFormat.CSV) R.string.file52_csv_help else R.string.file52_text_help), style = MaterialTheme.typography.bodySmall)
                        com.halo.app.cross.TextDeskButton(document.text)
                        Text(document.text.take(1400), maxLines = 12, overflow = TextOverflow.Ellipsis)

                    } }
                    WorkspaceFileToolsKind.NOTE -> item {
                        Text(stringResource(R.string.zone5_note_editor_hint), style = MaterialTheme.typography.bodyMedium)
                    }
                    WorkspaceFileToolsKind.FILE -> state.file?.let { file -> item {
                        val available = file.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)
                        if (!available) Text(stringResource(R.string.file52_unavailable), color = MaterialTheme.colorScheme.error)
                        if (available) {
                            var preview by remember(file.objectId,file.version) { mutableStateOf(false) }
                            TextButton({ preview = !preview }) { Text(uiText(if (preview) "Close" else "Interactive preview")) }
                            if (preview) com.halo.app.ui.cards.ChatLocalPreview(file)
                        }
                        if (available && file.studioProjectType() == null && (file.mimeType.startsWith("image/") || file.mimeType == "application/pdf"))
                            CanvasAnnotatedFilePreview(file, file.displayName, Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 400.dp), maxDimension = 640)

                    } }
                    WorkspaceFileToolsKind.PDF_ANNOTATIONS -> state.annotations?.let { note -> item {
                        Text(stringResource(R.string.file52_annotation_scope), style = MaterialTheme.typography.bodyMedium)
                        val file = state.file
                        if (file != null) CanvasAnnotatedFilePreview(file, note.block.text, Modifier.fillMaxWidth().heightIn(min = 200.dp, max = 400.dp),
                            page = note.markup.pages.keys.minOrNull() ?: 1, maxDimension = 640)
                        else Text(stringResource(R.string.file52_unavailable), color = MaterialTheme.colorScheme.error)
                        val recovered = state.recovery
                        val stale = recovered != null && recovered.baseRevision != note.revision
                        if (recovered != null) Text(stringResource(if (stale) R.string.file52_stale_drawing else R.string.file52_recovery_kept), style = MaterialTheme.typography.bodySmall)

                    } }
                    WorkspaceFileToolsKind.BATCH_RECEIPT -> state.receipt?.let { receipt -> item {
                        Text(stringResource(when (receipt.phase) {
                            WorkspaceBatchPhase.RUNNING -> R.string.file52_batch_running
                            WorkspaceBatchPhase.COMPLETED -> R.string.file52_batch_completed
                            WorkspaceBatchPhase.PARTIAL -> R.string.file52_batch_partial
                            WorkspaceBatchPhase.CANCELLED -> R.string.file52_cancelled
                            WorkspaceBatchPhase.INTERRUPTED -> R.string.file52_batch_interrupted
                        }), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.file52_receipt_help), style = MaterialTheme.typography.bodySmall)
                        receipt.items.forEachIndexed { index, entry ->
                            Text("${index + 1}. " + stringResource(when (entry.phase) {
                                WorkspaceBatchItemPhase.PENDING -> R.string.file52_item_pending
                                WorkspaceBatchItemPhase.SAVED -> R.string.file52_item_saved
                                WorkspaceBatchItemPhase.FAILED -> R.string.file52_item_failed
                            }))
                            entry.output?.let { output -> TextButton(onClick = { model.openOutput(output) }, enabled = !busy) { Text(stringResource(R.string.file52_open_saved)) } }
                        }
                    } }
                }
            }
            if (selected == null && !state.loading) {
                item("folder-copies") {
                    Column {
                        com.halo.app.cross.FolderCopies()
                        com.halo.app.cross.CompareSources(files.filter { it.objectId.value in active })
                    }
                }
                val refreshing = library.refreshing
                val failed = library.failed
                if (refreshing) item("refresh") { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (failed) item("library-error") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.file52_error), color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = model::retryLibrary, enabled = !refreshing) { Text(uiText("Try again")) }
                    }
                }
                if (index.isNotEmpty()) item("library-controls") {
                    FileWorkspaceControls(libraryQuery, fileFilter, byName, matches.size,
                        onQuery = { libraryQuery = it }, onFilter = { fileFilter = it }, onSort = { byName = it },
                        showNoResults = matches.isEmpty() && !refreshing && !failed)
                } else if (!refreshing && !failed) item("empty") {
                    Text(stringResource(R.string.file_flow_empty), style = MaterialTheme.typography.bodyMedium)
                }
                items(matches, key = { "document:" + it.id }) { row ->
                    FileWorkspaceEntry(row, enabled, onOpen = {
                        pendingEditor = row.id.takeIf { row.type == FileWorkspaceFilter.NOTES }
                        model.open(row.id)
                    }, onDetails = { pendingEditor = null; model.open(row.id) })
                }
            }
            item {
                TextButton(onClick = { moreFormats = !moreFormats }) { Text(stringResource(R.string.file52_supported_tools)) }
                if (moreFormats) {
                    WorkspaceFileToolCatalog.capabilities.forEach { capability -> WorkspaceFileToolCapabilityRow(capability) }
                }
            }
        }
    }
    exportSource?.let { snapshot ->
        val valid = !busy && canExport && selected?.id == snapshot.id && selected?.version == snapshot.version
        ModalBottomSheet(onDismissRequest = { exportSource = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiText("Export") + " · " + snapshot.title, style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.zone5_export_snapshot), style = MaterialTheme.typography.bodyMedium)
                if (!valid) Text(stringResource(R.string.zone5_document_changed))
                val formats = if (snapshot.kind == WorkspaceFileToolsKind.NOTE) listOf(WorkspaceTextFormat.TXT, WorkspaceTextFormat.MARKDOWN)
                    else if (snapshot.kind == WorkspaceFileToolsKind.TEXT_DOCUMENT) listOfNotNull(state.text?.format) else emptyList()
                formats.forEach { format ->
                    Zone5ActionButton(stringResource(when (format) {
                        WorkspaceTextFormat.TXT -> R.string.file52_export_txt
                        WorkspaceTextFormat.MARKDOWN -> R.string.file52_export_md
                        WorkspaceTextFormat.CSV -> R.string.file52_export_csv
                    }), "action_export", valid, Modifier.fillMaxWidth()) { exportSource = null; model.exportText(snapshot, format) }
                }
                if (snapshot.kind == WorkspaceFileToolsKind.PDF_ANNOTATIONS) state.annotations?.let { note ->
                    note.markup.pages.keys.sorted().ifEmpty { listOf(1) }.forEach { page ->
                        Zone5ActionButton(stringResource(R.string.file52_export_page, page), "office_extract_image", valid,
                            Modifier.fillMaxWidth()) { exportSource = null; model.exportAnnotation(note, page) }
                    }
                }
            }
        }
    }
    if (creating) WorkspaceNewFileDialog({ title, format -> creating = false; model.create(title, format) }, { creating = false })
    choosing?.let { selection -> WorkspaceChooseImagesDialog(selection.sources, selection.minimum, { picked ->
        choosing = null
        model.prepareImages(picked) { pinned ->
            if (selection.minimum == 1) imageEdit = FileToolImageEdit(pinned, true) else collage = pinned
        }
    }, { choosing = null }) }
    videoEdit?.let { session ->
        key(session) {
            VideoClipReview(session, state, model, onPrepared = model::reviewVideo, onClose = { videoEdit = null },
                onOpen = { saved -> videoEdit = null; onOpenFile(saved.objectId.value) })
        }
    }
    imageEdit?.let { edit -> CanvasLocalImageToolsDialog(edit.sources.first(), busy, { recipe ->
        if (edit.batch) model.batch(batchTitle, edit.sources, recipe) else model.transform(edit.sources.single(), recipe)
    }, { imageEdit = null }, scopeLabel = if (edit.batch) stringResource(R.string.file52_batch_help) else null,
        saveLabel = if (edit.batch) stringResource(R.string.file52_image_batch) else null,
        retained = edit.session, failed = state.error && state.failure?.operation in setOf(FileToolOperation.BATCH, FileToolOperation.TRANSFORM)) }
    collage?.let { images -> CanvasImageStitchDialog(images.map { it.objectId.value to CanvasStitchSource.WorkspaceImage(it) }, busy, { recipe, ordered ->
        collage = null; model.collage(ordered.map { (it.second as CanvasStitchSource.WorkspaceImage).file }, recipe)
    }, { collage = null }) }
    pdfEdit?.let { session -> key(session) {
        PdfCopyReview(session, state, model, onPrepared = model::reviewPdf, onClose = { pdfEdit = null },
            onOpen = { saved -> pdfEdit = null; onOpenFile(saved.objectId.value) },
            onExtract = { pdfEdit = null; extracting = session.file })
    } }
    extracting?.let { file ->
        val original = state.file
        if (!busy && (original == null || original.objectId != file.objectId || original.version != file.version || original.uri != file.uri)) {
            com.halo.app.ui.instruments.EditorReview(uiText("Extract PDF pages"), { extracting = null }) {
                Text(stringResource(R.string.editor_pdf_changed))
            }
        } else CanvasPdfPageDialog(file, busy, { pages -> model.extractPdfPage(file, pages.single()) },
            { extracting = null }, singlePage = true, saveFailed = state.error && state.failure?.operation == FileToolOperation.EXPORT)
    }
    if (table) state.text?.let { document -> WorkspaceCsvDialog(document, busy, state.error, state.textHistory,
        { revision, command, saved -> model.editCsv(document.id, revision, command, saved) }, { model.undoText(document) }, { model.redoText(document) }, { table = false }) }
    ink?.let { edit -> CanvasSourceInkDialog(edit.file, edit.note.block.text, recovery = edit.recovery,
        onDraft = { model.keepDrawingRecovery(edit.note, it.copy(fileVersion = edit.note.source.version)) },
        onSave = { pages -> model.saveAnnotations(edit.note, pages) }, saving = busy,
        problem = when {
            state.annotations?.revision != edit.note.revision -> R.string.editor_mark_source_changed
            state.error && state.failure?.operation == FileToolOperation.ANNOTATE -> R.string.editor_mark_retry
            else -> null
        },
        onDismiss = { ink = null }, scopeLabel = stringResource(R.string.file52_annotation_scope)) }
}
