package com.halo.app.ui.zone5

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.*
import androidx.navigation.compose.*
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.halo.app.ai.*
import com.halo.app.data.studio.*
import com.halo.app.data.workspace.*
import com.halo.app.data.study.StudyRepository
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.di.initializeUnitTestWorkManager
import com.halo.app.study.*
import com.halo.app.ui.presence.*
import com.halo.app.ui.screens.notebook.*
import com.halo.app.ui.screens.study.*
import com.halo.app.ui.theme.*
import com.halo.app.ui.workspace.*
import com.halo.sdk.provider.*
import com.halo.sdk.runtime.study.StudyLanguagePreferences
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

/** Native host renders and real Room owners. No provider or external-app invocation. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp")
@OptIn(ExperimentalCoroutinesApi::class)
class Zone5CreativeActionsTest {
    private val scheduler = TestCoroutineScheduler()
    private val main = UnconfinedTestDispatcher(scheduler)
    @get:Rule val compose = createComposeRule(effectContext = main)
    private val owners = ViewModelStore()
    private val jobs = mutableListOf<Job>()
    private lateinit var fixture: WorkspaceFileToolsFixture
    private val actions = mutableStateOf<ShellPageProjection?>(null)
    private var systemBack: (() -> Unit)? = null
    @Before fun setup() {
        Dispatchers.setMain(main); fixture = WorkspaceFileToolsFixture()
        val context = ApplicationProvider.getApplicationContext<Application>()
        initializeUnitTestWorkManager(context); ManualDependencyGraph.init(context)
    }
    private fun own(model: ViewModel) { owners.put(jobs.size.toString(), model); jobs += requireNotNull(model.viewModelScope.coroutineContext[Job]) }
    @After fun close() {
        try {
            compose.runOnIdle { owners.clear() }; scheduler.runCurrent()
            runBlocking { withTimeout(10_000) { jobs.forEach { it.join() }; fixture.scope.coroutineContext[Job]?.cancelAndJoin() } }
        } finally { try { fixture.close() } finally { Dispatchers.resetMain() } }
    }
    private fun await(predicate: () -> Boolean) = compose.waitUntil(10_000) { scheduler.runCurrent(); if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeByFrame(); predicate() }
    private fun render(route: String, scale: Float = 1f, content: @Composable () -> Unit) {
        compose.setContent { HostlessHaloTheme(darkTheme = false, fontScale = scale, palette = HaloPalette(HaloAccent.ROSE, HaloTone.WARM)) {
            val utility = remember { mutableStateOf<ShellUtilityProjection?>(null) }
            CompositionLocalProvider(LocalShellHaloOrb provides true, LocalShellPageActions provides actions, LocalShellUtilityBand provides utility) {
                val back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                SideEffect { systemBack = { back.onBackPressed() } }
                Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onSurface) {
                    Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            val nav = rememberNavController(); NavHost(nav, route) { composable(route) { content() } }
                        }
                        utility.value?.let { RenderShellUtilityBand(it) }
                    }
                }
            }
        } }
        await { actions.value != null }
    }
    @Test fun canvasArrangeOpensWithoutMutatingTheBoard() {
        val id = runBlocking { fixture.canvases.create("Field board").also { fixture.canvases.addTextNode(it, 24f, 24f, "Synthetic field observation") } }
        lateinit var model: CanvasEditorViewModel
        compose.runOnUiThread { model = CanvasEditorViewModel(id, fixture.canvases); own(model) }
        render("notebook/canvas/{canvasId}") { CanvasEditorScreen(model, onBack = {}) }
        await { !model.uiState.value.loading }
        compose.onRoot().captureRoboImage()
        val original = model.uiState.value.nodes
        compose.runOnIdle {
            val prior = actions.value!!
            assertEquals(listOf("page.canvas.add", "page.canvas.arrange", "page.canvas.fit"), prior.actions.take(3).map { it.id })
            assertTrue(prior.invoke("page.canvas.arrange"))
        }
        compose.onNodeWithText("Arrange").assertExists()
        assertEquals(original, model.uiState.value.nodes)
    }
    @Test fun childCanvasWorkingSubtreePassesItsLiveProfileToNavigationDialog() {
        val id = runBlocking { fixture.canvases.create("Child board") }
        lateinit var model: CanvasEditorViewModel
        compose.runOnUiThread { model = CanvasEditorViewModel(id, fixture.canvases); own(model) }
        render("notebook/canvas/{canvasId}", scale = 2f) {
            // Like AppShell's NavHost, this working subtree has no bottom-Zone navigation local.
            assertNull(LocalHaloZone5Navigation.current)
            CanvasEditorScreen(model, kidsMode = true, onBack = {})
        }
        await { !model.uiState.value.loading }
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.canvas.view-navigation")) }
        compose.onAllNodesWithText("Left").onFirst().performScrollTo().assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(56f))
        compose.onNodeWithText("Zoom in").performScrollTo().assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(56f))
        compose.onNodeWithText("Small steps").performScrollTo().assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(56f))
        compose.onNodeWithText("Done").assertHeightIsAtLeast(androidx.compose.ui.unit.Dp(56f))
        compose.onNode(isDialog()).captureRoboImage()
    }
    @Test fun childPageIdentityWrapsCompletelyAt200Percent() {
        val title = "A complete saved field observation with a long identifying title and its final distinguishing words"
        render("notebook/file/{objectId}", scale = 2f) {
            BindShellChildPage(title, {}, objectId = "fixture", titleIsSource = true)
        }
        val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText(title).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.single().lineCount > 2)
        assertFalse(layouts.single().hasVisualOverflow)
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onRoot().captureRoboImage()
    }
    @Test fun emptyCanvasCreationAndImportRemainInItsScopedAddMenu() {
        val id = runBlocking { fixture.canvases.create("Empty field board") }
        lateinit var model: CanvasEditorViewModel
        compose.runOnUiThread { model = CanvasEditorViewModel(id, fixture.canvases); own(model) }
        render("notebook/canvas/{canvasId}") { CanvasEditorScreen(model, onBack = {}) }
        await { !model.uiState.value.loading }
        compose.onNodeWithText("Add text card").assertDoesNotExist()
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.canvas.add")) }
        assertTrue(model.uiState.value.nodes.isEmpty())
        compose.onNodeWithText("Add a file or PDF").assertIsDisplayed()
        compose.onNodeWithText("Add text card").performClick()
        await { model.uiState.value.nodes.size == 1 }
        assertEquals(1, runBlocking { fixture.canvases.observe(id).first()!! }.nodes.size)
    }
    private val router = object : AiProviderRouter {
        override val selectedProviderId = MutableStateFlow<String?>(null)
        override val selectedModelId = MutableStateFlow<String?>(null)
        override val routingPolicy = MutableStateFlow(AiRoutingPolicy.EXPLICIT)
        override fun selectProvider(id: String) { error("Unexpected provider selection") }
        override fun selectModel(modelId: String?) { error("Unexpected model selection") }
        override fun getAllProviders() = emptyList<AiProvider>()
        override suspend fun getEligibleProvider(request: AiRequest): AiProvider = error("Unexpected provider request")
        override suspend fun execute(request: AiRequest, context: AiContext): AiResponse = error("Unexpected provider request")
        override fun start() = Unit
        override fun stop() = Unit
        override suspend fun resolveExecutionTarget(request: AiRequest, workload: AiWorkloadSpec): AiExecutionTarget = error("Unexpected provider request")
    }
    @Test fun studioLayersUseCanonicalRevisionAndStaleRestoreIsRejected() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val projects = StudioProjectRepository(fixture.database)
        val assets = NotebookAssetRepository(context, fixture.database)
        val service = StudioService(context, projects, fixture.files, fixture.workspace,
            StudioRenderer(context, fixture.files, fixture.workspace), assets, fixture.canvases,
            fixture.database.workspaceContextDao(), StudioUiRequests(fixture.scope, {}))
        val project = runBlocking { projects.create("Field poster") }
        lateinit var model: StudioViewModel
        compose.runOnUiThread { model = StudioViewModel(service, fixture.files, WorkspaceImageService(router, IntentQualificationFixture.MemoryStorage()), assets, project.id); own(model) }
        render("studio?projectId={projectId}") { StudioScreen(model, {}, {}, {}, {}, {}) }
        await { model.state.value.project != null && !model.state.value.loading }
        compose.runOnIdle {
            assertTrue(actions.value!!.actions.map { it.id }.containsAll(listOf("page.studio.copy", "page.studio.export-jpeg", "page.studio.discard", "page.studio.new")))
            assertEquals(context.getString(com.halo.app.R.string.zone5_saved_state), actions.value!!.owner.statusLabel)
        }
        compose.onRoot().captureRoboImage()
        compose.runOnIdle {
            assertEquals(listOf("page.studio.add-layer", "page.studio.layers", "page.studio.export"), actions.value!!.actions.take(3).map { it.id })
            assertTrue(actions.value!!.invoke("page.studio.add-layer"))
        }
        compose.onNodeWithText("Choose a layer type").assertIsDisplayed()
        assertTrue(runBlocking { projects.get(project.id)!! }.session.current.layers.isEmpty())
        val external = runBlocking { projects.apply(project.id, project.revision, StudioCommand.Add(StudioLayer(name = "Caption", kind = StudioLayerKind.TEXT))) }
        await { model.state.value.project?.revision == external.revision }
        compose.runOnIdle { assertFalse(model.restore(1, project.revision, project.id)) }
        assertEquals(1, runBlocking { projects.get(project.id)!! }.session.current.layers.size)
        compose.runOnIdle { model.export(com.halo.app.data.workspace.CanvasImageFormat.PNG) }
        await { model.state.value.output != null }
        val receipt = model.state.value.exportedSource
        assertEquals("${external.id}:${external.revision}", receipt)
        compose.runOnIdle { model.dismissOutput() }
        await { model.state.value.output == null }
        assertEquals(receipt, model.state.value.exportedSource)
        compose.runOnIdle { assertTrue(actions.value!!.owner.helpSteps.last().complete) }
    }
    @Test fun removingFrameAfterOpenDispatchDoesNotAttachItsPoster() {
        val service = fixture.studio()
        val existing = runBlocking { service.projects.create("Current illustration") }
        lateinit var model: StudioViewModel
        compose.runOnUiThread { model = StudioViewModel(service, fixture.files,
            WorkspaceImageService(router, IntentQualificationFixture.MemoryStorage()),
            NotebookAssetRepository(fixture.context, fixture.database), existing.id); own(model) }
        render("studio?projectId={projectId}") { StudioScreen(model, {}, {}, {}, {}, {}) }
        await { model.state.value.project?.id == existing.id && !model.state.value.loading }
        val pending = runBlocking {
            val poster = service.projects.create("Event", StudioTemplates.document(StudioPreset.CANVAS_POSTER, "Event"))
            val board = fixture.canvases.create("Ordinary board")
            val node = service.linkFrame(board, service.boardVersion(board), poster.id, poster.revision)
            service.openFrame(StudioService.Frame(board, service.boardVersion(board), node), poster.id, poster.revision).also {
                assertTrue(fixture.canvases.deleteNode(board, node))
            }
        }
        compose.runOnIdle { model.acceptUiRequest(requireNotNull(service.uiRequests.claim(pending.id)), "Unused") }
        await { model.state.value.failure != null && !model.state.value.busy }
        assertEquals(StudioUiRequestPhase.STALE, service.uiRequests.receipt(pending.id)?.phase)
        assertEquals(existing.id, model.state.value.project?.id)
        assertNull(model.state.value.output)
    }

    @Test fun pngReviewCannotExportAnInterveningIllustrationEdit() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val projects = StudioProjectRepository(fixture.database)
        val assets = NotebookAssetRepository(context, fixture.database)
        val service = StudioService(context, projects, fixture.files, fixture.workspace,
            StudioRenderer(context, fixture.files, fixture.workspace), assets, fixture.canvases,
            fixture.database.workspaceContextDao(), StudioUiRequests(fixture.scope, {}))
        val project = runBlocking { projects.create("Spring", StudioTemplates.document(StudioPreset.POSTCARD, "Spring")) }
        lateinit var model: StudioViewModel
        compose.runOnUiThread { model = StudioViewModel(service, fixture.files,
            WorkspaceImageService(router, IntentQualificationFixture.MemoryStorage()), assets, project.id); own(model) }
        render("studio?projectId={projectId}") { StudioScreen(model, {}, {}, {}, {}, {}) }
        await { model.state.value.project?.revision == project.revision }
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.studio.export")) }
        val confirm = hasText(context.getString(com.halo.app.R.string.studio_export_png)) and hasClickAction()
        val next = runBlocking { projects.apply(project.id, project.revision, StudioCommand.Background(0xff336699.toInt())) }
        await { model.state.value.project?.revision == next.revision }
        compose.onNode(confirm).assertIsNotEnabled()
        assertNull(model.state.value.output)
        compose.onNodeWithText(context.getString(com.halo.app.R.string.studio_cancel)).performClick()
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.studio.export")) }
        compose.waitUntil(10_000) { compose.onAllNodes(confirm and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(confirm).performClick()
        await { model.state.value.output != null }
        assertEquals("${next.id}:${next.revision}", model.state.value.exportedSource)
    }
    @Test fun studioDiscardRequiresCurrentRevisionConfirmationAndCancelKeepsDraft() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val projects = StudioProjectRepository(fixture.database)
        val assets = NotebookAssetRepository(context, fixture.database)
        val service = StudioService(context, projects, fixture.files, fixture.workspace,
            StudioRenderer(context, fixture.files, fixture.workspace), assets, fixture.canvases,
            fixture.database.workspaceContextDao(), StudioUiRequests(fixture.scope, {}))
        val initial = runBlocking { projects.create("Discard review fixture") }
        val draft = runBlocking { projects.apply(initial.id, initial.revision, StudioCommand.Add(StudioLayer(name = "Keep until confirmed", kind = StudioLayerKind.TEXT))) }
        lateinit var model: StudioViewModel
        compose.runOnUiThread { model = StudioViewModel(service, fixture.files,
            WorkspaceImageService(router, IntentQualificationFixture.MemoryStorage()), assets, draft.id); own(model) }
        render("studio?projectId={projectId}", 2f) { StudioScreen(model, {}, {}, {}, {}, {}) }
        await { model.state.value.project?.revision == draft.revision && !model.state.value.loading }
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.studio.discard")) }
        assertEquals(draft, runBlocking { projects.get(draft.id) })
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(draft, runBlocking { projects.get(draft.id) })
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.studio.discard")) }
        val newer = runBlocking { projects.apply(draft.id, draft.revision, StudioCommand.Add(StudioLayer(name = "Newer edit", kind = StudioLayerKind.TEXT))) }
        await { model.state.value.project?.revision == newer.revision }
        compose.onNodeWithText(context.getString(com.halo.app.R.string.studio_discard)).assertIsNotEnabled()
        compose.runOnIdle { model.discardDraft(draft.id, draft.revision) }
        assertEquals(newer, runBlocking { projects.get(newer.id) })
        compose.onNodeWithText("Cancel").performClick()
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.studio.discard")) }
        compose.onNode(isDialog()).captureRoboImage()
        compose.onNodeWithText(context.getString(com.halo.app.R.string.studio_discard)).performClick()
        await { model.state.value.project?.hasUnsavedChanges == false && !model.state.value.busy }
        assertEquals(initial.committed, runBlocking { projects.get(initial.id)!! }.session.current)
    }
    @Test fun canvasButtonsPanZoomAndMoveOnlyTheRemainingSelection() {
        val id = runBlocking { fixture.canvases.create("Accessible positioning") }
        val a = runBlocking { fixture.canvases.addTextNode(id, 0f, 0f, "Move me") }
        val b = runBlocking { fixture.canvases.addTextNode(id, 200f, 0f, "Keep me") }
        lateinit var model: CanvasEditorViewModel
        compose.runOnUiThread { model = CanvasEditorViewModel(id, fixture.canvases); own(model) }
        render("notebook/canvas/{canvasId}", 2f) { CanvasEditorScreen(model, onBack = {}) }
        await { !model.uiState.value.loading && model.uiState.value.nodes.size == 2 }
        compose.runOnIdle { model.toggleSelectionMode(); model.selectNode(a); model.selectNode(b); model.selectNode(b) }
        compose.runOnIdle {
            assertEquals(setOf(a), model.uiState.value.selectedNodeIds)
            assertTrue(actions.value!!.invoke("page.canvas.view-navigation"))
        }
        compose.onAllNodesWithText("Left").onFirst().performScrollTo().performClick()
        compose.onNodeWithText("Zoom in").performScrollTo().performClick()
        compose.onAllNodesWithText("Right").onLast().performScrollTo().performClick()
        compose.onNode(isDialog()).captureRoboImage()
        compose.onNodeWithText("Done").performClick()
        lateinit var save: Job
        compose.runOnIdle { save = model.persistPending() }
        await { save.isCompleted && model.uiState.value.saveState == CanvasSaveState.SAVED }
        val stored = runBlocking { fixture.canvases.observe(id).first()!! }
        assertEquals(12f, stored.nodes.single { it.id == a }.x, .001f)
        assertEquals(200f, stored.nodes.single { it.id == b }.x, .001f)
        assertEquals(1.1f, stored.viewportScale, .001f)
        // Ordinary selection also survives viewport changes before a later move.
        compose.runOnIdle { model.toggleSelectionMode(); model.selectNode(a); model.transform(5f, 0f, 1f) }
        assertEquals(a, model.uiState.value.selectedNodeId)
    }
    @Test fun studioFailuresNameTheOperationAndVerifyTheRetainedProject() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val projects = StudioProjectRepository(fixture.database)
        val assets = NotebookAssetRepository(context, fixture.database)
        val service = StudioService(context, projects, fixture.files, fixture.workspace,
            StudioRenderer(context, fixture.files, fixture.workspace), assets, fixture.canvases,
            fixture.database.workspaceContextDao(), StudioUiRequests(fixture.scope, {}))
        val project = runBlocking { projects.create("Recovery fixture") }
        lateinit var model: StudioViewModel
        compose.runOnUiThread { model = StudioViewModel(service, fixture.files,
            WorkspaceImageService(router, IntentQualificationFixture.MemoryStorage()), assets, project.id); own(model) }
        render("studio?projectId={projectId}") { StudioScreen(model, {}, {}, {}, {}, {}) }
        await { model.state.value.project != null && !model.state.value.loading }
        compose.runOnIdle { model.restore(999, project.revision, project.id) }
        await { model.state.value.failure != null && !model.state.value.busy }
        assertEquals(com.halo.app.ui.workspace.StudioOperation.RESTORE, model.state.value.failure?.operation)
        assertEquals(com.halo.app.ui.workspace.StudioRetainedWork.SAVED, model.state.value.failure?.retained)
        assertTrue(model.state.value.failure?.canRetry == true)
        assertEquals(project, runBlocking { projects.get(project.id) })
        compose.onNodeWithText("Could not restore that version.", substring = true).assertExists()
        val newer = runBlocking { projects.rename(project.id, project.revision, "Other writer") }
        await { model.state.value.project?.revision == newer.revision }
        compose.runOnIdle { model.retry() }
        await { model.state.value.failure?.reason == com.halo.app.ui.workspace.StudioFailureReason.CHANGED && !model.state.value.busy }
        assertFalse(model.state.value.failure?.canRetry == true)
        assertEquals(newer, runBlocking { projects.get(project.id) })
        compose.runOnIdle { model.dismissError(); model.create("") }
        await { model.state.value.failure != null && !model.state.value.busy }
        assertEquals(com.halo.app.ui.workspace.StudioOperation.CREATE, model.state.value.failure?.operation)
        assertFalse(model.state.value.failure?.canRetry == true)
        assertEquals(newer, runBlocking { projects.get(project.id) })
    }

    @Test fun studioInterruptedExportIsUnknownAndNeverAutomaticallyReplayed() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val projects = StudioProjectRepository(fixture.database)
        val assets = NotebookAssetRepository(context, fixture.database)
        val service = StudioService(context, projects, fixture.files, fixture.workspace,
            StudioRenderer(context, fixture.files, fixture.workspace), assets, fixture.canvases,
            fixture.database.workspaceContextDao(), StudioUiRequests(fixture.scope, {}))
        val project = runBlocking { projects.create("Interrupted fixture") }
        val saved = androidx.lifecycle.SavedStateHandle(mapOf("studioProject" to project.id, "studioPendingOperation" to "EXPORT"))
        lateinit var model: StudioViewModel
        compose.runOnUiThread { model = StudioViewModel(service, fixture.files,
            WorkspaceImageService(router, IntentQualificationFixture.MemoryStorage()), assets, savedState = saved); own(model) }
        render("studio?projectId={projectId}") { StudioScreen(model, {}, {}, {}, {}, {}) }
        await { model.state.value.project != null && !model.state.value.loading }
        assertEquals(com.halo.app.ui.workspace.StudioFailureReason.INTERRUPTED, model.state.value.failure?.reason)
        assertFalse(model.state.value.failure?.canRetry == true)
        assertNull(model.state.value.output)
        assertEquals(project, runBlocking { projects.get(project.id) })
    }

    @Test fun studyPracticeReviewAndBackUseExclusiveViews() {
        val repository = StudyRepository(fixture.database, fixture.database.studyDao())
        val session = runBlocking { repository.createSession(listOf("source"), 7, StudyLanguagePreferences(), "Light and sound") }
        val card = runBlocking { repository.addPracticeDraft(session.id, "What travels faster?", "Light", "source", 7, accepted = true) }
        val passage = "Light travels faster than sound."
        val resolver = StudySourceResolver { id, _ -> ResolvedStudySource.Text(id, "7", "Class material",
            listOf(StudyPassage(passage, StudySourceLocator.TextRange(0, passage.length))), passage.length, SourceCoverage.FULL) }
        lateinit var model: StudyViewModel
        compose.runOnUiThread { model = StudyViewModel(session.id, StudyUseCases(repository, sourceResolver = resolver)); own(model) }
        var leftLesson = 0
        render("study") { StudyScreen(model, onBack = { leftLesson++ }) }
        await { !model.uiState.value.loading && model.uiState.value.dueReviewItems.size == 1 && actions.value?.actions?.firstOrNull()?.enabled == true }
        compose.onRoot().captureRoboImage()
        val original = runBlocking { repository.getSession(session.id) }
        compose.runOnIdle {
            val prior = actions.value!!
            assertEquals(listOf("page.study.details", "page.study.practice", "page.study.read"), prior.actions.take(3).map { it.id })
            assertTrue(prior.invoke("page.study.practice"))
        }
        compose.onNodeWithText("Review (1)").performClick()
        compose.onNodeWithText("Show answer").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Memory progress").assertDoesNotExist()
        compose.runOnIdle { requireNotNull(systemBack).invoke() }
        compose.runOnIdle { assertEquals("page.study.details", actions.value!!.actions.first().id) }
        assertEquals(0, leftLesson)
        assertEquals(original, runBlocking { repository.getSession(session.id) })
        assertTrue(runBlocking { repository.getReviewEvents(card.id) }.isEmpty())
    }

    @Test fun canvasFamilyOpensTheExistingCanonicalBoardWithoutGraphicsProjectActions() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val projects = StudioProjectRepository(fixture.database)
        val assets = NotebookAssetRepository(context, fixture.database)
        val service = StudioService(context, projects, fixture.files, fixture.workspace,
            StudioRenderer(context, fixture.files, fixture.workspace), assets, fixture.canvases,
            fixture.database.workspaceContextDao(), StudioUiRequests(fixture.scope, {}))
        val id = runBlocking { fixture.canvases.create("Connected field idea") }
        lateinit var model: StudioViewModel
        var opened: String? = null
        compose.runOnUiThread { model = StudioViewModel(service, fixture.files,
            WorkspaceImageService(router, IntentQualificationFixture.MemoryStorage()), assets); own(model) }
        render("canvases") { StudioScreen(model, {}, {}, {}, {}, {}, onOpenCanvas = { opened = it }, canvasLibrary = true) }
        await { !model.libraryStatus.value.canvasesLoading && model.canvases.value.isNotEmpty() }
        compose.onNodeWithText("HaloCanvas").assertExists()
        compose.onNodeWithText("Connected field idea").performClick()
        assertEquals(id, opened)
        compose.runOnIdle {
            assertEquals("canvases", actions.value!!.owner.routeFamily)
            assertEquals(listOf("page.studio.new-canvas"), actions.value!!.actions.map { it.id })
            assertFalse(actions.value!!.invoke("page.studio.new"))
        }
        assertTrue(model.projects.value.isEmpty())
    }
    @Test fun canvasLibraryCreatesAndReopensEditablePosterWithoutCreatingABoard() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val projects = StudioProjectRepository(fixture.database)
        val assets = NotebookAssetRepository(context, fixture.database)
        val service = StudioService(context, projects, fixture.files, fixture.workspace,
            StudioRenderer(context, fixture.files, fixture.workspace), assets, fixture.canvases,
            fixture.database.workspaceContextDao(), StudioUiRequests(fixture.scope, {}))
        lateinit var model: StudioViewModel
        compose.runOnUiThread { model = StudioViewModel(service, fixture.files,
            WorkspaceImageService(router, IntentQualificationFixture.MemoryStorage()), assets); own(model) }
        var opened: String? = null
        render("canvases") { StudioScreen(model, {}, {}, {}, {}, {}, canvasLibrary = true,
            onOpenCanvas = { error("Poster opened as board") }, onOpenPoster = { opened = it }) }
        compose.onNodeWithText(context.getString(com.halo.app.R.string.canvas_new_poster)).performClick()
        compose.onNode(hasSetTextAction()).performTextReplacement("Blue concert")
        compose.onNodeWithText(context.getString(com.halo.app.R.string.studio_save)).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Blue concert").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Blue concert").performClick()
        val stored = runBlocking { requireNotNull(projects.get(requireNotNull(opened))) }
        assertTrue(stored.session.current.fixedPoster)
        assertNull(model.state.value.project)
        assertTrue(model.canvases.value.isEmpty())
    }
    private data class SelectedBoard(val id: String, val selected: Set<String>, val other: String, val model: CanvasEditorViewModel)
    private fun reviewSelectedGroup(): SelectedBoard {
        val id = runBlocking { fixture.canvases.create("Selection board") }
        val a = runBlocking { fixture.canvases.addTextNode(id, 1400f, 1600f, "Source A") }
        val b = runBlocking { fixture.canvases.addTextNode(id, 1800f, 1600f, "Source B") }
        val other = runBlocking { fixture.canvases.addTextNode(id, 0f, 0f, "Unrelated center card") }
        lateinit var model: CanvasEditorViewModel
        compose.runOnUiThread { model = CanvasEditorViewModel(id, fixture.canvases); own(model) }
        render("notebook/canvas/{canvasId}") { CanvasEditorScreen(model, onBack = {}) }
        await { !model.uiState.value.loading && model.uiState.value.nodes.size == 3 }
        compose.runOnIdle { model.toggleSelectionMode(); model.selectNode(a); model.selectNode(b) }
        compose.mainClock.advanceTimeBy(300)
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.canvas.arrange")) }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Create group").performScrollTo().performClick()
        compose.mainClock.advanceTimeBy(300)
        await { model.uiState.value.organization != null }
        await { compose.onAllNodes(hasSetTextAction() and hasText("Group title")).fetchSemanticsNodes().size == 1 }
        assertEquals(setOf(a, b), model.uiState.value.organization!!.sourceFingerprints.keys)
        return SelectedBoard(id, setOf(a, b), other, model)
    }
    @Test fun groupingOffCenterCardsPreservesTheReviewedSelectionAndUndo() {
        val board = reviewSelectedGroup()
        val before = runBlocking { fixture.canvases.observe(board.id).first()!! }
        compose.onNode(hasSetTextAction() and hasText("Group title")).performSemanticsAction(SemanticsActions.SetText) { assertTrue(it(AnnotatedString("Field observations"))) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNode(isDialog()).captureRoboImage()
        compose.onNodeWithText("Approve organization").performClick()
        await { board.model.uiState.value.organizationCommitRevision > 0 }
        val after = runBlocking { fixture.canvases.observe(board.id).first()!! }
        val group = after.nodes.single { it.type == com.halo.app.data.notebook.CanvasNodeType.GROUP }
        assertEquals("Field observations", group.text)
        assertEquals(board.selected, after.edges.filter { it.fromNodeId == group.id }.map { it.toNodeId }.toSet())
        assertEquals(before.nodes.single { it.id == board.other }, after.nodes.single { it.id == board.other })
        compose.runOnIdle { board.model.undo() }
        await { !board.model.uiState.value.undoAvailable && board.model.uiState.value.nodes.none { it.type == com.halo.app.data.notebook.CanvasNodeType.GROUP } }
        assertEquals(before.nodes.map { Triple(it.id, it.x, it.y) }.toSet(), runBlocking { fixture.canvases.observe(board.id).first()!! }.nodes.map { Triple(it.id, it.x, it.y) }.toSet())
    }
    @Test fun changingASourceWhileNamingASelectedGroupCannotCommitIt() {
        val board = reviewSelectedGroup()
        runBlocking { fixture.canvases.updateText(board.id, board.selected.first(), "Changed outside the preview") }
        await { board.model.uiState.value.nodes.any { it.text == "Changed outside the preview" } }
        compose.onNodeWithText("Approve organization").assertIsNotEnabled()
        compose.onNode(hasText("The source changed. Choose Cancel", substring = true) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        // An alternate caller cannot bypass the same source-version guard.
        compose.runOnIdle { board.model.approveOrganization() }
        await { board.model.uiState.value.organizationRequiresRefresh }
        compose.onNode(isDialog()).captureRoboImage()
        val stored = runBlocking { fixture.canvases.observe(board.id).first()!! }
        assertTrue(stored.nodes.none { it.type == com.halo.app.data.notebook.CanvasNodeType.GROUP })
        assertTrue(stored.edges.isEmpty())
        assertEquals(0L, board.model.uiState.value.organizationCommitRevision)
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        await { board.model.uiState.value.organization == null }
        compose.runOnIdle { assertTrue(actions.value!!.invoke("page.canvas.arrange")) }
        compose.mainClock.advanceTimeBy(300)
        compose.onNodeWithText("Create group").performScrollTo().performClick()
        await { board.model.uiState.value.organization != null && !board.model.uiState.value.organizationRequiresRefresh }
        compose.onNodeWithText("Approve organization").assertIsEnabled()
        compose.onNode(hasSetTextAction() and hasText("Group title")).performSemanticsAction(SemanticsActions.SetText) { assertTrue(it(AnnotatedString("Reviewed current cards"))) }
        compose.onNodeWithText("Approve organization").performClick()
        await { board.model.uiState.value.organizationCommitRevision > 0 }
        val recovered = runBlocking { fixture.canvases.observe(board.id).first()!! }
        val group = recovered.nodes.single { it.type == com.halo.app.data.notebook.CanvasNodeType.GROUP }
        assertEquals("Reviewed current cards", group.text)
        assertEquals(board.selected, recovered.edges.filter { it.fromNodeId == group.id }.map { it.toNodeId }.toSet())
        assertTrue(recovered.nodes.any { it.text == "Changed outside the preview" })
    }

    @Test fun staleWholeBoardPreviewRecoversWithoutASelection() {
        val id = runBlocking { fixture.canvases.create("Whole board") }
        val source = runBlocking { fixture.canvases.addTextNode(id, 0f, 0f, "Original whole-board source") }
        lateinit var model: CanvasEditorViewModel
        compose.runOnUiThread { model = CanvasEditorViewModel(id, fixture.canvases); own(model) }
        render("notebook/canvas/{canvasId}") { CanvasEditorScreen(model, onBack = {}) }
        await { !model.uiState.value.loading && model.uiState.value.nodes.size == 1 }
        fun openWholeBoard() {
            compose.runOnIdle { assertTrue(actions.value!!.invoke("page.canvas.arrange")) }
            compose.mainClock.advanceTimeBy(300)
            compose.onNodeWithText("Organize whole board").performScrollTo().performClick()
            await { model.uiState.value.organization != null }
        }
        openWholeBoard()
        assertTrue(model.uiState.value.selectedNodeIds.isEmpty())
        assertNull(model.uiState.value.selectedNodeId)
        runBlocking { fixture.canvases.updateText(id, source, "Current whole-board source") }
        await { model.uiState.value.nodes.any { it.text == "Current whole-board source" } }
        compose.onNodeWithText("Approve organization").assertIsNotEnabled()
        compose.onNode(hasText("Organize whole board for all cards", substring = true) and hasAnyAncestor(isDialog())).assertIsDisplayed()
        compose.onNode(isDialog()).captureRoboImage()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        await { model.uiState.value.organization == null }
        openWholeBoard()
        compose.onNodeWithText("Approve organization").assertIsEnabled().performClick()
        await { model.uiState.value.organizationCommitRevision > 0 }
        val saved = runBlocking { fixture.canvases.observe(id).first()!! }
        val group = saved.nodes.single { it.type == com.halo.app.data.notebook.CanvasNodeType.GROUP }
        assertEquals(listOf(source), saved.edges.filter { it.fromNodeId == group.id }.map { it.toNodeId })
        assertTrue(saved.nodes.any { it.id == source && it.text == "Current whole-board source" })
    }

}
