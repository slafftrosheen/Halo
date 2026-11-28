package com.halo.app.ui.screens.kids

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp")
class KidsStemModelFlowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun shadowsPredictionToSavedObservation() = runMission(KidsStemActivity.SHADOW_COMPARE,
        "Align the shadows", "Same start. Shadow A: 2 units. Shadow B: 3 units.")

    @Test fun fossilPredictionToSavedObservation() = runMission(KidsStemActivity.FOSSIL_LAYERS,
        "Uncover the lower layer", "2 shell marks above, 3 below")

    @Test fun leafPredictionToSavedObservation() = runMission(KidsStemActivity.LEAF_SORT,
        "Sort by edge", "2 smooth leaves, 3 toothed leaves")

    @Test fun shapesPredictionToSavedObservation() = runMission(KidsStemActivity.SORT_COLLECTIONS,
        "Combine the shapes", "5 shapes together")

    @Test fun pairsPredictionToSavedObservation() = runMission(KidsStemActivity.BIRD_FEET,
        "Add a pair", "2 pairs, 4 marks", repeatAction = 2)

    private fun runMission(activity: KidsStemActivity, action: String, result: String, repeatAction: Int = 1) {
        val mission = KidsStemMission(activity, 2, 3, ai = false)
        val page = mutableStateOf(KidsAdventurePage(LocalDate.now(), activity.topic, emptySet(), stem = mission))
        compose.setContent {
            CompositionLocalProvider(LocalInspectionMode provides true) {
                MaterialTheme {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        KidsStemMissionPanel(page.value, busy = false) { stop, answer, observation ->
                            if (stop == KidsAdventureStop.LEARN) assertEquals(mission.answer, answer)
                            page.value = page.value.copy(done = page.value.done + stop, observation = observation)
                        }
                    }
                }
            }
        }
        fun tap(text: String) = compose.onNodeWithText(text).performScrollTo().performClick()
        tap((mission.answer - 1).toString())
        compose.onNodeWithText("Try it").assertDoesNotExist()
        tap(mission.answer.toString())
        tap("Try it")
        compose.onNodeWithText("I tried it").performScrollTo().assertIsNotEnabled()
        repeat(repeatAction) { tap(action) }
        compose.onNodeWithText(result).performScrollTo().assertIsDisplayed()
        tap("I tried it")
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("I counted the marks again.")
        tap("Save my observation")
        compose.runOnIdle {
            assertEquals("I counted the marks again.", page.value.observation)
            assertEquals(true, page.value.complete)
        }
    }
}
