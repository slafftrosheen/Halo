package com.halo.app.ui.screens.settings

import android.app.Application
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.providers.litert.models.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class ModelFileControlsTest {
    @Test fun sizeAndTransferChoicesDoNotStartDownloads() {
        var chosen = ModelSizeLimit.ANY
        var filter = LocalInventoryFilter.ALL
        compose.setContent {
            HostlessHaloTheme {
                androidx.compose.foundation.layout.Column {
                    ModelSizePicker(ModelSizeLimit.ANY) { chosen = it }
                    TransferShortcuts(3 to 2, LocalInventoryFilter.ALL) { filter = it }
                }
            }
        }
        compose.onNodeWithText("Any size").performClick()
        compose.onNodeWithText("Up to 2 GB").performClick()
        compose.onNodeWithText("Needs attention (2)").performClick()
        assertEquals(ModelSizeLimit.TWO, chosen)
        assertEquals(LocalInventoryFilter.ATTENTION, filter)
    }
    @get:Rule val compose = createComposeRule()
    private val request = ModelRemoval("demo", "Demo model", null, DownloadState.Paused(10, 200), true)

    @Test fun capabilityChoicesIncludeAudioAndImagesAndKeepLabToolsSeparate() {
        var choice = LocalModelUse.ALL
        compose.setContent {
            HostlessHaloTheme { ModelCapabilityFilter(LocalModelUse.ALL) { choice = it } }
        }
        compose.onNodeWithText("All models").performClick()
        compose.onNodeWithText("Tool candidates").assertDoesNotExist()
        compose.onNodeWithText("Image understanding").assertIsDisplayed()
        compose.onNodeWithText("Audio understanding").performClick()
        compose.runOnIdle { assertEquals(LocalModelUse.AUDIO, choice) }
    }

    @Test fun browsingResultsAndClearingFiltersAreIndependentAtLargeTextSizes() {
        val actions = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                ModelResultsActions(2, filtered = true, showResults = { actions += "show" },
                    clearFilters = { actions += "clear" })
            }
        }
        compose.onNodeWithText("Show results (2)").assertIsDisplayed().performClick()
        compose.onNodeWithText("Clear filters").assertIsDisplayed().performClick()
        assertEquals(listOf("show", "clear"), actions)
    }

    @Test fun emptyResultsKeepRecoveryWithoutOfferingAJump() {
        compose.setContent {
            HostlessHaloTheme { ModelResultsActions(0, true, { fail("Unexpected jump") }, {}) }
        }
        compose.onNodeWithText("Show results", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Clear filters").assertIsDisplayed()
    }

    @Test fun filtersRemainAccessibleAtLargeTextSizes() {
        val taps = mutableListOf<DownloadScope>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) { DownloadScopeControls(DownloadScope.ALL) { taps += it } }
        }
        compose.onNodeWithText("My models").assertIsDisplayed().performClick()
        compose.onNodeWithText("No sign-in").assertIsDisplayed().performClick()
        assertEquals(listOf(DownloadScope.MINE, DownloadScope.PUBLIC), taps)
    }

    @Test fun cancellingDoesNotDiscardPartialFile() {
        var closed = false
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                ModelRemovalDialog(request, false, false, { closed = true }, { fail("Unexpected removal") })
            }
        }
        compose.onNodeWithText("Demo model").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(closed) }
    }

    @Test fun busyFilesCannotBeRemoved() {
        compose.setContent {
            HostlessHaloTheme { ModelRemovalDialog(request, false, true, {}, { fail("Unexpected removal") }) }
        }
        compose.onNodeWithText("Discard partial").assertIsNotEnabled()
    }
}
