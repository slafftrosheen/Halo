package com.halo.app.ui.toolkit

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ui.theme.HostlessHaloTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class ScanPageFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun pdfImportCannotSilentlyReplaceOrJoinAHiddenDocument() {
        HaloScanMode.entries.forEach { mode ->
            assertFalse(scanNeedsPdfReview(mode, 0))
            assertEquals(mode != HaloScanMode.DOCUMENT, scanNeedsPdfReview(mode, 1))
            assertEquals(mode != HaloScanMode.DOCUMENT, scanNeedsPdfReview(mode, SCAN_PAGE_LIMIT))
        }
    }

    @Test fun rotatedPageFollowsItsPositionWithoutEditingTheOriginalPlan() {
        val original = ScanPagePlan(4, 1)
        val draft = original.rotate().move(1).move(1)
        assertEquals(3, draft.selected)
        assertEquals(listOf(0, 2, 3, 1), draft.pages.map { it.original })
        assertEquals(ScanPageSlot(1, 1), draft.pages.last())
        assertSame(draft, draft.move(1))
        assertEquals(ScanPagePlan(4, 1), original)
        assertEquals(original, original.rotate().rotate().rotate().rotate())
    }

    @Test fun removalSelectsANeighborAndProtectsTheOnlyRemainingPage() {
        val two = ScanPagePlan(3, 2).remove()
        assertEquals(1, two.selected)
        val one = two.copy(selected = 0).remove()
        assertEquals(0, one.selected)
        assertEquals(listOf(ScanPageSlot(1)), one.pages)
        assertSame(one, one.remove())
        assertTrue(runCatching { ScanPagePlan(0, 0) }.isFailure)
        assertTrue(runCatching { ScanPagePlan(2, 2) }.isFailure)
        assertTrue(runCatching { ScanPagePlan(SCAN_PAGE_LIMIT + 1, 0) }.isFailure)
    }

    @Test fun historyKeepsSourceIdentityAndBrowsingDoesNotEraseRedo() {
        val initial = ScanPagePlan(3, 1)
        val left = initial.rotate(clockwise = false)
        assertEquals(ScanPageSlot(1, 3), left.pages[1])
        assertEquals(initial, left.rotate())
        val start = ScanPageHistory(initial)
        assertSame(start, start.undo())
        val moved = start.edit(left).edit(left.move(-1))
        val removed = moved.edit(moved.draft.remove())
        assertEquals(listOf(0, 2), removed.draft.pages.map { it.original })
        assertEquals(moved.draft, removed.undo().draft)
        assertEquals(removed.draft, removed.undo().select(1).redo().draft)
        val branch = removed.undo().select(2)
        val changed = branch.edit(branch.draft.rotate())
        assertSame(changed, changed.redo())
        assertEquals(branch.draft, changed.undo().draft)
        assertEquals(initial, changed.undo().undo().undo().draft)
    }

    @Test fun historyIsBoundedAndSkipsActionsThatDoNotChangeAPage() {
        val start = ScanPageHistory(ScanPagePlan(1, 0))
        assertSame(start, start.edit(start.draft.remove()))
        var state = start
        repeat(50) { state = state.edit(state.draft.rotate()) }
        assertEquals(32, state.past.size)
        repeat(50) { state = state.undo() }
        assertTrue(state.past.isEmpty())
        assertEquals(32, state.future.size)
    }

    @Test fun selectingPreviewIsDistinctFromEditingAndRemovalIsReversibleBeforeApply() {
        val source = List(3) { Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888) }
        val applied = mutableListOf<ScanPagePlan>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1f) {
                ScanPageOrderPanel(source, 0, false, false, {}) { applied += it }
            }
        }
        compose.onNodeWithContentDescription("Original page 2, position 2").performClick()
        compose.onNodeWithText("View page 2").assertIsEnabled()
        compose.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        compose.onNodeWithText("Rotate left").performScrollTo().performClick()
        compose.onNodeWithText("Original page 2, rotated 270°").assertExists()
        compose.onNodeWithText("Remove page").performScrollTo().performClick()
        compose.onNodeWithText("Remove 1 and apply").assertIsEnabled()
        compose.onNodeWithContentDescription("Undo").performClick()
        compose.onNodeWithText("Original page 2, rotated 270°").assertExists()
        compose.onNodeWithContentDescription("Redo").performClick()
        assertTrue(applied.isEmpty())
        compose.onNodeWithText("Remove 1 and apply").performClick()
        assertEquals(listOf(0, 2), applied.single().pages.map { it.original })
    }

    @Test fun lastPageStartsInViewAndControlsLockWhileApplying() {
        val source = List(SCAN_PAGE_LIMIT) { Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888) }
        compose.setContent {
            HostlessHaloTheme(fontScale = 1f) {
                ScanPageOrderPanel(source, source.lastIndex, true, false, { error("Busy") }, { error("Busy") })
            }
        }
        compose.onNodeWithContentDescription("Original page 8, position 8")
            .assertIsDisplayed().assertIsSelected().assertIsNotEnabled()
        compose.onNodeWithText("Move earlier").assertIsNotEnabled()
        compose.onNodeWithText("Rotate right").assertIsNotEnabled()
        compose.onNodeWithText("Remove page").assertIsNotEnabled()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun applyRotatesOnlyTheChangedPageAndRetainsOtherImages() = runBlocking {
        val source = List(3) { Bitmap.createBitmap(20, 12, Bitmap.Config.ARGB_8888) }
        val draft = ScanPagePlan(3, 1).rotate().move(-1).copy(selected = 2).remove()
        val output = draft.render(source)
        assertEquals(2, output.size)
        assertEquals(12, output.first().width)
        assertEquals(20, output.first().height)
        assertSame(source.first(), output.last())
        assertEquals(20, source[1].width)
        assertFalse(source[2].isRecycled)
    }

    @Test fun largeTypePreservesResetAndExplicitRemovalConsent() {
        val source = List(3) { Bitmap.createBitmap(24, 16, Bitmap.Config.ARGB_8888) }
        val applied = mutableListOf<ScanPagePlan>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                ScanPageOrderPanel(source, 0, false, false, {}) { applied += it }
            }
        }
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Move earlier").assertIsNotEnabled()
        compose.onNodeWithText("Move later").performScrollTo().performClick()
        compose.onNodeWithText("Remove page").performScrollTo().performClick()
        compose.onNodeWithText("Remove 1 and apply").assertIsDisplayed()
        compose.onNodeWithText("Reset changes").performScrollTo().performClick()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        compose.onNodeWithText("Remove page").performScrollTo().performClick()
        assertTrue(applied.isEmpty())
        compose.onNodeWithText("Remove 1 and apply").performClick()
        assertEquals(listOf(1, 2), applied.single().pages.map { it.original })
    }
}
