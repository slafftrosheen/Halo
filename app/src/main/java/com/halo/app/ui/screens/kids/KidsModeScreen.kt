package com.halo.app.ui.screens.kids

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloVoiceTextActions
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.presence.HaloSignalFace
import com.halo.app.ui.presence.HaloSignalPresentation
import com.halo.app.ui.presence.HaloSignalState
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.fx.haloTrace
import com.halo.app.ui.fx.haloStateAura
import com.halo.app.ui.fx.light
import com.halo.app.ui.state.toSignalPresentation
import com.halo.app.ui.screens.home.HomeViewModel
import com.halo.app.ui.screens.study.StudyHomeViewModel
import com.halo.app.ui.screens.study.StudyViewModel
import com.halo.app.ui.screens.study.shouldCelebrateStudyCompletion
import com.halo.app.ui.fx.HaloFxAnimation
import com.halo.app.ui.fx.HaloFxMoment
import com.halo.app.ui.theme.HaloGuidanceAmount
import com.halo.app.ui.theme.HaloLookMotion
import com.halo.app.ui.theme.LocalHaloVisualOverride
import com.halo.app.ui.theme.rememberVisualPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.CoroutineStart
import com.halo.sdk.runtime.study.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/** One learning workspace, backed by the real Study and canonical Home/tool pipelines. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable fun KidsModeScreen(home: HomeViewModel, onMicrophone: () -> Unit, onOpenCanvas: ((String) -> Unit)? = null,
    onOpenTool: ((String) -> Unit)? = null, requestedEntry: String? = null,
    homeworkPhotoTicket: String? = null,
    onRequestedEntryConsumed: () -> Unit = {}) {
    val appearance by ManualDependencyGraph.kidsPreferences.appearance.collectAsStateWithLifecycle()
    val visual = rememberVisualPreferences()
    val still = appearance.still || visual.lessMotion
    val kidsVisual = visual.copy(lessMotion = still,
        motionLevel = if (still) HaloLookMotion.STILL else HaloLookMotion.GENTLE,
        guideLight = false, guidanceAmount = HaloGuidanceAmount.OFF)
    CompositionLocalProvider(com.halo.app.ui.components.LocalPrivateSpeech provides false,
        LocalHaloVisualOverride provides kidsVisual) {
        KidsBrandTheme { KidsModeContent(home, onMicrophone, onOpenCanvas, appearance, onOpenTool,
            requestedEntry, homeworkPhotoTicket, onRequestedEntryConsumed) }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable private fun KidsModeContent(home: HomeViewModel, onMicrophone: () -> Unit, onOpenCanvas: ((String) -> Unit)?,
    appearance: KidsPresentationSettings, onOpenTool: ((String) -> Unit)?, requestedEntry: String?,
    homeworkPhotoTicket: String?, onRequestedEntryConsumed: () -> Unit) {
    val scope = rememberCoroutineScope()
    val hosted = com.halo.app.ui.presence.LocalShellHaloOrb.current
    val project: KidsProjectViewModel = viewModel()
    val projectState by project.state.collectAsStateWithLifecycle()
    val family = ManualDependencyGraph.kidsPreferences
    val cardsShelf by family.cards.state.collectAsStateWithLifecycle()
    LaunchedEffect(family) { family.cards.load() }
    val homework = family.homework
    val schedule by homework.settings.collectAsStateWithLifecycle()
    val homeworkTime = rememberKidsHomeworkTime(homework)
    val pause by ManualDependencyGraph.haloPause.state.collectAsStateWithLifecycle()
    var homeworkRevision by remember { mutableStateOf<Long?>(null) }
    var homeworkOpening by remember { mutableIntStateOf(0) }
    val retainedWorksheet = remember(schedule) { com.halo.app.ui.screens.study.CoachWorksheetProgress() }
    var pendingHomeworkPhoto by remember { mutableStateOf<String?>(null) }
    var adventureRequested by remember { mutableStateOf(false) }
    var adventureRequestedDay by rememberSaveable { mutableStateOf<String?>(null) }
    var bookOpen by rememberSaveable { mutableStateOf(false) }
    fun homeworkAllowed(): Boolean {
        val revision = homeworkRevision ?: return false
        return family.enabled.value && !ManualDependencyGraph.isHaloPaused() &&
            homework.settings.value?.includes(java.time.LocalTime.now()) == true &&
            runCatching { family.requirePresentation(revision) }.isSuccess
    }
    LaunchedEffect(homeworkTime, pause.paused) {
        if (!homeworkTime || pause.paused) { homeworkRevision = null; pendingHomeworkPhoto = null }
        if (!homeworkTime || pause.paused) retainedWorksheet.replace(emptyList())
        if (homeworkTime || pause.paused) { adventureRequested = false; adventureRequestedDay = null }
    }
    val appMode by ManualDependencyGraph.privacyModes.mode.collectAsStateWithLifecycle()
    var showHandDemo by remember { mutableStateOf(false) }
    if (showHandDemo && appearance.handDemos) {
        com.halo.app.ui.zone6.KidsChoiceGestureDemo { showHandDemo = false }
    }
    val cloudGrant = appMode == com.halo.app.ai.PrivacyMode.CLOUD && ManualDependencyGraph.privacyModes.sharingAcknowledged
    val listState = rememberLazyListState()
    var voiceSheet by rememberSaveable { mutableStateOf(false) }
    var helpSheet by rememberSaveable { mutableStateOf(false) }
    var voiceTarget by rememberSaveable { mutableStateOf("TOPIC") }
    var voiceTargetSession by rememberSaveable { mutableStateOf<String?>(null) }
    var voiceRequest by remember { mutableLongStateOf(0) }
    var voiceNotice by remember { mutableStateOf<String?>(null) }
    val discoveryHint = uiText("You can choose an answer or skip this question.")
    val nextStepNotice = uiText("Choose Next step when you want to continue.")
    var commandHeard by remember { mutableStateOf("") }
    var sourcesExpanded by rememberSaveable { mutableStateOf(false) }
    val fieldActivity by com.halo.app.ui.components.VoiceFieldCancellation.activeFields.collectAsStateWithLifecycle()
    var topic by rememberSaveable { mutableStateOf("") }
    var destination by rememberSaveable { mutableStateOf(KidsDestination.HOME) }
    var activeLesson by rememberSaveable { mutableStateOf<String?>(null) }
    var finishedLessonsOpen by rememberSaveable { mutableStateOf(false) }
    var allowStartedLesson by remember { mutableStateOf(false) }
    var startTutor by remember { mutableStateOf(false) }
    var optionsOpen by remember { mutableStateOf(false) }
    var colours by rememberSaveable { mutableStateOf(false) }
    var skyPicker by rememberSaveable { mutableStateOf(false) }
    var saveError by remember { mutableStateOf(false) }
    val starter: StudyHomeViewModel = viewModel(key = "kids-study-home", factory = StudyHomeViewModel.Factory(
        ManualDependencyGraph.studyUseCases, ManualDependencyGraph.workspaceRepository, ManualDependencyGraph.workspaceFileRepository,
        ManualDependencyGraph.studySourceResolver, ManualDependencyGraph.studyLessonStore,
        executionStorage = ManualDependencyGraph.storage))
    val busy by starter.busy.collectAsStateWithLifecycle()
    val notice by starter.notice.collectAsStateWithLifecycle()
    val sessions by starter.sessions.collectAsStateWithLifecycle()
    val finishedLessons by starter.completedChildLessons.collectAsStateWithLifecycle()
    val studyReads by starter.reads.collectAsStateWithLifecycle()
    val selectedMaterial by starter.selectedIds.collectAsStateWithLifecycle()
    fun startLearning(value: String) {
        if (busy || pause.paused || (value.isBlank() && selectedMaterial.isEmpty())) return
        allowStartedLesson = true
        starter.startChildLesson(value)
    }
    LaunchedEffect(starter) { starter.navigation.collectLatest {
        if (allowStartedLesson) { activeLesson = it; destination = KidsDestination.LEARN; startTutor = true }
        allowStartedLesson = false
    } }
    val lesson: StudyViewModel? = activeLesson?.let { id -> viewModel(key = "kids-lesson-$id", factory = StudyViewModel.Factory(
        id, ManualDependencyGraph.studyUseCases, ManualDependencyGraph.studyTutorGateway,
        notes = ManualDependencyGraph.notebookUseCases, lessons = ManualDependencyGraph.studyLessonStore,
        workspace = ManualDependencyGraph.workspaceRepository, readerStorage = ManualDependencyGraph.storage)) }
    val learningState = lesson?.uiState?.collectAsStateWithLifecycle()?.value
    // Old saved Ask routes enter the guided local learning flow.
    LaunchedEffect(destination) { if (destination == KidsDestination.ASK) destination = KidsDestination.LEARN }
    DisposableEffect(lesson) { onDispose { lesson?.cancelTurn("Left Kids lesson"); lesson?.stopReading("Left Kids lesson") } }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycle, lesson) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) { lesson?.stopReading("Kids page hidden"); home.cancelVoiceInput() }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    var previousCloudGrant by remember { mutableStateOf(cloudGrant) }
    LaunchedEffect(cloudGrant) {
        if (previousCloudGrant && !cloudGrant) {
            project.stop()
            lesson?.cancelTurn("Parent turned off cloud sharing")
            home.cancelSession()
        }
        previousCloudGrant = cloudGrant
    }
    LaunchedEffect(destination, activeLesson, learningState?.turns?.lastOrNull()?.id, projectState.editing) {
        if (destination != KidsDestination.HOME) listState.scrollToItem(0)
    }
    if (colours) ModalBottomSheet(onDismissRequest = { colours = false }) {
        com.halo.app.ui.screens.settings.PaletteControls()
        Spacer(Modifier.height(24.dp))
    }
    if (skyPicker) KidsSkyPicker(appearance, ManualDependencyGraph.kidsPreferences::chooseSky) { skyPicker = false }
    val stopActions: () -> Unit = {
        // Stop is global for the Kids flow: invalidate field STT, pending permission
        // callbacks and camera intake before cancelling model/reader work.
        com.halo.app.ui.components.VoiceFieldCancellation.stop()
        voiceRequest = 0
        homeworkRevision = null
        pendingHomeworkPhoto = null
        allowStartedLesson = false
        startTutor = false
        starter.cancelStart()
        home.cancelSession()
        project.stop()
        lesson?.cancelTurn("Stopped by learner")
        lesson?.stopReading()
    }
    val openHomework: () -> Unit = {
        if (homeworkTime && family.enabled.value && !ManualDependencyGraph.isHaloPaused()) {
            stopActions()
            homeworkRevision = runCatching { family.presentationRevision() }.getOrNull()
            if (homeworkRevision != null) homeworkOpening++
        }
    }
    val consumeEntry by rememberUpdatedState(onRequestedEntryConsumed)
    LaunchedEffect(requestedEntry, homeworkPhotoTicket, schedule, homeworkTime, pause.paused) {
        if (requestedEntry != null && schedule != null) {
            destination = KidsDestination.HOME
            if (family.enabled.value && !pause.paused) {
                if (requestedEntry == "homework" && homeworkTime) {
                    openHomework()
                    if (homeworkRevision != null) {
                        if (homeworkPhotoTicket != null) retainedWorksheet.replace(emptyList())
                        pendingHomeworkPhoto = homeworkPhotoTicket
                    }
                }
                if (requestedEntry == "adventure" && !homeworkTime) {
                    stopActions()
                    adventureRequestedDay = null
                    adventureRequested = true
                }
            }
            consumeEntry()
        }
    }
    if (homeworkTime && !pause.paused && homeworkRevision != null) key(homeworkOpening) {
        com.halo.app.ui.screens.study.LocalPhotoCoachSheet(child = true, allowed = ::homeworkAllowed,
            acceptsQuestion = { it.operation in homework.settings.value?.subjects.orEmpty() },
            retainedWorksheet = retainedWorksheet,
            reviewedPhotoTicket = pendingHomeworkPhoto, onReviewedPhotoConsumed = { pendingHomeworkPhoto = null },
            onDismiss = { homeworkRevision = null; pendingHomeworkPhoto = null }, keepHomeworkPhoto = { bitmap ->
                val revision = requireNotNull(homeworkRevision)
                homework.keepPhoto(bitmap) {
                    family.requirePresentation(revision)
                    check(family.enabled.value && !ManualDependencyGraph.isHaloPaused())
                }
            }, onProgress = { result ->
                val revision = homeworkRevision
                if (revision != null) scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        homework.updateSummary(result) {
                            family.requirePresentation(revision)
                            check(family.enabled.value && !ManualDependencyGraph.isHaloPaused())
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                    catch (_: Exception) { saveError = true }
                }
            })
    }
    if (bookOpen) ModalBottomSheet(onDismissRequest = { bookOpen = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 650.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())
            .navigationBarsPadding().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.halo11_coach_my_book), style = MaterialTheme.typography.headlineSmall)
            KidsBook(family.cards, finishedLessons, canResume = !homeworkTime && !pause.paused,
                onResume = { day ->
                    bookOpen = false
                    destination = KidsDestination.HOME
                    adventureRequestedDay = day.toString()
                    adventureRequested = true
                    scope.launch { listState.scrollToItem(0) }
                },
                onLesson = { id ->
                    bookOpen = false
                    activeLesson = id
                    startTutor = false
                    destination = KidsDestination.LEARN
                })
            if ("completed-child-lessons" in studyReads.failed) TextButton(onClick = starter::retryReads) {
                Text(uiText("Retry loading finished Study lessons"))
            }
            TextButton({ bookOpen = false }) { Text(uiText("Close")) }
        }
    }
    fun openVoice(speak: Boolean) {
        stopActions()
        voiceNotice = null
        voiceTarget = when {
            destination == KidsDestination.CREATE && projectState.editing -> "DRAFT"
            destination == KidsDestination.CREATE -> "IDEA"
            destination == KidsDestination.LEARN && activeLesson != null -> "ANSWER"
            else -> "TOPIC"
        }
        voiceTargetSession = activeLesson
        if (voiceTarget == "TOPIC") {
            if (destination == KidsDestination.HOME) {
                starter.selectedIds.value.toList().forEach(starter::remove)
                topic = ""; sourcesExpanded = false
            }
            activeLesson = null; destination = KidsDestination.LEARN
        }
        voiceSheet = true
        voiceRequest = if (speak) System.nanoTime().coerceAtLeast(1) else 0
    }
    fun applyVoice(value: String) {
        when (voiceTarget) {
            "IDEA" -> project.editIdea(value)
            "DRAFT" -> project.editDraft(value)
            "ANSWER" -> if (activeLesson == voiceTargetSession) lesson?.setDraft(value)
                else { voiceNotice = "The learning step changed. Open voice input again." }
            else -> topic = value.take(300)
        }
    }
    fun chooseExplanationDepth(depth: com.halo.app.study.StudyExplanationDepth) {
        val model = lesson ?: return
        val state = model.uiState.value
        if (state.isFinished) { voiceNotice = "Lesson completed"; return }
        if (state.loading || state.isGenerating || state.isSubmitting || state.savingSummary || state.comparingCards.isNotEmpty()) {
            voiceNotice = "Finish the current learning step first."
            return
        }
        model.setExplanationDepth(depth)
        voiceNotice = nextStepNotice
        helpSheet = false
    }
    fun command(value: String) {
        commandHeard = value
        val normalized = value.trim().lowercase(java.util.Locale.ROOT).trim('.', '!', '?')
        if (lesson == null && normalized !in setOf("stop", "стоп", "apturi", "zatrzymaj")) {
            voiceNotice = "Start a lesson to use this command."
            return
        }
        if (normalized !in setOf("stop", "стоп", "apturi", "zatrzymaj") &&
            lesson?.uiState?.value?.session?.id != activeLesson) {
            voiceNotice = "The learning step changed. Open voice input again."
            return
        }
        when (normalized) {
            "stop", "стоп", "apturi", "zatrzymaj" -> { stopActions(); helpSheet = false }
            "hint", "подсказка", "padoms", "wskazówka" -> if (lesson != null) {
                if (lesson.uiState.value.journey.stage == com.halo.app.ui.screens.study.LearningStage.DISCOVER) {
                    voiceNotice = discoveryHint; lesson.readLearningPrompt(discoveryHint)
                } else { lesson.requestGuidance(TutorStage.HINT); helpSheet = false }
            }
            "repeat", "повтори", "atkārto", "powtórz" -> lesson?.uiState?.value?.turns?.lastOrNull()?.let { lesson.readTurnAloud(it); helpSheet = false }
            "simpler", "simpler explanation", "explain more simply", "проще", "объясни проще", "vienkāršāk", "izskaidro vienkāršāk", "prościej", "wyjaśnij prościej" ->
                chooseExplanationDepth(com.halo.app.study.StudyExplanationDepth.SIMPLER)
            "more detail", "deeper explanation", "подробнее", "объясни подробнее", "sīkāk", "plašāk", "vairāk detaļu", "dokładniej", "więcej szczegółów" ->
                chooseExplanationDepth(com.halo.app.study.StudyExplanationDepth.DEEPER)
            "usual detail", "normal detail", "как обычно", "обычная подробность", "kā parasti", "parastais detalizējums", "jak zwykle", "zwykły poziom szczegółowości" ->
                chooseExplanationDepth(com.halo.app.study.StudyExplanationDepth.BALANCED)
            "next step", "следующий шаг", "nākamais solis", "następny krok" -> if (lesson != null) {
                if (lesson.uiState.value.journey.stage == com.halo.app.ui.screens.study.LearningStage.DISCOVER) {
                    lesson.skipKnowledgeProbe()
                    voiceNotice = nextStepNotice
                }
                else if (lesson.uiState.value.journey.exercises.any { it.id == lesson.uiState.value.session?.currentExerciseId && it.finished })
                    lesson.nextHomeworkExercise()
                else lesson.advance()
                helpSheet = false
            }
            else -> voiceNotice = "Try: hint, repeat, next step, simpler, more detail, or stop."
        }
    }
    val voiceEditor: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val value = when (voiceTarget) { "IDEA" -> projectState.idea; "DRAFT" -> projectState.draft; "ANSWER" -> learningState?.draft.orEmpty(); else -> topic }
            val label = uiText(when (voiceTarget) { "IDEA" -> "My idea"; "DRAFT" -> "My project"; "ANSWER" -> "My thinking"; else -> "What would you like to learn?" })
            Text(label, style = MaterialTheme.typography.titleLarge)
            HaloTextField(value = value, onValueChange = ::applyVoice, kind = VoiceFieldKind.TEXT,
                label = { Text(label) }, minLines = 2, maxLines = 6,
                maxChars = when (voiceTarget) { "TOPIC" -> 300; "IDEA" -> 600; else -> 12000 },
                dictationRequest = voiceRequest, onRequestConsumed = { voiceRequest = 0 })
            voiceNotice?.let { Text(uiText(it)) }
            if (voiceTarget == "TOPIC") KidsPrimaryButton(onClick = {
                voiceSheet = false
                voiceRequest = 0
                startLearning(value)
            }, enabled = !busy && (value.isNotBlank() || selectedMaterial.isNotEmpty()),
                modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText("Start lesson")) }
            else KidsPrimaryButton(onClick = { voiceSheet = false; voiceRequest = 0 },
                modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText("Done")) }
        }
    }
    if (voiceSheet && !hosted) ModalBottomSheet(onDismissRequest = { voiceSheet = false; voiceRequest = 0 }) { voiceEditor() }
    if (helpSheet) ModalBottomSheet(onDismissRequest = { helpSheet = false }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(uiText("What can I say?"), style = MaterialTheme.typography.titleLarge)
            Text(uiText("During a lesson: hint, repeat, next step, simpler, more detail, or stop. The same actions are available below."))
            key(activeLesson, learningState?.session, learningState?.journey, learningState?.draft,
                learningState?.turns?.lastOrNull()?.id, learningState?.sources?.map { it.objectId to it.version }) {
                HaloVoiceTextActions(text = "", onText = {}, onCommand = ::command)
            }
            if (commandHeard.isNotBlank()) Text(commandHeard)
            voiceNotice?.let { Text(uiText(it)) }
            listOf("Hint", "Repeat", "Next step", "Stop").forEachIndexed { index, label ->
                TextButton(onClick = { command(listOf("hint", "repeat", "next step", "stop")[index]) },
                    enabled = index == 3 || lesson != null, modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText(label)) }
            }
            if (lesson != null && learningState != null)
                com.halo.app.ui.screens.study.StudyExplanationOptions(learningState, lesson, kids = true)
        }
    }
    val signal = when {
        fieldActivity.isNotEmpty() -> HaloSignalPresentation(
            state = HaloSignalState.CAPTURING, glyph = HaloGlyph.LISTEN, label = "Voice input")
        learningState?.reader?.speaking == true -> HaloSignalPresentation(
            state = HaloSignalState.SPEAKING, glyph = HaloGlyph.SPEAK, label = "Reading aloud")
        learningState?.isGenerating == true || projectState.operation == "GENERATING" -> HaloSignalPresentation(
            state = HaloSignalState.THINKING, glyph = HaloGlyph.THINK, label = "Thinking")
        learningState?.reader?.preparing == true -> HaloSignalPresentation(
            state = HaloSignalState.WAITING, glyph = HaloGlyph.SPEAK, label = "Preparing voice")
        else -> HaloSignalPresentation(label = "Ready")
    }
    KidsShellOrbBinding(signal,
        busy = fieldActivity.isNotEmpty() || learningState?.reader?.speaking == true ||
            learningState?.isGenerating == true || projectState.busy || busy || homeworkRevision != null,
        onTalk = { openVoice(true) }, onStop = stopActions)
    val openOptions = rememberKidsOptionsAction({ colours = true }, onDisclosureChanged = { optionsOpen = it }) {
        stopActions()
        scope.launch {
            try { ManualDependencyGraph.kidsPreferences.setEnabled(false) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { saveError = true }
        }
    }
    KidsSystemBack(destination, voiceSheet, onStop = stopActions,
        onCloseInput = { voiceSheet = false; voiceRequest = 0 }, onHome = { destination = KidsDestination.HOME })
    val status = when {
        learningState?.reader?.speaking == true -> "Reading aloud"
        fieldActivity.isNotEmpty() -> "Voice input"
        projectState.operation == "SAVING" -> "Saving…"
        learningState?.isGenerating == true || projectState.operation == "GENERATING" -> "Preparing the next step"
        else -> "Talk or type"
    }
    KidsZoneBinding(destination, learningState?.session?.goal, status,
        saving = projectState.operation == "SAVING",
        busy = fieldActivity.isNotEmpty() || learningState?.reader?.speaking == true ||
            learningState?.isGenerating == true || projectState.busy || busy || homeworkRevision != null ||
            bookOpen || voiceSheet || helpSheet || colours || optionsOpen || skyPicker,
        onType = { openVoice(false) }, onHelp = { voiceNotice = null; helpSheet = true },
        onStop = stopActions, onGrownUp = openOptions)
    val lightState = when {
        fieldActivity.isNotEmpty() -> HaloSignalState.LISTENING
        learningState?.isGenerating == true || projectState.operation == "GENERATING" -> HaloSignalState.THINKING
        else -> HaloSignalState.IDLE
    }
    Box(Modifier.fillMaxSize().background(com.halo.app.ui.theme.haloWorkspaceBackground())
        .haloStateAura(lightState.light(), MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.tertiary, MaterialTheme.colorScheme.error)) {
        if (!rememberVisualPreferences().higherContrast) KidsSkyArtwork(appearance.sky, Modifier.matchParentSize(),
            backdrop = true, still = appearance.still, ambient = when (lightState) {
                HaloSignalState.LISTENING -> com.halo.app.wallpaper.HaloAmbient.LISTENING
                HaloSignalState.THINKING -> com.halo.app.wallpaper.HaloAmbient.WORKING
                else -> com.halo.app.wallpaper.HaloAmbient.IDLE
            })
        Column(Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally) {

        LazyColumn(Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth(), state = listState,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (voiceSheet && hosted) item(key = "voice-editor") { voiceEditor() }
            else {
            if (!hosted) item(key = "header") {
                if (destination == KidsDestination.HOME)
                    KidsHomeHero(signal, { openVoice(true) }, openOptions, stopActions,
                        showStop = signal.state in setOf(HaloSignalState.THINKING, HaloSignalState.SPEAKING, HaloSignalState.WAITING))
                else KidsActivityHeader(destination, signal, lessonTitle = learningState?.session?.goal,
                    onBack = { stopActions(); destination = KidsDestination.HOME }, onStop = stopActions)
            }
            if (saveError) item(key = "save-error") {
                Text(uiText("Could not save your change. Try again."), color = MaterialTheme.colorScheme.error)
            }
            if (destination == KidsDestination.HOME) item(key = "kids-daily-activity") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(uiText("Hi there!"), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                    TextButton(onClick = { bookOpen = true }, modifier = Modifier.heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.halo11_coach_adventure_book))
                    }
                }
                KidsFocusTimer(pause.paused)
                if (homeworkTime) KidsPrimaryButton(openHomework, Modifier.fillMaxWidth(), enabled = !pause.paused) {
                    Text(stringResource(R.string.halo11_coach_homework))
                } else if (schedule != null && !pause.paused) KidsAdventureHome(family.cards,
                    requested = adventureRequested, requestedDay = adventureRequestedDay,
                    onRequestHandled = { adventureRequested = false; adventureRequestedDay = null }, onBook = { bookOpen = true })
            }
            if (destination == KidsDestination.HOME) item(key = "choices") {
                val recent = sessions.filter {
                    it.learnerLevel in setOf(StudyLearnerLevel.PRIMARY, StudyLearnerLevel.EARLY_PRIMARY)
                }.maxByOrNull { it.updatedAtEpochMs }
                val hasProject = projectState.editing || projectState.kind != null || projectState.noteId != null
                KidsHomeChoices(
                    recentLessonTitle = recent?.let { it.goal?.takeIf(String::isNotBlank) ?: uiText("My lesson") },
                    projectTitle = if (hasProject) projectState.idea.ifBlank { uiText("My project") } else null,
                    onIdentify = onOpenTool?.let { open -> { stopActions(); open("kids_scan") } },
                    age = cardsShelf?.age ?: KidsAgeBand.PRIMARY,
                ) { selected ->
                    if (selected == KidsDestination.ASK) {
                        activeLesson = null
                        topic = ""
                        starter.selectedIds.value.toList().forEach(starter::remove)
                        openVoice(false)
                    } else {
                        if (selected == KidsDestination.LEARN) {
                            activeLesson = recent?.id
                            topic = ""
                            sourcesExpanded = false
                            if (recent == null) starter.selectedIds.value.toList().forEach(starter::remove)
                        }
                        destination = selected
                    }
                }
            }
            if (destination == KidsDestination.HOME) item(key = "kids-home-options") {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (onOpenTool != null) TextButton(onClick = { stopActions(); onOpenTool("kids_day") },
                        modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText("My day")) }
                    OutlinedButton(onClick = { skyPicker = true }, modifier = Modifier.heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.kids_sky_picker))
                    }
                    if (appearance.handDemos && appearance.preReader) TextButton(
                        onClick = { showHandDemo = true }, modifier = Modifier.heightIn(min = 56.dp)) {
                        Text(stringResource(R.string.coach_watch))
                    }
                    if (hosted) OutlinedButton(onClick = openOptions, modifier = Modifier.heightIn(min = 56.dp)) {
                        HaloIcon(HaloGlyph.SECURITY, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(uiText("Grown-up space"))
                    }
                }
            }
            if (destination == KidsDestination.LEARN) item(key = "learn") {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (lesson == null) {
                        if (finishedLessons.isNotEmpty() || "completed-child-lessons" in studyReads.failed) {
                            OutlinedButton(onClick = { finishedLessonsOpen = !finishedLessonsOpen },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                                Text(uiText(if (finishedLessonsOpen) "Hide finished lessons" else "Finished lessons"))
                            }
                            if (finishedLessonsOpen) {
                                finishedLessons.forEach { session ->
                                    TextButton(onClick = { activeLesson = session.id },
                                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                                        Text(session.goal?.takeIf(String::isNotBlank) ?: uiText("My lesson"))
                                    }
                                }
                                if ("completed-child-lessons" in studyReads.failed) TextButton(onClick = starter::retryReads) {
                                    Text(uiText("Try loading finished lessons again"))
                                }
                            }
                        }
                        KidsLearningStart(topic, { topic = it }, busy, { startLearning(topic) },
                            hasMaterial = selectedMaterial.isNotEmpty())
                        TextButton(onClick = { sourcesExpanded = !sourcesExpanded }, modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText("Material")) }
                        if (sourcesExpanded) KidsLearningSources(starter, topic, openHomework.takeIf { homeworkTime })
                        sessions.filter { it.learnerLevel in setOf(StudyLearnerLevel.PRIMARY, StudyLearnerLevel.EARLY_PRIMARY) }.take(2).forEach { session ->
                            OutlinedButton(onClick = { activeLesson = session.id }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(session.goal ?: uiText("Continue learning")) }
                        }
                    } else {
                        KidsLesson(lesson, startTutor, blocking = voiceSheet || helpSheet || colours || optionsOpen,
                            readAloud = appearance.readAloud, pictures = appearance.preReader) { startTutor = false }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { activeLesson = null; finishedLessonsOpen = false },
                                modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText("Choose another topic")) }
                            if (finishedLessons.isNotEmpty()) TextButton(
                                onClick = { activeLesson = null; finishedLessonsOpen = true },
                                modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText("Finished lessons")) }
                        }
                    }
                    notice?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error) }
                }
            }
            if (destination == KidsDestination.CREATE) item(key = "create") {
                KidsCard { KidsCreateFlow(project, onOpenCanvas) }
            }
            }
        }
        KidsVoiceDock(status = status, busy = fieldActivity.isNotEmpty() || learningState?.reader?.speaking == true || learningState?.isGenerating == true || projectState.busy,
            saving = projectState.operation == "SAVING", onSpeak = { openVoice(true) }, onType = { openVoice(false) },
            onStop = stopActions, onHelp = { voiceNotice = null; helpSheet = true })
        }
    }
}

@Composable internal fun KidsCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = com.halo.app.ui.design.HaloShapes.card,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun KidsModeHeader(signal: com.halo.app.ui.presence.HaloSignalPresentation,
    onListen: () -> Unit, onColours: () -> Unit, onExit: () -> Unit, onStop: () -> Unit,
    saveError: Boolean = false) {
    val openOptions = rememberKidsOptionsAction(onColours, onExit = onExit)
    KidsHomeHero(signal, onListen, openOptions, onStop,
        showStop = signal.state in setOf(HaloSignalState.THINKING, HaloSignalState.SPEAKING, HaloSignalState.WAITING))
    if (saveError) Text(uiText("Could not save your change. Try again."), color = MaterialTheme.colorScheme.error)
}

/** Presentation can move; the original Android credential owner still grants parent access. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun rememberKidsOptionsAction(onColours: () -> Unit,
    onDisclosureChanged: (Boolean) -> Unit = {}, onExit: () -> Unit): () -> Unit {
    var options by remember { mutableStateOf(false) }
    var gateNotice by remember { mutableStateOf(false) }
    var credentialOpen by remember { mutableStateOf(false) }
    var handBack by remember { mutableStateOf(false) }
    val disclosure by rememberUpdatedState(onDisclosureChanged)
    SideEffect { disclosure(options || gateNotice || credentialOpen || handBack) }
    DisposableEffect(Unit) { onDispose { disclosure(false) } }
    LaunchedEffect(options || handBack) {
        if (options || handBack) {
            delay(120_000)
            options = false
            handBack = false
        }
    }
    val openOptions = rememberKidsGrownUpGate({ options = true }, { gateNotice = true }, { credentialOpen = it })
    if (gateNotice) AlertDialog(onDismissRequest = { gateNotice = false },
        title = { Text(uiText("Grown-up space")) },
        text = { Text(uiText("Ask a grown-up to set a device PIN or password in Android settings first.")) },
        confirmButton = { TextButton(onClick = { gateNotice = false }) { Text(uiText("OK")) } })
    if (options) ModalBottomSheet(onDismissRequest = { options = false }) {
        Column(Modifier.fillMaxWidth().heightIn(max = 600.dp)
            .verticalScroll(androidx.compose.foundation.rememberScrollState())
            .navigationBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.kd13_grown_up_space), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.kd13_grown_up_locks), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { options = false; handBack = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(uiText("Full halo"))
            }
            val preferences = ManualDependencyGraph.kidsPreferences
            val cards by preferences.cards.state.collectAsStateWithLifecycle()
            LaunchedEffect(preferences.cards) { preferences.cards.load() }
            val today = java.time.LocalDate.now()
            val topics = cards?.adventures.orEmpty().filter { page ->
                page.day in today.minusDays(6)..today && page.done.isNotEmpty()
            }.groupBy { it.topic }
            if (topics.isNotEmpty()) {
                Text(stringResource(R.string.kd13_past_week), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.kd13_week_sub), style = MaterialTheme.typography.bodySmall)
                for ((topic, pages) in topics) {
                    Text(stringResource(adventureTitle(topic)), style = MaterialTheme.typography.labelLarge)
                    if (pages.any { it.drawing.isNotEmpty() }) Text(stringResource(R.string.kd13_week_made),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            val appearance by preferences.appearance.collectAsStateWithLifecycle()
            KidsAppearanceControls(appearance, preferences::applyGrownUpAppearance)
            com.halo.app.ui.toolkit.KidsPictureToolSettings(preferences.pictureTools)
            val familyRevision = remember { runCatching { preferences.presentationRevision() }.getOrNull() }
            if (familyRevision != null) KidsCardSettings(preferences.cards) { preferences.requirePresentation(familyRevision) }
            if (familyRevision != null) KidsHomeworkSettings(preferences.homework,
                    requireAuthority = { preferences.requirePresentation(familyRevision) }) { previous, next ->
                preferences.configureHomework(familyRevision, previous, next)
            }
            com.halo.app.ui.components.PrivacyModeControl(detail = true)
            Text(uiText("An adult should help with these settings."),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { options = false; onColours() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(uiText("Colours"))
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (handBack) AlertDialog(
        onDismissRequest = { handBack = false },
        icon = { com.halo.app.ui.theme.v13.Halo13Animation(
            com.halo.app.ui.theme.v13.Halo13Motion.HAND_BACK, Modifier.size(84.dp)) },
        title = { Text(uiText("Full halo")) },
        confirmButton = { TextButton(onClick = { handBack = false; onExit() }) { Text(uiText("Continue")) } },
        dismissButton = { TextButton(onClick = { handBack = false }) { Text(uiText("Cancel")) } },
    )
    return openOptions
}

@Composable internal fun KidsLearningStart(topic: String, onTopic: (String) -> Unit, busy: Boolean, onStart: () -> Unit,
    hasMaterial: Boolean = false) {
    Text(uiText("What would you like to learn?"), style = MaterialTheme.typography.titleLarge)
    HaloTextField(value = topic, onValueChange = { onTopic(it.take(400)) }, kind = VoiceFieldKind.SHORT,
        label = { Text(uiText("Topic or question")) }, modifier = Modifier.fillMaxWidth(), enabled = !busy, maxChars = 400)
    KidsPrimaryButton(onClick = onStart, enabled = !busy && (topic.isNotBlank() || hasMaterial),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        Text(uiText(if (busy) "Starting lesson…" else "Start lesson"))
    }
}

/** A kids celebration must follow the same durable lifecycle as ordinary Study. */
internal fun kidsLessonCanFinish(
    lifecycle: StudySessionLifecycle?,
    busy: Boolean,
): Boolean = lifecycle == StudySessionLifecycle.ACTIVE && !busy

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun KidsLesson(model: StudyViewModel, startRequested: Boolean, blocking: Boolean = false,
    readAloud: Boolean, pictures: Boolean, onStarted: () -> Unit) {
    val state by model.uiState.collectAsStateWithLifecycle()
    val nextAction = com.halo.app.ui.screens.study.rememberLearningNextAction(state, kids = true, blocking = blocking)
    LaunchedEffect(state.loading, startRequested, state.session?.id) {
        if (startRequested && !state.loading && state.session != null) onStarted()
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val accessibility = context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as? android.view.accessibility.AccessibilityManager
    var spokenTurn by remember(model) { mutableStateOf<String?>(null) }
    LaunchedEffect(state.loading, state.turns.lastOrNull { it.exerciseId == state.session?.currentExerciseId }?.id, state.isGenerating) {
        val turn = state.turns.lastOrNull { it.exerciseId == state.session?.currentExerciseId }
        if (!state.loading && !state.isGenerating && turn != null && turn.failure == null && turn.id != spokenTurn) {
            spokenTurn = turn.id
            if (!state.isFinished && readAloud && !blocking && accessibility?.isTouchExplorationEnabled != true &&
                com.halo.app.ui.components.VoiceFieldCancellation.activeFields.value.isEmpty())
                model.readTurnAloud(turn)
        }
    }
    if (state.loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
    state.unavailable?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error); return }
    var moreLearning by rememberSaveable(state.session?.id) { mutableStateOf(false) }
    com.halo.app.ui.screens.study.StudyJourneyProgress(state.journey.stage, kids = true,
        helpActive = moreLearning, finished = state.isFinished)
    if (state.isFinished) {
        KidsCard {
            Text(uiText("Lesson completed"), style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary)
            state.session?.goal?.takeIf(String::isNotBlank)?.let { goal ->
                Text(goal, style = MaterialTheme.typography.titleMedium)
            }
            state.journey.reflection.takeIf(String::isNotBlank)?.let { reflection ->
                Text(uiText("What I learned"), style = MaterialTheme.typography.labelLarge)
                Text(reflection)
            }
            state.attempts.lastOrNull()?.let { attempt ->
                Text(uiText("My practice answer"), style = MaterialTheme.typography.labelLarge)
                Text(attempt.response)
                state.turns.lastOrNull { it.exerciseId == attempt.exerciseId && it.question == attempt.response &&
                    it.failure == null }?.let { Text(it.text) }
            }
        }
        return
    }
    if (state.journey.stage == com.halo.app.ui.screens.study.LearningStage.DISCOVER) {
        com.halo.app.ui.screens.study.LearningJourneyPanel(state, model, kids = true, nextAction = nextAction,
            autoReadPrompt = readAloud && !blocking)
        return
    }
    com.halo.app.ui.screens.study.StudyExplanationOptions(state, model, kids = true)
    val focusTurn = state.turns.lastOrNull { it.exerciseId == state.session?.currentExerciseId }
    focusTurn?.let { turn ->
        KidsCard {
        val reader = state.reader?.takeIf { it.passageId ==
            "${state.session?.id}:turn:${turn.id}" }
        if (reader != null) {
            KidsReadAlongText(
                sentence = reader.current,
                activeRange = reader.wordRange.takeIf { reader.speaking },
            )
            // The real TTS progress caption sits above full child-sized
            // actions. A fixed Row clipped translated labels at 1.5× and 2×.
            Text(uiText(reader.progressLabel),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                KidsPrimaryButton(
                    onClick = model::toggleReaderPlayback,
                    modifier = Modifier.heightIn(min = 56.dp),
                ) {
                    Text(uiText(if (reader.preparing) "Cancel voice preparation" else if (reader.speaking) "Pause reading" else "Resume reading"))
                }
                OutlinedButton(
                    onClick = { model.stopReading("Stopped by learner") },
                    modifier = Modifier.heightIn(min = 56.dp),
                ) { Text(uiText("Stop reading")) }
            }
        } else {
            val firstPart = remember(turn.text) {
                com.halo.sdk.provider.SpeechParagraphs.sections(turn.text, maxChars = 600, packParagraphs = false)
                    .firstOrNull()?.text.orEmpty()
            }
            var expanded by rememberSaveable(turn.id, pictures) { mutableStateOf(false) }
            val hasMore = pictures && firstPart.isNotBlank() && firstPart != turn.text.trim()
            Text(if (hasMore && !expanded) firstPart else turn.text,
                style = if (pictures) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium)
            if (hasMore) TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(if (expanded) R.string.kids_less_explanation else R.string.kids_more_explanation))
            }
        }
        turn.failure?.let { Text(uiText(it), color = MaterialTheme.colorScheme.error) }
        if (state.narrationAvailable && reader == null)
            TextButton(onClick = { model.readTurnAloud(turn) }, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(uiText("Read to me"))
            }
    }
        }
    if (state.isGenerating || state.isSubmitting) LinearProgressIndicator(Modifier.fillMaxWidth())
    val ready = !state.isFinished && !state.isGenerating && !state.isSubmitting
    val practicing = state.journey.stage == com.halo.app.ui.screens.study.LearningStage.PRACTICE
    com.halo.app.ui.screens.study.StudyAttemptProgress(state, model, kids = true)
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.5f) 1 else 2) {
        OutlinedButton(onClick = { focusTurn?.takeIf { it.failure == null }?.let(model::readTurnAloud) },
            enabled = ready && state.narrationAvailable && focusTurn != null && focusTurn.failure == null,
            modifier = Modifier.weight(1f).heightIn(min = 56.dp)) { Text(uiText("Say it again")) }
        if (focusTurn == null && !practicing && state.journey.stage != com.halo.app.ui.screens.study.LearningStage.REFLECT) KidsPrimaryButton(onClick = {
            if (state.journey.stage == com.halo.app.ui.screens.study.LearningStage.EXPLAIN) model.beginGuidedLesson() else model.askTutor()
        },
            enabled = ready, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
            Text(uiText("Let’s begin"))
        }
    }
    var thinkingOpen by rememberSaveable(state.session?.id) { mutableStateOf(false) }
    TextButton(onClick = { thinkingOpen = !thinkingOpen }, modifier = Modifier.heightIn(min = 56.dp)) {
        Text(uiText("My thinking"))
    }
    if (practicing || thinkingOpen || state.draft.isNotBlank()) {
        HaloTextField(value = state.draft, onValueChange = model::setDraft, kind = VoiceFieldKind.TEXT,
            label = { Text(uiText("My thinking")) }, modifier = Modifier.fillMaxWidth(),
            minLines = 2, maxLines = 5, enabled = ready,
            guideDictation = nextAction == com.halo.app.ui.screens.study.LearningNextAction.MIC)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KidsPrimaryButton(onClick = model::submitAttempt, enabled = state.canSubmitAttempt,
                modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText("Try my answer")) }
            OutlinedButton(onClick = model::askQuestion, enabled = state.canSubmitAttempt,
                modifier = Modifier.heightIn(min = 56.dp)) { Text(uiText("Ask a question")) }
        }
    }
    TextButton(onClick = { moreLearning = !moreLearning }, modifier = Modifier.heightIn(min = 56.dp)) {
        Text(uiText("Help me think"))
    }
    if (moreLearning || state.journey.stage == com.halo.app.ui.screens.study.LearningStage.REFLECT) {
        com.halo.app.ui.screens.study.LearningJourneyPanel(state, model, kids = true, nextAction = nextAction,
            autoReadPrompt = false)
        com.halo.app.ui.screens.study.LearningHelpLadder(state, model, kids = true,
            guideHint = nextAction == com.halo.app.ui.screens.study.LearningNextAction.HINT)
    }
    state.notice?.let { Text(uiText(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
}

/** The range comes from the real Android TTS onRangeStart event. Never
 * fabricate a word index from a clock or estimate where audio playback is.
 */
internal fun kidsTtsHighlightRange(sentence: String, range: IntRange?): IntRange? =
    range?.takeIf { it.first >= 0 && it.last >= it.first && it.last < sentence.length }

@Composable
internal fun KidsReadAlongText(sentence: String, activeRange: IntRange?) {
    val scheme = MaterialTheme.colorScheme
    val safe = kidsTtsHighlightRange(sentence, activeRange)
    val highlighted = buildAnnotatedString {
        append(sentence)
        if (safe != null) addStyle(
            SpanStyle(color = scheme.onPrimaryContainer,
                background = scheme.primaryContainer.copy(alpha = 0.65f)),
            safe.first, safe.last + 1,
        )
    }
    Text(highlighted, style = MaterialTheme.typography.bodyLarge,
        color = scheme.onSurface)
}

@Composable
internal fun KidsBrandTheme(content: @Composable () -> Unit) {
    // Keep the child-sized typography and targets within the user-selected appearance.
    val type = MaterialTheme.typography
    val warm = MaterialTheme.colorScheme
    MaterialTheme(colorScheme = warm, typography = type.copy(
            bodyLarge = type.bodyLarge.copy(fontSize = androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp)),
            bodyMedium = type.bodyMedium.copy(fontSize = androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp)),
            bodySmall = type.bodySmall.copy(fontSize = androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(26f, androidx.compose.ui.unit.TextUnitType.Sp)),
            titleLarge = type.titleLarge.copy(fontSize = androidx.compose.ui.unit.TextUnit(24f, androidx.compose.ui.unit.TextUnitType.Sp)))) {
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 56.dp,
            LocalContentColor provides warm.onSurface, content = content)
    }
}
