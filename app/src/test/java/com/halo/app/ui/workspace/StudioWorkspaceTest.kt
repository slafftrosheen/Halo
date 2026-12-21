package com.halo.app.ui.workspace

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StudioWorkspaceTest {
    private val items = listOf(
        StudioLibraryItem("a", "Ziemas krāsas", 100),
        StudioLibraryItem("b", "Łódź 2026", 300),
        StudioLibraryItem("c", "Alpha", 200),
        StudioLibraryItem("d", "Alpha", 300),
    )

    @Test fun recentAndTitleOrdersHaveStableTiesWithoutChangingTheSource() {
        fun ids(byName: Boolean) = studioLibraryRows(items, " ", byName, Locale.US).map { it.id }
        assertEquals(listOf("b", "d", "c", "a"), ids(false))
        assertEquals(listOf("d", "c"), ids(true).take(2))
        assertEquals(listOf("a", "b", "c", "d"), items.map { it.id })
    }

    @Test fun titleFilterAcceptsUnaccentedWordsInAnyOrder() {
        fun matching(query: String) = studioLibraryRows(items, query, false, Locale.US)
        assertEquals(listOf(items[0]), matching("KRASAS    ziema"))
        assertEquals(listOf(items[1]), matching("2026 lodz"))
        assertTrue(matching("alpha 2026").isEmpty())
    }

    @Test fun zoomClampsPanImmediatelyAndFitResetsTheViewport() {
        val view = StudioViewport()
        view.resize(IntSize(160, 80))
        view.setScale(10f, Offset(800f, -700f))
        assertEquals(4f, view.zoom, 0f)
        assertEquals(Offset(240f, -120f), view.pan)
        view.setScale(4f, Offset(-1f, 1f))
        assertEquals(Offset(239f, -119f), view.pan)
        view.resize(IntSize(80, 60))
        assertEquals(Offset(120f, -90f), view.pan)
        view.setScale(.5f)
        assertEquals(1f, view.zoom, 0f)
        assertEquals(Offset.Zero, view.pan)
    }
}
