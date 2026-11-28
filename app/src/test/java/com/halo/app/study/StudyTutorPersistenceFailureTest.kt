package com.halo.app.study

import android.app.Application
import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.halo.app.data.AppDatabase
import com.halo.app.data.study.StudyRepository
import com.halo.app.data.study.StudyVerdict
import com.halo.app.ui.screens.study.StudyLessonStore
import com.halo.app.ui.screens.study.StudyViewModel
import com.halo.sdk.runtime.Storage
import com.halo.sdk.runtime.study.StudyLanguagePreferences
import com.halo.sdk.runtime.study.TutorStage
import com.halo.app.ui.screens.study.LearningStage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
import java.util.concurrent.ConcurrentHashMap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, application = Application::class)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
@OptIn(ExperimentalCoroutinesApi::class)
class StudyTutorPersistenceFailureTest {
    private class ReplyDroppingStorage : Storage {
        private val values = ConcurrentHashMap<String, Any>()
        @Volatile var dropReplies = false
        override fun getString(key: String, defaultValue: String?) = values[key] as? String ?: defaultValue
        override fun putString(key: String, value: String?) {
            if (dropReplies && key.startsWith("study_lesson_v1_")) return
            if (value == null) values.remove(key) else values[key] = value
        }
        override fun getInt(key: String, defaultValue: Int) = values[key] as? Int ?: defaultValue
        override fun putInt(key: String, value: Int) { values[key] = value }
        override fun getBoolean(key: String, defaultValue: Boolean) = values[key] as? Boolean ?: defaultValue
        override fun putBoolean(key: String, value: Boolean) { values[key] = value }
        override fun remove(key: String) { values.remove(key) }
        override fun clear() { values.clear() }
    }

    private fun tutor(onRequest: () -> Unit) = object : StudyTutorGateway {
        override val available = true
        override suspend fun respond(request: TutorTurnRequest): TutorTurnResponse {
            onRequest()
            return TutorTurnResponse.Ready(
                text = "A short unverified explanation", generationId = request.requestId,
                citations = emptyList(), verdict = StudyVerdict.UNVERIFIED,
                nextStep = "Try an example", uncertainty = "Not independently verified", modelId = "fixture"
            )
        }
    }

    @Test fun droppedResponseWriteKeepsDraftAndRejectsUnsavedLearningProgress() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val owner = ViewModelStore()
        val jobs = mutableListOf<Job>()
        try {
            val repository = StudyRepository(db, db.studyDao())
            val session = repository.createSession(emptyList(), null, StudyLanguagePreferences(), "Vocabulary")
            val storage = ReplyDroppingStorage()
            val lessons = StudyLessonStore(storage)
            var requests = 0
            val vm = StudyViewModel(session.id, StudyUseCases(repository), gateway = tutor { requests++ }, lessons = lessons)
            owner.put("lesson", vm)
            jobs += vm.viewModelScope.coroutineContext.job
            withTimeout(5000) { vm.uiState.first { !it.loading } }
            vm.setDraft("Explain this term")
            withTimeout(5000) { vm.uiState.first { it.draftKept && it.draft == "Explain this term" } }
            storage.dropReplies = true
            vm.askQuestion()
            withTimeout(5000) { vm.uiState.first { !it.isGenerating && it.notice.orEmpty().contains("not saved") } }
            assertEquals(1, requests)
            assertTrue(vm.uiState.value.turns.isEmpty())
            assertEquals("Explain this term", vm.uiState.value.draft)
            assertTrue(vm.uiState.value.draftKept)
            assertEquals("Explain this term", lessons.loadRecovery(session.id).draft)
            assertTrue(lessons.load(session.id).isEmpty())
        } finally {
            owner.clear()
            try { withTimeout(5000) { jobs.joinAll() } }
            finally { db.close(); Dispatchers.resetMain() }
        }
    }

    @Test fun confirmedResponseStillCommitsAndClearsOnlySubmittedDraft() = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val owner = ViewModelStore()
        val jobs = mutableListOf<Job>()
        try {
            val repository = StudyRepository(db, db.studyDao())
            val session = repository.createSession(emptyList(), null, StudyLanguagePreferences(), "Vocabulary")
            val lessons = StudyLessonStore(ReplyDroppingStorage())
            val vm = StudyViewModel(session.id, StudyUseCases(repository), gateway = tutor {}, lessons = lessons)
            owner.put("lesson", vm)
            jobs += vm.viewModelScope.coroutineContext.job
            withTimeout(5000) { vm.uiState.first { !it.loading } }
            vm.setDraft("Explain this term")
            withTimeout(5000) { vm.uiState.first { it.draftKept } }
            vm.askQuestion()
            withTimeout(5000) { vm.uiState.first { it.turns.size == 1 && !it.isGenerating } }
            assertEquals("", vm.uiState.value.draft)
            assertEquals("A short unverified explanation", lessons.load(session.id).single().text)
            assertEquals("Explain this term", lessons.load(session.id).single().question)
        } finally {
            owner.clear()
            try { withTimeout(5000) { jobs.joinAll() } }
            finally { db.close(); Dispatchers.resetMain() }
        }
    }

    @Test fun submittedAnswerUsesFeedbackEvenWhenLessonIsStillAtAsk(): Unit = runBlocking {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val owner = ViewModelStore()
        var job: Job? = null
        try {
            val repository = StudyRepository(db, db.studyDao())
            val session = repository.createSession(emptyList(), null, StudyLanguagePreferences(), "Plant growth")
            val received = kotlinx.coroutines.channels.Channel<TutorTurnRequest>(2)
            val gateway = object : StudyTutorGateway {
                override val available = true
                override suspend fun respond(request: TutorTurnRequest): TutorTurnResponse {
                    received.send(request)
                    val text = if (request.learnerAttempt == null) "What is one thing a plant needs?" else "That identifies what a plant needs."
                    return TutorTurnResponse.Ready(text, request.requestId, emptyList(),
                        StudyVerdict.UNVERIFIED, "Reflect on what you learned", null, "fixture")
                }
            }
            val vm = StudyViewModel(session.id, StudyUseCases(repository), gateway = gateway,
                lessons = StudyLessonStore(ReplyDroppingStorage()))
            owner.put("lesson", vm)
            job = vm.viewModelScope.coroutineContext.job
            withTimeout(5000) { vm.uiState.first { !it.loading } }
            vm.startPractice()
            val question = withTimeout(5000) { received.receive() }
            assertNotNull(question.exerciseId)
            withTimeout(5000) { vm.uiState.first { it.turns.isNotEmpty() && !it.isGenerating } }
            vm.setDraft("Plants need light.")
            vm.submitAttempt()
            val request = withTimeout(5000) { received.receive() }
            assertEquals(TutorStage.CHECK_ATTEMPT, request.stage)
            assertEquals("Plants need light.", request.learnerAttempt)
            assertEquals(question.exerciseId, request.exerciseId)
            assertTrue(request.recentLesson.any { it.contains("What is one thing a plant needs?") })
            withTimeout(5000) { vm.uiState.first { !it.isGenerating && it.feedback.isNotEmpty() } }
            assertEquals("Plants need light.", vm.uiState.value.attempts.single().response)
            assertEquals(LearningStage.PRACTICE, vm.uiState.value.journey.stage)
            vm.reflectOnLearning("Plant growth depends on light.")
            withTimeout(5000) { vm.uiState.first { it.journey.stage == LearningStage.REFLECT } }
        } finally {
            owner.clear()
            try { withTimeout(5000) { job?.join() } }
            finally { db.close(); Dispatchers.resetMain() }
        }
    }

    @Test fun missedAnswerCreatesTargetedFollowUpAndKeepsBothAttempts() =
        java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main -> runBlocking(main) {
        Dispatchers.setMain(main)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).allowMainThreadQueries().build()
        val owner = ViewModelStore()
        var job: Job? = null
        try {
            val repository = StudyRepository(db, db.studyDao())
            val session = repository.createSession(emptyList(), null, StudyLanguagePreferences(), "Equivalent fractions")
            val lessons = StudyLessonStore(ReplyDroppingStorage())
            val requests = kotlinx.coroutines.channels.Channel<TutorTurnRequest>(5)
            var followUps = 0
            val gateway = object : StudyTutorGateway {
                override val available = true
                override suspend fun respond(request: TutorTurnRequest): TutorTurnResponse {
                    requests.send(request)
                    val raw = when {
                        request.learnerAttempt == "2/3" -> "Multiply the top and bottom by the same number.\n[[PRACTICE_GAP]]"
                        request.learnerAttempt != null -> "Yes, you doubled both numbers."
                        request.exerciseId.orEmpty().contains(":follow-up:") -> {
                            if (++followUps == 1) return TutorTurnResponse.Failed("Provider unavailable")
                            "If 1/3 is expanded to sixths, what goes on top?"
                        }
                        else -> "What is one half in sixths?"
                    }
                    val (text, gap) = studyPracticeFeedback(raw, request)
                    return TutorTurnResponse.Ready(text, request.requestId, emptyList(),
                        StudyVerdict.UNVERIFIED, "Try an example", null, "fixture", practiceGap = gap)
                }
            }
            val vm = StudyViewModel(session.id, StudyUseCases(repository), gateway = gateway, lessons = lessons)
            owner.put("lesson", vm)
            job = vm.viewModelScope.coroutineContext.job
            suspend fun ready(predicate: (com.halo.app.ui.screens.study.StudyUiState) -> Boolean) =
                withTimeout(7000) { vm.uiState.first { !it.loading && !it.isGenerating && predicate(it) } }
            suspend fun request() = withTimeout(7000) { requests.receive() }
            ready { true }
            vm.startPractice()
            val original = request()
            ready { it.turns.any { turn -> turn.exerciseId == original.exerciseId } }
            vm.setDraft("2/3")
            vm.submitAttempt()
            assertEquals("2/3", request().learnerAttempt)
            ready { it.feedback.size == 1 }
            assertTrue(lessons.load(session.id).last().practiceGap)
            assertFalse(lessons.load(session.id).last().text.contains("PRACTICE_GAP"))
            vm.practiceMissedConcept()
            val failed = request()
            assertNotEquals(original.exerciseId, failed.exerciseId)
            assertTrue(failed.recentLesson.any { it.contains("Multiply the top and bottom") })
            ready { it.waitingForFollowUp && it.notice == "Provider unavailable" }
            vm.startPractice()
            assertEquals(failed.exerciseId, request().exerciseId)
            ready { !it.waitingForFollowUp && it.turns.lastOrNull()?.followUpQuestion == true }
            vm.setDraft("2")
            vm.submitAttempt()
            assertEquals(failed.exerciseId, request().exerciseId)
            ready { it.feedback.size == 2 }
            assertEquals(setOf("2/3", "2"), repository.recentAttempts(session.id).map { it.response }.toSet())
            assertFalse(lessons.load(session.id).last().practiceGap)
            vm.reflectOnLearning("Scale the numerator and denominator together.")
            ready { it.journey.stage == LearningStage.REFLECT }
            assertEquals("Scale the numerator and denominator together.", lessons.loadJourney(session.id)?.reflection)
        } finally {
            owner.clear()
            try { withTimeout(5000) { job?.join() } }
            finally { db.close(); Dispatchers.resetMain() }
        }
    } }
}
