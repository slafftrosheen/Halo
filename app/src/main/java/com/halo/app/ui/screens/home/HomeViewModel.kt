package com.halo.app.ui.screens.home

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.halo.app.capture.LocalCaptureStore
import com.halo.app.ai.readRuntimeAiContextPolicy
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.everyday.collectors.SavedArticleIdentity
import com.halo.app.ui.glass.material.HaloRuntimeState
import com.halo.app.ui.state.presenceFromSpeech
import com.halo.cognition.language.InteractionId
import com.halo.engines.speech.SpeechRecognizedPayload
import com.halo.runtime.cognition.context.CognitiveOperatingMode
import com.halo.runtime.cognition.native.calculationCard
import com.halo.runtime.cognition.conversation.ConversationTurn
import com.halo.sdk.provider.*
import com.halo.sdk.runtime.*
import com.halo.runtime.cognition.agent.isTerminal
import com.halo.runtime.cognition.session.CognitiveSession
import com.halo.sdk.runtime.multimodal.MediaAcquisitionException
import com.halo.sdk.runtime.multimodal.MediaFailure
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.async
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class TimelinePreviewEvent(val command: String, val status: String, val timestamp: Long)

data class SpeechRejectionNotice(
    val reasonText: String,
    val timestamp: Long = System.currentTimeMillis(),
    val transcript: String? = null,
    val conversationId: String? = null,
    val outputFailure: Boolean = false,
    val transcriptReview: Boolean = false,
)

private data class VoiceModeReplyCapture(val transactionId: String, val interactionId: String)
private data class VoiceModeReplay(val transactionId: String, val conversationId: String, val ticket: Long)
internal data class HomeSavedArticle(
    val identity: SavedArticleIdentity,
    val title: String,
    val conversationId: String,
    val familyRevision: Long,
)

data class HomeUiState(
    val contextualText: String = "Ready when you are",
    val runtimeState: HaloRuntimeState = HaloRuntimeState.Idle,
    val recentEvents: List<TimelinePreviewEvent> = emptyList(),
    val activeProvider: String = "No provider",
    val providerLocality: String = "Unavailable",
    val activeProviderStatus: String = "Unavailable",
    val activeProviderState: ProviderStatus.State? = null,
    val activeProviderMessage: String? = null,
    val rejectionNotice: SpeechRejectionNotice? = null,
    val sessionState: CognitiveSessionState = CognitiveSessionState.Idle,
    val speechActive: Boolean = false,
    val speechProcessing: Boolean = false,
    val speechReady: Boolean = true,
    val microphonePermissionGranted: Boolean = true,
    val presentedResponse: String? = null,
    val presentedIdentity: PresentedAssistantResponse? = null,
    val nativeReceiptCopy: HomeNativeReceiptCopy? = null,
    val nativePhotoTarget: HomePhotoTarget? = null,
    val photoHistory: Map<String, HomePhotoTarget> = emptyMap(),
    val nativeImportTarget: HomeImportTarget? = null,
    val importHistory: Map<String, HomeImportTarget> = emptyMap(),
    val conversationId: String? = null,
    /**
     * MINING-P2-001: committed structured presentation for the current answer, when the turn carried
     * one. Display only — [presentedResponse] remains the spoken and persisted text.
     */
    val structuredPresentation: com.halo.runtime.cognition.interaction.StructuredPresentation? = null,
    val orb: com.halo.app.ui.presence.HaloOrbPresentation = com.halo.app.ui.presence.HaloOrbPresentation(),
    val inputStatus: SpeechInputStatus = SpeechInputStatus(),
    val runtimeTaskStatus: String? = null,
    val runtimeWaitingCount: Int = 0,
    val runtimeWaitingState: com.halo.runtime.cognition.agent.AgentRunState? = null,
    val longTaskProgress: com.halo.runtime.cognition.interaction.StructuredPresentation? = null,
    val workflowSummary: String? = null,
    val workflowSteps: List<String> = emptyList(),
    val longTaskStatus: String? = null,
    val researchResult: Boolean = false,
    /** Journal-backed receipt belonging to the current conversation, if any. */
    val toolReceipt: HomeToolResultReceipt? = null,
    val calculations: Map<String, com.halo.runtime.cognition.native.NativeCalculationCard> = emptyMap(),
    val regenerableTurnId: String? = null,
    val replyActions: Map<String, List<HomeReplyAction>> = emptyMap(),
)

class HomeUiMapper : RuntimeUiMapper<HomeUiState> {
    fun map(
        snapshot: RuntimeSnapshot,
        sessionState: CognitiveSessionState,
        selectedProviderId: String? = null,
        selectedModelId: String? = null,
        diagnostics: List<AiProviderDiagnostic> = emptyList()
    ): HomeUiState {
        val speechRuntimeState = presenceFromSpeech(snapshot.speech)

        val speechIsActive = when (snapshot.speech) {
            SpeechSessionState.Capturing,
            SpeechSessionState.Recognizing -> true
            else -> false
        }
        // Thinking + no cognitive transaction yet is the buffered STT decode
        // boundary. Keep it separate from microphone ownership and LLM reasoning.
        val speechIsProcessing =
            snapshot.speech == SpeechSessionState.Thinking &&
                sessionState == CognitiveSessionState.Idle

        val uiRuntimeState = when {
            snapshot.speech == SpeechSessionState.Speaking -> HaloRuntimeState.Speaking
            speechIsActive -> speechRuntimeState
            sessionState is CognitiveSessionState.PreparingContext -> HaloRuntimeState.Reasoning
            sessionState is CognitiveSessionState.Reasoning -> HaloRuntimeState.Reasoning
            sessionState is CognitiveSessionState.Streaming -> HaloRuntimeState.Reasoning
            sessionState is CognitiveSessionState.ExecutingTool -> HaloRuntimeState.Executing
            // A failed cognitive turn is terminal and must not hold the presence in
            // Recovering. Keep the error text visible while returning the orb and
            // microphone affordance to the actual speech runtime state.
            sessionState is CognitiveSessionState.Failed -> speechRuntimeState
            else -> speechRuntimeState
        }

        val contextualText = when (sessionState) {
            is CognitiveSessionState.PreparingContext -> "Preparing context..."
            is CognitiveSessionState.Reasoning -> "Reasoning..."
            is CognitiveSessionState.Streaming -> sessionState.text.ifBlank { "Responding…" }
            is CognitiveSessionState.ExecutingTool -> if (sessionState.toolId.startsWith("halo_ui_") ||
                sessionState.toolId in setOf("halo_read_screen", "halo_find_on_screen")) "Operating the current screen"
                else "Executing ${sessionState.toolId}..."
            is CognitiveSessionState.Completed -> sessionState.response.text.ifBlank { "Completed" }
            is CognitiveSessionState.Failed -> "Error: ${sessionState.message}"
            CognitiveSessionState.Idle -> when {
                speechIsProcessing -> "Transcribing speech…"
                else -> when (uiRuntimeState) {
                    HaloRuntimeState.Idle -> "Ready when you are"
                    HaloRuntimeState.Capturing -> "Listening"
                    HaloRuntimeState.Recognizing -> "Understanding"
                    HaloRuntimeState.Reasoning -> "Reasoning"
                    HaloRuntimeState.Speaking -> "Speaking"
                    else -> "Processing..."
                }
            }
        }
        val selectedDiagnostic = diagnostics.find { it.providerId == selectedProviderId }
        val snapshotProvider = snapshot.providers.find { it.isSelected }
        val activeProviderText = selectedDiagnostic?.let { diagnostic ->
            val modelSuffix = selectedModelId?.let { " · $it" }
                ?: diagnostic.selectedModelId?.let { " · $it" }
                ?: ""
            "${diagnostic.displayName}$modelSuffix"
        } ?: snapshotProvider?.let { provider ->
            "${provider.name}${provider.activeModel?.let { " · $it" } ?: ""}"
        } ?: "No provider"
        val providerStatus = selectedDiagnostic?.state?.name
            ?: snapshotProvider?.status
            ?: "Unavailable"
        val providerState = selectedDiagnostic?.state ?: snapshotProvider?.status?.let { raw ->
            ProviderStatus.State.values().firstOrNull { state ->
                state.name.equals(raw.trim(), ignoreCase = true)
            }
        }
        return HomeUiState(
            contextualText = contextualText,
            runtimeState = uiRuntimeState,
            recentEvents = snapshot.timeline.map { TimelinePreviewEvent(it.title, it.status, it.timestamp.toEpochMilli()) },
            activeProvider = activeProviderText,
            providerLocality = selectedDiagnostic?.let { if (it.local) "Local" else "Network" } ?: "Unavailable",
            activeProviderStatus = providerStatus,
            activeProviderState = providerState,
            activeProviderMessage = selectedDiagnostic?.message,
            sessionState = sessionState,
            speechActive = speechIsActive,
            speechProcessing = speechIsProcessing
        )
    }

    override fun map(snapshot: RuntimeSnapshot): HomeUiState = map(snapshot, CognitiveSessionState.Idle)
}

/** Immutable Home projection. Platform and repository reads run in the ViewModel's IO scope. */
data class HomeDashboardState(val assistantActive: Boolean = false,
    val nativeReady: Boolean = false, val quickTools: Set<String> = emptySet())

class HomeSourceDependencies(
    val visual: StateFlow<com.halo.app.capture.VisualAttachment?>,
    val providers: StateFlow<List<com.halo.app.ai.ProviderControlRow>>,
    val refresh: suspend () -> HomeDashboardState,
    val chooseChatProvider: (String) -> Boolean = { false },
    val catalog: suspend (HomeToolCatalogRequest) -> HomeToolCatalogSnapshot = { HomeToolCatalogSnapshot(loading = false) },
)

class HomeViewModel(
    private val snapshotManager: RuntimeSnapshotSource,
    private val commandBus: CommandBus,
    private val eventBus: EventBus,
    private val cognitiveSession: CognitiveSession,
    private val stopSpeechOutput: () -> Unit,
    private val pauseSpeechOutput: () -> Boolean = { false },
    private val resumeSpeechOutput: () -> Boolean = { false },
    val speechOutputPaused: StateFlow<Boolean> = MutableStateFlow(false),
    private val aiProviderRouter: AiProviderRouter? = null,
    private val speechAvailability: StateFlow<Boolean> = MutableStateFlow(true),
    private val microphonePermission: StateFlow<Boolean> = MutableStateFlow(true),
    private val networkRevision: StateFlow<Long> = MutableStateFlow(0L),
    private val speechInput: StateFlow<SpeechInputStatus> = MutableStateFlow(SpeechInputStatus()),
    private val runtimeProjection: com.halo.app.ui.state.RuntimeUiProjection? = null,
    private val notebook: com.halo.app.data.notebook.NotebookRepository? = null,
    private val conversations: com.halo.app.data.RoomConversationStore? = null,
    private val database: com.halo.app.data.AppDatabase? = null,
    val workspace: com.halo.app.data.WorkspaceContextStore? = null,
    val captures: com.halo.app.capture.LocalCaptureStore? = null,
    private val agentRuns: com.halo.runtime.cognition.agent.AgentRunStore? = null,
    private val dailyController: com.halo.app.daily.DailyAssistantController? = null,
    private val continuityOwner: com.halo.runtime.cognition.continuity.InteractionContinuityCoordinator? = null,
    private val endpointSource: StateFlow<List<com.halo.runtime.cognition.continuity.InteractionEndpointState>> = MutableStateFlow(emptyList()),
    private val captureProjection: com.halo.app.continuity.RecentCaptureProjection? = null,
    private val homeSources: HomeSourceDependencies? = null,
    private val composerDraftStore: ComposerDraftStore? = null,
    private val answerReplay: com.halo.app.controls.CompletedAnswerReplay? = null,
) : ViewModel() {
    private val transientComposerDrafts = MutableStateFlow<Map<String, ComposerDraftState>>(emptyMap())
    val composerDrafts: StateFlow<Map<String, ComposerDraftState>> = composerDraftStore?.states ?: transientComposerDrafts
    val composerCleanupFailed: StateFlow<Boolean> = composerDraftStore?.cleanupFailure ?: MutableStateFlow(false)
    private var composerNavigationGeneration = 0L
    private var temporaryDraftTarget: String? = null
    private data class SubmittedDraft(val conversation: String, val revision: Long, val literal: String,
        val destination: String, var clearedRevision: Long? = null, var clearedConversation: String? = null)
    private val submittedDrafts = linkedMapOf<String, SubmittedDraft>()
    fun loadComposerDraft(id: String) { composerDraftStore?.let { owner -> viewModelScope.launch {
        owner.load(id)
        if (id.isNotBlank() && temporaryDraftTarget == id && !owner.hasRestoredTemporary()) {
            owner.migrateTemporary(id, expectedTargetRevision = 0L).join()
        }
    } } }
    fun updateComposerDraft(id: String, text: String) {
        val owner = composerDraftStore
        if (owner == null) {
            val old = transientComposerDrafts.value[id]
            transientComposerDrafts.value = transientComposerDrafts.value + (id to ComposerDraftState(text, (old?.revision ?: 0) + 1))
            return
        }
        val anchored = temporaryDraftTarget?.takeIf { id.isBlank() && it == conversations?.activeConversationId() }
        if (anchored != null && owner.current("")?.text.isNullOrEmpty()) { owner.save(anchored, text); return }
        owner.save(id, text)
        if (id.isBlank()) {
            val sourceRevision = owner.current("")?.revision
            val navigation = composerNavigationGeneration
            viewModelScope.launch {
                conversations?.awaitReady()
                val target = conversations?.activeConversationId()
                if (navigation == composerNavigationGeneration && !target.isNullOrBlank()) {
                    temporaryDraftTarget = target
                    owner.load(target)
                    if (!owner.hasRestoredTemporary()) owner.migrateTemporary(target, sourceRevision, 0L).join()
                }
            }
        }
    }
    fun retryComposerDraft(id: String) { composerDraftStore?.retry(id) }
    fun reloadComposerDraft(id: String) { composerDraftStore?.reload(id) }
    fun replaceUnreadableComposerDraft(id: String, expectedRevision: Long? = null) { composerDraftStore?.replaceUnreadable(id, expectedRevision) }
    fun recoverStartupDraft(id: String) { if (id.isNotBlank()) composerDraftStore?.migrateTemporary(id) }
    fun retryDeletedDraftCleanup() { val db = database ?: return; composerDraftStore?.let { owner -> viewModelScope.launch {
        conversations?.awaitReady()
        owner.pruneDeleted { id ->
            val row = db.notebookDao().getWorkspaceObject(id)
            row == null || row.type != "CONVERSATION" || row.lifecycle == "TRASHED"
        }
    } } }
    private val _dashboard = MutableStateFlow(HomeDashboardState())
    val dashboard: StateFlow<HomeDashboardState> = _dashboard.asStateFlow()
    private val _visualAttachment = MutableStateFlow<com.halo.app.capture.VisualAttachment?>(null)
    val visualAttachment: StateFlow<com.halo.app.capture.VisualAttachment?> = _visualAttachment.asStateFlow()
    private val _providerRows = MutableStateFlow<List<com.halo.app.ai.ProviderControlRow>>(emptyList())
    private val _toolCatalog = MutableStateFlow(HomeToolCatalogSnapshot())
    val toolCatalog = _toolCatalog.asStateFlow()
    private val _orbCatalogRequest = MutableStateFlow<com.halo.app.ui.presence.HaloToolCatalogRequest?>(null)
    val orbCatalogRequest = _orbCatalogRequest.asStateFlow()
    fun requestOrbCatalog(request: com.halo.app.ui.presence.HaloToolCatalogRequest) { _orbCatalogRequest.value = request }
    fun consumeOrbCatalog(request: com.halo.app.ui.presence.HaloToolCatalogRequest) { _orbCatalogRequest.compareAndSet(request, null) }
    fun stopOrbInteraction() {
        val current = uiState.value
        if (current.inputStatus.capturing || current.speechActive || current.speechProcessing || listeningRequested.value ||
            current.runtimeState == HaloRuntimeState.Recognizing)
            cancelVoiceInput()
        else cancelSession()
    }
    private var toolCatalogRefresh: kotlinx.coroutines.Job? = null
    private val _importedSource = MutableStateFlow<HomeImportedSource?>(null)
    val importedSource = _importedSource.asStateFlow()
    val importingSource = MutableStateFlow(false)
    val sourceImportFailed = MutableStateFlow(false)
    private val _bindingSource = MutableStateFlow(false)
    val bindingSource = _bindingSource.asStateFlow()
    private var sourceBindingJob: kotlinx.coroutines.Job? = null
    private var sourceBindingGeneration = 0L
    private var voiceStartGeneration = 0L
    val providerRows: StateFlow<List<com.halo.app.ai.ProviderControlRow>> = _providerRows.asStateFlow()
    fun chooseChatProvider(id: String): Boolean = homeSources?.chooseChatProvider?.invoke(id) == true
    val chatProviderId: StateFlow<String?> = aiProviderRouter?.selectedProviderId ?: MutableStateFlow(null)

    val dailyAssistant: StateFlow<com.halo.app.daily.DailyAssistantSnapshot> = dailyController?.snapshot
        ?: MutableStateFlow(com.halo.app.daily.DailyAssistantSnapshot())
    val continuity = continuityOwner?.state ?: MutableStateFlow(com.halo.runtime.cognition.continuity.InteractionContinuityState())
    val continuityEndpoints = endpointSource
    val recentCapture = captureProjection?.recent ?: MutableStateFlow<com.halo.app.continuity.RecentCapture?>(null)
    fun dismissRecentCapture() { captureProjection?.dismiss() }
    fun handoff(endpoint: com.halo.runtime.cognition.continuity.InteractionEndpoint) { viewModelScope.launch {
        val current = continuity.value
        current.interactionId?.let { continuityOwner?.handoff(it, endpoint, runId = current.runId) }
    } }

    val blockedRecovery = MutableStateFlow<com.halo.runtime.cognition.agent.recovery.AgentRecoveryBlocked?>(null)
    fun rebindBlockedRecovery() {
        val blocked = blockedRecovery.value ?: return
        blockedRecovery.value = null
        cognitiveSession.resume(com.halo.runtime.cognition.agent.AgentRunId(blocked.runId), continueInCurrentConversation = true)
    }
    fun cancelBlockedRecovery() { viewModelScope.launch {
        val blocked = blockedRecovery.value ?: return@launch
        ManualDependencyGraph.agentRunCoordinator.cancel(com.halo.runtime.cognition.agent.AgentRunId(blocked.runId), "Cancelled by user")
        blockedRecovery.value = null
    } }

    init {
        viewModelScope.launch { eventBus.observe(com.halo.runtime.cognition.agent.recovery.AgentRecoveryBlocked::class.java).collect {
            if (it.reason.startsWith("Conversation unavailable")) blockedRecovery.value = it
        } }
        homeSources?.let { sources ->
            viewModelScope.launch { sources.visual.collect { _visualAttachment.value = it } }
            viewModelScope.launch { sources.providers.collect { _providerRows.value = it } }
            refreshDashboard()
        }
    }
    fun refreshDashboard() = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
        dailyController?.refresh()
        homeSources?.let { _dashboard.value = it.refresh() }
    }
    fun refreshToolCatalog(localOnly: Boolean = false) {
        toolCatalogRefresh?.cancel()
        _toolCatalog.update { it.copy(loading = true) }
        toolCatalogRefresh = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val request = if (localOnly) HomeToolCatalogRequest.local() else toolCatalogRequest()
                val value = homeSources?.catalog?.invoke(request) ?: HomeToolCatalogSnapshot(loading = false)
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _toolCatalog.value = value
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                _toolCatalog.value = HomeToolCatalogSnapshot(loading = false)
            }
        }
    }
    /** A fresh presentation decision, never execution authority. The sheet owns cancellation. */
    suspend fun resolveToolAction(id: String): HomeToolAction? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val expected = HomeToolCatalog.descriptors.firstOrNull { it.id == id } ?: return@withContext null
        val local = expected.action == HomeToolAction.LOCAL_DRAFT
        val request = if (local) HomeToolCatalogRequest.local(id) else toolCatalogRequest()
        val latest = homeSources?.catalog?.invoke(request) ?: return@withContext null
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (latest.loading) return@withContext null
        val checked = latest.entries.singleOrNull { it.descriptor == expected }
        if (local && checked != null) {
            _toolCatalog.update { current ->
                current.copy(entries = current.entries.map { if (it.descriptor.id == id) checked else it })
            }
        } else if (!local) _toolCatalog.value = latest
        checked?.takeIf { it.canUse }?.descriptor?.action
    }
    private fun toolCatalogRequest() = HomeToolCatalogRequest(voiceModeActive.value,
        lastVoiceResponseConversation.value != null && lastVoiceResponseConversation.value == conversations?.activeConversationId(),
        voiceStartAllowed())

    private fun voiceStartAllowed() = !ManualDependencyGraph.isHaloPaused() && homeVoiceStartAllowed(cognitiveSession.state.value,
        snapshotManager.snapshot.value.speech, textSubmission.value.busy, _conversationChanging.value, _listeningRequested.value)
    fun recordDailyAction(action: com.halo.app.daily.DailyAssistantAction) { dailyController?.recordAction(action) }

    private val mapper = HomeUiMapper()
    private val voiceInputCommands = VoiceInputCommandQueue()
    private val conversationNavigationMutex = Mutex()
    private val _conversationChanging = MutableStateFlow(false)
    val conversationChanging = _conversationChanging.asStateFlow()
    private val _listeningRequested = MutableStateFlow(false)
    val listeningRequested: StateFlow<Boolean> = _listeningRequested.asStateFlow()
    private val _voiceModeActive = MutableStateFlow(false)
    val voiceModeActive: StateFlow<Boolean> = _voiceModeActive.asStateFlow()
    private val _voiceModeListeningPaused = MutableStateFlow(false)
    val voiceModeListeningPaused: StateFlow<Boolean> = _voiceModeListeningPaused.asStateFlow()
    private val _voiceModeStartRequested = MutableStateFlow(false)
    val voiceModeStartRequested: StateFlow<Boolean> = _voiceModeStartRequested.asStateFlow()
    private val _voiceModeStartRequestId = MutableStateFlow(0L)
    val voiceModeStartRequestId: StateFlow<Long> = _voiceModeStartRequestId.asStateFlow()
    val lastVoiceResponseConversation: StateFlow<String?> = answerReplay?.availableConversation ?: MutableStateFlow(null)
    private val _voiceReadAlong = MutableStateFlow<HomeVoiceReadAlongState?>(null)
    internal val voiceReadAlong = _voiceReadAlong.asStateFlow()
    private val voiceModeLock = Any()
    private var voiceModeConversationId: String? = null
    private var voiceModeCaptureId: String? = null
    private var voiceModeBargeInInteractionId: String? = null
    private var voiceModeReplyCapture: VoiceModeReplyCapture? = null
    private var voiceModeReplay: VoiceModeReplay? = null
    private val voiceResponseCaptures = LinkedHashMap<String, String>()
    private val _publishedResponse = MutableStateFlow<PresentedAssistantResponse?>(null)
    private val _sessionPresentationEnabled = MutableStateFlow(true)
    private val textSubmissions = TextSubmissionTracker()
    val textSubmission = textSubmissions.state
    val conversationTurns get() = conversations?.turns ?: MutableStateFlow(emptyList<ConversationTurn>())
    val savedConversations = conversations?.conversations
        ?: MutableStateFlow(emptyList<com.halo.app.data.PersistedConversation>())

    internal fun observePhoto(target: HomePhotoTarget) = combine(
        com.halo.app.nativeactions.NativeActivityRequests.watchPhoto(
            target.requestId, target.conversationId, target.captureInteractionId),
        captures?.observeSavedPhonePhoto(target.requestId) ?: kotlinx.coroutines.flow.flowOf(null),
    ) { live, savedObjectId -> availableHomePhoto(target, live, savedObjectId) }

    private var lastProjectedResponseKey: String? = null
    val selectedMode = MutableStateFlow(CognitiveOperatingMode.AUTO)

    private val _speechRejectionNotice = MutableStateFlow<SpeechRejectionNotice?>(null)
    private var intentionallyCancelledVoiceCapture: String? = null

    val uiState: StateFlow<HomeUiState> = combine(
        snapshotManager.snapshot,
        cognitiveSession.state,
        aiProviderRouter?.selectedProviderId ?: MutableStateFlow<String?>(null),
        aiProviderRouter?.selectedModelId ?: MutableStateFlow<String?>(null),
        aiProviderRouter?.diagnosticsFlow ?: MutableStateFlow(emptyList<AiProviderDiagnostic>()),
        _publishedResponse,
        _sessionPresentationEnabled,
        conversations?.turns ?: MutableStateFlow(emptyList<ConversationTurn>()),
        speechAvailability,
        microphonePermission,
        speechInput,
        runtimeProjection?.taskSummary ?: MutableStateFlow(
            com.halo.app.ui.state.RuntimeTaskSummary(0, 0)
        ),
        agentRuns?.observeRuns() ?: kotlinx.coroutines.flow.flowOf(emptyList<com.halo.runtime.cognition.agent.AgentRun>()),
        _speechRejectionNotice,
        conversations?.activeConversation ?: MutableStateFlow<String?>(null),
    ) { args ->
        @Suppress("UNCHECKED_CAST")
        val snapshot = args[0] as RuntimeSnapshot
        val sessionState = args[1] as CognitiveSessionState
        val selectedProviderId = args[2] as String?
        val selectedModelId = args[3] as String?
        @Suppress("UNCHECKED_CAST") val diagnostics = args[4] as List<AiProviderDiagnostic>
        val publishedResponse = args[5] as PresentedAssistantResponse?
        val sessionPresentationEnabled = args[6] as Boolean
        @Suppress("UNCHECKED_CAST") val turns = args[7] as List<com.halo.runtime.cognition.conversation.ConversationTurn>
        val speechReady = args[8] as Boolean
        val microphonePermissionGranted = args[9] as Boolean
        val input = args[10] as SpeechInputStatus
        @Suppress("UNCHECKED_CAST") val runs = args[12] as List<com.halo.runtime.cognition.agent.AgentRun>
        val rejectionNotice = args[13] as SpeechRejectionNotice?
        val activeConversationId = conversations?.activeConversationId().orEmpty()
        val taskSummary = homeConversationTaskSummary(runs, activeConversationId)
        val root = runs.filter { it.parentRunId == null && activeConversationId.isNotBlank() &&
            com.halo.runtime.cognition.continuity.RunContinuityResolver.conversationId(it) == activeConversationId
        }.maxByOrNull { it.updatedAt }
        val children = runs.filter { it.parentRunId == root?.id }
        val research = children.isNotEmpty() && root?.steps?.any {
            it is com.halo.runtime.cognition.agent.AgentStep.ToolInvocationPrepared && it.toolId in setOf("halo_research", "halo_delegate_task")
        } == true
        val phoneWorkflow = root?.let { com.halo.runtime.cognition.ui.UiWorkflowProjector.from(it) }
        val longTask = root?.takeIf { children.isNotEmpty() || phoneWorkflow != null || it.steps.any { step ->
            step is com.halo.runtime.cognition.agent.AgentStep.PlanCreated || step is com.halo.runtime.cognition.agent.AgentStep.ToolInvocationPrepared } }
        val workflowPlan = root?.steps?.filterIsInstance<com.halo.runtime.cognition.agent.AgentStep.PlanCreated>()?.lastOrNull { it.steps.isNotEmpty() }
        val presented = HomeResponseProjector.project(
            activeConversationId,
            sessionState,
            publishedResponse,
            turns,
            sessionPresentationEnabled && (continuity.value.conversationId == null || continuity.value.conversationId == activeConversationId),
        )
        presented?.let {
            val key = "${it.conversationId}:${it.turnId}:${it.source}:${it.text.length}"
            if (key != lastProjectedResponseKey) {
                lastProjectedResponseKey = key
                Log.i("HomeViewModel", "HALO_HOME_RESPONSE_PROJECTED conversationId=${it.conversationId} " +
                    "turnId=${it.turnId} interactionId=${it.interactionId} requestId=${it.requestId} " +
                    "source=${it.source} textLength=${it.text.length}")
            }
        }
        val belongsHere = continuity.value.conversationId == null || continuity.value.conversationId == activeConversationId
        val mapped = mapper.map(snapshot, if (belongsHere) sessionState else CognitiveSessionState.Idle, selectedProviderId, selectedModelId, diagnostics)
        val durableStatus = taskSummary.statusText.takeIf {
            sessionState == CognitiveSessionState.Idle &&
                !mapped.speechActive &&
                !mapped.speechProcessing
        }
        val phoneStatus = phoneWorkflow?.takeUnless { it.state in setOf(com.halo.runtime.cognition.ui.UiWorkflowPhase.COMPLETED,
            com.halo.runtime.cognition.ui.UiWorkflowPhase.FAILED) }?.let { workflow ->
            val phase = when (workflow.state) {
                com.halo.runtime.cognition.ui.UiWorkflowPhase.OBSERVING -> "Reading screen"
                com.halo.runtime.cognition.ui.UiWorkflowPhase.READY -> "Ready to act"
                com.halo.runtime.cognition.ui.UiWorkflowPhase.WAITING_FOR_APPROVAL -> "Needs your approval"
                com.halo.runtime.cognition.ui.UiWorkflowPhase.ACTING -> "Acting"
                com.halo.runtime.cognition.ui.UiWorkflowPhase.SETTLING -> "Waiting for screen"
                com.halo.runtime.cognition.ui.UiWorkflowPhase.VERIFYING -> "Verifying effect"
                else -> "Thinking about the next step"
            }
            listOfNotNull(phase, workflow.preview?.description).joinToString(" · ")
        }
        val contextualText = phoneStatus?.takeIf { !mapped.speechActive && !mapped.speechProcessing } ?: durableStatus ?: mapped.contextualText
        val sourceLabel = when (val route = input.turn?.route) {
            SpeechInputRoute.Phone, null -> "Built-in microphone"
            is SpeechInputRoute.Device -> route.displayName
                ?: when (route.kind) {
                    AudioDeviceKind.WEARABLE -> "Wearable microphone"
                    AudioDeviceKind.HEADSET -> "Headset microphone"
                    AudioDeviceKind.EARBUDS -> "Earbuds microphone"
                    AudioDeviceKind.USB_AUDIO -> "USB microphone"
                    AudioDeviceKind.HOST_EXTERNAL -> "External microphone"
                    AudioDeviceKind.UNKNOWN_EXTERNAL -> "External audio"
                }
        }
        val nativeReceipt = projectHomeNativeReceipt(presented, turns, runs)
        val history = projectNativeHistory(activeConversationId, turns, runs)
        val runsById = runs.associateBy { it.id.value }
        val calculations = turns.asSequence().filter { it.conversationId == activeConversationId && it.metadata["haloResultTool"] == "halo_calc_evaluate" }
            .mapNotNull { turn -> runsById[turn.metadata["runId"]]?.let { turn.calculationCard(activeConversationId, it) }?.let { turn.id to it } }.toMap()
        mapped.copy(calculations = calculations,
                contextualText = if (sessionState is CognitiveSessionState.Completed && continuity.value.conversationId != null && continuity.value.conversationId != activeConversationId) "Reply saved to its original conversation" else contextualText,
                inputStatus = input,
                orb = com.halo.app.ui.presence.HaloOrbPresentation(
                    phase = mapped.runtimeState,
                    label = contextualText,
                    source = sourceLabel,
                    inputLevel = if (input.capturing) input.inputLevel else 0f,
                    failed = sessionState is CognitiveSessionState.Failed,
                    transition = (sessionState as? CognitiveSessionState.ExecutingTool)?.hashCode() ?: 0
                ),
                presentedResponse = presented?.text,
                presentedIdentity = presented,
                nativeReceiptCopy = nativeReceipt?.copy,
                nativePhotoTarget = nativeReceipt?.photo,
                photoHistory = history.mapNotNull { (id, entry) -> entry.photo?.let { id to it } }.toMap(),
                nativeImportTarget = nativeReceipt?.picker,
                importHistory = history.mapNotNull { (id, entry) -> entry.picker?.let { id to it } }.toMap(),
                conversationId = activeConversationId,
                structuredPresentation = presented?.structured,
                speechReady = speechReady,
                microphonePermissionGranted = microphonePermissionGranted,
                runtimeTaskStatus = durableStatus,
                runtimeWaitingCount = taskSummary.waitingCount,
                runtimeWaitingState = taskSummary.primaryWaitingRun?.state.takeIf { durableStatus != null },
                researchResult = research && turns.lastOrNull()?.metadata?.get("runId") == root?.id?.value,
                longTaskProgress = longTask?.let { homeTaskProgress(it.steps) },
                workflowSummary = workflowPlan?.summary,
                workflowSteps = workflowPlan?.steps.orEmpty(),
                longTaskStatus = phoneWorkflow?.let { "${it.state.name.lowercase().replace('_', ' ')} · ${it.preview?.description.orEmpty()} · ${it.actionCount} actions · ${it.scrollCount} scrolls" } ?: longTask?.takeIf { children.isNotEmpty() }?.let { "${children.count { child -> child.state == com.halo.runtime.cognition.agent.AgentRunState.COMPLETED }} / ${children.size} tasks complete · ${children.count { child -> child.state == com.halo.runtime.cognition.agent.AgentRunState.FAILED }} failed" },
                rejectionNotice = rejectionNotice?.takeIf { it.conversationId == null || it.conversationId == activeConversationId },
                toolReceipt = homeLatestToolReceipt(
                    runs, activeConversationId, continuity.value.runId?.value,
                ),
                regenerableTurnId = turns.lastOrNull()?.takeIf { turn -> turn.conversationId == activeConversationId &&
                    runs.singleOrNull { it.id.value == turn.metadata["runId"] }?.let { canRegenerateAnswer(turn, it) } == true }?.id,
                replyActions = homeReplyActions(turns, runs, activeConversationId),
            )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(0), HomeUiState())

    init {
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            composerDraftStore?.load("")
        }
        composerDraftStore?.let { owner -> viewModelScope.launch {
            textSubmission.collect { receipt ->
                val original = submittedDrafts[receipt.interactionId] ?: return@collect
                if (receipt.accepted && original.clearedRevision == null && receipt.conversationId == original.destination) {
                    owner.resolveIdentity(original.conversation, original.revision, original.literal)?.takeIf {
                        it.conversationId == original.destination || it.conversationId.isEmpty() && original.conversation.isEmpty()
                    }?.let { exact ->
                        original.clearedRevision = owner.replaceIfCurrent(exact.conversationId, exact.revision, exact.literal, "")
                        if (original.clearedRevision != null) original.clearedConversation = exact.conversationId
                    }
                }
                if (receipt.needsRecovery) original.clearedRevision?.let { revision ->
                    original.clearedConversation?.let { key -> owner.replaceIfCurrent(key, revision, "", original.literal) }
                }
            }
        } }
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            eventBus.events().collect { event ->
                _voiceReadAlong.value = advanceHomeVoiceReadAlong(_voiceReadAlong.value, event)
                when (event) {
                    is com.halo.engines.speech.ListeningStarted -> synchronized(voiceModeLock) {
                        if (_voiceModeActive.value) {
                            val currentConversation = conversations?.activeConversationId()
                            if (currentConversation == voiceModeConversationId) voiceModeCaptureId = event.captureId
                            else endVoiceModeState()
                        }
                    }
                    is StreamingSpeechPrepared -> event.sourceCaptureId?.let { captureId ->
                        synchronized(voiceModeLock) { rememberVoiceResponse(event.interactionId, captureId) }
                    }
                    is TtsRequested -> event.interactionId?.let { interactionId ->
                        event.sourceCaptureId?.let { captureId -> synchronized(voiceModeLock) {
                            rememberVoiceResponse(interactionId, captureId)
                        } }
                    }
                    is TtsStarted -> armVoiceModeReplyCapture(event)
                    is CognitiveFailed -> {
                        // A failed voice turn may never issue TTS. Keep the session recoverable
                        // and require a fresh tap before taking any more audio from the user.
                        synchronized(voiceModeLock) {
                            val captureId = event.interactionId
                            if (_voiceModeActive.value && captureId != null && captureId == voiceModeCaptureId &&
                                voiceModeConversationId == conversations?.activeConversationId()) {
                                _voiceModeListeningPaused.value = true
                                _listeningRequested.value = false
                            }
                        }
                    }
                    is SpeechInterruptionAccepted -> synchronized(voiceModeLock) {
                        val reply = voiceModeReplyCapture
                        if (reply?.transactionId == event.outputTransactionId && voiceModeCaptureId == event.captureId) {
                            voiceModeBargeInInteractionId = reply.interactionId
                            voiceModeReplyCapture = null
                        }
                    }
                    is TtsCompleted -> {
                        resumeVoiceModeAfterReplay(event.transactionId)
                        val (captureId, interruptedByUser) = event.interactionId?.let { interactionId -> synchronized(voiceModeLock) {
                            if (voiceModeReplyCapture?.transactionId == event.transactionId) voiceModeReplyCapture = null
                            val capture = voiceResponseCaptures.remove(interactionId)
                            val interrupted = voiceModeBargeInInteractionId == interactionId
                            if (interrupted) voiceModeBargeInInteractionId = null
                            capture to interrupted
                        } } ?: (null to false)
                        if (captureId != null && !interruptedByUser) resumeVoiceModeAfterReply(captureId)
                    }
                    is TtsCancelled, is TtsFailed -> {
                        val interactionId = when (event) {
                            is TtsCancelled -> event.interactionId
                            is TtsFailed -> event.interactionId
                            else -> null
                        }
                        val transactionId = when (event) {
                            is TtsCancelled -> event.transactionId
                            is TtsFailed -> event.transactionId
                            else -> null
                        }
                        clearVoiceModeReplay(transactionId)
                        val (captureId, interruptedByUser, replyCaptureCancelled) = interactionId?.let { id -> synchronized(voiceModeLock) {
                            val capture = voiceResponseCaptures.remove(id)
                            val interrupted = voiceModeBargeInInteractionId == id
                            if (interrupted) voiceModeBargeInInteractionId = null
                            val replyCancelled = voiceModeReplyCapture?.transactionId == transactionId
                            if (replyCancelled) voiceModeReplyCapture = null
                            Triple(capture, interrupted, replyCancelled)
                        } } ?: Triple(null, false, false)
                        if (replyCaptureCancelled && !interruptedByUser) stopVoiceMode()
                        else if (captureId != null && !interruptedByUser) endVoiceModeForCapture(captureId)
                    }
                    else -> Unit
                }
                textSubmissions.onEvent(event)
            }
        }
        viewModelScope.launch {
            var previous: String? = null
            cognitiveSession.activeInteractionIds.collect { active ->
                val ended = previous
                previous = active
                val submission = textSubmission.value
                if (ended != null && ended != active && submission.interactionId == ended && submission.busy) {
                    val committed = submission.conversationId?.let { conversations?.turnsForConversation(it) }
                        .orEmpty().any { it.metadata["interactionId"] == ended }
                    textSubmissions.ownerEnded(ended, committed)
                }
            }
        }
        viewModelScope.launch {
            eventBus.observe(SpeechRejected::class.java).collect { rejected ->
                val capture = rejected.input?.captureId ?: rejected.captureId
                if (capture == intentionallyCancelledVoiceCapture && intentionallyCancelledVoiceCapture != null) return@collect
                // Recognition may finish after Stop, a new capture, or a conversation switch.
                // A terminal event for the old capture must not clear the new listening intent.
                val currentCapture = speechInput.value.turn?.captureId
                    ?: synchronized(voiceModeLock) { voiceModeCaptureId }
                if (capture != null && currentCapture != null && capture != currentCapture) return@collect
                if (rejected.input?.conversationId?.let { it != conversations?.activeConversationId() } == true) return@collect
                _listeningRequested.value = false
                val mayRecapture = com.halo.engines.speech.SpeechRejectionReason.entries
                    .firstOrNull { it.name == rejected.reason }?.allowsAutomaticRecapture == true
                val continueVoiceMode = capture != null && mayRecapture && synchronized(voiceModeLock) {
                    _voiceModeActive.value && !_voiceModeListeningPaused.value && voiceModeCaptureId == capture &&
                        voiceModeConversationId != null && voiceModeConversationId == conversations?.activeConversationId()
                } && !_conversationChanging.value && speechAvailability.value && microphonePermission.value
                if (continueVoiceMode) {
                    _speechRejectionNotice.value = null
                    resumeVoiceModeAfterReply(requireNotNull(capture))
                    return@collect
                }
                val needsReview = rejected.reason == "TRANSCRIPT_REVIEW" && rejected.text.isNotBlank()
                if (capture != null && !pauseVoiceModeForInputRecovery(capture)) {
                    endVoiceModeForCapture(capture)
                }
                val friendlyReason = when (rejected.reason) {
                    "REPETITIVE_HALLUCINATION" -> "repetitive recognition"
                    "INSUFFICIENT_VOICED_AUDIO" -> "audio was too quiet or short"
                    "NO_SPEECH" -> "no speech detected"
                    "EMPTY" -> "The recognizer returned no words. Try speaking again."
                    "LOW_RECOGNIZER_CONFIDENCE" -> "low recognition confidence"
                    "PUNCTUATION_ONLY" -> "punctuation only"
                    "LANGUAGE_MISMATCH" -> "language mismatch"
                    "TRANSCRIPT_REVIEW" -> "Check the recognized words before sending"
                    "INPUT_BUSY" -> "Speech input is finishing its previous transaction. Try again shortly."
                    "CANCELLED" -> "Input interrupted. You can try again or type your question."
                    else -> rejected.reason.lowercase().replace('_', ' ')
                }
                _speechRejectionNotice.value = SpeechRejectionNotice(friendlyReason,
                    transcript = rejected.text.takeIf { it.isNotBlank() }, conversationId = rejected.input?.conversationId,
                    transcriptReview = needsReview)
            }
        }
        viewModelScope.launch {
            eventBus.observe(com.halo.engines.speech.RecognitionFailed::class.java).collect { failed ->
                if (failed.id == intentionallyCancelledVoiceCapture) return@collect
                if (speechInput.value.turn?.captureId?.let { it != failed.id } == true) return@collect
                _listeningRequested.value = false
                if (!pauseVoiceModeForInputRecovery(failed.id)) endVoiceModeForCapture(failed.id)
                if (_speechRejectionNotice.value?.transcript == null) {
                    _speechRejectionNotice.value = SpeechRejectionNotice(failed.reason, conversationId = speechInput.value.turn?.conversationId)
                }
            }
        }
        viewModelScope.launch {
            eventBus.observe(TtsFailed::class.java).collect { failed ->
                if (failed.interactionId == null) return@collect // Settings tests own their own result.
                val reason = failed.message.takeUnless { it == failed.reason } ?: when (failed.reason) {
                    "ROUTE_LOST" -> "The audio device disconnected."
                    else -> "Check your audio device and try again."
                }
                _speechRejectionNotice.value = SpeechRejectionNotice("$reason Your reply is still in the conversation.",
                    conversationId = continuity.value.conversationId, outputFailure = true)
            }
        }
        // The UI command state is deliberately separate from the runtime
        // snapshot. A second tap can arrive before the asynchronous snapshot
        // has rendered the first tap; without this local intent state both taps
        // become StartListening commands.
        viewModelScope.launch {
            snapshotManager.snapshot.collect { snapshot ->
                when (snapshot.speech) {
                    SpeechSessionState.Thinking,
                    SpeechSessionState.Speaking,
                    SpeechSessionState.Recovering -> _listeningRequested.value = false
                    else -> Unit
                }
            }
        }

        viewModelScope.launch {
            eventBus.observe(AssistantResponsePublished::class.java).collect { response ->
                val conversationId = response.conversationId ?: return@collect
                _publishedResponse.value = PresentedAssistantResponse(
                    conversationId = conversationId,
                    requestId = response.transactionId,
                    text = response.text,
                    source = ResponsePresentationSource.SESSION_COMPLETED,
                    continuationPending = response.continuationPending,
                    playbackControl = response.playbackControl,
                )
                if (response.playbackControl && !response.continuationPending &&
                    conversationId == conversations?.activeConversationId()) {
                    // A visual-only control has no TTS completion to rearm Voice Mode.
                    // A queued repeat already owns its own pause and resume cycle.
                    response.sourceCaptureId?.let(::resumeVoiceModeAfterReply)
                }
            }
        }

        viewModelScope.launch {
            cognitiveSession.state.collect { state ->
                if (state is CognitiveSessionState.PreparingContext ||
                    state is CognitiveSessionState.Reasoning ||
                    state is CognitiveSessionState.Streaming ||
                    state is CognitiveSessionState.ExecutingTool
                ) _sessionPresentationEnabled.value = true
            }
        }

        viewModelScope.launch {
            val store = conversations ?: return@launch
            store.turns.collect { turns ->
                val conversationId = store.activeConversationId().orEmpty()
                turns.lastOrNull { it.conversationId == conversationId && it.assistantText.isNotBlank() }
                    ?.let { turn ->
                        Log.i("HomeViewModel", "HALO_HOME_RESPONSE_OBSERVED conversationId=$conversationId " +
                            "turnId=${turn.id} interactionId=${turn.metadata["interactionId"]} " +
                            "requestId=${turn.metadata["requestId"]} source=COMMITTED_CONVERSATION " +
                            "textLength=${turn.assistantText.length}")
                    }
            }
        }

        viewModelScope.launch {
            networkRevision
                .drop(1)
                .collectLatest {
                    // Connectivity callbacks can arrive in bursts while Wi-Fi/cellular
                    // hand over. Coalesce them before doing provider network I/O.
                    delay(600L)
                    refreshProviderDiagnosticsNow()
                }
        }
    }

    val contextChips get() = ManualDependencyGraph.interactionContext.chips
    val contextNotice get() = ManualDependencyGraph.interactionContext.message
    private val selectedSavedArticle = MutableStateFlow<HomeSavedArticle?>(null)
    internal val savedArticle = selectedSavedArticle.asStateFlow()

    internal suspend fun attachSavedArticle(identity: SavedArticleIdentity, prompt: String) {
        val store = requireNotNull(conversations)
        conversationNavigationMutex.withLock {
            check(!_conversationChanging.value && !textSubmission.value.busy && !ManualDependencyGraph.isHaloPaused())
            store.awaitReady()
            val conversation = requireNotNull(store.activeConversationId())
            check(store.isConversationAvailable(conversation))
            val family = ManualDependencyGraph.kidsPreferences
            val revision = family.adultActionRevision()
            val article = ManualDependencyGraph.articleWorkspace.requireCurrent(identity)
            composerDraftStore?.load(conversation)
            family.requireAdultAction(revision)
            check(store.activeConversationId() == conversation && !_conversationChanging.value && !textSubmission.value.busy)
            ManualDependencyGraph.interactionContext.clearConversation(conversation)
            ManualDependencyGraph.visualAttachments.remove()
            selectedSavedArticle.value = HomeSavedArticle(identity, article.title, conversation, revision)
            if (composerDraftStore?.current(conversation)?.text.isNullOrBlank()) updateComposerDraft(conversation, prompt)
        }
    }

    internal fun removeSavedArticle() { selectedSavedArticle.value = null }
    val saveReview = MutableStateFlow<com.halo.app.context.ContextResultSaveReview?>(null)
    val composerFocus = MutableStateFlow(0)
    val inkSelectionAskPromptRequest = MutableStateFlow(0L)
    private var consumedInkSelectionAskPrompt = 0L
    fun requestInkSelectionAskPrompt() {
        inkSelectionAskPromptRequest.value += 1L
        composerFocus.value += 1
    }
    fun consumeInkSelectionAskPrompt(version: Long): Boolean {
        if (version <= consumedInkSelectionAskPrompt) return false
        consumedInkSelectionAskPrompt = version
        return true
    }
    val nextActions: StateFlow<List<com.halo.runtime.cognition.context.ContextualNextAction>> = combine(
        conversations?.turns ?: MutableStateFlow(emptyList<ConversationTurn>()), cognitiveSession.state
    ) { turns,state ->
        val conversation = conversations?.activeConversationId()
        val turn = turns.lastOrNull { it.conversationId == conversation && it.assistantText.isNotBlank() }
        if(turn == null || state is CognitiveSessionState.PreparingContext || state is CognitiveSessionState.Reasoning ||
            state is CognitiveSessionState.Streaming || state is CognitiveSessionState.ExecutingTool || state is CognitiveSessionState.Failed) emptyList()
        else com.halo.runtime.cognition.context.ContextualNextActionProjector.project(
            com.halo.runtime.cognition.context.ContextualResultState(
                com.halo.runtime.cognition.context.ContextReference.ConversationTurn(turn.conversationId,turn.id),
                completed=true,meaningful=turn.assistantText.length >= 120 && turn.assistantText.split(' ').size >= 20,
                selectedSource=turn.metadata["contextWorkspaceObjectId"]?.let {
                    com.halo.runtime.cognition.context.ContextReference.WorkspaceObject(it,turn.metadata["contextWorkspaceVersion"]) },
                sourceAvailable=turn.metadata["contextWorkspaceObjectId"] != null,
                expiresAtMs=turn.timestamp + 120_000),System.currentTimeMillis())
    }.stateIn(viewModelScope,SharingStarted.WhileSubscribed(0),emptyList())
    fun selectContext(id: String) {
        if (_conversationChanging.value) return
        val conversationAtTap = conversations?.activeConversationId()
        viewModelScope.launch {
            try { conversationNavigationMutex.withLock {
                check(conversationAtTap != null && conversationAtTap == conversations?.activeConversationId() && !_conversationChanging.value)
                ManualDependencyGraph.interactionContext.selectWorkspace(id)
                ManualDependencyGraph.visualAttachments.remove()
                removeSavedArticle()
            } }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { captureMessage.value = error.message ?: "Source unavailable" }
        }
    }
    fun removeContext(category: com.halo.runtime.cognition.context.ContextCategory) = viewModelScope.launch {
        if(category == com.halo.runtime.cognition.context.ContextCategory.VISUAL) ManualDependencyGraph.visualAttachments.remove()
        ManualDependencyGraph.interactionContext.remove(category)
    }
    fun useUpdatedContext(id: String) = selectContext(id)
    fun importDocumentForContext(uri: android.net.Uri) {
        if (!importingSource.compareAndSet(false, true)) return
        sourceImportFailed.value = false
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val file = ManualDependencyGraph.workspaceUseCases.importForCanvas(uri)
                _importedSource.value = HomeImportedSource(file.objectId.value, file.displayName, homeImportedSourceKind(file.mimeType))
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { sourceImportFailed.value = true }
            finally { importingSource.value = false }
        }
    }
    fun dismissImportedSource() {
        sourceBindingGeneration++
        sourceBindingJob?.cancel()
        _bindingSource.value = false
        _importedSource.value = null
    }
    fun attachImportedSource() {
        val source = _importedSource.value?.takeIf { it.canAttach } ?: return
        if (_conversationChanging.value || !_bindingSource.compareAndSet(false, true)) return
        val conversationAtTap = conversations?.activeConversationId()
        val generation = ++sourceBindingGeneration
        sourceBindingJob = viewModelScope.launch {
            try {
                conversationNavigationMutex.withLock {
                    check(conversationAtTap != null && conversationAtTap == conversations?.activeConversationId() && !_conversationChanging.value)
                    ManualDependencyGraph.interactionContext.selectWorkspace(source.objectId)
                    ManualDependencyGraph.visualAttachments.remove()
                    removeSavedArticle()
                    _importedSource.compareAndSet(source, null)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { _importedSource.compareAndSet(source, source.copy(attachmentFailed = true)) }
            finally { if (generation == sourceBindingGeneration) _bindingSource.value = false }
        }
    }
    fun openImportedSourceInStudy() {
        val source = _importedSource.value?.takeIf { it.kind == HomeImportedSourceKind.PDF } ?: return
        _importedSource.value = null
        viewModelScope.launch { _navigationEvents.emit("study?captureSource=${android.net.Uri.encode(source.objectId)}") }
    }
    fun performNextAction(action: com.halo.runtime.cognition.context.ContextualNextAction) = viewModelScope.launch {
        val target = action.target
        (action.sourceReference as? com.halo.runtime.cognition.context.ContextReference.ConversationTurn)?.let { ref ->
            if (conversations?.turnsForConversation(ref.conversationId).orEmpty().none { it.id == ref.turnId }) {
                captureMessage.value = "That reply is no longer available. Choose a current reply."; return@launch
            }
        }
        if(action.expiresAtMs?.let { System.currentTimeMillis() >= it } == true) { captureMessage.value = "This action expired. Select the source again."; return@launch }
        if(target is com.halo.runtime.cognition.context.ContextualNextActionTarget.ReviewSaveResult) {
            if(conversations?.activeConversationId() != target.conversationId) return@launch
            saveReview.value = ManualDependencyGraph.contextResultSave.review(target.conversationId,target.turnId)
            if(saveReview.value == null) captureMessage.value = "Result unavailable"
        } else {
            val source = action.sourceReference as? com.halo.runtime.cognition.context.ContextReference.WorkspaceObject
            if(source != null && source.version != null && ManualDependencyGraph.workspaceContext.versionFor(source.objectId) != source.version) {
                captureMessage.value = "Original version changed. Select the updated source again."; return@launch
            }
            ManualDependencyGraph.interactionContext.navigate(target)
        }
    }
    fun confirmSaveResult() { val review = saveReview.value ?: return
        viewModelScope.launch { try {
            val id = ManualDependencyGraph.contextResultSave.confirm(review)
            saveReview.value = null
            ManualDependencyGraph.interactionContext.navigate(com.halo.runtime.cognition.context.ContextualNextActionTarget.OpenSource(id))
        } catch(error: Exception) { captureMessage.value = error.message ?: "Could not save this result" } }
    }
    fun submitComposerText(renderedConversation: String, renderedRevision: Long?, literal: String) {
        if (_conversationChanging.value) return
        val owner = composerDraftStore ?: run { submitText(literal); return }
        val active = conversations?.activeConversationId()
        val exact = renderedRevision?.let { owner.resolveSubmission(renderedConversation, it, literal, active, temporaryDraftTarget) }
        if (exact == null) { captureMessage.value = "Conversation unavailable"; return }
        submitTextInternal(literal, exact, active)
    }
    fun submitText(text: String) = submitTextInternal(text)
    private fun submitTextInternal(text: String, exactDraft: ComposerDraftIdentity? = null, exactConversation: String? = null) {
        if (ManualDependencyGraph.isHaloPaused()) { captureMessage.value = "Halo is paused"; return }
        if (_conversationChanging.value) return
        val normalized = text.trim()
        val interactionId = UUID.randomUUID().toString()
        val conversationAtTap = conversations?.activeConversationId()
        if (exactConversation != null && exactConversation != conversationAtTap) return
        val answerRequest = homeRequestKind(normalized) == HomeRequestKind.ANSWER
        val attachedArticle = selectedSavedArticle.value?.takeIf { answerRequest && it.conversationId == conversationAtTap }
        val identity = exactDraft ?: composerDraftStore?.current(conversationAtTap.orEmpty())?.takeIf { it.text.trim() == normalized }
            ?.let { ComposerDraftIdentity(conversationAtTap.orEmpty(), it.revision, it.text) }
        identity?.let {
            submittedDrafts[interactionId] = SubmittedDraft(it.conversationId, it.revision, it.literal, conversationAtTap.orEmpty())
            while (submittedDrafts.size > 32) submittedDrafts.remove(submittedDrafts.keys.first())
        }
        if (!textSubmissions.begin(interactionId, conversationAtTap, normalized)) { submittedDrafts.remove(interactionId); return }

        // Text enters the same interpretation/reasoning pipeline as recognized
        // speech, but it remains a TEXT/USER observation. Response delivery is
        // carried by the transaction, so keyboard turns never need a global TTS mute.
        _publishedResponse.value = null
        viewModelScope.launch {
            runCatching {
                val timestamp = System.currentTimeMillis()
                conversations?.awaitReady()
                val conversationAtSend = conversationAtTap ?: conversations?.activeConversationId()
                    ?: error("Conversation is not ready. Try again.")
                check(conversations?.isConversationAvailable(conversationAtSend) == true) { "Conversation unavailable" }
                textSubmissions.resolveConversation(interactionId, conversationAtSend)
                viewModelScope.launch {
                    // Admission only, not an inference deadline. An owned runtime turn is never killed here.
                    delay(15_000)
                    val current = textSubmission.value
                    if (current.interactionId == interactionId && current.busy && !cognitiveSession.ownsInteraction(interactionId)) {
                        if (current.accepted) {
                            val committed = conversations?.turnsForConversation(conversationAtSend).orEmpty().any { it.metadata["interactionId"] == interactionId }
                            textSubmissions.ownerEnded(interactionId, committed)
                        } else {
                            textSubmissions.admissionExpired(interactionId)
                            cognitiveSession.cancelInteraction(interactionId)
                        }
                    }
                }
                if (attachedArticle != null) {
                    check(selectedSavedArticle.value == attachedArticle && conversationAtSend == attachedArticle.conversationId)
                    ManualDependencyGraph.kidsPreferences.requireAdultAction(attachedArticle.familyRevision)
                    try {
                        ManualDependencyGraph.articleWorkspace.requireCurrent(attachedArticle.identity)
                    } catch (_: com.halo.app.everyday.collectors.CollectorConflict) {
                        textSubmissions.fail(interactionId, "The saved article changed. Reopen it in Sources or remove it from this chat.")
                        return@runCatching
                    }
                    check(selectedSavedArticle.value == attachedArticle && conversations?.activeConversationId() == conversationAtSend)
                    ManualDependencyGraph.kidsPreferences.requireAdultAction(attachedArticle.familyRevision)
                    val article = attachedArticle.identity
                    val arguments = org.json.JSONObject().put("id", article.sourceId).put("version", article.sourceVersion)
                        .put("contentRevision", article.contentRevision).put("articleId", article.articleId).toString()
                    val request = AiRequest(
                        text = normalized,
                        toolUseMode = ToolUseMode.REQUIRED,
                        priority = com.halo.sdk.provider.InferencePriority.INTERACTIVE,
                    )
                    cognitiveSession.submit(request, responseDelivery = ResponseDelivery.VISUAL_ONLY,
                        metadata = mapOf("inputModality" to "TEXT", "input" to "keyboard", "mode" to selectedMode.value.name,
                            "interactionId" to interactionId, "conversationId" to conversationAtSend,
                            "executionRoute" to "AGENTIC", "requiresTools" to "true", "preferredRole" to "AGENTIC",
                            "agenticHint" to "SAVED_ARTICLE", "savedArticleArguments" to arguments))
                    return@runCatching
                }
                val imageArg = answerRequest && ManualDependencyGraph.interactionContext.owner.current(conversationAtSend.orEmpty())
                    .any { it.category == com.halo.runtime.cognition.context.ContextCategory.VISUAL }

                if (!imageArg) {
                    eventBus.publish(
                        ObservationCreated(
                            observation = Observation(
                                id = ObservationId(UUID.randomUUID().toString()),
                                timestamp = timestamp,
                                modality = Modality.TEXT,
                                source = Source.USER,
                                confidence = 1.0f,
                                payload = SpeechRecognizedPayload(
                                    transcript = normalized,
                                    language = ManualDependencyGraph.appLanguagePreferences.language.value.tag
                                ),
                                interactionId = interactionId,
                                metadata = mapOf("inputModality" to "TEXT", "input" to "keyboard", "mode" to selectedMode.value.name,
                                    "interactionId" to interactionId, "hasAssistantImage" to imageArg.toString(),
                                    "explicitImageReference" to imageArg.toString()) +
                                    listOfNotNull(conversationAtSend?.let { "conversationId" to it }).toMap()
                            )
                        )
                    )
                    // Interpretation owns conversation/action routing. Submitting here too
                    // races that owner and turns ordinary chat into an optional-tool request.
                    return@runCatching
                }

                // An explicitly attached image has one direct, tool-free owner.
                val request = AiRequest(
                    text = normalized,
                    image = null,
                    toolUseMode = ToolUseMode.NONE
                )
                cognitiveSession.submit(request = request, responseDelivery = ResponseDelivery.VISUAL_ONLY,
                    metadata = mapOf("inputModality" to "TEXT", "input" to "keyboard", "mode" to selectedMode.value.name, "interactionId" to interactionId,
                        "hasAssistantImage" to imageArg.toString(), "explicitImageReference" to imageArg.toString()) + listOfNotNull(conversationAtSend?.let { "conversationId" to it }).toMap())
            }.onFailure {
                if (it is kotlinx.coroutines.CancellationException) {
                    textSubmissions.cancel(interactionId)
                    cognitiveSession.cancelInteraction(interactionId)
                    throw it
                }
                textSubmissions.fail(interactionId, it.message ?: "Could not submit this message. Please try again.")
                captureMessage.value = if (it is com.halo.sdk.runtime.multimodal.MediaAcquisitionException) it.message
                    else if (answerRequest && ManualDependencyGraph.visualAttachments.state.value != null)
                        "Vision unavailable for this image. Configure a Vision model or remove the attachment."
                    else "Could not submit this message. Please try again."
                Log.e("HomeViewModel", "Text submission failed", it)
            }
        }
    }

    suspend fun preparePhoneCapture(): LocalCaptureStore.PendingCapture? {
        val review = ManualDependencyGraph.contextualCapture
        if(review.state.value != null) {
            review.reopen()
            captureMessage.value = "Finish or discard the current capture before taking another photo. Saved images stay in Notebook."
            return null
        }
        return captures?.preparePhoneCapture()
    }

    fun refreshProviderDiagnostics() {
        viewModelScope.launch {
            refreshProviderDiagnosticsNow()
        }
    }

    private suspend fun refreshProviderDiagnosticsNow() {
        val router = aiProviderRouter ?: return
        runCatching { router.diagnostics() }
            .onFailure { error ->
                Log.w("HomeViewModel", "Provider diagnostics refresh failed", error)
            }
    }

    val captureQuestionDraft = MutableStateFlow<String?>(null)
    val captureMessage = MutableStateFlow<String?>(null)

    fun handlePhoneCaptureResult(path: String, received: Boolean) {
        viewModelScope.launch {
            val store = captures ?: return@launch
            val file = java.io.File(path)
            if (!received) {
                store.discardPendingCapture(file)
                return@launch
            }
            receiveCaptureNow(store, file)
        }
    }

    fun discardPhoneCapture(path: String) {
        viewModelScope.launch { captures?.discardPendingCapture(java.io.File(path)) }
    }

    private suspend fun receiveCaptureNow(store: LocalCaptureStore, file: java.io.File) {
        try {
            com.halo.app.di.ManualDependencyGraph.contextualCapture.receivePhone(file, true)
            captureMessage.value = "Image ready for review. No analysis or permanent save has occurred."
        } catch (error: Exception) {
            captureMessage.value = error.message ?: "Capture failed"
        }
    }

    fun removeVisualAttachment() { viewModelScope.launch { com.halo.app.di.ManualDependencyGraph.visualAttachments.removeSelection() } }

    fun saveVisualAttachment() { com.halo.app.di.ManualDependencyGraph.contextualCapture.action(com.halo.app.capture.CaptureAction.SAVE) }

    fun attachSharedImage(uri: android.net.Uri) = reviewSelectedImage(uri, com.halo.app.capture.CaptureSource.SHARED_IMAGE)
    fun attachImportedImage(uri: android.net.Uri) = reviewSelectedImage(uri, com.halo.app.capture.CaptureSource.IMPORTED_IMAGE)
    private fun reviewSelectedImage(uri: android.net.Uri, source: com.halo.app.capture.CaptureSource) = viewModelScope.launch {
        try { ManualDependencyGraph.contextualCapture.receiveUri(uri, source) }
        catch (_: Exception) { captureMessage.value = "Image could not be reviewed. Finish the current capture first." }
    }

    private var createNoteJob: kotlinx.coroutines.Job? = null
    fun createNote() {
        if (createNoteJob?.isActive == true) return
        createNoteJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO, start = CoroutineStart.LAZY) {
        val graph = com.halo.app.di.ManualDependencyGraph
        val id = UUID.randomUUID().toString()
        val run = graph.agentRunCoordinator.start(com.halo.runtime.cognition.agent.AgentRequest(
            com.halo.cognition.language.InteractionId(id), "Create an empty note", kind = com.halo.runtime.cognition.agent.AgentRunKind.NATIVE))
        graph.agentRunCoordinator.transition(run, com.halo.runtime.cognition.agent.AgentRunState.EXECUTING)
        try {
            val result = graph.skillExecutionService.execute(run, com.halo.cognition.language.InteractionId(id), id,
                listOf(ToolCall(id, "halo_create_empty_note", emptyMap())), true, setOf("halo_create_empty_note"))
            if (result is com.halo.runtime.cognition.turn.ToolTurnResult.Completed) {
                val recorded = graph.agentRunStore.get(run)
                if (recorded != null && createdHomeNoteId(recorded, id) != null) graph.agentRunCoordinator.complete(run)
                else graph.agentRunCoordinator.fail(run, "Note creation rejected")
            } else if (result is com.halo.runtime.cognition.turn.ToolTurnResult.RunStopped) {
                captureMessage.value = "Note creation needs permission or setup"
                return@launch
            } else captureMessage.value = "Review note creation in the approval panel"
            val noteId = awaitCreatedHomeNote(graph.agentRunStore.observeRuns(), run, id)
            if (noteId != null && graph.notebookRepository.getNote(noteId) != null) {
                captureMessage.value = null
                _navigationEvents.emit("notebook/note/$noteId")
            } else captureMessage.value = "Note creation needs permission or setup"
        } catch (cancelled: kotlinx.coroutines.CancellationException) { graph.agentRunCoordinator.cancel(run, "Cancelled"); throw cancelled }
          catch (_: Exception) { graph.agentRunCoordinator.fail(run, "Note creation failed"); captureMessage.value = "Could not create note" }
        }.also { it.start() }
    }
    fun saveResponse(response: PresentedAssistantResponse) { viewModelScope.launch {
        val turnId = response.turnId ?: return@launch
        saveReview.value = ManualDependencyGraph.contextResultSave.review(response.conversationId, turnId)
    } }

    internal fun selectAnswerCard(response: PresentedAssistantResponse, card: com.halo.app.ui.cards.ChatCardInteraction,
        row: Int, checked: Boolean?) { viewModelScope.launch {
        val store = conversations ?: return@launch
        try {
            val family = ManualDependencyGraph.kidsPreferences.adultActionRevision()
            store.answerCards(response.conversationId, requireNotNull(response.turnId), card.index, card.version, row, checked) {
                ManualDependencyGraph.kidsPreferences.requireAdultAction(family)
                check(!ManualDependencyGraph.isHaloPaused() && !_conversationChanging.value && store.activeConversationId() == response.conversationId)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { captureMessage.value = "Card progress was not confirmed. Check the current answer." }
    } }

    internal fun regenerateAnswer(response: PresentedAssistantResponse) { viewModelScope.launch {
        val store = conversations ?: return@launch
        val graph = ManualDependencyGraph
        try {
            val chat = response.conversationId
            val family = graph.kidsPreferences.adultActionRevision()
            val turn = store.turnsForConversation(chat).lastOrNull() ?: error("Unavailable")
            check(response.source == ResponsePresentationSource.COMMITTED_CONVERSATION && response.turnId == turn.id &&
                response.text == turn.assistantText && response.requestId == turn.metadata["requestId"] && !response.continuationPending)
            val run = requireNotNull(agentRuns?.get(com.halo.runtime.cognition.agent.AgentRunId(requireNotNull(turn.metadata["runId"]))))
            check(canRegenerateAnswer(turn, run))
            val global = graph.storage.readRuntimeAiContextPolicy()
            val policy = graph.conversationContextPolicies.get(chat)?.applyTo(global) ?: global
            graph.kidsPreferences.requireAdultAction(family)
            check(policy.includeConversation && !graph.isHaloPaused() && !_conversationChanging.value && !textSubmission.value.busy &&
                store.activeConversationId() == chat && store.turns.value.lastOrNull() == turn && uiState.value.runtimeWaitingCount == 0 &&
                uiState.value.regenerableTurnId == turn.id && graph.interactionContext.owner.current(chat).isEmpty() && selectedSavedArticle.value == null)
            val id = UUID.randomUUID().toString()
            val prompt = "Give another answer to my last question. Answer only, without taking any action."
            if (!textSubmissions.begin(id, chat, prompt)) return@launch
            cognitiveSession.submit(AiRequest(text = prompt, toolUseMode = ToolUseMode.NONE), policy = policy.copy(includeAvailableTools = false,
                includeWorkspace = false, includeImages = false, includeAudio = false, includeVideo = false, includeLocation = false,
                includeRecentEvents = false, includeDeviceState = false, includeMemories = false, referenceChatHistory = false),
                responseDelivery = ResponseDelivery.VISUAL_ONLY, metadata = mapOf("inputModality" to "TEXT", "mode" to "ASK",
                    "interactionId" to id, "conversationId" to chat, "answerVariantOf" to turn.id))
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { captureMessage.value = "This reply is not available for answer-only regeneration." }
    } }

    internal suspend fun reviewedSheet(response: PresentedAssistantResponse): HomeSheetEvidence? {
        val store = conversations ?: return null
        if (_conversationChanging.value || response.source != ResponsePresentationSource.COMMITTED_CONVERSATION ||
            response.playbackControl || store.activeConversationId() != response.conversationId) return null
        val turn = store.turnsForConversation(response.conversationId).singleOrNull { it.id == response.turnId } ?: return null
        if (response.text != turn.assistantText || response.requestId != turn.metadata["requestId"] ||
            response.interactionId != turn.metadata["interactionId"] || response.providerId != turn.metadata["providerId"]) return null
        val run = turn.metadata["runId"]?.takeIf(String::isNotBlank)?.let { agentRuns?.get(com.halo.runtime.cognition.agent.AgentRunId(it)) } ?: return null
        val evidence = sheetEvidence(turn, run) ?: return null
        val graph = ManualDependencyGraph
        val family = graph.kidsPreferences.adultActionRevision()
        val global = graph.storage.readRuntimeAiContextPolicy()
        val policy = graph.conversationContextPolicies.get(response.conversationId)?.applyTo(global) ?: global
        val descriptor = graph.toolRegistry.descriptor(SHEET_CHART) ?: return null
        val gate = com.halo.runtime.cognition.tools.ToolExposureContext(graph.toolExposurePlanner.enabledSkillIds(), policy,
            graph.cognitiveModeRepository.mode.value, isLocalTarget = true)
        if (graph.toolExposureGate.evaluate(descriptor, gate) != com.halo.runtime.cognition.tools.ToolExposureDecision.Allow ||
            !policy.includeConversation || !policy.includeWorkspace || !policy.includeAvailableTools || graph.isHaloPaused() ||
            !graph.workspaceMediaAiPolicy.permitsObject(evidence.selection.noteId, true) ||
            evidence.reportId?.let { !graph.workspaceMediaAiPolicy.permitsObject(it, true) } == true) return null
        graph.kidsPreferences.requireAdultAction(family)
        return evidence.takeIf { !_conversationChanging.value && store.activeConversationId() == response.conversationId }
    }

    internal suspend fun sheetAction(response: PresentedAssistantResponse, expected: HomeSheetEvidence,
        kind: com.halo.app.data.workspace.SheetChartKind, save: Boolean, labels: com.halo.app.data.workspace.SheetReportLabels): String {
        if (!answerCardHandoff.tryLock()) return "Another review is in progress."
        try {
            val graph = ManualDependencyGraph
            val family = graph.kidsPreferences.adultActionRevision()
            suspend fun verify() {
                check(reviewedSheet(response) == expected && !graph.isHaloPaused())
                graph.kidsPreferences.requireAdultAction(family)
                check(graph.workspaceMediaAiPolicy.permitsObject(expected.selection.noteId, true))
            }
            verify()
            val tool = if (save) SHEET_SAVE else SHEET_STATUS
            check(!save || expected.state == "PREVIEW" && !expected.chart?.points.isNullOrEmpty())
            check(expected.state == "PREVIEW" || expected.kind == null || kind == expected.kind)
            val global = graph.storage.readRuntimeAiContextPolicy()
            val policy = graph.conversationContextPolicies.get(response.conversationId)?.applyTo(global) ?: global
            val gate = com.halo.runtime.cognition.tools.ToolExposureContext(graph.toolExposurePlanner.enabledSkillIds(), policy,
                graph.cognitiveModeRepository.mode.value, isLocalTarget = true)
            check(policy.includeConversation && graph.toolExposureGate.evaluate(requireNotNull(graph.toolRegistry.descriptor(tool)), gate) ==
                com.halo.runtime.cognition.tools.ToolExposureDecision.Allow)
            val turn = requireNotNull(response.turnId)
            val args = expected.selection.arguments() + labels.fields() + mapOf("reviewTurnId" to turn, "chartKind" to kind.name)
            val marker = com.halo.app.di.sheetPlanPrefix(turn, args)
            if (save && graph.agentRunStore.observeRuns().first().any { prior ->
                    com.halo.runtime.cognition.continuity.RunContinuityResolver.conversationId(prior) == response.conversationId &&
                        prior.steps.filterIsInstance<com.halo.runtime.cognition.agent.AgentStep.PlanCreated>().any {
                            it.planId.startsWith(marker) && it.steps == listOf(SHEET_SAVE)
                        }
                }) return "This reply already requested a save for this style. Check report status instead."
            val message = if (save) "Save reviewed chart to Notebook" else "Check Notebook chart report"
            val id = UUID.randomUUID().toString()
            val run = graph.agentRunCoordinator.start(com.halo.runtime.cognition.agent.AgentRequest(InteractionId(id), message,
                kind = com.halo.runtime.cognition.agent.AgentRunKind.NATIVE, conversationId = response.conversationId))
            try {
                val plan = "$marker$family"
                check(graph.agentRunCoordinator.recordStep(com.halo.runtime.cognition.agent.AgentStep.PlanCreated(
                    com.halo.runtime.cognition.agent.AgentStepId("${run.value}:plan"), run, java.time.Instant.now(), plan, message, listOf(tool))))
                graph.agentRunCoordinator.transition(run, com.halo.runtime.cognition.agent.AgentRunState.EXECUTING)
                verify()
                val result = graph.skillExecutionService.execute(run, InteractionId(id), run.value,
                    listOf(ToolCall(id, tool, args)), policy.includeWorkspace, setOf(tool))
                if (result is com.halo.runtime.cognition.turn.ToolTurnResult.RunStopped) return result.message
                if (result !is com.halo.runtime.cognition.turn.ToolTurnResult.Completed)
                    return "Pending. Review the action in Activity, then check report status."
                val steps = graph.agentRunStore.get(run)?.steps.orEmpty()
                val outcome = steps.filterIsInstance<com.halo.runtime.cognition.agent.AgentStep.ToolOutcomeRecorded>()
                    .singleOrNull { it.toolCallId == id && it.toolId == tool }
                val prepared = steps.filterIsInstance<com.halo.runtime.cognition.agent.AgentStep.ToolInvocationPrepared>()
                    .singleOrNull { it.toolCallId == id && it.toolId == tool }
                val canonical = com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer.canonicalize(args)
                val receipt = if (prepared == null || outcome == null || outcome.invocationId != prepared.invocationId ||
                    prepared.argumentsJson != canonical || prepared.argumentsDigest != com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer.digest(canonical)) null
                else decodeSheetReceipt(outcome, canonical)
                if (receipt == null) {
                    graph.agentRunCoordinator.fail(run, "No confirmed chart report receipt")
                    return steps.filterIsInstance<com.halo.runtime.cognition.agent.AgentStep.ToolRejected>()
                        .lastOrNull { it.toolCallId == id }?.reason ?: "Outcome unverified. Check report status; do not repeat the save."
                }
                graph.agentRunCoordinator.complete(run)
                val report = receipt.reportId ?: return if (receipt.state == "NO_RECEIPT")
                    "No saved receipt found for this selection and style." else "The report is no longer available."
                verify()
                check(expected.reportId == null || report == expected.reportId)
                check(graph.workspaceMediaAiPolicy.permitsObject(report, true))
                check(graph.notebookDocumentRepository.load(report)?.revision == receipt.reportRevision)
                graph.kidsPreferences.requireAdultAction(family)
                check(conversations?.activeConversationId() == response.conversationId && !_conversationChanging.value)
                _navigationEvents.emit("notebook/note/${android.net.Uri.encode(report)}")
                return "Notebook report: $report · revision ${receipt.reportRevision}"
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    if (graph.agentRunStore.get(run)?.state?.isTerminal == false) graph.agentRunCoordinator.cancel(run, "Chart review closed")
                }; throw cancelled
            } catch (error: Exception) {
                if (graph.agentRunStore.get(run)?.state?.isTerminal == false) graph.agentRunCoordinator.fail(run, "Chart review unavailable")
                throw error
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) { return "Chart or report unavailable under the current settings. Check report status in Notebook before another save." }
        finally { answerCardHandoff.unlock() }
    }

    private val answerCardHandoff = Mutex()

    internal fun keepAnswerCard(response: PresentedAssistantResponse, card: com.halo.app.ui.cards.HaloCardData,
        destination: AnswerCardDestination) {
        val turnId = response.turnId ?: return
        viewModelScope.launch {
            if (!answerCardHandoff.tryLock()) return@launch
            val graph = ManualDependencyGraph
            try {
                val revision = graph.kidsPreferences.adultActionRevision()
                val verify = {
                    graph.kidsPreferences.requireAdultAction(revision)
                    check(!_conversationChanging.value && conversations?.activeConversationId() == response.conversationId)
                }
                verify()
                val review = requireNotNull(graph.contextResultSave.review(response.conversationId, turnId))
                check(review.text == response.text)
                check(graph.workspaceRepository.get(com.halo.app.data.notebook.WorkspaceObjectId(response.conversationId))?.lifecycle ==
                    com.halo.app.data.notebook.WorkspaceObjectLifecycle.ACTIVE)
                verify()
                when (destination) {
                    AnswerCardDestination.STUDY -> {
                        val id = graph.contextResultSave.confirm(review)
                        keepCardForStudy(id, response, card, verify)
                    }
                    AnswerCardDestination.PLANNER -> {
                        val record = com.halo.app.everyday.EverydayWriteAuthority.run(verify) {
                            val detail = card.speak.ifBlank { review.text }.take(16_000)
                            val link = com.halo.app.everyday.organizer.OrganizerLink(response.conversationId, "REFERENCES")
                            graph.organizerRepository.records().firstOrNull {
                                it.kind == com.halo.app.everyday.organizer.OrganizerKind.TASK &&
                                    it.title == card.title && it.details == detail && link in it.links
                            } ?: graph.organizerUseCases.create(com.halo.app.everyday.organizer.OrganizerKind.TASK,
                                card.title, detail, links = listOf(link),
                                sourceLabel = listOfNotNull(card.source.label, card.source.locator).joinToString(" · "))
                        }
                        _navigationEvents.emit("screen/organizer?recordId=${android.net.Uri.encode(record.id)}")
                    }
                    AnswerCardDestination.KIDS -> {
                        val content = kidsAnswerSentence(card) ?: return@launch
                        graph.kidsPreferences.cards.approveAnswer(card.id, card.title, content,
                            listOfNotNull(card.source.label, card.source.locator).joinToString(" · "), verify)
                        captureMessage.value = "Added to My cards"
                    }
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { captureMessage.value = "Could not keep this card. Try again." }
            finally { answerCardHandoff.unlock() }
        }
    }

    private suspend fun keepCardForStudy(id: String, response: PresentedAssistantResponse,
        card: com.halo.app.ui.cards.HaloCardData, verify: () -> Unit) {
        val graph = ManualDependencyGraph
        val note = requireNotNull(graph.notebookRepository.getNote(id))
        check(note.body == response.text && note.lifecycle == com.halo.app.data.notebook.WorkspaceLifecycle.ACTIVE)
        val study = graph.studyUseCases
        val expectedVersion = note.revision.toString()
        val candidate = study.observeSessionsForSource(id).first().firstOrNull {
            it.lifecycle == com.halo.sdk.runtime.study.StudySessionLifecycle.ACTIVE && it.goal == card.title &&
                it.learnerLevel == com.halo.sdk.runtime.study.StudyLearnerLevel.ADULT &&
                it.sources.any { source -> source.objectId == id && source.revision == expectedVersion }
        }
        verify()
        val session = candidate ?: when (val started = study.startMaterial(listOf(id),
            com.halo.sdk.runtime.study.StudyLanguagePreferences(), card.title,
            conversationId = response.conversationId, interactionId = response.interactionId,
            expectedVersions = mapOf(id to expectedVersion), validateSources = {
                verify()
                graph.notebookRepository.getNote(id) == note
            })) {
            is com.halo.app.study.StudyStartResult.Started -> started.session
            is com.halo.app.study.StudyStartResult.Unavailable -> error(started.reason.explanation)
        }
        val question = (card.body as? com.halo.app.ui.cards.HaloCardBody.Flip)?.front?.take(600) ?: card.title
        val answer = com.halo.app.ui.cards.cardPracticeAnswer(card).ifBlank { response.text }.trim().take(2000)
        val existing = study.observePracticeItems(session.id).first().any {
            it.sourceObjectId == id && it.sourceVersion == expectedVersion && it.question == question && it.answer == answer
        }
        verify()
        check(graph.notebookRepository.getNote(id) == note)
        if (!existing) requireNotNull(study.addPracticeDraft(session.id, question, answer, id, expectedVersion))
        _navigationEvents.emit("notebook/study/${android.net.Uri.encode(session.id)}")
    }

    private fun cancelVisibleSubmission(stopActiveText: Boolean = false) {
        val conversation = conversations?.activeConversationId()
        textSubmission.value.takeIf { it.busy && (stopActiveText || it.conversationId == conversation) }?.interactionId?.let {
            textSubmissions.cancel(it); cognitiveSession.cancelInteraction(it)
        }
        continuity.value.takeIf { it.conversationId == conversation }?.interactionId?.let(cognitiveSession::cancelInteraction)
    }
    fun newConversation() {
        if (!_conversationChanging.compareAndSet(false, true)) return
        composerNavigationGeneration++; temporaryDraftTarget = null
        voiceStartGeneration++
        viewModelScope.launch {
            try {
                conversationNavigationMutex.withLock {
                    val previous = conversations?.activeConversationId()
                    stopInputForConversationChange()
                    answerReplay?.invalidate(previous)
                    _sessionPresentationEnabled.value = false
                    cancelVisibleSubmission(stopActiveText = true)
                    previous?.let { ManualDependencyGraph.interactionContext.clearConversation(it) }
                    removeSavedArticle()
                    ManualDependencyGraph.visualAttachments.remove()
                    conversations?.newConversation()
                    _publishedResponse.value = null
                    saveReview.value = null
                    textSubmissions.reset()
                    ManualDependencyGraph.interactionContext.refresh()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { captureMessage.value = "Conversation unavailable" }
            finally { _conversationChanging.value = false }
        }
    }

    /** Reuse the canonical conversation transaction and the same cancellation boundary as New chat. */
    fun openConversation(id: String) = openConversation(id) {}

    fun openConversation(id: String, onOpened: () -> Unit) {
        val store = conversations ?: return
        if (!_conversationChanging.compareAndSet(false, true)) return
        composerNavigationGeneration++; temporaryDraftTarget = null
        voiceStartGeneration++
        viewModelScope.launch {
            try {
                conversationNavigationMutex.withLock {
                    store.awaitReady()
                    check(store.isConversationAvailable(id)) { "Conversation unavailable" }
                    if (id == store.activeConversationId()) return@withLock
                    val previous = store.activeConversationId()
                    stopInputForConversationChange()
                    answerReplay?.invalidate(previous)
                    _sessionPresentationEnabled.value = false
                    cancelVisibleSubmission(stopActiveText = true)
                    previous?.let { ManualDependencyGraph.interactionContext.clearConversation(it) }
                    removeSavedArticle()
                    ManualDependencyGraph.visualAttachments.remove()
                    check(store.activateExistingConversation(id)) { "Conversation unavailable" }
                    _publishedResponse.value = null
                    saveReview.value = null
                    textSubmissions.reset()
                    ManualDependencyGraph.interactionContext.refresh()
                }
                onOpened()
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (_: Exception) { captureMessage.value = "Conversation unavailable" }
            finally { _conversationChanging.value = false }
        }
    }

    /** Await queued capture commands and cancel the old capture before rebinding the thread. */
    private suspend fun stopInputForConversationChange() {
        stopVoiceModeStateOnly()
        _listeningRequested.value = false
        stopSpeechOutput()
        com.halo.app.ui.components.VoiceFieldCancellation.stop()
        voiceInputCommands.withLock {
            speechInput.value.turn?.let { turn ->
                cognitiveSession.cancelInteraction(turn.captureId)
                ManualDependencyGraph.audioPerceptionEngine.cancelExternalInput(turn.captureId)
            }
            commandBus.dispatch(StopListening)
        }
    }

    fun clearConversation(expectedConversationId: String) {
        val store = conversations ?: return
        if (expectedConversationId.isBlank() || !_conversationChanging.compareAndSet(false, true)) return
        composerNavigationGeneration++
        temporaryDraftTarget = null
        voiceStartGeneration++
        viewModelScope.launch {
            try {
                conversationNavigationMutex.withLock {
                    store.awaitReady()
                    check(store.activeConversationId() == expectedConversationId) { "Conversation unavailable" }
                    stopInputForConversationChange()
                    cancelVisibleSubmission()
                    store.clear(expectedConversationId)
                    updateComposerDraft(expectedConversationId, "")
                    answerReplay?.invalidate(expectedConversationId)
                    _sessionPresentationEnabled.value = false
                    _publishedResponse.value = null
                    saveReview.value = null
                    textSubmissions.reset()
                    ManualDependencyGraph.interactionContext.clearConversation(expectedConversationId)
                    removeSavedArticle()
                    ManualDependencyGraph.visualAttachments.remove()
                    ManualDependencyGraph.interactionContext.refresh()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                captureMessage.value = "Conversation unavailable"
            } finally {
                _conversationChanging.value = false
            }
        }
    }

    fun cancelSession() { stopVoiceMode(); com.halo.app.ui.fx.HaloMotionEvents.stop(continuity.value.interactionId ?: textSubmission.value.interactionId); com.halo.app.ui.components.VoiceFieldCancellation.stop(); stopSpeechOutput(); cancelVisibleSubmission(stopActiveText = true) }

    fun cancelVoiceInput() {
        stopVoiceMode()
        val turn = speechInput.value.turn ?: run { stopListening(); return }
        _listeningRequested.value = false
        cognitiveSession.cancelInteraction(turn.captureId)
        _speechRejectionNotice.value = SpeechRejectionNotice("Input interrupted. You can try again or type your question.", conversationId = turn.conversationId)
        viewModelScope.launch {
            voiceInputCommands.withLock { ManualDependencyGraph.audioPerceptionEngine.cancelExternalInput(turn.captureId) }
        }
    }

    fun stopSpeakingAndListen() {
        val conversationAtTap = conversations?.activeConversationId()
        val ticket = voiceInputCommands.supersede()
        synchronized(voiceModeLock) {
            if (_voiceModeActive.value) {
                _voiceModeListeningPaused.value = false
                val currentCapture = voiceModeCaptureId
                voiceModeBargeInInteractionId = voiceResponseCaptures.entries.lastOrNull {
                    it.value == currentCapture
                }?.key
            }
        }
        cognitiveSession.cancel()
        _publishedResponse.value = null
        _listeningRequested.value = true
        viewModelScope.launch {
            voiceInputCommands.runIfCurrent(ticket, allowed = {
                !_conversationChanging.value && speechAvailability.value && microphonePermission.value &&
                    conversations?.activeConversationId() == conversationAtTap
            }, onDenied = ::rejectQueuedVoiceStart) {
                runCatching {
                    stopSpeechOutput()
                    commandBus.dispatch(StartListeningWithActivation(SpeechActivationKind.EXPLICIT_USER, conversationAtTap))
                }.onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (!voiceInputCommands.isCurrent(ticket)) return@onFailure
                    _listeningRequested.value = false
                    Log.e("HomeViewModel", "Failed to stop speaking and listen", it)
                }
            }
        }
    }

    fun toggleListening() {
        if (ManualDependencyGraph.isHaloPaused()) { captureMessage.value = "Halo is paused"; return }
        val conversationAtTap = conversations?.activeConversationId()
        val shouldStart = !_listeningRequested.value
        if (shouldStart) synchronized(voiceModeLock) {
            if (_voiceModeActive.value) _voiceModeListeningPaused.value = false
        }
        if (!shouldStart) stopVoiceModeStateOnly()
        val ticket = voiceInputCommands.supersede()
        if (shouldStart) _publishedResponse.value = null
        _listeningRequested.value = shouldStart
        viewModelScope.launch {
            voiceInputCommands.runIfCurrent(ticket, allowed = {
                !shouldStart || (!ManualDependencyGraph.isHaloPaused() && !_conversationChanging.value && speechAvailability.value && microphonePermission.value &&
                    conversations?.activeConversationId() == conversationAtTap)
            }, onDenied = ::rejectQueuedVoiceStart) {
                val command = if (shouldStart) StartListeningWithActivation(SpeechActivationKind.EXPLICIT_USER, conversationAtTap) else StopListening
                runCatching {
                    if (shouldStart) { cognitiveSession.cancel(); stopSpeechOutput() }
                    commandBus.dispatch(command)
                }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        if (!voiceInputCommands.isCurrent(ticket)) return@onFailure
                        if (shouldStart) _listeningRequested.value = false
                        Log.e("HomeViewModel", "Failed to dispatch speech command", it)
                    }
            }
        }
    }

    /** Called only for the still-current request rejected at the command boundary. */
    private fun rejectQueuedVoiceStart() {
        _listeningRequested.value = false
        stopVoiceMode()
    }

    fun startListening() = startListeningIfCurrent(null)

    private fun startListeningIfCurrent(voiceGeneration: Long?, commandTicket: Long? = null) {
        if (ManualDependencyGraph.isHaloPaused()) return
        if (_conversationChanging.value) return
        val conversationAtTap = conversations?.activeConversationId()
        val ticket = commandTicket ?: voiceInputCommands.supersede()
        synchronized(voiceModeLock) {
            if (_voiceModeActive.value) _voiceModeListeningPaused.value = false
        }
        _speechRejectionNotice.value = null
        _publishedResponse.value = null
        _listeningRequested.value = true
        viewModelScope.launch {
            voiceInputCommands.runIfCurrent(ticket, allowed = {
                !_conversationChanging.value && conversationAtTap == conversations?.activeConversationId() &&
                    speechAvailability.value && microphonePermission.value &&
                    (voiceGeneration == null || synchronized(voiceModeLock) {
                        voiceGeneration == voiceStartGeneration && _voiceModeActive.value && !_voiceModeListeningPaused.value
                    })
            }, onDenied = ::rejectQueuedVoiceStart) {
                runCatching {
                    cognitiveSession.cancel()
                    stopSpeechOutput()
                    commandBus.dispatch(StartListeningWithActivation(SpeechActivationKind.EXPLICIT_USER, conversationAtTap))
                }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        if (!voiceInputCommands.isCurrent(ticket)) return@onFailure
                        _listeningRequested.value = false
                        stopVoiceModeStateOnly()
                        Log.e("HomeViewModel", "Failed to start listening", it)
                    }
            }
        }
    }

    fun stopListening() {
        stopVoiceModeStateOnly()
        _listeningRequested.value = false
        val ticket = voiceInputCommands.current()
        viewModelScope.launch {
            voiceInputCommands.runIfCurrent(ticket) {
                runCatching { commandBus.dispatch(StopListening) }
                    .onFailure {
                        if (it is kotlinx.coroutines.CancellationException) throw it
                        Log.e("HomeViewModel", "Failed to stop listening", it)
                    }
            }
        }
    }

    fun finishVoiceModeInput() {
        val capture = synchronized(voiceModeLock) {
            voiceModeCaptureId?.takeIf { _voiceModeActive.value && !_voiceModeListeningPaused.value &&
                voiceModeConversationId == conversations?.activeConversationId() }
        } ?: return
        val ticket = voiceInputCommands.current()
        viewModelScope.launch {
            voiceInputCommands.runIfCurrent(ticket) {
                ManualDependencyGraph.audioPerceptionEngine.finishBufferedInput(capture)
            }
        }
    }

    /** Starts a user-visible foreground session; every later capture is tied to a completed reply. */
    fun requestVoiceModeStart() {
        if (ManualDependencyGraph.isHaloPaused()) return
        if (_conversationChanging.value) return
        if (_voiceModeActive.value || !_voiceModeStartRequested.compareAndSet(false, true)) return
        _voiceModeStartRequestId.value += 1
    }

    fun consumeVoiceModeStartRequest(): Boolean = _voiceModeStartRequested.compareAndSet(true, false)

    fun startVoiceMode() {
        if (!voiceStartAllowed() || _voiceModeActive.value || !speechAvailability.value || !microphonePermission.value) return
        val conversationStore = conversations ?: return
        val generation = voiceStartGeneration
        val pendingTicket = voiceInputCommands.current()
        val conversationAtTap = conversationStore.activeConversationId()
        viewModelScope.launch {
            try {
                conversationStore.awaitReady()
                if (!voiceInputCommands.isCurrent(pendingTicket) || generation != voiceStartGeneration ||
                    (conversationAtTap != null && conversationAtTap != conversationStore.activeConversationId()) ||
                    !voiceStartAllowed() || _voiceModeActive.value || !speechAvailability.value || !microphonePermission.value) return@launch
                val conversation = conversationStore.activeConversationId()
                    ?: error("VOICE_MODE_CONVERSATION_UNAVAILABLE")
                val ticket = synchronized(voiceModeLock) {
                    if (!voiceInputCommands.isCurrent(pendingTicket)) return@launch
                    voiceModeConversationId = conversation
                    voiceModeCaptureId = null
                    voiceModeBargeInInteractionId = null
                    voiceModeReplyCapture = null
                    voiceResponseCaptures.clear()
                    _voiceModeListeningPaused.value = false
                    _voiceModeActive.value = true
                    voiceInputCommands.supersede()
                }
                startListeningIfCurrent(generation, ticket)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                captureMessage.value = "Voice Mode could not start. Try again."
            }
        }
    }

    /** Stops the session and its current capture or response. */
    fun stopVoiceMode() {
        val wasActive = stopVoiceModeStateOnly()
        if (!wasActive) return
        val ticket = voiceInputCommands.current()
        _listeningRequested.value = false
        cognitiveSession.cancel()
        stopSpeechOutput()
        viewModelScope.launch {
            voiceInputCommands.runIfCurrent(ticket) {
                try { cancelVoiceModeCapture() }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (failure: Exception) { Log.e("HomeViewModel", "Failed to end Voice Mode listening", failure) }
            }
        }
    }

    fun pauseVoiceModeReply() {
        if (_voiceModeActive.value) pauseSpeechOutput()
    }

    fun resumeVoiceModeReply() {
        if (_voiceModeActive.value) resumeSpeechOutput()
    }

    /** Mutes or resumes microphone capture while preserving the foreground session and playback. */
    fun toggleVoiceModeListening() = setVoiceListeningPaused(!_voiceModeListeningPaused.value)

    internal fun setVoiceListeningPaused(paused: Boolean) {
        val request = synchronized(voiceModeLock) {
            if (!_voiceModeActive.value || _voiceModeListeningPaused.value == paused) return
            if (voiceModeConversationId != conversations?.activeConversationId()) return
            _voiceModeListeningPaused.value = paused
            val ticket = voiceInputCommands.supersede()
            voiceModeConversationId?.let { Triple(it, paused, ticket) }
        } ?: return
        val (conversation, shouldPause, ticket) = request
        if (!shouldPause && (!speechAvailability.value || !microphonePermission.value)) {
            stopVoiceMode()
            return
        }
        _listeningRequested.value = !shouldPause
        viewModelScope.launch {
            voiceInputCommands.runIfCurrent(ticket, allowed = {
                synchronized(voiceModeLock) {
                    _voiceModeActive.value && voiceModeConversationId == conversation &&
                        _voiceModeListeningPaused.value == shouldPause
                } && !_conversationChanging.value && conversations?.activeConversationId() == conversation &&
                    (shouldPause || speechAvailability.value && microphonePermission.value)
            }, onDenied = ::rejectQueuedVoiceStart) {
                runCatching {
                    if (shouldPause) cancelVoiceModeCapture()
                    else {
                        val notice = _speechRejectionNotice.value?.takeIf { !it.outputFailure &&
                            (it.conversationId == null || it.conversationId == conversation) }
                        commandBus.dispatch(StartListeningWithActivation(SpeechActivationKind.EXPLICIT_USER, conversation))
                        if (notice != null) _speechRejectionNotice.compareAndSet(notice, null)
                    }
                }.onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (!voiceInputCommands.isCurrent(ticket)) return@onFailure
                    _listeningRequested.value = false
                    stopVoiceModeStateOnly()
                    Log.e("HomeViewModel", "Failed to change Voice Mode listening", it)
                }
            }
        }
    }

    /** Replays a prior voice reply only in its originating conversation and audio route. */
    fun repeatLastVoiceResponse() {
        val conversation = conversations?.activeConversationId() ?: return
        viewModelScope.launch { requestReplyReplay(conversation) }
    }

    internal suspend fun requestReplyReplay(conversation: String, commandInteractionId: String? = null): String? {
        val owner = answerReplay ?: return null
        val beforePrepare = voiceInputCommands.current()
        val plan = owner.prepare(conversation) ?: return null
        val replay = plan.playback
        val (pauseCapture, ticket) = synchronized(voiceModeLock) {
            if (!voiceInputCommands.isCurrent(beforePrepare) || _conversationChanging.value ||
                conversations?.activeConversationId() != conversation) return null
            if (voiceModeReplay?.let { voiceInputCommands.isCurrent(it.ticket) } == true) return null
            val ticket = voiceInputCommands.supersede()
            if (_voiceModeActive.value && !_voiceModeListeningPaused.value) {
                _voiceModeListeningPaused.value = true
                voiceModeReplay = VoiceModeReplay(replay.transactionId, conversation, ticket)
                true to ticket
            } else false to ticket
        }
        var queued = false
        try {
            voiceInputCommands.runIfCurrent(ticket, allowed = {
                !_conversationChanging.value && conversations?.activeConversationId() == conversation
            }, onDenied = {
                if (pauseCapture) {
                    clearVoiceModeReplay(replay.transactionId)
                    rejectQueuedVoiceStart()
                }
            }) {
                if (pauseCapture) {
                    _listeningRequested.value = false
                    val stopped = runCatching {
                        // A finalized voice command can still own the recognition callback.
                        // Cancel only a separate live capture, such as a barge-in listener.
                        val input = speechInput.value
                        if (input.capturing && input.turn?.captureId != commandInteractionId) cancelVoiceModeCapture()
                    }
                    stopped.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
                    if (stopped.isFailure) {
                        Log.e("HomeViewModel", "Failed to stop listening before repeating a reply", stopped.exceptionOrNull())
                        if (voiceInputCommands.isCurrent(ticket)) stopVoiceMode()
                        return@runIfCurrent
                    }
                }
                // Stopping capture can suspend. A later stop/conversation change owns the next action.
                if (!voiceInputCommands.isCurrent(ticket) || _conversationChanging.value ||
                    conversations?.activeConversationId() != conversation) {
                    clearVoiceModeReplay(replay.transactionId)
                    return@runIfCurrent
                }
                queued = owner.dispatch(plan)
                if (!queued) resumeVoiceModeAfterReplay(replay.transactionId)
            }
        } finally {
            if (!queued) clearVoiceModeReplay(replay.transactionId)
        }
        return replay.transactionId.takeIf { queued }
    }

    /** A foreground Voice Mode does not keep the microphone when Home is no longer visible. */
    fun onHomeStopped() {
        voiceStartGeneration++
        _voiceModeStartRequested.value = false
        stopVoiceMode()
    }

    /** End/mute/replay discard a capture; StopListening instead finalizes it for recognition. */
    private suspend fun cancelVoiceModeCapture() {
        val capture = speechInput.value.turn?.captureId ?: return
        intentionallyCancelledVoiceCapture = capture
        ManualDependencyGraph.audioPerceptionEngine.cancelExternalInput(capture)
    }

    private fun stopVoiceModeStateOnly(): Boolean = synchronized(voiceModeLock) {
        val wasActive = _voiceModeActive.value
        endVoiceModeState()
        wasActive
    }

    private fun endVoiceModeState() {
        voiceInputCommands.supersede()
        _voiceModeActive.value = false
        _voiceModeListeningPaused.value = false
        voiceModeConversationId = null
        voiceModeCaptureId = null
        voiceModeBargeInInteractionId = null
        voiceModeReplyCapture = null
        voiceModeReplay = null
        voiceResponseCaptures.clear()
    }

    private fun rememberVoiceResponse(interactionId: String, captureId: String) {
        if (!_voiceModeActive.value || voiceModeCaptureId != captureId) return
        voiceResponseCaptures[interactionId] = captureId
        while (voiceResponseCaptures.size > 16) voiceResponseCaptures.remove(voiceResponseCaptures.keys.first())
    }

    private fun endVoiceModeForCapture(captureId: String) {
        synchronized(voiceModeLock) {
            if (_voiceModeActive.value && !_voiceModeListeningPaused.value && voiceModeCaptureId == captureId) endVoiceModeState()
        }
    }

    private fun pauseVoiceModeForInputRecovery(captureId: String): Boolean = synchronized(voiceModeLock) {
        if (!_voiceModeActive.value || _voiceModeListeningPaused.value || voiceModeCaptureId != captureId ||
            voiceModeConversationId == null || voiceModeConversationId != conversations?.activeConversationId()) return false
        voiceInputCommands.supersede()
        _voiceModeListeningPaused.value = true
        true
    }

    private fun armVoiceModeReplyCapture(event: TtsStarted) {
        val interactionId = event.interactionId ?: return
        val (conversation, sourceCapture, ticket) = synchronized(voiceModeLock) {
            val conversation = voiceModeConversationId ?: return
            val capture = voiceResponseCaptures[interactionId] ?: return
            if (!_voiceModeActive.value || _voiceModeListeningPaused.value ||
                voiceModeCaptureId != capture || voiceModeReplyCapture != null) return
            Triple(conversation, capture, voiceInputCommands.current())
        }
        viewModelScope.launch {
            voiceInputCommands.runIfCurrent(ticket, allowed = {
                synchronized(voiceModeLock) {
                    _voiceModeActive.value && !_voiceModeListeningPaused.value &&
                        voiceModeConversationId == conversation && voiceModeCaptureId == sourceCapture &&
                        voiceModeReplyCapture == null
                } && !_conversationChanging.value && speechAvailability.value && microphonePermission.value &&
                    conversations?.activeConversationId() == conversation && !speechInput.value.capturing &&
                    ManualDependencyGraph.voiceExperienceSettings.state.value.spokenInterruptionEnabled &&
                    ManualDependencyGraph.canCaptureDuringReply(event.transactionId)
            }) {
                synchronized(voiceModeLock) {
                    voiceModeReplyCapture = VoiceModeReplyCapture(event.transactionId, interactionId)
                }
                _listeningRequested.value = true
                runCatching {
                    commandBus.dispatch(StartListeningWithActivation(SpeechActivationKind.VOICE_ACTIVITY, conversation))
                }.onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    synchronized(voiceModeLock) {
                        if (voiceModeReplyCapture?.transactionId == event.transactionId) voiceModeReplyCapture = null
                    }
                    _listeningRequested.value = false
                    Log.e("HomeViewModel", "Voice Mode could not listen during the reply", it)
                }
            }
        }
    }

    private fun resumeVoiceModeAfterReply(captureId: String) {
        val generationConversation = synchronized(voiceModeLock) {
            if (!_voiceModeActive.value || voiceModeCaptureId != captureId) return
            if (_voiceModeListeningPaused.value) return
            voiceModeCaptureId = null
            voiceModeConversationId?.let { it to voiceInputCommands.current() }
        } ?: return
        val (conversation, ticket) = generationConversation
        resumeVoiceModeListening(conversation, ticket)
    }

    private fun resumeVoiceModeAfterReplay(transactionId: String) {
        val replay = synchronized(voiceModeLock) {
            val current = voiceModeReplay?.takeIf { it.transactionId == transactionId } ?: return
            voiceModeReplay = null
            if (!voiceInputCommands.isCurrent(current.ticket) || !_voiceModeActive.value ||
                !_voiceModeListeningPaused.value || voiceModeConversationId != current.conversationId) return
            voiceModeCaptureId = null
            _voiceModeListeningPaused.value = false
            current
        }
        resumeVoiceModeListening(replay.conversationId, replay.ticket)
    }

    private fun resumeVoiceModeListening(conversation: String, ticket: Long) {
        if (!voiceInputCommands.isCurrent(ticket)) return
        if (!speechAvailability.value || !microphonePermission.value ||
            conversations?.activeConversationId() != conversation) {
            stopVoiceMode()
            return
        }
        viewModelScope.launch {
            kotlinx.coroutines.delay(250)
            voiceInputCommands.runIfCurrent(ticket, allowed = {
                synchronized(voiceModeLock) {
                    _voiceModeActive.value && !_voiceModeListeningPaused.value &&
                        voiceModeConversationId == conversation && voiceModeCaptureId == null
                } && !_conversationChanging.value && speechAvailability.value && microphonePermission.value &&
                    conversations?.activeConversationId() == conversation
            }, onDenied = {
                // A newer capture in the same session is not a failed continuation.
                if (_conversationChanging.value || !speechAvailability.value || !microphonePermission.value ||
                    conversations?.activeConversationId() != conversation) rejectQueuedVoiceStart()
            }) {
                _listeningRequested.value = true
                runCatching {
                    commandBus.dispatch(StartListeningWithActivation(SpeechActivationKind.AUTOMATIC, conversation))
                }.onFailure {
                    if (it is kotlinx.coroutines.CancellationException) throw it
                    if (!voiceInputCommands.isCurrent(ticket)) return@onFailure
                    _listeningRequested.value = false
                    stopVoiceModeStateOnly()
                    Log.e("HomeViewModel", "Voice Mode could not resume listening", it)
                }
            }
        }
    }

    private fun clearVoiceModeReplay(transactionId: String?) = synchronized(voiceModeLock) {
        if (voiceModeReplay?.transactionId == transactionId) voiceModeReplay = null
    }

    fun dismissSpeechNotice() { _speechRejectionNotice.value = null }
    fun dismissSpeechNotice(expected: SpeechRejectionNotice) {
        _speechRejectionNotice.compareAndSet(expected, null)
    }

    private val _navigationEvents = MutableSharedFlow<String>()
    val navigationEvents: SharedFlow<String> = _navigationEvents.asSharedFlow()

    /** Present saved detail only. Continuing a chat remains the canonical explicit UI action. */
    suspend fun presentSavedConversation(id: String, version: String): Boolean {
        val store = conversations ?: return false
        store.savedChat(id, "ACTIVE", version, limit = 1)
        if (_navigationEvents.subscriptionCount.value == 0) return false
        _navigationEvents.emit("notebook/conversation/${android.net.Uri.encode(id)}")
        return true
    }

    fun navigateToIntelligence() { viewModelScope.launch { _navigationEvents.emit("ai_settings") } }
    fun navigateToVoice() { viewModelScope.launch { _navigationEvents.emit("voice_settings") } }
    fun navigateToProviders() { viewModelScope.launch { _navigationEvents.emit("settings/intelligence/providers") } }
    fun navigateToDevices() { viewModelScope.launch { _navigationEvents.emit("devices") } }
    fun openToolScreen(action: HomeToolAction) {
        val route = when (action) {
            HomeToolAction.STUDIO -> "studio"
            HomeToolAction.FILE_TOOLS -> "file_tools"
            HomeToolAction.NOTEBOOK -> "notebook"
            HomeToolAction.STUDY -> "study"
            HomeToolAction.CONNECTIONS -> "integrations"
            else -> return
        }
        viewModelScope.launch { _navigationEvents.emit(route) }
    }
    fun openToolRecovery(recovery: HomeToolRecovery) {
        val route = when (recovery) {
            HomeToolRecovery.ANSWERS -> "ai_settings"
            HomeToolRecovery.PERMISSIONS -> "permissions"
            HomeToolRecovery.DEVICES -> "devices"
            HomeToolRecovery.SETTINGS -> "settings"
            HomeToolRecovery.SKILLS -> "skills"
            HomeToolRecovery.VOICE -> "voice_settings"
            HomeToolRecovery.NOTEBOOK -> "notebook"
            else -> return
        }
        viewModelScope.launch { _navigationEvents.emit(route) }
    }
}
