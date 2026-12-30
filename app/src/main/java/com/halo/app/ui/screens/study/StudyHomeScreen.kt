package com.halo.app.ui.screens.study

import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.zone5.Zone5InstrumentHeading

import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import androidx.compose.ui.res.stringResource
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.ui.design.HaloScreenHeader
import com.halo.app.ui.icons.HaloGlyph
import com.halo.sdk.runtime.study.*
import com.halo.app.study.*
import kotlinx.coroutines.flow.collect

/**
 * Study starts from a learning goal, not a file manager.
 * Every step has a visible purpose; material and advanced preferences are optional.
 */
@Composable
fun StudyHomeScreen(
    model: StudyHomeViewModel,
    onResume: (String) -> Unit,
    onReview: (String) -> Unit,
    onNotebook: () -> Unit,
    onStartVoiceMode: () -> Unit = {},
    initialSourceId: String? = null,
    initialGoal: String? = null,
    allowCourseOutline: Boolean = true,
    openPhotoCoach: Boolean = false,
    initialPhotoCoachTicket: String? = null,
    onCoachToStudy: ((String) -> Unit)? = null,
    onExamPlanSaved: ((String, java.time.Instant) -> Unit)? = null,
) {
    val sessions by model.sessions.collectAsStateWithLifecycle()
    val summaries by model.summaries.collectAsStateWithLifecycle()
    val due by model.due.collectAsStateWithLifecycle()
    val dueBySession = due.groupBy { it.sessionId }
    val busy by model.busy.collectAsStateWithLifecycle()
    val notice by model.notice.collectAsStateWithLifecycle()
    val selected by model.selectedIds.collectAsStateWithLifecycle()
    val candidates by model.candidates.collectAsStateWithLifecycle()
    val previews by model.previews.collectAsStateWithLifecycle()
    val reads by model.reads.collectAsStateWithLifecycle()

    val family = Graph.kidsPreferences
    val familyReady by family.loadedState.collectAsStateWithLifecycle()
    val kidsMode by family.enabled.collectAsStateWithLifecycle()
    val pause by Graph.haloPause.state.collectAsStateWithLifecycle()
    val courseCollectionSource = remember(allowCourseOutline) {
        if (allowCourseOutline) observeStudyCollections()
        else kotlinx.coroutines.flow.flowOf(emptyList<HaloStudyCollection>())
    }
    val courseCollections by courseCollectionSource.collectAsStateWithLifecycle(emptyList())
    val canOpenCoach = familyReady && !kidsMode && !pause.paused
    var photoCoachRevision by remember { mutableStateOf<Long?>(null) }
    var examPlanRevision by remember { mutableStateOf<Long?>(null) }
    var routeUsed by rememberSaveable(openPhotoCoach, initialPhotoCoachTicket) { mutableStateOf(false) }
    var reviewedPhotoTicket by remember { mutableStateOf<String?>(null) }
    fun openCoach() {
        if (!Graph.isHaloPaused()) photoCoachRevision = runCatching { family.adultActionRevision() }.getOrNull()
    }
    LaunchedEffect(canOpenCoach, openPhotoCoach, initialPhotoCoachTicket) {
        if (!canOpenCoach) { photoCoachRevision = null; reviewedPhotoTicket = null; examPlanRevision = null }
        else if ((openPhotoCoach || initialPhotoCoachTicket != null) && !routeUsed) {
            openCoach()
            routeUsed = photoCoachRevision != null
            if (routeUsed) reviewedPhotoTicket = initialPhotoCoachTicket
        }
    }
    val planAuthority = examPlanRevision
    val canPlanExam = canOpenCoach && onExamPlanSaved != null
    val openExamPlan = { examPlanRevision = runCatching { family.adultActionRevision() }.getOrNull() }
    if (canPlanExam && planAuthority != null) StudyExamPlanSheet(
        courses = courseCollections,
        authority = { family.requireAdultAction(planAuthority); Graph.haloPause.requireActive() },
        onDismiss = { examPlanRevision = null }, onSaved = { id, start -> examPlanRevision = null; onExamPlanSaved?.invoke(id, start) },
    )
    val coachAuthority = photoCoachRevision
    if (coachAuthority != null && canOpenCoach) {
        val requireAuthority = { family.requireAdultAction(coachAuthority); Graph.haloPause.requireActive() }
        val fallbackTitle = uiText("Study from a note")
        val reviewedSourceTitle = stringResource(R.string.halo11_coach_reviewed_source)
        val targets = sessions.asSequence()
            .filter { it.learnerLevel == StudyLearnerLevel.ADULT && it.lifecycle == StudySessionLifecycle.ACTIVE }
            .take(12).map { CoachLessonTarget(it.id, it.goal?.takeIf(String::isNotBlank) ?: fallbackTitle, it.updatedAtEpochMs) }
            .toList()
        val prepareStudyText: (suspend (String) -> Unit)? = if (onCoachToStudy == null) null else { text ->
            requireAuthority()
            val note = Graph.notebookRepository.createNote(title = reviewedSourceTitle,
                body = text.trim().also { require(it.isNotEmpty() && it.length <= 12000) })
            requireAuthority()
            photoCoachRevision = null
            reviewedPhotoTicket = null
            onCoachToStudy(note.id)
        }
        var planning by remember(coachAuthority) { mutableStateOf(false) }
        if (planning && canPlanExam) StudyExamPlanSheet(courses = courseCollections,
            initialTitle = stringResource(R.string.editor_coach_schedule), authority = requireAuthority,
            onDismiss = { planning = false }, onSaved = { id, start ->
                planning = false
                reviewedPhotoTicket = null
                photoCoachRevision = null
                onExamPlanSaved?.invoke(id, start)
            })
        LocalPhotoCoachSheet(child = false, allowed = { runCatching(requireAuthority).isSuccess },
            onDismiss = { photoCoachRevision = null; reviewedPhotoTicket = null }, targets = targets,
            reviewedPhotoTicket = reviewedPhotoTicket, onReviewedPhotoConsumed = { reviewedPhotoTicket = null },
            onStudyText = prepareStudyText, onPlan = if (canPlanExam) ({ planning = true }) else null,
            keepCard = { lesson, question, answer ->
                model.keepPhotoCoachCard(lesson, question, answer, requireAuthority)
            })
    }

    var picker by remember { mutableStateOf(false) }
    var setupStep by rememberSaveable { mutableIntStateOf(0) }
    // A source/passage arriving from Notebook or capture enters the wizard,
    // not the existing-lesson home. Model selection is populated by the host.
    var newLesson by rememberSaveable(initialSourceId, initialGoal) {
        mutableStateOf(initialSourceId != null || initialGoal != null)
    }
    val resumeLesson by rememberUpdatedState(onResume)
    LaunchedEffect(model) {
        model.navigation.collect { id ->
            // Creation completed: Back from the saved lesson returns to the library.
            newLesson = false
            model.resetDraft()
            resumeLesson(id)
        }
    }
    var topic by rememberSaveable(initialSourceId, initialGoal) {
        mutableStateOf(initialGoal.orEmpty().take(400))
    }
    var assignment by rememberSaveable { mutableStateOf("") }
    var language by rememberSaveable { mutableStateOf("") }
    var strongest by rememberSaveable { mutableStateOf("") }
    var optionsExpanded by rememberSaveable { mutableStateOf(false) }
    var materialOptionsExpanded by rememberSaveable { mutableStateOf(false) }
    var showAllSessions by rememberSaveable { mutableStateOf(false) }
    var findingLesson by rememberSaveable { mutableStateOf(false) }
    val finderVisible = findingLesson && !newLesson && sessions.isNotEmpty() && reads.libraryReady
    if (finderVisible) {
        val fallback = stringResource(R.string.learnhub_lesson_missing)
        val dueReady = "due" !in reads.loading && "due" !in reads.failed
        val choices = sessions.map { lesson ->
            LessonChoice(lesson.id, lesson.goal?.takeIf(String::isNotBlank) ?: fallback,
                lesson.sourceObjectIds.size, summaries[lesson.id]?.cards, dueBySession[lesson.id].orEmpty().size)
        }
        StudyFinderSheet(choices, dueReady, busy, close = { findingLesson = false },
            resume = { id -> findingLesson = false; onResume(id) },
            review = { id -> findingLesson = false; onReview(id) })
    }
    var showCourseOutline by rememberSaveable { mutableStateOf(false) }
    if (allowCourseOutline && showCourseOutline) {
        val course by model.courseOutline.collectAsStateWithLifecycle(initialValue = StudyCourseRead.Loading)
        val saving by model.savingCourse.collectAsStateWithLifecycle()
        StudyCourseOutlineSheet(course, activeId = null, busy = saving,
            onOpen = { id -> showCourseOutline = false; onResume(id) },
            onMove = model::moveCourseLesson, onDismiss = { showCourseOutline = false })
    }
    var showAllDue by rememberSaveable { mutableStateOf(false) }
    // These choices are part of the learner's unfinished setup. Rotation and
    // background recreation must not silently reset age/style/source policy.
    var level by rememberSaveable { mutableStateOf(StudyLearnerLevel.ADULT) }
    var style by rememberSaveable { mutableStateOf(StudySupportStyle.GUIDED) }
    var policy by rememberSaveable { mutableStateOf(StudyKnowledgePolicy.SOURCE_ONLY) }
    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        uri -> uri?.let(model::importMaterial)
    }
    if (picker && ("candidates" in reads.loading || "candidates" in reads.failed)) {
        com.halo.app.ui.components.HaloAlertDialog(onDismissRequest = { picker = false },
            title = { Text(uiText("Material")) },
            text = { Text(stringResource(if ("candidates" in reads.failed) R.string.study_read_failed else R.string.study_read_loading)) },
            confirmButton = { TextButton(onClick = { model.retryReads() }, enabled = "candidates" !in reads.loading) { Text(uiText("Retry")) } },
            dismissButton = { TextButton(onClick = { picker = false }) { Text(uiText("Close")) } })
    } else if (picker) {
        com.halo.app.ui.workspace.WorkspaceObjectPicker(
            candidates.filter { it.id.value !in selected },
            onPick = { model.select(it.id.value); picker = false },
            onDismiss = { picker = false },
        )
    }
    fun startLessonSetup(firstStep: Int) {
        model.resetDraft()
        findingLesson = false
        topic = ""
        assignment = ""
        language = ""
        strongest = ""
        level = StudyLearnerLevel.ADULT
        style = StudySupportStyle.GUIDED
        policy = StudyKnowledgePolicy.SOURCE_ONLY
        setupStep = firstStep
        newLesson = true
    }
    val startNewLesson: () -> Unit = { startLessonSetup(0) }
    val startWithMaterial: () -> Unit = { startLessonSetup(1) }
    val hasLearningInput = topic.isNotBlank() || selected.isNotEmpty()
    val setupActive = newLesson
    val setupLabels = listOf("Goal", "Material", "Style", "Options")
    val startLesson = {
        model.start(topic, language, assignment, strongest, level, style,
            studyKnowledgePolicyForSources(selected.isNotEmpty(), policy))
    }
    val returnFromSetup: () -> Unit = {
        when {
            busy -> model.cancelStart()
            setupStep > 0 -> setupStep--
            else -> {
                model.cancelStart()
                newLesson = false
            }
        }
    }
    // S01/S02: system Back mirrors the visible wizard Back. Leaving the
    // first step cancels only unfinished setup; a saved lesson is untouched.
    BackHandler(enabled = setupActive, onBack = returnFromSetup)
    val shellOwnsOrb = com.halo.app.ui.presence.LocalShellHaloOrb.current
    val setupHelp = stringResource(when (setupStep) {
        0 -> R.string.zone5_help_study_goal; 1 -> R.string.zone5_help_study_material
        2 -> R.string.zone5_help_study_style; else -> R.string.zone5_help_study_start
    })
    val materialReady = reads.materialReady && selected.all { id -> previews.any {
        it.objectId == id && it !is ResolvedStudySource.Unsupported && it.revision != null
    } }
    val canContinueSetup = studySetupCanContinue(setupStep, hasLearningInput, busy) &&
        (setupStep < 3 || materialReady)
    val continueSetup: () -> Unit = { if (setupStep < 3) setupStep++ else startLesson() }
    val pageOwner = ShellPageOwner("study", sourceIdentity = "home:$setupActive:$setupStep:${selected.hashCode()}:${previews.hashCode()}:$busy",
        canonicalToolIds = if (canPlanExam) listOf("halo_study_sessions", "halo_organizer_create", "halo_organizer_occurrence", "halo_planner_reschedule")
            else listOf("halo_study_sessions"),
        helpDescription = stringResource(R.string.zone5_help_study),
        guidanceBlocked = busy || picker || optionsExpanded || planAuthority != null || finderVisible,
        completedGuideIds = if (sessions.isNotEmpty()) setOf("study-new.v1", "study-material.v1") else emptySet(),
        defaultDisabledActionReason = stringResource(R.string.action_wait),
        disabledActionReasons = mapOf("page.study.next" to when {
            busy -> stringResource(R.string.action_wait)
            setupStep == 3 && !materialReady -> stringResource(studyMaterialUnavailableMessage(reads))
            else -> setupHelp
        }),
        helpSteps = if (setupActive) listOf(com.halo.app.ui.presence.ShellGuideStep("study-setup-$setupStep.v1", "page.study.next", setupHelp))
            else listOf(com.halo.app.ui.presence.ShellGuideStep("study-new.v1", "page.study.new", stringResource(R.string.zone5_guide_study), sessions.isNotEmpty())),
        nextStep = when {
            !setupActive && !busy && reads.libraryReady && sessions.isEmpty() -> com.halo.app.ui.presence.ShellNextStep("study-new.v1", "page.study.new", stringResource(R.string.zone5_guide_study))
            setupActive && setupStep == 1 && selected.isEmpty() && !busy && !picker -> com.halo.app.ui.presence.ShellNextStep("study-material.v1", "page.study.material", stringResource(R.string.zone5_guide_material))
            else -> null
        })
    BindShellPageActions(pageOwner, buildList {
        if (!setupActive) {
            add(ShellPageAction("page.study.new", "Learn a topic", HaloGlyph.QUESTION, !busy) { startNewLesson() })
            add(ShellPageAction("page.study.homework", "My homework or notes", HaloGlyph.FILE, !busy) { startWithMaterial() })
            if (canPlanExam) add(ShellPageAction("page.study.exam_plan", stringResource(R.string.study_exam_plan),
                HaloGlyph.CALENDAR, !busy, openExamPlan))
        }
        if (setupActive) add(ShellPageAction("page.study.next", if (setupStep < 3) "Continue" else "Start lesson", HaloGlyph.NEXT, canContinueSetup, continueSetup))
        if (setupActive && setupStep == 1) add(ShellPageAction("page.study.material", "Material", HaloGlyph.FILE, !busy) { picker = true })
        if (setupActive && setupStep == 3) add(ShellPageAction("page.study.options", "Age, language & learning options", HaloGlyph.SETTINGS,
            !busy) { optionsExpanded = !optionsExpanded })
    })

    if (shellOwnsOrb) com.halo.app.ui.presence.BindShellUtilityBand(pageOwner) {
        com.halo.app.ui.screens.notebook.ToolZoneHeader(
            if (setupActive) uiText("New lesson") else stringResource(R.string.zone5_tool_study),
            onBack = if (setupActive) returnFromSetup else onNotebook) {
            if (setupActive) Text(uiText("Step %1\$d of 4 · %2\$s", setupStep + 1,
                uiText(setupLabels[setupStep.coerceIn(0, 3)])),
                modifier = Modifier.widthIn(max = 180.dp), style = MaterialTheme.typography.labelSmall,
                maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxSize().then(if (shellOwnsOrb) Modifier else Modifier.imePadding())) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (shellOwnsOrb) item("study-heading") {
                Zone5InstrumentHeading(uiText("Study"), "tool_study",
                    document = if (setupActive) uiText(setupLabels[setupStep.coerceIn(0, 3)]) else null,
                    state = if (setupActive) uiText("Step %1\$d of 4 · %2\$s", setupStep + 1,
                        uiText(setupLabels[setupStep.coerceIn(0, 3)])) else null)
            }
            if (!shellOwnsOrb) item(key = "header") {
                HaloScreenHeader(
                    title = uiText(if (setupActive) "New lesson" else "Study"),
                    subtitle = if (setupActive)
                        uiText("Step %1\$d of 4 · %2\$s", setupStep + 1,
                            uiText(setupLabels[setupStep.coerceIn(0, 3)]))
                    else null,
                    navigation = if (setupActive) {
                        returnFromSetup
                    } else { onNotebook },
                    primaryAction = if (!setupActive && !com.halo.app.ui.presence.LocalShellHaloOrb.current) com.halo.app.ui.design.HaloHeaderAction(
                        uiText("Start Voice Mode"), onStartVoiceMode) else null,
                    glyph = null,
                    trailing = {
                        if (setupActive && setupStep == 3) StudySetupOverflow(optionsExpanded, !busy) {
                            optionsExpanded = !optionsExpanded
                        }
                    },
                )
            }

            val relevantReads = if (setupActive) setOf("preview", "candidates") else setOf("sessions", "summaries", "due")
            if (reads.loading.any { it in relevantReads }) item("study-loading") {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(stringResource(R.string.study_read_loading))
            }
            if (reads.failed.any { it in relevantReads } || reads.selectionRestoreFailed) item("study-read-error") {
                Text(stringResource(if (reads.selectionRestoreFailed) R.string.study_selection_restore_failed else R.string.study_read_failed),
                    color = MaterialTheme.colorScheme.error)
                if (reads.selectionRestoreFailed) TextButton(onClick = startNewLesson, enabled = !busy) { Text(uiText("New lesson")) }
                else TextButton(onClick = model::retryReads, enabled = !busy) { Text(uiText("Retry")) }
            }
            if (!setupActive && reads.libraryReady && sessions.isNotEmpty()) item("find-lesson") {
                OutlinedButton(onClick = { findingLesson = true }, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    com.halo.app.ui.icons.HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.learnhub_lesson_open, sessions.size))
                }
            }
            if (allowCourseOutline && !newLesson && courseCollections.isNotEmpty()) {
                item("study-collections-title") {
                    Text(stringResource(R.string.halo11_study_collections), style = MaterialTheme.typography.titleMedium)
                }
                items(courseCollections.take(8), key = { "study-course:${it.id}" }) { course ->
                    val next = course.lessons.firstOrNull { it.lifecycle == StudySessionLifecycle.ACTIVE } ?: course.lessons.last()
                    StudyResumeCard(course.title, next.goal?.takeIf(String::isNotBlank) ?: uiText("Study from a note")) {
                        if (!busy && !family.enabled.value) onResume(next.id)
                    }
                }
            }
            if (due.isNotEmpty() && !newLesson) item(key = "review_due") {
                if (dueBySession.size == 1) {
                    StudyReviewEntry(due.size, enabled = !busy,
                        onStart = { onReview(due.first().sessionId) })
                } else {
                    Text(uiText("Keep practising"), style = MaterialTheme.typography.titleMedium)
                    Text(uiText("Choose a lesson to review"), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val groups = if (showAllDue) dueBySession.entries.toList() else dueBySession.entries.take(3)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        groups.forEach { (sessionId, cards) ->
                            StudyResumeCard(
                                sessions.firstOrNull { it.id == sessionId }?.goal
                                    ?.takeIf { it.isNotBlank() } ?: uiText("Study from a note"),
                                uiText("Ready to review: %1\$d", cards.size),
                            ) { if (!busy) onReview(sessionId) }
                        }
                        if (dueBySession.size > 3) TextButton(onClick = { showAllDue = !showAllDue }) {
                            Text(uiText(if (showAllDue) "Show fewer lessons" else "Show all lessons"))
                        }
                    }
                }
            }

            if (!setupActive && reads.libraryReady) item(key = "choose-lesson") {
                if (canOpenCoach) FilledTonalButton(onClick = ::openCoach, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(stringResource(R.string.halo11_coach_entry))
                }
                if (allowCourseOutline) TextButton(onClick = { showCourseOutline = true }, enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Course outline")) }
                if (canPlanExam) OutlinedButton(onClick = openExamPlan, enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.study_exam_plan))
                }
                StudyChooseLesson(!busy, onTopic = startNewLesson, onMaterial = startWithMaterial)
            }

            if (sessions.isNotEmpty() && !newLesson) {
                item(key = "resume_title") {
                    Text(uiText("Pick up where you left off").uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp,
                            fontWeight = FontWeight.Bold, letterSpacing = 1.54.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp))
                }
                items(if (showAllSessions) sessions else sessions.take(2), key = { "session:${it.id}" }) { session ->
                    val summary = summaries[session.id]
                    StudyResumeCard(
                        title = session.goal?.takeIf { it.isNotBlank() } ?: uiText("Study from a note"),
                        subtitle = summary?.learningStage?.let { stage ->
                            learnPathLabel(stage, finished = session.lifecycle == StudySessionLifecycle.COMPLETED)
                        } ?: uiText("Continue learning"),
                        onContinue = { onResume(session.id) },
                    )
                }

                if (sessions.size > 2) item(key = "all_sessions") {
                    TextButton(onClick = { showAllSessions = !showAllSessions }) {
                        Text(uiText(if (showAllSessions) "Show fewer lessons" else "Show all lessons"))
                    }
                }
            }

            item(key = "new_lesson_entry") {
                if (setupActive) Column(
                    Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StudySetupProgress(
                        currentStep = setupStep,
                        hasLearningInput = hasLearningInput,
                        busy = busy,
                        onSelectStep = { setupStep = it }
                    )
                }
            }
            if ((setupActive) && setupStep == 0) {
            item(key = "new_lesson") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(uiText("Start a new lesson"), style = MaterialTheme.typography.titleLarge)
                    Text(uiText("halo guides you through understanding, trying, and reviewing. Your answers lead the lesson."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StudyHomeStep(1, "Your learning goal") {
                        HaloTextField(
                            value = topic,
                            onValueChange = { topic = it.take(400) },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 2,
                            label = { Text(uiText("What would you like to learn?")) },
                            placeholder = { Text(uiText("A topic, a question, or an exercise...")) },
                            supportingText = {
                                Column {
                                    Text(uiText("For example, explain fractions, practise spelling, or solve a problem together."))
                                    Text(stringResource(R.string.brand_study_material_first))
                                }
                            },
                            enabled = !busy, kind = VoiceFieldKind.TEXT, maxChars = 400)
                    }
                }
            }

            }
            if ((setupActive) && setupStep == 1) {
            item(key = "material") {
                StudyHomeStep(2, "What should I learn from?", bare = true) {
                    Text(uiText("You can start with just a topic. Add a file or note if you want to work from your own material."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        // The OCR action opens the existing local extraction-and-review workflow;
                        // it does not claim to launch the camera directly.
                        com.halo.app.study.ExtractionImportButton(
                            com.halo.app.di.ManualDependencyGraph.extractionReview,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                            title = "Read a photo or page",
                            subtitle = "Choose a saved photo or document. Text is read on this phone.",
                            enabled = !busy,
                        )
                        StudyMaterialOption(
                            "From your Notebook", "Notes, canvases and chats", HaloGlyph.STORAGE,
                            enabled = !busy && selected.size < StudySourceLimits.MAX_SOURCES,
                        ) { picker = true }
                        StudyReadingOption(model, topic, child = false,
                            enabled = !busy && selected.size < StudySourceLimits.MAX_SOURCES)
                        StudyMaterialOption(
                            "Add a file", "PDF, document or image", HaloGlyph.FILE,
                            enabled = !busy && selected.size < StudySourceLimits.MAX_SOURCES,
                        ) {
                            importFile.launch(arrayOf("text/*", "application/json", "image/*",
                                "application/pdf", StudyTextExtractor.DOCX))
                        }
                        StudyMaterialOption(
                            "Change age, languages and learning style",
                            "Choose learning preferences", HaloGlyph.SETTINGS,
                            enabled = !busy, selected = materialOptionsExpanded,
                        ) { materialOptionsExpanded = !materialOptionsExpanded }
                        if (materialOptionsExpanded) {
                            Surface(shape = com.halo.app.ui.design.HaloShapes.card,
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
                                Column(Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    StudyLearningSetup(level, style, policy,
                                        onChange = { l, s, p -> level = l; style = s; policy = p },
                                        showKnowledgePolicy = selected.isNotEmpty())
                                    HaloTextField(assignment, { assignment = it.take(80) },
                                        label = { Text(uiText("Material language (optional)")) },
                                        modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.SHORT, maxChars = 80)
                                    HaloTextField(language, { language = it.take(80) },
                                        label = { Text(uiText("Explain in this language (blank = app language)")) },
                                        modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.SHORT, maxChars = 80)
                                    HaloTextField(strongest, { strongest = it.take(80) },
                                        label = { Text(uiText("Language I know best (optional)")) },
                                        modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.SHORT, maxChars = 80)
                                }
                            }
                        }
                    }
                    selected.forEach { id ->
                        val source = previews.firstOrNull { it.objectId == id }
                        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = com.halo.app.ui.design.HaloShapes.control, modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(source?.title ?: if ("preview" in reads.failed) stringResource(R.string.study_read_failed) else uiText("Loading material…"), style = MaterialTheme.typography.titleSmall)
                                    Text(when (source) {
                                        is ResolvedStudySource.Text -> if (source.coverage == SourceCoverage.FULL) uiText("Text ready") else uiText("Part of the text is ready")
                                        is ResolvedStudySource.Pdf -> stringResource(R.string.link53_pdf_selected)
                                        is ResolvedStudySource.Visual -> stringResource(R.string.link53_photo_selected)
                                        is ResolvedStudySource.Unsupported -> when (source.reason) {
                                            "Source changed. Select it again." -> stringResource(R.string.link53_source_changed)
                                            "Keep a local copy in Workspace before attaching this image" -> stringResource(R.string.link53_keep_copy)
                                            else -> uiText(source.reason)
                                        }
                                        null -> if ("preview" in reads.failed) stringResource(R.string.study_read_retry_material) else uiText("Checking access")
                                    }, style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { model.remove(id) }, enabled = !busy) { Text(uiText("Remove")) }
                            }
                        }
                    }
                }
            }

            }
            if ((setupActive) && setupStep == 2) {
            item(key = "learning_style") {
                StudyHomeStep(3, "How should halo help?") {
                    Text(uiText("Choose a learning style. You can change this during the lesson."),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    StudySupportStyle.entries.forEach { choice ->
                        StudySupportOption(
                            choice = choice,
                            selected = style == choice,
                            enabled = !busy,
                            onClick = { style = choice },
                        )
                    }
                }
            }
            }
            if ((setupActive) && setupStep == 3) {
            item(key = "learning_options") {
                StudyHomeStep(4, "Learning options") {
                    com.halo.app.ui.components.PrivacyModeControl(detail = true)
                    if (optionsExpanded) {
                        StudyLearningSetup(
                            level, style, policy,
                            onChange = { l, s, p -> level = l; style = s; policy = p },
                            showStyle = false, showKnowledgePolicy = selected.isNotEmpty(),
                        )
                        HaloTextField(assignment, { assignment = it.take(80) },
                            label = { Text(uiText("Material language (optional)")) }, modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.SHORT, maxChars = 80)
                        HaloTextField(language, { language = it.take(80) },
                            label = { Text(uiText("Explain in this language (blank = app language)")) },
                            modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.SHORT, maxChars = 80)
                        HaloTextField(strongest, { strongest = it.take(80) },
                            label = { Text(uiText("Language I know best (optional)")) },
                            modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.SHORT, maxChars = 80)
                    } else {
                        Text(uiText("Explanation level: %1\$s. Change it in Learning setup.", uiText(level.friendlyLabel())),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(
                        uiText(if (selected.isEmpty())
                            "No material attached. halo will use general knowledge."
                        else "Selected material will follow your chosen source policy."),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    notice?.let { Text(when (it) {
                        StudyHomeViewModel.MATERIAL_LOADING -> stringResource(R.string.action_loading)
                        StudyHomeViewModel.MATERIAL_NOT_READY -> stringResource(R.string.study_read_retry_material)
                        com.halo.app.study.StudyUnavailableReason.SOURCE_CHANGED.explanation -> stringResource(R.string.link53_source_changed)
                        else -> uiText(it)
                    }, color = MaterialTheme.colorScheme.error) }
                }
            }

            }

        }
        if (setupActive) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (!hasLearningInput && !busy) {
                Text(
                    stringResource(if (setupStep == 0) R.string.brand_study_goal_or_material
                        else R.string.brand_study_missing_input),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (setupStep > 0) TextButton(onClick = { setupStep-- }, enabled = !busy) { Text(uiText("Back")) }
            StudyFocusAction(
                text = if (busy) "Starting..." else if (setupStep < 3) "Continue setup" else "Start lesson",
                glyph = HaloGlyph.PLAY,
                enabled = canContinueSetup,
                onClick = continueSetup,
                modifier = Modifier.fillMaxWidth(),
                active = canContinueSetup,
                guide = due.isEmpty() || newLesson,
            )
            if (setupStep == 0 && topic.isNotBlank() && selected.isEmpty()) {
                TextButton(onClick = startLesson, enabled = materialReady && !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(uiText("Start with this topic"))
                }
            }
            if (setupStep == 1 && topic.isNotBlank() && selected.isEmpty()) {
                TextButton(
                    onClick = { setupStep = 2 },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(uiText("Skip for now")) }
                Text(uiText("No material attached. halo will use general knowledge."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        }
        }
    }
}

@Composable
private fun StudyHomeStep(
    number: Int, title: String, bare: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The material options are standalone cards in Round 2 p.39. Other
        // setup steps still use a contained editor to preserve input affordance.
        Text(uiText(title), style = MaterialTheme.typography.titleLarge)
        if (bare) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content)
        } else {
            Surface(shape = com.halo.app.ui.design.HaloShapes.card,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                    content = content)
            }
        }
    }
}

/**
 * Goal and material are alternative starting inputs: an empty goal may advance to
 * the material picker, but it cannot jump past that step or start an empty lesson.
 */
internal fun studySetupCanContinue(step: Int, hasLearningInput: Boolean, busy: Boolean): Boolean =
    step in 0..3 && !busy && (step == 0 || hasLearningInput)

/** Prevent the horizontal stepper from bypassing source/goal validation. */
internal fun studySetupCanOpenStep(
    currentStep: Int,
    requestedStep: Int,
    hasLearningInput: Boolean,
    busy: Boolean,
): Boolean = !busy && requestedStep in 0..3 && (
    requestedStep <= currentStep ||
        (requestedStep == currentStep + 1 && studySetupCanContinue(currentStep, hasLearningInput, false))
    )

/**
 * No selected source can support SOURCE_ONLY. Show and execute the same policy;
 * never imply that general-knowledge answers were grounded in an imported file.
 */
internal fun studyKnowledgePolicyForSources(
    hasSource: Boolean,
    preferred: StudyKnowledgePolicy,
): StudyKnowledgePolicy =
    if (hasSource) preferred else StudyKnowledgePolicy.SOURCE_PLUS_GENERAL

/** Round 2 p.39: thin 4-segment meter with full 48dp hit targets.
 * Advancing the step is still controlled by studySetupCanOpenStep, so tapping
 * ahead cannot bypass a missing learning goal or material source.
 */
@Composable
internal fun StudySetupProgress(
    currentStep: Int,
    hasLearningInput: Boolean,
    busy: Boolean,
    onSelectStep: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        listOf("Goal", "Material", "Style", "Options").forEachIndexed { index, title ->
            val completedOrCurrent = index <= currentStep
            val stepDescription = uiText(title)
            Surface(
                onClick = { onSelectStep(index) },
                enabled = studySetupCanOpenStep(currentStep, index, hasLearningInput, busy),
                color = androidx.compose.ui.graphics.Color.Transparent,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .semantics { contentDescription = stepDescription },
            ) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.fillMaxWidth().height(4.dp)
                            .background(
                                if (completedOrCurrent) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                RoundedCornerShape(4.dp),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
internal fun StudyMaterialOption(
    title: String,
    subtitle: String,
    glyph: HaloGlyph,
    enabled: Boolean = true,
    selected: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(onClick = onClick, enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.22f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.outlineVariant)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    com.halo.app.ui.icons.HaloIcon(glyph, null, Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.primary)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(uiText(title), style = MaterialTheme.typography.titleSmall)
                Text(uiText(subtitle), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HaloIcon(R.drawable.ic_halo_action_forward,
                contentDescription = null, modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Brand Book Round 2: the selected learning approach is an accent-outlined card,
 * not an error/permission colour. Selection changes only the learner preference.
 */
@Composable
internal fun StudySupportOption(
    choice: StudySupportStyle,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val label = when (choice) {
        StudySupportStyle.GUIDED -> "Guide me"
        StudySupportStyle.PRACTICE -> "Let me practise"
        StudySupportStyle.EXPLAIN -> "Explain it"
    }
    val description = when (choice) {
        StudySupportStyle.GUIDED -> "halo gives hints in small steps. You keep trying."
        StudySupportStyle.PRACTICE -> "You answer first, then review what needs work."
        StudySupportStyle.EXPLAIN -> "halo explains the idea, then checks your understanding."
    }
    val icon = when (choice) {
        StudySupportStyle.GUIDED -> R.drawable.halo_ic_guide_me
        StudySupportStyle.PRACTICE -> R.drawable.halo_ic_practise
        StudySupportStyle.EXPLAIN -> R.drawable.halo_ic_explain
    }
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = if (selected) colors.primaryContainer.copy(alpha = .22f)
            else colors.surfaceContainerLow,
        border = BorderStroke(if (selected) 2.dp else 1.dp,
            if (selected) colors.primary else colors.outlineVariant),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = com.halo.app.ui.design.HaloShapes.control,
                color = colors.primaryContainer.copy(alpha = .35f)) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    HaloIcon(icon, contentDescription = null,
                        modifier = Modifier.size(24.dp), tint = colors.primary)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(uiText(label), style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface)
                Text(uiText(description), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
            }
            if (selected) {
                HaloIcon(R.drawable.halo_ic_check,
                    contentDescription = uiText("Selected"),
                    modifier = Modifier.size(22.dp), tint = colors.primary)
            }
        }
    }
}

/** Shared unavailable explanation follows the recovery actually offered by the setup owner. */
internal fun studyMaterialUnavailableMessage(reads: StudyHomeReadState): Int = when {
    reads.selectionRestoreFailed -> R.string.study_selection_restore_failed
    "preview" in reads.loading -> R.string.study_read_loading
    "preview" in reads.failed -> R.string.study_read_retry_material
    else -> R.string.study_material_changed
}
