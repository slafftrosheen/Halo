package com.halo.app.ui.screens.study

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.room.Room
import com.halo.app.data.AppDatabase
import com.halo.app.data.study.StudyPracticeItem
import com.halo.app.data.study.StudyRepository
import com.halo.app.study.StudyUseCases
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.sdk.runtime.study.StudyLanguagePreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h800dp")
class StudyPracticeDeckTest {
    @get:Rule val compose = createComposeRule()

    private val first = StudyPracticeItem("1", "demo", "Rīga station?", "Railway", null, null,
        accepted = true, intervalIndex = 0, dueAtEpochMs = 100L, reviewCount = 0,
        createdAtEpochMs = 1L, lastReviewedAtEpochMs = null)
    private val missed = first.copy(id = "2", question = "Which river?", reviewCount = 1, wrongStreak = 1)
    private val almost = first.copy(id = "3", question = "Which sea?", reviewCount = 4)
    private val draft = missed.copy(id = "4", accepted = false, question = "Which lake?")
    private val cards = listOf(first, missed, almost, draft)

    @Test fun filtersUseStoredReviewHistoryAndQuestionsNeverLeakAnswers() {
        val due = setOf(first.id, draft.id)
        assertEquals(listOf(first), cards.filter { CardShelf.DUE.includes(it, due) })
        assertEquals(listOf(draft), cards.filter { CardShelf.DRAFT.includes(it, due) })
        assertEquals(listOf(missed, almost), cards.filter { CardShelf.AGAIN.includes(it, due) })
        assertFalse(CardShelf.AGAIN.includes(almost.copy(knownStreak = 1), due))
        assertEquals(listOf(first), matchingQuestions(cards, " station riga "))
        assertTrue(matchingQuestions(cards, "Railway").isEmpty())
    }

    @Test fun draftsAreProtectedUnscheduledAndDuplicateSafe() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java)
            .allowMainThreadQueries().build()
        try {
            val repository = StudyRepository(database, database.studyDao())
            val lesson = repository.createSession(emptyList(), null, StudyLanguagePreferences(), "Places")
            val study = StudyUseCases(repository)
            val initial = requireNotNull(repository.getSession(lesson.id))
            val saved = study.writePracticeDraft(initial, " Capital? ", " Rīga ") {}
            assertTrue(saved.userEdited)
            assertFalse(saved.accepted)
            assertNull(saved.sourceObjectId)
            val now = requireNotNull(repository.getSession(lesson.id))
            assertEquals(saved.id, study.writePracticeDraft(now, "Capital?", "Rīga") {}.id)
            assertTrue(runCatching { study.writePracticeDraft(now.copy(goal = "Stale"), "Next?", "Next") {} }.isFailure)
            var checks = 0
            assertTrue(runCatching { study.writePracticeDraft(now, "Other?", "Answer") { check(++checks < 3) } }.isFailure)
            assertEquals(3, checks)
            assertEquals(listOf(saved), repository.getPracticeItems(lesson.id))
        } finally { database.close() }
    }

    @Test fun narrowingAndClearingAtLargeTypeNeverCreatesOrGradesACard() {
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    StudyPracticeDeck(cards, setOf(first.id), canWrite = true,
                        save = { _, _ -> error("Unexpected save") }) { Text(it.question) }
                }
            }
        }
        compose.onNodeWithText("Try again · 2").performScrollTo().performClick()
        compose.onNodeWithText(first.question).assertDoesNotExist()
        compose.onNodeWithText(missed.question).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Search questions").performScrollTo().performTextInput("station")
        compose.onNodeWithText("Show all cards").performScrollTo().performClick()
        compose.onNodeWithText(first.question).performScrollTo().assertIsDisplayed()
    }

    @Test fun longerDeckLoadsMoreWithoutChangingOrder() {
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    StudyPracticeDeck((1..8).map { first.copy(id = "c$it", question = "Question $it") },
                        emptySet(), canWrite = false, save = { _, _ -> error("Unexpected save") }) { Text(it.question) }
                }
            }
        }
        compose.onNodeWithText("Write a card").assertIsNotEnabled()
        compose.onNodeWithText("Question 7").assertDoesNotExist()
        compose.onNodeWithText("Show more · 2 left").performScrollTo().performClick()
        compose.onNodeWithText("Question 8").performScrollTo().assertIsDisplayed()
    }
}
