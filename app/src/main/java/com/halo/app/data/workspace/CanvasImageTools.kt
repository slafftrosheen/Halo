package com.halo.app.data.workspace

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Android-only local image transformations; no model, network or second storage owner.
 * Preview and export use the same transforms and hard bounded decode.
 */
object CanvasImageTools {
    private const val MAX_PIXELS = 12_000_000L
    private const val MAX_OUTPUT_BYTES = 20_000_000

    suspend fun preview(context: Context, file: WorkspaceFile, recipe: CanvasImageRecipe): Bitmap =
        render(context, file, recipe, preview = true)

    suspend fun export(context: Context, file: WorkspaceFile, recipe: CanvasImageRecipe): ByteArray =
        withContext(Dispatchers.IO) {
            val bitmap = render(context, file, recipe, preview = false)
            try { encodeBitmap(bitmap, recipe.format) } finally { bitmap.recycle() }
        }

    /** Encoding is shared by local transformations and Studio, including JPEG's explicit white matte. */
    internal suspend fun encodeBitmap(bitmap: Bitmap, format: CanvasImageFormat): ByteArray = withContext(Dispatchers.IO) {
        coroutineContext.ensureActive()
        val stream = ByteArrayOutputStream()
        val compression = if (format == CanvasImageFormat.PNG) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        if (format == CanvasImageFormat.JPEG && bitmap.hasAlpha()) {
            val opaque = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            try {
                opaque.eraseColor(android.graphics.Color.WHITE)
                android.graphics.Canvas(opaque).drawBitmap(bitmap, 0f, 0f, null)
                check(opaque.compress(compression, 86, stream))
            } finally { opaque.recycle() }
        } else check(bitmap.compress(compression, 86, stream))
        stream.toByteArray().also {
            require(it.size in 1..MAX_OUTPUT_BYTES) { "Edited image exceeds 20 MB." }
            coroutineContext.ensureActive()
        }
    }

    suspend fun extractPalette(context: Context, file: WorkspaceFile): List<String> =
        withContext(Dispatchers.IO) {
            val bitmap = render(context, file, CanvasImageRecipe(maxEdge = 512), preview = true)
            try {
                val longest = maxOf(bitmap.width, bitmap.height).coerceAtLeast(1)
                val width = (bitmap.width * 96f / longest).toInt().coerceAtLeast(1)
                val height = (bitmap.height * 96f / longest).toInt().coerceAtLeast(1)
                val small = Bitmap.createScaledBitmap(bitmap, width, height, true)
                try {
                    val pixels = IntArray(width * height)
                    small.getPixels(pixels, 0, width, 0, 0, width, height)
                    CanvasColorPalette.extract(pixels)
                } finally {
                    if (small !== bitmap) small.recycle()
                }
            } finally { bitmap.recycle() }
        }

    /** Reuse the existing bounded, availability-checked decoder for image composition. */
    internal suspend fun stitchSource(context: Context, file: WorkspaceFile, preview: Boolean): Bitmap =
        render(context, file, CanvasImageRecipe(maxEdge = if (preview) 512 else 4096), preview = preview)

    private suspend fun render(context: Context, file: WorkspaceFile, recipe: CanvasImageRecipe, preview: Boolean): Bitmap {
        var owned: Bitmap? = null
        try {
            val result = withContext(Dispatchers.IO) {
                require(file.mimeType.startsWith("image/")) { "Select an image file." }
                require(file.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)) {
                    "Image unavailable. Relink it in Workspace."
                }
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(file.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                require(bounds.outWidth in 1..32768 && bounds.outHeight in 1..32768) { "Unsupported image dimensions." }
                val sourceLimit = if (preview) 640 else 4096
                var sample = 1
                while (maxOf(bounds.outWidth / sample, bounds.outHeight / sample) > sourceLimit ||
                    bounds.outWidth.toLong() * bounds.outHeight / sample / sample > MAX_PIXELS) sample *= 2
                coroutineContext.ensureActive()
                val working: Bitmap? = resolver.openInputStream(file.uri)?.use {
                    BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply {
                        inSampleSize = sample
                        inMutable = true
                        inPreferredConfig = Bitmap.Config.ARGB_8888
                    })
                }
                owned = checkNotNull(working) { "Image could not be decoded." }
                transformOwnedBitmap(requireNotNull(owned), recipe, preview).also { owned = it }
            }
            owned = null
            return result
        } finally { owned?.takeUnless { it.isRecycled }?.recycle() }
    }

    /** Takes ownership even on failure/cancellation; the successful caller owns the returned bitmap. */
    internal suspend fun transformOwnedBitmap(source: Bitmap, recipe: CanvasImageRecipe, preview: Boolean): Bitmap {
        var working: Bitmap? = source
        return try {
            coroutineContext.ensureActive()
            if (recipe.crop != null) {
                val current = requireNotNull(working)
                val rect = recipe.crop.pixels(current.width, current.height)
                val cropped = Bitmap.createBitmap(current, rect.left, rect.top, rect.width, rect.height)
                if (cropped !== current) { current.recycle(); working = cropped }
            } else if (recipe.squareCrop) {
                val current = requireNotNull(working)
                val side = minOf(current.width, current.height)
                val cropped = Bitmap.createBitmap(current, (current.width - side) / 2, (current.height - side) / 2, side, side)
                if (cropped !== current) { current.recycle(); working = cropped }
            }
            if (recipe.quarterTurns != 0 || recipe.mirrorHorizontal) {
                val current = requireNotNull(working)
                val matrix = Matrix().apply {
                    if (recipe.mirrorHorizontal) postScale(-1f, 1f)
                    if (recipe.quarterTurns != 0) postRotate(recipe.quarterTurns * 90f)
                }
                val adjusted = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
                if (adjusted !== current) { current.recycle(); working = adjusted }
            }
            val current = requireNotNull(working)
            // The bitmap is already cropped and rotated. Applying recipe.outputDimensions
            // here would rotate/square-crop its dimensions a second time.
            val bound = minOf(recipe.maxEdge, if (preview) 640 else recipe.maxEdge)
            val scale = minOf(1.0, bound.toDouble() / maxOf(current.width, current.height))
            val width = (current.width * scale).toInt().coerceAtLeast(1)
            val height = (current.height * scale).toInt().coerceAtLeast(1)
            if (current.width != width || current.height != height) {
                val resized = Bitmap.createScaledBitmap(current, width, height, true)
                if (resized !== current) { current.recycle(); working = resized }
            }
            if (recipe.tuning != PhotoTuning()) {
                val input = requireNotNull(working)
                working = tune(input, recipe.tuning)
                input.recycle()
            }
            coroutineContext.ensureActive()
            val result = requireNotNull(working)
            working = null
            result
        } finally { working?.takeUnless { it.isRecycled }?.recycle() }
    }

    /** Rotate into a fixed output and zoom just enough to avoid transparent triangular corners. */
    private fun tune(source: Bitmap, edit: PhotoTuning): Bitmap {
        val exposure = edit.light * 1.1f
        val temperature = edit.warmth * 0.5f
        val gain = 1f + edit.contrast / 100f
        val bias = exposure + 127.5f * (1f - gain)
        val matrix = android.graphics.ColorMatrix().apply {
            setSaturation(1f + edit.colour / 100f)
            postConcat(android.graphics.ColorMatrix(floatArrayOf(
                gain, 0f, 0f, 0f, bias + temperature, 0f, gain, 0f, 0f, bias,
                0f, 0f, gain, 0f, bias - temperature, 0f, 0f, 0f, 1f, 0f)))
        }
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.DITHER_FLAG).apply {
            colorFilter = android.graphics.ColorMatrixColorFilter(matrix)
        }
        val w = source.width
        val h = source.height
        val target = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        return try {
            val canvas = android.graphics.Canvas(target)
            if (edit.tilt != 0) {
                val theta = Math.toRadians(kotlin.math.abs(edit.tilt) / 10.0)
                val zoom = (kotlin.math.cos(theta) + kotlin.math.sin(theta) * maxOf(w.toDouble() / h, h.toDouble() / w)).toFloat()
                canvas.scale(zoom, zoom, w / 2f, h / 2f)
                canvas.rotate(edit.tilt / 10f, w / 2f, h / 2f)
            }
            canvas.drawBitmap(source, 0f, 0f, paint)
            target
        } catch (failure: Throwable) { target.recycle(); throw failure }
    }
}
