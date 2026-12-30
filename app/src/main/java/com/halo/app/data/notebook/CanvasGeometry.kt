package com.halo.app.data.notebook

internal enum class CanvasAnchor { START, CENTER, END, SCALE }
internal data class CanvasAnchors(val x: CanvasAnchor = CanvasAnchor.START, val y: CanvasAnchor = CanvasAnchor.START)

internal data class CanvasGeometry(
    val root: String,
    val before: Map<String, CanvasNode>,
    val links: Set<CanvasEdge>,
    val bounds: CanvasBox,
    val targets: Map<String, CanvasBox>,
    val anchors: CanvasAnchors = CanvasAnchors(),
)

internal fun CanvasNode.supportsBoxResize() = when (type) {
    CanvasNodeType.COMMENT, CanvasNodeType.INK_SELECTION, CanvasNodeType.TAG -> false
    CanvasNodeType.FRAME -> refObjectId == null
    else -> true
}

internal fun CanvasNode.bounds() = CanvasBox(x, y, width, height)

/** Move grouped members together, with no silent scaling of a frame's children or its source. */
internal fun canvasGeometry(
    nodes: List<CanvasNode>, edges: List<CanvasEdge>, root: String, bounds: CanvasBox,
    anchors: CanvasAnchors = CanvasAnchors(),
): CanvasGeometry? {
    val node = nodes.singleOrNull { it.id == root } ?: return null
    if (bounds == node.bounds()) return null
    val resize = bounds.width != node.width || bounds.height != node.height
    if (resize && (!node.supportsBoxResize() || bounds.width !in 48f..4096f || bounds.height !in 48f..4096f)) return null
    val targets = canvasDragTargets(nodes, edges, setOf(root))
    val locked = canvasLockedIds(nodes, edges)
    if (targets.any { it in locked }) return null
    if (anchors != CanvasAnchors() && (!node.type.isCanvasContainer() || node.refObjectId != null)) return null
    if (node.width <= 0f || node.height <= 0f) return null
    fun axis(relative: Float, oldLength: Float, newLength: Float, anchor: CanvasAnchor): Float = when (anchor) {
        CanvasAnchor.START -> relative
        CanvasAnchor.CENTER -> relative + (newLength - oldLength) / 2f
        CanvasAnchor.END -> relative + newLength - oldLength
        CanvasAnchor.SCALE -> relative * newLength / oldLength
    }
    val next = nodes.filter { it.id in targets }.associate { card ->
        val chosen = if (card.id == root) bounds else CanvasBox(
            bounds.x + axis(card.x - node.x, node.width, bounds.width, anchors.x),
            bounds.y + axis(card.y - node.y, node.height, bounds.height, anchors.y),
            if (anchors.x == CanvasAnchor.SCALE) card.width * bounds.width / node.width else card.width,
            if (anchors.y == CanvasAnchor.SCALE) card.height * bounds.height / node.height else card.height,
        )
        if (chosen.x !in -100000f..100000f || chosen.y !in -100000f..100000f) return null
        if (resize && card.id != root) {
            if ((chosen.width != card.width || chosen.height != card.height) &&
                (!card.supportsBoxResize() || chosen.width !in 48f..4096f || chosen.height !in 48f..4096f)) return null
            val centerX = chosen.x + chosen.width / 2
            val centerY = chosen.y + chosen.height / 2
            if (centerX !in bounds.x..(bounds.x + bounds.width) || centerY !in bounds.y..(bounds.y + bounds.height)) return null
        }
        card.id to chosen
    }
    return CanvasGeometry(root, nodes.associateBy { it.id }, edges.toSet(), bounds, next, anchors)
}

/** Keep a lightweight inverse for a single drag, regardless of how many intermediate writes completed. */
internal data class CanvasMoveUndo(
    val origin: Map<String, CanvasBox>,
    val destination: Map<String, CanvasBox>,
    val bindings: Map<String, CanvasMoveBinding>? = null,
) {
    init { require(origin.isNotEmpty() && origin.keys == destination.keys) }
}

/** Text and labels may change independently. Membership, lock and geometry belong to a move. */
internal data class CanvasMoveBinding(
    val type: CanvasNodeType, val ref: String?, val locked: Boolean, val groups: Set<CanvasEdge>,
)

internal data class CanvasMoveStart(val box: CanvasBox, val binding: CanvasMoveBinding)

internal fun canvasMoveStarts(nodes: List<CanvasNode>, edges: List<CanvasEdge>, ids: Set<String>): Map<String, CanvasMoveStart> {
    val locked = canvasLockedIds(nodes, edges)
    val groups = mutableMapOf<String, MutableSet<CanvasEdge>>()
    for (edge in edges) if (edge.label == "group") {
        if (edge.fromNodeId in ids) groups.getOrPut(edge.fromNodeId) { mutableSetOf() }.add(edge)
        if (edge.toNodeId in ids) groups.getOrPut(edge.toNodeId) { mutableSetOf() }.add(edge)
    }
    return nodes.filter { it.id in ids }.associate { node ->
        node.id to CanvasMoveStart(node.bounds(), CanvasMoveBinding(node.type, node.refObjectId,
            node.id in locked, groups[node.id].orEmpty()))
    }
}

internal data class CanvasMoveConflict(
    val start: Map<String, CanvasMoveStart>, val stored: Map<String, CanvasMoveStart>,
    val requested: Map<String, Pair<Float, Float>>,
) {
    val canPlace = requested.keys == start.keys && stored.keys == start.keys && stored.all { (id, current) ->
        val original = start.getValue(id)
        !current.binding.locked && current.binding == original.binding &&
            current.box.width == original.box.width && current.box.height == original.box.height
    }
    val before = stored.mapValues { it.value.box }
    val desired = start.mapValues { (id, initial) ->
        val point = requested.getValue(id)
        initial.box.copy(x = point.first, y = point.second)
    }
}
