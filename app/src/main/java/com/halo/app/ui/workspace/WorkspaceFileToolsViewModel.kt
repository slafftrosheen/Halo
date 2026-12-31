package com.halo.app.ui.workspace

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.halo.app.data.notebook.*
import com.halo.app.data.workspace.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.toolkit.SheetNoteDraft
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*

internal data class WorkspaceFileToolsState(val selected: WorkspaceFileToolsObject? = null, val file: WorkspaceFile? = null,
    val text: WorkspaceTextDocument? = null, val annotations: WorkspacePdfAnnotations? = null,
    val receipt: WorkspaceBatchReceipt? = null, val recovery: RecoveryDraft? = null,
    val loading: Boolean = false, val busy: Boolean = false, val error: Boolean = false, val cancelled: Boolean = false,
    val failure: FileToolFailure? = null, val operation: FileToolOperation? = null,
    val output: WorkspaceFile? = null, val textHistory: WorkspaceTextDocuments.HistoryStatus = WorkspaceTextDocuments.HistoryStatus())

internal data class OfficeLibraryStatus(val objectsLoading: Boolean = true, val filesLoading: Boolean = true,
    val objectsError: Boolean = false, val filesError: Boolean = false,
    val sheetsLoading: Boolean = true, val sheetsError: Boolean = false) {
    val refreshing get() = objectsLoading || filesLoading || sheetsLoading
    val failed get() = objectsError || filesError || sheetsError
}

internal class FileToolInkEdit(val note: WorkspacePdfAnnotations, val file: WorkspaceFile, var recovery: CanvasDrawingDraft?)
internal class FileToolImageEdit(val sources: List<WorkspaceFile>, val batch: Boolean) {
    val session = com.halo.app.ui.instruments.PhotoSession(CanvasImageRecipe())
}

/** Screen adapter only. Mutations use the same revision/source contracts as assistant actions. */
@OptIn(ExperimentalCoroutinesApi::class)
internal class WorkspaceFileToolsViewModel(val tools: WorkspaceFileTools, initialId: String? = null,
    private val savedState: SavedStateHandle = SavedStateHandle()) : ViewModel() {
    private val mutable = MutableStateFlow(WorkspaceFileToolsState())
    val state = mutable.asStateFlow()
    // Keep references and edit values only. After process loss the owners reload their own recovery records.
    val inkEdit = androidx.compose.runtime.mutableStateOf<FileToolInkEdit?>(null)
    val photoEdit = androidx.compose.runtime.mutableStateOf<FileToolImageEdit?>(null)
    val pdfEdit = androidx.compose.runtime.mutableStateOf<FilePdfSession?>(null)
    val rangeNote = androidx.compose.runtime.mutableStateOf<SheetNoteDraft?>(null)
    val videoEdit = androidx.compose.runtime.mutableStateOf<FileVideoSession?>(null)
    val extracting = androidx.compose.runtime.mutableStateOf<WorkspaceFile?>(null)
    fun reviewPdf(file: WorkspaceFile) { pdfEdit.value = FilePdfSession(file, tools.media.pdfCopies.authority) }
    fun reviewVideo(file: WorkspaceFile) { videoEdit.value = FileVideoSession(file, tools.media.video.authority) }
    private val libraryRevision = MutableStateFlow(0L)
    private val mutableLibraryStatus = MutableStateFlow(OfficeLibraryStatus())
    val libraryStatus = mutableLibraryStatus.asStateFlow()
    val sheetIds = libraryRevision.flatMapLatest {
        tools.text.observeSheetIds()
            .onStart { mutableLibraryStatus.update { it.copy(sheetsLoading = true, sheetsError = false) } }
            .map { it.toSet() }
            .onEach { mutableLibraryStatus.update { it.copy(sheetsLoading = false, sheetsError = false) } }
            .catch {
                mutableLibraryStatus.update { it.copy(sheetsLoading = false, sheetsError = true) }
                emit(emptySet())
            }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    val objects = libraryRevision.flatMapLatest {
        tools.workspace.observe(WorkspaceQuery(types = setOf(WorkspaceObjectType.FILE, WorkspaceObjectType.NOTE)))
            .onStart { mutableLibraryStatus.update { it.copy(objectsLoading = true, objectsError = false) } }
            .onEach { mutableLibraryStatus.update { it.copy(objectsLoading = false, objectsError = false) } }
            .catch { mutableLibraryStatus.update { it.copy(objectsLoading = false, objectsError = true) } }
    }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val files = libraryRevision.flatMapLatest {
        tools.files.observeFiles()
            .onStart { mutableLibraryStatus.update { it.copy(filesLoading = true, filesError = false) } }
            .onEach { mutableLibraryStatus.update { it.copy(filesLoading = false, filesError = false) } }
            .catch { mutableLibraryStatus.update { it.copy(filesLoading = false, filesError = true) } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    fun retryLibrary() { libraryRevision.value += 1 }
    private var selectedId: String? = null
    val selectedObjectId: String? get() = selectedId
    private var observation: Job? = null
    private var operationJob: Job? = null
    private var activeBatchId: String? = null
    private var recoverySequence = 0L
    private data class DrawingRecovery(val id: String, val revision: Long, val pages: Map<Int, String>, val sequence: Long)
    private val recoveryWrites = Channel<DrawingRecovery>(Channel.CONFLATED)
    init {
        val interrupted = FileToolOperation.entries.find { it.name == savedState.get<String>("fileToolsPending") }
        (savedState.get<String>("fileToolsObject") ?: initialId)?.let(::open)
        if (interrupted != null) viewModelScope.launch {
            operationJob?.join()
            if (!mutable.value.error) mutable.value = mutable.value.copy(error = true,
                failure = FileToolFailure(interrupted, interrupted = true))
        }
        viewModelScope.launch {
            for (draft in recoveryWrites) {
                try { tools.annotations.saveRecovery(draft.id, draft.revision, draft.pages, draft.sequence) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) {
                    // A completed save can legitimately win a queued recovery write. Never recreate its stale draft.
                    if (runCatching { tools.annotations.get(draft.id)?.revision == draft.revision }.getOrDefault(false) && selectedId == draft.id)
                        mutable.value = mutable.value.copy(error = true, failure = FileToolFailure(FileToolOperation.ANNOTATE))
                }
            }
        }
    }
    fun saveRangeNote(draft: SheetNoteDraft, preview: SheetNoteTransfer) = operation(FileToolOperation.CREATE) {
        draft.failed = false
        try {
            val result = tools.text.saveRangeNote(preview.selection, preview.proof) {
                draft.lease.verify(Graph.applicationContext, Graph.haloPause)
                check(rangeNote.value === draft && draft.selection() == preview.selection && draft.saved == null)
                check(selectedId == draft.id && mutable.value.text?.revision == draft.revision)
            }
            draft.saved = result
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { draft.failed = true }
    }
    fun saveSheetReport(selection: SheetChartSelection, kind: SheetChartKind, labels: SheetReportLabels = SheetReportLabels(), saved: (String, Long) -> Unit) = operation(FileToolOperation.CREATE) {
        val receipt = tools.text.sheetReports.save(selection, kind, labels)
        saved(receipt.getString("reportId"), receipt.getLong("reportRevision"))
    }
    fun openSheet(continuity: WorkspaceContinuity, id: String, version: String, navigate: (String) -> Unit) =
        operation(FileToolOperation.OPEN) { navigate(continuity.sheetRoute(id, version.toLong())) }
    fun open(id: String) = operation(FileToolOperation.OPEN) {
        observation?.cancel(); selectedId = id; savedState["fileToolsObject"] = id
        mutable.value = WorkspaceFileToolsState(loading = true, busy = true)
        tools.prepareForEditing(id)
        observe(id, true)
    }
    fun openStudioSource(file: WorkspaceFile, onReady: (WorkspaceFileVersion) -> Unit) =
        operation(FileToolOperation.OPEN) {
            require(selectedId == file.objectId.value && file.version == mutable.value.selected?.version)
            val lease = com.halo.app.di.ManualDependencyGraph.kidsPreferences.adultActionRevision()
            verifyStudioImport(lease)
            val pinned = tools.versions.pin(reference(file), com.halo.app.data.studio.STUDIO_LAYER_BYTES.toLong())
            verifyStudioImport(lease)
            refresh(file.objectId.value)
            val current = mutable.value.selected
            if (selectedId == file.objectId.value && current?.version == pinned.version) {
                verifyStudioImport(lease)
                onReady(reference(pinned))
            }
        }

    fun preparePdf(file: WorkspaceFile, guard: () -> Unit, onReady: (WorkspaceFile) -> Unit) =
        operation(FileToolOperation.PREVIEW) {
            guard()
            require(file.mimeType == "application/pdf" && selectedId == file.objectId.value)
            val pinned = tools.versions.pin(reference(file), PDF_COPY_INPUT_LIMIT)
            guard()
            refresh(file.objectId.value)
            if (selectedId == file.objectId.value) onReady(pinned)
        }

    suspend fun keepReviewedPdf(
        draft: PdfCopyDraft, bytes: ByteArray, included: List<Int>, archive: Boolean, masked: Boolean,
    ): WorkspaceFile {
        check(!mutable.value.busy && selectedId == draft.source.objectId)
        val saved = tools.media.pdfCopies.keep(draft, bytes, included, archive, masked)
        if (selectedId == draft.source.objectId) mutable.value = mutable.value.copy(output = saved)
        return saved
    }

    fun prepareVideo(file: WorkspaceFile, guard: () -> Unit, onReady: (WorkspaceFile) -> Unit) =
        operation(FileToolOperation.PREVIEW) {
            guard()
            require(file.mimeType in videoTypes && selectedId == file.objectId.value)
            val pinned = tools.versions.pin(reference(file), VIDEO_INPUT_LIMIT)
            guard()
            refresh(file.objectId.value)
            if (selectedId == file.objectId.value) onReady(pinned)
        }
    fun saveVideoCaptions(session: FileVideoSession, copy: VideoCaptionCopy, input: WorkspaceFileVersion?,
        clip: VideoCutResult?, guard: () -> Unit, onSaved: (WorkspaceFile) -> Unit) =
        operation(FileToolOperation.CREATE) {
            require(videoEdit.value === session && selectedId == session.file.objectId.value)
            val saved = tools.media.video.saveCaptions(reference(session.file), copy, input, clip, guard)
            if (videoEdit.value === session && selectedId == session.file.objectId.value) onSaved(saved)
        }
    fun trimVideo(file: WorkspaceFile, cut: VideoCut, guard: () -> Unit, onSaved: (VideoCutResult) -> Unit) =
        operation(FileToolOperation.TRANSFORM) {
            require(selectedId == file.objectId.value)
            val result = tools.media.video.trim(reference(file), cut, guard)
            mutable.value = mutable.value.copy(output = result.file)
            onSaved(result)
        }
    fun prepareImages(files: List<WorkspaceFile>, onReady: (List<WorkspaceFile>) -> Unit) = operation(FileToolOperation.PREVIEW) {
        require(files.size in 1..6)
        val pinned = files.map { tools.versions.pin(reference(it)) }
        onReady(pinned)
    }
    private fun observe(id: String, keepBusy: Boolean) {
        observation?.cancel(); selectedId = id; savedState["fileToolsObject"] = id
        mutable.value = WorkspaceFileToolsState(loading = true, busy = keepBusy)
        observation = viewModelScope.launch {
            try {
                combine(tools.workspace.observe(), tools.files.observeFile(WorkspaceObjectId(id)), tools.text.documents.observe(id)) { _, _, _ -> Unit }
                    .collect { refresh(id) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutable.value = mutable.value.copy(selected = null, file = null, text = null, annotations = null,
                receipt = null, recovery = null, loading = false, error = true, failure = FileToolFailure(FileToolOperation.OPEN)) }
        }
    }
    private suspend fun refresh(id: String) {
        val snapshot = tools.snapshot(id)
        val selected = snapshot.selected; val file = snapshot.file; val text = snapshot.text
        val annotations = snapshot.annotations; val receipt = snapshot.receipt; val recovery = snapshot.recovery
        recoverySequence = maxOf(recoverySequence, recovery?.sequence ?: 0L)
        if (selectedId == id) mutable.value = mutable.value.copy(selected = selected, file = file, text = text,
            annotations = annotations, receipt = receipt, recovery = recovery, loading = false,
            textHistory = text?.let { tools.text.historyStatus(it.id, it.revision) } ?: WorkspaceTextDocuments.HistoryStatus())
    }
    fun closeSelection() {
        if (mutable.value.busy) return
        inkEdit.value = null
        photoEdit.value = null
        videoEdit.value = null
        pdfEdit.value = null
        extracting.value = null
        observation?.cancel(); selectedId = null; savedState["fileToolsObject"] = null
        mutable.value = WorkspaceFileToolsState()
    }
    fun create(title: String, format: WorkspaceTextFormat, text: String = "") = operation(FileToolOperation.CREATE) {
        observe(tools.text.create(title, format, text).id, true)
    }
    fun importFile(uri: Uri) = operation(FileToolOperation.IMPORT) { observe(tools.files.importFile(uri).objectId.value, true) }
    fun importText(file: WorkspaceFile) = operation(FileToolOperation.IMPORT) {
        observe(tools.text.import(file.objectId.value, requireNotNull(file.version)).id, true)
    }
    fun importCsv(uri: Uri) = operation(FileToolOperation.IMPORT) {
        val file = tools.files.importFile(uri)
        require(WorkspaceTextFormat.fromFile(file.displayName, file.mimeType) == WorkspaceTextFormat.CSV)
        observe(tools.text.import(file.objectId.value, requireNotNull(file.version)).id, true)
    }
    fun editCsv(id: String, revision: Long, command: WorkspaceCsvCommand, onSaved: () -> Unit = {}) = operation(FileToolOperation.EDIT) {
        tools.text.editCsv(id, revision, command); refresh(id); onSaved()
    }
    fun updateSheetBookmark(document: WorkspaceTextDocument, item: SheetBookmark, remove: Boolean, onSaved: () -> Unit) =
        operation(FileToolOperation.EDIT) {
            tools.text.updateSheetBookmark(document.id, document.revision, item, remove)
            onSaved()
        }
    fun setSheetEntryRule(document: WorkspaceTextDocument, rule: HaloSheetEntryRule?, onSaved: () -> Unit) = operation(FileToolOperation.EDIT) {
        tools.text.setSheetEntryRule(document.id, document.revision, rule); onSaved()
    }
    fun undoText(document: WorkspaceTextDocument) = operation(FileToolOperation.EDIT) { tools.text.undo(document.id, document.revision); refresh(document.id) }
    fun redoText(document: WorkspaceTextDocument) = operation(FileToolOperation.EDIT) { tools.text.redo(document.id, document.revision); refresh(document.id) }
    fun exportText(selected: WorkspaceFileToolsObject, format: WorkspaceTextFormat) = operation(FileToolOperation.EXPORT) {
        mutable.value = mutable.value.copy(output = tools.text.exportNote(selected.id, selected.version.toLong(), format))
    }
    fun transform(file: WorkspaceFile, recipe: CanvasImageRecipe) = operation(FileToolOperation.TRANSFORM) {
        val saved = tools.media.transform(reference(file), recipe)
        mutable.value = mutable.value.copy(output = saved)
        if (photoEdit.value?.sources == listOf(file)) photoEdit.value = null
    }
    fun batch(title: String, files: List<WorkspaceFile>, recipe: CanvasImageRecipe) = operation(FileToolOperation.BATCH) {
        activeBatchId = null
        val receipt = tools.media.batch(title, files.map(::reference), recipe) { started ->
            activeBatchId = started.id
            photoEdit.value = null
            observe(started.id, true)
        }
        mutable.value = mutable.value.copy(receipt = receipt)
    }
    fun collage(files: List<WorkspaceFile>, recipe: CanvasStitchRecipe) = operation(FileToolOperation.TRANSFORM) {
        mutable.value = mutable.value.copy(output = tools.media.collage(files.map(::reference), recipe))
    }
    fun extractPdfPage(file: WorkspaceFile, page: Int) = operation(FileToolOperation.EXPORT) {
        val result = tools.media.extractPdfPageImage(reference(file), page)
        mutable.value = mutable.value.copy(output = result)
        extracting.value = null
    }
    fun createAnnotations(file: WorkspaceFile, title: String) = operation(FileToolOperation.ANNOTATE) {
        observe(tools.annotations.create(reference(file), title).id, true)
    }
    fun saveAnnotations(note: WorkspacePdfAnnotations, pages: Map<Int, String>) = operation(FileToolOperation.ANNOTATE) {
        val sequence = recoverySequence
        val saved = tools.annotations.setPages(note.id, note.revision, pages, sequence)
        if (inkEdit.value?.note == note) inkEdit.value = null
        if (selectedId == note.id) {
            mutable.value = mutable.value.copy(annotations = saved, recovery = null)
            refresh(note.id)
        }
    }
    fun keepDrawingRecovery(note: WorkspacePdfAnnotations, draft: CanvasDrawingDraft) {
        if (mutable.value.busy) return
        if (draft.original != note.block.text || draft.fileVersion != null && draft.fileVersion != note.source.version) { reportError(); return }
        inkEdit.value?.takeIf { it.note == note }?.recovery = draft
        val sequence = ++recoverySequence
        if (recoveryWrites.trySend(DrawingRecovery(note.id, note.revision, draft.pages.toMap(), sequence)).isFailure) reportError()
    }
    fun exportAnnotation(note: WorkspacePdfAnnotations, page: Int) = operation(FileToolOperation.EXPORT) {
        mutable.value = mutable.value.copy(output = tools.annotations.exportPageImage(note.id, note.revision, page))
    }
    fun openOutput(source: WorkspaceFileVersion) = operation(FileToolOperation.OPEN) {
        mutable.value = mutable.value.copy(output = tools.versions.current(source))
    }
    fun attach(canvasId: String, source: WorkspaceFileToolsObject, onInserted: (String) -> Unit) = operation(FileToolOperation.INSERT) {
        onInserted(tools.attachToCanvas(canvasId, source.id, source.version))
    }
    fun attachOutput(canvasId: String, output: WorkspaceFile, onInserted: (String) -> Unit) = operation(FileToolOperation.INSERT) {
        onInserted(tools.attachToCanvas(canvasId, output.objectId.value, requireNotNull(output.version)))
    }
    fun dismissOutput() { mutable.value = mutable.value.copy(output = null) }
    fun cancelOperation() { operationJob?.cancel() }
    fun dismissError() { mutable.value = mutable.value.copy(error = false, cancelled = false, failure = null) }
    fun reportError() { mutable.value = mutable.value.copy(error = true, failure = FileToolFailure(FileToolOperation.EDIT)) }
    private fun reference(file: WorkspaceFile) = WorkspaceFileVersion(file.objectId.value, requireNotNull(file.version))
    private fun operation(kind: FileToolOperation, block: suspend () -> Unit) {
        if (mutable.value.busy) return
        savedState["fileToolsPending"] = kind.name
        mutable.value = mutable.value.copy(busy = true, error = false, cancelled = false, failure = null, operation = kind)
        operationJob = viewModelScope.launch {
            try { block(); savedState["fileToolsPending"] = null }
            catch (cancelled: CancellationException) {
                withContext(NonCancellable) { activeBatchId?.let { id -> runCatching { refresh(id) } } }
                savedState["fileToolsPending"] = null
                mutable.value = mutable.value.copy(cancelled = true, loading = false, failure = FileToolFailure(kind, interrupted = true))
                throw cancelled
            }
            catch (failure: Exception) {
                savedState["fileToolsPending"] = null
                mutable.value = mutable.value.copy(error = true, loading = false,
                    failure = FileToolFailure(kind, accessUnavailable = failure is SecurityException))
            }
            finally { activeBatchId = null; mutable.value = mutable.value.copy(busy = false, operation = null) }
        }
    }
    class Factory(private val tools: WorkspaceFileTools, private val initialId: String?, private val savedState: SavedStateHandle) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(WorkspaceFileToolsViewModel::class.java))
            return WorkspaceFileToolsViewModel(tools, initialId, savedState) as T
        }
    }
}
