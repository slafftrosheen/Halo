package com.halo.app.ui.cards

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.halo.app.ui.glass.components.HaloMarkdownText
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class ChatPlotTest {
    @get:Rule val compose = createComposeRule()

    @Test fun committedOnlyAndEditsNeverFollowAnotherMessage() {
        val committed = mutableStateOf(false)
        val owner = mutableStateOf("one")
        val reply = "```halo-plot\n$SAMPLE_PLOT\n```"
        compose.setContent { HostlessHaloTheme {
            CompositionLocalProvider(LocalChatTableOwner provides owner.value) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HaloMarkdownText(reply, interactivePlots = committed.value)
                }
            }
        } }
        compose.onNodeWithText("Interactive plot").assertDoesNotExist()
        compose.runOnIdle { committed.value = true }
        compose.onNodeWithContentDescription("a").assertExists()
        compose.onNodeWithContentDescription("Edit plot code").performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("bad")
        compose.onNodeWithText("Compile").performClick()
        compose.onNodeWithText("Check the expression", substring = true).assertExists()
        compose.onNode(hasSetTextAction()).performTextReplacement("function plot(x){return x + 1;}")
        compose.onNodeWithText("Compile").performClick()
        compose.onNodeWithContentDescription("a").assertDoesNotExist()
        compose.onNodeWithText("Temporary edit", substring = true).assertExists()
        compose.runOnIdle { owner.value = "two" }
        compose.onNodeWithContentDescription("a").assertExists()
        compose.onNodeWithText("Temporary edit", substring = true).assertDoesNotExist()
    }

    @Test fun switchingSignedTableViews() {
        compose.setContent { HostlessHaloTheme {
            Column { TablePlot(listOf("low" to -Double.MAX_VALUE, "zero" to 0.0, "high" to Double.MAX_VALUE)) }
        } }
        compose.onNodeWithText("Bars").assertIsSelected()
        compose.onNodeWithText("Line").performClick().assertIsSelected()
        compose.onNodeWithText("zero", substring = true).assertExists()
    }
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class VisualChatPlotTest {
    @Test fun deckAndMapOnPhone() = captureRoboImage {
        HostlessHaloTheme {
            androidx.compose.material3.Surface {
                Column(Modifier.width(328.dp).padding(10.dp)) {
                    ChatDeck(listOf(ChatSlide("Baltic weekend", listOf("- Morning market", "- Walk the old town")),
                        ChatSlide("Day two", listOf("Return by train"))))
                    ChatMap(listOf(ChatPin(56.95f, 24.11f, "Riga"), ChatPin(59.44f, 24.75f, "Tallinn")))
                }
            }
        }
    }

    @Test fun multipleMetricsOnPhone() = captureRoboImage {
        HostlessHaloTheme {
            Column(Modifier.width(328.dp).padding(12.dp)) {
                SeriesPlot(requireNotNull(consoleChart("Week,Sales,Costs\nMon,12,4\nTue,8,2\nWed,18,8\nThu,24,10\nFri,21,11")))
            }
        }
    }

    @Test fun narrowPlot() = captureRoboImage {
        HostlessHaloTheme {
            Column(Modifier.width(328.dp)) { ChatPlot(SAMPLE_PLOT) }
        }
    }
}
