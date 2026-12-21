package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ui.saveToolPreview
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class ToolboxFlowsTest {
    @Test fun sleepProfilesAreDifferentAndFadeAtBothEdges() {
        val sounds = SleepSound.entries.map { tone -> makeSleepSamples(tone, kotlin.random.Random(42)) }
        for (samples in sounds) {
            assertEquals(0, samples.first().toInt())
            assertEquals(0, samples.last().toInt())
            assertTrue(samples.any { it.toInt() != 0 })
        }
        assertEquals(3, sounds.map { it.contentHashCode() }.distinct().size)
        assertEquals(1f, sleepGain(20_000L), .001f)
        assertEquals(.5f, sleepGain(5_000L), .001f)
        assertEquals(0f, sleepGain(-1L), .001f)
    }

    @Test fun pickingASleepSoundRequiresAnExplicitStart() {
        var choice by mutableStateOf(SleepSound.SOFT)
        var started = false
        show {
            SleepTimerPanel(30, false, null, {}, {}, tone = choice, chooseTone = { choice = it }) {
                started = true
            }
        }
        compose.onNodeWithText("Waves").performClick().assertIsSelected()
        assertEquals(SleepSound.WAVES, choice)
        assertFalse(started)
    }
    @get:Rule val compose = createComposeRule()

    private fun show(fontScale: Float = 1f, body: @Composable ColumnScope.() -> Unit) {
        compose.setContent {
            HostlessHaloTheme(fontScale = fontScale) {
                Surface {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp), content = body)
                }
            }
        }
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun invalidQuotesRemainEditableAndValidDraftOnlyRequestsReview() {
        var address by mutableStateOf("http://shop.example")
        var amount by mutableStateOf("18,40")
        var currency by mutableStateOf("JPY")
        val reviews = mutableListOf<MerchantQuote>()
        show {
            MerchantFields(address, amount, currency, true, { url, total, code ->
                address = url
                amount = total
                currency = code
            }) { reviews += it }
        }
        val fields = compose.onAllNodes(hasSetTextAction())
        val review = compose.onNodeWithText("Review checkout")
        review.assertIsNotEnabled()
        fields[0].performTextReplacement("https://shop.example/catalog")
        review.assertIsNotEnabled()
        compose.onNodeWithText("EUR", ignoreCase = false).performClick()
        review.assertIsEnabled()
        compose.saveToolPreview("checkout")
        fields[0].performTextReplacement("https://shop.example/" + "a".repeat(1000))
        review.assertIsNotEnabled()
        fields[0].performTextReplacement("https://shop.example/catalog")
        fields[2].performTextReplacement("BADX")
        review.assertIsNotEnabled()
        fields[2].performTextReplacement("usd")
        assertTrue(reviews.isEmpty())
        review.performScrollTo().performClick()
        assertEquals("shop.example", reviews.single().destination.host)
        assertEquals("18.40", reviews.single().amount.toPlainString())
        assertEquals("USD", reviews.single().currency.currencyCode)
    }

    @Test fun noEditingDuringVerification() {
        show { MerchantFields("https://shop.example", "1.00", "EUR", false,
            { _, _, _ -> fail() }, { fail() }) }
        compose.onNodeWithText("Review checkout").assertIsNotEnabled()
        compose.onNodeWithText("GBP").assertIsNotEnabled()
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun changingTimeDoesNotPlayOrRescheduleAnActiveSound() {
        var minutes by mutableIntStateOf(15)
        var active by mutableStateOf(false)
        var starts = 0
        show {
            SleepTimerPanel(minutes, active, null, { minutes = it }, { fail() }) {
                active = !active
                if (active) starts++
            }
        }
        compose.onNodeWithText("30 min").performClick()
        compose.onNodeWithText("30:00").assertIsDisplayed()
        compose.saveToolPreview("wind-down")
        assertEquals(0, starts)
        compose.onNodeWithText("Play sleep sounds").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Custom duration").assertDoesNotExist()
        compose.onNodeWithText("5 min").assertDoesNotExist()
        compose.onNodeWithText("Stop sleep sounds").performClick()
        compose.onNodeWithText("30 min").assertIsSelected()
        assertEquals(1, starts)
    }

    @Test fun soundFailureLeavesTheErrorAndRecoveryActionVisible() {
        var retries = 0
        show {
            SleepTimerPanel(15, false, null, {}, {}, audioError = true) { retries++ }
        }
        compose.onNodeWithText("Couldn’t play the sound. Try again.").assertIsDisplayed()
        compose.onNodeWithText("Play sleep sounds").assertIsEnabled().performClick()
        assertEquals(1, retries)
    }

    @Test fun customTimeIsBoundedAndOnlyAppliedOnRequest() {
        val applied = mutableListOf<Int>()
        compose.setContent { HostlessHaloTheme(fontScale = 1.6f) {
            SleepDurationEditor(15, {}, { applied += it })
        } }
        for (invalid in listOf("0", "121", "3.5", "")) {
            compose.onNode(hasSetTextAction()).performTextReplacement(invalid)
            compose.onNodeWithText("Apply").assertIsNotEnabled()
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("90")
        assertTrue(applied.isEmpty())
        compose.onNodeWithText("Apply").performScrollTo().performClick()
        assertEquals(listOf(90), applied)
    }
}
