package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class TimerBetaTest {
    @get:Rule val compose = createComposeRule()

    @Test fun projectedFinishFollowsDeadlineAndClampsExpiredAndStaleSessions() {
        assertEquals(70_000L, timerEndMillis(10_000L, 3_000L, null, 60_000L))
        assertEquals(68_600L, timerEndMillis(10_000L, 3_000L, 61_600L, 60_000L))
        assertEquals(68_600L, timerEndMillis(11_750L, 4_750L, 61_600L, 60_000L))
        assertEquals(10_000L, timerEndMillis(10_000L, 3_000L, 2_500L, 60_000L))
        assertEquals(70_000L, timerEndMillis(10_000L, 3_000L, 100_000L, 60_000L))
    }

    @Test fun minuteButtonsRespectBothLimitsAndWaitForApply() {
        val saved = mutableListOf<Pair<Int, Int>>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.6f) {
                FocusDurations(1, 120, {}) { work, rest -> saved += work to rest }
            }
        }
        compose.onNodeWithContentDescription("Decrease Focus minutes").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Increase Break minutes").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Increase Focus minutes").performScrollTo().performClick()
        compose.onNodeWithContentDescription("Decrease Break minutes").performScrollTo().performClick()
        assertTrue(saved.isEmpty())
        compose.onNodeWithText("Apply").performScrollTo().performClick()
        assertEquals(listOf(2 to 119), saved)
    }

    @Test fun muteRestoresSelectedLevelAndKeepsTheTimerRunning() {
        var volume by mutableFloatStateOf(.35f)
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.6f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SleepTimerPanel(30, true, null, { fail() }, { fail() },
                        level = volume, setLevel = { volume = it }) {
                        fail("Changing volume must not toggle playback")
                    }
                }
            }
        }
        compose.onNodeWithText("Mute").performScrollTo().performClick()
        compose.onNodeWithText("0%").assertExists()
        compose.onNodeWithText("Muted · timer running").assertExists()
        compose.onNodeWithText("Stop sleep sounds").assertIsEnabled()
        compose.onNodeWithText("Unmute").performScrollTo().performClick()
        compose.onNodeWithText("35%").assertExists()
        assertEquals(.35f, volume, .001f)
    }

    @Test fun recentPairsStayBoundedDistinctAndValid() {
        val initial = focusPairs("5/0,not-a-pair,3/121,9/2,9/2,1/4/2")
        assertEquals(listOf(9 to 2, 15 to 3, 25 to 5, 50 to 10), initial)
        val custom = recentFocusPairs(initial, 120, 1)
        assertEquals(listOf(120 to 1, 9 to 2, 15 to 3, 25 to 5), custom)
        assertEquals(listOf(15 to 3, 120 to 1, 9 to 2, 25 to 5), recentFocusPairs(custom, 15, 3))
    }

    @Test fun silentStartAndTemporaryAudioInterruptionStayExplicit() {
        var volume by mutableFloatStateOf(0f)
        var running by mutableStateOf(false)
        var interrupted by mutableStateOf(false)
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SleepTimerPanel(30, running, null, { fail() }, { fail() },
                        level = volume, setLevel = { volume = it }, interrupted = interrupted) {
                        running = !running
                    }
                }
            }
        }
        compose.onNodeWithText("Start silent timer").performScrollTo().performClick()
        compose.onNodeWithText("Muted · timer running").assertExists()
        compose.onNodeWithText("Unmute").performScrollTo().performClick()
        compose.onNodeWithText("50%").assertExists()
        compose.runOnIdle { interrupted = true }
        compose.onNodeWithText("Audio paused · timer running").assertExists()
        compose.onNodeWithText("Stop sleep sounds").assertIsEnabled()
        compose.runOnIdle { interrupted = false }
        compose.onNodeWithText("Audio paused · timer running").assertDoesNotExist()
        compose.onNodeWithText("Stop sleep sounds").performScrollTo().performClick()
        compose.onNodeWithText("Play sleep sounds").assertIsEnabled()
    }

    @Test fun aPairEditsBothDurationsWithoutStartingOrApplyingAnything() {
        val saved = mutableListOf<Pair<Int, Int>>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.6f) {
                FocusDurations(25, 5, {}, focusPairs(null)) { work, rest -> saved += work to rest }
            }
        }
        compose.onNodeWithText("25 / 5").assertIsSelected()
        compose.onNodeWithText("50 / 10").performScrollTo().performClick().assertIsSelected()
        assertTrue(saved.isEmpty())
        compose.onNodeWithText("Apply").performScrollTo().performClick()
        assertEquals(listOf(50 to 10), saved)
    }

    @Test fun soundAndVolumeAreEditableWithoutTogglingPlayback() {
        var choice by mutableStateOf(SleepSound.SOFT)
        var volume by mutableFloatStateOf(1f)
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SleepTimerPanel(30, true, null, { fail() }, { fail() },
                        tone = choice, chooseTone = { choice = it }, level = volume, setLevel = { volume = it }) {
                        fail("The user did not request a playback change")
                    }
                }
            }
        }
        compose.onNodeWithText("Rain").performClick().assertIsSelected()
        compose.onNodeWithContentDescription("Sleep sound volume")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(.5f) }
        compose.onNodeWithText("50%").assertExists()
        compose.onNodeWithText("Stop sleep sounds").assertIsEnabled()
        compose.onNodeWithText("Custom duration").assertDoesNotExist()
        assertEquals(SleepSound.RAIN, choice)
        assertEquals(.5f, volume, .001f)
    }

    @Test fun changingLevelDoesNotBypassTheFinalFade() {
        assertEquals(1f, sleepGain(90_000L, 2f), .001f)
        assertEquals(0f, sleepGain(90_000L, -1f), .001f)
        assertEquals(.25f, sleepGain(5_000L, .5f), .001f)
        assertEquals(0f, sleepGain(0L, 1f), .001f)
    }
}
