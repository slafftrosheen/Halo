package com.halo.app.ui.screens.kids

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.json.JSONArray
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
class KidsStemMissionTest {
    private val generated = KidsStemMission(KidsStemActivity.BUILD_ARRAY, 3, 4, ai = true,
        title = "Dots in rows", lesson = "Equal rows help us count groups by counting the same number several times.")

    @Test fun onlyKnownAgeAppropriateActivitiesAreDecoded() {
        val plan = generated.copy(second = 5).encode()
        assertNull(KidsStemMission.decode(plan, KidsAgeBand.EARLY))
        assertEquals(15, KidsStemMission.decode(plan, KidsAgeBand.PRIMARY, generated = true)?.answer)
        assertNull(KidsStemMission.decode(generated.copy(lesson = "").encode(), KidsAgeBand.PRIMARY, generated = true))
        assertNull(KidsStemMission.decode(plan.put("activity", "custom experiment"), KidsAgeBand.OLDER))
    }

    @Test fun recentAndFavoriteTopicsRankOnlyWithinGrownUpChoices() {
        val shelf = KidsCardShelfState(topics = setOf(KidsCardTopic.ANIMALS, KidsCardTopic.NATURE),
            favorites = setOf("sunflower", "apples"), adventures = listOf(
                KidsAdventurePage(LocalDate.now().minusDays(1), KidsCardTopic.NATURE, setOf(KidsAdventureStop.LEARN))))
        assertEquals(listOf(KidsCardTopic.NATURE, KidsCardTopic.ANIMALS), shelf.stemInterests())
    }

    @Test fun aNewDayDoesNotInventAnOfflineLesson() {
        val yesterday = LocalDate.now().minusDays(1)
        val lesson = KidsAdventurePage(yesterday, generated.activity.topic, emptySet(), stem = generated)
        val shelf = KidsCardShelfState(adventures = listOf(lesson))
        assertNull(shelf.adventureFor(yesterday.plusDays(1)))
        assertEquals(lesson, shelf.adventureFor(yesterday))
    }

    @Test fun savedMissionRequiresCorrectAnswerAndKeepsObservationAcrossReopen() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val shelf = KidsCardShelf(context)
        val today = LocalDate.now()
        val mission = generated
        shelf.load()
        shelf.startStemMission(today, KidsAgeBand.PRIMARY, mission) {}
        assertTrue(runCatching { shelf.finishAdventureStop(today, mission.activity.topic, KidsAdventureStop.MAKE) {} }.isFailure)
        assertTrue(runCatching { shelf.finishAdventureStop(today, mission.activity.topic, KidsAdventureStop.LEARN, stemAnswer = 7) {} }.isFailure)
        shelf.finishAdventureStop(today, mission.activity.topic, KidsAdventureStop.LEARN, stemAnswer = 12) {}
        shelf.finishAdventureStop(today, mission.activity.topic, KidsAdventureStop.MAKE) {}
        shelf.finishAdventureStop(today, mission.activity.topic, KidsAdventureStop.FIND, observation = "Rotating left the dot count the same.") {}
        val reopened = KidsCardShelf(context).also { it.load() }.state.value?.adventureFor(today)
        assertEquals(mission, reopened?.stem)
        assertEquals("Rotating left the dot count the same.", reopened?.observation)
        assertTrue(reopened?.complete == true)
    }

    @Test fun newDailyLessonKeepsLegacyPagesAndRejectsDuplicateGeneration() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val today = LocalDate.now()
        val old = JSONObject().put("day", today.toString()).put("topic", "COUNTING")
            .put("done", JSONArray(KidsAgeBand.PRIMARY.stops.map { it.name }))
            .put("stem", generated.copy(title = "", lesson = "").encode())
        val yesterday = JSONObject().put("day", today.minusDays(1).toString()).put("topic", "COUNTING")
            .put("done", JSONArray()).put("stem", generated.encode())
        context.getSharedPreferences("halo_kids_cards_v1", Context.MODE_PRIVATE).edit()
            .putString("adventures", JSONArray().put(old).put(yesterday).toString()).commit()
        val shelf = KidsCardShelf(context)
        shelf.load()
        assertNull(shelf.state.value?.adventureFor(today))
        val mission = generated
        shelf.startStemMission(today, KidsAgeBand.PRIMARY, mission) {}
        assertTrue(runCatching { shelf.startStemMission(today, KidsAgeBand.PRIMARY, mission) {} }.isFailure)
        shelf.finishAdventureStop(today, KidsCardTopic.COUNTING, KidsAdventureStop.LEARN, stemAnswer = 12) {}
        shelf.finishAdventureStop(today.minusDays(1), KidsCardTopic.COUNTING, KidsAdventureStop.LEARN, stemAnswer = 12) {}
        val reopened = requireNotNull(KidsCardShelf(context).also { it.load() }.state.value)
        assertEquals(2, reopened.adventures.count { it.day == today })
        assertTrue(reopened.adventures.single { it.day == today && it.stem?.hasGeneratedLesson == false }.complete)
        assertEquals(setOf(KidsAdventureStop.LEARN), reopened.adventureFor(today)?.done)
        assertEquals(setOf(KidsAdventureStop.LEARN), reopened.adventureFor(today.minusDays(1))?.done)
    }
}
