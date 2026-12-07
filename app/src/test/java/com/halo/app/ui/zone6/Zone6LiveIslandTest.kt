package com.halo.app.ui.zone6

import android.app.Application
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.di.initializeUnitTestWorkManager
import com.halo.app.ui.presence.HaloOrbInteraction
import com.halo.app.ui.presence.HaloOrbPrimary
import com.halo.app.ui.presence.HaloSignalPresentation
import com.halo.app.ui.presence.HaloSignalState
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w320dp-h720dp")
class Zone6LiveIslandTest {
    @get:Rule val compose = createComposeRule()

    @Test fun liveStatusWrapsAndKeepsStopReachableAt200Percent() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        initializeUnitTestWorkManager(context)
        ManualDependencyGraph.init(context)
        val title = "Turning your voice into text…"
        val detail = "Preparing the local transcription for review"
        var stopped = false
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                Zone6LiveIsland(
                    HaloSignalPresentation(HaloSignalState.THINKING, label = title, detail = detail),
                    HaloOrbInteraction(HaloOrbPrimary.STOP, canStop = true),
                    reducedMotion = true,
                    onPrimary = {},
                    onStop = { stopped = true },
                )
            }
        }

        listOf(title, detail).forEach { label ->
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(label).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertTrue("$label must wrap at 200%", layout.lineCount > 1)
            assertFalse("$label must be readable in full", layout.hasVisualOverflow)
        }
        compose.onNodeWithText("Stop").assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        compose.runOnIdle { assertTrue(stopped) }
    }
}
