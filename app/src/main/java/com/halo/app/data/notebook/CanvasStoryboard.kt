package com.halo.app.data.notebook

/** Only published page content can travel with a frame. Ink bookmarks retain live endpoint
 * offsets, and private review pins stay on the original board even when their centres overlap. */
internal fun CanvasNode.pageCards(nodes: List<CanvasNode>): List<CanvasNode> =
    nodes.filter { !it.type.isCanvasContainer() && it.type != CanvasNodeType.COMMENT &&
        it.type != CanvasNodeType.INK_SELECTION && containsCenter(it) }.sortedBy { it.zIndex }

internal enum class CanvasPageDirection { RIGHT, BELOW, LEFT, ABOVE }

internal data class CanvasPageCopy(
    val source: CanvasNode, val placement: CanvasPageDirection,
    val page: List<CanvasNode>, val links: List<CanvasEdge>,
    val dx: Float, val dy: Float,
    private val sourceNodes: List<CanvasNode>, private val sourceEdges: Set<CanvasEdge>,
) {
    val cardCount get() = page.count { !it.type.isCanvasContainer() }
    val groups get() = page.size - cardCount - 1
    val linked get() = page.count { it.refObjectId != null }

    fun current(nodes: List<CanvasNode>, edges: List<CanvasEdge>) =
        nodes == sourceNodes && edges.size == sourceEdges.size && edges.toSet() == sourceEdges

    companion object {
        /** Use a free strip beyond anything blocking this page, including cards spilling past its
         * edge. The copy has fresh IDs, unchanged card sizes and new links only within the new page. */
        fun plan(nodes: List<CanvasNode>, edges: List<CanvasEdge>, id: String,
            direction: CanvasPageDirection): CanvasPageCopy? {
            val frame = nodes.singleOrNull { it.id == id && it.type == CanvasNodeType.FRAME && it.refObjectId == null }
                ?: return null
            val cards = frame.pageCards(nodes)
            if (cards.size > 200) return null
            val inside = cards.mapTo(hashSetOf()) { it.id }
            val groups = nodes.filter { group ->
                group.type == CanvasNodeType.GROUP && group.x >= frame.x && group.y >= frame.y &&
                    group.x + group.width <= frame.x + frame.width && group.y + group.height <= frame.y + frame.height &&
                    edges.none { it.fromNodeId == group.id && it.label == "group" && it.toNodeId !in inside }
            }
            val selected = inside + groups.map { it.id } + frame.id
            if (selected.size > 241 || canvasLockedIds(nodes, edges).any { it in selected }) return null
            val page = nodes.filter { it.id in selected }
            val links = edges.filter { it.fromNodeId in selected && it.toNodeId in selected }
            if (links.size > 600 || page.sumOf { it.text.length.toLong() } > 4_000_000L ||
                (nodes.maxOfOrNull { it.zIndex } ?: 0).toLong() + page.size >= Int.MAX_VALUE) return null
            val left = page.minOf { it.x }
            val right = page.maxOf { it.x + it.width }
            val top = page.minOf { it.y }
            val bottom = page.maxOf { it.y + it.height }
            val horizontal = direction == CanvasPageDirection.RIGHT || direction == CanvasPageDirection.LEFT
            val positive = direction == CanvasPageDirection.RIGHT || direction == CanvasPageDirection.BELOW
            val low = if (horizontal) left else top
            val high = if (horizontal) right else bottom
            val spans = nodes.asSequence().filter {
                if (horizontal) it.y < bottom + 24f && it.y + it.height > top - 24f
                else it.x < right + 24f && it.x + it.width > left - 24f
            }.map {
                val a = if (horizontal) it.x else it.y
                val b = a + if (horizontal) it.width else it.height
                if (positive) (a - high - 32f) to (b - low + 32f)
                else (low - b - 32f) to (high - a + 32f)
            }.sortedBy { it.first }
            var delta = high - low + 48f
            for ((near, far) in spans) {
                if (near >= delta) break
                if (far > delta) delta = far + 1f
            }
            val shift = if (positive) delta else -delta
            val dx = if (horizontal) shift else 0f
            val dy = if (horizontal) 0f else shift
            if (left + dx !in -100000f..100000f || right + dx !in -100000f..100000f ||
                top + dy !in -100000f..100000f || bottom + dy !in -100000f..100000f) return null
            return CanvasPageCopy(frame, direction, page, links, dx, dy, nodes.toList(), edges.toSet())
        }
    }
}

internal fun String.frameTitle(): String = trim().also {
    require(it.isNotBlank() && it.length <= 80 && it.none(Char::isISOControl))
}

internal fun String?.structuralLink(): Boolean = this == "group" || this == "selection" ||
    this == com.halo.app.ui.canvas.v13.InkSheets.CONTINUES_LABEL

/** Structural links control dragging, pen pages or a live bookmark. They cannot be manufactured
 * by typing a relation name, relabelled, or reversed behind those owners' backs. */
internal fun String.connectionLabel(): String? = trim().also {
    require(it.length <= 100 && it.none(Char::isISOControl) && !it.structuralLink())
}.ifEmpty { null }

internal data class CanvasLinkEdit(val target: CanvasConnectionTarget, val label: String, val reverse: Boolean) {
    fun proposed(nodes: List<CanvasNode>, edges: List<CanvasEdge>): CanvasEdge? {
        val edge = target.edge
        if (!target.matches(nodes, edges) || edge.label.structuralLink()) return null
        val fixed = canvasLockedIds(nodes, edges)
        if (edge.fromNodeId in fixed || edge.toNodeId in fixed) return null
        val next = runCatching { label.connectionLabel() }.getOrElse { return null }
        if (!reverse) return edge.copy(label = next).takeIf { it != edge }
        if (edges.any { it.fromNodeId == edge.toNodeId && it.toNodeId == edge.fromNodeId }) return null
        return edge.copy(fromNodeId = edge.toNodeId, toNodeId = edge.fromNodeId, label = next)
    }
}
