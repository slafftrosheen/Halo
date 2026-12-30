package com.halo.app.data.notebook

import kotlin.math.ceil
import kotlin.math.sqrt

internal enum class CanvasLayout(val action: String? = null) {
    GRID, ROW, COLUMN,
    LEFT("Align left"), CENTER("Align center"), RIGHT("Align right"),
    TOP("Align top"), MIDDLE("Align middle"), BOTTOM("Align bottom"),
    DISTRIBUTE_X("Distribute horizontally"), DISTRIBUTE_Y("Distribute vertically");

    val minimum get() = if (this == DISTRIBUTE_X || this == DISTRIBUTE_Y) 3 else 2
    val isAlignment get() = action != null
}

internal enum class CanvasLayoutIssue { FIXED, NO_SPACE, SELECTION, LIMIT }

internal data class CanvasBox(val x: Float, val y: Float, val width: Float, val height: Float)

/** Preview only. The repository recalculates the entire layout before moving anything. */
internal data class CanvasTidyPlan(
    val layout: CanvasLayout,
    val selection: Set<String>?,
    val before: Map<String, CanvasBox>,
    val eligible: Int,
    val targets: Map<String, CanvasBox>,
    val gap: Int = 24,
    val frame: String? = null,
    val issue: CanvasLayoutIssue? = null,
    val sources: Map<String, CanvasNode> = emptyMap(),
    val links: Set<CanvasEdge> = emptySet(),
) {
    val movedIds = targets.keys.filterTo(mutableSetOf()) { targets[it] != before[it] }
}

internal const val CANVAS_TIDY_LIMIT = 100

/** Null selection means the whole board. Never infer board scope from an empty selection. */
internal fun canvasTidyPlan(
    nodes: List<CanvasNode>,
    edges: List<CanvasEdge>,
    selection: Set<String>?,
    layout: CanvasLayout,
    spacing: Int = 24,
): CanvasTidyPlan {
    require(spacing in 0..96)
    val before = nodes.associate { it.id to CanvasBox(it.x, it.y, it.width, it.height) }
    val frame = nodes.singleOrNull { it.id == selection?.singleOrNull() && it.type == CanvasNodeType.FRAME && it.refObjectId == null }
    val plan = CanvasTidyPlan(layout, selection, before, 0, emptyMap(), spacing, frame?.id,
        sources = nodes.associateBy { it.id }, links = edges.toSet())
    if (selection != null && (selection.isEmpty() || !before.keys.containsAll(selection)))
        return plan.copy(issue = CanvasLayoutIssue.SELECTION)
    val fixed = canvasDragTargets(nodes, edges, nodes.filter {
        it.locked || (it.type.isCanvasContainer() && it != frame) || it.type == CanvasNodeType.COMMENT ||
            it.type == CanvasNodeType.INK_SELECTION || it.type == CanvasNodeType.TAG
    }.mapTo(hashSetOf()) { it.id })
    if (frame != null && frame.id in fixed) return plan.copy(issue = CanvasLayoutIssue.FIXED)
    val scope = if (frame == null) selection else canvasDragTargets(nodes, edges, setOf(frame.id)) - frame.id
    val cards = nodes.filter { it.id != frame?.id && it.id !in fixed && (scope == null || it.id in scope) }
        .sortedWith(compareBy({ it.y }, { it.x }, { it.zIndex }, { it.id }))
    val eligible = plan.copy(eligible = cards.size)
    if (scope != null && cards.size != scope.size && frame == null) return eligible.copy(issue = CanvasLayoutIssue.FIXED)
    if (cards.size > CANVAS_TIDY_LIMIT) return eligible.copy(issue = CanvasLayoutIssue.LIMIT)
    if (cards.size < layout.minimum) return eligible
    val ids = cards.mapTo(hashSetOf()) { it.id }
    val obstacles = nodes.filter { it.id !in ids && it.id != frame?.id }.sortedBy { it.y }
    val targets = linkedMapOf<String, CanvasBox>()
    fun finish(): CanvasTidyPlan {
        if (targets.values.any { it.x !in -100000f..100000f || it.y !in -100000f..100000f ||
                frame != null && (it.x < frame.x || it.y < frame.y || it.x + it.width > frame.x + frame.width ||
                it.y + it.height > frame.y + frame.height) }) return eligible.copy(issue = CanvasLayoutIssue.NO_SPACE)
        return eligible.copy(targets = targets)
    }
    if (layout.isAlignment) {
        if (selection == null) return eligible.copy(issue = CanvasLayoutIssue.SELECTION)
        val left = cards.minOf { it.x }
        val right = cards.maxOf { it.x + it.width }
        val top = cards.minOf { it.y }
        val bottom = cards.maxOf { it.y + it.height }
        val order = if (layout == CanvasLayout.DISTRIBUTE_X) cards.sortedBy { it.x } else cards
        val stepX = (order.last().x - order.first().x) / (order.size - 1)
        val stepY = (order.last().y - order.first().y) / (order.size - 1)
        order.forEachIndexed { index, node ->
            val x = when (layout) {
                CanvasLayout.LEFT -> left
                CanvasLayout.CENTER -> (left + right - node.width) / 2f
                CanvasLayout.RIGHT -> right - node.width
                CanvasLayout.DISTRIBUTE_X -> if (index == order.lastIndex) node.x else order.first().x + stepX * index
                else -> node.x
            }
            val y = when (layout) {
                CanvasLayout.TOP -> top
                CanvasLayout.MIDDLE -> (top + bottom - node.height) / 2f
                CanvasLayout.BOTTOM -> bottom - node.height
                CanvasLayout.DISTRIBUTE_Y -> if (index == order.lastIndex) node.y else order.first().y + stepY * index
                else -> node.y
            }
            targets[node.id] = before.getValue(node.id).copy(x = x, y = y)
        }
        return finish()
    }
    val columns = when (layout) {
        CanvasLayout.GRID -> ceil(sqrt(cards.size.toDouble())).toInt()
        CanvasLayout.ROW -> cards.size
        CanvasLayout.COLUMN -> 1
        else -> error("Expected a grid layout")
    }
    val gap = spacing.toFloat()
    val widths = FloatArray(columns)
    cards.forEachIndexed { index, card ->
        widths[index % columns] = maxOf(widths[index % columns], card.width)
    }
    val left = frame?.let { it.x + gap } ?: cards.minOf { it.x }
    var top = frame?.let { it.y + gap } ?: cards.minOf { it.y }
    for (row in cards.chunked(columns)) {
        val height = row.maxOf { it.height }
        val right = left + widths.take(row.size).sum() + (row.size - 1) * gap
        // Moving the row down preserves the columns. Top-to-bottom traversal
        // ensures a later correction cannot reintroduce a previous collision.
        for (obstacle in obstacles) {
            if (obstacle.y >= top + height + gap) break
            if (obstacle.x < right + gap && obstacle.x + obstacle.width + gap > left) {
                top = maxOf(top, obstacle.y + obstacle.height + gap)
            }
        }
        var x = left
        row.forEachIndexed { index, card ->
            targets[card.id] = before.getValue(card.id).copy(x = x, y = top)
            x += widths[index] + gap
        }
        top += height + gap
    }
    return finish()
}
