package com.halo.app.data.workspace

import com.halo.runtime.cognition.native.ChartPointMove

/** Work in plotted order. Keep the first matching point on ties and never wrap across a boundary. */
internal fun SheetChartData.moveFocus(move: ChartPointMove, current: Int?): Int? {
    if (points.isEmpty()) return null
    val index = if (current == null) 0 else points.indexOfFirst { it.row == current }.takeIf { it >= 0 } ?: return null
    return when (move) {
        ChartPointMove.FIRST -> points.first()
        ChartPointMove.LAST -> points.last()
        ChartPointMove.HIGHEST -> points.maxBy { it.value }
        ChartPointMove.LOWEST -> points.minBy { it.value }
        ChartPointMove.CURRENT -> points[index]
        ChartPointMove.NEXT -> points.getOrNull(index + 1)
        ChartPointMove.PREVIOUS -> points.getOrNull(index - 1)
    }?.row
}
