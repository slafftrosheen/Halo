package com.halo.app.ui.cards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.R
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class ChatScenarioTest {
    @get:Rule val compose = createComposeRule()

    @Test fun switchingMetricsShowsTheMatchingValue() {
        compose.setContent { HostlessHaloTheme {
            Column { SeriesPlot(requireNotNull(consoleChart("Day,Sales,Costs\nA,2,1\nB,3,4"))) }
        } }
        compose.onNodeWithText("Sales").assertIsSelected()
        compose.onNodeWithText("A   →   2").assertExists()
        compose.onNodeWithText("Costs").performClick().assertIsSelected()
        compose.onNodeWithText("A   →   1").assertExists()
    }

    @Test fun changingParametersRecalculatesTheSelectedPoint() {
        compose.setContent { HostlessHaloTheme {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ChatPlot(stringResource(R.string.plot_example))
            }
        } }
        compose.onNodeWithText("Total = 1200", substring = true).assertExists()
        compose.onNodeWithContentDescription("Monthly deposit").performScrollTo().performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(0.5f) }
        compose.onNodeWithText("Total = 3000", substring = true).assertExists()
        compose.onNodeWithContentDescription("Starting balance").performScrollTo().performSemanticsAction(
            androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(0.25f) }
        compose.onNodeWithText("Total = 3250", substring = true).assertExists()
    }
}
