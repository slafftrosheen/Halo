package com.halo.app.data.notebook

/** Only plain text owned by the board is editable inline. A link always belongs to its source. */
internal data class CanvasCardText(val id: String, val kind: CanvasNodeType, val before: String, val after: String) {
    init { require(kind in setOf(CanvasNodeType.STICKY, CanvasNodeType.TEXT, CanvasNodeType.TAG,
        CanvasNodeType.GROUP, CanvasNodeType.FRAME)) }
    fun reversed() = copy(before = after, after = before)
    fun accepts(node: CanvasNode?) = node != null && id == node.id && kind == node.type && node.refObjectId == null
}

internal data class CanvasCardConflict(val edit: CanvasCardText, val stored: CanvasNode?)
internal enum class CanvasCardDecision { SEPARATE, LOCAL, STORED }
