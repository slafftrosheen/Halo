package com.halo.app.ui.instruments

import android.app.Application
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Surface
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.core.app.ApplicationProvider
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class InstrumentFinderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun narrowStripPagesWithoutDispatchAndFollowsTheRequestedAction() {
        val taps = mutableListOf<String>()
        val focus = androidx.compose.runtime.mutableStateOf<String?>(null)
        val names = listOf("Scan", "Crop", "Rotate", "Export", "Save")
        compose.setContent {
            HostlessHaloTheme {
                QuickInstrumentStrip(names, focus.value, true, false, androidx.compose.ui.Modifier.width(220.dp)) { id, _ ->
                    androidx.compose.material3.TextButton({ taps += id }) { androidx.compose.material3.Text(id) }
                }
            }
        }
        compose.onNodeWithText("Scan").assertIsDisplayed()
        compose.onNodeWithContentDescription("Next tools, page 1 of 3").performClick()
        compose.onNodeWithText("Rotate").assertIsDisplayed()
        compose.runOnIdle { focus.value = "Save" }
        compose.onNodeWithText("Save").assertIsDisplayed()
        assertTrue(taps.isEmpty())
        compose.onNodeWithText("Save").performClick()
        assertEquals(listOf("Save"), taps)
        compose.onNodeWithContentDescription("Next tools, page 3 of 3").performClick()
        compose.onNodeWithText("Scan").assertIsDisplayed()
        assertEquals(1, quickSlots(210, 2f, true, 6))
        assertEquals(3, quickSlots(215, 1f, false, 5))
    }

    @Test fun onlyBoundControlsAppearAndReadyActionsComeFirst() {
        val specs = HaloInstrumentCatalogue.entries(ApplicationProvider.getApplicationContext<Application>().resources, "focus")
        val actions = mapOf(
            "focus.timer" to HaloInstrumentAction({ fail() }, working = true),
            "focus.blocks" to HaloInstrumentAction({ fail() }, enabled = false),
            "focus.done" to HaloInstrumentAction({ fail() }),
        )
        val matches = matchingInstrumentActions(specs, actions, "")
        assertEquals(actions.keys, matches.map { it.id }.toSet())
        assertEquals("focus.done", matches.first().id)
        assertEquals("focus.blocks", matchingInstrumentActions(specs, actions, "Study blocks").single().id)
        assertTrue(matchingInstrumentActions(specs, actions, "quiet").isEmpty())
        assertEquals(listOf("focus.done"), matchingInstrumentActions(specs, actions, "", readyOnly = true).map { it.id })
        assertTrue(matchingInstrumentActions(specs, actions, "Study blocks", readyOnly = true).isEmpty())
        val selected = matches.first()
        assertTrue(matchingInstrumentActions(specs, actions, "", menu = selected.menu).all { it.menu == selected.menu })
    }

    @Test fun searchAndRevealDoNotStartTheTimer() {
        var invocations = 0
        compose.setContent {
            HostlessHaloTheme {
                Surface {
                    HaloInstrumentBar("focus", mapOf("focus.timer" to HaloInstrumentAction({ invocations++ })))
                }
            }
        }
        compose.onNodeWithContentDescription("Find an action").performClick()
        compose.onNodeWithText("Replay tour").assertDoesNotExist()
        compose.onNodeWithText("Help & tips").performClick()
        compose.onNodeWithText("Replay tour").assertExists()
        compose.onNodeWithText("Help & tips").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("nomatchzz")
        compose.onNodeWithText("Clear search").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Timer")
        compose.onNodeWithText("Show in toolbar").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(0, invocations)
        compose.onNodeWithText("Timer").performClick()
        assertEquals(1, invocations)
    }

    @Test fun resettingFiltersKeepsSearchAndDoesNotExecuteTheMatch() {
        compose.setContent {
            HostlessHaloTheme {
                Surface {
                    HaloInstrumentBar("focus", mapOf(
                        "focus.timer" to HaloInstrumentAction({ fail() }),
                        "focus.blocks" to HaloInstrumentAction({ fail() }, enabled = false),
                    ))
                }
            }
        }
        compose.onNodeWithContentDescription("Find an action").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Study blocks")
        compose.onNodeWithText("Ready now").performScrollTo().performClick()
        compose.onNodeWithText("Show in toolbar").assertDoesNotExist()
        compose.onNodeWithText("Reset filters").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).assertTextContains("Study blocks")
        compose.onNodeWithText("Show in toolbar").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Close").performClick()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
    }
}
