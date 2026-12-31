package com.halo.app.data.notebook

internal enum class CanvasLayerMove { FORWARD_ONE, BACKWARD_ONE, TO_FRONT, TO_BACK }

/** Back to front, just like painting and printing. Frames and groups stay behind their contents.
 * Locked cards are fixed boundaries. Moving a disjoint selection keeps its internal order. */
internal class CanvasLayerPlan private constructor(
    private val source: List<CanvasNode>, private val edges: List<CanvasEdge>,
    val selected: Set<String>, val fixed: Set<String>, val before: List<CanvasNode>, val after: List<CanvasNode>,
) {
    val changed: Boolean get() = before != after
    val containers: Boolean get() = before.first().type.isCanvasContainer()

    fun current(nodes: List<CanvasNode>, links: List<CanvasEdge>): Boolean =
        source == nodes && (edges == links || edges.size == links.size && edges.toSet() == links.toSet())

    fun move(direction: CanvasLayerMove): CanvasLayerPlan? {
        val result = after.toMutableList()
        forEachRun { start, end ->
            when (direction) {
                CanvasLayerMove.FORWARD_ONE -> for (i in end - 2 downTo start) {
                    if (result[i].id in selected && result[i + 1].id !in selected)
                        java.util.Collections.swap(result, i, i + 1)
                }
                CanvasLayerMove.BACKWARD_ONE -> for (i in start + 1 until end) {
                    if (result[i].id in selected && result[i - 1].id !in selected)
                        java.util.Collections.swap(result, i, i - 1)
                }
                CanvasLayerMove.TO_FRONT, CanvasLayerMove.TO_BACK -> {
                    val (picked, rest) = result.subList(start, end).partition { it.id in selected }
                    val sorted = if (direction == CanvasLayerMove.TO_FRONT) rest + picked else picked + rest
                    for (i in start until end) result[i] = sorted[i - start]
                }
            }
        }
        if (result == after) return null
        val next = CanvasLayerPlan(source, edges, selected, fixed, before, result)
        return next.takeIf { it.targets() != null }
    }

    private inline fun forEachRun(block: (start: Int, end: Int) -> Unit) {
        var start = 0
        for (i in 0..before.size) {
            if (i == before.size || before[i].id in fixed) {
                if (i > start) block(start, i)
                start = i + 1
            }
        }
    }

    /** Reuse existing layer slots. A legacy board can contain equal z values: spread them only
     * within the current unlocked run, or refuse if there are no distinct values between locks. */
    fun targets(): Map<String, Int>? {
        val layers = linkedMapOf<String, Int>()
        forEachRun { start, end ->
            if ((start until end).any { before[it].id != after[it].id }) {
                val low = if (start == 0) Int.MIN_VALUE.toLong() else before[start - 1].zIndex.toLong() + 1L
                val high = if (end == before.size) Int.MAX_VALUE - 1L else before[end].zIndex.toLong() - 1L
                if (high - low + 1L < end - start) return null
                var previous = low - 1L
                for (i in start until end) {
                    val layer = before[i].zIndex.toLong().coerceIn(previous + 1L, high - (end - 1 - i))
                    if (after[i].zIndex != layer.toInt()) layers[after[i].id] = layer.toInt()
                    previous = layer
                }
            }
        }
        return layers
    }

    companion object {
        /** The slide list, board stack and PDF chooser share one persistent frame order. Assign only
         * frame slots and never cross a locked frame or a locked group between two frames. */
        fun frameOrder(nodes: List<CanvasNode>, edges: List<CanvasEdge>, ids: List<String>): CanvasLayerPlan? {
            val band = nodes.filter { it.type.isCanvasContainer() }.sortedBy { it.zIndex }
            val frames = band.filter { it.type == CanvasNodeType.FRAME }
            if (ids.size != frames.size || ids.toSet() != frames.mapTo(hashSetOf()) { it.id }) return null
            val lookup = frames.associateBy { it.id }
            val fixed = canvasLockedIds(nodes, edges)
            val runs = mutableMapOf<String, Int>()
            var run = 0
            for (item in band) {
                if (item.id in fixed) run++
                runs[item.id] = run
                if (item.id in fixed) run++
            }
            val changed = linkedSetOf<String>()
            var index = 0
            val target = band.map { slot ->
                if (slot.type != CanvasNodeType.FRAME) slot
                else {
                    val next = lookup.getValue(ids[index++])
                    if (next != slot) {
                        if (runs[slot.id] != runs[next.id]) return null
                        changed += next.id
                    }
                    next
                }
            }
            return CanvasLayerPlan(nodes.toList(), edges.toList(), changed, fixed, band, target)
                .takeIf { it.targets() != null }
        }

        fun start(nodes: List<CanvasNode>, edges: List<CanvasEdge>, ids: Set<String>): CanvasLayerPlan? {
            if (ids.isEmpty()) return null
            val chosen = nodes.filter { it.id in ids }
            if (chosen.size != ids.size) return null
            val containers = chosen.first().type.isCanvasContainer()
            if (chosen.any { it.type.isCanvasContainer() != containers }) return null
            val fixed = canvasLockedIds(nodes, edges)
            if (ids.any { it in fixed }) return null
            val band = nodes.filter { it.type.isCanvasContainer() == containers }.sortedBy { it.zIndex }
            return CanvasLayerPlan(nodes.toList(), edges.toList(), ids.toSet(), fixed, band, band)
        }
    }
}
