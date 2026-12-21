package com.halo.app.ui.workspace

import android.app.Application
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.studio.*
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class StudioLayerPanelTest {
    @get:Rule val compose = createComposeRule()
    private val sky = StudioLayer(id = "sky", name = "Sky", kind = StudioLayerKind.RECTANGLE)
    private val sun = StudioLayer(id = "sun", name = "Sun", kind = StudioLayerKind.ELLIPSE)
    private var document by mutableStateOf(StudioDocument(layers = listOf(sky, sun), selectedLayerId = sun.id))
    private var busy by mutableStateOf(false)

    private fun render(fontScale: Float = 1f) {
        compose.setContent {
            HostlessHaloTheme(fontScale = fontScale) {
                StudioLayerPanel(StudioProject("test", "Poster", 1, document, StudioSession(document)),
                    busy, emptyList(), { document = document.apply(it) }, {}, {}, {}, {}, {}, {}) {
                    Text("Artwork preview")
                }
            }
        }
    }

    @Test fun reorderAndDuplicateOperateOnTheSelectedLayerInPaintOrder() {
        render()
        compose.onNodeWithContentDescription("Move layer up").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Move layer down").performClick()
        compose.runOnIdle { assertEquals(listOf(sun, sky), document.layers) }
        compose.onNodeWithContentDescription("Move layer down").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Duplicate layer").performClick()
        compose.runOnIdle {
            val copy = document.layers[1]
            assertEquals("Copy of Sun", copy.name)
            assertEquals(copy.id, document.selectedLayerId)
            assertEquals(sun, copy.copy(id = sun.id, name = sun.name))
        }
    }

    @Test fun visibilityLockAndPreviewRespectEditorState() {
        render()
        compose.onNodeWithContentDescription("Hide Sun").performClick()
        compose.onNodeWithContentDescription("Lock Sun").performClick()
        compose.onNodeWithText("Ellipse · Locked · Hidden").assertIsDisplayed()
        compose.onNodeWithContentDescription("Show Sun").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Duplicate layer").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Unlock Sun").performClick()
        compose.onNodeWithContentDescription("Show Sun").performClick()
        compose.runOnIdle { assertEquals(sun, document.layers.last()); busy = true }
        compose.onNodeWithContentDescription("Hide Sun").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Lock Sun").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Preview").assertIsOff().performClick()
        compose.onNodeWithText("Artwork preview").assertIsDisplayed()
        compose.onNodeWithContentDescription("Preview").assertIsOn().performClick()
        compose.onNodeWithText("Artwork preview").assertDoesNotExist()
    }

    @Test fun menuMovesAcrossTheStackWithoutChangingTheSelectedLayer() {
        val moon = sun.copy(id = "moon", name = "Moon")
        document = StudioDocument(layers = listOf(sky, moon, sun), selectedLayerId = sun.id)
        render()
        compose.onNodeWithContentDescription("More actions for Sky").performClick()
        compose.onNodeWithText("Send to back").assertIsNotEnabled()
        compose.onNodeWithText("Bring to front").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(listOf(moon, sun, sky), document.layers)
            assertEquals(sun.id, document.selectedLayerId)
        }
        compose.onNodeWithContentDescription("More actions for Sky").performClick()
        compose.onNodeWithText("Bring to front").assertIsNotEnabled()
        compose.onNodeWithText("Send to back").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(sky, moon, sun), document.layers) }
    }

    @Test fun largeTypePreservesLayerSelectionAndTouchTargets() {
        render(fontScale = 1.8f)
        compose.onNodeWithText("Sun").assertIsSelected()
        compose.onNodeWithText("Sky").assertIsNotSelected().performClick()
        compose.onNodeWithText("Sky").assertIsSelected()
        listOf("Hide Sky", "Lock Sky", "More actions for Sky", "Duplicate layer").forEach { label ->
            compose.onNodeWithContentDescription(label).assertIsDisplayed()
                .assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        }
    }

    @Test fun repeatedCopiesReserveSpaceForTheSuffixAndKeepUnicodeIntact() {
        val full = "a".repeat(117) + "🌤" + "b"
        val second = studioCopyName(full, listOf(sun.copy(name = full)))
        assertEquals("a".repeat(117) + " 2", second)
        assertEquals("Copy of Sun 3", studioCopyName("Copy of Sun",
            listOf(sky.copy(name = "Copy of Sun"), sun.copy(name = "Copy of Sun 2"))))
    }
}
