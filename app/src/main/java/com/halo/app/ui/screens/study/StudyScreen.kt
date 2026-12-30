package com.halo.app.ui.screens.study

import com.halo.app.R
import com.halo.app.ui.instruments.asInstrumentCsvCell

import kotlinx.coroutines.launch

import kotlin.math.roundToInt

import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.zone5.Zone5InstrumentHeading
import androidx.compose.ui.res.stringResource
import com.halo.app.ui.zone5.Zone5ActionButton

import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloActionButton
import com.halo.app.ui.components.HaloVoiceTextActions
import com.halo.app.ui.components.HaloActionStyle

import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import com.halo.app.study.ResolvedStudySource
import com.halo.sdk.runtime.study.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.runtime.key
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import com.halo.app.data.study.StudyCitation
import com.halo.app.data.study.StudyPracticeItem
import com.halo.app.data.study.StudyVerdict
import com.halo.app.study.MasteryCardCurve
import com.halo.app.study.SourceCoverage
import com.halo.app.study.StudyMasterySnapshot
import com.halo.app.study.StudyMasteryModel
import com.halo.app.study.StudyReviewIntensity
import com.halo.app.study.StudySourceReference
import com.halo.app.ui.design.HaloScreenHeader
import com.halo.app.ui.design.HaloSpacing
import com.halo.app.ui.presence.HaloSignalGlyph
import com.halo.app.ui.presence.HaloSignalKind
import com.halo.sdk.runtime.study.TutorStage
import com.halo.sdk.runtime.study.StudySessionLifecycle
import com.halo.app.ui.fx.HaloFxAnimation
import com.halo.app.ui.fx.HaloFxMoment
import kotlinx.coroutines.delay

private val practiceDraftCountNotice = Regex("""([1-5]) drafts created\. Review and Keep each card before scheduling\.""")
private val studyParagraphBreak = Regex("""\r?\n[^\S\r\n]*\r?\n""")

/** Bloom requires a genuinely observed change to a durably completed lesson. */
internal fun shouldCelebrateStudyCompletion(
    previous: StudySessionLifecycle?,
    current: StudySessionLifecycle?,
): Boolean = previous == StudySessionLifecycle.ACTIVE &&
    current == StudySessionLifecycle.COMPLETED

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StudyScreen(viewModel: StudyViewModel, onOpenSource: (String) -> Unit = {}, startInReview: Boolean = false, onConfigureVision: () -> Unit = {}, onStartVoiceMode: () -> Unit = {},
    activeTools: com.halo.app.study.ActiveStudyToolsOwner? = null,
    presentationStorage: com.halo.sdk.runtime.Storage? = null,
    onConfigureReadingVoice: (() -> Unit)? = null,
    onOpenCourseLesson: ((String) -> Unit)? = null,
    startingCardId: String? = null,
    rehearsalFamily: com.halo.app.ui.screens.kids.KidsPreferences? = null,
    onExamPlanSaved: ((String, java.time.Instant) -> Unit)? = null,
    onBack: () -> Unit) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var presentation by remember(presentationStorage) { mutableStateOf(StudyPresentation.load(presentationStorage)) }
    val attemptStarter = uiText("I think the answer is... because...")
    val questionStarter = uiText("Can you explain this with an example?")
    var showMenu by remember { mutableStateOf(false) }
    val lessonScroll = rememberScrollState()
    val practiceScroll = rememberScrollState()
    var listenMode by rememberSaveable { mutableStateOf(false) }
    var listened by rememberSaveable { mutableStateOf<String?>(null) }
    if (listenMode) StudyListenMode(state, viewModel, listened, { listened = it }) { listenMode = false }
    var deck by rememberSaveable { mutableStateOf<StudyDeckPanel?>(null) }
    var ladder by rememberSaveable { mutableStateOf(false) }
    var materialFocus by rememberSaveable { mutableStateOf<String?>(null) }
    var examAuthority by remember { mutableStateOf<Long?>(null) }
    val adultLesson = if (rehearsalFamily != null) {
        val ready by rehearsalFamily.loadedState.collectAsStateWithLifecycle()
        val kids by rehearsalFamily.enabled.collectAsStateWithLifecycle()
        ready && !kids && state.session?.learnerLevel == com.halo.sdk.runtime.study.StudyLearnerLevel.ADULT
    } else false
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var detailsTab by rememberSaveable { mutableStateOf("Material") }
    var confirmDelete by remember { mutableStateOf(false) }
    var showCards by rememberSaveable { mutableStateOf(false) }
    var showSaveCard by remember { mutableStateOf(false) }
    var showComposer by rememberSaveable { mutableStateOf(false) }
    var showPresentation by rememberSaveable { mutableStateOf(false) }
    var showCourseOutline by rememberSaveable { mutableStateOf(false) }
    var showLinkedCard by rememberSaveable(startingCardId) { mutableStateOf(startingCardId != null) }
    var exportStudyCards by remember { mutableStateOf(false) }
    val acceptedCards = state.practiceItems.filter { it.accepted }
    var showHelp by rememberSaveable(state.session?.id) { mutableStateOf(false) }
    var rehearsalRevision by remember(state.session?.id) { mutableStateOf<Long?>(null) }
    val canRehearse = if (rehearsalFamily == null) false else {
        val kids by rehearsalFamily.enabled.collectAsStateWithLifecycle()
        val ready by rehearsalFamily.loadedState.collectAsStateWithLifecycle()
        ready && !kids && state.sources.any { !it.stale && !it.excerpt.isNullOrBlank() && it.version != null }
    }
    if (canRehearse && rehearsalFamily != null) rehearsalRevision?.let { revision ->
        val context = androidx.compose.ui.platform.LocalContext.current
        StudyRehearsalSheet(state.sources, allowed = {
            runCatching {
                rehearsalFamily.requireAdultAction(revision)
                com.halo.app.privacy.HaloPauseOwner.get(context).requireActive()
            }.isSuccess
        }, onDismiss = { rehearsalRevision = null })
    }
    var cardQuestion by rememberSaveable { mutableStateOf("") }
    var focusedReview by rememberSaveable { mutableStateOf(startInReview) }
    var skippedReviewIds by rememberSaveable { mutableStateOf(listOf<String>()) }
    var practiceOpen by rememberSaveable { mutableStateOf(false) }
    val pageActionsReady = state.session != null && !state.loading && state.unavailable == null &&
        !state.isGenerating && !state.isSubmitting && state.comparingCards.isEmpty()
    if (ladder) StudyHelpOptions(state, viewModel) { ladder = false }
    if (adultLesson && rehearsalFamily != null && onExamPlanSaved != null) examAuthority?.let { revision ->
        LessonExamPlan(state, rehearsalFamily, revision, { examAuthority = null }) { id, start ->
            examAuthority = null
            onExamPlanSaved(id, start)
        }
    }
    deck?.let { panel ->
        StudyDeckReview(viewModel, state, panel, close = { deck = null },
            reviewDue = {
                deck = null
                practiceOpen = false
                skippedReviewIds = emptyList()
                focusedReview = true
            }, sourceDetails = { id ->
                deck = null
                materialFocus = id
                detailsTab = "Material"
                showDetails = true
            }, openPractice = { deck = null; focusedReview = false; practiceOpen = true })
    }
    val exitScope = rememberCoroutineScope()
    val dynamicCardTarget = remember { BringIntoViewRequester() }
    var leaving by remember(viewModel) { mutableStateOf(false) }
    val leaveSafely: () -> Unit = {
        if (!leaving) {
            leaving = true
            exitScope.launch {
                try { if (viewModel.keepBeforeLeaving()) { viewModel.stopReading("Left the Study screen"); onBack() } }
                finally { leaving = false }
            }
        }
    }
    val backFromLesson: () -> Unit = {
        when {
            showComposer -> showComposer = false
            showCourseOutline -> showCourseOutline = false
            showPresentation -> showPresentation = false
            showDetails -> showDetails = false
            showMenu -> showMenu = false
            practiceOpen -> { practiceOpen = false; viewModel.stopReading("Left practice") }
            focusedReview -> { focusedReview = false; skippedReviewIds = emptyList(); viewModel.stopReading("Left review") }
            else -> leaveSafely()
        }
    }
    if (showCourseOutline && onOpenCourseLesson != null) {
        val course by viewModel.courseOutline.collectAsStateWithLifecycle(initialValue = StudyCourseRead.Loading)
        val saving by viewModel.savingCourse.collectAsStateWithLifecycle()
        StudyCourseOutlineSheet(course, state.session?.id, busy = saving || leaving || !pageActionsReady,
            onOpen = { id ->
                if (!leaving) {
                    leaving = true
                    exitScope.launch {
                        try {
                            if (viewModel.keepBeforeLeaving()) {
                                viewModel.stopReading("Left the Study screen")
                                showCourseOutline = false
                                onOpenCourseLesson(id)
                            }
                        } finally {
                            leaving = false
                        }
                    }
                }
            }, onMove = viewModel::moveCourseLesson, onDismiss = { showCourseOutline = false })
    }
    if (showLinkedCard && !state.loading) {
        val card = state.practiceItems.firstOrNull { it.id == startingCardId && it.accepted }
        com.halo.app.ui.presence.LocalizedMaterialBottomSheet(
            onDismissRequest = { showLinkedCard = false },
            sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(com.halo.app.R.string.halo11_library_card), style = MaterialTheme.typography.titleLarge)
                if (card != null && state.unavailable == null) PracticeItemRow(card, state, viewModel)
                else Text(stringResource(com.halo.app.R.string.halo11_library_card_unavailable), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
    val currentTurn = state.turns.lastOrNull { it.exerciseId == state.session?.currentExerciseId && it.failure == null && it.text.isNotBlank() }
    val pictures = presentation.size == StudyPresentationSize.PICTURES
    val inLesson = !focusedReview && !practiceOpen
    var readTurnId by rememberSaveable(state.session?.id) { mutableStateOf<String?>(null) }
    var turnRequestedHere by remember(state.session?.id) { mutableStateOf(false) }
    LaunchedEffect(state.session?.id, currentTurn?.id, state.loading, state.isGenerating, pictures, inLesson, showPresentation) {
        if (state.loading || state.session == null) return@LaunchedEffect
        if (state.isGenerating) {
            readTurnId = currentTurn?.id
            turnRequestedHere = inLesson && !showPresentation
            return@LaunchedEffect
        }
        val turn = currentTurn ?: return@LaunchedEffect
        if (turnRequestedHere) {
            turnRequestedHere = false
            if (pictures && inLesson && !showPresentation && turn.id != readTurnId &&
                state.narrationAvailable && state.reader?.let { it.speaking || it.preparing } != true) {
                viewModel.readTurnAloud(turn)
            }
        }
        readTurnId = turn.id
    }
    val reminderContext = androidx.compose.ui.platform.LocalContext.current
    if (presentationStorage != null) LaunchedEffect(presentation.practiceReminder) {
        StudyPracticeReminder.maintain(reminderContext, presentation.practiceReminder)
    }
    com.halo.app.ui.instruments.HaloInstrumentTextExport("text/csv", "Halo Study cards.csv", "Export Study cards",
        acceptedCards.map { "${it.id}:${it.question.hashCode()}:${it.answer.hashCode()}" },
        content = { "Question,Answer\r\n" + acceptedCards.joinToString("\r\n") {
            "${it.question.asInstrumentCsvCell()},${it.answer.asInstrumentCsvCell()}"
        } }, request = exportStudyCards, onClose = { exportStudyCards = false })
    if (showPresentation) StudyPresentationSheet(
        saved = presentation,
        onApply = { next ->
            runCatching { presentationStorage?.let(next::save) }.isSuccess.also { saved ->
                if (saved) presentation = next
            }
        },
        onDismiss = { showPresentation = false },
        onConfigureReadingVoice = onConfigureReadingVoice?.let { open ->
            { showPresentation = false; viewModel.stopReading("Reading settings opened"); open() }
        },
    )
    val canRead = pageActionsReady && (currentTurn != null || state.sources.any { !it.excerpt.isNullOrBlank() && !it.stale })
    val shellOwnsOrb = com.halo.app.ui.presence.LocalShellHaloOrb.current
    val pageOwner = ShellPageOwner("study", state.session?.id,
        "${state.session?.updatedAtEpochMs}:${state.session?.currentExerciseId}:${state.sources.hashCode()}:$practiceOpen:$focusedReview:${state.reader?.speaking}",
        selectionIds = listOfNotNull(state.session?.currentExerciseId),
        helpDescription = stringResource(com.halo.app.R.string.zone5_help_study),
        helpSteps = listOf(com.halo.app.ui.presence.ShellGuideStep("study-new.v1", "page.study.practice",
            stringResource(com.halo.app.R.string.zone5_guide_study), state.session != null && !state.loading)),
        completedGuideIds = if (state.session != null && !state.loading) setOf("study-new.v1", "study-material.v1") else emptySet(),
        guidanceBlocked = !pageActionsReady || showComposer || showDetails || showMenu || showPresentation || showCourseOutline ||
            confirmDelete || deck != null || listenMode || ladder || examAuthority != null || state.reader?.speaking == true,
        canonicalToolIds = listOf("halo_study_current", "halo_study_state", "halo_study_session_action",
            "halo_study_card_create", "halo_study_card_edit", "halo_study_card_accept", "halo_study_card_review"),
        defaultDisabledActionReason = stringResource(when {
            state.loading -> com.halo.app.R.string.action_loading
            state.session == null || state.unavailable != null -> com.halo.app.R.string.zone5_open_lesson_first
            else -> com.halo.app.R.string.action_wait
        }),
        disabledActionReasons = if (!pageActionsReady) emptyMap() else mapOf(
            "page.study.read" to stringResource(com.halo.app.R.string.zone5_nothing_to_read),
            "page.study.listen" to stringResource(com.halo.app.R.string.zone5_nothing_to_read),
            "page.study.finish" to stringResource(com.halo.app.R.string.action_finished)))
    BindShellPageActions(pageOwner, buildList {
        if (!practiceOpen && !focusedReview) {
            add(ShellPageAction("page.study.details", "Sources", HaloGlyph.FILE, pageActionsReady) { detailsTab = "Material"; showDetails = true })
            add(ShellPageAction("page.study.practice", "Practice", HaloGlyph.QUESTION, pageActionsReady) {
                viewModel.stopReading("Changed Study view")
                focusedReview = false; practiceOpen = true
            })
            if (state.reader?.speaking == true) add(ShellPageAction("page.study.stop-reading", "Stop reading", HaloGlyph.STOP) { viewModel.stopReading() })
            else add(ShellPageAction("page.study.read", "Read aloud", HaloGlyph.SPEAK, canRead) {
                if (currentTurn != null) viewModel.readTurnAloud(currentTurn) else viewModel.readSourceAloud()
            })
        } else add(ShellPageAction("page.study.back-to-lesson", "Back to tutor", HaloGlyph.PREVIOUS, onInvoke = backFromLesson))
        addAll(listOf(
        ShellPageAction("page.study.edit-learning-view", "How you learn", HaloGlyph.SETTINGS, pageActionsReady) { showPresentation = true },
        ShellPageAction("page.study.finish", "Finish lesson", HaloGlyph.SUCCESS, pageActionsReady && !state.isFinished) { viewModel.finishSession() },
        ShellPageAction("page.study.delete", "Delete this session's data", HaloGlyph.TRASH, pageActionsReady) { confirmDelete = true },
        ShellPageAction("page.study.listen", "Listen, then explain", HaloGlyph.SPEAK,
            pageActionsReady && state.sources.any { !it.excerpt.isNullOrBlank() && !it.stale }) { viewModel.listenThenExplain() },
        ShellPageAction("page.study.save-notes", "Save study notes to Workspace", HaloGlyph.NOTE,
            pageActionsReady && !state.savingSummary && !state.loading) { viewModel.saveSummaryToNotebook() },
        ))
    })
    val nextAction = rememberLearningNextAction(state, kids = false,
        blocking = showComposer || showDetails || showMenu || showPresentation || showHelp || confirmDelete || focusedReview || rehearsalRevision != null)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, viewModel, activeTools) {
        var attachment: String? = null
        fun update() {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                if (attachment == null) attachment = activeTools?.attach(viewModel)
            } else { attachment?.let { activeTools?.detach(it) }; attachment = null }
        }
        val observer = LifecycleEventObserver { _, _ -> update() }
        lifecycle.addObserver(observer); update()
        onDispose { lifecycle.removeObserver(observer); attachment?.let { activeTools?.detach(it) } }
    }
    DisposableEffect(lifecycle, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshSources()
            if (event == Lifecycle.Event.ON_PAUSE) viewModel.stopReading("Study no longer visible")
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    // S03/S05: returning from focused review is not leaving the lesson.
    // Otherwise, leaving stops playback while durable session progress remains.
    BackHandler(enabled = true, onBack = backFromLesson)

    LaunchedEffect(state.isGenerating) {
        // Keep the in-flight turn visible; preserve drafts when the request fails.
        if (state.isGenerating) {
            if (showComposer) showComposer = false
            showMenu = false
        }
    }
    if (showComposer && !state.isFinished) {
        ModalBottomSheet(onDismissRequest = { showComposer = false }) {
            Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (state.draft.isBlank()) {
                    Text(uiText("Need a starting point?"),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AssistChip(onClick = { viewModel.setDraft(attemptStarter) },
                            label = { Text(uiText("Share my thinking")) })
                        AssistChip(onClick = { viewModel.setDraft(questionStarter) },
                            label = { Text(uiText("Ask for an example")) })
                    }
                }
                StudyFocusFrame(active = state.draft.isNotBlank() && state.canSubmitAttempt) {
                    AttemptEditor(state, viewModel)
                }
                TextButton(onClick = { showComposer = false }) { Text(uiText("Back to lesson")) }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
    if (confirmDelete) AlertDialog(onDismissRequest = { confirmDelete = false },
        title = { Text(uiText("Delete this session?")) }, text = { Text(uiText("Its attempts and review cards will be removed.")) },
        confirmButton = { TextButton(onClick = { viewModel.deleteAllSessionData(); confirmDelete = false }) { Text(uiText("Delete")) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(uiText("Keep session")) } })
    var findQuery by remember { mutableStateOf("") }
    var sourcePicker by remember { mutableStateOf(false) }
    var removeSource by remember { mutableStateOf<String?>(null) }
    var confirmSourceRestart by rememberSaveable { mutableStateOf(false) }
    val candidates by viewModel.sourceCandidates.collectAsStateWithLifecycle()
    if (sourcePicker) com.halo.app.ui.workspace.WorkspaceObjectPicker(candidates.filter { it.id.value !in state.session?.sourceObjectIds.orEmpty() },
        onPick = { viewModel.changeSources(state.session?.sourceObjectIds.orEmpty() + it.id.value); sourcePicker = false }, onDismiss = { sourcePicker = false })
    removeSource?.let { id -> AlertDialog(onDismissRequest = { removeSource = null }, title = { Text(uiText("Remove active material?")) },
        text = { Text(uiText("Future turns will use the remaining sources. Earlier citations and practice cards keep their original source identity.")) },
        confirmButton = { TextButton({ viewModel.changeSources(state.session?.sourceObjectIds.orEmpty() - id); removeSource = null }) { Text(uiText("Remove")) } },
        dismissButton = { TextButton({ removeSource = null }) { Text(uiText("Keep")) } }) }
    if (confirmSourceRestart) AlertDialog(
        onDismissRequest = { confirmSourceRestart = false },
        title = { Text(uiText("Restart with updated material?")) },
        text = { Text(uiText("Your earlier work is kept. The lesson will start again with the updated material.")) },
        confirmButton = {
            TextButton(onClick = {
                confirmSourceRestart = false
                showDetails = false
                viewModel.restartUpdatedLesson()
            }, enabled = !state.isGenerating && !state.isSubmitting) {
                Text(uiText("Restart lesson"))
            }
        },
        dismissButton = {
            TextButton(onClick = { confirmSourceRestart = false }) {
                Text(uiText("Keep current"))
            }
        }
    )
    if (showDetails) ModalBottomSheet(onDismissRequest = { showDetails = false }) {
        Column(Modifier.fillMaxWidth().padding(20.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Material", "Languages", "Setup", "Schedule", "Progress").forEach { tab -> FilterChip(detailsTab == tab, { detailsTab = tab }, { Text(uiText(tab)) }) }
            }
            when (detailsTab) {
                "Material" -> {
                    if (state.sources.isEmpty()) Text(uiText("Topic lesson · general knowledge · no attached material"))
                    Text(uiText("%1\$d readable sources · %2\$d need attention",
                        state.sources.count { it.excerpt != null },
                        state.sources.count { it.coverage == SourceCoverage.MISSING }),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton({ sourcePicker = true }, enabled = state.sources.size < 4 && !state.isGenerating) { StudyActionLabel(HaloGlyph.FILE, "Add material") }
                    if (state.sources.any { it.resolved is ResolvedStudySource.Text }) {
                        HaloTextField(findQuery, { findQuery = it.take(200) }, label = { Text(uiText("Find in material (text only)")) }, kind = VoiceFieldKind.SEARCH, maxChars = 200)
                        TextButton({ viewModel.findInMaterial(findQuery) }) { StudyActionLabel(HaloGlyph.SEARCH, "Find passage") }
                    }
                    state.sources.sortedBy { it.objectId != materialFocus }.forEach { source ->
                        SourceCard(source, state, viewModel, onOpenSource)
                        if (source.resolved is ResolvedStudySource.Visual || source.resolved is ResolvedStudySource.Pdf) {
                            FilterChip(state.activeVisualId == source.objectId || (state.activeVisualId == null && state.sources.count { it.resolved is ResolvedStudySource.Visual || it.resolved is ResolvedStudySource.Pdf } == 1),
                                { viewModel.selectVisual(source.objectId) }, { Text(uiText("Use this visual material")) })
                            TextButton(onConfigureVision) { Text(uiText("Let halo see photos")) }
                        }
                        (source.resolved as? ResolvedStudySource.Pdf)?.let { pdf ->
                            val page = state.pdfPages[source.objectId] ?: 1
                            Text(uiText("Page %1\$d of %2\$d · This page may need image reading.",
                                page, pdf.pageCount))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(onClick = { viewModel.selectPdfPage(source.objectId, page - 1) },
                                    enabled = page > 1,
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(uiText("Previous page"))
                                }
                                TextButton(onClick = { viewModel.selectPdfPage(source.objectId, page + 1) },
                                    enabled = page < pdf.pageCount,
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(uiText("Next page"))
                                }
                            }
                        }
                        TextButton({ removeSource = source.objectId }) { Text(uiText("Remove material")) }
                    }
                    if (state.sources.any { it.stale }) {
                        TextButton(viewModel::continueWithCurrentSources) { Text(uiText("Continue with current source")) }
                        TextButton(onClick = { confirmSourceRestart = true },
                            enabled = !state.isGenerating && !state.isSubmitting,
                            modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(uiText("Restart updated lesson"))
                        }
                    }
                    OutlinedButton(onClick = {
                        // Generation progress, refusal and draft review belong to the lesson.
                        // Keep the modal from covering the result of this action.
                        showDetails = false
                        viewModel.createPracticeCards()
                    }, enabled = !state.isGenerating && state.sources.isNotEmpty()) {
                        StudyActionLabel(HaloGlyph.MEMORY, "Create practice cards")
                    }
                }
                "Languages" -> state.session?.languages?.let { languages ->
                    var assignment by remember(languages) { mutableStateOf(languages.assignmentLanguage.orEmpty()) }
                    var explanation by remember(languages) { mutableStateOf(languages.explanationLanguage.orEmpty()) }
                    var strongest by remember(languages) { mutableStateOf(languages.strongestLanguage.orEmpty()) }
                    HaloTextField(assignment, { assignment = it.take(80) }, label = { Text(uiText("Assignment language · blank = same as material")) }, kind = VoiceFieldKind.SHORT, maxChars = 80)
                    HaloTextField(explanation, { explanation = it.take(80) }, label = { Text(uiText("Explanation language (blank = app language)")) }, kind = VoiceFieldKind.SHORT, maxChars = 80)
                    HaloTextField(strongest, { strongest = it.take(80) }, label = { Text(uiText("Strongest language · brief clarification")) }, kind = VoiceFieldKind.SHORT, maxChars = 80)
                    TextButton({ viewModel.setStudyLanguages(assignment, explanation, strongest) }) { Text(uiText("Save languages")) }
                }
                "Setup" -> state.session?.let { StudyLearningSetup(it.learnerLevel, it.supportStyle, it.knowledgePolicy, viewModel::setLearningSetup) }
                "Schedule" -> ReviewIntensityRow(state.reviewIntensity, viewModel)
                "Progress" -> {
                    Text(uiText("%1\$d attempts saved", state.attempts.size))
                    state.measuredMasteryPercent?.let { Text(uiText("Measured mastery: %1\$d%%", it)) }
                    Text(uiText("%1\$d cards due · %2\$d mastered", state.dueReviewItems.size, state.masteredCount))
                    state.executionLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            TextButton({ showDetails = false }) { Text(uiText("Done")) }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (shellOwnsOrb) com.halo.app.ui.presence.BindShellUtilityBand(pageOwner) {
        com.halo.app.ui.screens.notebook.ToolZoneHeader(state.session?.goal?.takeIf { it.isNotBlank() } ?: uiText("Study"),
            onBack = backFromLesson) {
            StudyLessonOverflow(pageActionsReady, showMenu, { showMenu = it },
                canListen = state.sources.any { !it.excerpt.isNullOrBlank() && !it.stale },
                canSave = !state.savingSummary && !state.loading, completed = state.isFinished,
                onDetails = { showDetails = true }, onListen = viewModel::listenThenExplain,
                onSaveNotes = viewModel::saveSummaryToNotebook, onFinish = viewModel::finishSession,
                onDelete = { confirmDelete = true }, onEditLearningView = { showPresentation = true })
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    Column(
        Modifier.widthIn(max = 720.dp).fillMaxSize()
            .background(com.halo.app.ui.theme.haloWorkspaceBackground())
            .padding(horizontal = 20.dp)
    ) {
        if (shellOwnsOrb) Zone5InstrumentHeading(uiText("Study"), "tool_study",
            state.session?.goal?.takeIf { it.isNotBlank() },
            state = if (practiceOpen || focusedReview) uiText(if (focusedReview) "Focused review" else "Practice") else null)
        if (!shellOwnsOrb) HaloScreenHeader(
            title = state.session?.goal?.takeIf { it.isNotBlank() } ?: uiText("Study"),
            subtitle = uiText(if (focusedReview) "Focused review" else "One step at a time."),
            navigation = backFromLesson,
            primaryAction = if (!com.halo.app.ui.presence.LocalShellHaloOrb.current)
                com.halo.app.ui.design.HaloHeaderAction(uiText("Start Voice Mode"), onStartVoiceMode) else null,
            glyph = HaloGlyph.QUESTION,
            trailing = {
                StudyLessonOverflow(!state.isGenerating && state.comparingCards.isEmpty(), showMenu, { showMenu = it },
                    canListen = state.sources.any { !it.excerpt.isNullOrBlank() && !it.stale },
                    canSave = !state.savingSummary && !state.loading, completed = state.isFinished,
                    onDetails = { showDetails = true }, onListen = viewModel::listenThenExplain,
                    onSaveNotes = viewModel::saveSummaryToNotebook, onFinish = viewModel::finishSession,
                    onDelete = { confirmDelete = true }, onEditLearningView = { showPresentation = true })
            },
        )

        fun showDeck(panel: StudyDeckPanel) {
            viewModel.stopReading("Changed Study view")
            deck = panel
        }
        com.halo.app.ui.instruments.HaloInstrumentBar("study", mapOf(
            "study.spaced_review" to com.halo.app.ui.instruments.HaloInstrumentAction(
                { showDeck(StudyDeckPanel.SPACED) }, pageActionsReady && acceptedCards.isNotEmpty(),
                selected = deck == StudyDeckPanel.SPACED, unavailableReason = R.string.editor_study_need),
            "study.practice_sets" to com.halo.app.ui.instruments.HaloInstrumentAction(
                { showDeck(StudyDeckPanel.SETS) }, pageActionsReady && acceptedCards.isNotEmpty(),
                selected = deck == StudyDeckPanel.SETS, unavailableReason = R.string.editor_study_need),
            "study.source_cards" to com.halo.app.ui.instruments.HaloInstrumentAction(
                { showDeck(StudyDeckPanel.SOURCES) }, pageActionsReady && state.sources.isNotEmpty(),
                selected = deck == StudyDeckPanel.SOURCES, unavailableReason = R.string.editor_study_need_source),
            "study.coach_ladder_view" to com.halo.app.ui.instruments.HaloInstrumentAction({ ladder = true },
                pageActionsReady && !state.isFinished, selected = ladder, unavailableReason = R.string.action_finished),
            "study.listen_mode" to com.halo.app.ui.instruments.HaloInstrumentAction({
                viewModel.stopReading("Listen mode opened")
                listenMode = true
            }, pageActionsReady && state.turns.any { it.failure == null && it.text.isNotBlank() },
                selected = listenMode, unavailableReason = R.string.editor_study_need_turn),
            "study.exam_plan" to com.halo.app.ui.instruments.HaloInstrumentAction({
                exitScope.launch {
                    if (viewModel.keepBeforeLeaving()) {
                        viewModel.stopReading("Changed Study view")
                        examAuthority = runCatching { rehearsalFamily?.adultActionRevision() }.getOrNull()
                    }
                }
            }, adultLesson && pageActionsReady && onExamPlanSaved != null, unavailableReason = R.string.editor_study_need_adult),
            "study.course_outline" to com.halo.app.ui.instruments.HaloInstrumentAction({ showCourseOutline = true },
                pageActionsReady && onOpenCourseLesson != null),
            "study.lesson_view" to com.halo.app.ui.instruments.HaloInstrumentAction({ showPresentation = true }, pageActionsReady),
            "study.flashcards" to com.halo.app.ui.instruments.HaloInstrumentAction({
                viewModel.stopReading("Changed Study view"); practiceOpen = false; skippedReviewIds = emptyList(); focusedReview = true
            }, pageActionsReady && state.dueReviewItems.isNotEmpty(), focusedReview),
            "study.quiz" to com.halo.app.ui.instruments.HaloInstrumentAction({
                viewModel.stopReading("Changed Study view"); focusedReview = false; practiceOpen = true
            }, pageActionsReady, practiceOpen),
            "study.hint" to com.halo.app.ui.instruments.HaloInstrumentAction({ showHelp = true }, pageActionsReady),
            "study.hear_it" to com.halo.app.ui.instruments.HaloInstrumentAction({
                if (currentTurn != null) viewModel.readTurnAloud(currentTurn) else viewModel.readSourceAloud()
            }, canRead, working = state.reader?.speaking == true),
            "study.say_it" to com.halo.app.ui.instruments.HaloInstrumentAction(onStartVoiceMode, pageActionsReady),
            "study.oral_rehearsal" to com.halo.app.ui.instruments.HaloInstrumentAction({
                rehearsalRevision = runCatching { rehearsalFamily?.adultActionRevision() }.getOrNull()
            }, pageActionsReady && canRehearse),
            "study.make_cards" to com.halo.app.ui.instruments.HaloInstrumentAction(viewModel::createPracticeCards,
                pageActionsReady && state.sources.isNotEmpty(), working = state.isGenerating),
            "study.dynamic_cards" to com.halo.app.ui.instruments.HaloInstrumentAction({
                exitScope.launch { dynamicCardTarget.bringIntoView() }
            }, pageActionsReady && inLesson && (currentTurn != null || state.sources.isNotEmpty())),
            "study.import_export" to com.halo.app.ui.instruments.HaloInstrumentAction({ exportStudyCards = true }, acceptedCards.isNotEmpty()),
        ), primary = "study.lesson_view")
        if (state.sources.isNotEmpty()) {
            AssistChip(
                onClick = { detailsTab = "Material"; showDetails = true },
                label = { Text(uiText("Material") + " · " + state.sources.size) },
                leadingIcon = {
                    HaloIcon(HaloGlyph.FILE, contentDescription = null,
                        modifier = Modifier.size(18.dp))
                },
            )
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (state.isGenerating || state.comparingCards.isNotEmpty()) {
                // Presence motion is driven by the real turn state. The supplied
                // THINKING animation pauses with lifecycle and honors reduced motion.
                if (!shellOwnsOrb) com.halo.app.ui.presence.HaloSignalFace(
                    presentation = com.halo.app.ui.presence.HaloSignalPresentation(
                        state = com.halo.app.ui.presence.HaloSignalState.THINKING,
                        label = "Thinking",
                    ),
                    size = 72.dp,
                    contentDescription = uiText("halo is thinking..."),
                )
                Spacer(Modifier.width(8.dp))
                Text(uiText("Preparing your next step…"), modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                HaloActionButton(
                    onClick = { viewModel.cancelTurn("Learner cancelled") },
                    style = HaloActionStyle.STOP,
                ) { Text(uiText("Stop")) }
            } else {
                Spacer(Modifier.weight(1f))
                if (focusedReview || state.dueReviewItems.isNotEmpty()) {
                    TextButton(onClick = {
                        viewModel.stopReading("Changed Study view")
                        practiceOpen = false
                        focusedReview = !focusedReview
                        skippedReviewIds = emptyList()
                    }) {
                        Text(if (focusedReview) uiText("Learn")
                            else uiText("Review (%1\$d)", state.dueReviewItems.size))
                    }
                }
            }
        }

        state.reader?.let { reader ->
            Spacer(Modifier.height(4.dp))
            ReaderPanel(reader, viewModel, presentation)
        }

        state.notice?.let { notice ->
            // Only this exact host-authored receipt has a dynamic catalogue argument.
            // Other notices, including literal provider/source text, retain their lookup.
            val draftCount = practiceDraftCountNotice.matchEntire(notice)?.groupValues?.get(1)?.toIntOrNull()
            val noticeText = if (draftCount != null) {
                uiText("%1\$d drafts created. Review and Keep each card before scheduling.", draftCount)
            } else uiText(notice)
            Surface(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                shape = com.halo.app.ui.design.HaloShapes.control,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        noticeText,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    TextButton(onClick = viewModel::clearNotice) { Text(uiText("Dismiss")) }
                }
            }
        }

        if (state.loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator()
                    Text(uiText("Opening your lesson"), style = MaterialTheme.typography.bodyMedium)
                }
            }
            return@Column
        }
        state.unavailable?.let { message ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    HaloIcon(HaloGlyph.WARNING, contentDescription = null, modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.error)
                    Text(message, style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = onBack) { Text(uiText("Back to Study")) }
                }
            }
            return@Column
        }

        if (practiceOpen) {
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(practiceScroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Zone5ActionButton(uiText("Back to tutor"), "action_back", onClick = backFromLesson)
                PracticeSection(state, viewModel)
            }
            return@Column
        }
        if (!focusedReview) StudyJourneyProgress(state.journey.stage, helpActive = showHelp, finished = state.isFinished)
        Spacer(Modifier.height(12.dp))

        if (focusedReview) {
            val remaining = state.dueReviewItems.filterNot { it.id in skippedReviewIds }
            val current = remaining.firstOrNull()
            val skipped = state.dueReviewItems.size - remaining.size
            val reviewScroll = key(current?.id, current != null && current.id in state.revealedAnswers) { rememberScrollState() }
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(reviewScroll), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (current != null) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(stringResource(com.halo.app.R.string.study_deck_remaining, remaining.size, skipped),
                            modifier = Modifier.padding(vertical = 12.dp),
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = { skippedReviewIds = skippedReviewIds + current.id },
                            enabled = current.id !in state.reviewing, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(uiText("Skip for now"))
                        }
                    }
                }
                if (current == null) {
                    HaloIcon(HaloGlyph.SUCCESS, contentDescription = null,
                        modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(uiText(if (state.dueReviewItems.isEmpty()) "You're caught up for now." else "You've skipped the remaining cards."))
                    if (skipped > 0) TextButton(onClick = { skippedReviewIds = emptyList() }) { Text(uiText("Return to skipped cards")) }
                    TextButton(onClick = { focusedReview = false }) { Text(uiText("Back to tutor")) }
                } else key(current.id) {
                    val revealed = current.id in state.revealedAnswers
                    var confirmReveal by rememberSaveable(current.id) { mutableStateOf(false) }
                    if (confirmReveal && !revealed) AlertDialog(
                        onDismissRequest = { confirmReveal = false },
                        title = { Text(uiText("Show this answer?")) },
                        text = { Text(uiText("You can try your own answer first. Reveal only when you want to see the saved answer.")) },
                        confirmButton = {
                            TextButton(onClick = {
                                confirmReveal = false
                                viewModel.revealAnswer(current.id)
                            }, enabled = current.id !in state.reviewing) {
                                Text(uiText("Show answer"))
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmReveal = false }) {
                                Text(uiText("Keep trying"))
                            }
                        }
                    )
                    val answerDraft = state.cardAnswers[current.id].orEmpty()
                    val result = state.cardResults[current.id]
                    val autoReviewed = result?.verdict != null
                    var writeAttempt by rememberSaveable(current.id) { mutableStateOf(answerDraft.isNotBlank()) }
                    StudyFocusFrame(active = !revealed && current.id !in state.reviewing) {
                        Column(Modifier.fillMaxWidth().padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyReviewQuestionFace(current.question, answer = current.answer.takeIf { revealed })
                            if (!revealed && !writeAttempt) {
                                StudyShowAnswer(current.id !in state.reviewing) { confirmReveal = true }
                            }
                            key(current.id, revealed) {
                                HaloVoiceTextActions(text = "", allowDictation = false,
                                    onText = {}, enabled = current.id !in state.reviewing,
                                    readText = if (revealed) current.answer else current.question,
                                    maxChars = 12000, appendDictation = false)
                            }
                            if (!revealed) {
                                TextButton(onClick = { writeAttempt = !writeAttempt },
                                    enabled = current.id !in state.reviewing,
                                    modifier = Modifier.heightIn(min = 48.dp)) {
                                    Text(uiText(if (writeAttempt) "Hide my answer draft" else "Try my own answer"))
                                }
                                if (writeAttempt) {
                                Text(uiText("Try to answer without looking. Your answer stays in the draft. You can choose to compare it with halo’s answer."),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                HaloTextField(
                                    value = answerDraft,
                                    onValueChange = { viewModel.setCardAnswer(current.id, it.take(1500)) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text(uiText("Your answer")) },
                                    minLines = 2,
                                    enabled = current.id !in state.reviewing, kind = VoiceFieldKind.TEXT, maxChars = 1500)
                                CardMeaningComparisonAction(current.id, answerDraft, current.id !in state.reviewing, viewModel)
                                Button(onClick = { viewModel.checkCardAnswer(current.id) },
                                    enabled = answerDraft.isNotBlank() && current.id !in state.reviewing,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    StudyActionLabel(HaloGlyph.SUCCESS, "Check answer")
                                }
                                }
                                if (writeAttempt) StudyShowAnswer(current.id !in state.reviewing) { confirmReveal = true }
                            } else {
                                result?.let { outcome ->
                                    CardMeaningFeedback(outcome)
                                    Text(localizedCardReviewMessage(outcome), style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface)
                                }
                                if (!autoReviewed) {
                                    Text(uiText("How well did you remember?"), style = MaterialTheme.typography.titleSmall)
                                    StudyRecallActions(
                                        enabled = current.id !in state.reviewing,
                                        onNotYet = { viewModel.selfAssessCard(current.id, false) },
                                        onAlmost = { viewModel.selfAssessCard(current.id, com.halo.app.study.StudyRecallRating.ALMOST) },
                                        onKnow = { viewModel.selfAssessCard(current.id, true) },
                                    )
                                }
                            }
                            FlowRow(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                current.sourceObjectId?.let { id ->
                                    TextButton(onClick = {
                                        viewModel.stopReading("Opening source")
                                        onOpenSource(id)
                                    }, modifier = Modifier.heightIn(min = 48.dp)) {
                                        StudyActionLabel(HaloGlyph.FILE, "Open source")
                                    }
                                }
                            }
                        }
                    }
                }
            }
            return@Column
        }

        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(lessonScroll)) {
            if (state.turns.any { it.failure == null && it.text.isNotBlank() })
                OutlinedButton(onClick = { viewModel.stopReading("Listen mode opened"); listenMode = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Listen to this lesson")) }
            val currentTurn = state.turns.lastOrNull { it.exerciseId == state.session?.currentExerciseId }
            val reflectionTarget = remember { BringIntoViewRequester() }
            val cardScope = androidx.compose.runtime.rememberCoroutineScope()
            currentTurn?.let { TutorTurnCard(it, state, viewModel, onOpenSource, presentation, cardPreview = true) }
            Box(Modifier.bringIntoViewRequester(dynamicCardTarget)) { StudyDynamicCards(currentTurn, state, presentation, viewModel, helpOpen = showHelp,
                onExplainBack = {
                    if (state.journey.stage == LearningStage.REFLECT) cardScope.launch { reflectionTarget.bringIntoView() }
                    else viewModel.reflectOnLearning(state.journey.reflection)
                }, onCheck = { card ->
                    val citation = currentTurn?.citations?.firstOrNull { cited ->
                        state.sources.any { it.objectId == cited.sourceObjectId && it.version == cited.sourceVersion && !it.stale }
                    }
                    if (citation != null) onOpenSource(citation.sourceObjectId)
                    else {
                        if (state.draft.isBlank()) viewModel.setDraft(card.title)
                        showComposer = true
                    }
                }) }
            if (state.journey.stage == LearningStage.DISCOVER) {
                LearningJourneyPanel(state, viewModel, nextAction = nextAction)
            } else {
                StudyAttemptProgress(state, viewModel)
                if (presentation.size == StudyPresentationSize.FULL || currentTurn == null) {
                    StageControls(state, viewModel)
                }
                var showLessonOptions by rememberSaveable(state.session?.id) { mutableStateOf(false) }
                if (state.journey.stage != LearningStage.PRACTICE && !state.isFinished) {
                    TextButton(onClick = { showHelp = !showHelp }, modifier = Modifier.heightIn(min = 48.dp)) {
                        StudyActionLabel(HaloGlyph.THINK, if (showHelp) "Close help" else "Help")
                    }
                }
                if (showHelp && !state.isFinished) {
                    LearningHelpLadder(state, viewModel, guideHint = nextAction == LearningNextAction.HINT)
                }
                TextButton(onClick = { showLessonOptions = !showLessonOptions }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(uiText("Learning options"))
                }
                if (showLessonOptions || state.journey.stage == LearningStage.REFLECT) {
                    Box(Modifier.bringIntoViewRequester(reflectionTarget)) {
                        LearningJourneyPanel(state, viewModel, nextAction = nextAction)
                    }
                    if (presentation.size != StudyPresentationSize.FULL && currentTurn != null) StageControls(state, viewModel)
                    TextButton(onClick = { showComposer = true }) {
                        Text(uiText("Write an answer or question"))
                    }
                }
            }
            var earlierSteps by rememberSaveable(state.session?.id) { mutableStateOf(false) }
            val history = state.turns.filter { it.id != currentTurn?.id }
            if (history.isNotEmpty()) {
                TextButton(onClick = { earlierSteps = !earlierSteps }) {
                    Text(uiText(if (earlierSteps) "Hide earlier steps" else "Show earlier steps"))
                }
                if (earlierSteps) history.forEach { TutorTurnCard(it, state, viewModel, onOpenSource, presentation) }
            }
            if (state.hasPartialCoverage) {
                Text(
                    uiText("halo sent only part of this source to the model. Ask about a narrower passage for a complete answer."),
                    style = MaterialTheme.typography.labelSmall,
                    // Partial source coverage is a limitation, not an inference failure.
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(6.dp))
            Spacer(Modifier.height(14.dp))
            if (state.turns.isNotEmpty()) {
                TextButton(onClick = { showSaveCard = !showSaveCard }) { Text(uiText("Make a learning card")) }
                if (showSaveCard) SaveAsCardRow(cardQuestion, { cardQuestion = it }) {
                    viewModel.saveLatestTurnAsCard(cardQuestion)
                    cardQuestion = ""
                }
                Spacer(Modifier.height(10.dp))
            }
            val draftsToKeep = state.practiceItems.filterNot { it.accepted }
            val keeping = learnPathStep(state.journey.stage, finished = state.isFinished) == LearnPathStep.KEEP
            if (keeping && !showCards && draftsToKeep.isNotEmpty()) {
                Text(uiText("Keep what you learned"), style = MaterialTheme.typography.titleMedium)
                Text(uiText("Nothing enters practice until you tap Keep."), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                draftsToKeep.forEach { draft ->
                    key(draft.id) { PracticeItemRow(draft, state, viewModel) }
                }
            }
            TextButton(onClick = { showCards = !showCards }) { Text(if (showCards) uiText("Hide saved cards") else uiText("Saved cards (%1\$d)", state.practiceItems.size)) }
            if (showCards) PracticeSection(state, viewModel)
            Spacer(Modifier.height(28.dp))
        }
        if (!state.isFinished) {
            if (state.journey.stage != LearningStage.DISCOVER) {
                val practice = state.journey.stage == LearningStage.PRACTICE
                val entryLabel = uiText(if (practice) "Try my answer" else "Ask a question")
                val send: () -> Unit = {
                    if (state.canSubmitAttempt) {
                        if (practice) viewModel.submitAttempt() else viewModel.askQuestion()
                    }
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HaloTextField(
                        value = state.draft, onValueChange = viewModel::setDraft,
                        kind = VoiceFieldKind.TEXT, modifier = Modifier.weight(1f),
                        placeholder = { Text(entryLabel) },
                        maxLines = 3, enabled = !state.isGenerating && !state.isSubmitting && !state.loading,
                        shape = com.halo.app.ui.design.HaloShapes.hero,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            imeAction = androidx.compose.ui.text.input.ImeAction.Send),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                            onSend = { send() }),
                    )
                    if (!practice) IconButton(onClick = send, enabled = state.canSubmitAttempt,
                        modifier = Modifier.size(if (pictures) 56.dp else 48.dp)) {
                        HaloIcon(HaloGlyph.NEXT, entryLabel, Modifier.size(24.dp))
                    }
                }
                if (practice) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showHelp = !showHelp },
                        modifier = Modifier.weight(1f).heightIn(min = if (pictures) 56.dp else 48.dp)) {
                        Text(uiText(if (showHelp) "Close help" else "Help"))
                    }
                    Button(onClick = send, enabled = state.canSubmitAttempt,
                        modifier = Modifier.weight(1f).heightIn(min = if (pictures) 56.dp else 48.dp)) {
                        Text(uiText("Check answer"))
                    }
                }
            } else {
            StudyFocusAction(
                text = if (state.draft.isNotBlank()) "Continue my answer" else "Write an answer or question",
                glyph = HaloGlyph.NOTE,
                enabled = !state.isGenerating && !state.isSubmitting && !state.loading,
                onClick = { showComposer = true },
                guide = state.journey.stage != LearningStage.DISCOVER && nextAction == LearningNextAction.MIC,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
            }
        }
    }

    }
}

@Composable
internal fun StudyShowAnswer(enabled: Boolean, onRequest: () -> Unit) {
    Button(onClick = onRequest, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
        Text(uiText("Show answer"))
    }
}

/** Only display stored material, with the back hidden until the learner confirms. */
@Composable
internal fun StudyReviewQuestionFace(question: String, answer: String? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth().heightIn(min = 148.dp),
        shape = com.halo.app.ui.design.HaloShapes.hero,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (answer == null) uiText("Question") else question,
                style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (answer != null) com.halo.app.ui.theme.v13.Halo13Animation(
                com.halo.app.ui.theme.v13.Halo13Motion.CARD_FLIP, Modifier.size(52.dp),
            )
            val face = answer ?: question
            Text(face, style = MaterialTheme.typography.headlineSmall.copy(
                fontSize = if (face.length > 120) 20.sp else 24.sp,
                lineHeight = if (face.length > 120) 28.sp else 32.sp, fontWeight = FontWeight.SemiBold),
                textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun MasteryChip(percent: Int) {
    val color = when {
        percent >= 80 -> MaterialTheme.colorScheme.primaryContainer
        percent >= 50 -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Surface(shape = com.halo.app.ui.design.HaloShapes.control, color = color) {
        Text(
            uiText("Mastery %1\$d%%", percent),
            Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

/** Section-level read-along, with verified word timing when supplied. */
@Composable
private fun ReaderPanel(reader: ReaderState, viewModel: StudyViewModel, presentation: StudyPresentation) {
    var expanded by remember(reader.passageId) { mutableStateOf(false) }
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HaloIcon(HaloGlyph.SPEAK, contentDescription = null,
                    modifier = Modifier.size(24.dp), tint = MaterialTheme.colorScheme.primary)
                Column(Modifier.weight(1f)) {
                    Text(reader.sourceLabel, style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(reader.progressLabel, style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = viewModel::toggleReaderPlayback) {
                    HaloIcon(if (reader.speaking || reader.preparing) R.drawable.halo_ic_pause else R.drawable.halo_ic_play,
                        contentDescription = uiText(if (reader.preparing) "Cancel voice preparation" else if (reader.speaking) "Pause reading" else "Resume reading"))
                }
                IconButton(onClick = viewModel::closeReader) {
                    HaloIcon(R.drawable.halo_ic_stop, contentDescription = uiText("Stop reading"))
                }
            }
            LinearProgressIndicator(
                progress = { (reader.index + 1).toFloat() / reader.sentences.size.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                androidx.compose.ui.text.buildAnnotatedString {
                    append(reader.current)
                    reader.wordRange?.takeIf { it.first in reader.current.indices && !it.isEmpty() }?.let { range ->
                        addStyle(
                            presentation.highlight.style(),
                            range.first,
                            (range.last + 1).coerceAtMost(reader.current.length),
                        )
                    }
                },
                modifier = if (expanded) Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()) else Modifier,
                style = presentation.readingTextStyle(),
                maxLines = if (expanded) Int.MAX_VALUE else if (presentation.size == StudyPresentationSize.PICTURES) 4 else 2,
                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurface,
            )
            TextButton(onClick = { expanded = !expanded }) {
                Text(uiText(if (expanded) "Hide reading controls" else "Reading controls"))
            }
            if (expanded) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = viewModel::readerPreviousSentence,
                        enabled = reader.hasPrevious, modifier = Modifier.weight(1f)) {
                        StudyActionLabel(HaloGlyph.PREVIOUS, "Previous section")
                    }
                    Spacer(Modifier.width(8.dp))
                    OutlinedButton(onClick = viewModel::readerNextSentence,
                        enabled = reader.hasNext, modifier = Modifier.weight(1f)) {
                        StudyActionLabel(HaloGlyph.NEXT, "Next section")
                    }
                }
                Text(uiText("Reading speed"), style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0.75, 1.0, 1.25, 1.5).forEach { speed ->
                        FilterChip(
                            selected = reader.speed == speed,
                            onClick = { viewModel.setReaderSpeed(speed) },
                            label = { Text("${speed}×") },
                        )
                    }
                }
                Text(uiText("Pause keeps your place. Play starts this section again."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = reader.autoAdvance,
                        onCheckedChange = viewModel::setReaderAutoAdvance)
                    Spacer(Modifier.width(8.dp))
                    Text(uiText("Continue to the next section automatically"),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun StageControls(state: StudyUiState, viewModel: StudyViewModel) {
    if (state.isFinished) return
    var confirmSolution by remember { mutableStateOf(false) }
    if (confirmSolution) AlertDialog(
        onDismissRequest = { confirmSolution = false },
        title = { Text(uiText("Reveal the full solution?")) },
        text = { Text(uiText("Try a hint or your own attempt first. Reveal only when you want the complete answer.")) },
        confirmButton = { TextButton({
            confirmSolution = false
            viewModel.askForSolution()
        }) { Text(uiText("Reveal solution")) } },
        dismissButton = { TextButton({ confirmSolution = false }) { Text(uiText("Keep trying")) } },
    )
    Text(uiText("Need another approach?"), style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(6.dp))
    FlowRow(Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = viewModel::askTutor, enabled = !state.isGenerating && !state.isSubmitting) {
            StudyActionLabel(HaloGlyph.THINK,
                if (state.turns.isEmpty()) "Explain the first step" else "Repeat this step")
        }
        nextGuidanceAction(state.stage)?.let { label ->
            TextButton(onClick = viewModel::advance,
                enabled = !state.isGenerating && !state.isSubmitting) {
                StudyActionLabel(HaloGlyph.NEXT, label)
            }
        }
        if (state.stage.next() == TutorStage.SOLUTION) {
            TextButton(onClick = { confirmSolution = true },
                enabled = !state.isGenerating && !state.isSubmitting) {
                StudyActionLabel(HaloGlyph.APPROVAL, "Reveal solution")
            }
        }
        var more by remember { mutableStateOf(false) }
        Box {
            TextButton(onClick = { more = true }) { Text(uiText("More help")) }
            DropdownMenu(more, { more = false }) {
                DropdownMenuItem(text = { Text(uiText("Previous step")) },
                    enabled = !state.isGenerating && state.stage.previous() != null,
                    onClick = { more = false; viewModel.goBack() })
                DropdownMenuItem(text = { Text(uiText("Try another explanation")) },
                    enabled = !state.isGenerating && !state.isSubmitting,
                    onClick = { more = false; viewModel.repeatStage() })
                DropdownMenuItem(text = { Text(uiText("Show full solution")) },
                    enabled = !state.isGenerating && !state.isSubmitting && !state.stage.isSolution,
                    onClick = { more = false; confirmSolution = true })
            }
        }
    }
    if (state.attempts.isNotEmpty() || state.stage.isSolution) {
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = viewModel::finishSession,
            enabled = !state.isGenerating && !state.isSubmitting) {
            StudyActionLabel(HaloGlyph.SUCCESS, "Finish session")
        }
    }
}

@Composable
private fun SourceCard(
    source: StudySourceReference,
    state: StudyUiState,
    viewModel: StudyViewModel,
    onOpenSource: (String) -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HaloIcon(HaloGlyph.FILE, contentDescription = null, modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(source.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                IconButton(
                    onClick = { viewModel.readSourceAloud(source.objectId) },
                    enabled = state.narrationAvailable && !source.excerpt.isNullOrBlank(),
                ) {
                    HaloIcon(R.drawable.halo_ic_speaker, contentDescription = uiText("Read source aloud"))
                }
            }
            TextButton(onClick = { viewModel.stopReading("Opening source"); onOpenSource(source.objectId) }) { StudyActionLabel(HaloGlyph.FILE, "Open source") }
            if(source.resolved is ResolvedStudySource.Visual || source.resolved is ResolvedStudySource.Pdf) {
                val page = state.pdfPages[source.objectId] ?: (source.resolved as? ResolvedStudySource.Pdf)?.selectedPage ?: 1
                TextButton(onClick={com.halo.app.di.ManualDependencyGraph.extractionReview.workspace(source.objectId,page,page)}) { Text(uiText("Read the words in this image/page")) }
            }
            source.status?.let { status ->
                // Translate only these host-authored statuses; preserve arbitrary source reasons.
                val label = when (status) {
                    "Ready", "Partial", "No readable text", "Image · Requires verified vision",
                    "PDF page image · Requires verified vision · OCR not installed" -> uiText(status)
                    else -> status
                }
                Text(label, style = MaterialTheme.typography.labelSmall)
            }
            source.excerpt?.let { excerpt ->
                Spacer(Modifier.height(4.dp))
                Text(excerpt, style = MaterialTheme.typography.bodySmall, maxLines = 4)
            }
            when (source.coverage) {
                SourceCoverage.MISSING ->
                    Text(uiText("No readable text is available for this source."),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                SourceCoverage.PARTIAL ->
                    Text(
                        uiText("Only part of this source is included (%1\$d of %2\$d characters omitted).",
                            source.omittedCharacters, source.totalCharacters),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                SourceCoverage.FULL -> Unit
            }
            if (source.stale) {
                Spacer(Modifier.height(6.dp))
                Text(
                    uiText("This source changed since the session started. Citations refer to revision") + " " +
                        "${state.session?.sources?.firstOrNull { it.objectId == source.objectId }?.revision ?: "unknown"}.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
private fun TutorTurnCard(turn: StudyTurn, state: StudyUiState, viewModel: StudyViewModel,
    onOpenSource: (String) -> Unit, presentation: StudyPresentation, cardPreview: Boolean = false) {
    val reading = state.reader?.passageId == "${state.session?.id}:turn:${turn.id}"
    val latest = state.turns.lastOrNull()?.id == turn.id
    var sourcesExpanded by remember(turn.id) { mutableStateOf(false) }
    var showFullReply by rememberSaveable(turn.id) { mutableStateOf(false) }
    val pictures = presentation.size == StudyPresentationSize.PICTURES
    val simpler = presentation.size != StudyPresentationSize.FULL
    val replyText = if (cardPreview) remember(turn.text) { com.halo.app.ui.cards.cardPlainReply(turn.text).ifBlank { turn.text } } else turn.text
    val firstParagraph = remember(replyText) {
        val text = replyText.trim()
        studyParagraphBreak.find(text)?.range?.first?.let(text::take) ?: text
    }
    Surface(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = if (latest) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HaloIcon(HaloGlyph.HALO, contentDescription = null, modifier = Modifier.size(22.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(
                    uiText(turn.stage.name.replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                turn.verdict?.let { VerdictChip(it) }
                if (turn.text.isNotBlank() && !pictures) {
                    IconButton(
                        onClick = {
                            if (reading) viewModel.stopReading("Stopped by learner")
                            else viewModel.readTurnAloud(turn)
                        },
                        enabled = state.narrationAvailable,
                    ) {
                        HaloIcon(
                            if (reading) R.drawable.halo_ic_stop else R.drawable.halo_ic_speaker,
                            contentDescription = uiText(if (reading) "Stop reading" else "Read response aloud"),
                        )
                    }
                }
            }
            turn.question?.let { Text(uiText("You: %1\$s", it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant); Spacer(Modifier.height(12.dp)) }
            if (turn.failure != null) {
                Text(uiText(turn.failure), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            } else {
                if (pictures && turn.text.isNotBlank()) {
                    OutlinedButton(onClick = {
                        if (reading) viewModel.stopReading("Stopped by learner")
                        else viewModel.readTurnAloud(turn)
                    }, enabled = state.narrationAvailable,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                        StudyActionLabel(if (reading) HaloGlyph.STOP else HaloGlyph.SPEAK,
                            if (reading) "Stop reading" else "Hear it")
                    }
                }
                com.halo.app.ui.glass.components.HaloMarkdownText(
                    if ((simpler || cardPreview && state.journey.stage == LearningStage.PRACTICE) && !showFullReply)
                        firstParagraph else replyText,
                )
                if ((simpler || cardPreview && state.journey.stage == LearningStage.PRACTICE) && firstParagraph.length < replyText.trim().length) {
                    TextButton(onClick = { showFullReply = !showFullReply }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(uiText(if (showFullReply) "Show less" else "Read the full explanation"))
                    }
                }
            }
            turn.nextStep?.takeIf { it.isNotBlank() }?.let { next ->
                Spacer(Modifier.height(8.dp))
                Text(uiText("Next: %1\$s", uiText(next)), style = MaterialTheme.typography.labelMedium)
            }
            turn.uncertainty?.takeIf { it.isNotBlank() }?.let { uncertainty ->
                Spacer(Modifier.height(6.dp))
                Text(
                    uiText(uncertainty),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (turn.citations.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { sourcesExpanded = !sourcesExpanded }) {
                    Text(uiText(if (sourcesExpanded) "Hide cited material" else "View cited material"))
                }
                if (sourcesExpanded) turn.citations.forEach { citation ->
                    CitationRow(citation, onOpenSource)
                }
            }
        }
    }
}

@Composable
private fun CitationRow(citation: StudyCitation, onOpenSource: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.Top) {
        HaloSignalGlyph(kind = HaloSignalKind.FILE, size = 16.dp)
        Spacer(Modifier.width(6.dp))
        Column {
            Text(
                "${citation.sourceTitle ?: uiText("Source")}${citation.locator?.let { " · ${uiText(it)}" }.orEmpty()}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton({ onOpenSource(citation.sourceObjectId) }) { Text(if (citation.locator?.startsWith("Page ") == true) uiText("Open source · referenced %1\$s", citation.locator) else uiText("Open source")) }
            Text(citation.excerpt, style = MaterialTheme.typography.bodySmall, maxLines = 3)
        }
    }
}

@Composable
private fun VerdictChip(verdict: StudyVerdict) {
    val lilac = com.halo.app.ui.theme.brandAccent(false, com.halo.app.ui.theme.HaloAccent.LILAC)
    val color = when (verdict) {
        StudyVerdict.CHECKS_OUT -> MaterialTheme.colorScheme.primaryContainer
        StudyVerdict.NEEDS_WORK -> MaterialTheme.colorScheme.tertiaryContainer
        StudyVerdict.UNVERIFIED -> lilac.fill
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val label = when (verdict) {
        StudyVerdict.CHECKS_OUT -> com.halo.app.R.string.ln13_check_ok
        StudyVerdict.NEEDS_WORK -> com.halo.app.R.string.ln13_check_fix
        StudyVerdict.INSUFFICIENT_EVIDENCE -> com.halo.app.R.string.ln13_check_cant_tell
        StudyVerdict.UNVERIFIED -> com.halo.app.R.string.ln13_check_guess
    }
    Surface(shape = com.halo.app.ui.design.HaloShapes.control, color = color) {
        Text(
            stringResource(label),
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            color = when (verdict) {
                StudyVerdict.CHECKS_OUT -> MaterialTheme.colorScheme.onPrimaryContainer
                StudyVerdict.NEEDS_WORK -> MaterialTheme.colorScheme.onTertiaryContainer
                StudyVerdict.UNVERIFIED -> lilac.onFill
                StudyVerdict.INSUFFICIENT_EVIDENCE -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun AttemptEditor(state: StudyUiState, viewModel: StudyViewModel) {
    Column(Modifier.fillMaxWidth()) {
        Text(uiText("Your answer or question"), style = MaterialTheme.typography.titleSmall)
        Text(uiText("Submit an attempt for feedback. Asking a question does not grade your work."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(6.dp))
        HaloTextField(
            value = state.draft,
            onValueChange = viewModel::setDraft,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.isFinished && !state.isGenerating && !state.isSubmitting,
            minLines = 3,
            placeholder = { Text(uiText("Write what you have so far — you can submit at any stage")) }, kind = VoiceFieldKind.TEXT)

        Spacer(Modifier.height(8.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HaloActionButton(onClick = viewModel::submitAttempt, enabled = state.canSubmitAttempt) {
                Text(uiText(if (state.isSubmitting) "Saving…" else "Submit attempt"))
            }
            TextButton(onClick = viewModel::askQuestion, enabled = state.draft.isNotBlank() && !state.isGenerating && !state.isSubmitting && !state.isFinished) {
                StudyActionLabel(HaloGlyph.QUESTION, "Ask a question")
            }
        }
        val attempts = state.attempts
        if (attempts.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            val unaided = attempts.count { it.helpRevealed.isEmpty() }
            Text(
                uiText("%1\$d attempts saved locally · %2\$d without help", attempts.size, unaided),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SaveAsCardRow(question: String, onQuestionChange: (String) -> Unit, onSave: () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = com.halo.app.ui.design.HaloShapes.control,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(uiText("Save this response as a practice card"), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            HaloTextField(
                value = question,
                onValueChange = onQuestionChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                label = { Text(uiText("Question")) }, kind = VoiceFieldKind.TEXT)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onSave, enabled = question.isNotBlank()) { Text(uiText("Save draft card")) }
                Text(uiText("Drafts stay out of the queue until you accept them"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PracticeSection(state: StudyUiState, viewModel: StudyViewModel) {
    Column(Modifier.fillMaxWidth()) {
        var showProgress by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(uiText("Practice"), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(com.halo.app.R.string.study_review_totals,
                        state.practiceItems.count { it.accepted }, state.masteredCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (state.curveFocusItemId?.let { state.curves[it] } != null) {
                TextButton(onClick = { showProgress = !showProgress },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(uiText("Memory progress"))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (showProgress) state.curveFocusItemId?.let { focusId ->
            val curve = state.curves[focusId]
            val item = state.practiceItems.firstOrNull { it.id == focusId }
            if (curve != null && item != null) {
                Spacer(Modifier.height(8.dp))
                MemoryCard(
                    question = item.question,
                    curve = curve,
                    snapshot = state.mastery[focusId],
                    now = remember { System.currentTimeMillis() },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        val lesson = state.session
        key(lesson?.id) {
            StudyPracticeDeck(state.practiceItems, state.dueReviewItems.mapTo(hashSetOf()) { it.id },
                canWrite = lesson?.lifecycle == StudySessionLifecycle.ACTIVE && !state.isGenerating && !state.isSubmitting,
                save = { question, answer -> viewModel.writePracticeDraft(requireNotNull(lesson), question, answer) }) { item ->
                PracticeItemRow(item, state, viewModel)
            }
        }
    }
}

@Composable
private fun PracticeItemRow(
    item: StudyPracticeItem,
    state: StudyUiState,
    viewModel: StudyViewModel,
) {
    val mastery = state.mastery[item.id]
    val result = state.cardResults[item.id]
    var editCard by remember(item.id) { mutableStateOf(false) }
    var confirmDiscard by remember(item.id) { mutableStateOf(false) }
    val interactionReady = !state.isGenerating && !state.isSubmitting && item.id !in state.reviewing
    var expanded by remember(item.id) { mutableStateOf(!item.accepted) }
    var showCardOptions by remember(item.id) { mutableStateOf(false) }
    var editQuestion by remember(item.question) { mutableStateOf(item.question) }
    var editAnswer by remember(item.answer) { mutableStateOf(item.answer) }
    val currentSource = state.sources.firstOrNull { it.objectId == item.sourceObjectId }
    val version = item.sourceVersion ?: item.sourceRevision?.toString()
    val stale = version != null && currentSource?.version != null && version != currentSource.version
    if (editCard) AlertDialog(onDismissRequest = { editCard = false }, title = { Text(uiText("Edit practice card")) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HaloTextField(editQuestion, { editQuestion = it.take(600) }, label = { Text(uiText("Question")) }, kind = VoiceFieldKind.TEXT, maxChars = 600)
            HaloTextField(editAnswer, { editAnswer = it.take(2000) }, label = { Text(uiText("Answer")) }, kind = VoiceFieldKind.TEXT, maxChars = 2000)
        } }, confirmButton = { TextButton({ viewModel.updateCard(item.id, editQuestion, editAnswer, item.accepted); editCard = false },
            enabled = editQuestion.isNotBlank() && editAnswer.isNotBlank()) { Text(uiText("Save edit")) } },
        dismissButton = { TextButton({ editCard = false }) { Text(uiText("Cancel")) } })
    if (confirmDiscard) AlertDialog(
        onDismissRequest = { confirmDiscard = false },
        title = { Text(uiText(if (item.accepted) "Delete this card?" else "Discard draft")) },
        text = { Text(uiText("This cannot be undone.")) },
        confirmButton = {
            TextButton(onClick = {
                confirmDiscard = false
                viewModel.deleteCard(item.id)
            }) { Text(uiText(if (item.accepted) "Delete card" else "Discard draft")) }
        },
        dismissButton = { TextButton(onClick = { confirmDiscard = false }) {
            Text(uiText("Cancel"))
        } },
    )
    val revealed = item.id in state.revealedAnswers
    val answer = state.cardAnswers[item.id].orEmpty()
    val now = remember(System.currentTimeMillis()) { System.currentTimeMillis() }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = com.halo.app.ui.design.HaloShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!item.accepted) {
                Text(uiText("Draft — not in the review queue"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        HaloIcon(com.halo.app.R.drawable.halo_ic_flashcard,
                            contentDescription = null, modifier = Modifier.size(24.dp),
                            tint = MaterialTheme.colorScheme.primary)
                    }
                }
                Text(item.question,
                    style = if (expanded) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f), maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis)
            }
            mastery?.let { snapshot -> MasteryBadge(snapshot, now) }
            if (!expanded) {
                TextButton(onClick = { expanded = true }) {
                    StudyActionLabel(HaloGlyph.NEXT, if (item.accepted) "Practise this card" else "Review draft card")
                }
                return@Column
            }
            TextButton(onClick = { expanded = false }) { Text(uiText("Collapse card")) }
            if (item.mastered) {
                Spacer(Modifier.height(4.dp))
                Text(uiText("Mastered — kept in a long-interval maintenance queue"),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            item.sourceLocator?.let { Text(uiText(it), style = MaterialTheme.typography.labelSmall) }
            TextButton({ editCard = true }) { Text(uiText("Edit")) }
            if (stale) {
                Text(uiText("Source changed · this card keeps its original version"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton({ viewModel.reviewCardSource(item.id) }) { Text(uiText("Review source in Material")) }
                TextButton(viewModel::createPracticeCards, enabled = !state.isGenerating && !item.userEdited) { Text(uiText("Generate replacement drafts")) }
                Text(uiText("Replacement drafts require current material confirmation; this card and its review history stay intact."), style = MaterialTheme.typography.bodySmall)
                TextButton({ viewModel.setCardAccepted(item.id, true) }) { Text(uiText("Keep current card")) }
            }
            if (item.userEdited) {
                Spacer(Modifier.height(4.dp))
                Text(uiText("You edited this card; Halo will not overwrite it."),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (item.accepted) {
                Spacer(Modifier.height(8.dp))
                HaloTextField(
                    value = answer,
                    onValueChange = { viewModel.setCardAnswer(item.id, it) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    enabled = interactionReady,
                    label = { Text(uiText("Your answer")) }, kind = VoiceFieldKind.TEXT, maxChars = 1500)
                HaloVoiceTextActions(text="",allowDictation=false,readActionLabel="Read question aloud",onText={viewModel.setCardAnswer(item.id,it)},
                    enabled=interactionReady,readText=item.question,
                    maxChars=1500,appendDictation=false)
                CardMeaningComparisonAction(item.id, answer, interactionReady, viewModel)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { viewModel.checkCardAnswer(item.id) },
                        enabled = interactionReady && answer.isNotBlank(),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Text(uiText("Check answer"))
                    }
                    if (!revealed) {
                        OutlinedButton(onClick = { viewModel.revealAnswer(item.id) },
                            enabled = interactionReady,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                            Text(uiText("Reveal"))
                        }
                    }
                }
            }

            result?.takeIf { item.accepted }?.let { outcome ->
                CardMeaningFeedback(outcome)
                Spacer(Modifier.height(6.dp))
                if (outcome.diff != null) {
                    AnswerComparison(
                        prefix = outcome.diff.prefix,
                        learner = outcome.diff.learnerMiddle,
                        expected = outcome.diff.expectedMiddle,
                        suffix = outcome.diff.suffix,
                    )
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    localizedCardReviewMessage(outcome),
                    style = MaterialTheme.typography.labelSmall,
                    color = when (outcome.verdict) {
                        true -> MaterialTheme.colorScheme.primary
                        false -> MaterialTheme.colorScheme.onSurfaceVariant
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
                if (outcome.verdict == null) {
                    StudyRecallActions(
                        enabled = interactionReady,
                        onNotYet = { viewModel.selfAssessCard(item.id, known = false) },
                        onAlmost = { viewModel.selfAssessCard(item.id, com.halo.app.study.StudyRecallRating.ALMOST) },
                        onKnow = { viewModel.selfAssessCard(item.id, known = true) },
                    )
                }
            }

            // Draft review shows what Keep will retain without granting recall/reveal
            // authority. Accepted cards still require their explicit Reveal action.
            if (!item.accepted || (revealed && result == null)) {
                Spacer(Modifier.height(6.dp))
                Surface(shape = com.halo.app.ui.design.HaloShapes.card,
                    color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(uiText("Stored answer"),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(item.answer, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (item.accepted) StudyRecallActions(
                    enabled = interactionReady,
                    onNotYet = { viewModel.selfAssessCard(item.id, known = false) },
                        onAlmost = { viewModel.selfAssessCard(item.id, com.halo.app.study.StudyRecallRating.ALMOST) },
                    onKnow = { viewModel.selfAssessCard(item.id, known = true) },
                )
            }

            Spacer(Modifier.height(4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!item.accepted) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { confirmDiscard = true },
                            enabled = interactionReady,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                            Text(uiText("Discard draft"))
                        }
                        Button(onClick = { viewModel.setCardAccepted(item.id, true) },
                            enabled = interactionReady,
                            modifier = Modifier.weight(1f).heightIn(min = 52.dp)) {
                            Text(uiText("Keep card"))
                        }
                    }
                } else {
                    Box {
                        TextButton(onClick = { showCardOptions = true }) {
                            Text(uiText("Card options"))
                        }
                        DropdownMenu(
                            expanded = showCardOptions,
                            onDismissRequest = { showCardOptions = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(uiText("Edit practice card")) },
                                onClick = { showCardOptions = false; editCard = true },
                            )
                            DropdownMenuItem(
                                text = { Text(uiText("Delete card")) },
                                onClick = { showCardOptions = false; confirmDiscard = true },
                            )
                        }
                    }
                }
                Text(
                    uiText("Reviewed %1\$d times", item.reviewCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Review intensity. The target retention is spelled out because it is the trade-off being chosen:
 * a stricter target means shorter gaps and more reviews.
 */
@Composable
internal fun ReviewIntensityRow(intensity: StudyReviewIntensity, viewModel: StudyViewModel) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(uiText("Review intensity"),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            StudyReviewIntensity.entries.forEach { option ->
                FilterChip(
                    selected = option == intensity,
                    onClick = { viewModel.setReviewIntensity(option) },
                    label = { Text("${option.label} · ${option.retentionPercent}%") },
                )
            }
        }
        Text(
            "${intensity.description}. Applies to how soon a card comes back; the mistake ladder is unaffected.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Memory decay for one card, drawn from the same closed-form model the scheduler uses.
 * Probabilities are sampled per pixel-width, so nothing is stored per day and the chart cannot drift
 * away from the schedule it explains.
 */
@Composable
private fun MemoryCard(
    question: String,
    curve: MasteryCardCurve,
    snapshot: StudyMasterySnapshot?,
    now: Long,
) {
    val lineColor = MaterialTheme.colorScheme.primary
    val dueColor = MaterialTheme.colorScheme.error
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    Surface(
        Modifier.fillMaxWidth(),
        shape = com.halo.app.ui.design.HaloShapes.control,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(uiText("How well you remember"), style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                snapshot?.let { state ->
                    Text(
                        "recall now ${state.retentionPercent}% · target ${(state.desiredRetention * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                question,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Canvas(Modifier.fillMaxWidth().height(48.dp)) {
                if (size.width <= 0f || curve.points.size < 2) return@Canvas
                // The 50% line is the horizon the due date is allowed to cross.
                drawLine(
                    color = gridColor,
                    start = Offset(0f, size.height / 2f),
                    end = Offset(size.width, size.height / 2f),
                    strokeWidth = 1f,
                )
                val path = Path()
                curve.points.forEachIndexed { index, point ->
                    val x = size.width * index / (curve.points.size - 1f)
                    val y = (size.height * (1f - point.retrievability.toFloat())).coerceIn(0f, size.height)
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                curve.dueFraction?.let { fraction ->
                    val x = size.width * fraction
                    drawLine(
                        color = dueColor,
                        start = Offset(x, 0f),
                        end = Offset(x, size.height),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(curve.spanLabel(), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(
                    snapshot?.let { localizedMasteryStatus(it, now) } ?: uiText("Not measured yet"),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (snapshot != null && now >= snapshot.dueAtEpochMs) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Text(
                "${curve.reviewCount} review(s) · the line is read at 50% recall probability",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Learner answer in red, stored answer in green, shared prefix/suffix kept neutral. */
@Composable
private fun AnswerComparison(prefix: String, learner: String, expected: String, suffix: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(uiText("Your answer"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            text = prefix + learner + suffix,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
        )
        Text(uiText("Stored answer"), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(expected, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun MasteryBadge(snapshot: StudyMasterySnapshot, now: Long) {
    Surface(shape = com.halo.app.ui.design.HaloShapes.control, color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
            Text(
                if (snapshot.isMeasured) uiText("Mastery %1\$d%%", snapshot.masteryPercent) else uiText("Mastery —"),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "${localizedMasteryStatus(snapshot, now)} · ${uiText("Memory: %1\$s", localizedMasteryStability(snapshot))}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** App-owned metadata only; never translate stored questions, answers or source locators. */
@Composable
private fun localizedMasteryStatus(snapshot: StudyMasterySnapshot, now: Long): String = when {
    !snapshot.isMeasured -> uiText("New card")
    now >= snapshot.dueAtEpochMs -> uiText("Due now")
    else -> uiText("Due in %1\$dd", ((snapshot.dueAtEpochMs - now) / StudyMasteryModel.DAY_MS).coerceAtLeast(0))
}

@Composable
private fun localizedMasteryStability(snapshot: StudyMasterySnapshot): String = when {
    !snapshot.isMeasured -> uiText("Not measured yet")
    snapshot.stabilityDays < 1.0 -> uiText("less than a day")
    snapshot.stabilityDays < 2.0 -> uiText("about 1 day")
    snapshot.stabilityDays < 31.0 -> uiText("about %1\$d days", snapshot.stabilityDays.roundToInt())
    else -> uiText("about %1\$d months", (snapshot.stabilityDays / 30.4).roundToInt())
}

/** Learner-owned recall choices; no result is selected automatically. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudyRecallActions(
    enabled: Boolean,
    onNotYet: () -> Unit,
    onKnow: () -> Unit,
    modifier: Modifier = Modifier,
    onAlmost: () -> Unit,
) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.5f) 1 else 3) {
        com.halo.app.ui.components.HaloActionButton(onClick = onNotYet, enabled = enabled,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp), style = com.halo.app.ui.components.HaloActionStyle.SECONDARY) {
            Text(uiText("Again"))
        }
        com.halo.app.ui.components.HaloActionButton(onClick = onAlmost, enabled = enabled,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp), style = com.halo.app.ui.components.HaloActionStyle.TONAL) {
            Text(uiText("Almost"))
        }
        com.halo.app.ui.components.HaloActionButton(onClick = onKnow, enabled = enabled,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(uiText("I knew it")) }
    }
}

@Composable
private fun CardMeaningComparisonAction(itemId: String, answer: String, enabled: Boolean, model: StudyViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = { model.compareCardMeaning(itemId) }, enabled = enabled && answer.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(uiText("Compare meaning with AI")) }
        Text(uiText("Uses this card and your answer with a permitted model. AI feedback does not grade or schedule the card."),
            style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun CardMeaningFeedback(result: CardReviewResult) {
    result.meaningComparison?.let { feedback ->
        Text(uiText("Compare with halo’s answer"), style = MaterialTheme.typography.titleSmall)
        result.meaningExecutionLabel?.let { Text(uiText(it), style = MaterialTheme.typography.labelMedium) }
        Text(feedback, style = MaterialTheme.typography.bodyMedium)
        com.halo.app.ui.components.HaloReadAloud(feedback)
    }
}
