package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.providers.litert.models.LocalModelInventoryState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.WorkspaceObjectLifecycle
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.notebook.CanvasImageSearchSource
import com.halo.app.data.study.StudySessionRecord
import com.halo.app.data.workspace.ContentOwnership
import com.halo.app.data.workspace.FilePermissionMode
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.data.workspace.WorkspaceFileAvailability
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.providers.litert.models.LiteRtArtifactTask
import com.halo.providers.litert.models.LiteRtModelCatalog
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.presence.LocalizedMaterialBottomSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A private, user-triggered Notebook feature, not a model diagnostic.
 * No source is indexed, embedded, or transferred merely by opening the sheet.
 */
internal data class LocalSearchSourceChoice(val id: String, val title: String)

internal fun notebookSearchSources(items: List<NotebookWorkspaceItem>,
    sessions: List<StudySessionRecord>,
    imageAttachments: List<com.halo.app.data.workspace.NoteAttachment> = emptyList(),
    audioAttachments: List<com.halo.app.data.workspace.NoteAttachment> = emptyList(),
    videoAttachments: List<com.halo.app.data.workspace.NoteAttachment> = emptyList(),
    canvasImages: List<CanvasImageSearchSource> = emptyList(),
    workspaceAudioFiles: List<WorkspaceFile> = emptyList(),
    captureAuthority: String? = null,
    audioFallbackLabel: String = "Audio memo",
    voiceMemoLabel: String = "Voice memo",
    inboxLabel: String = "Inbox",
    videoFallbackLabel: String = "Video clip",
    canvasImageFallbackLabel: String = "Picture",
    untitled: String = "Untitled",
    studyFallback: String = "Study session",
    // The title picker can browse beyond the default page. Consent always caps at 64 IDs.
    limit: Int? = 64): List<LocalSearchSourceChoice> {
    val workspace = items.mapNotNull { item ->
        val row = item.objectRef
        if (row.lifecycle != WorkspaceObjectLifecycle.ACTIVE) return@mapNotNull null
        val prefix = when (row.type) {
            WorkspaceObjectType.NOTE -> "note"
            WorkspaceObjectType.CANVAS -> "canvas"
            else -> return@mapNotNull null
        }
        LocalSearchSourceChoice("$prefix:${row.id.value}",row.title.ifBlank { untitled })
    }
    val activeNotes = items.mapNotNull { item ->
        val row = item.objectRef
        row.takeIf { row.lifecycle == WorkspaceObjectLifecycle.ACTIVE && row.type == WorkspaceObjectType.NOTE }
    }.associateBy { it.id.value }
    val pictures = imageAttachments.mapNotNull { attachment ->
        val note = activeNotes[attachment.noteId] ?: return@mapNotNull null
        if (attachment.type != "IMAGE" || !attachment.mimeType.startsWith("image/")) return@mapNotNull null
        val label = attachment.caption?.takeIf { it.isNotBlank() }
            ?: attachment.displayName?.takeIf { it.isNotBlank() }
            ?: canvasImageFallbackLabel
        LocalSearchSourceChoice("attachment:${attachment.noteId}:${attachment.id}",
            "${note.title.ifBlank { untitled }} · $label")
    }
    val audio = audioAttachments.mapNotNull { attachment ->
        val note = activeNotes[attachment.noteId] ?: return@mapNotNull null
        if (!attachment.mimeType.startsWith("audio/")) return@mapNotNull null
        val label = attachment.caption?.takeIf { it.isNotBlank() }
            ?: attachment.displayName?.takeIf { it.isNotBlank() }
            ?: audioFallbackLabel
        LocalSearchSourceChoice("attachment:${attachment.noteId}:${attachment.id}",
            "${note.title.ifBlank { untitled }} · $label")
    }
    val videos = videoAttachments.mapNotNull { attachment ->
        val note = activeNotes[attachment.noteId] ?: return@mapNotNull null
        if (!attachment.mimeType.startsWith("video/")) return@mapNotNull null
        val label = attachment.caption?.takeIf { it.isNotBlank() }
            ?: attachment.displayName?.takeIf { it.isNotBlank() }
            ?: videoFallbackLabel
        LocalSearchSourceChoice("attachment:${attachment.noteId}:${attachment.id}",
            "${note.title.ifBlank { untitled }} · $label")
    }
    val activeCanvases = items.mapNotNull { item ->
        item.objectRef.takeIf { it.lifecycle == WorkspaceObjectLifecycle.ACTIVE && it.type == WorkspaceObjectType.CANVAS }
    }.associateBy { it.id.value }
    val canvasPictures = canvasImages.mapNotNull { source ->
        val canvas = activeCanvases[source.canvasId] ?: return@mapNotNull null
        if (source.objectId.isBlank() || source.mimeType.lowercase() !in setOf("image/png", "image/jpeg")) return@mapNotNull null
        val label = source.displayName.takeIf { it.isNotBlank() } ?: canvasImageFallbackLabel
        LocalSearchSourceChoice("canvas-image:${source.canvasId}:${source.nodeId}",
            "${canvas.title.ifBlank { untitled }} · $label")
    }
    val learning = sessions.map { session ->
        LocalSearchSourceChoice("study:${session.id}",session.goal?.takeIf { it.isNotBlank() } ?: studyFallback)
    }
    val activeFileOwners = items.mapNotNull { item ->
        item.objectRef.takeIf {
            it.lifecycle == WorkspaceObjectLifecycle.ACTIVE &&
                it.type in setOf(WorkspaceObjectType.FILE, WorkspaceObjectType.MEDIA, WorkspaceObjectType.ARTIFACT)
        }
    }.associateBy { it.id.value }
    val workspaceAudio = workspaceAudioFiles.mapNotNull { file ->
        val owner = activeFileOwners[file.objectId.value] ?: return@mapNotNull null
        if (!file.mimeType.startsWith("audio/") || file.availability !in
            setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)) return@mapNotNull null
        val persistedExternal = file.ownership == ContentOwnership.EXTERNAL_REFERENCE &&
            file.permissionMode == FilePermissionMode.PERSISTABLE_URI &&
            file.availability == WorkspaceFileAvailability.AVAILABLE
        val ownedCopy = file.ownership == ContentOwnership.HALO_OWNED &&
            file.availability == WorkspaceFileAvailability.OWNED_LOCAL
        val appVoiceMemo = file.ownership == ContentOwnership.EXTERNAL_REFERENCE &&
            file.uri.scheme == "content" && file.uri.authority == captureAuthority &&
            file.uri.pathSegments.let { it.size == 3 && it[0] == "workspace-owned" &&
                it[1] == "voice-inbox" && it[2].startsWith("memo_") && it[2].endsWith(".m4a") }
        if (!persistedExternal && !ownedCopy && !appVoiceMemo) return@mapNotNull null
        val label = if (appVoiceMemo) voiceMemoLabel else file.displayName.ifBlank { audioFallbackLabel }
        val ownerLabel = if (appVoiceMemo) inboxLabel else owner.title.ifBlank { inboxLabel }
        LocalSearchSourceChoice("workspace-audio:${file.objectId.value}",
            "$ownerLabel · $label")
    }
    val groups = listOf(workspace, learning, pictures, audio, workspaceAudio, videos, canvasPictures)
    val sources = ArrayList<LocalSearchSourceChoice>(64)
    val seen = HashSet<String>()
    val maxGroupSize = groups.maxOfOrNull { it.size } ?: 0
    for (index in 0 until maxGroupSize) {
        for (group in groups) {
            val choice = group.getOrNull(index) ?: continue
            if (seen.add(choice.id)) sources += choice
            if (sources.size == limit) return sources
        }
    }
    return sources
}

/** Maps technical error codes to user-facing English messages. No @Composable calls here. */
internal fun localSearchUserErrorMessage(error: Throwable): String = when (error.message) {
    "VOICE_INTERACTION_ACTIVE", "NATIVE_RESOURCE_BUSY", "UNLOAD_RESIDENT_LITERT_FIRST" ->
        "Finish the current voice or model response, then try local search again."
    "SEARCH_MODEL_NOT_VERIFIED", "SEARCH_MODEL_NOT_IN_CATALOG", "ARTIFACT_NOT_INSTALLED", "ARTIFACT_CHANGED", "ARTIFACT_LEASE_UNAVAILABLE" ->
        "The selected search model is not ready. Check the model download in On-device models."
    "SEARCH_MODEL_NOT_SUPPORTED_ON_DEVICE", "SEARCH_MODEL_DIMENSION_UNAVAILABLE", "NOT_AN_EMBEDDING_MODEL",
    "DIMENSION_UNSUPPORTED", "CPU_UNSUPPORTED", "TASK_NOT_EMBEDDING" ->
        "This model cannot run local search on this phone. Choose another embedding model."
    "SELECT_LOCAL_SEARCH_MODEL", "EMBEDDING_NATIVE_INSPECTION_REQUIRED" ->
        "Choose and prepare an installed embedding model first."
    "SELECT_LOCAL_SEARCH_SOURCES", "SEMANTIC_INDEX_OPT_IN_REQUIRED" ->
        "Choose which sources Halo may search, then build your local index."
    "MEMORY_NOT_ADMITTED", "INDEX_MEMORY_LIMIT" ->
        "Not enough free working memory. Close other models or select fewer sources."
    "SEARCH_IMAGE_MODEL_UNSUPPORTED", "SEARCH_AUDIO_MODEL_UNSUPPORTED", "SEARCH_VIDEO_MODEL_UNSUPPORTED" ->
        MEDIA_MODEL_ERROR
    "VISION_CPU_UNSUPPORTED" ->
        "This phone cannot run the image encoder on CPU. Deselect pictures to continue with text-only local search."
    "IMAGE_INPUT_INVALID", "IMAGE_DIMENSIONS_UNSUPPORTED" ->
        "This picture format or size is not supported for local search. Use a PNG or JPEG up to 4 MiB."
    "IMAGE_SOURCE_PERMISSION_EXPIRED", "IMAGE_SOURCE_OUTSIDE_APP_STORAGE", "IMAGE_SOURCE_UNSUPPORTED" ->
        "A selected picture is unavailable or no longer permitted. Reattach it or remove it from local search."
    "AUDIO_CPU_UNSUPPORTED" ->
        "This phone cannot run the audio encoder on CPU. Deselect audio to continue with text-only local search."
    "AUDIO_INPUT_INVALID", "AUDIO_SOURCE_TOO_LARGE", "AUDIO_DURATION_UNSUPPORTED" ->
        "This recording is not supported for local search. Use an audio file up to two minutes and 12 MB."
    "AUDIO_SOURCE_COUNT_LIMIT" ->
        "Select up to eight audio recordings for local search."
    "AUDIO_SOURCE_CHANGED" ->
        "A selected recording changed while it was being read. Build local search again."
    "AUDIO_SOURCE_PERMISSION_EXPIRED", "AUDIO_SOURCE_OUTSIDE_APP_STORAGE", "AUDIO_SOURCE_UNSUPPORTED" ->
        "A selected recording is unavailable or no longer permitted. Reattach it or remove it from local search."
    "VIDEO_CPU_UNSUPPORTED" ->
        "This phone cannot run the image encoder on CPU. Deselect videos to continue with text-only local search."
    "VIDEO_SOURCE_TOO_LARGE", "VIDEO_DURATION_UNSUPPORTED", "VIDEO_FRAME_UNAVAILABLE", "VIDEO_DECODE_UNSUPPORTED" ->
        VIDEO_LIMIT_ERROR
    "VIDEO_SOURCE_COUNT_LIMIT" ->
        "Select up to four video clips for local search."
    "VIDEO_SOURCE_CHANGED" ->
        "A selected video changed while it was being read. Build local search again."
    "VIDEO_SOURCE_PERMISSION_EXPIRED", "VIDEO_SOURCE_OUTSIDE_APP_STORAGE", "VIDEO_SOURCE_UNSUPPORTED" ->
        "A selected video is unavailable or no longer permitted. Reattach it or remove it from local search."
    else -> "Local search could not finish. Your notes were not sent to any cloud service."
}

private const val MEDIA_MODEL_ERROR = "Choose EmbeddingGemma 2 740M or deselect media to search text only."
private const val EMPTY_INDEX = "No searchable content found. Choose another source or add text to a note."

private const val VIDEO_LIMIT_ERROR =
    "This video is not supported for local frame search. Use a video up to two minutes and 24 MB."

@Composable
internal fun localSearchErrorCopy(message: String): String = when (message) {
    VIDEO_LIMIT_ERROR -> stringResource(R.string.related_video_limit)
    MEDIA_MODEL_ERROR -> stringResource(R.string.related_media_model)
    EMPTY_INDEX -> stringResource(R.string.related_empty_index)
    else -> uiText(message)
}

private fun isSearchText(id: String) =
    id.startsWith("note:") || id.startsWith("canvas:") || id.startsWith("study:")

internal fun supportsSearchMedia(modelId: String?) = modelId == LiteRtModelCatalog.EMBEDDINGGEMMA2_740M.id

// Existing media approvals can outlive a model switch. Never drop them implicitly or submit them to 270M.
internal fun incompatibleSearchSources(modelId: String?, selected: Set<String>): Set<String> =
    if (supportsSearchMedia(modelId)) emptySet() else selected.filterNotTo(mutableSetOf(), ::isSearchText)

/** Observe metadata once per source scope. Typing never resubscribes to Room. */
@Composable
private fun rememberSourceChoices(
    viewModel: NotebookViewModel,
    sessions: List<StudySessionRecord>,
    includeMedia: Boolean,
): Result<List<LocalSearchSourceChoice>>? {
    val untitled = uiText("Untitled")
    val study = stringResource(R.string.related_study)
    val library = remember(viewModel) { viewModel.relatedSourceItems() }
    if (!includeMedia) {
        val text = remember(library, sessions, untitled, study) {
            library.map { items ->
                Result.success(notebookSearchSources(items, sessions, untitled = untitled, studyFallback = study, limit = null))
            }.catch { failure ->
                if (failure is CancellationException) throw failure
                emit(Result.failure(failure))
            }.flowOn(Dispatchers.Default)
        }
        return key(text) { text.collectAsStateWithLifecycle(initialValue = null).value }
    }
    val authority = "${LocalContext.current.packageName}.captures"
    val audio = uiText("Audio memo")
    val voice = uiText("Voice memo")
    val inbox = uiText("Inbox")
    val video = uiText("Video clip")
    val picture = uiText("Picture")
    val choices = remember(library, sessions, authority, audio, voice, inbox, video, picture, untitled, study) {
        val assets = ManualDependencyGraph.notebookAssetRepository
        val notePictures = combine(library, assets.observeImageAttachments()) { items, pictures -> items to pictures }
        combine(notePictures, assets.observeAudioAttachments(), assets.observeVideoAttachments(),
            ManualDependencyGraph.notebookCanvasRepository.observeImageSearchSources(),
            ManualDependencyGraph.workspaceFileRepository.observeFiles()) { (items, pictures), recordings, videos, canvas, files ->
            Result.success(notebookSearchSources(items, sessions, pictures, recordings, videos, canvas, files,
                authority, audio, voice, inbox, video, picture, untitled, study, limit = null))
        }.catch { failure ->
            if (failure is CancellationException) throw failure
            emit(Result.failure(failure))
        }.flowOn(Dispatchers.Default)
    }
    return key(choices) { choices.collectAsStateWithLifecycle(initialValue = null).value }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NotebookLocalSearchSheet(
    viewModel: NotebookViewModel,
    initialQuery: String,
    studySessions: List<StudySessionRecord>,
    onLibrarySearch: (String?) -> Unit,
    onOpenModels: () -> Unit,
    onDismiss: () -> Unit,
) {
    val service = remember { ManualDependencyGraph.semanticWorkspace }
    val scope = rememberCoroutineScope()
    val inventory by ManualDependencyGraph.modelManager.inventoryState.collectAsStateWithLifecycle()
    val installed = remember(inventory) {
        (inventory as? LocalModelInventoryState.Ready)?.models.orEmpty().filter { descriptor ->
            val model = LiteRtModelCatalog.byId(descriptor.id)
            model != null && descriptor.valid && descriptor.verified &&
                descriptor.sha256 == model.sha256 && model.task == LiteRtArtifactTask.EMBEDDING
        }.map { it.id }
    }

    var access by remember { mutableStateOf(service.localSearchAccess()) }
    var prepared by remember { mutableStateOf(service.selectedSearchModel()) }
    var choosing by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    // Seed once. Library refreshes must not overwrite edits or launch an embedding request.
    val query = remember { mutableStateOf(initialQuery.takeIf { it.length <= 4096 }.orEmpty()) }
    var draftIds by remember { mutableStateOf(access.sourceIds) }
    var indexCount by remember { mutableStateOf<Int?>(if (access.enabled) null else 0) }
    var settings by remember { mutableStateOf(false) }
    var reviewSelected by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val busy = job != null
    val currentModel = prepared?.takeIf {
        it.modelId in installed && LiteRtModelCatalog.byId(it.modelId)?.sha256 == it.sha256
    }?.modelId
    val showModels = currentModel == null || choosing
    val changed = !access.enabled || draftIds != access.sourceIds
    val indexed = currentModel != null && access.enabled && access.sourceIds.isNotEmpty() &&
        (indexCount ?: 0) > 0 && incompatibleSearchSources(currentModel, access.sourceIds).isEmpty()
    val searching = indexed && !settings && !showModels && !changed
    val media = supportsSearchMedia(currentModel)
    val sources = if (showModels) null else key(retry) { rememberSourceChoices(viewModel, studySessions, media) }
    val choices = sources?.getOrNull().orEmpty()

    LaunchedEffect(service) {
        if (indexCount != null) return@LaunchedEffect
        indexCount = try {
            withContext(Dispatchers.IO) { service.readyIndexSize() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = localSearchUserErrorMessage(failure)
            0
        }
    }

    fun clearStatus() {
        error = null
        message = null
    }

    fun launchSetup(action: suspend () -> Unit) {
        if (job != null || indexCount == null) return
        clearStatus()
        // Install the handle before work can complete or another tap can submit.
        val next = scope.launch(start = CoroutineStart.LAZY) {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = localSearchUserErrorMessage(failure)
            } finally {
                // Source consent may have committed even if the subsequent indexing was stopped.
                access = service.localSearchAccess()
                prepared = service.selectedSearchModel()
                job = null
            }
        }
        job = next
        next.start()
    }

    fun openSource(source: String) {
        val current = service.localSearchAccess()
        if (!current.enabled || current.sourceIds != access.sourceIds || source !in current.sourceIds) {
            access = current
            draftIds = current.sourceIds
            indexCount = 0
            settings = true
            return
        }
        val id = source.substringAfter(':')
        onDismiss()
        when (source.substringBefore(':')) {
            "study" -> viewModel.openStudy(id)
            "attachment" -> viewModel.openReferencedObject(id.substringBefore(':'))
            "canvas-image" -> {
                val parts = id.split(':', limit = 2)
                if (parts.size == 2) viewModel.openCanvasNode(parts[0], parts[1])
            }
            else -> viewModel.openReferencedObject(id)
        }
    }

    LocalizedMaterialBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 640.dp).fillMaxHeight(.95f)
            .imePadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val backToSources = choosing && currentModel != null
                if (backToSources || (indexed && !searching)) {
                    IconButton(enabled = !busy, onClick = {
                        if (backToSources) choosing = false
                        else {
                            draftIds = access.sourceIds
                            settings = false
                        }
                        clearStatus()
                    }, modifier = Modifier.size(48.dp)) {
                        HaloIcon(R.drawable.halo_ic_back, stringResource(
                            if (backToSources) R.string.related_back_sources else R.string.related_back))
                    }
                }
                val title = when {
                    searching || inventory is LocalModelInventoryState.Loading || indexCount == null -> R.string.related_title
                    showModels -> if (choosing) R.string.related_model_title else R.string.related_setup
                    else -> R.string.related_sources_title
                }
                Text(stringResource(title), modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_ic_close, uiText("Close"))
                }
            }

            val body = Modifier.weight(1f)
            when {
                indexCount == null || inventory is LocalModelInventoryState.Loading -> SearchProgress(uiText("Loading…"))
                searching -> key(access.sourceIds, prepared) {
                    NotebookRelatedResults(choices, access.sourceIds, search = { term ->
                        withContext(Dispatchers.IO) { service.searchLocalSources(term) }
                    }, open = ::openSource, modifier = body, queryState = query,
                        manage = { reviewSelected = false; settings = true },
                        manageSelected = { reviewSelected = true; settings = true },
                        librarySearch = onLibrarySearch, loadingSources = sources == null,
                        failedSources = sources?.isFailure == true,
                        repliesEnabled = access.assistantContextEnabled)
                }
                else -> {
                    val incompatible = remember(currentModel, draftIds) { incompatibleSearchSources(currentModel, draftIds) }
                    val hidden = remember(draftIds, choices, incompatible) {
                        draftIds - choices.map { it.id }.toSet() - incompatible
                    }
                    val contextAvailable = indexed && !changed && access.sourceIds.any(::isSearchText)
                    var filters by remember(currentModel) {
                        mutableStateOf(RelatedSourceFilters(selectedOnly = reviewSelected && draftIds.isNotEmpty()))
                    }
                    val shown = remember(choices, filters, draftIds) { filters.applyTo(choices, draftIds) }
                    val density = LocalDensity.current
                    // With a keyboard or large fonts, let the action scroll with the other controls.
                    val inlineAction = density.fontScale > 1.4f || LocalConfiguration.current.screenHeightDp < 480 ||
                        WindowInsets.ime.getBottom(density) > 0
                    val buildAction: @Composable () -> Unit = {
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val failure = error
                            val notice = message
                            if (failure != null || notice != null) Text(
                                if (failure != null) localSearchErrorCopy(failure) else uiText(notice.orEmpty()),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (failure != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                            if (sources?.isSuccess == true && (choices.isNotEmpty() || draftIds.isNotEmpty())) {
                                RelatedSourceConsent(draftIds.size, changed, incompatible.isEmpty(),
                                    resetContext = changed && access.assistantContextEnabled,
                                    build = {
                                        val selected = draftIds
                                        launchSetup {
                                            indexCount = 0
                                            service.configure(true, selected)
                                            val count = withContext(Dispatchers.IO) {
                                                service.buildLocalSearchIndex()
                                                service.readyIndexSize()
                                            }
                                            indexCount = count
                                            if (count > 0) settings = false else error = EMPTY_INDEX
                                        }
                                    })
                            }
                        }
                    }
                    // Changing steps returns to the top without moving the list on each filter edit.
                    val listState = key(showModels, currentModel) { rememberLazyListState() }
                    LazyColumn(body.fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 8.dp)) {
                        if (showModels) {
                            item("models") {
                                RelatedModelSetup(installed, currentModel, inventory is LocalModelInventoryState.Failed,
                                    busy = busy, replacingIndex = access.enabled && prepared != null,
                                    browse = { onDismiss(); onOpenModels() },
                                    librarySearch = { onLibrarySearch(null) },
                                    prepare = { id ->
                                        launchSetup {
                                            service.prepareSearchModel(id)
                                            indexCount = 0
                                            choosing = false
                                        }
                                    }, clearStatus = ::clearStatus)
                            }
                        } else {
                            item("model") {
                                Column {
                                    FlowRow(Modifier.fillMaxWidth(), itemVerticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween) {
                                        Row(Modifier.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            HaloIcon(HaloGlyph.MODEL, null, Modifier.size(20.dp))
                                            RelatedModelName(currentModel)
                                        }
                                        TextButton(enabled = !busy, onClick = { choosing = true; clearStatus() },
                                            modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Change")) }
                                    }
                                    RelatedModelCapabilities(currentModel)
                                }
                            }
                            if (contextAvailable || access.assistantContextEnabled) item("context") {
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .toggleable(access.assistantContextEnabled, enabled = !busy, role = Role.Switch) { enabled ->
                                        launchSetup { service.configureAssistantContext(enabled) }
                                    }, verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(Modifier.weight(1f)) {
                                        Text(uiText("Use matches in local Halo replies"), style = MaterialTheme.typography.titleSmall)
                                        Text(stringResource(R.string.related_replies), style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Switch(checked = access.assistantContextEnabled, enabled = !busy, onCheckedChange = null)
                                }
                            }
                        }
                        if (access.enabled) item("revoke") {
                            TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                                launchSetup {
                                    service.configure(false, emptySet())
                                    draftIds = emptySet()
                                    filters = RelatedSourceFilters()
                                    reviewSelected = false
                                    query.value = ""
                                    indexCount = 0
                                    settings = false
                                    message = "Local search is off and its stored index was cleared."
                                }
                            }) { Text(uiText("Turn off local search and clear index")) }
                        }

                        if (!showModels) {
                            item("sources") {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    when {
                                        sources == null -> SearchProgress(uiText("Loading…"))
                                        sources.isFailure -> {
                                            Text(stringResource(R.string.related_sources_error),
                                                color = MaterialTheme.colorScheme.error)
                                            TextButton(enabled = !busy, onClick = { retry++ },
                                                modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Try again")) }
                                        }
                                        choices.isEmpty() -> {
                                            Text(stringResource(R.string.related_no_sources), style = MaterialTheme.typography.bodyMedium)
                                            RelatedLibrarySearchButton(enabled = !busy) { onLibrarySearch(null) }
                                        }
                                        else -> {
                                            Text(uiText("Choose what Halo can search"), style = MaterialTheme.typography.titleSmall,
                                                modifier = Modifier.semantics { heading() })
                                            if (media) Text(stringResource(R.string.related_video_privacy),
                                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            RelatedSourceControls(choices, draftIds, filters, shown.size, enabled = !busy,
                                                edit = { filters = it })
                                        }
                                    }
                                }
                            }
                            if (incompatible.isNotEmpty()) item("media") {
                                Column {
                                    Text(stringResource(R.string.related_media_model), color = MaterialTheme.colorScheme.error,
                                        style = MaterialTheme.typography.bodyMedium)
                                    TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                                        draftIds -= incompatible
                                        clearStatus()
                                    }) { Text(stringResource(R.string.related_remove_media, incompatible.size)) }
                                }
                            }
                            if (sources?.isSuccess == true && hidden.isNotEmpty()) item("hidden") {
                                TextButton(enabled = !busy, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                                    draftIds -= hidden
                                    clearStatus()
                                }) { Text(stringResource(R.string.related_hidden, hidden.size)) }
                            }
                        }
                        if (!busy && inlineAction) item("build") { buildAction() }
                        items(shown, key = { it.id }, contentType = { "source" }) { choice ->
                            val checked = choice.id in draftIds
                            val enabled = !busy && (checked || draftIds.size < 64)
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                .toggleable(checked, enabled = enabled, role = Role.Checkbox) { include ->
                                    draftIds = if (include) draftIds + choice.id else draftIds - choice.id
                                    clearStatus()
                                }, verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Checkbox(checked, onCheckedChange = null, enabled = enabled)
                                RelatedSourceTitle(choice, modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    if (busy) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SearchProgress(uiText("Working locally…"), Modifier.weight(1f))
                            TextButton(onClick = { job?.cancel() }, modifier = Modifier.heightIn(min = 48.dp)) {
                                Text(uiText("Stop"))
                            }
                        }
                    } else if (!inlineAction) {
                        buildAction()
                    }
                }
            }
        }
    }
}

@Composable
internal fun RelatedModelSetup(
    installed: List<String>,
    current: String?,
    inventoryFailed: Boolean,
    busy: Boolean,
    replacingIndex: Boolean,
    browse: () -> Unit,
    prepare: (String) -> Unit,
    clearStatus: () -> Unit,
    librarySearch: (() -> Unit)? = null,
) {
    var selected by remember(installed, current) { mutableStateOf(current ?: installed.singleOrNull()) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (current == null) {
            Text(stringResource(R.string.related_intro), style = MaterialTheme.typography.bodyLarge)
        }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (inventoryFailed) {
                    Text(stringResource(R.string.related_inventory_error), color = MaterialTheme.colorScheme.error)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HaloIcon(HaloGlyph.MODEL, null, Modifier.size(20.dp))
                        Text(stringResource(if (installed.isEmpty()) R.string.related_install else R.string.related_verified),
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { heading() })
                    }
                    if (installed.isEmpty()) {
                        Column { RelatedModelLabel(LiteRtModelCatalog.EMBEDDINGGEMMA2_TEXT_270M.id) }
                        Column { RelatedModelLabel(LiteRtModelCatalog.EMBEDDINGGEMMA2_740M.id) }
                    } else {
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            installed.forEach { id ->
                                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                    .selectable(selected == id, enabled = !busy, role = Role.RadioButton) {
                                        selected = id
                                        clearStatus()
                                    }, verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    RadioButton(selected == id, enabled = !busy, onClick = null)
                                    Column(Modifier.weight(1f)) { RelatedModelLabel(id) }
                                }
                            }
                        }
                    }
                }
            }
        }
        val model = selected
        if (model != null && model != current && model in installed && !inventoryFailed) {
            if (replacingIndex) Text(stringResource(R.string.related_rebuild), style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { prepare(model) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(uiText("Use for local search"))
            }
        }
        val target = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        if (installed.isEmpty() || inventoryFailed) {
            Button(onClick = browse, enabled = !busy, modifier = target) { Text(uiText("Browse on-device models")) }
        } else {
            TextButton(onClick = browse, enabled = !busy, modifier = target) { Text(uiText("Browse on-device models")) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HaloIcon(HaloGlyph.SECURITY, null, Modifier.size(20.dp))
            Text(stringResource(R.string.related_private), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (librarySearch != null && current == null) {
            RelatedLibrarySearchButton(enabled = !busy, onClick = librarySearch)
        }
    }
}

@Composable
private fun RelatedModelName(modelId: String) {
    val name = when (modelId) {
        LiteRtModelCatalog.EMBEDDINGGEMMA2_740M.id -> "EmbeddingGemma 2 740M"
        LiteRtModelCatalog.EMBEDDINGGEMMA2_TEXT_270M.id -> "EmbeddingGemma 2 270M"
        else -> LiteRtModelCatalog.byId(modelId)?.displayName ?: uiText("Local search model")
    }
    Text(name, style = MaterialTheme.typography.titleSmall)
}

@Composable
private fun RelatedModelCapabilities(modelId: String) {
    Text(stringResource(if (supportsSearchMedia(modelId)) R.string.related_media else R.string.related_text),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun RelatedModelLabel(modelId: String) {
    RelatedModelName(modelId)
    RelatedModelCapabilities(modelId)
}

@Composable
internal fun RelatedSourceFilter(filter: String, empty: Boolean, enabled: Boolean, edit: (String) -> Unit) {
    HaloTextField(filter, { edit(it.take(160)) }, VoiceFieldKind.SEARCH,
        Modifier.fillMaxWidth(), enabled = enabled, clearable = true, maxChars = 160,
        label = { Text(uiText("Find sources")) })
    if (empty) {
        Text(stringResource(R.string.related_filter_empty), style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton(onClick = { edit("") }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.related_clear_filter))
        }
    }
}

@Composable
internal fun RelatedSourceConsent(
    selected: Int,
    changed: Boolean,
    compatible: Boolean,
    resetContext: Boolean,
    build: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.related_selected, selected), style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Text(stringResource(if (resetContext) R.string.related_reset_replies else R.string.related_consent),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(enabled = selected in 1..64 && compatible, onClick = build,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(if (changed) R.string.related_allow else R.string.related_update))
        }
    }
}

@Composable
private fun SearchProgress(label: String, modifier: Modifier = Modifier) {
    Row(modifier.heightIn(min = 48.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(Modifier.size(24.dp))
        Text(label, style = MaterialTheme.typography.bodyMedium)
    }
}
