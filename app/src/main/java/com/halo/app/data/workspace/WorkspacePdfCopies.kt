package com.halo.app.data.workspace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import com.halo.app.cross.ImageOnlyPdf
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

internal const val PDF_COPY_INPUT_LIMIT = 32L * 1024 * 1024

internal data class PdfCopyPage(val page: Int, val quarterTurns: Int = 0) {
    init { require(page in 1..1_000_000 && quarterTurns in 0..3) }
    fun rotate() = copy(quarterTurns = (quarterTurns + 1) % 4)
}

/** The order of inclusion defines the output pages. Moving a page also moves its rotation. */
internal data class PdfCopyOrder(val pages: List<PdfCopyPage> = emptyList()) {
    init {
        require(pages.size <= CanvasPdfPageSelection.MAX_PAGES)
        require(pages.distinctBy { it.page }.size == pages.size)
    }
    val numbers get() = pages.map { it.page }
    // Leave room for preview bitmaps, the masking buffer and post-encode verification on a phone.
    val maxEdge get() = when (pages.size) { 1 -> 2048; 2, 3 -> 1500; else -> 1024 }
    fun arrange(numbers: List<Int>): PdfCopyOrder {
        val existing = pages.associateBy { it.page }
        return PdfCopyOrder(numbers.map { existing[it] ?: PdfCopyPage(it) })
    }
    fun toggle(page: Int) = if (page in numbers) arrange(numbers - page) else arrange(numbers + page)
    fun rotate(page: Int) = PdfCopyOrder(pages.map { if (it.page == page) it.rotate() else it })
    fun move(page: Int, offset: Int): PdfCopyOrder {
        val start = numbers.indexOf(page)
        if (start < 0 || offset !in setOf(-1, 1) || start + offset !in pages.indices) return this
        return PdfCopyOrder(pages.toMutableList().apply { add(start + offset, removeAt(start)) })
    }
    fun included(numbers: List<Int>): List<PdfCopyPage> {
        require(numbers.isNotEmpty())
        return pages.filter { it.page in numbers }.also { selected -> require(selected.map { it.page } == numbers) }
    }
}

internal class PdfCopyDraft(
    val source: WorkspaceFileVersion, val sha: String, val order: PdfCopyOrder,
    val images: List<Bitmap>, val guard: () -> Unit,
) {
    private val revisions = images.map { it.generationId }
    fun checkCurrent() {
        guard()
        check(images.size == revisions.size && images.indices.all {
            !images[it].isRecycled && revisions[it] == images[it].generationId
        })
    }
}

/** Raster copies have no PDF object streams from the source. Extraction and vector notes remain separate. */
internal class WorkspacePdfCopies(
    private val context: Context, private val files: WorkspaceFileRepository,
    private val versions: WorkspaceFileVersions, val authority: () -> (() -> Unit),
) {
    private val rendering = Mutex()

    private suspend fun local(source: WorkspaceFileVersion) = versions.current(source).also {
        require(it.mimeType == "application/pdf" && it.uri.scheme == "content" &&
            it.ownership == ContentOwnership.HALO_OWNED && it.sha256 != null &&
            (it.sizeBytes ?: 0L) in 1L..PDF_COPY_INPUT_LIMIT)
    }

    suspend fun validate(draft: PdfCopyDraft, checkBytes: Boolean = false) {
        currentCoroutineContext().ensureActive()
        draft.checkCurrent()
        check(local(draft.source).sha256 == draft.sha)
        if (checkBytes) check(versions.pin(draft.source, PDF_COPY_INPUT_LIMIT).sha256 == draft.sha)
        draft.checkCurrent()
    }

    suspend fun prepare(
        source: WorkspaceFileVersion, plan: PdfCopyOrder, guard: () -> Unit = authority(),
    ): PdfCopyDraft = rendering.withLock {
        val order = PdfCopyOrder(plan.pages.toList())
        require(order.pages.isNotEmpty())
        val result = mutableListOf<Bitmap>()
        try {
            withContext(Dispatchers.IO) {
                guard()
                val file = local(source)
                val sha = requireNotNull(file.sha256)
                check(versions.pin(source, PDF_COPY_INPUT_LIMIT).sha256 == sha)
                val count = CanvasPdfPageTools.pageCount(context, file)
                require(order.pages.all { it.page <= count })
                for (selection in order.pages) {
                    ensureActive()
                    guard()
                    val raw = CanvasPdfPageTools.exportBitmap(context, file, selection.page, order.maxEdge)
                    if (selection.quarterTurns == 0) result.add(raw) else try {
                        val rotation = Matrix().apply { setRotate(90f * selection.quarterTurns) }
                        result.add(Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, rotation, false))
                    } finally {
                        if (result.lastOrNull() !== raw) raw.recycle()
                    }
                }
                PdfCopyDraft(source, sha, order, result.toList(), guard).also { validate(it) }
            }
        } catch (failure: Throwable) {
            result.forEach(Bitmap::recycle)
            if (failure is OutOfMemoryError) throw IllegalStateException("Select fewer PDF pages.", failure)
            throw failure
        }
    }

    /** Only the reviewed copy or this owner's image-only encoder can publish bytes. Never persist OCR or mask positions. */
    suspend fun keep(
        draft: PdfCopyDraft, bytes: ByteArray, numbers: List<Int>, archive: Boolean, masked: Boolean,
    ): WorkspaceFile {
        val chosen = draft.order.included(numbers)
        require(bytes.size in 8..32 * 1024 * 1024)
        validate(draft, checkBytes = true)
        val metadata = JSONObject().put("operation", "file-pdf-image-copy").put("rasterized", true)
            .put("nativePdfEditing", false).put("archive", archive).put("masked", masked)
            .put("sourceVersion", draft.source.version).put("pages", JSONArray().apply {
                chosen.forEach { put(JSONObject().put("page", it.page).put("quarterTurns", it.quarterTurns)) }
            })
        val name = local(draft.source).displayName.substringBeforeLast('.').take(72).ifBlank { "Halo" }
        return files.createManagedFile("$name-pages.pdf", "application/pdf", bytes,
            draft.source.objectId, draft.source.version, metadata.toString(), validateSource = { validate(draft) })
    }

    /** Typed calls can create an ordered copy. Privacy decisions always belong to the review screen. */
    suspend fun compose(source: WorkspaceFileVersion, order: PdfCopyOrder, archive: Boolean): WorkspaceFile {
        val draft = prepare(source, order)
        return try {
            val bytes = withContext(Dispatchers.Default) {
                val profile = if (archive) ImageOnlyPdf.archive(context) else null
                ImageOnlyPdf.writeOwned(draft.images.size, profile) { index ->
                    draft.checkCurrent()
                    requireNotNull(draft.images[index].copy(Bitmap.Config.ARGB_8888, false))
                }
            }
            keep(draft, bytes, draft.order.numbers, archive, masked = false)
        } catch (failure: OutOfMemoryError) {
            throw IllegalStateException("Select fewer PDF pages.", failure)
        } finally { draft.images.forEach(Bitmap::recycle) }
    }
}
