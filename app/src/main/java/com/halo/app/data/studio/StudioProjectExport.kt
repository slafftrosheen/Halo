package com.halo.app.data.studio

import android.graphics.Matrix
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.ceil
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class StudioProjectFormat(val extension: String, val mime: String) {
    SVG("svg", "image/svg+xml"), DXF("dxf", "application/dxf"), PDF("pdf", "application/pdf"), HALO("halo", "application/zip"),
    ORA("ora", "image/openraster"), PSD("psd", "image/vnd.adobe.photoshop"),
    APNG("apng", "image/apng"), FLAT_PDF("pdf", "application/pdf")
}

internal object StudioProjectExport {
    fun allows(document: StudioDocument, format: StudioProjectFormat): Boolean {
        if (format == StudioProjectFormat.APNG) return document.animation() != null
        if (format.layered) return document.canExchange(format)
        if (format == StudioProjectFormat.HALO || format == StudioProjectFormat.FLAT_PDF) return true
        val recipe = document.recipe
        if (format == StudioProjectFormat.PDF) return document.layers.none { it.source != null || it.perspective != null || it.clipTo != null } && !recipe.squareCrop &&
            recipe.crop == null && !recipe.mirrorHorizontal && recipe.quarterTurns == 0
        val visible = document.layers.filter { it.inPicture }
        return !recipe.squareCrop && recipe.crop == null && !recipe.mirrorHorizontal && recipe.quarterTurns == 0 &&
            visible.isNotEmpty() && visible.all {
                it.kind in setOf(StudioLayerKind.RECTANGLE, StudioLayerKind.ELLIPSE) &&
                    it.mask == null && it.perspective == null && it.clipTo == null && it.brightness == 0 && it.contrast == 1000 && it.saturation == 1000 &&
                    it.vector?.shape != StudioShape.DIMENSION
            }
    }

    fun encode(document: StudioDocument, format: StudioProjectFormat): ByteArray {
        document.requireValid()
        require(allows(document, format)) { "The project contains content unsupported by this format." }
        return when (format) {
            StudioProjectFormat.HALO -> ByteArrayOutputStream().use { bytes ->
                require(document.layers.none { it.source != null }) { "Pack image sources through Studio" }
                ZipOutputStream(bytes).use { archive ->
                    archive.putNextEntry(ZipEntry("project.json"))
                    archive.write(StudioDocumentCodec.encode(document).toByteArray(Charsets.UTF_8))
                    archive.closeEntry()
                }
                bytes.toByteArray()
            }
            StudioProjectFormat.SVG -> svg(document).toByteArray(Charsets.UTF_8)
            StudioProjectFormat.DXF -> dxf(document).toByteArray(Charsets.UTF_8)
            StudioProjectFormat.APNG, StudioProjectFormat.ORA, StudioProjectFormat.PSD -> error("Layer export requires the Studio renderer")
            StudioProjectFormat.PDF, StudioProjectFormat.FLAT_PDF -> error("PDF export requires the shared Studio renderer")
        }
    }

    fun readPackage(source: InputStream): StudioDocument = source.use {
        StudioPackage.read(it.studioBytes(), {}).plain()
    }

    private data class Shape(val layer: StudioLayer, val path: Path, val stroke: Float, val box: RectF)

    private fun shapes(document: StudioDocument) = document.layers.filter { it.inPicture }.map { layer ->
        val rect = layer.bounds.let { bounds ->
            RectF(bounds.x * document.width / 1000f, bounds.y * document.height / 1000f,
                (bounds.x + bounds.width) * document.width / 1000f, (bounds.y + bounds.height) * document.height / 1000f)
        }
        val vector = layer.vector
        val path = vector?.path(rect) ?: Path().apply {
            if (layer.kind == StudioLayerKind.RECTANGLE) addRect(rect, Path.Direction.CW)
            else addOval(rect, Path.Direction.CW)
        }
        path.transform(Matrix().apply { setRotate(layer.rotation.toFloat(), rect.centerX(), rect.centerY()) })
        Shape(layer, path, minOf(rect.width(), rect.height()) * (vector?.stroke ?: 0f), rect)
    }

    private fun flatten(path: Path): List<Pair<List<Pair<Float, Float>>, Boolean>> {
        val measure = PathMeasure(path, false)
        val contours = mutableListOf<Pair<List<Pair<Float, Float>>, Boolean>>()
        val point = FloatArray(2)
        do {
            val length = measure.length
            if (length > 0f) {
                val count = ceil(length / 2f).toInt().coerceIn(if (measure.isClosed) 3 else 1, 2048)
                val vertices = (0..count).map { index ->
                    check(measure.getPosTan(length * index / count, point, null))
                    point[0] to point[1]
                }
                contours += (if (measure.isClosed) vertices.dropLast(1) else vertices) to measure.isClosed
            }
        } while (measure.nextContour())
        return contours
    }

    private fun svg(document: StudioDocument) = buildString {
        val width = StudioLengthUnit.MM.fromPixels(document.width.toDouble(), document.dpi)
        val height = StudioLengthUnit.MM.fromPixels(document.height.toDouble(), document.dpi)
        append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(width).append("mm\" height=\"").append(height)
            .append("mm\" viewBox=\"0 0 ").append(document.width).append(' ').append(document.height).append("\">\n")
        if (document.background ushr 24 != 0) append("<rect width=\"100%\" height=\"100%\" fill=\"")
            .append(rgb(document.background)).append("\" fill-opacity=\"").append((document.background ushr 24) / 255f).append("\"/>\n")
        shapes(document).forEach { shape ->
            val color = rgb(shape.layer.color)
            val alpha = (shape.layer.color ushr 24) / 255f * shape.layer.opacity / 1000f
            append("<path d=\"")
            val native = writeNativePath(shape.layer, shape.box)
            if (!native) flatten(shape.path).forEach { (vertices, closed) ->
                vertices.forEachIndexed { index, (x, y) -> append(if (index == 0) "M" else "L").append(x).append(' ').append(y) }
                if (closed) append('Z')
            }
            append("\" opacity=\"").append(alpha).append('"')
            val vector = shape.layer.vector
            if (native && shape.layer.rotation != 0) append(" transform=\"rotate(").append(shape.layer.rotation)
                .append(' ').append(shape.box.centerX()).append(' ').append(shape.box.centerY()).append(")\"")
            if (vector?.additionalContours?.isNotEmpty() == true) append(" fill-rule=\"evenodd\"")
            if (vector?.outlineOnly == true) {
                append(" fill=\"none\" stroke=\"").append(color).append("\" stroke-width=\"").append(shape.stroke).append('"')
                if (vector.dash) append(" stroke-dasharray=\"").append(shape.stroke * 4).append(' ').append(shape.stroke * 3).append('"')
            } else append(" fill=\"").append(color).append('"')
            append("/>\n")
        }
        append("</svg>\n")
    }

    /** SVG preserves editable cubic segments. The DXF polyline writer still samples curved shapes. */
    private fun StringBuilder.writeNativePath(layer: StudioLayer, box: RectF): Boolean {
        val vector = layer.vector
        if (vector?.shape == StudioShape.PATH) {
            fun coordinate(x: Float, y: Float) {
                append(box.left + box.width() * x).append(' ').append(box.top + box.height() * y).append(' ')
            }
            fun segment(a: StudioPathNode, b: StudioPathNode) {
                if (a.x == a.outgoingX && a.y == a.outgoingY && b.x == b.incomingX && b.y == b.incomingY) append('L')
                else {
                    append('C')
                    coordinate(a.outgoingX, a.outgoingY)
                    coordinate(b.incomingX, b.incomingY)
                }
                coordinate(b.x, b.y)
            }
            vector.contours.forEach { contour ->
                append('M')
                coordinate(contour.first().x, contour.first().y)
                for (index in 0 until contour.lastIndex) segment(contour[index], contour[index + 1])
                if (vector.closed) { segment(contour.last(), contour.first()); append('Z') }
            }
            return true
        }
        if (vector?.shape == StudioShape.ARC) {
            val rx = box.width() / 2
            val ry = box.height() / 2
            fun endpoint(angle: Float) {
                val radians = Math.toRadians((angle % 360).toDouble())
                append(box.centerX() + rx * cos(radians)).append(' ')
                    .append(box.centerY() + ry * sin(radians))
            }
            val segments = if (abs(vector.sweep) == 360f) 2 else 1
            val sweep = vector.sweep / segments
            append('M')
            endpoint(vector.startAngle)
            repeat(segments) { index ->
                append('A').append(rx).append(' ').append(ry).append(" 0 ")
                    .append(if (abs(sweep) > 180f) 1 else 0).append(' ')
                    .append(if (sweep > 0f) 1 else 0).append(' ')
                endpoint(vector.startAngle + sweep * (index + 1))
            }
            return true
        }
        if (vector?.shape == StudioShape.ELLIPSE || vector == null && layer.kind == StudioLayerKind.ELLIPSE) {
            val mid = box.centerY()
            val rx = box.width() / 2
            val ry = box.height() / 2
            append('M').append(box.left).append(' ').append(mid)
            append('A').append(rx).append(' ').append(ry).append(" 0 1 0 ").append(box.right).append(' ').append(mid)
            append('A').append(rx).append(' ').append(ry).append(" 0 1 0 ").append(box.left).append(' ').append(mid).append('Z')
            return true
        }
        if (vector == null) {
            append('M').append(box.left).append(' ').append(box.top)
                .append('H').append(box.right).append('V').append(box.bottom).append('H').append(box.left).append('Z')
            return true
        }
        return false
    }

    private fun rgb(value: Int) = "#" + (value and 0xFFFFFF).toString(16).padStart(6, '0')

    private fun dxf(document: StudioDocument) = buildString {
        fun tag(code: Int, value: Any) { append(code).append('\n').append(value).append('\n') }
        tag(0, "SECTION"); tag(2, "HEADER"); tag(9, "$" + "ACADVER"); tag(1, "AC1032")
        tag(9, "$" + "INSUNITS"); tag(70, 4); tag(0, "ENDSEC")
        val shapes = shapes(document)
        tag(0, "SECTION"); tag(2, "TABLES"); tag(0, "TABLE"); tag(2, "LAYER"); tag(70, shapes.size)
        shapes.forEachIndexed { index, shape ->
            tag(0, "LAYER"); tag(100, "AcDbSymbolTableRecord"); tag(100, "AcDbLayerTableRecord")
            tag(2, "Halo_" + (index + 1)); tag(70, 0); tag(62, 7); tag(6, "CONTINUOUS")
            tag(420, shape.layer.color and 0xFFFFFF)
        }
        tag(0, "ENDTAB"); tag(0, "ENDSEC"); tag(0, "SECTION"); tag(2, "ENTITIES")
        shapes.forEachIndexed { index, shape ->
            flatten(shape.path).filter { it.first.size >= 2 }.forEach { (points, closed) ->
                tag(0, "LWPOLYLINE"); tag(100, "AcDbEntity"); tag(8, "Halo_" + (index + 1))
                tag(420, shape.layer.color and 0xFFFFFF)
                tag(100, "AcDbPolyline"); tag(90, points.size); tag(70, if (closed) 1 else 0)
                points.forEach { (x, y) ->
                    tag(10, StudioLengthUnit.MM.fromPixels(x.toDouble(), document.dpi))
                    tag(20, StudioLengthUnit.MM.fromPixels(document.height - y.toDouble(), document.dpi))
                }
            }
        }
        tag(0, "ENDSEC"); tag(0, "EOF")
    }
}
