package com.halo.runtime.cognition.turn

import com.halo.cognition.language.InteractionId
import com.halo.runtime.cognition.agent.*
import java.time.Instant
import com.halo.runtime.cognition.context.*
import com.halo.runtime.cognition.tools.*
import com.halo.runtime.cognition.workload.DefaultAiWorkloadPlanner
import com.halo.sdk.provider.*
import com.halo.sdk.runtime.ResponseDelivery
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class LocalInputPreparationTest {
    @Test fun naturalRequestsExposeOwnersAtTheFirstTurnAndFollowUpsStayReadOnly() = runTest {
        val reads = setOf("halo_source_query", "halo_source_get", "halo_get_workspace_object",
            "halo_search_notebook", "halo_discover_tools", "halo_studio_list", "halo_studio_get",
            "halo_organizer_query", "halo_focus_status", "halo_speech_inventory", "halo_get_voice_configuration", "halo_calc_graph",
            "halo_translate_text", "halo_clock_query", "halo_organizer_get", "halo_note_get", "halo_workspace_canvases",
            "halo_canvas_get", "halo_routines_list", "halo_routine_get", "halo_maps_saved_places")
        val writes = setOf("halo_studio_create", "halo_studio_export", "halo_create_note", "halo_note_rename", "halo_canvas_add_text", "halo_studio_edit",
            "halo_organizer_edit", "halo_routine_run_now", "halo_maps_keep_place", "halo_clock_save", "halo_source_keep_article")
        val definitions = (reads + writes).map { ToolDefinition(it, it, "Owner") }
        val executor = object : ToolExecutor {
            override fun definitions() = definitions
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = error("No side effects in planning")
        }
        val registry = ToolRegistry(listOf(executor), definitions.map { def ->
            ToolDescriptor(ToolId(def.name), def, ToolCategory.WORKSPACE,
                security = if (def.name in reads) ToolSecurityPolicy.READ_ONLY else ToolSecurityPolicy.REVERSIBLE,
                visibility = if (def.name == "halo_discover_tools") ToolVisibility.BOOTSTRAP else ToolVisibility.DISCOVERABLE)
        })
        val gate = DefaultToolExposureGate()
        val assembler = DefaultContextAssembler(com.halo.runtime.cognition.conversation.InMemoryConversationStore(),
            com.halo.runtime.cognition.blackboard.DefaultBlackboard(), registry, toolExposureGate = gate)
        val last = com.halo.runtime.cognition.conversation.ConversationTurn("one", "Read the headlines", "One, two",
            1, "chat", mapOf("haloReadDomain" to "ARTICLES"))
        for (location in listOf(AiExecutionLocation.ON_DEVICE, AiExecutionLocation.REMOTE)) {
            val preparer = DefaultCognitiveTurnPreparer(DefaultAiWorkloadPlanner(),
                FakeRouter(RecordingProvider(supportsSourceTools = true), location = location), null, assembler, null,
                toolExposurePlanner = ToolExposurePlanner(registry), toolExposureGate = gate, lastConversationTurn = { last })
            val policy = AiContextPolicy.CONSERVATIVE.copy(includeConversation = true, allowCloudWorkspace = true)
            fun request(text: String): CognitiveTurnRequest {
                val reason = com.halo.cognition.language.ConversationSemantics.actionReason(text)
                return CognitiveTurnRequest(InteractionId("request"), "request",
                    AiRequest(text = text, toolUseMode = if (reason == null) ToolUseMode.NONE else ToolUseMode.REQUIRED),
                    policy, ResponseDelivery.VISUAL_ONLY, null,
                    if (reason == null) mapOf("executionRoute" to "DIRECT_RESPONSE") else mapOf("agenticHint" to reason.name),
                    conversationId = "chat")
            }
            for ((query, required) in mapOf("What did I save in Sheets?" to "halo_search_notebook",
                "Show my reminders" to "halo_organizer_query", "Show my Focus timer" to "halo_focus_status",
                "List my voices" to "halo_get_voice_configuration", "Graph x^2" to "halo_calc_graph",
                "Translate hello into Polish" to "halo_translate_text", "Show my world clocks" to "halo_clock_query",
                "Show my Studio projects" to "halo_studio_list", "What skills can you use?" to "halo_discover_tools",
                "Read my headlines from sources" to "halo_source_query", "Read the second one" to "halo_source_query")) {
                val turn = preparer.prepare(request(query))
                assertEquals(query, setOf(required), turn.requiredToolIds)
                assertEquals(CognitiveOperatingMode.ASK, turn.toolExposureMode)
                assertTrue(query, turn.context.availableTools.any { it.name == required })
                assertFalse(query, turn.context.availableTools.any { it.name in writes })
                assertEquals(query, turn.providerRequest.text)
            }
            for ((query, operation) in mapOf(
                "Save this as a note" to "halo_create_note", "Rename my note A to B" to "halo_note_rename",
                "Create a Canvas poster for Spring" to "halo_studio_create",
                "Export my Studio illustration Spring as PNG" to "halo_studio_export",
                "Add text to my Canvas board Trip" to "halo_canvas_add_text", "Edit my Studio project Trip" to "halo_studio_edit",
                "Move my task Dentist to tomorrow" to "halo_organizer_edit", "Run my routine Morning" to "halo_routine_run_now",
                "Save place Park in Maps" to "halo_maps_keep_place", "Add a world clock for Paris" to "halo_clock_save",
                "Save this article to Notebook" to "halo_source_keep_article")) {
                val turn = preparer.prepare(request(query))
                assertTrue(query, turn.context.availableTools.any { it.name == operation })
            }
            val follow = request("Read the second one")
            for (isolated in listOf(follow.copy(conversationId = "other"),
                follow.copy(policy = policy.copy(includeConversation = false)), request("Tell me about space")))
                assertTrue(preparer.prepare(isolated).context.availableTools.isEmpty())
        }
    }

    private class RecordingProvider(
        override val id: String = "fake.provider",
        override val displayName: String = "Fake Provider",
        override val isLocal: Boolean = true,
        val shouldFail: Boolean = false,
        val responseText: String = "Paris.",
        val supportsSourceTools: Boolean = false,
        val supportsVideo: Boolean = false,
    ) : AiInferenceProvider {
        val capturedContexts = mutableListOf<AiContext>()
        val capturedRequests = mutableListOf<AiRequest>()

        override val status: StateFlow<ProviderStatus> = MutableStateFlow(ProviderStatus.READY)
        override suspend fun getStatus() = status.value
        override suspend fun getCapabilities() = setOf(AiCapability.TEXT, AiCapability.STREAMING) +
            setOf(AiCapability.TOOLS).filter { supportsSourceTools } +
            setOf(AiCapability.VIDEO).filter { supportsVideo }

        override suspend fun generate(request: AiRequest, context: AiContext): AiResponse {
            capturedRequests.add(request)
            capturedContexts.add(context)
            if (shouldFail) throw AiProviderException(AiErrorType.GENERATION_FAILED, "Simulated error")
            return AiResponse(text = responseText, providerId = id)
        }

        override fun stream(request: AiRequest, context: AiContext): Flow<AiStreamEvent> = flow {
            capturedRequests.add(request)
            capturedContexts.add(context)
            if (shouldFail) {
                emit(AiStreamEvent.Started)
                emit(AiStreamEvent.Failed(AiProviderException(AiErrorType.GENERATION_FAILED, "Stream error")))
                return@flow
            }
            emit(AiStreamEvent.Started)
            emit(AiStreamEvent.Token(responseText))
            emit(AiStreamEvent.Completed(AiResponse(text = responseText, providerId = id)))
        }

        override suspend fun listModels() = emptyList<AiModel>()
    }

    private class FakeRouter(private val provider: AiInferenceProvider, private val fastModel: String? = null, private val thinking: Boolean = false, private val location: AiExecutionLocation = AiExecutionLocation.ON_DEVICE) : AiProviderRouter {
        override val selectedProviderId = MutableStateFlow<String?>(provider.id)
        override val selectedModelId = MutableStateFlow<String?>("test-model")
        override fun selectProvider(id: String) {}
        override fun selectModel(modelId: String?) {}
        override fun getAllProviders() = listOf(provider)
        override suspend fun getEligibleProvider(request: AiRequest) = provider
        override suspend fun resolveExecutionTarget(request: AiRequest, workload: AiWorkloadSpec): AiExecutionTarget {
            val modelId = request.modelId ?: fastModel.takeIf { workload.preferredRole == AiModelRole.FAST } ?: selectedModelId.value
                ?: throw AiProviderException(AiErrorType.MODEL_NOT_SELECTED, "No model selected")
            val model = AiModel(
                id = modelId,
                displayName = "Test Model",
                providerId = provider.id,
                inputCapabilities = setOf(AiCapability.TEXT, AiCapability.IMAGE) +
                    provider.getCapabilities().filter { it == AiCapability.VIDEO },
                contextLength = 4096,
                executionLocation = location,
                supportsThinking = thinking,
                supportsStreaming = true,
                supportsTools = true
            )
            return AiExecutionTarget(
                provider = provider,
                model = model,
                providerCapabilities = provider.getCapabilities()
            )
        }
        override suspend fun resolvePinnedExecutionTarget(request: AiRequest, workload: AiWorkloadSpec, providerId: String, modelId: String) =
            resolveExecutionTarget(request.copy(modelId = modelId), workload)
        override suspend fun execute(request: AiRequest, context: AiContext) = provider.generate(request, context)
        override fun start() {}
        override fun stop() {}
    }


    @Test fun inlineVideoUsesTheVideoCapabilityAndRequiresExplicitContextPermission() = runTest {
        val assembler = object : ContextAssembler {
            override suspend fun assemble(policy: AiContextPolicy, capabilities: Set<AiCapability>) = ContextAssemblyResult(AiContext())
        }
        val provider = RecordingProvider(supportsVideo = true)
        val preparer = DefaultCognitiveTurnPreparer(DefaultAiWorkloadPlanner(), FakeRouter(provider), null, assembler, null)
        val bytes = byteArrayOf(1, 2, 3)
        val request = AiRequest(text = "What do you see?", video = bytes, mimeTypes = listOf("video/mp4"))
        val turn = CognitiveTurnRequest(InteractionId("video"), "video", request,
            AiContextPolicy.CONSERVATIVE.copy(includeVideo = true), ResponseDelivery.VISUAL_ONLY, null, emptyMap())

        val prepared = preparer.prepare(turn)
        assertEquals(setOf(AiCapability.TEXT, AiCapability.VIDEO), prepared.workload.inference.requiredCapabilities)
        assertEquals(AiModelRole.VISION, prepared.workload.inference.preferredRole)
        assertEquals(ToolUseMode.NONE, prepared.providerRequest.toolUseMode)
        assertEquals(listOf("video/mp4"), prepared.providerRequest.mimeTypes)
        assertArrayEquals(bytes, prepared.providerRequest.video)
        assertTrue(prepared.workload.context.needs.isEmpty())

        val denied = runCatching { preparer.prepare(turn.copy(policy = turn.policy.copy(includeVideo = false))) }.exceptionOrNull()
        assertTrue(denied is com.halo.sdk.runtime.multimodal.MediaAcquisitionException)
        val missingMime = runCatching { preparer.prepare(turn.copy(request = request.copy(mimeTypes = emptyList()))) }.exceptionOrNull()
        assertEquals(AiErrorType.INVALID_REQUEST, (missingMime as AiProviderException).type)
    }

    @Test fun exactTargetAndRoleOwnThinkingIntent() = runTest {
        val assembler = object : ContextAssembler {
            override suspend fun assemble(policy: AiContextPolicy, capabilities: Set<AiCapability>) = ContextAssemblyResult(AiContext())
        }
        val turn = CognitiveTurnRequest(InteractionId("thinking"), "home", AiRequest(text = "synthetic"),
            AiContextPolicy.CONSERVATIVE, ResponseDelivery.VISUAL_ONLY, null, emptyMap())
        for (thinking in listOf(true, false)) for (location in AiExecutionLocation.entries) {
            for (role in AiModelRole.entries.map { it as AiModelRole? } + listOf(null)) {
                val planner = object : com.halo.runtime.cognition.workload.AiWorkloadPlanner {
                    override fun plan(request: com.halo.runtime.cognition.workload.WorkloadPlanningRequest): com.halo.runtime.cognition.workload.CognitiveWorkloadPlan {
                        val plan = DefaultAiWorkloadPlanner().plan(request)
                        return plan.copy(inference = plan.inference.copy(preferredRole = role))
                    }
                }
                val prepared = DefaultCognitiveTurnPreparer(planner, FakeRouter(RecordingProvider(), thinking = thinking, location = location), null, assembler, null).prepare(turn)
                val enabled = thinking && location == AiExecutionLocation.ON_DEVICE && role == AiModelRole.REASONING
                val expected = if (!thinking || location != AiExecutionLocation.ON_DEVICE) AiReasoningMode.DEFAULT else if (enabled) AiReasoningMode.ENABLED else AiReasoningMode.DISABLED
                assertEquals(expected, prepared.providerRequest.reasoningMode)
                assertEquals(if (enabled) 64 else null, prepared.providerRequest.reasoningTokenBudget)
            }
        }
    }
    @Test fun typedHomeKeepsTextBudgetsAndDoesNotPrewarmVoice() = runTest {
        val budgets = mutableListOf<Int?>()
        var voiceHints = 0
        val assembler = object : ContextAssembler {
            override suspend fun assemble(policy: AiContextPolicy, capabilities: Set<AiCapability>) = ContextAssemblyResult(AiContext())
            override suspend fun assemble(policy: AiContextPolicy, capabilities: Set<AiCapability>, request: ContextAssemblyRequest): ContextAssemblyResult {
                budgets += request.performanceBudget?.maxConversationTokens
                return ContextAssemblyResult(AiContext())
            }
        }
        val preparer = DefaultCognitiveTurnPreparer(DefaultAiWorkloadPlanner(), FakeRouter(RecordingProvider()), null,
            assembler, null, localVoiceNextUse = { _, _ -> voiceHints++ })
        val home = CognitiveTurnRequest(InteractionId("home"), "home", AiRequest(text = "what is RAM?"),
            AiContextPolicy.CONSERVATIVE, ResponseDelivery.SPEECH_AND_VISUAL, null, mapOf("input" to "keyboard"))
        repeat(2) {
            val prepared = preparer.prepare(home)
            assertEquals(AiModelRole.CHAT, prepared.workload.inference.preferredRole)
            assertEquals(256, prepared.providerRequest.maxOutputTokens)
        }
        assertEquals(listOf(1024, 1024), budgets)
        assertEquals(0, voiceHints)
        val spoken = preparer.prepare(home.copy(metadata = mapOf("inputModality" to "VOICE"), responseDelivery = ResponseDelivery.VISUAL_ONLY))
        assertEquals(AiModelRole.FAST, spoken.workload.inference.preferredRole)
        assertEquals(128, spoken.providerRequest.maxOutputTokens)
        assertEquals(512, budgets.last())
        assertEquals(1, voiceHints)
    }

    @Test fun groundedQuestionsOfferOnlyTheExactReadAndHonorDisclosureMode() = runTest {
        val weather = ToolDefinition("halo_today_weather_read", "halo_today_weather_read", "Read saved weather")
        val mutation = ToolDefinition("halo_today_weather_city", "halo_today_weather_city", "Change weather city")
        val executor = object : ToolExecutor {
            override fun definitions() = listOf(weather, mutation)
            override suspend fun execute(toolCall: ToolCall): ToolExecutionResult =
                error("Preparation cannot execute tools")
        }
        fun descriptor(definition: ToolDefinition, security: ToolSecurityPolicy) =
            ToolDescriptor(ToolId(definition.id),
                definition, ToolCategory.WORKSPACE, security = security)
        val registry = ToolRegistry(listOf(executor), listOf(
            descriptor(weather, ToolSecurityPolicy.READ_ONLY),
            descriptor(mutation, ToolSecurityPolicy.REVERSIBLE)))
        val gate = DefaultToolExposureGate()
        val assembler = DefaultContextAssembler(com.halo.runtime.cognition.conversation.InMemoryConversationStore(),
            com.halo.runtime.cognition.blackboard.DefaultBlackboard(), registry, toolExposureGate = gate)
        fun preparer(location: AiExecutionLocation) = DefaultCognitiveTurnPreparer(DefaultAiWorkloadPlanner(),
            FakeRouter(RecordingProvider(supportsSourceTools = true), location = location), null, assembler, null,
            toolExposurePlanner = ToolExposurePlanner(registry), toolExposureGate = gate)
        val turn = CognitiveTurnRequest(InteractionId("weather"), "weather", AiRequest(text = "What's the weather today?",
            toolUseMode = ToolUseMode.REQUIRED), AiContextPolicy.CONSERVATIVE, ResponseDelivery.VISUAL_ONLY,
            null, mapOf("agenticHint" to "WORKSPACE_LOOKUP"))
        val local = preparer(AiExecutionLocation.ON_DEVICE).prepare(turn)
        assertEquals(CognitiveOperatingMode.ASK, local.toolExposureMode)
        assertEquals(setOf(weather.name), local.requiredToolIds)
        assertEquals(setOf(weather.name, "halo_read_payload"), local.scopedReadToolIds)
        assertEquals(listOf(weather.name), local.context.availableTools.map { it.name })
        val remote = preparer(AiExecutionLocation.REMOTE)
        val denied = runCatching { remote.prepare(turn) }.exceptionOrNull() as AiProviderException
        assertEquals(GROUNDED_READ_UNAVAILABLE, denied.details.providerCode)
        val allowed = remote.prepare(turn.copy(policy = turn.policy.copy(allowCloudWorkspace = true)))
        assertEquals(listOf(weather.name), allowed.context.availableTools.map { it.name })
    }

    @Test fun savedArticleFollowUpKeepsTheLiteralQuestionAndSeparatesToolArguments() = runTest {
        val assembler = object : ContextAssembler {
            override suspend fun assemble(policy: AiContextPolicy, capabilities: Set<AiCapability>) = ContextAssemblyResult(AiContext())
        }
        val preparer = DefaultCognitiveTurnPreparer(DefaultAiWorkloadPlanner(),
            FakeRouter(RecordingProvider(supportsSourceTools = true), location = AiExecutionLocation.REMOTE), null, assembler, null)
        val reference = """{"id":"science","version":2,"contentRevision":"rev-1","articleId":"article-8"}"""
        val question = "What is the main assumption in that article?"
        val turn = CognitiveTurnRequest(InteractionId("article-follow-up"), "chat", AiRequest(text = question, toolUseMode = ToolUseMode.REQUIRED),
            AiContextPolicy.CONSERVATIVE.copy(includeAvailableTools = true), ResponseDelivery.VISUAL_ONLY, null,
            mapOf("agenticHint" to "SAVED_ARTICLE", "savedArticleArguments" to reference))
        val prepared = preparer.prepare(turn)
        assertEquals(question, prepared.turn.request.text)
        assertEquals(question, prepared.providerRequest.text)
        assertTrue(prepared.context.conversation.any { it.role == Role.SYSTEM && it.content.contains(reference) })
        val failure = runCatching { preparer.prepare(turn.copy(metadata = mapOf("agenticHint" to "SAVED_ARTICLE"))) }.exceptionOrNull()
        assertTrue(failure is AiProviderException)
    }
    @Test fun voiceFastProfileAndCorrelationFollowResolvedModelB() = runTest {
        val lookedUp = mutableListOf<String>()
        val hinted = mutableListOf<String>()
        val provider = RecordingProvider()
        val assembler = object : ContextAssembler {
            override suspend fun assemble(policy: AiContextPolicy, capabilities: Set<AiCapability>) = ContextAssemblyResult(AiContext())
        }
        val preparer = DefaultCognitiveTurnPreparer(DefaultAiWorkloadPlanner(), FakeRouter(provider, "model-B"), null,
            assembler, null, localInferenceProfileSource = LocalInferenceProfileSource { _, model -> lookedUp += model; null },
            localVoiceNextUse = { _, model -> hinted += model })
        val turn = CognitiveTurnRequest(InteractionId("voice-062"), "home", AiRequest(text = "what is RAM?"),
            AiContextPolicy.CONSERVATIVE, ResponseDelivery.VISUAL_ONLY, null, mapOf("inputModality" to "VOICE"))
        val prepared = preparer.prepare(turn)
        assertEquals(AiModelRole.FAST, prepared.workload.inference.preferredRole)
        assertEquals("model-B", prepared.target.modelId)
        assertEquals(listOf("model-B"), lookedUp)
        assertEquals(listOf("model-B"), hinted)
        assertEquals("voice-062", prepared.providerRequest.interactionId)
        assertEquals("model-B", prepared.providerRequest.modelId)
    }

    @Test fun continuationKeepsJournalTargetWhenNextRoleTargetChanges() = runTest {
        val provider = RecordingProvider()
        val runId = AgentRunId("run-062")
        val now = Instant.now()
        var run = AgentRun(runId, InteractionId("pin-062"), "what is RAM?", AgentRunState.EXECUTING,
            createdAt = now, updatedAt = now, steps = listOf(AgentStep.ProviderTurnStarted(
                AgentStepId("turn-062"), runId, now, ProviderTurnId("provider-turn"), provider.id, "model-B",
                "request", emptySet(), setOf("TEXT"), toolUseMode = "OPTIONAL", workloadKind = "TOOL_ASSISTED")))
        val store = object : AgentRunStore {
            override fun observeRuns(): Flow<List<AgentRun>> = flowOf(listOf(run))
            override suspend fun get(runId: AgentRunId) = run
            override suspend fun create(run: AgentRun) = Unit
            override suspend fun appendStep(step: AgentStep) = false
            override suspend fun update(run: AgentRun) = Unit
            override suspend fun nonTerminalRuns() = listOf(run)
            override suspend fun claimResume(runId: AgentRunId, expectedState: AgentRunState) = false
            override suspend fun resolveInputIfPending(requestId: AgentInputRequestId, resolution: AgentInputResolution) = false
        }
        val router = FakeRouter(provider, "model-C")
        val assembler = object : ContextAssembler {
            override suspend fun assemble(policy: AiContextPolicy, capabilities: Set<AiCapability>) = ContextAssemblyResult(AiContext())
        }
        val preparer = DefaultCognitiveTurnPreparer(DefaultAiWorkloadPlanner(), router, null, assembler, store)
        val turn = CognitiveTurnRequest(InteractionId("pin-062"), "home", AiRequest(text = "continue"),
            AiContextPolicy.CONSERVATIVE, ResponseDelivery.VISUAL_ONLY, null, emptyMap(),
            mode = CognitiveTurnMode.CONTINUE_AFTER_TOOL, runId = runId)
        val prepared = preparer.prepare(turn)
        assertEquals("model-B", prepared.target.modelId)
        assertEquals("model-B", prepared.providerRequest.modelId)
        assertEquals("pin-062", prepared.providerRequest.interactionId)
        assertEquals("model-C", router.resolveExecutionTarget(AiRequest(text = "new"),
            AiWorkloadSpec(preferredRole = AiModelRole.FAST)).modelId)

        val firstRetry = preparer.prepare(turn.copy(mode = CognitiveTurnMode.RECOVER_PROVIDER, request = AiRequest(text = "")))
        assertEquals("what is RAM?", firstRetry.providerRequest.text)
        assertTrue(firstRetry.providerRequest.appendTextAsUserMessage)
        assertEquals(ProviderTurnKind.INITIAL, firstRetry.providerRequest.turnKind)
        assertTrue(firstRetry.context.conversation.none { it.content == run.request })

        val call = ProviderToolCallRecord("read-1", "halo_note_get", "{}")
        val started = run.steps.filterIsInstance<AgentStep.ProviderTurnStarted>().single()
        run = run.copy(steps = run.steps + listOf(
            AgentStep.ProviderTurnCompleted(AgentStepId("completed-1"), runId, now, started.turnId,
                "Looking at the note.", listOf(call), "tool_calls"),
            AgentStep.ToolCompleted(AgentStepId("read-receipt"), runId, now, call.toolCallId, call.toolName, "actual result", true),
            started.copy(id = AgentStepId("retry-round"), turnId = ProviderTurnId("second-round")),
        ))
        val continuationRetry = preparer.prepare(turn.copy(mode = CognitiveTurnMode.RECOVER_PROVIDER, request = AiRequest(text = "")))
        assertFalse(continuationRetry.providerRequest.appendTextAsUserMessage)
        assertEquals(ProviderTurnKind.TOOL_CONTINUATION, continuationRetry.providerRequest.turnKind)
        assertEquals(listOf(Role.USER, Role.ASSISTANT, Role.TOOL), continuationRetry.context.conversation.takeLast(3).map { it.role })
        assertEquals("what is RAM?", continuationRetry.context.conversation.single { it.role == Role.USER }.content)
        assertEquals("actual result", continuationRetry.context.conversation.last().content)
        val denied = runCatching { preparer.prepare(turn.copy(mode = CognitiveTurnMode.RECOVER_PROVIDER,
            policy = turn.policy.copy(includeWorkspace = false))) }.exceptionOrNull()
        assertEquals(AiErrorType.CAPABILITY_DISABLED, (denied as AiProviderException).type)
    }

}
