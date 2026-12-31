package com.halo.app.data.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.notebook.WorkspaceObjectLifecycle
import com.halo.app.data.workspace.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.ensureActive
import org.json.JSONObject
import kotlin.math.roundToInt

data class StudioSelectionSnapshot(val projectId: String, val projectRevision: Long, val layerId: String,
    val selection: com.halo.sdk.runtime.ink.InkSelectionContext, val ownerToken: String)

/** Shared local use cases. UI and assistant use identical optimistic revision and source checks. */
class StudioService(private val context: Context, val projects: StudioProjectRepository,
    private val files: WorkspaceFileRepository, private val workspace: WorkspaceRepository,
    private val renderer: StudioRenderer, private val assets: NotebookAssetRepository,
    private val canvases: com.halo.app.data.notebook.NotebookCanvasRepository,
    private val provenance: com.halo.app.data.WorkspaceContextDao, val uiRequests: StudioUiRequests) {
    /** Metadata only; browsing Studio never opens or attaches a canvas document. */
    val availableCanvases = workspace.observe(WorkspaceQuery(types = setOf(
        com.halo.app.data.notebook.WorkspaceObjectType.CANVAS, com.halo.app.data.notebook.WorkspaceObjectType.ARTIFACT)))
        .map { rows -> rows.filter { it.type == com.halo.app.data.notebook.WorkspaceObjectType.CANVAS || it.contentRef.startsWith("canvas:") } }
    suspend fun createCanvas(title: String): String = canvases.create(title)
    private data class Binding(val projectId: String, val token: String)
    private val active = java.util.concurrent.atomic.AtomicReference<Binding?>(null)
    fun attachProject(id: String): String = java.util.UUID.randomUUID().toString().also {
        val previous = active.getAndSet(Binding(id, it))
        val pixels = mutablePixelSelection.value
        if (previous != null && pixels != null && pixels.ownerToken == previous.token) mutablePixelSelection.compareAndSet(pixels, null)
        uiRequests.attached(id)
    }
    fun acknowledgeAttachment(id: String) { if (active.get()?.projectId == id) uiRequests.attached(id) }
    fun detachProject(token: String) {
        val binding = active.get()
        if (binding?.token == token && active.compareAndSet(binding, null)) {
            clearSelection(binding.projectId)
            val pixels = mutablePixelSelection.value
            if (pixels != null && pixels.ownerToken == token) mutablePixelSelection.compareAndSet(pixels, null)
        }
    }
    suspend fun currentProject(): StudioProject? {
        val binding = active.get() ?: return null
        val project = projects.get(binding.projectId)
        return project.takeIf { active.get() == binding }
    }
    private val inkOwner = java.util.concurrent.atomic.AtomicReference<Binding?>(null)
    fun attachInkSelectionOwner(projectId: String, token: String) { inkOwner.set(Binding(projectId, token)) }
    fun detachInkSelectionOwner(token: String) {
        val owner = inkOwner.get()
        if (owner?.token == token && inkOwner.compareAndSet(owner, null)) clearSelection(owner.projectId, token)
    }
    private val selection = java.util.concurrent.atomic.AtomicReference<StudioSelectionSnapshot?>(null)
    fun clearSelection(projectId: String, ownerToken: String? = null) {
        val current = selection.get()
        if (current?.projectId == projectId && (ownerToken == null || current.ownerToken == ownerToken)) selection.compareAndSet(current, null)
    }
    suspend fun publishSelection(projectId: String, layerId: String, baseRevision: Long, ownerToken: String,
        context: com.halo.sdk.runtime.ink.InkSelectionContext, expectedRevision: Long): Boolean {
        val owner = Binding(projectId, ownerToken)
        if (inkOwner.get() != owner) return false
        val project = projects.get(projectId) ?: return false
        // The digest anchor is frozen at input-session start, but publication must
        // still match the revision actually persisted by that session's writer.
        if (project.revision != expectedRevision) return false
        val layer = project.session.current.layers.find { it.id == layerId && it.kind == StudioLayerKind.INK } ?: return false
        val ink = requireNotNull(com.halo.sdk.runtime.ink.InkCodec.decode(layer.ink))
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest((baseRevision.toString() + "\n" + com.halo.sdk.runtime.ink.InkCodec.encode(ink)).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        if (context.workspaceObjectId != projectId || context.pageId != layerId || context.sourceRevision != digest ||
            !context.selectedStrokeIds.all { id -> ink.strokes.any { it.strokeId == id } }) return false
        if (inkOwner.get() != owner) return false
        selection.set(StudioSelectionSnapshot(projectId, project.revision, layerId, context, ownerToken))
        return true
    }
    suspend fun selectedInk(projectId: String): StudioSelectionSnapshot? {
        val snapshot = selection.get()?.takeIf { it.projectId == projectId } ?: return null
        if (projects.get(projectId)?.revision != snapshot.projectRevision ||
            inkOwner.get() != Binding(projectId, snapshot.ownerToken) || selection.get() != snapshot) {
            selection.compareAndSet(snapshot, null); return null
        }
        return snapshot
    }
    suspend fun requestOpen(id: String): StudioUiRequest {
        requireNotNull(projects.get(id)) { "Project unavailable" }
        return uiRequests.offer(id, StudioUiRequestKind.OPEN)
    }
    suspend fun requestAiReview(id: String, revision: Long, prompt: String): StudioUiRequest {
        current(id, revision)
        return uiRequests.offer(id, StudioUiRequestKind.AI_REVIEW, revision, prompt,
            com.halo.sdk.provider.RemoteDispatchContext.provenance.get())
    }
    val availableImages = combine(files.observeFiles(), workspace.observe(WorkspaceQuery())) { sources, objects ->
        val active = objects.mapTo(HashSet()) { it.id.value }
        sources.filter { it.objectId.value in active && it.version != null && it.mimeType.startsWith("image/") &&
            it.studioProjectType() == null && it.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL) }
            .sortedBy { it.displayName.lowercase(java.util.Locale.ROOT) }.take(100)
    }
    suspend fun importImage(projectId: String, expectedRevision: Long, objectId: String, ensureAbsent: Boolean = false, expectedSourceVersion: String? = null): StudioProject {
        val project = current(projectId, expectedRevision)
        val (file, size) = pinnedImage(objectId, expectedSourceVersion)
        val version = requireNotNull(file.sha256)
        if (ensureAbsent && project.session.current.layers.any { it.source == StudioSource(objectId, version) }) return project
        val layer = StudioLayer(name = file.displayName.take(120).ifBlank { "Image" }, kind = StudioLayerKind.IMAGE,
            source = StudioSource(objectId, version))
        val command = if (project.session.current.layers.isEmpty() && !project.session.current.fixedPoster) StudioCommand.Batch(listOf(
            StudioCommand.Resize(size.first, size.second), StudioCommand.Add(layer))) else StudioCommand.Add(layer)
        return projects.apply(projectId, expectedRevision, command) {
            check(workspace.get(WorkspaceObjectId(objectId))?.lifecycle == WorkspaceObjectLifecycle.ACTIVE &&
                files.getFile(WorkspaceObjectId(objectId))?.version == version) { "Image source changed" }
        }
    }
    private suspend fun pinnedImage(objectId: String, expectedSourceVersion: String?): Pair<WorkspaceFile, Pair<Int, Int>> {
        require(workspace.get(WorkspaceObjectId(objectId))?.lifecycle == WorkspaceObjectLifecycle.ACTIVE) { "Image source unavailable" }
        val original = requireNotNull(files.getFile(WorkspaceObjectId(objectId)))
        require(original.mimeType.startsWith("image/") && original.studioProjectType() == null) { "Choose an image" }
        // Pin an immutable bounded managed copy before a layer can refer to mutable external bytes.
        val file = files.pinLocalCopy(WorkspaceObjectId(objectId), expectedSourceVersion ?: requireNotNull(original.version), 20_000_000)
        val version = requireNotNull(file.sha256)
        val size = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(file.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            require(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768) { "Unsupported image dimensions" }
            val scale = minOf(1f, 2048f / maxOf(bounds.outWidth, bounds.outHeight))
            (bounds.outWidth * scale).roundToInt().coerceAtLeast(1) to (bounds.outHeight * scale).roundToInt().coerceAtLeast(1)
        }
        require(files.getFile(WorkspaceObjectId(objectId))?.version == version &&
            workspace.get(WorkspaceObjectId(objectId))?.lifecycle == WorkspaceObjectLifecycle.ACTIVE) { "Image source changed" }
        return file to size
    }
    /** Explicit source handoff creates one independent valid project; it never appends to a previously open project. */
    suspend fun createFromImage(title: String, objectId: String, expectedSourceVersion: String, handoffId: String? = null): StudioProject {
        if (handoffId != null) projects.handoff(objectId, handoffId, expectedSourceVersion, title)?.let { return it }
        val (file, size) = pinnedImage(objectId, expectedSourceVersion)
        val source = StudioSource(objectId, requireNotNull(file.sha256))
        val document = StudioDocument(size.first, size.second, layers = listOf(StudioLayer(name = file.displayName.take(120).ifBlank { "Image" },
            kind = StudioLayerKind.IMAGE, source = source)))
        return projects.create(title, document, sourceImage = source, handoffId = handoffId, observedSourceVersion = expectedSourceVersion, validateSource = {
            require(workspace.get(WorkspaceObjectId(objectId))?.lifecycle == WorkspaceObjectLifecycle.ACTIVE &&
                files.getFile(WorkspaceObjectId(objectId))?.version == source.version) { "Image source changed" }
        })
    }
    suspend fun importAttachment(projectId: String, expectedRevision: Long, noteId: String, attachmentId: String, ensureAbsent: Boolean = false): StudioProject {
        current(projectId, expectedRevision)
        require(workspace.get(WorkspaceObjectId(noteId))?.lifecycle == WorkspaceObjectLifecycle.ACTIVE) { "Image source unavailable" }
        val source = requireNotNull(assets.currentStitchAttachment(noteId, attachmentId)) { "Image attachment unavailable" }
        require(source.type == "IMAGE")
        val existingId = provenance.captureObject(noteId, source.assetId)
        val existing = existingId?.let { files.getFile(WorkspaceObjectId(it)) }
        if (existing != null && existing.ownership == ContentOwnership.HALO_OWNED && existing.sha256 != null &&
            workspace.get(existing.objectId)?.lifecycle == WorkspaceObjectLifecycle.ACTIVE &&
            provenance.provenanceFor(existing.objectId.value)?.metadata?.let { JSONObject(it).optString("operation") } == "studio-import-attachment")
            return importImage(projectId, expectedRevision, existing.objectId.value, ensureAbsent)
        val bytes = assets.readImage(source)
        val metadata = JSONObject().put("operation", "studio-import-attachment").put("attachmentId", attachmentId)
            .put("assetId", source.assetId).toString()
        val file = files.createManagedFile(source.displayName?.take(120)?.ifBlank { null } ?: "Image", source.mimeType,
            bytes, noteId, source.assetId, metadata) {
                current(projectId, expectedRevision)
                require(assets.currentStitchAttachment(noteId, attachmentId) == source) { "Image attachment changed" }
            }
        return importImage(projectId, expectedRevision, file.objectId.value, ensureAbsent)
    }
    internal suspend fun command(project: StudioProject, value: StudioCommand): StudioProject =
        projects.apply(project.id, project.revision, value) {
            if (value is StudioStackEdit || value is StudioCommand.Batch && value.commands.any { it is StudioStackEdit })
                checkImageSources(project.session.current)
        }

    suspend fun edit(id: String, expectedRevision: Long, operation: String, fields: Map<String, Any?>): StudioProject {
        val maskId = if ("selectionId" in fields) {
            require(operation in setOf("retouch_pixels", "select_pixels", "copy_selected_pixels",
                "clear_pixel_selection", "erase_selected_pixels", "smudge_pixels"))
            requireNotNull(fields["selectionId"] as? String).also { require(it.isNotBlank()) }
        } else null
        val args = fields - "selectionId"
        val pixels = if (operation == "retouch_pixels" && args["effect"] == StudioRetouchKind.CUBE.id) {
            val source = StudioSource(requireNotNull(args["objectId"] as? String), requireNotNull(args["sourceVersion"] as? String))
            current(id, expectedRevision)
            require(active.get()?.projectId == id)
            val file = cubeFile(source)
            val cube = withContext(Dispatchers.IO) {
                val job = kotlinx.coroutines.currentCoroutineContext()
                requireNotNull(context.contentResolver.openInputStream(file.uri)).use { input ->
                    StudioColourCube.read(input) { job.ensureActive() }
                }
            }
            studioRetouchEdit(args - "objectId" - "sourceVersion", cube, source)
        } else studioPixelEdit(operation, args)
        if (pixels != null) return applyPixelEdit(id, expectedRevision, pixels) { actual ->
            if (maskId != null || operation == "retouch_pixels" ||
                pixels is StudioPixelEdit.Select && pixels.shape is StudioSelectionRequest.Refine)
                require(maskId == actual?.selectionId) { "Read the current pixel selection first" }
        }
        val project = current(id, expectedRevision)
        if (operation == "delete_selected_ink") {
            require(fields.isEmpty())
            val snapshot = requireNotNull(selectedInk(id)) { "Ink selection is stale. Select it again." }
            check(snapshot.projectRevision == expectedRevision)
            val layer = requireNotNull(project.session.current.layers.find { it.id == snapshot.layerId })
            val ink = requireNotNull(com.halo.sdk.runtime.ink.InkCodec.decode(layer.ink))
            val ids = snapshot.selection.selectedStrokeIds.toSet()
            val result = projects.apply(id, expectedRevision, StudioCommand.Replace(layer.copy(ink =
                com.halo.sdk.runtime.ink.InkCodec.encode(ink.copy(strokes = ink.strokes.filterNot { it.strokeId in ids })))))
            clearSelection(id)
            return result
        }
        return when (val request = StudioEditParser.parse(project.session.current, operation, fields)) {
            is StudioEditRequest.Command -> if (operation == "adjust_photo") projects.apply(id, expectedRevision, request.value) {
                checkImageSources(project.session.current)
            } else command(project, request.value)
            StudioEditRequest.Undo -> projects.undo(id, expectedRevision)
            StudioEditRequest.Redo -> projects.redo(id, expectedRevision)
            is StudioEditRequest.Restore -> projects.restoreVersion(id, expectedRevision, request.revision, ::checkImageSources)
            is StudioEditRequest.Import -> importImage(id, expectedRevision, request.objectId, expectedSourceVersion = request.sourceVersion)
        }
    }
    suspend fun inkBackdrop(document: StudioDocument, layer: StudioLayer): Bitmap = renderer.inkBackdrop(document, layer)
    fun inkWidthFraction(document: StudioDocument, layer: StudioLayer): Float = renderer.inkWidthFraction(document, layer)
    suspend fun previewDocument(document: StudioDocument): Bitmap = renderer.render(document, true)
    /** Scoped playback cache. A 32-frame sequence costs at most 12.5 MiB of RGBA pixels.
     * Each pass shares only this sequence's decoded layer archive. */
    internal suspend fun previewFrames(pages: List<StudioDocument>, start: Int,
        ready: (Int, Bitmap) -> Unit) {
        require(pages.size in 1..StudioDocument.MAX_LAYERS && start in pages.indices)
        val reader = renderer.LayerReader()
        for (i in pages.indices) {
            val position = (i + start) % pages.size
            ready(position, renderer.renderWithSources(pages[position], true, reader, previewEdge = 320))
        }
    }

    internal suspend fun fillBase(document: StudioDocument, preview: Boolean): Bitmap =
        renderer.render(document.copy(recipe = com.halo.app.data.workspace.CanvasImageRecipe(maxEdge = 2048)), preview)

    private val mutablePixelSelection = MutableStateFlow<StudioPixelSelection?>(null)
    internal val pixelSelection = mutablePixelSelection.asStateFlow()

    internal fun currentPixelSelection(id: String, revision: Long): StudioPixelSelection? {
        val attached = active.get() ?: return null
        val selected = mutablePixelSelection.value ?: return null
        return selected.takeIf { it.projectId == id && it.projectRevision == revision &&
            attached.projectId == id && attached.token == it.ownerToken }
    }

    internal suspend fun pixelArtboard(document: StudioDocument, layerId: String?, preview: Boolean): Bitmap {
        val layer = if (layerId == null) null else requireNotNull(document.layers.find { it.id == layerId })
        val source = document.copy(recipe = CanvasImageRecipe(maxEdge = 4096))
        return renderer.render(if (layer == null) source else source.isolated(layer), preview)
    }

    private suspend fun cubeFile(source: StudioSource): WorkspaceFile {
        require(WorkspaceActionIds.isValid(source.objectId) && source.version.length in 1..200)
        val id = WorkspaceObjectId(source.objectId)
        require(workspace.get(id)?.lifecycle == WorkspaceObjectLifecycle.ACTIVE)
        val file = requireNotNull(files.getFile(id))
        require(file.displayName.endsWith(".cube", true) && file.ownership == ContentOwnership.HALO_OWNED &&
            file.sha256 == source.version && file.version == source.version &&
            file.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL))
        return file
    }

    private suspend fun applyPixelEdit(id: String, revision: Long, request: StudioPixelEdit,
                                       verify: (StudioPixelSelection?) -> Unit): StudioProject = when (request) {
        is StudioPixelEdit.Select -> selectPixels(id, revision, request, verify)
        StudioPixelEdit.Clear -> {
            val project = current(id, revision)
            val target = currentPixelSelection(id, revision)
            verify(target)
            target?.let { check(mutablePixelSelection.compareAndSet(it, null)) }
            project
        }
        is StudioPixelEdit.Apply -> applyPixels(id, revision, request, verify)
    }

    internal suspend fun selectPixels(
        id: String, revision: Long, request: StudioPixelEdit.Select, verifySelection: (StudioPixelSelection?) -> Unit = {},
    ): StudioProject {
        val owner = requireNotNull(active.get()).also { require(it.projectId == id) }
        val project = current(id, revision)
        val document = project.session.current
        val old = mutablePixelSelection.value
        val previous = currentPixelSelection(id, revision)
        verifySelection(previous)
        val selected = document.layers.firstOrNull { it.id == document.selectedLayerId && it.inPicture }
        val layerId = if (request.sampleAll) null else requireNotNull(selected) { "Choose an artwork layer first" }.id
        val artboard = pixelArtboard(document, layerId, preview = true)
        val mask = try {
            withContext(Dispatchers.Default) {
                val measured = requireNotNull(studioPixelMask(artboard, request.shape, request.feather,
                    maxOf(document.width, document.height), previous?.mask)) { "Selection is unavailable or unclear" }
                measured.combined(previous?.mask, request.combine)
            }
        } finally { artboard.recycle() }
        current(id, revision)
        check(active.get() == owner) { "Studio project closed" }
        val value = if (mask.hasSelection) StudioPixelSelection(id, revision, owner.token, mask) else null
        check(mutablePixelSelection.compareAndSet(old, value)) { "Selection changed; select again" }
        return project
    }

    internal suspend fun applyPixels(
        id: String, revision: Long, request: StudioPixelEdit.Apply, verifySelection: (StudioPixelSelection?) -> Unit = {},
    ): StudioProject {
        val owner = requireNotNull(active.get()).also { require(it.projectId == id) }
        val initial = current(id, revision)
        val document = initial.session.current
        val selection = currentPixelSelection(id, revision)
        verifySelection(selection)
        val chosen = document.layers.firstOrNull { it.id == document.selectedLayerId && it.inPicture }
        val layer = if (request.operation == StudioPixelOperation.COPY) chosen else
            requireNotNull(chosen?.takeUnless { it.editLocked }) { "Choose an unlocked artwork layer first" }
        val copyResult = request.operation == StudioPixelOperation.COPY || request.operation == StudioPixelOperation.RETOUCH
        if (copyResult) require(document.layers.size < StudioDocument.MAX_LAYERS)
        if (request.operation == StudioPixelOperation.COPY || request.operation == StudioPixelOperation.ERASE) requireNotNull(selection) { "Select pixels first" }
        val sourceLayers = if (layer == null) document.layers.filter { it.inPicture } else listOf(layer)
        val bitmap = pixelArtboard(document, layer?.id, preview = false)
        val bytes = try {
            val changed = withContext(Dispatchers.Default) {
                when (request.operation) {
                    StudioPixelOperation.COPY -> maskStudioPixels(bitmap, requireNotNull(selection).mask, copy = true)
                    StudioPixelOperation.ERASE -> maskStudioPixels(bitmap, requireNotNull(selection).mask, copy = false)
                    StudioPixelOperation.RETOUCH -> studioRetouchPixels(bitmap, requireNotNull(request.retouch),
                        selection?.mask, maxOf(document.width, document.height))
                    StudioPixelOperation.SMUDGE -> smudgeStudioBatches(bitmap, request.strokes, selection?.mask,
                        maxOf(document.width, document.height))
                }
            }
            require(changed) { "No pixels changed" }
            CanvasImageTools.encodeBitmap(bitmap, CanvasImageFormat.PNG)
        } finally { bitmap.recycle() }
        val name = if (copyResult) requireNotNull(request.name) else requireNotNull(layer).name
        var updated: StudioProject? = null
        val metadata = JSONObject().put("operation", request.operation.receipt)
            .put("layerId", layer?.id ?: JSONObject.NULL).put("sourceRevision", revision)
            .apply {
                request.retouch?.let { put("effect", it.kind.id) }
                request.retouch?.source?.let { put("cubeId", it.objectId).put("cubeVersion", it.version) }
            }.toString()
        files.createManagedFile(name.take(100) + ".png", CanvasImageFormat.PNG.mimeType, bytes, id, revision.toString(),
            metadata, published = { file ->
                check(active.get() == owner && currentPixelSelection(id, revision) === selection) { "Artwork or selection changed" }
                val layerId = if (copyResult) java.util.UUID.randomUUID().toString() else requireNotNull(layer).id
                val replacement = StudioLayer(id = layerId, name = name, kind = StudioLayerKind.IMAGE,
                    source = StudioSource(file.objectId.value, requireNotNull(file.sha256)))
                val change = when {
                    !copyResult -> StudioCommand.Replace(replacement.copy(group = layer?.group, clipTo = layer?.clipTo))
                    layer == null -> StudioCommand.Add(replacement)
                    else -> StudioStackEdit.Insert(layer.id, replacement, hideOriginal = request.operation == StudioPixelOperation.RETOUCH)
                }
                updated = projects.apply(id, revision, change)
                check(active.get() == owner) { "Studio project closed" }
            }) {
            current(id, revision)
            check(active.get() == owner && currentPixelSelection(id, revision) === selection) { "Artwork or selection changed" }
            request.retouch?.source?.let { cubeFile(it) }
            for (source in sourceLayers.mapNotNull { it.source }.distinct()) {
                require(workspace.get(WorkspaceObjectId(source.objectId))?.lifecycle == WorkspaceObjectLifecycle.ACTIVE &&
                    files.getFile(WorkspaceObjectId(source.objectId))?.version == source.version) { "Image source changed before applying pixels" }
            }
        }
        val result = requireNotNull(updated)
        if (selection != null) mutablePixelSelection.compareAndSet(selection, selection.copy(projectRevision = result.revision))
        return result
    }

    internal suspend fun fillArtboard(id: String, revision: Long, request: StudioFillRequest, name: String): StudioProject {
        val source = current(id, revision)
        require(source.session.current.layers.size < StudioDocument.MAX_LAYERS)
        val artboard = fillBase(source.session.current, preview = false)
        val bytes = try {
            val layer = renderStudioFill(artboard, request)
            try { CanvasImageTools.encodeBitmap(layer, CanvasImageFormat.PNG) } finally { layer.recycle() }
        } finally { artboard.recycle() }
        val file = files.createManagedFile(name.take(100) + ".png", CanvasImageFormat.PNG.mimeType, bytes, id, revision.toString(),
            JSONObject().put("operation", "studio-fill").put("sourceRevision", revision).toString()) {
            current(id, revision)
        }
        return projects.apply(id, revision, StudioCommand.Add(StudioLayer(name = name.take(120), kind = StudioLayerKind.IMAGE,
            source = StudioSource(file.objectId.value, requireNotNull(file.sha256)))))
    }
    suspend fun preview(id: String, expectedRevision: Long): Bitmap {
        val document = current(id, expectedRevision).session.current
        val bitmap = renderer.render(document, true)
        try {
            checkImageSources(document)
            current(id, expectedRevision)
            return bitmap
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }

    private suspend fun checkImageSources(document: StudioDocument) {
        for (source in document.layers.mapNotNull { it.source }.distinct()) {
            val file = files.getFile(WorkspaceObjectId(source.objectId))
            require(workspace.get(WorkspaceObjectId(source.objectId))?.lifecycle == WorkspaceObjectLifecycle.ACTIVE &&
                file != null && file.version == source.version && file.ownership == ContentOwnership.HALO_OWNED &&
                file.availability in setOf(WorkspaceFileAvailability.OWNED_LOCAL, WorkspaceFileAvailability.AVAILABLE)) { "Image source unavailable or changed" }
        }
    }
    suspend fun aiReference(project: StudioProject): ByteArray {
        current(project.id, project.revision)
        val bitmap = renderer.render(project.session.current, true)
        return try { CanvasImageTools.encodeBitmap(bitmap, CanvasImageFormat.PNG) } finally { bitmap.recycle() }
    }
    /** Keeping a proposal creates an independent project, so local edits made meanwhile are never overwritten. */
    suspend fun keepAiCopy(source: StudioProject, result: com.halo.sdk.provider.AiImageResult, title: String): StudioProject {
        requireNotNull(projects.get(source.id)) { "Original project unavailable" }
        val dimensions = withContext(Dispatchers.IO) {
            require(result.bytes.size in 1..20_000_000)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(result.bytes, 0, result.bytes.size, bounds)
            require(bounds.outWidth in 1..16384 && bounds.outHeight in 1..16384)
            val mime = requireNotNull(bounds.outMimeType)
            require(mime in setOf("image/png", "image/jpeg", "image/webp"))
            Triple(bounds.outWidth, bounds.outHeight, mime)
        }
        require(result.providerId.length in 1..200 && result.modelId.length in 1..500)
        val metadata = JSONObject().put("operation", "studio-ai-proposal-kept").put("projectRevision", source.revision)
            .put("providerReportedId", result.providerId).put("providerReportedModel", result.modelId)
            .put("document", JSONObject(StudioDocumentCodec.encode(source.session.current))).toString()
        val extension = when (dimensions.third) { "image/jpeg" -> "jpg"; "image/webp" -> "webp"; else -> "png" }
        val file = files.createManagedFile(title.take(100) + "." + extension, dimensions.third, result.bytes,
            source.id, source.revision.toString(), metadata) { requireNotNull(projects.get(source.id)) }
        val scale = minOf(1f, 2048f / maxOf(dimensions.first, dimensions.second))
        val document = StudioDocument((dimensions.first * scale).roundToInt().coerceAtLeast(1),
            (dimensions.second * scale).roundToInt().coerceAtLeast(1), layers = listOf(StudioLayer(name = title.take(120),
                kind = StudioLayerKind.IMAGE, source = StudioSource(file.objectId.value, requireNotNull(file.sha256)))))
        return projects.create(title.take(120), document, source.id, source.revision)
    }
    suspend fun insertOutput(canvasId: String, outputId: String, expectedFileVersion: String, expectedCanvasVersion: String? = null): String =
        placeOutput(outputId, expectedFileVersion, canvasId, expectedCanvasVersion ?: boardVersion(canvasId)).nodeId

    internal suspend fun placeOutput(outputId: String, expectedFileVersion: String, canvasId: String?, canvasVersion: String?,
        title: String? = null, requestId: String? = null, guard: () -> Unit = {}):
        com.halo.app.data.notebook.NotebookCanvasRepository.ArtworkPlacement {
        guard()
        val id = WorkspaceObjectId(outputId)
        val file = requireNotNull(files.getFile(id))
        require(file.version == expectedFileVersion && file.ownership == ContentOwnership.HALO_OWNED &&
            file.sha256 == expectedFileVersion && workspace.get(id)?.lifecycle == WorkspaceObjectLifecycle.ACTIVE)
        val origin = requireNotNull(provenance.provenanceFor(outputId))
        val data = JSONObject(origin.metadata)
        val project = file.studioProjectType()
        val pdf = file.mimeType == "application/pdf"
        when (data.optString("operation")) {
            "studio-export" -> require(project == null && file.mimeType in setOf("image/png", "image/jpeg"))
            "studio-project-export" -> {
                val kind = StudioProjectFormat.valueOf(data.getString("format"))
                require(if (pdf) kind in setOf(StudioProjectFormat.PDF, StudioProjectFormat.FLAT_PDF)
                    else kind.canReopen && kind == project)
            }
            else -> error("Choose a saved Studio output")
        }
        if (data.has("sha256")) require(data.getString("sha256") == file.sha256)
        return canvases.placeArtwork(outputId, expectedFileVersion, !pdf, canvasId, canvasVersion, title,
            requestId, guard) { board -> projects.protectBoard(board, outputId) }
    }
    suspend fun boardVersion(canvasId: String) = requireNotNull(canvases.currentVersion(canvasId))

    suspend fun linkFrame(canvasId: String, canvasVersion: String, projectId: String, revision: Long): String =
        canvases.withExpectedVersion(canvasId, canvasVersion) {
            val poster = current(projectId, revision)
            require(poster.session.current.fixedPoster)
            canvases.linkPoster(canvasId, projectId, poster.title)
        }

    data class Frame(val canvasId: String, val canvasVersion: String, val nodeId: String)

    internal suspend fun validateFrame(frame: Frame, id: String, revision: Long) =
        canvases.withExpectedVersion(frame.canvasId, frame.canvasVersion) {
            canvases.requirePosterFrame(frame.canvasId, frame.nodeId, id)
            require(current(id, revision).session.current.fixedPoster)
        }

    internal data class PosterPage(val frame: Frame, val projectId: String, val revision: Long,
        val sources: Set<StudioSource>)

    /** The print owner holds identities only. A poster always renders the saved artboard at its
     * actual revision, without nearby Canvas cards, hidden cels or onion-skin overlays. */
    internal suspend fun printPage(frame: Frame, projectId: String): PosterPage {
        val project = requireNotNull(projects.get(projectId))
        val page = PosterPage(frame, projectId, project.revision,
            project.session.current.layers.mapNotNull { it.source }.toSet())
        checkPrintPage(page)
        return page
    }

    internal suspend fun checkPrintPage(page: PosterPage) {
        validateFrame(page.frame, page.projectId, page.revision)
        val document = current(page.projectId, page.revision).session.current
        check(document.layers.mapNotNull { it.source }.toSet() == page.sources)
        checkImageSources(document)
    }

    internal suspend fun renderPrintPage(page: PosterPage): Bitmap {
        checkPrintPage(page)
        val document = current(page.projectId, page.revision).session.current
        val bitmap = renderer.render(document, false)
        try {
            check(bitmap.width == document.width && bitmap.height == document.height)
            checkPrintPage(page)
            return bitmap
        } catch (failure: Throwable) {
            bitmap.recycle()
            throw failure
        }
    }

    suspend fun openFrame(frame: Frame, id: String, revision: Long): StudioUiRequest {
        validateFrame(frame, id, revision)
        return uiRequests.offer(id, StudioUiRequestKind.OPEN, revision, frame = frame)
    }

    internal suspend fun prepareOutput(id: String, revision: Long, image: CanvasImageFormat?,
        format: StudioProjectFormat?, includeHidden: Boolean = false, includeSources: Boolean = false): StudioOutputProof {
        val project = current(id, revision)
        checkImageSources(project.session.current)
        val output = StudioOutputProof.prepare(context, renderer, project, image, format, includeHidden, includeSources)
        checkImageSources(project.session.current)
        current(id, revision)
        return output
    }

    internal suspend fun publishOutput(proof: StudioOutputProof, frame: Frame? = null): WorkspaceFile {
        val id = proof.projectId
        val revision = proof.revision
        if (frame != null) {
            require(proof.image == CanvasImageFormat.PNG)
            validateFrame(frame, id, revision)
        }
        val project = current(id, revision)
        val page = project.session.current
        page.checkArchiveChoices(proof.project, proof.includeHidden, proof.includeSources)
        if (frame != null) check(proof.width == page.width && proof.height == page.height)
        val metadata = withContext(Dispatchers.Default) {
            check(studioLayerDigest(proof.bytes) == proof.digest)
            JSONObject().apply {
                put("projectId", id)
                put("projectRevision", revision)
                put("width", proof.width)
                put("height", proof.height)
                put("sha256", proof.digest)
                if (frame != null) {
                    put("canvasId", frame.canvasId)
                    put("canvasVersion", frame.canvasVersion)
                    put("nodeId", frame.nodeId)
                }
                if (proof.image != null) {
                    put("operation", "studio-export")
                    val view = page.copy(recipe = page.recipe.copy(format = proof.image))
                    put("document", JSONObject(StudioDocumentCodec.encode(view)))
                } else {
                    put("operation", "studio-project-export")
                    put("format", requireNotNull(proof.project).name)
                    put("embeddedPictures", proof.includeSources)
                    put("hiddenLayers", if (proof.includeHidden) page.hiddenLayerCount() else 0)
                    if (proof.project == StudioProjectFormat.APNG) {
                        val timeline = requireNotNull(page.animation())
                        put("frames", timeline.frames.size)
                        put("durationMs", timeline.durationMs)
                        put("groupId", timeline.group.id)
                    }
                }
            }.toString()
        }
        return files.createManagedFile(project.title.take(100) + "." + proof.extension, proof.mime, proof.bytes,
            id, revision.toString(), metadata, published = {
                check(it.sha256 == proof.digest)
                projects.protectOutput(it.objectId.value, id, page)
            }) {
                if (frame != null) validateFrame(frame, id, revision) else current(id, revision)
                checkImageSources(page)
            }
    }

    suspend fun export(id: String, expectedRevision: Long, format: CanvasImageFormat, frame: Frame? = null): WorkspaceFile {
        if (frame != null) {
            require(format == CanvasImageFormat.PNG)
            validateFrame(frame, id, expectedRevision)
        }
        return publishOutput(prepareOutput(id, expectedRevision, format, null), frame)
    }

    suspend fun exportProject(id: String, expectedRevision: Long, format: StudioProjectFormat,
        includeHidden: Boolean = false, includeSources: Boolean = false): WorkspaceFile {
        val project = current(id, expectedRevision)
        val document = project.session.current
        require(StudioProjectExport.allows(document, format))
        document.checkArchiveChoices(format, includeHidden, includeSources)
        if (format !in setOf(StudioProjectFormat.SVG, StudioProjectFormat.DXF))
            return publishOutput(prepareOutput(id, expectedRevision, null, format, includeHidden, includeSources))
        checkImageSources(document)
        val bytes = withContext(Dispatchers.Default) { StudioProjectExport.encode(document, format) }
        val metadata = JSONObject().put("operation", "studio-project-export").put("projectId", id)
            .put("projectRevision", expectedRevision).put("format", format.name)
            .put("embeddedPictures", false).put("hiddenLayers", 0).toString()
        return files.createManagedFile(project.title.take(100) + "." + format.extension, format.mime, bytes,
            id, expectedRevision.toString(), metadata,
            published = { projects.protectOutput(it.objectId.value, id, document) }) {
                current(id, expectedRevision)
                checkImageSources(document)
            }
    }

    private suspend fun layerBytes(uri: android.net.Uri, verify: () -> Unit): ByteArray = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val job = kotlinx.coroutines.currentCoroutineContext()
        verify()
        requireNotNull(context.contentResolver.openInputStream(uri)).use { input ->
            input.studioBytes { job.ensureActive() }
        }.also { verify() }
    }

    private val filePreviews = kotlinx.coroutines.sync.Semaphore(1)

    /** Read one selected Workspace file without attaching its project or displaying hidden artwork. */
    internal suspend fun inspectArtwork(file: WorkspaceFile, firstOnly: Boolean = false, maxEdge: Int = 640, verify: () -> Unit): StudioFileArtwork =
        filePreviews.withPermit { withContext(Dispatchers.IO) {
            suspend fun verifyFile() {
                verify()
                check(file.version != null && workspace.get(file.objectId)?.lifecycle == WorkspaceObjectLifecycle.ACTIVE &&
                    files.getFile(file.objectId) == file && file.availability in setOf(
                        WorkspaceFileAvailability.OWNED_LOCAL, WorkspaceFileAvailability.AVAILABLE))
            }
            verifyFile()
            val bytes = layerBytes(file.uri, verify)
            if (file.sha256 != null) require(studioLayerDigest(bytes) == file.sha256)
            val job = kotlinx.coroutines.currentCoroutineContext()
            val type = requireNotNull(file.studioProjectType())
            require(studioLayerType(bytes) == type)
            val result = if (type == StudioProjectFormat.HALO) {
                val pack = StudioPackage.read(bytes, { job.ensureActive() }, decode = false)
                val page = pack.page
                val preview = renderer.renderWithSources(page, true, renderer.LayerReader(pack), maxEdge)
                StudioFileArtwork(type, page.layers.size, page.hiddenLayerCount(), page.width, page.height, preview)
            } else if (type == StudioProjectFormat.APNG) {
                val animation = StudioFrameFile.read(bytes) { job.ensureActive() }
                val movie = if (firstOnly) null else animation.preview { job.ensureActive() }
                StudioFileArtwork(type, animation.count, 0, animation.width, animation.height,
                    movie?.slides?.first() ?: animation.bitmap(0, maxEdge.coerceIn(128, 640)) { job.ensureActive() }, movie)
            } else {
                val page = StudioLayerFile.read(bytes, type) { job.ensureActive() }
                val counts = page.document(StudioSource("preview", "local"))
                StudioFileArtwork(type, page.layers.size, counts.hiddenLayerCount(), page.width, page.height,
                    page.composite(maxEdge.coerceIn(128, 640)) { job.ensureActive() })
            }
            try {
                verifyFile()
                result
            } catch (failure: Throwable) {
                result.motion?.slides?.forEach { it.recycle() } ?: result.image.recycle()
                throw failure
            }
        } }

    private fun frameTitle(number: Int) = context.getString(com.halo.app.R.string.desk_frame_name, number)

    private fun restoreArtwork(bytes: ByteArray, type: StudioProjectFormat, title: String, ref: StudioSource,
        check: () -> Unit): StudioDocument = when (type) {
        StudioProjectFormat.HALO -> StudioPackage.read(bytes, check).bind(ref)
        StudioProjectFormat.APNG -> {
            val movie = StudioFrameFile.read(bytes, check)
            movie.validate(check)
            movie.document(ref, title, ::frameTitle)
        }
        else -> StudioLayerFile.read(bytes, type, check).document(ref)
    }

    /** Previewing a picker result attaches no project, bytes or persistent grant. */
    internal suspend fun inspectLayers(uri: android.net.Uri, verify: () -> Unit) = withContext(Dispatchers.IO) {
        val bytes = layerBytes(uri, verify)
        val type = studioLayerType(bytes)
        val job = kotlinx.coroutines.currentCoroutineContext()
        if (type == StudioProjectFormat.APNG) {
            val file = StudioFrameFile.read(bytes) { job.ensureActive() }
            val movie = file.preview { job.ensureActive() }
            verify()
            return@withContext StudioLayerImport(uri, studioLayerDigest(bytes), type, file.width, file.height,
                List(file.count) { frameTitle(it + 1) }, 0, movie.slides.first().studioPng(), movie)
        }
        if (type == StudioProjectFormat.HALO) {
            val pack = StudioPackage.read(bytes, { job.ensureActive() })
            val page = pack.page
            val thumbnail = renderer.renderWithSources(page, true, renderer.LayerReader(pack), 512).using { it.studioPng() }
            verify()
            return@withContext StudioLayerImport(uri, studioLayerDigest(bytes), type, page.width, page.height,
                page.layers.map { it.name }, page.hiddenLayerCount(), thumbnail)
        }
        val page = StudioLayerFile.read(bytes, type) { job.ensureActive() }
        val thumbnail = page.composite(512) { job.ensureActive() }.using { it.studioPng() }
        verify()
        StudioLayerImport(uri, studioLayerDigest(bytes), type, page.width, page.height, page.layers.map { it.name },
            page.document(StudioSource("preview", "local")).hiddenLayerCount(), thumbnail)
    }

    internal suspend fun keepLayers(review: StudioLayerImport, title: String, verify: () -> Unit): StudioProject =
        withContext(Dispatchers.IO) {
            require(title.isNotBlank() && title.length <= 120)
            val bytes = layerBytes(review.uri, verify)
            check(studioLayerDigest(bytes) == review.digest) { "Source changed after preview" }
            val job = kotlinx.coroutines.currentCoroutineContext()
            require(studioLayerType(bytes) == review.format)
            val page = restoreArtwork(bytes, review.format, title, StudioSource("review", review.digest)) { job.ensureActive() }
            verify()
            var result: StudioProject? = null
            files.importLayeredSource(title.take(96) + "." + review.format.extension, review.format.mime, bytes) { source ->
                verify()
                val ref = StudioSource(source.objectId.value, requireNotNull(source.sha256))
                require(ref.version == review.digest)
                val document = page.copy(layers = page.layers.map { if (it.source == null) it else it.copy(source = ref) })
                result = projects.create(title, document, archive = ref, validateSource = { verify() })
                verify()
            }
            requireNotNull(result)
        }

    internal suspend fun fromSavedLayers(title: String, objectId: String, version: String,
        format: StudioProjectFormat, handoff: String?, verify: () -> Unit = {}): StudioProject = withContext(Dispatchers.IO) {
        verify()
        require(format.canReopen && version.length in 1..200)
        val id = WorkspaceObjectId(objectId)
        require(workspace.get(id)?.lifecycle == WorkspaceObjectLifecycle.ACTIVE)
        val source = requireNotNull(files.getFile(id))
        require(source.version == version && source.ownership == ContentOwnership.HALO_OWNED &&
            source.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL))
        val bytes = layerBytes(source.uri, verify)
        require(studioLayerType(bytes) == format && studioLayerDigest(bytes) == version)
        if (handoff != null) projects.handoff(objectId, handoff, version, title)?.let { return@withContext it }
        val job = kotlinx.coroutines.currentCoroutineContext()
        val ref = StudioSource(objectId, version)
        val document = restoreArtwork(bytes, format, title, ref) { job.ensureActive() }
        projects.create(title, document, archive = ref, observedSourceVersion = version, handoffId = handoff, validateSource = {
            verify()
            require(workspace.get(id)?.lifecycle == WorkspaceObjectLifecycle.ACTIVE && files.getFile(id) == source)
            checkImageSources(document)
            verify()
        })
    }

    internal suspend fun restoreProjectFile(uri: android.net.Uri, title: String, dxf: Boolean, verify: () -> Unit): StudioProject {
        require(uri.scheme == "content" && title.isNotBlank())
        return withContext(Dispatchers.IO) {
            verify()
            if (dxf) {
                val document = requireNotNull(context.contentResolver.openInputStream(uri)).use { StudioDxfImport.read(it) }
                return@withContext projects.create(title.take(120), document, validateSource = { verify() })
            }
            val job = kotlinx.coroutines.currentCoroutineContext()
            val bytes = layerBytes(uri, verify)
            val pack = StudioPackage.read(bytes, { job.ensureActive() })
            verify()
            if (!pack.hasPictures) return@withContext projects.create(title.take(120), pack.plain(), validateSource = { verify() })
            var created: StudioProject? = null
            files.importLayeredSource(title.take(96) + ".halo", StudioProjectFormat.HALO.mime, bytes) { source ->
                verify()
                val ref = StudioSource(source.objectId.value, requireNotNull(source.sha256))
                require(ref.version == studioLayerDigest(bytes))
                created = projects.create(title.take(120), pack.bind(ref), archive = ref, validateSource = { verify() })
                verify()
            }
            requireNotNull(created)
        }
    }

    private suspend fun current(id: String, expectedRevision: Long): StudioProject = requireNotNull(projects.get(id)) {
        "Project unavailable"
    }.also { check(it.revision == expectedRevision) { "Project changed. Reopen it before continuing." } }
}
