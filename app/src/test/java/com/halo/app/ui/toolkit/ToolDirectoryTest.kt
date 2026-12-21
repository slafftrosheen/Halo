package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.app.ui.saveToolPreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class ToolDirectoryTest {
    @get:Rule val compose = createComposeRule()
    private val opened = mutableListOf<String>()
    private fun show(fontScale: Float = 1f, dark: Boolean = false,
        available: Set<String> = HaloToolkit.tools.map { it.route }.toSet()) {
        compose.setContent {
            HostlessHaloTheme(darkTheme = dark, fontScale = fontScale) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
                        HaloToolkitShelf(easy = fontScale > 1f, onEdit = null, availableRoutes = available) {
                            opened += it
                        }
                    }
                }
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun pinnedToolsUseDistinctIconsAndDirectActions() {
        show()
        assertEquals(HaloToolkit.tools.size, HaloToolkit.tools.distinctBy { it.symbol }.size)
        compose.onNodeWithText("Studio").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        compose.onNodeWithText("Canvas").assertIsDisplayed()
        compose.saveToolPreview("pinned")
        assertEquals(emptyList<String>(), opened)
        compose.onNodeWithText("Canvas").performClick()
        assertEquals(listOf("canvases"), opened)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun fullDirectoryExposesEveryToolIncludingPhotoCoach() {
        show(dark = true)
        compose.onNodeWithText("All tools").performClick()
        compose.onNodeWithText("Pinned tools").assertDoesNotExist()
        compose.onNodeWithText("Photo coach").assertHasClickAction()
        compose.saveToolPreview("directory")
        compose.onNodeWithText("Notes").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("file_tools"), opened)
    }

    @Test fun restrictedDirectoryUsesOnlyProvidedDestinationsAtDoubleTextSize() {
        show(fontScale = 2f, available = setOf("studio", "study"))
        compose.onNodeWithText("Canvas").assertDoesNotExist()
        compose.onNodeWithText("All tools").performScrollTo().performClick()
        compose.onNodeWithText("Recorder").assertDoesNotExist()
        compose.onNodeWithText("Photo coach").assertDoesNotExist()
        compose.onNodeWithText("Study").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf("study"), opened)
    }

    @Test fun categoryMenuCountsOnlyAvailableToolsAndCanReset() {
        show(available = setOf("studio", "record", "scan"))
        compose.onNodeWithText("All tools").performClick()
        compose.onNodeWithText("All categories · 3").performClick()
        compose.onNodeWithText("Capture · 2").performClick()
        compose.onNodeWithText("Studio").assertDoesNotExist()
        compose.onNodeWithText("Recorder").assertHasClickAction()
        compose.onNodeWithText("Capture · 2").performClick()
        compose.onNodeWithText("All categories").performClick()
        compose.onNodeWithText("Studio").performScrollTo().performClick()
        assertEquals(listOf("studio"), opened)
    }

    @Test fun replacingOnePinIsAReversibleDraftAndNeverOpensTheTool() {
        show()
        compose.onNodeWithText("Edit pins").performClick()
        compose.onNodeWithContentDescription("Pin Focus").performScrollTo().performClick()
        compose.onNode(hasText("Studio") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithContentDescription("Unpin Focus").assertExists()
        compose.onNodeWithContentDescription("Unpin Studio").assertDoesNotExist()
        compose.onNodeWithText("4 of 4 pinned").assertExists()
        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithContentDescription("Unpin Studio").assertExists()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun pinEditorKeepsApplyReachableAndCanUndoBeforeSaving() {
        show()
        compose.onNodeWithText("Edit pins").performClick()
        compose.onNodeWithText("4 of 4 pinned").assertIsDisplayed()
        compose.onNodeWithContentDescription("Unpin Studio").performClick()
        compose.onNodeWithText("3 of 4 pinned").assertIsDisplayed()
        compose.onNodeWithText("Apply").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithText("4 of 4 pinned").assertIsDisplayed()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        assertEquals(emptyList<String>(), opened)
    }

    @Test fun movingPinUpdatesItsPositionAndUndoRestoresTheFirstSlot() {
        show()
        compose.onNodeWithText("Edit pins").performClick()
        compose.onNodeWithContentDescription("Move Studio up").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move Studio down")
            .assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithContentDescription("Move Studio up").assertIsEnabled()
        compose.onNodeWithContentDescription("Move Notes up").assertIsNotEnabled()
        compose.onNodeWithText("Pinned · 2 of 4").assertExists()
        compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithContentDescription("Move Studio up").assertIsNotEnabled()
        compose.onNodeWithText("Apply").assertIsNotEnabled()
        assertEquals(emptyList<String>(), opened)
    }
}
