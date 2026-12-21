package com.halo.app.ui.toolkit

import android.app.Application
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class AlbumStoryEditTest {
    @get:Rule val compose = createComposeRule()

    private val photos = (1..5).map { number ->
        HaloAlbumPhoto("$number", "Photo $number", null, "", "", Uri.EMPTY, "v1")
    }

    @Test fun reorderAndRemovalPreservePlaybackOrderAcrossSearch() {
        val original = AlbumStoryEdit(photos, "Holiday")
        val edited = original.move(4, -1).move(3, -1).remove(0)
        assertEquals(listOf("2", "5", "3", "4"), edited.ids)
        assertEquals(listOf("1", "2", "3", "4", "5"), original.ids)
        assertEquals(edited.photos, albumStoryPhotos(true, edited.ids.toSet(), edited.photos, photos.take(1)))
        assertSame(edited, edited.move(0, -1))
        assertSame(edited, edited.move(3, 1))
        assertSame(edited, edited.remove(-1))
    }

    @Test fun selectionCanBeClearedButAStoryCannotLoseItsLastPhoto() {
        val selection = AlbumStoryEdit(photos.take(1), null)
        assertTrue(selection.remove(0).ids.isEmpty())
        val preview = selection.copy(title = "My story")
        assertSame(preview, preview.remove(0))
    }

    @Test fun draftsDoNotOverwriteChangedSelectionOrReplacedSources() {
        val draft = AlbumStoryEdit(photos, null)
        assertTrue(draft.current(photos))
        assertFalse(draft.current(photos.reversed()))
        assertFalse(draft.current(photos.drop(1)))
        assertFalse(draft.current(listOf(photos.first().copy(version = "v2")) + photos.drop(1)))
        assertFalse(draft.current(listOf(photos.first().copy(uri = Uri.parse("content://fixture/replaced"))) + photos.drop(1)))
    }

    @Test fun changesStayInTheDialogUntilExplicitlyApplied() {
        val applied = mutableListOf<AlbumStoryEdit>()
        val initial = AlbumStoryEdit(photos.take(2), "Trip")
        compose.setContent {
            HostlessHaloTheme {
                AlbumStoryEditDialog(initial, {}) { applied += it }
            }
        }
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move photo 1 later").performScrollTo().performClick()
        compose.onNodeWithText("1. Photo 2").assertExists()
        compose.onNodeWithText("Reset changes").performScrollTo().performClick()
        compose.onNodeWithText("1. Photo 1").assertExists()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Remove photo 1 from story").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Remove photo 1 from story").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("   ")
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).performTextReplacement("Last day")
        assertTrue(applied.isEmpty())
        compose.onNodeWithText("Apply").performClick()
        assertEquals(listOf("2"), applied.single().ids)
        assertEquals("Last day", applied.single().title)
    }
}
