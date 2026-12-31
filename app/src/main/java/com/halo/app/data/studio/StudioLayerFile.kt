package com.halo.app.data.studio

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import com.halo.app.data.workspace.CanvasImageRecipe
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.roundToInt

internal const val STUDIO_LAYER_BYTES = 20_000_000
internal const val STUDIO_LAYER_PIXELS = 16_000_000L

internal class StudioLimitedBuffer(private val limit: Int = STUDIO_LAYER_BYTES) : ByteArrayOutputStream() {
    /** File section lengths and row indexes precede their payload in a PSD. Only already
     * allocated bytes can be patched, and the total size limit still applies while streaming. */
    fun patchShort(at: Int, value: Int) {
        require(at in 0..count - 2 && value in 0..65535)
        buf[at] = (value ushr 8).toByte()
        buf[at + 1] = value.toByte()
    }
    fun patchInt(at: Int, value: Int) {
        require(at in 0..count - 4 && value >= 0)
        patchShort(at, value ushr 16)
        patchShort(at + 2, value and 65535)
    }
    override fun write(b: Int) {
        require(count < limit) { "Layer file is too large" }
        super.write(b)
    }
    override fun write(b: ByteArray, off: Int, len: Int) {
        require(len in 0..(limit - count)) { "Layer file is too large" }
        super.write(b, off, len)
    }
}

internal fun InputStream.studioBytes(max: Int = STUDIO_LAYER_BYTES, verify: () -> Unit = {}): ByteArray {
    val result = StudioLimitedBuffer(max)
    val part = ByteArray(32 * 1024)
    while (true) {
        verify()
        val n = read(part)
        if (n == -1) return result.toByteArray()
        require(n > 0)
        result.write(part, 0, n)
    }
}

internal fun Bitmap.studioPng(limit: Int = STUDIO_LAYER_BYTES): ByteArray {
    val bytes = StudioLimitedBuffer(limit)
    check(compress(Bitmap.CompressFormat.PNG, 100, bytes))
    return bytes.toByteArray()
}

internal fun ByteArray.studioBitmap(): Bitmap {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(this, 0, size, options)
    require(options.outMimeType == "image/png" && options.outWidth in 1..4096 && options.outHeight in 1..4096 &&
        options.outWidth.toLong() * options.outHeight <= 12_000_000) { "Unsupported layer image" }
    return requireNotNull(BitmapFactory.decodeByteArray(this, 0, size,
        BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888; inScaled = false }))
}

internal inline fun <T> Bitmap.using(block: (Bitmap) -> T): T = try { block(this) } finally { recycle() }

internal data class StudioRasterLayer(
    val name: String, val png: ByteArray, val visible: Boolean = true, val opacity: Int = 1000,
    val locked: Boolean = false, val clip: Boolean = false, val group: StudioGroup? = null,
    val x: Int = 0, val y: Int = 0,
) {
    init { require(name.isNotBlank() && name.length <= 120 && opacity in 0..1000 && x in -4096..4096 && y in -4096..4096) }
    fun bitmap(width: Int, height: Int): Bitmap {
        val image = png.studioBitmap()
        if (image.width == width && image.height == height && x == 0 && y == 0) return image
        return image.using {
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                Canvas(this).drawBitmap(it, null, Rect(x, y, x + it.width, y + it.height), null)
            }
        }
    }
}

/** Bottom first. The Workspace file remains the sole versioned source for all the raster layers. */
internal data class StudioLayerFile(val width: Int, val height: Int, val dpi: Int, val layers: List<StudioRasterLayer>) {
    init {
        checkSize(width, height, layers.size)
        require(dpi in 36..1200 && layers.sumOf { it.png.size.toLong() } <= STUDIO_LAYER_BYTES)
        require(!layers.first().clip)
    }

    fun document(source: StudioSource): StudioDocument {
        var base: String? = null
        val linked = layers.mapIndexed { index, layer ->
            StudioLayer(name = layer.name, kind = StudioLayerKind.IMAGE, source = source,
                archiveIndex = index, visible = layer.visible, locked = layer.locked, group = layer.group,
                opacity = layer.opacity, clipTo = if (layer.clip) requireNotNull(base) else null)
                .also { if (!layer.clip) base = it.id }
        }
        val selection = linked.lastOrNull { it.inPicture && !it.editLocked } ?: linked.last()
        return StudioDocument(width, height, recipe = CanvasImageRecipe(maxEdge = 4096), layers = linked,
            selectedLayerId = selection.id, dpi = dpi).also { it.requireValid() }
    }

    /** Preview the parsed layers themselves. Ignore untrusted archive thumbnails and merged previews. */
    fun composite(maxEdge: Int, check: () -> Unit = {}): Bitmap {
        val scale = minOf(1f, maxEdge.toFloat() / maxOf(width, height))
        val out = Bitmap.createBitmap((width * scale).roundToInt().coerceAtLeast(1),
            (height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(out)
            val bounds = Rect(0, 0, out.width, out.height)
            var cursor = 0
            while (cursor < layers.size) {
                val start = cursor++
                while (cursor < layers.size && layers[cursor].clip) cursor++
                val base = layers[start]
                if (base.group?.visible == false || !base.visible || base.opacity == 0) continue
                val save = canvas.saveLayer(null, Paint().apply { alpha = base.opacity * 255 / 1000 })
                try {
                    for (i in start until cursor) {
                        check()
                        val layer = layers[i]
                        if (!layer.visible) continue
                        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
                        if (i != start) {
                            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
                            paint.alpha = layer.opacity * 255 / 1000
                        }
                        layer.bitmap(width, height).using { canvas.drawBitmap(it, null, bounds, paint) }
                    }
                } finally { canvas.restoreToCount(save) }
            }
            return out
        } catch (failure: Throwable) {
            out.recycle()
            throw failure
        }
    }

    companion object {
        fun checkSize(width: Int, height: Int, count: Int) {
            require(width in 1..4096 && height in 1..4096 && count in 1..StudioDocument.MAX_LAYERS)
            require(width.toLong() * height <= 12_000_000 && width.toLong() * height * count <= STUDIO_LAYER_PIXELS)
        }

        fun read(bytes: ByteArray, format: StudioProjectFormat, check: () -> Unit = {}): StudioLayerFile {
            require(bytes.size in 12..STUDIO_LAYER_BYTES)
            return when (format) {
                StudioProjectFormat.ORA -> StudioOpenRaster.read(bytes, check)
                StudioProjectFormat.PSD -> StudioPhotoshop.read(bytes, check)
                else -> error("Choose a layered format")
            }.also { it.document(StudioSource("studio-preview", "preview")) }
        }
    }
}

internal val StudioProjectFormat.layered: Boolean get() = this == StudioProjectFormat.ORA || this == StudioProjectFormat.PSD

internal val StudioProjectFormat.keepsHidden: Boolean get() = layered || this == StudioProjectFormat.HALO

internal val StudioProjectFormat.canReopen: Boolean get() = keepsHidden || this == StudioProjectFormat.APNG

/** A routing hint only. The reader always verifies the magic and exact file digest. */
internal fun com.halo.app.data.workspace.WorkspaceFile.studioProjectType(): StudioProjectFormat? = when {
    displayName.endsWith(".halo", true) -> StudioProjectFormat.HALO
    displayName.endsWith(".apng", true) || mimeType == StudioProjectFormat.APNG.mime -> StudioProjectFormat.APNG
    displayName.endsWith(".ora", true) || mimeType == StudioProjectFormat.ORA.mime -> StudioProjectFormat.ORA
    displayName.endsWith(".psd", true) || mimeType in setOf(StudioProjectFormat.PSD.mime, "image/x-photoshop") ->
        StudioProjectFormat.PSD
    else -> null
}

internal val StudioDocument.planeCount: Int get() = layers.size + if (Color.alpha(background) > 0) 1 else 0
internal fun StudioDocument.canExchange(format: StudioProjectFormat): Boolean {
    if (!format.layered || planeCount !in 1..StudioDocument.MAX_LAYERS) return false
    val area = width.toLong() * height
    if (recipe.squareCrop || recipe.crop != null || recipe.mirrorHorizontal || recipe.quarterTurns != 0 ||
        area * planeCount > STUDIO_LAYER_PIXELS) return false
    // The compressed size depends on the artwork. Both writers stop at the byte limit.
    return true
}

/** The visible plate and layer metadata come from reading the encoded result back. */
internal data class StudioEncodedLayers(val bytes: ByteArray, val decoded: StudioLayerFile)

internal suspend fun StudioRenderer.layeredCopy(
    document: StudioDocument, format: StudioProjectFormat, check: () -> Unit,
): StudioEncodedLayers {
    require(document.canExchange(format))
    val rows = mutableListOf<StudioRasterLayer>()
    val sources = LayerReader()
    var budget = STUDIO_LAYER_BYTES
    val clean = document.copy(recipe = CanvasImageRecipe(maxEdge = 4096))
    if (Color.alpha(document.background) > 0) {
        val png = Bitmap.createBitmap(document.width, document.height, Bitmap.Config.ARGB_8888)
            .using { it.eraseColor(document.background); it.studioPng(budget) }
        budget -= png.size
        rows.add(StudioRasterLayer("Background", png))
    }
    for (layer in document.layers) {
        check()
        val single = clean.isolated(layer.copy(visible = true, opacity = 1000))
        val png = renderWithSources(single, false, sources).using { it.studioPng(budget) }
        budget -= png.size
        val group = layer.group
        val visible = layer.visible && (group?.cel == null || group.cel == layer.id)
        rows.add(StudioRasterLayer(layer.name.map { if (it.isISOControl()) ' ' else it }.joinToString("").ifBlank { "Layer" },
            png, visible, layer.opacity, layer.locked, layer.clipTo != null, group?.copy(cel = null)))
    }
    val page = StudioLayerFile(document.width, document.height, document.dpi, rows)
    check()
    val result = page.composite(4096, check).using { merged ->
        when (format) {
            StudioProjectFormat.ORA -> StudioOpenRaster.write(page, merged, check)
            StudioProjectFormat.PSD -> StudioPhotoshop.write(page, merged, check)
            else -> error("Unsupported layered format")
        }
    }
    // Parse the actual bytes and compare order, effect of visibility, opacity and every decoded layer.
    val read = StudioLayerFile.read(result, format, check)
    require(read.width == page.width && read.height == page.height && read.dpi == page.dpi && read.layers.size == rows.size)
    val sourceGroups = rows.map { it.group?.id }.distinct()
    val resultGroups = read.layers.map { it.group?.id }.distinct()
    rows.forEachIndexed { index, source ->
        check()
        val actual = read.layers[index]
        require(actual.name == source.name && actual.clip == source.clip && actual.locked == source.locked &&
            source.visible == actual.visible && source.group?.name == actual.group?.name &&
            source.group?.visible == actual.group?.visible && source.group?.locked == actual.group?.locked &&
            sourceGroups.indexOf(source.group?.id) == resultGroups.indexOf(actual.group?.id) &&
            kotlin.math.abs(source.opacity - actual.opacity) <= 2)
        source.png.studioBitmap().using { original ->
            actual.bitmap(read.width, read.height).using { decoded -> kotlin.check(original.sameAs(decoded)) { "Changed layer pixels" } }
        }
    }
    return StudioEncodedLayers(result, read)
}

internal fun studioLayerType(bytes: ByteArray): StudioProjectFormat {
    require(bytes.size in 12..STUDIO_LAYER_BYTES)
    if (StudioFrameFile.png(bytes)) return StudioProjectFormat.APNG
    return when (String(bytes, 0, 4, Charsets.US_ASCII)) {
        "8BPS" -> StudioProjectFormat.PSD
        "PK\u0003\u0004" -> java.util.zip.ZipInputStream(bytes.inputStream()).use { archive ->
            if (archive.nextEntry?.name == "project.json") StudioProjectFormat.HALO else StudioProjectFormat.ORA
        }
        else -> error("Expected an OpenRaster or Photoshop file")
    }
}

internal fun studioLayerDigest(bytes: ByteArray): String = java.security.MessageDigest.getInstance("SHA-256")
    .digest(bytes).joinToString("") { "%02x".format(it) }

internal data class StudioFileArtwork(val type: StudioProjectFormat, val count: Int, val hidden: Int,
    val width: Int, val height: Int, val image: Bitmap, val motion: StudioMovie? = null)

internal data class StudioLayerImport(val uri: android.net.Uri, val digest: String, val format: StudioProjectFormat,
    val width: Int, val height: Int, val names: List<String>, val hidden: Int, val thumbnail: ByteArray,
    val motion: StudioMovie? = null)
