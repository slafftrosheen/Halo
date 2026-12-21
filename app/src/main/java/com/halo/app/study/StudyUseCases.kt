package com.halo.app.study

import com.halo.app.data.notebook.NotebookDocumentRepository
import com.halo.app.data.study.StudyAttempt
import com.halo.app.data.study.StudyCitation
import com.halo.app.data.study.StudyFeedback
import com.halo.app.data.study.StudyPracticeItem
import com.halo.app.data.study.StudyRepository
import com.halo.app.data.study.StudyReviewEvent
import com.halo.app.data.study.StudySessionRecord
import com.halo.app.data.study.StudyVerdict
import com.halo.sdk.runtime.study.*
import com.halo.sdk.runtime.study.StudyLanguagePreferences
import com.halo.sdk.runtime.study.StudySession
import com.halo.sdk.runtime.study.StudySessionLifecycle
import com.halo.sdk.runtime.study.TutorStage
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

/**
 * Text-to-speech handoff for Study.
 *
 * Study never owns a TTS engine: it publishes through the existing speech routing so output target,
 * leases and route loss stay the host's responsibility.
 */
interface StudyNarrationController {
    val available: Boolean

    /** Playback lifecycle, filtered to the utterance this controller asked for. */
    val events: Flow<NarrationEvent>

    /** [generationId] scopes the request so a late callback can never read an older passage. */
    fun narrate(text: String, sessionId: String, generationId: String)
    fun narrate(text: String, sessionId: String, generationId: String, speed: Double, language: String?) = narrate(text,sessionId,generationId)

    fun stop(reason: String)
    /** Implementations without scoped ownership must not stop another lesson. */
    fun stopSession(sessionId: String, reason: String) = Unit
}

sealed interface NarrationEvent {
    data class Range(val generationId: String, val start: Int, val end: Int) : NarrationEvent
    data class Started(val generationId: String) : NarrationEvent

    data class Completed(val generationId: String) : NarrationEvent

    data class Cancelled(val generationId: String) : NarrationEvent

    data class Failed(val generationId: String, val reason: String) : NarrationEvent
}

/**
 * Narrow seam used by host tools: starting a study session must go through the same durable use
 * case as the UI, and a tool may never report success for a session that was not saved.
 */
fun interface StudySessionStarter {
    suspend fun start(sourceObjectId: String, interactionId: String?): StudyStartResult
}

/**
 * How much of a source actually reached the model. Reported to the learner instead of quietly
 * presenting a truncated passage as the whole document.
 */
enum class SourceCoverage { FULL, PARTIAL, MISSING }

/** A source reference that carries locator, excerpt, coverage and extraction provenance. */
data class StudySourceReference(
    val objectId: String,
    val revision: Long?,
    val title: String,
    val excerpt: String?,
    val locator: String? = null,
    val stale: Boolean = false,
    val coverage: SourceCoverage = SourceCoverage.FULL,
    val totalCharacters: Int = 0,
    val omittedCharacters: Int = 0,
    val version: String? = revision?.toString(),
    val resolved: ResolvedStudySource? = null,
    val status: String? = null,
)

data class StartStudyRequest(
    val sourceObjectId: String,
    val assignmentLanguage: String? = null,
    val explanationLanguage: String? = null,
    val strongestLanguage: String? = null,
    val goal: String? = null,
    val conversationId: String? = null,
    val runId: String? = null,
    val interactionId: String? = null,
    val actor: StudyStarter = StudyStarter.USER,
)

enum class StudyStarter { USER, TOOL, NOTEBOOK }

enum class StudyUnavailableReason {
    SOURCE_NOT_FOUND,
    SOURCE_IN_TRASH,
    PERSISTENCE_FAILED,
    SOURCE_STORE_UNAVAILABLE,
    SOURCE_NEEDS_RELINK,
    SOURCE_NOT_ACTIVE,
    SOURCE_CHANGED,
    SOURCE_EMPTY_OR_UNSUPPORTED,
    ;

    val explanation: String
        get() = when (this) {
            SOURCE_NOT_FOUND -> "The study source no longer exists"
            SOURCE_IN_TRASH -> "The study source is in trash"
            PERSISTENCE_FAILED -> "Halo could not save the study session, so it was not started"
            SOURCE_STORE_UNAVAILABLE -> "Halo cannot read the study source on this device"
            SOURCE_NEEDS_RELINK -> "Relink the material in Workspace before starting Study"
            SOURCE_CHANGED -> "The selected source changed. Select it again before starting Study"
            SOURCE_NOT_ACTIVE -> "Restore the material to active Workspace before starting Study"
            SOURCE_EMPTY_OR_UNSUPPORTED -> "Choose readable note/text material or a supported image/PDF file"
        }
}

sealed interface StudyStartResult {
    data class Started(val session: StudySessionRecord) : StudyStartResult

    data class Unavailable(val reason: StudyUnavailableReason) : StudyStartResult
}

sealed interface StudyTransitionResult {
    data class Moved(val session: StudySessionRecord, val move: StageMove) : StudyTransitionResult

    data class Rejected(val message: String) : StudyTransitionResult
}

sealed interface StudyAttemptResult {
    data class Recorded(
        val session: StudySessionRecord,
        val attempt: StudyAttempt,
        /** Deterministic check result, or null when the answer form is not supported. */
        val deterministicVerdict: Boolean?,
    ) : StudyAttemptResult

    data class Rejected(val message: String) : StudyAttemptResult
}

sealed interface StudyFeedbackResult {
    data class Recorded(val feedback: StudyFeedback) : StudyFeedbackResult

    /** The response belongs to an older exercise or attempt and must not be shown or saved. */
    data class Stale(val reason: String) : StudyFeedbackResult
}

/** One reviewed card: what the ladder decided and what that means for measured mastery. */
data class ReviewOutcome(val decision: ReviewDecision, val mastery: StudyMasterySnapshot)

sealed interface PracticeRegeneration {
    data object Updated : PracticeRegeneration

    data object Missing : PracticeRegeneration

    /** The learner owns this card's text; a silent overwrite is refused. */
    data object RefusedUserEdited : PracticeRegeneration

    data class Invalid(val message: String) : PracticeRegeneration
}

/**
 * Guided Study over a durable session.
 *
 * Every write is idempotent or revision-bound: starting persists before reporting success, attempts
 * carry a submission key, and feedback is validated against the exercise that is actually active.
 */
private class StudySourceChanged : IllegalStateException()

class StudyUseCases(
    private val repository: StudyRepository,
    private val documents: NotebookDocumentRepository? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val reviewPolicy: StudyReviewPolicy = StudyReviewPolicy(),
    private val narration: StudyNarrationController? = null,
    private val sourceResolver: StudySourceResolver? = null,
    private val reviewIntensity: StudyReviewIntensityController? = null,
    private val localSessionData: StudySessionLocalData? = null,
    private val permitsSource: suspend (String) -> Boolean = { true },
) {
    val narrationAvailable: Boolean get() = narration?.available == true

    /**
     * Learner-selected retention target. It is read synchronously inside a review, which is why the
     * controller mirrors the stored preference instead of suspending on a settings read.
     */
    private fun desiredRetention(): Double =
        reviewIntensity?.currentRetention() ?: reviewPolicy.desiredRetention()

    /** Observable review intensity, or a single default value when Study has no settings store. */
    fun observeReviewIntensity(): Flow<StudyReviewIntensity> =
        reviewIntensity?.intensity ?: flowOf(StudyReviewIntensity.DEFAULT)

    /** Persists a new intensity. Existing due dates follow the memory model immediately. */
    suspend fun setReviewIntensity(value: StudyReviewIntensity): Boolean =
        reviewIntensity?.select(value) ?: false

    /** Playback lifecycle from the host speech route; empty when narration is not wired. */
    val narrationEvents: Flow<NarrationEvent> get() = narration?.events ?: emptyFlow()

    fun observeActiveSessions(): Flow<List<StudySessionRecord>> = repository.observeActiveSessions()

    internal fun observeCompletedChildLessons(): Flow<List<StudySessionRecord>> = repository.observeCompletedChildLessons()
    internal fun observeCourseSessions(): Flow<List<StudySessionRecord>> = repository.observeCourseSessions()

    fun observeSessionsForSource(objectId: String): Flow<List<StudySessionRecord>> =
        repository.observeSessionsForSource(objectId)

    fun observeSession(sessionId: String): Flow<StudySessionRecord?> = repository.observeSession(sessionId)

    fun observeAttempts(sessionId: String): Flow<List<StudyAttempt>> = repository.observeAttempts(sessionId)

    fun observeFeedback(sessionId: String): Flow<List<StudyFeedback>> = repository.observeFeedback(sessionId)

    fun observePracticeItems(sessionId: String): Flow<List<StudyPracticeItem>> =
        repository.observePracticeItems(sessionId)

    fun observeDuePracticeItems(limit: Int = 50): Flow<List<StudyPracticeItem>> =
        repository.observeDuePracticeItems(limit)

    fun observeSessionDuePractice(sessionId: String): Flow<List<StudyPracticeItem>> = repository.observeSessionDuePractice(sessionId)

    suspend fun getSession(sessionId: String): StudySessionRecord? = repository.getSession(sessionId)

    suspend fun sourceRevision(objectId: String): Long? = documents?.load(objectId)?.revision

    /** Start only succeeds after the session is saved and can be reopened. */
    suspend fun startMaterial(
        objectIds: List<String>, languages: StudyLanguagePreferences, goal: String?,
        level: StudyLearnerLevel = StudyLearnerLevel.ADULT,
        style: StudySupportStyle = StudySupportStyle.GUIDED,
        policy: StudyKnowledgePolicy = StudyKnowledgePolicy.SOURCE_ONLY,
        conversationId: String? = null, runId: String? = null, interactionId: String? = null,
        expectedVersions: Map<String, String> = emptyMap(),
        sourceReferences: Map<String, StudySessionSource> = emptyMap(),
        validateSources: suspend () -> Boolean = { true },
    ): StudyStartResult {
        val ids = objectIds.distinct()
        if (ids.isEmpty() || ids.size > StudySourceLimits.MAX_SOURCES) return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_NOT_FOUND)
        val resolver = sourceResolver ?: return if (expectedVersions.isNotEmpty() || sourceReferences.isNotEmpty()) StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_STORE_UNAVAILABLE)
            else start(StartStudyRequest(ids.first(), languages.assignmentLanguage, languages.explanationLanguage, languages.strongestLanguage, goal))
        if (sourceReferences.any { (id, ref) -> id !in ids || ref.objectId != id || ref.revision == null })
            return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED)
        val sources = ids.map { id ->
            val ref = sourceReferences[id]
            val anchor = ref?.textAnchor
            if (anchor != null) resolver.resolveTextAnchor(id, ref.revision!!, anchor)
            else resolver.resolve(id, goal.orEmpty())
        }
        if (sources.any { source -> sourceReferences[source.objectId]?.let {
                source is ResolvedStudySource.Unsupported || source.revision != it.revision
            } == true }) return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED)
        if (expectedVersions.keys.any { it !in ids } || sources.any { source ->
            expectedVersions[source.objectId]?.let { it != source.revision || source is ResolvedStudySource.Unsupported } == true
        }) return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED)
        if (sources.all { it is ResolvedStudySource.Unsupported || (it is ResolvedStudySource.Text && it.passages.isEmpty()) } &&
            (goal.isNullOrBlank() || policy != StudyKnowledgePolicy.SOURCE_PLUS_GENERAL)) {
            val unsupported = sources.filterIsInstance<ResolvedStudySource.Unsupported>()
            val reason = when {
                unsupported.any { it.reason == "Needs relink" } -> StudyUnavailableReason.SOURCE_NEEDS_RELINK
                unsupported.any { it.reason == "Source is not active" } -> StudyUnavailableReason.SOURCE_NOT_ACTIVE
                unsupported.any { it.reason == "Source not found" } -> StudyUnavailableReason.SOURCE_NOT_FOUND
                else -> StudyUnavailableReason.SOURCE_EMPTY_OR_UNSUPPORTED
            }
            return StudyStartResult.Unavailable(reason)
        }
        return try {
            StudyStartResult.Started(repository.createMaterialSession(sources.map { StudySessionSource(it.objectId, it.revision, sourceReferences[it.objectId]?.textAnchor) },
                languages, goal, level, style, policy, conversationId, runId, interactionId,
                validateSources = {
                    if (!validateSources()) throw StudySourceChanged()
                    for ((id, ref) in sourceReferences) {
                        val current = ref.textAnchor?.let { resolver.resolveTextAnchor(id, ref.revision!!, it) }
                            ?: resolver.resolve(id, goal.orEmpty())
                        if (current is ResolvedStudySource.Unsupported || current.revision != ref.revision) throw StudySourceChanged()
                    }
                }))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: StudySourceChanged) { StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED) }
        catch (_: Exception) { StudyStartResult.Unavailable(StudyUnavailableReason.PERSISTENCE_FAILED) }
    }

    /** Context identity includes attachments; Study citations use the resolved material revision. Keep both guards. */
    suspend fun startExactMaterial(objectId: String, contextVersion: String, versionReader: suspend (String) -> String?): StudyStartResult {
        if (versionReader(objectId) != contextVersion) return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED)
        val source = sourceResolver?.resolve(objectId, "")
            ?: return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_STORE_UNAVAILABLE)
        val revision = source.revision
        if (source is ResolvedStudySource.Unsupported || revision == null || versionReader(objectId) != contextVersion)
            return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED)
        return startMaterial(listOf(objectId), StudyLanguagePreferences(), null,
            expectedVersions = mapOf(objectId to revision), validateSources = { versionReader(objectId) == contextVersion })
    }

    suspend fun updateSetup(sessionId: String, level: StudyLearnerLevel, style: StudySupportStyle, policy: StudyKnowledgePolicy): Boolean {
        val session = repository.getSession(sessionId) ?: return false
        return repository.updateSetup(sessionId, session.sources, level, style, policy)
    }
    suspend fun setActiveSources(sessionId: String, ids: List<String>, expectedSession: StudySessionRecord? = null,
        expectedVersions: Map<String, String>? = null): Boolean {
        if (expectedSession != null) return repository.withExactSession(expectedSession) {
            val references = sourceReferences(expectedSession.copy(sourceObjectIds = ids,
                sources = ids.map { StudySessionSource(it) }))
            check(expectedVersions != null && references.associate { it.objectId to it.version } == expectedVersions &&
                references.none { it.resolved is ResolvedStudySource.Unsupported }) { "Study source changed after review" }
            setActiveSources(sessionId, ids)
        }
        val session = repository.getSession(sessionId) ?: return false
        if (ids.distinct().size != ids.size || ids.size > 4 || (ids.isEmpty() && session.goal.isNullOrBlank())) return false
        val references = sourceReferences(session.copy(sourceObjectIds = ids, sources = ids.map { id -> session.sources.firstOrNull { it.objectId == id } ?: StudySessionSource(id) }))
        return repository.updateSetup(sessionId, references.map { ref -> session.sources.firstOrNull { it.objectId == ref.objectId } ?: StudySessionSource(ref.objectId, ref.version) },
            session.learnerLevel, session.supportStyle, session.knowledgePolicy)
    }
    suspend fun restartWithCurrentSources(sessionId: String, expectedSession: StudySessionRecord? = null,
        expectedVersions: Map<String, String?>? = null): StudyStartResult {
        if (expectedSession != null) return repository.withExactSession(expectedSession) {
            check(sourceReferences(expectedSession).associate { it.objectId to it.version } == expectedVersions) { "Study material changed after review" }
            restartWithCurrentSources(sessionId)
        }
        val session = repository.getSession(sessionId) ?: return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_NOT_FOUND)
        if (session.sources.any { it.textAnchor != null }) {
            // A restart resets learning progress, never the selected passage. A changed anchor
            // must be selected again; an unchanged anchor can be reused without broadening it.
            val references = sourceReferences(session)
            if (!sourcesStillCurrent(session, references)) return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED)
            return try {
                StudyStartResult.Started(repository.createMaterialSession(session.sources, session.languages,
                    session.goal, session.learnerLevel, session.supportStyle, session.knowledgePolicy,
                    conversationId = null, runId = null, interactionId = null,
                    validateSources = { if (!sourcesStillCurrent(session, references)) throw StudySourceChanged() }))
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: StudySourceChanged) { StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED) }
            catch (_: Exception) { StudyStartResult.Unavailable(StudyUnavailableReason.PERSISTENCE_FAILED) }
        }
        return startMaterial(session.sourceObjectIds, session.languages, session.goal, session.learnerLevel, session.supportStyle, session.knowledgePolicy)
    }

    suspend fun continueWithCurrentSources(sessionId: String, expectedSession: StudySessionRecord? = null,
        expectedVersions: Map<String, String?>? = null): Boolean {
        if (expectedSession != null) return repository.withExactSession(expectedSession) {
            check(sourceReferences(expectedSession).associate { it.objectId to it.version } == expectedVersions) { "Study material changed after review" }
            continueWithCurrentSources(sessionId)
        }
        val session = repository.getSession(sessionId) ?: return false
        val refs = sourceReferences(session)
        if (refs.any { it.version == null || it.resolved is ResolvedStudySource.Unsupported || !permitsSource(it.objectId) }) return false
        return repository.updateSetup(sessionId, refs.map { ref ->
            val previous = session.sources.first { old -> old.objectId == ref.objectId }
            if (ref.resolved is ResolvedStudySource.Unsupported) previous else previous.copy(revision = ref.version)
        }, session.learnerLevel, session.supportStyle, session.knowledgePolicy)
    }

    suspend fun start(request: StartStudyRequest): StudyStartResult {
        if (sourceResolver != null) return startMaterial(listOf(request.sourceObjectId), StudyLanguagePreferences(request.assignmentLanguage, request.explanationLanguage, request.strongestLanguage), request.goal, conversationId = request.conversationId, runId = request.runId, interactionId = request.interactionId)
        val sourceId = request.sourceObjectId.trim()
        if (sourceId.isEmpty()) return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_NOT_FOUND)
        val documentStore = documents
            ?: return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_STORE_UNAVAILABLE)
        val document = documentStore.load(sourceId)
            ?: return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_NOT_FOUND)
        if (!document.isWritable) return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_IN_TRASH)

        return try {
            StudyStartResult.Started(repository.createSession(
                sourceObjectIds = listOf(sourceId),
                sourceRevision = document.revision,
                languages = StudyLanguagePreferences(
                    assignmentLanguage = request.assignmentLanguage,
                    explanationLanguage = request.explanationLanguage,
                    strongestLanguage = request.strongestLanguage,
                ),
                goal = request.goal,
                conversationId = request.conversationId,
                runId = request.runId,
                interactionId = request.interactionId,
            ))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { StudyStartResult.Unavailable(StudyUnavailableReason.PERSISTENCE_FAILED) }
    }

    /** A topic is sufficient; notebook sources are optional. */
    suspend fun startNoteSelection(objectId: String, expectedRevision: Long, anchor: StudyTextAnchor,
        goal: String? = null): StudyStartResult {
        val resolver = sourceResolver ?: return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_STORE_UNAVAILABLE)
        val version = expectedRevision.toString()
        if (resolver.resolveTextAnchor(objectId, version, anchor) !is ResolvedStudySource.Text)
            return StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED)
        return try {
            StudyStartResult.Started(repository.createMaterialSession(listOf(StudySessionSource(objectId, version, anchor)),
                StudyLanguagePreferences(), goal, StudyLearnerLevel.ADULT, StudySupportStyle.GUIDED,
                StudyKnowledgePolicy.SOURCE_ONLY, null, null, null, validateSources = {
                    if (resolver.resolveTextAnchor(objectId, version, anchor) !is ResolvedStudySource.Text) throw StudySourceChanged()
                }))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: StudySourceChanged) { StudyStartResult.Unavailable(StudyUnavailableReason.SOURCE_CHANGED) }
        catch (_: Exception) { StudyStartResult.Unavailable(StudyUnavailableReason.PERSISTENCE_FAILED) }
    }

    /** A topic is sufficient; notebook sources are optional. */
    suspend fun startTopic(topic: String, explanationLanguage: String? = null): StudyStartResult {
        require(topic.isNotBlank()) { "Choose something to learn" }
        return try {
            StudyStartResult.Started(repository.createSession(
                sourceObjectIds = emptyList(), sourceRevision = null,
                languages = StudyLanguagePreferences(explanationLanguage = explanationLanguage),
                goal = topic.trim().take(400),
            ))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { StudyStartResult.Unavailable(StudyUnavailableReason.PERSISTENCE_FAILED) }
    }

    /** Resume restores the exact stage and exercise, or reports that there is nothing to resume. */
    suspend fun resume(sessionId: String): StudySessionRecord? = repository.getSession(sessionId)

    suspend fun moveTo(
        sessionId: String,
        target: TutorStage,
        solutionExplicitlyRequested: Boolean = false,
        guidanceExplicitlyRequested: Boolean = false,
        expectedSession: StudySessionRecord? = null,
        expectedVersions: Map<String, String?>? = null,
    ): StudyTransitionResult {
        if (expectedSession != null) return repository.withExactSession(expectedSession) {
            check(sourceReferences(expectedSession).associate { it.objectId to it.version } == expectedVersions) { "Study material changed after review" }
            moveTo(sessionId, target, solutionExplicitlyRequested, guidanceExplicitlyRequested)
        }
        val session = repository.getSession(sessionId)
            ?: return StudyTransitionResult.Rejected("This study session is no longer available")
        if (session.lifecycle != StudySessionLifecycle.ACTIVE) {
            return StudyTransitionResult.Rejected("This study session is already finished")
        }
        // Explicit help choices may jump between safe rungs. Full solutions retain their separate gate.
        val safeGuidance = guidanceExplicitlyRequested && target in setOf(
            TutorStage.ASK, TutorStage.HINT, TutorStage.PARTIAL_SOLUTION, TutorStage.ANALOGY,
        )
        val move = if (safeGuidance) when {
            target == session.tutorStage -> StageMove.REPEAT
            target.ordinal < session.tutorStage.ordinal -> StageMove.BACKWARD
            else -> StageMove.FORWARD
        } else TutorStagePolicy.classify(session.tutorStage, target, solutionExplicitlyRequested)
        if (move == StageMove.REJECTED) {
            return StudyTransitionResult.Rejected(
                if (target.isSolution) {
                    "Ask for the full solution explicitly before Study reveals it"
                } else {
                    "Study moves one step at a time; use the guided next step"
                }
            )
        }
        val exerciseId = session.currentExerciseId ?: newExerciseId(sessionId)
        val solutionRevealed = session.solutionRevealed || target.isSolution
        repository.updateProgress(
            sessionId = sessionId,
            stage = target,
            exerciseId = exerciseId,
            solutionRevealed = solutionRevealed,
            lifecycle = session.lifecycle,
            completedAtEpochMs = session.completedAtEpochMs,
        )
        val updated = repository.getSession(sessionId)
            ?: return StudyTransitionResult.Rejected("This study session is no longer available")
        return StudyTransitionResult.Moved(updated, move)
    }

    /** Selection is a learner action, not an inferred model transition. */
    suspend fun selectExercise(sessionId: String, exerciseId: String): StudyTransitionResult {
        if (exerciseId.isBlank()) return StudyTransitionResult.Rejected("Choose an exercise first")
        val session = repository.getSession(sessionId)
            ?: return StudyTransitionResult.Rejected("This study session is no longer available")
        if (session.lifecycle != StudySessionLifecycle.ACTIVE)
            return StudyTransitionResult.Rejected("This study session is already finished")
        if (session.currentExerciseId == exerciseId) return StudyTransitionResult.Moved(session, StageMove.REPEAT)
        repository.updateProgress(sessionId = sessionId, stage = TutorStage.ASK,
            exerciseId = exerciseId, solutionRevealed = false, lifecycle = session.lifecycle,
            completedAtEpochMs = session.completedAtEpochMs)
        val updated = repository.getSession(sessionId)
            ?: return StudyTransitionResult.Rejected("This study session is no longer available")
        return StudyTransitionResult.Moved(updated, StageMove.REPEAT)
    }

    /** The single guided step; falls back to the current stage when the progression is complete. */
    suspend fun advanceGuided(sessionId: String): StudyTransitionResult {
        val session = repository.getSession(sessionId)
            ?: return StudyTransitionResult.Rejected("This study session is no longer available")
        val next = TutorStagePolicy.next(session.tutorStage) ?: session.tutorStage
        return moveTo(sessionId, next)
    }

    suspend fun setPreferences(
        sessionId: String,
        languages: StudyLanguagePreferences,
        goal: String? = null,
    ): Boolean = repository.updatePreferences(
        sessionId = sessionId,
        assignmentLanguage = languages.assignmentLanguage,
        explanationLanguage = languages.explanationLanguage,
        strongestLanguage = languages.strongestLanguage,
        goal = goal,
    )

    suspend fun ensureExercise(sessionId: String): String? {
        val session = repository.getSession(sessionId) ?: return null
        session.currentExerciseId?.let { return it }
        val exerciseId = newExerciseId(sessionId)
        repository.updateProgress(
            sessionId = sessionId,
            stage = session.tutorStage,
            exerciseId = exerciseId,
            solutionRevealed = session.solutionRevealed,
            lifecycle = session.lifecycle,
            completedAtEpochMs = session.completedAtEpochMs,
        )
        return exerciseId
    }

    /**
     * A learner may submit an attempt at any stage. The attempt is persisted locally before any AI
     * involvement, so an offline attempt survives and is never replayed by the runtime.
     */
    suspend fun submitAttempt(
        sessionId: String,
        response: String,
        submissionKey: String? = null,
        exerciseId: String? = null,
        expectedSession: StudySessionRecord? = null,
        expectedVersions: Map<String, String?>? = null,
    ): StudyAttemptResult {
        if (expectedSession != null) return repository.withExactSession(expectedSession) {
            check(sourceReferences(expectedSession).associate { it.objectId to it.version } == expectedVersions) { "Study material changed after review" }
            submitAttempt(sessionId, response, submissionKey, exerciseId)
        }
        val session = repository.getSession(sessionId)
            ?: return StudyAttemptResult.Rejected("This study session is no longer available")
        if (session.lifecycle != StudySessionLifecycle.ACTIVE) {
            return StudyAttemptResult.Rejected("This study session is already finished")
        }
        val text = response.trim()
        if (text.isEmpty()) return StudyAttemptResult.Rejected("Write your attempt before submitting")
        val activeExercise = exerciseId
            ?: session.currentExerciseId
            ?: newExerciseId(sessionId).also { generated ->
                repository.updateProgress(
                    sessionId = sessionId,
                    stage = session.tutorStage,
                    exerciseId = generated,
                    solutionRevealed = session.solutionRevealed,
                    lifecycle = session.lifecycle,
                    completedAtEpochMs = session.completedAtEpochMs,
                )
            }
        val helpRevealed = TutorStagePolicy.helpRevealed(
            TutorStage.entries.filter { it.ordinal <= session.tutorStage.ordinal }
        )
        val attempt = repository.recordAttempt(
            sessionId = sessionId,
            exerciseId = activeExercise,
            response = text.take(4_000),
            stage = session.tutorStage,
            helpRevealed = helpRevealed,
            submissionKey = submissionKey ?: newId(),
        )
        val updated = repository.getSession(sessionId)
            ?: return StudyAttemptResult.Rejected("This study session is no longer available")
        return StudyAttemptResult.Recorded(
            session = updated,
            attempt = attempt,
            deterministicVerdict = null,
        )
    }

    /**
     * Record model feedback only for the attempt that is still active. A late response for an older
     * exercise is refused rather than displayed against the learner's current work.
     */
    suspend fun recordFeedback(
        sessionId: String,
        attemptId: String,
        generationId: String,
        verdict: StudyVerdict,
        summary: String,
        nextStep: String,
        uncertainty: String? = null,
        citations: List<StudyCitation> = emptyList(),
    ): StudyFeedbackResult {
        val session = repository.getSession(sessionId)
            ?: return StudyFeedbackResult.Stale("This study session is no longer available")
        val attempts = repository.getAttempts(sessionId)
        val attempt = attempts.firstOrNull { it.id == attemptId }
            ?: return StudyFeedbackResult.Stale("This attempt is no longer part of the session")
        if (session.lifecycle != StudySessionLifecycle.ACTIVE ||
            attempts.lastOrNull { it.exerciseId == attempt.exerciseId }?.id != attemptId)
            return StudyFeedbackResult.Stale("The learner moved on from this attempt")
        val activeExercise = session.currentExerciseId
        if (activeExercise != null && attempt.exerciseId != activeExercise) {
            return StudyFeedbackResult.Stale("The learner moved to a newer exercise")
        }
        if (summary.isBlank() && nextStep.isBlank()) {
            return StudyFeedbackResult.Stale("Feedback was empty")
        }
        return StudyFeedbackResult.Recorded(
            repository.recordFeedback(
                sessionId = sessionId,
                attemptId = attemptId,
                generationId = generationId,
                verdict = verdict,
                summary = summary.take(4_000),
                nextStep = nextStep.take(1_000),
                uncertainty = uncertainty?.take(600),
                citations = citations.take(6),
            )
        )
    }

    /** Deterministic check for supported exact answers; null means "not validated by Halo". */
    fun deterministicVerdict(expected: String, attempt: String): Boolean? =
        StudyAnswerChecker.check(expected, attempt)

    suspend fun addPracticeDraft(
        sessionId: String,
        question: String,
        answer: String,
        sourceObjectId: String?,
        sourceVersion: String? = null,
        sourceLocator: String? = null,
    ): StudyPracticeItem? {
        if (question.isBlank() || answer.isBlank()) return null
        val session = repository.getSession(sessionId) ?: return null
        return repository.addPracticeDraft(
            sessionId = sessionId,
            question = question,
            answer = answer,
            sourceObjectId = sourceObjectId,
            sourceRevision = (sourceVersion ?: session.sources.firstOrNull { it.objectId == sourceObjectId }?.revision)?.toLongOrNull(),
            sourceVersion = sourceVersion ?: session.sources.firstOrNull { it.objectId == sourceObjectId }?.revision,
            sourceLocator = sourceLocator,
        )
    }

    /** A learner's own wording is protected from regeneration and never scheduled until Keep. */
    internal suspend fun writePracticeDraft(
        lesson: StudySessionRecord,
        question: String,
        answer: String,
        requireAuthority: () -> Unit,
    ): StudyPracticeItem {
        requireAuthority()
        val front = question.trim()
        val back = answer.trim()
        require(front.length in 1..600 && back.length in 1..2000)
        require(lesson.lifecycle == StudySessionLifecycle.ACTIVE)
        return repository.withExactSession(lesson) {
            requireAuthority()
            val saved = repository.getPracticeItems(lesson.id).firstOrNull {
                it.userEdited && it.sourceObjectId == null && it.question == front && it.answer == back
            } ?: run {
                val draft = repository.addPracticeDraft(lesson.id, front, back, null, null)
                check(repository.updatePracticeItem(draft.id, front, back, accepted = false))
                requireNotNull(repository.getPracticeItem(draft.id))
            }
            requireAuthority()
            saved
        }
    }

    suspend fun addGroundedPracticeDrafts(sessionId: String, drafts: List<StudyCardDraft>) {
        repository.addGroundedPracticeDrafts(sessionId, drafts)
    }

    internal suspend fun keepReviewedPhotoCoachCard(
        lessonId: String,
        reviewedAt: Long,
        question: String,
        answer: String,
        requireAuthority: () -> Unit,
    ): Boolean {
        requireAuthority()
        if (question.isBlank() || answer.isBlank()) return false
        val lesson = repository.getSession(lessonId) ?: return false
        if (lesson.updatedAtEpochMs != reviewedAt || lesson.lifecycle != StudySessionLifecycle.ACTIVE ||
            lesson.learnerLevel != StudyLearnerLevel.ADULT) return false
        return repository.withExactSession(lesson) {
            requireAuthority()
            val existing = repository.getPracticeItems(lessonId).any {
                it.accepted && it.question == question && it.answer == answer
            }
            if (!existing) repository.addPracticeDraft(lessonId, question, answer, sourceObjectId = null,
                sourceRevision = null, accepted = true)
            requireAuthority()
            true
        }
    }

    suspend fun setPracticeItemAccepted(itemId: String, accepted: Boolean): Boolean =
        repository.setPracticeItemAccepted(itemId, accepted)

    suspend fun updatePracticeItem(itemId: String, question: String, answer: String, accepted: Boolean): Boolean =
        repository.updatePracticeItem(itemId, question, answer, accepted)

    suspend fun deletePracticeItem(itemId: String): Boolean = repository.deletePracticeItem(itemId)

    /**
     * Record one review pass. The ladder decision and the immutable review event are stored together,
     * so what the learner sees as "mastery" can always be recomputed from the event log.
     */
    suspend fun reviewPracticeItem(itemId: String, known: Boolean, expectedItem: StudyPracticeItem? = null): ReviewOutcome? =
        reviewPracticeItem(itemId, if (known) StudyRecallRating.KNOWN else StudyRecallRating.AGAIN, expectedItem)

    suspend fun reviewPracticeItem(itemId: String, rating: StudyRecallRating, expectedItem: StudyPracticeItem? = null): ReviewOutcome? {
        val item = repository.getPracticeItem(itemId) ?: return null
        if (expectedItem != null && expectedItem != item) return null
        // Review scheduling must retain the content identity the card was created against.
        val decision = reviewPolicy.schedule(item, rating, now())
        repository.recordReview(
            item = item,
            decision = decision,
            sourceRevision = item.sourceRevision,
        ) ?: return null
        val updated = repository.getPracticeItem(itemId) ?: item
        val history = repository.getReviewEvents(itemId)
        return ReviewOutcome(
            decision = decision,
            mastery = StudyMasteryModel.snapshot(
                events = history,
                now = now(),
                desiredRetention = desiredRetention(),
                ladderDueAtEpochMs = updated.dueAtEpochMs,
            ),
        )
    }

    /**
     * Replace a generated card's content. A card the learner has edited is never overwritten unless
     * the caller passes [force], mirroring "do not implicitly overwrite user edits".
     */
    suspend fun regeneratePracticeItem(
        itemId: String,
        question: String,
        answer: String,
        force: Boolean = false,
    ): PracticeRegeneration {
        val item = repository.getPracticeItem(itemId) ?: return PracticeRegeneration.Missing
        if (item.userEdited && !force) return PracticeRegeneration.RefusedUserEdited
        if (question.isBlank() || answer.isBlank()) return PracticeRegeneration.Invalid("Question and answer are required")
        repository.updatePracticeItem(itemId, question, answer, accepted = false)
        return PracticeRegeneration.Updated
    }

    suspend fun reviewEvents(itemId: String): List<StudyReviewEvent> = repository.getReviewEvents(itemId)

    /** Review history for a whole session, used to derive mastery for every card. */
    fun observeReviewEvents(sessionId: String): Flow<List<StudyReviewEvent>> =
        repository.observeReviewEvents(sessionId)

    /**
     * Mastery for each card, recomputed from stored review events. Items with no history report
     * "not measured" rather than a default score, so an untouched card never looks learned.
     */
    fun masteryFor(
        items: List<StudyPracticeItem>,
        events: List<StudyReviewEvent>,
        atEpochMs: Long = now(),
    ): Map<String, StudyMasterySnapshot> {
        if (items.isEmpty()) return emptyMap()
        val byItem = events.groupBy(StudyReviewEvent::itemId)
        return items.associate { item ->
            item.id to StudyMasteryModel.snapshot(
                events = byItem[item.id].orEmpty(),
                now = atEpochMs,
                desiredRetention = desiredRetention(),
                ladderDueAtEpochMs = item.dueAtEpochMs,
            )
        }
    }

    suspend fun complete(sessionId: String): StudyTransitionResult {
        val session = repository.getSession(sessionId)
            ?: return StudyTransitionResult.Rejected("This study session is no longer available")
        repository.updateProgress(
            sessionId = sessionId,
            stage = session.tutorStage,
            exerciseId = session.currentExerciseId,
            solutionRevealed = session.solutionRevealed,
            lifecycle = StudySessionLifecycle.COMPLETED,
            completedAtEpochMs = now(),
        )
        narration?.stopSession(sessionId, "Study session completed")
        val updated = repository.getSession(sessionId)
            ?: return StudyTransitionResult.Rejected("This study session is no longer available")
        return StudyTransitionResult.Moved(updated, StageMove.REPEAT)
    }

    /** Removes attempts, feedback, practice items and review history for one session. */
    suspend fun localSessionDataVersion(sessionId: String): String =
        localSessionData?.version(sessionId) ?: StudySessionLocalData.EMPTY_VERSION

    suspend fun deleteSessionData(sessionId: String, expectedLocalVersion: String? = null,
        validateSession: suspend () -> Boolean = { true }): Boolean {
        val local = localSessionData
        return if (local != null) local.deleteWith(sessionId, expectedLocalVersion) { clear ->
            repository.deleteSessionData(sessionId, validateSession) { clear(); narration?.stopSession(sessionId, "Study data deleted") }
        } else {
            if (expectedLocalVersion != null && expectedLocalVersion != StudySessionLocalData.EMPTY_VERSION) return false
            repository.deleteSessionData(sessionId, validateSession) { narration?.stopSession(sessionId, "Study data deleted") }
        }
    }

    /**
     * Read-aloud is opt-in and waits for a current response: callers pass the generation id of the
     * text they are reading so a late callback cannot narrate an older passage.
     */
    fun narrate(text: String, sessionId: String, generationId: String, speed: Double = 1.0, language: String? = null): Boolean {
        val controller = narration ?: return false
        if (!controller.available || text.isBlank()) return false
        controller.narrate(text, sessionId, generationId, speed, language)
        return true
    }

    fun stopNarration(reason: String) {
        narration?.stop(reason)
    }

    /**
     * Sources with their extraction provenance and an honest coverage report: the excerpt shown here
     * is exactly the budget the tutor prompt uses, and the omitted length is surfaced rather than
     * hidden.
     */
    suspend fun sourceReferences(session: StudySessionRecord, query: String = session.goal.orEmpty(), includeBeginning: Boolean = session.tutorStage == TutorStage.ASK): List<StudySourceReference> {
        var remaining = StudySourceLimits.TOTAL_CHARS
        return session.sources.take(StudySourceLimits.MAX_SOURCES).map { source ->
            val anchor = source.textAnchor
            val resolved = if (!permitsSource(source.objectId)) {
                ResolvedStudySource.Unsupported(source.objectId, "Material", "Source unavailable")
            } else if (anchor != null) {
                source.revision?.let { sourceResolver?.resolveTextAnchor(source.objectId, it, anchor) }
                    ?: ResolvedStudySource.Unsupported(source.objectId, "Selected passage", "Selected passage unavailable; select it again")
            } else sourceResolver?.resolveForTurn(source.objectId, query, StudySourceLimits.TOTAL_CHARS / session.sources.size.coerceAtLeast(1), includeBeginning) ?: run {
                val doc = documents?.load(source.objectId)
                if (doc == null || !doc.isWritable) ResolvedStudySource.Unsupported(source.objectId, doc?.title ?: "Material", "Source unavailable")
                else {
                    val all = StudyPassageSelector.notePassages(doc.blocks.map { it.text })
                    val chosen = StudyPassageSelector.select(all, query, StudySourceLimits.TOTAL_CHARS / session.sources.size.coerceAtLeast(1), includeBeginning)
                    val total = all.sumOf { it.text.length }
                    ResolvedStudySource.Text(source.objectId, doc.revision.toString(), doc.title, chosen, total,
                        if (total == chosen.sumOf { it.text.length }) SourceCoverage.FULL else SourceCoverage.PARTIAL)
                }
            }
            val text = resolved as? ResolvedStudySource.Text
            val passages = StudyPassageSelector.select(text?.passages.orEmpty(), query,
                minOf(remaining, StudySourceLimits.TOTAL_CHARS / session.sources.size.coerceAtLeast(1)), includeBeginning)
            remaining -= passages.sumOf { it.text.length } + (passages.size - 1).coerceAtLeast(0)
            val excerpt = passages.joinToString("\n") { it.text }.takeIf { it.isNotBlank() }
            val total = text?.totalCharacters ?: 0
            val supplied = passages.sumOf { it.text.length }
            StudySourceReference(source.objectId, resolved.revision?.toLongOrNull(), resolved.title, excerpt,
                locator = when (resolved) {
                    is ResolvedStudySource.Text -> passages.joinToString("; ") { it.locator.label() }
                    is ResolvedStudySource.Visual -> resolved.locator.label()
                    is ResolvedStudySource.Pdf -> "Page ${resolved.selectedPage}"
                    is ResolvedStudySource.Unsupported -> null
                },
                stale = source.revision != null && resolved.revision != null && source.revision != resolved.revision,
                coverage = if (text == null || excerpt == null) SourceCoverage.MISSING else if (supplied < total || text.coverage == SourceCoverage.PARTIAL) SourceCoverage.PARTIAL else SourceCoverage.FULL,
                totalCharacters = total, omittedCharacters = (total - supplied).coerceAtLeast(0),
                version = resolved.revision, resolved = resolved,
                status = when (resolved) {
                    is ResolvedStudySource.Unsupported -> resolved.reason
                    is ResolvedStudySource.Pdf -> "PDF page image · Requires verified vision · OCR not installed"
                    is ResolvedStudySource.Visual -> "Image · Requires verified vision"
                    is ResolvedStudySource.Text -> if (supplied == 0) "No readable text" else if (supplied < total) "Partial" else "Ready"
                })
        }
    }

    /**
     * Recheck the exact material supplied to an in-flight turn before accepting its output.
     * Session source IDs alone cannot detect a deleted, edited or newly excluded Workspace item.
     * Excerpt selection may change with the query; identity and permission must not.
     */
    suspend fun sourcesStillCurrent(session: StudySessionRecord, supplied: List<StudySourceReference>): Boolean {
        if (supplied.map { it.objectId } != session.sources.map { it.objectId } ||
            supplied.any { it.stale || it.version == null || it.resolved is ResolvedStudySource.Unsupported || !permitsSource(it.objectId) }) return false
        val current = sourceReferences(session)
        return current.none { it.stale || it.version == null || it.resolved is ResolvedStudySource.Unsupported || !permitsSource(it.objectId) } &&
            current.associate { it.objectId to it.version } == supplied.associate { it.objectId to it.version }
    }

    /** A selected lesson is a revisioned referent, never evidence of an unrelated prior session. */
    suspend fun contextReferenceVersion(sessionId: String): String? {
        val session = repository.getSession(sessionId)?.takeIf { it.lifecycle == StudySessionLifecycle.ACTIVE } ?: return null
        val sources = sourceReferences(session)
        if (!sourcesStillCurrent(session, sources) || repository.getSession(sessionId) != session) return null
        val identity = "$session|${sources.map { it.objectId to it.version }}"
        return "study-context:" + java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    /** Reuse the existing Notebook command owner; never flatten a user's unsaved editor draft. */
    suspend fun updateSummaryNote(noteId: String, expectedRevision: Long, body: String): Long? {
        val owner = documents ?: return null
        if (owner.loadRecovery(noteId) != null) return null
        val current = owner.load(noteId) ?: return null
        if (current.lifecycle != com.halo.app.data.notebook.WorkspaceLifecycle.ACTIVE || current.revision != expectedRevision) return null
        val blocks = com.halo.app.data.notebook.NotebookDocumentCodec.parse(body, newId).blocks
        return when (val result = owner.commit(noteId, expectedRevision, blocks)) {
            is com.halo.app.data.notebook.CommitOutcome.Committed -> result.revision
            else -> null
        }
    }

    suspend fun summaryArtifact(sessionId: String) = repository.summaryArtifact(sessionId)

    suspend fun saveSummaryArtifact(sessionId: String, body: String, title: String,
        notes: com.halo.app.notebook.NotebookUseCases, legacyId: String?, legacyRevision: Long?): com.halo.app.data.study.StudySummaryArtifact? =
        repository.saveSummaryArtifact(sessionId) save@ { recorded ->
            val existing = recorded ?: if (legacyId != null && legacyRevision != null)
                com.halo.app.data.study.StudySummaryArtifact(legacyId, legacyRevision) else null
            if (existing == null) {
                val note = notes.createNote(body, title)
                com.halo.app.data.study.StudySummaryArtifact(note.id, note.revision.toLong())
            } else {
                val note = notes.getNote(existing.noteId) ?: return@save null
                if (note.revision.toLong() != existing.revision || note.lifecycle != com.halo.app.data.notebook.WorkspaceLifecycle.ACTIVE ||
                    notes.getDraft(note.id) != null) return@save null
                val revision = if (note.body == body) existing.revision else updateSummaryNote(note.id, existing.revision, body)
                    ?: return@save null
                com.halo.app.data.study.StudySummaryArtifact(note.id, revision)
            }
        }

    /**
     * Portable, Android-free view of a session. The runtime sees this contract, never the app's
     * storage record.
     */
    suspend fun portableSession(sessionId: String): StudySession? =
        repository.getSession(sessionId)?.toPortable()

    /** Short, model-readable description of a session for host tools. */
    suspend fun describeSession(sessionId: String): String? {
        val record = repository.getSession(sessionId) ?: return null
        val session: StudySession = record.toPortable()
        val items = repository.getPracticeItems(sessionId)
        val mastery = masteryFor(items, repository.getReviewEventsForSession(sessionId))
        val measured = mastery.values.filter(StudyMasterySnapshot::isMeasured)
        val averageMastery = if (measured.isEmpty()) 0 else {
            (measured.sumOf(StudyMasterySnapshot::masteredProbability) / measured.size * 100).toInt()
        }
        return buildString {
            append("Study session ${session.id} (${session.lifecycle.name.lowercase()})")
            session.goal?.takeIf { it.isNotBlank() }?.let { append("\nGoal: $it") }
            append("\nStage: ${session.tutorStage.name}")
            append("\nSources: ${session.sources.size}")
            append("\nLearner level: ${session.learnerLevel.name}")
            append("\nSupport style: ${session.supportStyle.name}")
            append("\nKnowledge policy: ${session.knowledgePolicy.name}")
            append("\nLanguages: assignment=${session.assignmentLanguage ?: "unspecified"}, " +
                "explanation=${session.explanationLanguage ?: "unspecified"}, " +
                "strongest=${session.strongestLanguage ?: "unspecified"}")
            val intensity = reviewIntensity?.current() ?: StudyReviewIntensity.DEFAULT
            append("\nReview intensity: ${intensity.label} (target ${intensity.retentionPercent}% retention)")
            append("\nAttempts: ${repository.getAttempts(sessionId).size}")
            append("\nPractice cards: ${items.count { it.accepted }} accepted, ${items.size} total")
            if (measured.isNotEmpty()) append("\nAverage mastery (${measured.size} measured): $averageMastery%")
            append("\nSolution revealed: ${session.solutionRevealed}")
        }
    }

    companion object {
        /**
         * Characters of a source that reach the tutor prompt. Kept in one place so the UI's
         * coverage report and the prompt budget cannot drift apart.
         */
        const val SOURCE_BUDGET_CHARACTERS = StudySourceLimits.TOTAL_CHARS
    }

    private fun newExerciseId(sessionId: String): String = "$sessionId:exercise-${now()}"
}
