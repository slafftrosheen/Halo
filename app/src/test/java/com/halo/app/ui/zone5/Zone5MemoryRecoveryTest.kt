package com.halo.app.ui.zone5

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.compose.*
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.AnnotatedString
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.halo.app.data.RoomConversationStore
import com.halo.app.data.WorkspaceContextStore
import com.halo.app.data.memory.*
import com.halo.app.data.notebook.NotebookOrganizationRepository
import com.halo.app.data.search.*
import com.halo.app.data.workspace.WorkspaceFileToolsFixture
import com.halo.app.notebook.*
import com.halo.app.ui.presence.*
import com.halo.app.ui.screens.notebook.*
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.runtime.cognition.memory.*
import com.halo.sdk.runtime.Storage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import com.github.takahirom.roborazzi.captureRoboImage

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = Application::class, qualifiers = "en-rUS-w360dp-h800dp")
@OptIn(ExperimentalCoroutinesApi::class)
class Zone5MemoryRecoveryTest {
    private val scheduler = TestCoroutineScheduler()
    private val main = UnconfinedTestDispatcher(scheduler)
    @get:Rule val compose = createComposeRule(effectContext = main)
    private val owners = ViewModelStore()
    private val jobs = mutableListOf<Job>()
    private lateinit var fixture: WorkspaceFileToolsFixture
    private lateinit var memories: RoomMemoryRepository
    private lateinit var model: MemoryHubViewModel
    private lateinit var chatSelection: MemoryChatSelection
    private lateinit var chatWorkspace: WorkspaceUseCases
    private lateinit var chatPreferences: Storage
    private var adultRevision = 1L
    private val retriever = object : MemoryRetriever {
        @Volatile var unavailable = false
        override suspend fun search(query: String, scope: MemorySearchScope, limit: Int): List<MemorySearchResult> {
            if (unavailable) throw java.io.IOException("Synthetic unavailable index")
            return emptyList()
        }
    }
    private val actions = mutableStateOf<ShellPageProjection?>(null)
    @Before fun setup() {
        Dispatchers.setMain(main); fixture = WorkspaceFileToolsFixture()
        memories = RoomMemoryRepository(fixture.database)
        runBlocking { memories.promoteCandidate(MemoryCandidate("Basil needs bright light.")) }
        compose.runOnUiThread {
            model = MemoryHubViewModel(memories, retriever, PersonalLearningRepository(fixture.database, memories),
                MutableStateFlow(false), {}, { _, _ -> null }, { emptyList() })
            own("memory", model)
        }
    }
    private fun own(key: String, model: ViewModel) { owners.put(key, model); jobs += requireNotNull(model.viewModelScope.coroutineContext[Job]) }
    @After fun close() {
        try {
            compose.runOnIdle { owners.clear() }; scheduler.runCurrent()
            runBlocking { withTimeout(10_000) { jobs.forEach { it.join() }; fixture.scope.coroutineContext[Job]?.cancelAndJoin() } }
        } finally { try { fixture.close() } finally { Dispatchers.resetMain() } }
    }
    private fun await(predicate: () -> Boolean) = compose.waitUntil(5_000) { scheduler.advanceTimeBy(300); scheduler.runCurrent(); if (!compose.mainClock.autoAdvance) compose.mainClock.advanceTimeByFrame(); predicate() }

    @Test fun failedSearchCanRecoverWhenTheQueryChanges() {
        compose.setContent { HostlessHaloTheme { val state by model.state.collectAsStateWithLifecycle(); Text(state.query) } }
        await { !model.state.value.loading }
        compose.runOnIdle { retriever.unavailable = true; model.search("broken") }
        await { model.state.value.error != null }
        compose.runOnIdle { retriever.unavailable = false; model.search("recovered") }
        await { !model.state.value.loading && model.state.value.query == "recovered" && model.state.value.error == null }
        assertEquals(1, runBlocking { memories.observeMemories().first().size })
    }

    private fun renderHub(detail: Boolean = false) {
        val preferences = object : Storage {
            private val values = java.util.concurrent.ConcurrentHashMap<String, Any>()
            override fun getString(key: String, defaultValue: String?) = values[key] as? String ?: defaultValue
            override fun putString(key: String, value: String?) { if (value == null) values.remove(key) else values[key] = value }
            override fun getInt(key: String, defaultValue: Int) = values[key] as? Int ?: defaultValue
            override fun putInt(key: String, value: Int) { values[key] = value }
            override fun getBoolean(key: String, defaultValue: Boolean) = values[key] as? Boolean ?: defaultValue
            override fun putBoolean(key: String, value: Boolean) { values[key] = value }
            override fun remove(key: String) { values.remove(key) }
            override fun clear() { values.clear() }
        }
        val notes = NotebookUseCases(fixture.notes)
        val conversations = RoomConversationStore(fixture.database, fixture.scope)
        runBlocking { conversations.awaitReady() }
        val search = object : WorkspaceSearchEngine {
            override suspend fun search(query: WorkspaceSearchQuery) = WorkspaceSearchResult(query.query, emptyList())
            override suspend fun indexObject(objectId: com.halo.app.data.notebook.WorkspaceObjectId,
                type: com.halo.app.data.notebook.WorkspaceObjectType, title: String, content: String, updatedAt: Long) = Unit
            override suspend fun removeObject(objectId: com.halo.app.data.notebook.WorkspaceObjectId) = Unit
        }
        val workspace = WorkspaceUseCases(fixture.workspace, search,
            WorkspaceContextStore(fixture.database, fixture.notes, preferences), conversations, fixture.files, memories, notes)
        chatPreferences = preferences
        chatWorkspace = workspace
        chatSelection = MemoryChatSelection(fixture.database, workspace, preferences,
            PersonalLearningRepository(fixture.database, memories)::exists) { adultRevision }
        lateinit var notebook: NotebookViewModel
        compose.runOnUiThread {
            notebook = NotebookViewModel(workspace, notes, NotebookOrganizationRepository(fixture.database.notebookOrganizationDao()), fixture.canvases)
            own("notebook", notebook)
        }
        val memoryId = runBlocking { memories.observeMemories().first().single().id }
        lateinit var detailModel: MemoryDetailViewModel
        if (detail) compose.runOnUiThread {
            detailModel = MemoryDetailViewModel(memoryId, memories, { _, _ -> null }, { false }, { null },
                chatSelection = chatSelection)
            own("detail", detailModel)
        }
        compose.setContent { HostlessHaloTheme(darkTheme = true, palette = com.halo.app.ui.theme.HaloPalette(com.halo.app.ui.theme.HaloAccent.BLUE, com.halo.app.ui.theme.HaloTone.COOL)) {
            val utility = remember { mutableStateOf<com.halo.app.ui.presence.ShellUtilityProjection?>(null) }
            CompositionLocalProvider(LocalShellHaloOrb provides true, LocalShellPageActions provides actions,
                com.halo.app.ui.presence.LocalShellUtilityBand provides utility) {
                Surface(color = MaterialTheme.colorScheme.background, contentColor = MaterialTheme.colorScheme.onSurface) {
                    val nav = rememberNavController()
                    androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f)) {
                    NavHost(nav, "workspace-detail") {
                        composable("workspace-detail") {
                            if (detail) WorkspaceObjectDetailScreen(memoryId, "memory", workspace, memoryDetailModel = detailModel, onBack = {})
                            else MemoryHubScreen(model, notebook, {}, {}, {})
                        }
                    }
                    }
                    utility.value?.let { com.halo.app.ui.presence.RenderShellUtilityBand(it) }
                    WorkspaceToolMenus()
                    }
                }
            }
        } }
        await { if (detail) detailModel.state.value.item != null else !model.state.value.loading }
        compose.onRoot().captureRoboImage()
    }
    @Test fun memoryChatReferenceNeedsReviewAndCanBeRemovedAfterMemoryIsDisabled() {
        renderHub(detail = true)
        runBlocking {
            val saved = memories.observeMemories().first().single()
            assertTrue(runCatching { chatSelection.review(saved, add = true) }.isFailure)
            chatWorkspace.setUseMemories(true)
            val review = chatSelection.review(saved, add = true)
            assertFalse(review.cloud)
            assertTrue(chatWorkspace.workingSet.first().isEmpty())
            chatSelection.apply(review)
            assertEquals(listOf(saved.id), chatWorkspace.workingSet.first())
            assertTrue(runCatching { chatSelection.apply(review) }.isFailure)
            chatWorkspace.setUseMemories(false)
            chatSelection.apply(chatSelection.review(saved, add = false))
            assertTrue(chatWorkspace.workingSet.first().isEmpty())
            assertEquals(saved, memories.getMemory(saved.id))
        }
    }

    @Test fun memoryChatRejectsChangedFamilyPolicySourceAndFact() {
        renderHub(detail = true)
        runBlocking {
            chatWorkspace.setUseMemories(true)
            val saved = memories.observeMemories().first().single()
            val family = chatSelection.review(saved, add = true)
            adultRevision++
            assertTrue(runCatching { chatSelection.apply(family) }.isFailure)
            val policy = chatSelection.review(saved, add = true)
            chatWorkspace.setUseMemories(false)
            assertTrue(runCatching { chatSelection.apply(policy) }.isFailure)
            chatWorkspace.setUseMemories(true)
            val local = chatSelection.review(saved, add = true)
            chatPreferences.putBoolean(com.halo.app.ai.KEY_CLOUD_WORKSPACE, true)
            chatPreferences.putBoolean("policy_cloud_memories", true)
            val access = com.halo.app.data.workspace.WorkspaceMediaAiPolicy(fixture.database, chatPreferences)
            access.setAccess(saved.id, com.halo.app.data.workspace.WorkspaceAiAccess.ALLOW_CONFIGURED_CLOUD)
            assertTrue(chatSelection.review(saved, add = true).cloud)
            assertTrue(runCatching { chatSelection.apply(local) }.isFailure)
            val note = fixture.notes.createNote(title = "Garden")
            val derived = memories.promoteCandidate(MemoryCandidate("Water the garden on Sunday.",
                com.halo.app.data.notebook.WorkspaceObjectId(note.id), note.revision, acceptedByUser = true))
            val source = chatSelection.review(derived, add = true)
            access.setAccess(note.id, com.halo.app.data.workspace.WorkspaceAiAccess.EXCLUDE_FROM_AI)
            assertTrue(runCatching { chatSelection.apply(source) }.isFailure)
            val edited = chatSelection.review(saved, add = true)
            memories.correctMemory(saved.id, "Basil needs direct sun.")
            assertTrue(runCatching { chatSelection.apply(edited) }.isFailure)
            assertTrue(chatWorkspace.workingSet.first().isEmpty())
        }
    }

    @Test fun hostedMemoryViewMenuInvalidatesThePreviousSectionProjection() {
        renderHub()
        compose.onNodeWithText("View").performClick()
        compose.onNodeWithText("Memories").assertIsDisplayed()
        val previous = actions.value!!
        compose.onNodeWithText("Suggestions").performClick()
        compose.runOnIdle {
            assertFalse(previous.invoke("page.memory.add"))
            assertTrue(actions.value!!.actions.none { it.id in setOf("page.memory.saved", "page.memory.suggestions", "page.memory.history") })
        }
        compose.onNodeWithText("View").performClick()
        compose.onNodeWithText("Learning history").performClick()
        compose.onNodeWithText("View").performClick()
        compose.onNodeWithText("Memories").performClick()
        compose.onNodeWithText("Basil needs bright light.").performScrollTo().assertIsDisplayed()
    }
    @Test fun searchFailureHasAnExplicitRetryWithoutLosingTheRequestedQuery() {
        renderHub()
        compose.runOnIdle { retriever.unavailable = true }
        compose.onNode(hasSetTextAction()).performTextInput("garden")
        await { model.state.value.error != null }
        compose.runOnIdle { retriever.unavailable = false }
        compose.onNodeWithText("Try again").performClick()
        await { model.state.value.error == null && model.state.value.query == "garden" && !model.state.value.loading }
    }
    @Test fun detailCorrectionUsesTheCanonicalMemoryAndRejectsAChangedReview() {
        renderHub(detail = true)
        val id = runBlocking { memories.observeMemories().first().single().id }
        // Share the effect/VM scheduler across native dialog windows.
        compose.runOnIdle { assertTrue(actions.value!!.invoke("object.memory.edit")) }
        await { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.SetText) { assertTrue(it(AnnotatedString("Basil needs a sunny window."))) }
        compose.mainClock.advanceTimeByFrame()
        compose.onNode(isDialog()).captureRoboImage("build/outputs/roborazzi/zone5-memory-correction.png")
        compose.onNodeWithText("Save correction").performClick()
        await { runBlocking { memories.getMemory(id)?.content } == "Basil needs a sunny window." && compose.onAllNodesWithText("Save correction").fetchSemanticsNodes().isEmpty() }
        compose.runOnIdle { assertTrue(actions.value!!.invoke("object.memory.edit")) }
        await { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
        compose.onNode(hasSetTextAction()).performSemanticsAction(SemanticsActions.SetText) { assertTrue(it(AnnotatedString("Unsaved draft."))) }
        runBlocking { memories.correctMemory(id, "External correction.") }
        await { compose.onAllNodesWithText("This memory changed. Close and review it before saving or forgetting.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Save correction").assertIsNotEnabled()
        compose.onNode(hasSetTextAction()).assertTextContains("Unsaved draft.")
        assertEquals("External correction.", runBlocking { memories.getMemory(id)?.content })
    }

}
