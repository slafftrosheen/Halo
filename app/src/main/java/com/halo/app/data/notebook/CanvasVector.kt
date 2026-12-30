package com.halo.app.data.notebook

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

enum class CanvasVectorKind { COMBINE, STROKE, LETTERING, TRACE, DIMENSION }
enum class CanvasPathForm { FREEHAND, WAVE, ARC, CIRCLE, LINE }
enum class CanvasPathJoin { UNION, SUBTRACT, INTERSECT, XOR }
enum class CanvasPathBrush { SOLID, DASHES, DOTS }

data class CanvasPathPart(val kind: CanvasShapeKind, val x: Int, val y: Int, val width: Int, val height: Int, val corner: Int = 0) {
    init {
        require(x in 0..999 && y in 0..999 && width in 1..(1000 - x) && height in 1..(1000 - y) && corner in 0..60)
    }
    fun json() = JSONArray().put(kind.name).put(x).put(y).put(width).put(height).put(corner)
    companion object {
        fun read(item: JSONArray) = CanvasPathPart(CanvasShapeKind.valueOf(item.getString(0)), item.getInt(1),
            item.getInt(2), item.getInt(3), item.getInt(4), item.getInt(5))
    }
}

/** A derived shape owns its own curves. No changes to the source ink or attachment. */
data class CanvasVector(
    val kind: CanvasVectorKind,
    val form: CanvasPathForm = CanvasPathForm.WAVE,
    val brush: CanvasPathBrush = CanvasPathBrush.SOLID,
    val ink: Int = 0xFF3755B4.toInt(),
    val weight: Int = 4,
    val label: String = "",
    val letteringSize: Int = 28,
    val contour: Int = 0,
    val join: CanvasPathJoin = CanvasPathJoin.UNION,
    val parts: List<CanvasPathPart> = emptyList(),
    val paths: List<List<CanvasSketchPoint>> = emptyList(),
    val reverse: Boolean = false,
) {
    init {
        require(ink ushr 24 != 0 && weight in 1..24 && letteringSize in 8..80)
        require(label.length <= 120 && label.none { it.isISOControl() })
        require(kind !in setOf(CanvasVectorKind.LETTERING, CanvasVectorKind.DIMENSION) || label.isNotBlank())
        require(if (kind == CanvasVectorKind.COMBINE) parts.size == 2 else parts.isEmpty())
        require(paths.size <= 256 && paths.sumOf { it.size } <= 16384 && paths.all { stroke ->
            stroke.size in 1..2048 && stroke.all { it.x in 0..1000 && it.y in 0..1000 } })
        require((form == CanvasPathForm.FREEHAND) == paths.isNotEmpty())
        require(contour in 0 until paths.size.coerceAtLeast(1))
        require(kind != CanvasVectorKind.TRACE || paths.isNotEmpty())
        if (kind == CanvasVectorKind.LETTERING && paths.isNotEmpty()) require(paths[contour].distinct().size > 1)
    }
    fun json(): JSONObject = JSONObject().put("v", 1).put("kind", kind.name).put("form", form.name)
        .put("brush", brush.name).put("ink", ink).put("weight", weight).put("label", label)
        .put("size", letteringSize).put("contour", contour).put("join", join.name).put("reverse", reverse)
        .put("parts", JSONArray(parts.map { it.json() })).put("strokes", JSONArray().apply {
            for (stroke in paths) put(JSONArray().apply { for (point in stroke) put(point.x * 1001 + point.y) })
        })

    companion object {
        fun read(value: JSONObject): CanvasVector {
            require(value.getInt("v") == 1)
            val pieces = value.getJSONArray("parts")
            val strokes = value.getJSONArray("strokes")
            require(pieces.length() <= 2 && strokes.length() <= 256)
            var remaining = 16384
            val paths = List(strokes.length()) { i ->
                val data = strokes.getJSONArray(i)
                require(data.length() in 1..minOf(2048, remaining))
                remaining -= data.length()
                List(data.length()) { j -> data.getInt(j).let { CanvasSketchPoint(it / 1001, it % 1001) } }
            }
            return CanvasVector(CanvasVectorKind.valueOf(value.getString("kind")), CanvasPathForm.valueOf(value.getString("form")),
                CanvasPathBrush.valueOf(value.getString("brush")), value.getInt("ink"), value.getInt("weight"),
                value.getString("label"), value.getInt("size"), value.getInt("contour"), CanvasPathJoin.valueOf(value.getString("join")),
                List(pieces.length()) { CanvasPathPart.read(pieces.getJSONArray(it)) }, paths, value.getBoolean("reverse"))
        }
    }
}

internal fun CanvasNode.vectorPaths(): List<List<CanvasSketchPoint>> = when (type) {
    CanvasNodeType.SKETCH -> CanvasSketchCodec.decode(text)
    CanvasNodeType.SHAPE -> CanvasVisualShape.decode(text)?.vector?.paths.orEmpty()
    else -> emptyList()
}

/** Reduce freehand vertices in normalized board space. Preserve both ends and every independent stroke. */
internal fun tracePath(points: List<CanvasSketchPoint>, tolerance: Int): List<CanvasSketchPoint> {
    require(tolerance in 0..60 && points.size in 1..2048)
    if (tolerance == 0 || points.size <= 2) return points
    val take = BooleanArray(points.size)
    take[0] = true
    take[points.lastIndex] = true
    val ranges = ArrayDeque<IntRange>()
    ranges.add(points.indices)
    while (ranges.isNotEmpty()) {
        val span = ranges.removeLast()
        val a = points[span.first]
        val b = points[span.last]
        val dx = (b.x - a.x).toDouble()
        val dy = (b.y - a.y).toDouble()
        val denominator = (dx * dx + dy * dy).coerceAtLeast(1.0)
        var worst = (tolerance * tolerance).toDouble()
        var index = -1
        for (i in span.first + 1 until span.last) {
            val p = points[i]
            val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / denominator).coerceIn(0.0, 1.0)
            val x = p.x - a.x - t * dx
            val y = p.y - a.y - t * dy
            val distance = x * x + y * y
            if (distance > worst) { worst = distance; index = i }
        }
        if (index >= 0) {
            take[index] = true
            ranges.add(span.first..index)
            ranges.add(index..span.last)
        }
    }
    return points.filterIndexed { i, _ -> take[i] }
}

internal fun vectorParts(cards: List<CanvasNode>): List<CanvasPathPart> {
    require(cards.size == 2 && cards.all { it.type == CanvasNodeType.SHAPE && it.width > 0 && it.height > 0 })
    val left = cards.minOf { it.x }
    val top = cards.minOf { it.y }
    val width = cards.maxOf { it.x + it.width } - left
    val height = cards.maxOf { it.y + it.height } - top
    return cards.map { card ->
        val item = requireNotNull(CanvasVisualShape.decode(card.text))
        require(item.vector == null)
        val x = ((card.x - left) * 1000 / width).roundToInt().coerceIn(0, 999)
        val y = ((card.y - top) * 1000 / height).roundToInt().coerceIn(0, 999)
        CanvasPathPart(item.kind, x, y, (card.width * 1000 / width).roundToInt().coerceIn(1, 1000 - x),
            (card.height * 1000 / height).roundToInt().coerceIn(1, 1000 - y), item.corner)
    }
}

internal fun vectorCopyBounds(cards: List<CanvasNode>, dimension: Boolean = false): CanvasBox {
    require(cards.isNotEmpty())
    val x = cards.minOf { it.x }
    val y = cards.maxOf { it.y + it.height } + 24f
    val width = (cards.maxOf { it.x + it.width } - x).coerceIn(48f, 4096f)
    val height = if (dimension) 84f else (y - 24f - cards.minOf { it.y }).coerceIn(48f, 4096f)
    return CanvasBox(x.coerceIn(-100000f, 100000f), y.coerceIn(-100000f, 100000f), width, height)
}

internal data class CanvasVectorSource(
    val cards: List<CanvasNode>,
    val editing: Boolean,
    val shape: CanvasVisualShape,
) {
    val vector get() = requireNotNull(shape.vector)
    val box: CanvasBox get() = when {
        editing -> cards.single().bounds()
        cards.isEmpty() -> CanvasBox(0f, 0f, 240f, 150f)
        else -> vectorCopyBounds(cards, vector.kind == CanvasVectorKind.DIMENSION)
    }

    companion object {
        fun edit(card: CanvasNode): CanvasVectorSource? = if (card.type == CanvasNodeType.SHAPE)
            CanvasVisualShape.decode(card.text)?.takeIf { it.vector != null }?.let { CanvasVectorSource(listOf(card), true, it) }
        else null

        fun derive(kind: CanvasVectorKind, cards: List<CanvasNode>): CanvasVectorSource? {
            val one = cards.singleOrNull()
            val draft = when (kind) {
                CanvasVectorKind.COMBINE -> {
                    if (cards.size != 2) return null
                    val parts = runCatching { vectorParts(cards) }.getOrNull() ?: return null
                    CanvasVector(kind, parts = parts, weight = 2)
                }
                CanvasVectorKind.DIMENSION -> {
                    if (one == null) return null
                    CanvasVector(kind, weight = 2, label = "${one.width.roundToInt()} × ${one.height.roundToInt()}", letteringSize = 18)
                }
                else -> {
                    if (cards.size > 1 || (kind == CanvasVectorKind.TRACE && one?.type != CanvasNodeType.SKETCH)) return null
                    val paths = one?.vectorPaths().orEmpty()
                    if (one != null && paths.isEmpty()) return null
                    val lettering = kind == CanvasVectorKind.LETTERING
                    val index = if (lettering && paths.isNotEmpty())
                        paths.indexOfFirst { points -> points.any { it != points.first() } }.takeIf { it >= 0 } ?: return null else 0
                    runCatching { CanvasVector(kind, form = if (paths.isEmpty()) CanvasPathForm.WAVE else CanvasPathForm.FREEHAND,
                        contour = index, paths = paths, label = if (lettering) "Halo" else "") }.getOrNull() ?: return null
                }
            }
            return CanvasVectorSource(cards.toList(), false, CanvasVisualShape(vector = draft))
        }
    }
}
