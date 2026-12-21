package com.halo.app.ui.screens.notebook

import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import org.junit.Assert.assertEquals
import org.junit.Test

class CanvasPlacementTest {
    private val first = CanvasNode("a", CanvasNodeType.TEXT, null, "Old", 60f, 90f, 240f, 150f, 1)
    private val second = first.copy(id = "b", y = 84f, zIndex = 2)

    @Test fun listInsertionAvoidsNearAndExactOverlapsAndUsesAvailableGaps() {
        val third = first.copy(id = "c", y = 256f)
        assertEquals(60f to 422f, freeCanvasTextPosition(listOf(third, first, second), 60f, 84f))
        assertEquals(60f to 256f, freeCanvasTextPosition(listOf(first, third.copy(y = 422f)), 60f, 90f))
        assertEquals(60f to 90f, freeCanvasTextPosition(listOf(first.copy(x = 320f)), 60f, 90f))
    }

    @Test fun showingAnOlderCardRaisesOnlyThatSiblingAndPreservesSavedOrder() {
        val frame = first.copy(id = "frame", type = CanvasNodeType.FRAME, zIndex = 10)
        val nodes = listOf(first, second, frame)
        assertEquals(listOf(frame, second, first), nodes.sortedWith(canvasPaintOrder(first.id)))
        assertEquals(listOf(frame, first, second), nodes.sortedWith(canvasPaintOrder(frame.id)))
        assertEquals(listOf(frame, first, second), nodes.sortedWith(canvasPaintOrder(null)))
        assertEquals(60f to 90f, freeCanvasTextPosition(listOf(frame), 60f, 90f))
    }
}
