package com.halo.app.data.notebook

import kotlin.math.ceil
import kotlin.math.sqrt

internal enum class CanvasLayout { GRID, ROW, COLUMN }

internal data class CanvasBox(val x: Float, val y: Float, val width: Float, val height: Float)

/** Preview only. The repository recalculates the entire layout before moving anything. */
internal data class CanvasTidyPlan(
    val layout: CanvasLayout,
    val selection: Set<String>?,
    val before: Map<String, CanvasBox>,
    val eligible: Int,
    val targets: Map<String, CanvasBox>,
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
): CanvasTidyPlan {
    val before = nodes.associate { it.id to CanvasBox(it.x, it.y, it.width, it.height) }
    val fixed = canvasDragTargets(nodes, edges, nodes.filter {
        it.locked || it.type.isCanvasContainer() || it.type == CanvasNodeType.COMMENT ||
            it.type == CanvasNodeType.INK_SELECTION || it.type == CanvasNodeType.TAG
    }.mapTo(hashSetOf()) { it.id })
    val cards = nodes.filter { it.id !in fixed && (selection == null || it.id in selection) }
        .sortedWith(compareBy({ it.y }, { it.x }, { it.zIndex }, { it.id }))
    val targets = linkedMapOf<String, CanvasBox>()
    val plan = CanvasTidyPlan(layout, selection, before, cards.size, emptyMap())
    if (cards.size !in 2..CANVAS_TIDY_LIMIT) return plan
    val ids = cards.mapTo(hashSetOf()) { it.id }
    val obstacles = nodes.filter { it.id !in ids }.sortedBy { it.y }
    val columns = when (layout) {
        CanvasLayout.GRID -> ceil(sqrt(cards.size.toDouble())).toInt()
        CanvasLayout.ROW -> cards.size
        CanvasLayout.COLUMN -> 1
    }
    val gap = 24f
    val widths = FloatArray(columns)
    cards.forEachIndexed { index, card ->
        widths[index % columns] = maxOf(widths[index % columns], card.width)
    }
    val left = cards.minOf { it.x }
    var top = cards.minOf { it.y }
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
    return plan.copy(targets = targets)
}
