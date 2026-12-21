package com.halo.app.ui.cards

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ui.glass.components.HaloMarkdownText
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en")
class ChatTableDisclosureTest {
    @get:Rule val compose = createComposeRule()

    private fun table(rows: Int) = "|Item|Value|\n|---|---|\n" + (1..rows).joinToString("\n") { "|item-$it|0,50|" }

    @Test fun markdownThresholdRestorationAndMessageIsolation() {
        val owner = mutableStateOf("first")
        val rows = mutableStateOf(5)
        val restore = StateRestorationTester(compose)
        restore.setContent { HostlessHaloTheme {
            CompositionLocalProvider(LocalChatTableOwner provides owner.value) { HaloMarkdownText(table(rows.value)) }
        } }
        compose.onNodeWithText("Rows: 5").assertExists()
        compose.onNodeWithText("|item-5|0,50|").assertExists()
        compose.runOnIdle { rows.value = 6 }
        compose.onNodeWithText("|item-1|0,50|").assertDoesNotExist()
        compose.onNodeWithText("Show table").assert(hasStateDescription("Collapsed")).assertHeightIsAtLeast(48.dp).performClick()
        restore.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Hide table").assert(hasStateDescription("Expanded"))
        compose.onNodeWithText("|item-6|0,50|").assertExists()
        compose.runOnIdle { owner.value = "second" }
        compose.onNodeWithText("|item-1|0,50|").assertDoesNotExist()
    }

    @Test fun structuredComparisonIsCollapsibleOnlyInChat() {
        val node = com.halo.runtime.cognition.interaction.PresentationNode.Comparison("node", listOf("Name"),
            (1..6).map { listOf("Name $it") })
        val presentation = com.halo.runtime.cognition.interaction.StructuredPresentation(root = node)
        val chat = mutableStateOf(false)
        compose.setContent { HostlessHaloTheme {
            CompositionLocalProvider(LocalChatTableOwner provides if (chat.value) "turn" else null) {
                com.halo.app.interaction.StructuredPresentationRenderer(presentation)
            }
        } }
        compose.onNodeWithText("Name 6").assertExists()
        compose.onNodeWithText("Show table").assertDoesNotExist()
        compose.runOnIdle { chat.value = true }
        compose.onNodeWithText("Rows: 6").assertExists()
        compose.onNodeWithText("Name 6").assertDoesNotExist()
        compose.onNodeWithText("Show table").performClick()
        compose.onNodeWithText("Name 6").assertExists()
    }

    @Test fun chartDisclosesBoundedSourceWithoutInvokingCardActions() {
        val cards = homeHaloCards("turn", "Rain?", table(30), null, HaloCardSource("Reply"))
        compose.setContent { HostlessHaloTheme {
            CompositionLocalProvider(LocalChatTableOwner provides "turn") {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    HaloCardDeck(cards, onRead = { _, _ -> error("Disclosure invoked Read") })
                }
            }
        } }
        compose.onNodeWithText("Rows: 30 · Preview: first 22").assertExists()
        compose.onNodeWithText("item-1 · 0,50").assertDoesNotExist()
        compose.onNodeWithText("Show chart data").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("item-22 · 0,50").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("item-23 · 0,50").assertDoesNotExist()
        compose.onNodeWithText("Hide chart data").performScrollTo().performClick()
        compose.onNodeWithText("item-1 · 0,50").assertDoesNotExist()
    }
}
