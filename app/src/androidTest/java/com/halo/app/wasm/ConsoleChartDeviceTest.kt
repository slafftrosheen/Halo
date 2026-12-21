package com.halo.app.wasm

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.halo.app.R
import com.halo.app.ui.cards.SeriesPlot
import com.halo.app.ui.cards.consoleChart
import com.halo.runtime.cognition.conversation.ConversationTurn
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Synthetic turn, no transcript writes. Exercise the real review owner, guest and chart. */
@RunWith(AndroidJUnit4::class)
class ConsoleChartDeviceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun reviewedCodeProducesAnInteractiveChartAndAnEditRequiresFreshConsent() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val turn = ConversationTurn("demo", "plot sample", "```python\nprint('Day,Sales,Costs')\n" +
            "for i in range(1,4): print(f'{i},{i*2},{i*3}')\n```", 1, "demo-chat",
            mapOf("commitId" to "demo-commit", "providerId" to "synthetic"))
        val owner = ScriptReviewOwner(app, { _, _ -> turn }, { true }, { { true } })
        val script = requireNotNull(TurnScript.from(turn))
        val review = owner.open(script, script.version)
        try {
            runBlocking { owner.confirm(review, "") }
            val finished = requireNotNull(owner.status(script))
            assertEquals(CommandOutcome.FINISHED, finished.outcome)
            val table = requireNotNull(consoleChart(finished.output))
            compose.setContent { MaterialTheme { Column { SeriesPlot(table) } } }
            compose.onNodeWithText("Sales").assertIsSelected()
            compose.onNodeWithText("2   →   4").assertExists()
            compose.onNodeWithText("Costs").performClick().assertIsSelected()
            compose.onNodeWithText("2   →   6").assertExists()
            compose.onNodeWithText(app.getString(R.string.plot_line)).performClick().assertIsSelected()
            owner.revise(finished)
            val next = requireNotNull(owner.status(script))
            assertNotEquals(finished.editVersion, next.editVersion)
            assertFalse(next.started)
            assertEquals("", next.output)
            assertTrue(runCatching { runBlocking { owner.confirm(review, "") } }.isFailure)
        } finally { owner.dismiss(review.id) }
    }
}
