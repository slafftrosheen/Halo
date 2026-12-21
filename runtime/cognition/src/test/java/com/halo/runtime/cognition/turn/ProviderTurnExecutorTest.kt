package com.halo.runtime.cognition.turn

import com.halo.cognition.language.InteractionId
import com.halo.sdk.provider.AiCapability
import com.halo.sdk.provider.AiContext
import com.halo.sdk.provider.AiErrorType
import com.halo.sdk.provider.AiExecutionTarget
import com.halo.sdk.provider.AiExecutionLocation
import com.halo.sdk.provider.AiFailureDetails
import com.halo.sdk.provider.AiInferenceProvider
import com.halo.sdk.provider.AiModel
import com.halo.sdk.provider.AiProviderException
import com.halo.sdk.provider.AiRequest
import com.halo.sdk.provider.AiResponse
import com.halo.sdk.provider.AiStreamEvent
import com.halo.sdk.provider.ProviderStatus
import com.halo.sdk.provider.Recoverability
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import com.halo.sdk.provider.ToolUseMode
import com.halo.sdk.runtime.EventBus
import com.halo.sdk.runtime.HaloEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class FakeExecutorEventBus : EventBus {
    val published = mutableListOf<HaloEvent>()
    override suspend fun publish(event: HaloEvent) { published.add(event) }
    override fun <T : HaloEvent> observe(type: Class<T>): Flow<T> = flow {}
    override fun events(): Flow<HaloEvent> = flow {}
}

private class MockStreamProvider(
    private val eventsToEmit: List<AiStreamEvent>,
    private val shouldThrow: Throwable? = null,
    override val isLocal: Boolean = true,
    override val id: String = "mock.provider",
) : AiInferenceProvider {
    val requests = mutableListOf<AiRequest>()
    override val displayName: String = "Mock Provider"
    override val status: StateFlow<ProviderStatus> = MutableStateFlow(ProviderStatus.READY)

    override suspend fun getStatus(): ProviderStatus = status.value
    override suspend fun getCapabilities(): Set<AiCapability> = setOf(AiCapability.TEXT, AiCapability.STREAMING)

    override suspend fun generate(request: AiRequest, context: AiContext): AiResponse {
        requests += request
        val completed = eventsToEmit.filterIsInstance<AiStreamEvent.Completed>().firstOrNull()
        return completed?.response ?: AiResponse(text = "default response", providerId = id)
    }

    override fun stream(request: AiRequest, context: AiContext): Flow<AiStreamEvent> = flow {
        requests += request
        if (shouldThrow != null) throw shouldThrow
        for (event in eventsToEmit) {
            emit(event)
        }
    }

    override suspend fun listModels(): List<AiModel> = emptyList()
}

class ProviderTurnExecutorTest {
    @Test fun visibleTokenEvidenceSurvivesCancellationAndExcludesEmptyTokens() = runTest {
        for (text in listOf("", "visible")) {
            val provider = object : AiInferenceProvider by MockStreamProvider(emptyList()) {
                override fun stream(request: AiRequest, context: AiContext): Flow<AiStreamEvent> = flow {
                    emit(AiStreamEvent.Token(text))
                    throw CancellationException("cancel")
                }
            }
            val executor = DefaultProviderTurnExecutor(FakeExecutorEventBus())
            try { executor.execute(createTarget(provider), AiRequest(text = "test"), AiContext(), "cancelled", InteractionId("test")) }
            catch (_: CancellationException) {}
            assertEquals(text.isNotEmpty(), executor.visibleFirstTokenObserved("cancelled"))
            assertEquals(false, executor.visibleFirstTokenObserved("other"))
        }
    }
    @Test fun cognitiveFallbackKeepsCorrelationAndRoleWithNewProviderRequestId() = runTest {
        val first = MockStreamProvider(emptyList(), AiProviderException(AiErrorType.GENERATION_FAILED, "failed"), false, "first")
        val next = MockStreamProvider(listOf(AiStreamEvent.Completed(AiResponse("done", providerId = "next"))), isLocal = false, id = "next")
        val bus = FakeExecutorEventBus()
        val firstTarget = createTarget(first)
        val nextTarget = createTarget(next)
        val router = object : com.halo.sdk.provider.AiProviderRouter {
            override val selectedProviderId = MutableStateFlow<String?>(first.id)
            override val selectedModelId = MutableStateFlow<String?>(firstTarget.modelId)
            override fun selectProvider(id: String) = Unit
            override fun selectModel(modelId: String?) = Unit
            override fun getAllProviders() = listOf(first, next)
            override suspend fun getEligibleProvider(request: AiRequest) = first
            override suspend fun resolveExecutionTarget(request: AiRequest, workload: com.halo.sdk.provider.AiWorkloadSpec) = firstTarget
            override suspend fun resolveFallbackExecutionTarget(request: AiRequest, workload: com.halo.sdk.provider.AiWorkloadSpec, failedProviderId: String) = nextTarget
            override suspend fun execute(request: AiRequest, context: AiContext) = first.generate(request, context)
            override fun start() = Unit
            override fun stop() = Unit
        }
        val executor = DefaultProviderTurnExecutor(bus, providerRouter = router)
        val result = executor.execute(firstTarget, AiRequest(text = "hello"), AiContext.EMPTY, "initial-request",
            InteractionId("interaction-062"), com.halo.sdk.provider.AiWorkloadSpec(preferredRole = com.halo.sdk.provider.AiModelRole.FAST))
        assertTrue(result is ProviderTurnResult.Response)
        val events = bus.published.filterIsInstance<com.halo.sdk.runtime.RemoteProviderRequestEvent>()
        assertEquals(2, events.size)
        assertTrue(events.all { it.interactionId == "interaction-062" && it.role == "FAST" })
        assertTrue(events[0].requestId != events[1].requestId)
        assertEquals("interaction-062", next.requests.single().interactionId)
    }

    @Test fun fallbackCannotSendLocallyPreparedToolsToRemoteTarget() = runTest {
        val first = MockStreamProvider(emptyList(), AiProviderException(AiErrorType.GENERATION_FAILED, "failed"))
        val next = MockStreamProvider(listOf(AiStreamEvent.Completed(AiResponse("success", providerId = "remote"))),
            isLocal = false, id = "remote")
        val localTarget = createTarget(first).let { it.copy(model = it.model.copy(executionLocation = AiExecutionLocation.ON_DEVICE)) }
        val remoteTarget = createTarget(next).let { it.copy(model = it.model.copy(executionLocation = AiExecutionLocation.REMOTE)) }
        lateinit var fallbackWorkload: com.halo.sdk.provider.AiWorkloadSpec
        val router = object : com.halo.sdk.provider.AiProviderRouter {
            override val selectedProviderId = MutableStateFlow<String?>(first.id)
            override val selectedModelId = MutableStateFlow<String?>(localTarget.modelId)
            override fun selectProvider(id: String) = Unit
            override fun selectModel(modelId: String?) = Unit
            override fun getAllProviders() = listOf(first, next)
            override suspend fun getEligibleProvider(request: AiRequest) = first
            override suspend fun resolveExecutionTarget(request: AiRequest, workload: com.halo.sdk.provider.AiWorkloadSpec) = localTarget
            override suspend fun resolveFallbackExecutionTarget(request: AiRequest, workload: com.halo.sdk.provider.AiWorkloadSpec, failedProviderId: String): AiExecutionTarget {
                fallbackWorkload = workload
                return remoteTarget
            }
            override suspend fun execute(request: AiRequest, context: AiContext) = first.generate(request, context)
            override fun start() = Unit
            override fun stop() = Unit
        }
        val executor = DefaultProviderTurnExecutor(FakeExecutorEventBus(), providerRouter = router)
        val context = AiContext.EMPTY.copy(availableTools = listOf(ToolDefinition("fixture", "fixture", "local schema")))
        val goal = com.halo.sdk.provider.AiWorkloadSpec(tools = com.halo.sdk.provider.AiFeatureRequirement.REQUIRED)
        val failed = runCatching { executor.execute(localTarget, AiRequest(text = "read", toolUseMode = ToolUseMode.REQUIRED),
            context, "local", InteractionId("local-tool"), goal) }.exceptionOrNull()
        assertTrue(failed is AiProviderException)
        assertEquals(false, fallbackWorkload.allowRemote)
        assertTrue(next.requests.isEmpty())

        val direct = executor.execute(localTarget, AiRequest(text = "hello", toolUseMode = ToolUseMode.NONE),
            AiContext.EMPTY, "text", InteractionId("local-text"), goal.copy(tools = com.halo.sdk.provider.AiFeatureRequirement.NOT_NEEDED))
        assertTrue(direct is ProviderTurnResult.Response)
        assertEquals(1, next.requests.size)
    }

    @Test fun localObservationsCarryTimingAndLifecycleWithoutContent() = runTest {
        val observations = mutableListOf<com.halo.runtime.cognition.context.LocalInferenceObservation>()
        val provider = MockStreamProvider(listOf(AiStreamEvent.Completed(AiResponse(
            text = "private answer", providerId = "mock.provider", modelId = "mock-model",
            executionBackend = "CPU", coldStart = true,
            metrics = com.halo.sdk.provider.AiGenerationMetrics(100, 300, 1000, 20, 5)))))
        val executor = DefaultProviderTurnExecutor(FakeExecutorEventBus(), observationSink =
            com.halo.runtime.cognition.context.LocalInferenceObservationSink { observations += it })
        executor.execute(createTarget(provider), AiRequest(text = "private request"), AiContext.EMPTY, "request", InteractionId("local"))
        val observation = observations.single()
        assertEquals(200L, observation.ttftMs)
        assertEquals(900L, observation.totalMs)
        assertEquals("CPU", observation.backend)
        assertEquals(true, observation.coldStart)
        assertTrue(observation.success)
        assertTrue(!observation.toString().contains("private"))
    }

    @Test fun optionalObservationFailureCannotRetrySuccessfulGeneration() = runTest {
        val provider = MockStreamProvider(listOf(AiStreamEvent.Completed(AiResponse(text = "ok", providerId = "mock.provider"))))
        val executor = DefaultProviderTurnExecutor(FakeExecutorEventBus(), observationSink =
            com.halo.runtime.cognition.context.LocalInferenceObservationSink { error("sink unavailable") })
        assertTrue(executor.execute(createTarget(provider), AiRequest(text = "hello"), AiContext.EMPTY, "request", InteractionId("local")) is ProviderTurnResult.Response)
    }


    private fun createTarget(provider: AiInferenceProvider, capabilities: Set<AiCapability> = setOf(AiCapability.TEXT, AiCapability.STREAMING, AiCapability.TOOLS)): AiExecutionTarget {
        val model = AiModel(
            id = "mock-model",
            displayName = "Mock Model",
            providerId = provider.id,
            inputCapabilities = setOf(AiCapability.TEXT),
            contextLength = 4096,
            supportsStreaming = true,
            supportsTools = true
        )
        return AiExecutionTarget(provider = provider, model = model, providerCapabilities = capabilities, effectiveCapabilities = capabilities)
    }

    @Test
    fun `streaming turn emits tokens and completes successfully`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val provider = MockStreamProvider(
            eventsToEmit = listOf(
                AiStreamEvent.Started,
                AiStreamEvent.Token("Hello"),
                AiStreamEvent.Token(" World"),
                AiStreamEvent.Completed(AiResponse(text = "Hello World", providerId = "mock.provider", finishReason = "stop"))
            )
        )
        val executor = DefaultProviderTurnExecutor(eventBus)
        val target = createTarget(provider)

        val result = executor.execute(
            target = target,
            request = AiRequest(text = "hi"),
            context = AiContext.EMPTY,
            requestId = "req-1",
            interactionId = InteractionId("interaction-1")
        )

        assertTrue(result is ProviderTurnResult.Response)
        val response = (result as ProviderTurnResult.Response).response
        assertEquals("Hello World", response.text)
        assertEquals("stop", response.finishReason)
    }

    @Test
    fun `streamed visible text survives an empty completion payload`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val provider = MockStreamProvider(eventsToEmit = listOf(
            AiStreamEvent.Started,
            AiStreamEvent.Token("Ready"),
            AiStreamEvent.Token(" to help."),
            AiStreamEvent.Completed(AiResponse(text = "", providerId = "mock.provider", finishReason = "stop"))
        ))
        val executor = DefaultProviderTurnExecutor(eventBus)
        val result = executor.execute(
            createTarget(provider), AiRequest(text = "hello"),
            AiContext.EMPTY, "stream-blank-final", InteractionId("turn-blank-final")
        ) as ProviderTurnResult.Response
        assertEquals("Ready to help.", result.response.text)
        assertEquals(1, provider.requests.size)
    }

    @Test
    fun `streaming turn failing mid stream throws error`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val provider = MockStreamProvider(
            eventsToEmit = emptyList(),
            shouldThrow = IOException("Connection dropped")
        )
        val executor = DefaultProviderTurnExecutor(eventBus)
        val target = createTarget(provider)

        var errorCount = 0
        try {
            executor.execute(
                target = target,
                request = AiRequest(text = "hi"),
                context = AiContext.EMPTY,
                requestId = "req-1",
                interactionId = InteractionId("interaction-1")
            )
        } catch (e: Exception) {
            errorCount++
            assertTrue(e is IOException)
        }
        assertEquals(1, errorCount)
    }

    @Test
    fun `cancellation propagates as cancellation`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val provider = MockStreamProvider(
            eventsToEmit = emptyList(),
            shouldThrow = CancellationException("Turn cancelled")
        )
        val executor = DefaultProviderTurnExecutor(eventBus)
        val target = createTarget(provider)

        var cancelled = false
        try {
            executor.execute(
                target = target,
                request = AiRequest(text = "hi"),
                context = AiContext.EMPTY,
                requestId = "req-1",
                interactionId = InteractionId("interaction-1")
            )
        } catch (e: CancellationException) {
            cancelled = true
        }
        assertTrue(cancelled)
    }

    @Test
    fun `tool calls in completion response are returned in turn result`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val toolCall = ToolCall(id = "call-1", functionName = "my_tool", arguments = mapOf("key" to "value"))
        val provider = MockStreamProvider(
            eventsToEmit = listOf(
                AiStreamEvent.Started,
                AiStreamEvent.Completed(AiResponse(text = "", toolCalls = listOf(toolCall), providerId = "mock.provider", finishReason = "tool_calls"))
            )
        )
        val executor = DefaultProviderTurnExecutor(eventBus)
        val target = createTarget(provider)

        val result = executor.execute(
            target = target,
            request = AiRequest(text = "hi"),
            context = AiContext.EMPTY,
            requestId = "req-1",
            interactionId = InteractionId("interaction-1")
        )

        assertTrue(result is ProviderTurnResult.Response)
        val response = (result as ProviderTurnResult.Response).response
        assertEquals(1, response.toolCalls.size)
        assertEquals("my_tool", response.toolCalls[0].functionName)
    }

    @Test
    fun `truncated streamed tool batch is rejected even when the first call parses`() = runTest {
        val provider = MockStreamProvider(listOf(
            AiStreamEvent.ToolCallDelta(0, "my_tool", "{}", "call-1"),
            AiStreamEvent.Completed(AiResponse("", finishReason = "length", providerId = "mock.provider")),
        ), isLocal = false)
        val bus = FakeExecutorEventBus()
        val executor = DefaultProviderTurnExecutor(bus)
        val failure = runCatching {
            executor.execute(createTarget(provider), AiRequest(text = "do both actions"),
                AiContext(availableTools = listOf(ToolDefinition("my_tool", "my_tool", "description"))),
                "cut-off", InteractionId("cut-off"))
        }.exceptionOrNull()
        assertEquals(AiErrorType.INVALID_RESPONSE, (failure as? AiProviderException)?.type)
        assertTrue(bus.published.none { it is com.halo.sdk.runtime.RemoteProviderAnswerEvent })
        assertEquals(1, provider.requests.size)
    }

    @Test
    fun `local and cloud generation reject incomplete action results and preserve plain text`() = runTest {
        val call = ToolCall("call-1", "my_tool", emptyMap())
        val executor = DefaultProviderTurnExecutor(FakeExecutorEventBus())
        for (local in listOf(true, false)) {
            suspend fun generate(response: AiResponse): ProviderTurnResult {
                val provider = MockStreamProvider(listOf(AiStreamEvent.Completed(response)), isLocal = local)
                return executor.execute(
                    createTarget(provider, setOf(AiCapability.TEXT, AiCapability.TOOLS)),
                    AiRequest(text = "test"), AiContext.EMPTY, "request", InteractionId("tool-batch"),
                )
            }

            val text = AiResponse("Partial answer", finishReason = "MAX_TOKENS", providerId = "mock.provider")
            val result = generate(text) as ProviderTurnResult.Response
            assertEquals(text.text, result.response.text)
            for (invalid in listOf(
                text.copy(toolCalls = listOf(call)),
                text.copy(toolCalls = listOf(call), finishReason = "incomplete"),
                text.copy(finishReason = "tool_calls"),
                text.copy(finishReason = "tool_use"),
            )) {
                val failure = runCatching { generate(invalid) }.exceptionOrNull()
                assertEquals(AiErrorType.INVALID_RESPONSE, (failure as? AiProviderException)?.type)
            }
        }
    }

    @Test
    fun `model without effective tool support cannot return a provider level tool call`() = runTest {
        val response = AiResponse("", listOf(ToolCall("call-1", "my_tool", emptyMap())),
            finishReason = "tool_calls", providerId = "mock.provider")
        val provider = MockStreamProvider(listOf(AiStreamEvent.Completed(response)))
        val target = createTarget(provider).copy(effectiveCapabilities = setOf(AiCapability.TEXT, AiCapability.STREAMING))
        val failure = runCatching {
            DefaultProviderTurnExecutor(FakeExecutorEventBus()).execute(
                target, AiRequest(text = "hello"), AiContext.EMPTY, "request", InteractionId("text-model"),
            )
        }.exceptionOrNull()
        assertEquals(AiErrorType.INVALID_RESPONSE, (failure as? AiProviderException)?.type)
    }

    @Test
    fun `direct response retries once on RETRY_IMMEDIATELY without partial output and succeeds`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val retryableError = AiProviderException(
            type = AiErrorType.PROVIDER_UNAVAILABLE,
            message = "503 Service Unavailable",
            details = AiFailureDetails(
                httpStatus = 503,
                recoverability = Recoverability.RETRY_IMMEDIATELY
            )
        )
        val provider = AttemptCountingProvider(listOf(
            { _ -> emptyList<AiStreamEvent>() to retryableError },
            { _ -> listOf(
                AiStreamEvent.Started,
                AiStreamEvent.Token("Retry success"),
                AiStreamEvent.Completed(AiResponse(text = "Retry success", providerId = "counting.provider"))
            ) to null }
        ))
        val executor = DefaultProviderTurnExecutor(eventBus)
        val target = createTarget(provider)

        val result = executor.execute(
            target = target,
            request = AiRequest(text = "hi", toolUseMode = ToolUseMode.NONE),
            context = AiContext.EMPTY,
            requestId = "req-retry-1",
            interactionId = InteractionId("interaction-retry-1")
        )

        assertEquals(2, provider.attemptCount)
        assertTrue(result is ProviderTurnResult.Response)
        assertEquals("Retry success", (result as ProviderTurnResult.Response).response.text)
    }

    @Test
    fun `direct response does not retry on AUTHENTICATION_FAILED`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val authError = AiProviderException(
            type = AiErrorType.AUTHENTICATION_FAILED,
            message = "401 Unauthorized",
            details = AiFailureDetails(
                httpStatus = 401,
                recoverability = Recoverability.USER_ACTION_REQUIRED
            )
        )
        val provider = AttemptCountingProvider(listOf(
            { _ -> emptyList<AiStreamEvent>() to authError }
        ))
        val executor = DefaultProviderTurnExecutor(eventBus)
        val target = createTarget(provider)

        var thrown = false
        try {
            executor.execute(
                target = target,
                request = AiRequest(text = "hi", toolUseMode = ToolUseMode.NONE),
                context = AiContext.EMPTY,
                requestId = "req-auth-1",
                interactionId = InteractionId("interaction-auth-1")
            )
        } catch (e: AiProviderException) {
            thrown = true
            assertEquals(AiErrorType.AUTHENTICATION_FAILED, e.type)
        }

        assertTrue(thrown)
        assertEquals(1, provider.attemptCount)
    }

    @Test
    fun `direct response does not retry if token was emitted before error`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val streamError = AiProviderException(
            type = AiErrorType.PROVIDER_UNAVAILABLE,
            message = "Dropped mid-stream",
            details = AiFailureDetails(
                recoverability = Recoverability.RETRY_IMMEDIATELY
            )
        )
        val provider = AttemptCountingProvider(listOf(
            { _ -> listOf(
                AiStreamEvent.Started,
                AiStreamEvent.Token("Partial output...")
            ) to streamError }
        ))
        val executor = DefaultProviderTurnExecutor(eventBus)
        val target = createTarget(provider)

        var thrown = false
        try {
            executor.execute(
                target = target,
                request = AiRequest(text = "hi", toolUseMode = ToolUseMode.NONE),
                context = AiContext.EMPTY,
                requestId = "req-partial-1",
                interactionId = InteractionId("interaction-partial-1")
            )
        } catch (e: Exception) {
            thrown = true
            assertEquals("Partial output...", (e as AiProviderException).partialText)
            assertEquals(Recoverability.PERMANENT, e.details.recoverability)
        }

        assertTrue(thrown)
        assertEquals(1, provider.attemptCount)
    }

    @Test
    fun `agentic required mode does not retry same target on failure`() = runTest {
        val eventBus = FakeExecutorEventBus()
        val retryableError = AiProviderException(
            type = AiErrorType.PROVIDER_UNAVAILABLE,
            message = "503 Service Unavailable",
            details = AiFailureDetails(
                httpStatus = 503,
                recoverability = Recoverability.RETRY_IMMEDIATELY
            )
        )
        val provider = AttemptCountingProvider(listOf(
            { _ -> emptyList<AiStreamEvent>() to retryableError }
        ))
        val executor = DefaultProviderTurnExecutor(eventBus)
        val target = createTarget(provider)

        var thrown = false
        try {
            executor.execute(
                target = target,
                request = AiRequest(text = "do action", toolUseMode = ToolUseMode.REQUIRED),
                context = AiContext(availableTools = listOf(ToolDefinition("halo.echo", "halo.echo", "desc"))),
                requestId = "req-agentic-1",
                interactionId = InteractionId("interaction-agentic-1")
            )
        } catch (e: Exception) {
            thrown = true
        }

        assertTrue(thrown)
        assertEquals(1, provider.attemptCount)
    }
}

private class AttemptCountingProvider(
    private val attemptBehaviors: List<(Int) -> Pair<List<AiStreamEvent>, Throwable?>>
) : AiInferenceProvider {
    var attemptCount = 0
    override val id: String = "counting.provider"
    override val displayName: String = "Counting Provider"
    override val isLocal: Boolean = false
    override val status: StateFlow<ProviderStatus> = MutableStateFlow(ProviderStatus.READY)

    override suspend fun getStatus(): ProviderStatus = status.value
    override suspend fun getCapabilities(): Set<AiCapability> = setOf(AiCapability.TEXT, AiCapability.STREAMING)

    override suspend fun generate(request: AiRequest, context: AiContext): AiResponse =
        throw UnsupportedOperationException()

    override fun stream(request: AiRequest, context: AiContext): Flow<AiStreamEvent> = flow {
        attemptCount++
        val behaviorIndex = (attemptCount - 1).coerceAtMost(attemptBehaviors.size - 1)
        val (events, error) = attemptBehaviors[behaviorIndex](attemptCount)
        for (e in events) {
            emit(e)
        }
        if (error != null) throw error
    }

    override suspend fun listModels(): List<AiModel> = emptyList()
}
