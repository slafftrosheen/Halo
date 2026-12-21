package com.halo.app.ui.workspace

import android.app.Application
import com.halo.app.ui.saveToolPreview
import org.robolectric.annotation.GraphicsMode
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.studio.StudioDocument
import com.halo.app.data.studio.StudioLayer
import com.halo.app.data.studio.StudioLayerKind
import com.halo.app.data.studio.StudioPreset
import com.halo.app.data.studio.StudioTemplates
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class StudioControlStripTest {
    @get:Rule val compose = createComposeRule()

    @Test fun templateChoiceCommunicatesSelectionAndRespectsBusyState() {
        var chosen by mutableStateOf(false)
        var enabled by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme {
                StudioTemplateTile(StudioPreset.POSTCARD, chosen, true, { chosen = true }, enabled = enabled) {}
            }
        }
        compose.onNodeWithText("A postcard").assertIsNotEnabled().assertIsNotSelected()
        compose.runOnIdle { enabled = true }
        compose.onNodeWithText("A postcard").performClick().assertIsSelected()
    }

    @Test fun activeHeadlineOpensDirectlyWithoutOpeningTheLayerList() {
        val doc = StudioTemplates.document(StudioPreset.PORTRAIT, "New release")
        var edited: String? = null
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.8f) {
                StudioControlStrip(doc, remember { StudioViewport() }, false, false, false,
                    {}, {}, { error("Opened layer list") }, {}, { edited = it.text })
            }
        }
        compose.onNodeWithContentDescription("Edit layer").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Zoom 100%").assertIsDisplayed()
        compose.runOnIdle { assertEquals("New release", edited) }
    }

    @Test fun librarySwitchRespectsBusyAndSourceHandoffAtLargeText() {
        var busy by mutableStateOf(true)
        var handoff by mutableStateOf(false)
        var canvas by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.8f) {
                StudioLibraryHeader(canvas, empty = true, enabled = !busy,
                    onSwitch = if (handoff) null else ({ canvas = !canvas }))
            }
        }
        compose.onNodeWithText("Canvases").assertIsNotEnabled()
        compose.runOnIdle { busy = false }
        compose.onNodeWithText("Canvases").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Start a board", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Studio projects").performClick()
        compose.runOnIdle { handoff = true }
        compose.onNodeWithText("Canvases").assertDoesNotExist()
        compose.onNodeWithText("Studio projects").assertIsDisplayed()
    }

    @Test fun limitsAreAvailableOnDemandAndCanBeCollapsed() {
        compose.setContent { HostlessHaloTheme { StudioLibraryLimits() } }
        compose.onNodeWithText("4096 px", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Show project limits").performClick()
        compose.onNodeWithText("4096 px", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Hide project limits").performClick()
        compose.onNodeWithText("4096 px", substring = true).assertDoesNotExist()
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun layerChooserShowsRestrictionsAndDispatchesOnlyTheChosenLayer() {
        val background = StudioLayer(id = "base", name = "Paper", kind = StudioLayerKind.RECTANGLE, locked = true)
        val text = StudioLayer(id = "text", name = "Title", kind = StudioLayerKind.TEXT)
        val doc = StudioDocument(layers = listOf(background, text), selectedLayerId = text.id)
        val selections = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                androidx.compose.material3.Surface {
                    StudioControlStrip(doc, remember { StudioViewport() }, false, true, false,
                        {}, {}, {}, { selections += it })
                }
            }
        }
        compose.saveToolPreview("studio")
        compose.onNodeWithText("Title").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Locked").assertIsDisplayed()
        assertEquals(emptyList<String>(), selections)
        compose.onNodeWithText("Paper").assertIsNotSelected().performClick()
        assertEquals(listOf("base"), selections)
    }

    @Test fun zoomIsIndependentOfEditHistoryAndBusyState() {
        val view = StudioViewport()
        var busy by mutableStateOf(false)
        var undos = 0
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                StudioControlStrip(StudioDocument(), view, busy, true, false,
                    { undos++ }, {}, {}, {})
            }
        }
        compose.onNodeWithContentDescription("Redo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Undo").assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { busy = true }
        compose.onNodeWithContentDescription("Undo").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Zoom 100%").performClick()
        compose.onNodeWithText("Fit image").assertIsSelected()
        compose.onNodeWithText("200%").assertIsNotSelected().performClick()
        compose.onNodeWithContentDescription("Zoom 200%").performClick()
        compose.onNodeWithText("Fit image").assertIsNotSelected().performClick()
        compose.runOnIdle {
            assertEquals(1f, view.zoom, 0f)
            assertEquals(1, undos)
        }
    }

    @Test fun emptyLibraryFilterCanBeClearedAtLargeText() {
        var query by mutableStateOf("absent")
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                StudioLibraryFilter(false, query, { query = it }, false, {}, if (query.isBlank()) 1 else 0)
            }
        }
        compose.onNodeWithText("Clear search").assertIsDisplayed().performClick()
        compose.onNodeWithText("Projects · 1").assertIsDisplayed()
        assertEquals("", query)
    }

    @Test fun layerMenuDistinguishesMatchingNamesAndOpensTheCurrentLayer() {
        val shape = StudioLayer(id = "shape", name = "Postcard", kind = StudioLayerKind.RECTANGLE)
        val words = StudioLayer(id = "words", name = "Postcard", kind = StudioLayerKind.TEXT)
        var edited: String? = null
        val document = StudioDocument(layers = listOf(shape, words), selectedLayerId = words.id)
        compose.setContent {
            HostlessHaloTheme {
                StudioControlStrip(document, remember { StudioViewport() }, false, false, false,
                    {}, {}, {}, {}, { edited = it.id })
            }
        }
        compose.onNodeWithText("Postcard").performClick()
        compose.onNodeWithText("Text").assertIsDisplayed()
        compose.onNodeWithText("Rectangle").assertIsDisplayed()
        compose.onNodeWithText("Edit layer").performClick()
        compose.runOnIdle { assertEquals("words", edited) }
    }

    @Test fun easyModeCanRedoOnlyWhenHistoryIsAvailable() {
        var ready by mutableStateOf(false)
        var count = 0
        compose.setContent {
            HostlessHaloTheme { StudioEasyActions(false, false, ready, {}, {}, {}, {}, { count++ }) }
        }
        compose.onNodeWithText("Redo").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { ready = true }
        compose.onNodeWithText("Redo").performClick()
        compose.runOnIdle { assertEquals(1, count) }
    }
}
