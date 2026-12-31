package com.halo.app.data.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.pdf.PdfDocument
import com.halo.app.cross.renderImagePdf
import com.halo.app.data.workspace.CanvasImageFormat
import com.halo.app.data.workspace.CanvasImageTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

internal const val STUDIO_PDF_BYTES = 32 * 1024 * 1024
internal fun studioPoints(edge: Int, dpi: Int) = (edge * 72.0 / dpi).roundToInt().coerceAtLeast(1)

internal fun StudioDocument.checkArchiveChoices(format: StudioProjectFormat?, hidden: Boolean, sources: Boolean) {
    require(sources == (format == StudioProjectFormat.HALO && layers.any { it.source != null })) {
        "Confirm that the project should include full source planes"
    }
    require(!hidden || format?.keepsHidden == true)
    require(format?.keepsHidden != true || hiddenLayerCount() == 0 || hidden) {
        "Confirm that the file should include hidden artwork"
    }
}

/** Short-lived, exact encoded bytes. Never put this in SavedState or a record of tool results. */
internal class StudioOutputProof private constructor(
    val projectId: String,
    val revision: Long,
    val image: CanvasImageFormat?,
    val project: StudioProjectFormat?,
    val preview: Bitmap,
    val movie: StudioMovie?,
    val width: Int,
    val height: Int,
    val bytes: ByteArray,
    val includeHidden: Boolean,
    val includeSources: Boolean,
) {
    val digest = studioLayerDigest(bytes)
    val extension = image?.extension ?: requireNotNull(project).extension
    val mime = image?.mimeType ?: requireNotNull(project).mime

    companion object {
        suspend fun prepare(context: Context, renderer: StudioRenderer, source: StudioProject,
            image: CanvasImageFormat?, format: StudioProjectFormat?, includeHidden: Boolean = false,
            includeSources: Boolean = false): StudioOutputProof = withContext(Dispatchers.IO) {
            require((image == null) != (format == null))
            val page = source.session.current
            if (format != null) require(StudioProjectExport.allows(page, format))
            page.checkArchiveChoices(format, includeHidden, includeSources)
            val job = coroutineContext
            var width = page.width
            var height = page.height
            var layers: StudioLayerFile? = null
            val bytes = when {
                image != null -> {
                    val view = page.copy(recipe = page.recipe.copy(format = image))
                    renderer.render(view, false).using { CanvasImageTools.encodeBitmap(it, image) }
                }
                format == StudioProjectFormat.PDF -> renderer.exportPdf(page)
                format == StudioProjectFormat.FLAT_PDF -> renderer.render(page, false).using {
                    width = it.width
                    height = it.height
                    flatPage(it, page.dpi)
                }
                format == StudioProjectFormat.APNG -> renderer.animate(page) { job.ensureActive() }
                format == StudioProjectFormat.HALO -> StudioPackage.pack(page, renderer) { job.ensureActive() }
                format?.layered == true -> renderer.layeredCopy(page, format) { job.ensureActive() }.let {
                    layers = it.decoded
                    it.bytes
                }
                else -> error("Use the appropriate project exporter")
            }
            job.ensureActive()
            val movie = if (format == StudioProjectFormat.APNG) {
                val film = StudioFrameFile.read(bytes) { job.ensureActive() }
                width = film.width
                height = film.height
                film.preview { job.ensureActive() }
            } else null
            val preview = if (movie != null) movie.slides.first()
            else if (format?.layered == true) {
                requireNotNull(layers).composite(1024) { job.ensureActive() }
            } else if (format == StudioProjectFormat.HALO) {
                val reopened = StudioPackage.read(bytes, { job.ensureActive() }, decode = false)
                renderer.renderWithSources(reopened.page, true, renderer.LayerReader(reopened), 1024)
            } else if (format == StudioProjectFormat.PDF || format == StudioProjectFormat.FLAT_PDF) {
                width = studioPoints(width, page.dpi)
                height = studioPoints(height, page.dpi)
                require(bytes.size in 8..STUDIO_PDF_BYTES)
                renderImagePdf(context, bytes, 1, 0)
            } else {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                width = bounds.outWidth
                height = bounds.outHeight
                val expected = if (image == CanvasImageFormat.JPEG) "image/jpeg" else "image/png"
                require(bounds.outMimeType == expected && width in 1..4096 && height in 1..4096)
                val options = BitmapFactory.Options().apply {
                    inScaled = false
                    inSampleSize = 1
                    while (maxOf(width, height) / inSampleSize > 1600) inSampleSize *= 2
                }
                requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
            }
            job.ensureActive()
            StudioOutputProof(source.id, source.revision, image, format, preview, movie, width, height, bytes,
                includeHidden, includeSources)
        }

        /** One white sheet containing only the rendered page, at the selected resolution. */
        private fun flatPage(bitmap: Bitmap, dpi: Int): ByteArray {
            val width = studioPoints(bitmap.width, dpi)
            val height = studioPoints(bitmap.height, dpi)
            val pdf = PdfDocument()
            return try {
                val page = pdf.startPage(PdfDocument.PageInfo.Builder(width, height, 1).create())
                try {
                    page.canvas.drawColor(Color.WHITE)
                    page.canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
                } finally { pdf.finishPage(page) }
                StudioLimitedBuffer(STUDIO_PDF_BYTES).use { out -> pdf.writeTo(out); out.toByteArray() }
            } finally { pdf.close() }
        }
    }
}
