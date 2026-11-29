package com.halo.runtime.cognition.turn

import com.halo.sdk.provider.remoteDispatchCategories
import kotlinx.coroutines.asContextElement

import com.halo.cognition.language.InteractionId
import com.halo.runtime.cognition.blackboard.toObservationOrigin
import com.halo.runtime.cognition.agent.AgentRunCoordinator
import com.halo.runtime.cognition.agent.AgentRunGuardRegistry
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.agent.AgentRunKind
import com.halo.runtime.cognition.agent.AgentRunState
import com.halo.runtime.cognition.agent.isTerminal
import com.halo.runtime.cognition.agent.AgentRunStore
import com.halo.runtime.cognition.agent.AgentStep
import com.halo.runtime.cognition.agent.AgentStepId
import com.halo.runtime.cognition.agent.RunGuardDecision
import com.halo.runtime.cognition.agent.RunGuardMessages
import com.halo.runtime.cognition.agent.ProviderTurnId
import com.halo.runtime.cognition.agent.ProviderToolCallRecord
import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer
import com.halo.runtime.cognition.agent.AgentRequest
import com.halo.runtime.cognition.agent.UNKNOWN_TOOL_OUTCOME_MESSAGE
import com.halo.runtime.cognition.agent.currentRunGuardStop
import com.halo.runtime.cognition.agent.recordedActionOutcome
import com.halo.runtime.cognition.agent.unverifiedRequiredAction
import com.halo.runtime.cognition.agent.recovery.AgentContinuationAssembler
import com.halo.runtime.cognition.tools.ToolExposureContext
import com.halo.runtime.cognition.tools.ToolExposureGate
import com.halo.runtime.cognition.tools.ToolExposurePlanner
import com.halo.runtime.cognition.tools.ToolExposureSet
import com.halo.runtime.cognition.tools.ToolLoopLimits
import com.halo.sdk.provider.CognitiveSessionState
import com.halo.sdk.provider.AIMessage
import com.halo.sdk.provider.AiCapability
import com.halo.sdk.provider.AiContext
import com.halo.sdk.provider.AiErrorType
import com.halo.sdk.provider.AiExecutionLocation
import com.halo.sdk.provider.AiProviderException
import com.halo.sdk.provider.AiResponse
import com.halo.sdk.provider.Role
import com.halo.sdk.provider.ProviderTurnKind
import com.halo.sdk.runtime.CognitiveRequestStarted
import com.halo.sdk.runtime.EventBus
import com.halo.sdk.runtime.SpeechOutputFallback
import com.halo.sdk.runtime.SpeechOutputTarget
import com.halo.sdk.runtime.SpeechInputRoute
import java.time.Instant
import java.util.UUID

class CognitiveTurnExecutor(
    private val preparer: CognitiveTurnPreparer,
    private val providerExecutor: ProviderTurnExecutor,
    private val toolExecutor: ToolTurnExecutor,
    private val agentRunCoordinator: AgentRunCoordinator?,
    private val agentRunStore: AgentRunStore?,
    private val eventBus: EventBus,
    /** AGENTIC-001: re-plans tool exposure between tool rounds. */
    private val toolExposurePlanner: ToolExposurePlanner? = null,
    private val toolExposureGate: ToolExposureGate? = null,
    private val limits: ToolLoopLimits = ToolLoopLimits(),
    /**
     * MINING-P1-001 bounded-run guard. Shared with [toolExecutor] through the registry so the
     * provider loop and the tool loop cannot disagree about how long this run has left.
     */
    private val runGuards: AgentRunGuardRegistry? = null,
    private val continuity: com.halo.runtime.cognition.continuity.InteractionContinuityCoordinator? = null,
    private val payloadStore: com.halo.runtime.cognition.context.ContentPayloadStore? = null,
) {
    private val workloadStages=com.halo.sdk.runtime.WorkloadPlanScheduler(eventSink={ eventBus.publish(it) })
    suspend fun interrupt(interactionId: InteractionId) {
        agentRunStore?.nonTerminalRuns()?.filter { it.interactionId == interactionId }?.forEach {
            agentRunCoordinator?.cancel(it.id, "Interaction interrupted")
        }
    }

    private fun newStepId() = AgentStepId(UUID.randomUUID().toString())

    private suspend fun executeProvider(
        target: com.halo.sdk.provider.AiExecutionTarget,
        request: com.halo.sdk.provider.AiRequest,
        context: AiContext,
        requestId: String,
        interactionId: InteractionId,
        workload: com.halo.sdk.provider.AiWorkloadSpec,
        runId: AgentRunId?,
        remoteDispatchRevision: Long?,
        requiredToolIds: Set<String>,
    ): ProviderTurnResult {
        val boundedContext = try {
            com.halo.runtime.cognition.context.CognitiveContextPlanner().fitProviderContext(
                (target.model.contextLength ?: 8192L).coerceIn(1, Int.MAX_VALUE.toLong()).toInt(),
                request, context, requiredToolIds)
        } catch (failure: Exception) {
            failProviderResponse(runId, failure)
        }
        val durable = runId?.let { agentRunStore?.get(it) }
        val kind = durable?.steps?.filterIsInstance<AgentStep.RunPrepared>()?.lastOrNull()?.kind ?: AgentRunKind.INTERACTIVE
        val guard = runId?.let { runGuards?.guardFor(it, interactionId, workload = workload,
            local = target.provider.isLocal && target.model.executionLocation == AiExecutionLocation.ON_DEVICE,
            hasImage = request.image?.isNotEmpty() == true && durable?.parentRunId == null && kind == AgentRunKind.INTERACTIVE) }
        if (durable?.parentRunId == null && kind == AgentRunKind.INTERACTIVE && target.model.executionLocation == AiExecutionLocation.REMOTE &&
            durable?.steps?.any { it is AgentStep.PlanCreated && it.steps.size >= 2 } == true) guard?.enablePlannedWorkflow()
        suspend fun stopped(stop: RunGuardDecision.Stop): ProviderTurnResult {
            agentRunCoordinator?.recordStep(guard!!.toJournalStep(stop))
            return ProviderTurnResult.Response(AiResponse(text = RunGuardMessages.userMessage(stop),
                providerId = target.providerId, modelId = target.modelId), target)
        }
        if (guard != null) {
            durable?.let(guard::synchronizeApprovalWait)
            if (durable?.parentRunId != null && durable.steps.count { it is AgentStep.ProviderTurnStarted } >
                com.halo.runtime.cognition.agent.AgentRunLimits.DELEGATED.maxToolRounds + 1) {
                return stopped(RunGuardDecision.Stop(com.halo.runtime.cognition.agent.RunGuardReason.TOO_MANY_TOOL_ROUNDS,
                    com.halo.runtime.cognition.agent.RunGuardEvidence(guard.currentToolRounds)))
            }
            val chars = (if (request.appendTextAsUserMessage) request.text.orEmpty().length.toLong() else 0) + boundedContext.conversation.sumOf { it.content.length.toLong() } +
                boundedContext.availableTools.sumOf { it.description.length.toLong() + it.parameters.toString().length }
            guard.tokens.noteEstimatedPrompt((chars + 3) / 4)
            (guard.beforeRound() as? RunGuardDecision.Stop)?.let { return stopped(it) }
        }
        suspend fun invokeProvider()=workloadStages.stage(interactionId.value,
            com.halo.sdk.runtime.WorkloadStageSpec("inference:$requestId",
                com.halo.sdk.provider.LocalWorkload.from(com.halo.sdk.provider.AiRoleRequirements.role(workload)).name,
                deadlineAfterMs=(request.localExecutionProfile?.timeoutMs ?: guard?.remainingMs ?: 300_000L).coerceIn(1,600_000))) { stage ->
            try {
                kotlinx.coroutines.withContext(com.halo.sdk.provider.RemoteDispatchContext.provenance.asContextElement(
                    com.halo.sdk.provider.RemoteDispatchProvenance(context.remoteDispatchCategories(request), remoteDispatchRevision ?: -1L)
                )) {
                    providerExecutor.execute(target, request, boundedContext, requestId, interactionId, workload).also { result ->
                        if (result is ProviderTurnResult.Response && result.response.toolCalls.isNotEmpty()) {
                            val earlierCalls = durable?.steps.orEmpty().filterIsInstance<AgentStep.ProviderTurnCompleted>()
                                .flatMap { it.toolCalls }.map { it.toolCallId }.toSet() +
                                context.conversation.flatMap { it.toolCalls }.map { it.id }
                            validateNewToolCallIdentities(result.response, earlierCalls)
                        }
                    }
                }
            }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (failure: Exception) {
                failProviderResponse(runId, failure)
            }
            finally { stage.observedExecution(target.providerId,target.modelId,
                (target.provider as? com.halo.sdk.provider.LocalInferenceExecutionReporting)?.localExecutionBackend(target.modelId)) }
        }
        val outcome = if (guard == null) invokeProvider()
        else {
            val result = kotlinx.coroutines.withTimeoutOrNull(guard.remainingMs.coerceAtLeast(1)) {
                invokeProvider()
            }
            if (result == null && target.model.executionLocation == com.halo.sdk.provider.AiExecutionLocation.ON_DEVICE &&
                runId?.let { agentRunStore?.get(it)?.steps?.filterIsInstance<AgentStep.RunPrepared>()?.lastOrNull()?.kind } == AgentRunKind.INTERACTIVE) {
                trace("LOCAL_INTERACTIVE_DEADLINE", listOf(
                    "model" to target.modelId,
                    "backend" to (target.provider as? com.halo.sdk.provider.LocalInferenceExecutionReporting)?.localExecutionBackend(target.modelId),
                    "reasoningMode" to request.reasoningMode,
                    "elapsedMs" to guard.elapsedMs,
                    "visibleFirstTokenObserved" to providerExecutor.visibleFirstTokenObserved(requestId),
                ))
            }
            result ?: return stopped(RunGuardDecision.Stop(com.halo.runtime.cognition.agent.RunGuardReason.DEADLINE_EXCEEDED,
                com.halo.runtime.cognition.agent.RunGuardEvidence(guard.currentToolRounds, elapsedMs = guard.elapsedMs)))
        }
        if (guard != null && outcome is ProviderTurnResult.Response) {
            guard.tokens.noteProviderReported(outcome.response.metrics?.inputTokens?.toLong(), outcome.response.metrics?.outputTokens?.toLong())
            val decision = guard.onGenerationDelta(outcome.response.text)
            guard.onGenerationCompleted()
            if (decision is RunGuardDecision.Stop) return stopped(decision)
        }
        if (outcome is ProviderTurnResult.Response && runId != null && agentRunStore?.get(runId)?.parentRunId != null && outcome.response.text.length > 2048) {
            val stored = payloadStore?.put(com.halo.runtime.cognition.context.PayloadOwner(
                com.halo.runtime.cognition.context.PayloadOwnerKind.AGENT_RUN, runId.value), outcome.response.text.toByteArray(),
                com.halo.runtime.cognition.context.PayloadClassification.CHILD_AGENT_RESULT,
                com.halo.runtime.cognition.context.ContextTrust.EXTERNAL_UNTRUSTED, "child:${runId.value}", remoteAllowed = workload.allowRemote)
            val ref = (stored as? com.halo.runtime.cognition.context.PayloadOutcome.Value)?.value
            return outcome.copy(response = outcome.response.copy(text = outcome.response.text.take(1800) +
                (ref?.let { "\nAdditional findings: payload=${it.id}; sha256=${it.sha256}; bytes=${it.byteCount}" }
                    ?: "\nAdditional findings omitted by payload policy."), payloadRefId = ref?.id))
        }
        return outcome
    }

    private fun trace(event: String, fields: List<Pair<String, Any?>>) {
        val rendered = fields.joinToString(" ") { (key, value) -> "$key=${value ?: "none"}" }
        println("[HALO_$event] $rendered")
    }

    private suspend fun failActiveRun(runId: AgentRunId?, failure: Exception) {
        val run = runId?.let { agentRunStore?.get(it) } ?: return
        if (!run.state.isTerminal) agentRunCoordinator?.fail(run.id,
            (failure as? AiProviderException)?.type?.name ?: "Halo request failed")
    }

    private suspend fun failProviderResponse(runId: AgentRunId?, failure: Exception): Nothing {
        if (failure is kotlinx.coroutines.CancellationException) throw failure
        failActiveRun(runId, failure)
        val run = runId?.let { agentRunStore?.get(it) }
        val outcome = run.recordedActionOutcome()
        if (outcome != null) throw ProviderResponseAfterToolsFailure(outcome, failure)
        throw failure
    }

    suspend fun execute(
        turn: CognitiveTurnRequest,
        onStateChanged: suspend (CognitiveSessionState) -> Unit = {}
    ): CognitiveResponseCommit {
        onStateChanged(CognitiveSessionState.PreparingContext)
        val prepared = try {
            workloadStages.stage(turn.interactionId.value,
                com.halo.sdk.runtime.WorkloadStageSpec("prepare:${turn.requestId}", "CONTEXT", deadlineAfterMs = 60_000)) {
                preparer.prepare(turn)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (turn.mode != CognitiveTurnMode.FRESH) failActiveRun(turn.runId, failure)
            throw failure
        }
        val turn = prepared.turn
        if (prepared.streamingSpeechEligible()) eventBus.publish(com.halo.sdk.runtime.StreamingSpeechPrepared(
            turn.requestId, turn.interactionId.value, com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
            com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback), turn.sourceCaptureId,
            remoteDataCategories = prepared.context.remoteDispatchCategories(prepared.providerRequest).map { it.name }.toSet(),
            remoteDispatchRevision = prepared.remoteDispatchRevision ?: -1L, conversationId = turn.conversationId))

        var activeRunId = turn.runId
        val createDurableRunIfNeeded = suspend {
            if (activeRunId == null && agentRunCoordinator != null) {
                val created = agentRunCoordinator.start(
                    AgentRequest(
                        interactionId = turn.interactionId,
                        text = turn.request.text.orEmpty(),
                        sourceCaptureId = turn.sourceCaptureId,
                        origin = turn.origin?.toObservationOrigin(),
                        speechOutputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                        speechOutputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                        conversationId = turn.conversationId,
                        responseDelivery = turn.responseDelivery,
                        kind = AgentRunKind.INTERACTIVE,
                        inputModality = turn.inputModality(),
                        inputRoute = turn.origin?.speechRoute.takeIf { turn.inputModality() == InteractionInputModality.VOICE },
                    )
                )
                activeRunId = created
                // This caller has admitted the fresh turn. Approval may pause its first tool;
                // a CREATED run must not bypass the coordinator's admission guard.
                agentRunCoordinator.transition(created, AgentRunState.EXECUTING)
                continuity?.attach(created)
            }
            activeRunId
        }

        createDurableRunIfNeeded()
        // Assembly precedes creation of a fresh root run. Record only after that
        // canonical owner exists; never guess a root from another active interaction.
        activeRunId?.let { runId ->
            if (prepared.usedWorkspaceReferences.isNotEmpty() || prepared.usedMemoryIds.isNotEmpty()) {
                val references = prepared.usedWorkspaceReferences.take(20)
                agentRunCoordinator?.recordStep(AgentStep.ContextUsed(
                    AgentStepId("context:${UUID.randomUUID()}"), runId, Instant.now(),
                    references.map { it.objectId }.distinct(), prepared.usedMemoryIds.take(12), references))
            }
        }
        onStateChanged(CognitiveSessionState.Reasoning(prepared.target.providerId, prepared.target.modelId))
        val turnId = ProviderTurnId(UUID.randomUUID().toString())

        var currentContext = prepared.context
        fun scopeDefinitions(tools: List<com.halo.sdk.provider.ToolDefinition>) =
            prepared.scopedReadToolIds?.let { ids -> tools.filter { it.name in ids } } ?: tools
        fun responseProvenance() = com.halo.sdk.provider.RemoteDispatchProvenance(
            currentContext.remoteDispatchCategories(prepared.providerRequest), prepared.remoteDispatchRevision ?: -1L)
        val currentRequest = if (turn.mode == CognitiveTurnMode.CONTINUE_AFTER_TOOL)
            prepared.providerRequest.copy(appendTextAsUserMessage = false,
                turnKind = ProviderTurnKind.TOOL_CONTINUATION, publishStreamingTokens = false)
        else prepared.providerRequest
        var currentTarget = prepared.target
        val recoveryRun = turn.runId?.let { agentRunStore?.get(it) }
        val pendingCalls = if (turn.mode == CognitiveTurnMode.CONTINUE_AFTER_TOOL && recoveryRun != null)
            AgentContinuationAssembler.pendingCalls(recoveryRun) else emptyList()
        val pendingResponse = recoveryRun?.steps?.filterIsInstance<AgentStep.ProviderTurnCompleted>()?.lastOrNull()
            ?.takeIf { pendingCalls.isNotEmpty() }
        val originalOffer = recoveryRun?.steps.orEmpty().filterIsInstance<AgentStep.ProviderTurnStarted>()
            .singleOrNull { it.turnId == pendingResponse?.turnId }?.exposedToolIds.orEmpty()

        return run {
            val durableRunId = createDurableRunIfNeeded()
            if (durableRunId != null && pendingResponse == null) {
                agentRunCoordinator?.recordStep(
                    AgentStep.ProviderTurnStarted(
                        id = newStepId(),
                        runId = durableRunId,
                        createdAt = Instant.now(),
                        turnId = turnId,
                        providerId = prepared.target.providerId,
                        modelId = prepared.target.modelId,
                        requestIdentity = ToolArgumentCanonicalizer.sha256Hex(
                            (currentRequest.text ?: "") + ":" + (currentRequest.image?.contentHashCode() ?: 0)
                        ),
                        exposedToolIds = currentContext.availableTools.map { it.name }.toSet(),
                        requiredCapabilities = prepared.requiredCapabilityIds,
                        contextRequirements = prepared.contextRequirementIds,
                        toolUseMode = prepared.workload.inference.toolUseMode.name,
                        workloadKind = prepared.workload.inference.kind.name,
                        requiredToolIds = prepared.requiredToolIds,
                        scopedReadToolIds = prepared.scopedReadToolIds,
                    )
                )
            }

            trace("PROVIDER_TURN_CONTEXT", listOf(
                "interactionId" to turn.interactionId.value,
                "runId" to durableRunId?.value,
                "round" to 0,
                "turnKind" to currentRequest.turnKind,
                "historyMessages" to currentContext.conversation.size,
                "historyRoles" to currentContext.conversation.joinToString(",") { it.role.name },
                "toolMessages" to currentContext.conversation.count { it.role == Role.TOOL },
                "exposedToolCount" to currentContext.availableTools.size,
                "outgoingUserChars" to if (currentRequest.appendTextAsUserMessage) currentRequest.text.orEmpty().length else 0,
                "continuation" to (currentRequest.turnKind == ProviderTurnKind.TOOL_CONTINUATION),
            ))
            val outcome = if (pendingResponse != null) {
                val recovered = AiResponse(
                    text = pendingResponse.assistantText, providerId = currentTarget.providerId, modelId = currentTarget.modelId,
                    toolCalls = pendingResponse.toolCalls.map { call ->
                        com.halo.sdk.provider.ToolCall(call.toolCallId, call.toolName,
                            ToolArgumentCanonicalizer.parseToArgumentsMap(call.argumentsJson).mapValues { it.value ?: "" },
                            call.providerMetadata)
                    },
                )
                val earlierCalls = recoveryRun?.steps.orEmpty().filterIsInstance<AgentStep.ProviderTurnCompleted>()
                    .filter { it.turnId != pendingResponse.turnId }.flatMap { it.toolCalls }.map { it.toolCallId }.toSet()
                try {
                    validateNewToolCallIdentities(recovered, earlierCalls)
                } catch (failure: AiProviderException) {
                    failActiveRun(durableRunId, failure)
                    throw failure
                }
                ProviderTurnResult.Response(recovered, currentTarget)
            } else executeProvider(
                target = prepared.target,
                request = currentRequest,
                context = currentContext,
                requestId = turn.requestId,
                interactionId = turn.interactionId,
                workload = prepared.workload.inference,
                runId = durableRunId,
                remoteDispatchRevision = prepared.remoteDispatchRevision,
                requiredToolIds = prepared.requiredToolIds,
            )

            var initialResponse = when (outcome) {
                is ProviderTurnResult.HandoffStarted -> {
                    return CognitiveResponseCommit(
                        remoteProvenance = responseProvenance(),
                        runId = durableRunId,
                        interactionId = turn.interactionId,
                        requestId = turn.requestId,
                        userText = turn.request.text.orEmpty(),
                        response = AiResponse(text = "HANDOFF_STARTED", providerId = outcome.providerId, modelId = outcome.modelId),
                        responseDelivery = turn.responseDelivery,
                        outputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                        outputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                        sourceCaptureId = turn.sourceCaptureId,
                        metadata = turn.metadata,
                        conversationId = turn.conversationId,
                    )
                }
                is ProviderTurnResult.Response -> {
                    currentTarget = outcome.target ?: currentTarget
                    outcome.response
                }
            }

            if (durableRunId != null && pendingResponse == null) {
                agentRunCoordinator?.recordStep(
                    AgentStep.ProviderTurnCompleted(
                        id = newStepId(),
                        runId = durableRunId,
                        createdAt = Instant.now(),
                        turnId = turnId,
                        assistantText = initialResponse.text,
                        toolCalls = initialResponse.toolCalls.map {
                            ProviderToolCallRecord(it.id, it.functionName, ToolArgumentCanonicalizer.canonicalize(com.halo.runtime.cognition.tools.journalToolArguments(it)), it.providerMetadata)
                        },
                        finishReason = initialResponse.finishReason ?: "stop", payloadRefId = initialResponse.payloadRefId
                    )
                )
            }

            if (prepared.workload.inference.toolUseMode == com.halo.sdk.provider.ToolUseMode.NONE && initialResponse.toolCalls.isNotEmpty())
                failProviderResponse(durableRunId, AiProviderException(AiErrorType.INVALID_RESPONSE, "Tools are disabled for this turn"))
            if (initialResponse.toolCalls.isEmpty()) {
                initialResponse = withRequiredActionEvidence(initialResponse, prepared, durableRunId)
                if (durableRunId != null) {
                    agentRunCoordinator?.recordStep(
                        AgentStep.ResponseProduced(
                            id = newStepId(),
                            runId = durableRunId,
                            createdAt = Instant.now(),
                            responseId = turn.requestId,
                            text = initialResponse.text, payloadRefId = initialResponse.payloadRefId,
                        )
                    )
                }
                return CognitiveResponseCommit(
                    remoteProvenance = responseProvenance(),
                    runId = durableRunId,
                    interactionId = turn.interactionId,
                    requestId = turn.requestId,
                    userText = turn.request.text.orEmpty(),
                    response = initialResponse,
                    responseDelivery = turn.responseDelivery,
                    outputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                    outputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                    sourceCaptureId = turn.sourceCaptureId,
                    metadata = turn.metadata,
                    conversationId = turn.conversationId,
                )
            }

            trace("ACTION_ROUTE", listOf(
                "interactionId" to turn.interactionId.value,
                "intent" to "UNCLASSIFIED_OR_COMPOSITE",
                "owner" to "AGENTIC",
                "executor" to "ToolTurnExecutor",
            ))

            // Loop over tool calls if present
            if (currentRequest.appendTextAsUserMessage && !currentRequest.text.isNullOrBlank()) {
                currentContext = currentContext.copy(conversation = currentContext.conversation + AIMessage(Role.USER, currentRequest.text.orEmpty()))
            }
            var response = initialResponse
            var stoppedOnUnknownOutcome = false
            val workspaceReadAllowed = turn.policy.includeWorkspace
            var round = 0

            /*
             * AGENTIC-001 exposure carries across rounds. A tool discovered (or a skill
             * loaded) in round N is what round N+1 receives, and the model can never
             * execute a tool that was not exposed to it.
             */
            var exposure: ToolExposureSet = prepared.toolExposure ?: ToolExposureSet()
            if (pendingResponse != null && toolExposurePlanner != null && turn.delegatedInput == null) {
                // Resume prepares bootstrap schemas afresh. Recover only unresolved declarations
                // actually offered for the original provider turn, through today's normal gates.
                val pendingIds = pendingCalls.map { it.toolName }.filter { it in originalOffer }
                val exposureContext = ToolExposureContext(
                    enabledSkillIds = toolExposurePlanner.enabledSkillIds(),
                    policy = turn.policy,
                    mode = prepared.toolExposureMode,
                    isLocalTarget = currentTarget.model.executionLocation == AiExecutionLocation.ON_DEVICE,
                )
                exposure = toolExposurePlanner.expand(exposure, pendingIds, toolExposureGate,
                    exposureContext, prepared.localToolPolicy)
                currentContext = currentContext.copy(availableTools = scopeDefinitions(toolExposurePlanner.effectiveDefinitions(
                    exposure, localPolicy = prepared.localToolPolicy, gate = toolExposureGate,
                    exposureContext = exposureContext)))
            }
            trace(
                "TOOL_EXPOSURE_INITIAL",
                listOf(
                    "interactionId" to turn.interactionId.value,
                    "provider" to prepared.target.providerId,
                    "model" to prepared.target.modelId,
                    "protocol" to prepared.toolProtocol,
                    "tools" to prepared.context.availableTools.joinToString(",") { it.name },
                    "count" to prepared.context.availableTools.size,
                ),
            )

            while (response.toolCalls.isNotEmpty()) {
                round++
                /*
                 * MINING-P1-001: the run-level ceiling is consulted before each round. A guard stop
                 * here ends the run with recovery copy rather than a bare "failure".
                 */
                if (durableRunId != null && runGuards != null) {
                    val guard = runGuards.guardFor(durableRunId, turn.interactionId)
                    agentRunStore?.get(durableRunId)?.let(guard::synchronizeApprovalWait)
                    val decision = guard.beforeRound()
                    if (decision is RunGuardDecision.Stop) {
                        agentRunCoordinator?.recordStep(guard.toJournalStep(decision))
                        trace(
                            "AGENT_RUN_GUARD",
                            listOf(
                                "interactionId" to turn.interactionId.value,
                                "runId" to durableRunId.value,
                                "round" to round,
                                "reason" to decision.reason.name,
                                "evidence" to decision.evidence.summary,
                            ),
                        )
                        return CognitiveResponseCommit(
                            remoteProvenance = responseProvenance(),
                            runId = durableRunId,
                            interactionId = turn.interactionId,
                            requestId = turn.requestId,
                            userText = turn.request.text.orEmpty(),
                            response = AiResponse(
                                text = RunGuardMessages.userMessage(decision),
                                providerId = currentTarget.providerId,
                                modelId = currentTarget.modelId,
                            ),
                            responseDelivery = turn.responseDelivery,
                            outputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                            outputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                            sourceCaptureId = turn.sourceCaptureId,
                            metadata = turn.metadata,
                            conversationId = turn.conversationId,
                        )
                    }
                }
                val plannedCloudWorkflow = currentTarget.model.executionLocation == AiExecutionLocation.REMOTE &&
                    durableRunId?.let { agentRunStore?.get(it) }?.let { run -> run.parentRunId == null &&
                        (run.steps.filterIsInstance<AgentStep.RunPrepared>().lastOrNull()?.kind ?: AgentRunKind.INTERACTIVE) == AgentRunKind.INTERACTIVE &&
                        run.steps.any { it is AgentStep.PlanCreated && it.steps.size >= 2 } } == true
                val roundLimit = if (plannedCloudWorkflow && limits == ToolLoopLimits.DEFAULT)
                    com.halo.runtime.cognition.agent.AgentRunLimits.PLANNED_WORKFLOW.maxToolRounds else limits.maxToolRounds
                if (round > roundLimit) {
                    trace(
                        "AGENT_COMPLETED",
                        listOf(
                            "interactionId" to turn.interactionId.value,
                            "rounds" to round,
                            "outcome" to "max_tool_rounds_reached",
                        ),
                    )
                    response = response.copy(
                        text = response.text.ifBlank {
                            "I stopped after $roundLimit tool steps to avoid going in circles. " +
                                "Here is what I have so far."
                        },
                        toolCalls = emptyList(),
                        finishReason = "tool_round_limit",
                    )
                    break
                }

                val durableRun = createDurableRunIfNeeded()
                val offered = currentContext.availableTools.map { it.name }.toSet()
                val exposedToolIds = if (pendingResponse != null && round == 1) offered.intersect(originalOffer) else offered
                durableRun?.let { id -> agentRunStore?.get(id)?.let { run ->
                    agentRunStore.update(run.copy(pinnedProviderId = currentTarget.providerId,
                        pinnedModelId = currentTarget.modelId, pinnedTargetLocal = currentTarget.model.executionLocation == com.halo.sdk.provider.AiExecutionLocation.ON_DEVICE))
                } }
                val toolCalls = response.toolCalls.map { call ->
                    if (call.functionName == "halo_set_alarm" &&
                        (call.arguments["timeExpression"] as? String).isNullOrBlank() &&
                        !turn.request.text.isNullOrBlank()
                    ) {
                        // Preserve the user's temporal expression when a model discovered the
                        // alarm schema but omitted the required argument on its next turn.
                        call.copy(arguments = call.arguments + ("timeExpression" to turn.request.text.orEmpty()))
                    } else call
                }
                val toolProvenance = com.halo.sdk.provider.RemoteDispatchProvenance(
                    currentContext.remoteDispatchCategories(prepared.providerRequest), prepared.remoteDispatchRevision ?: -1L)
                val planner = toolExposurePlanner.takeIf { turn.delegatedInput == null }
                fun exposureContext() = ToolExposureContext(
                    enabledSkillIds = planner?.enabledSkillIds().orEmpty(),
                    policy = turn.policy,
                    mode = prepared.toolExposureMode,
                    isLocalTarget = currentTarget.model.executionLocation == AiExecutionLocation.ON_DEVICE,
                )
                val discoveryScope = planner?.discoveryScope(toolExposureGate, exposureContext(), prepared.localToolPolicy)
                val toolContext = com.halo.sdk.provider.RemoteDispatchContext.provenance.asContextElement(toolProvenance)
                val toolResult = kotlinx.coroutines.withContext(
                    if (discoveryScope != null) toolContext + discoveryScope else toolContext
                ) { toolExecutor.execute(
                    runId = durableRun,
                    interactionId = turn.interactionId,
                    requestId = turn.requestId,
                    toolCalls = toolCalls,
                    workspaceReadAllowed = workspaceReadAllowed,
                    exposedToolIds = exposedToolIds,
                ) }

                when (toolResult) {
                    is ToolTurnResult.WaitingForInput -> {
                        return CognitiveResponseCommit(
                            remoteProvenance = responseProvenance(),
                            runId = durableRun,
                            interactionId = turn.interactionId,
                            requestId = turn.requestId,
                            userText = turn.request.text.orEmpty(),
                            response = AiResponse(text = "Waiting for approval", providerId = currentTarget.providerId, modelId = currentTarget.modelId),
                            responseDelivery = turn.responseDelivery,
                            outputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                            outputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                            sourceCaptureId = turn.sourceCaptureId,
                            metadata = turn.metadata,
                            conversationId = turn.conversationId,
                            terminal = false,
                        )
                    }
                    is ToolTurnResult.WaitingForResource -> {
                        return CognitiveResponseCommit(
                            remoteProvenance = responseProvenance(),
                            runId = durableRun,
                            interactionId = turn.interactionId,
                            requestId = turn.requestId,
                            userText = turn.request.text.orEmpty(),
                            response = AiResponse(text = "Resource busy", providerId = currentTarget.providerId, modelId = currentTarget.modelId),
                            responseDelivery = turn.responseDelivery,
                            outputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                            outputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                            sourceCaptureId = turn.sourceCaptureId,
                            metadata = turn.metadata,
                            conversationId = turn.conversationId,
                            terminal = false,
                        )
                    }
                    is ToolTurnResult.WaitingForCapability -> {
                        return CognitiveResponseCommit(
                            remoteProvenance = responseProvenance(),
                            runId = durableRun,
                            interactionId = turn.interactionId,
                            requestId = turn.requestId,
                            userText = turn.request.text.orEmpty(),
                            response = AiResponse(text = "Capability missing", providerId = currentTarget.providerId, modelId = currentTarget.modelId),
                            responseDelivery = turn.responseDelivery,
                            outputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                            outputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                            sourceCaptureId = turn.sourceCaptureId,
                            metadata = turn.metadata,
                            conversationId = turn.conversationId,
                            terminal = false,
                        )
                    }
                    is ToolTurnResult.RunStopped -> {
                        // The durable RunGuardTriggered step was journaled by the tool executor.
                        trace(
                            "AGENT_COMPLETED",
                            listOf(
                                "interactionId" to turn.interactionId.value,
                                "runId" to durableRun?.value,
                                "rounds" to round,
                                "outcome" to "guard_stop",
                                "reason" to toolResult.reason.name,
                            ),
                        )
                        return CognitiveResponseCommit(
                            remoteProvenance = responseProvenance(),
                            runId = durableRun,
                            interactionId = turn.interactionId,
                            requestId = turn.requestId,
                            userText = turn.request.text.orEmpty(),
                            response = AiResponse(
                                text = toolResult.message,
                                providerId = currentTarget.providerId,
                                modelId = currentTarget.modelId,
                            ),
                            responseDelivery = turn.responseDelivery,
                            outputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                            outputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                            sourceCaptureId = turn.sourceCaptureId,
                            metadata = turn.metadata,
                            conversationId = turn.conversationId,
                        )
                    }

                    is ToolTurnResult.Completed -> {
                        if (toolResult.hasUnconfirmedAction) {
                            stoppedOnUnknownOutcome = true
                            response = AiResponse(text = UNKNOWN_TOOL_OUTCOME_MESSAGE,
                                providerId = currentTarget.providerId, modelId = currentTarget.modelId,
                                finishReason = UNVERIFIED_TOOL_RESULT)
                            break
                        }
                        currentContext = continueToolConversation(currentContext, response, toolResult.toolMessages)

                        /*
                         * Re-plan exposure from what the tools actually declared, then
                         * rebuild the provider-visible schemas. Without this step a
                         * successful halo_discover_tools or halo_use_skill would only be
                         * guidance the next request never sees.
                         */
                        if (planner != null) {
                            val exposureContext = exposureContext()
                            var expanded = planner.expand(
                                current = exposure,
                                requestedIds = toolResult.exposureToolNames,
                                gate = toolExposureGate,
                                exposureContext = exposureContext,
                                localPolicy = prepared.localToolPolicy,
                            )
                            val payloadAvailable = durableRun?.let { id -> agentRunStore?.get(id)?.steps
                                ?.filterIsInstance<AgentStep.ToolOutcomeRecorded>()?.any { step ->
                                    step.payloadRefId != null && response.toolCalls.any { it.id == step.toolCallId }
                                } } == true
                            if (payloadAvailable) expanded = planner.expand(expanded, listOf("halo_read_payload"),
                                toolExposureGate, exposureContext, prepared.localToolPolicy)
                            val previousOrder = exposure.effective.toList()
                            exposure = expanded
                            if (exposure.effective.toList() != previousOrder) {
                                trace(
                                    "TOOL_EXPOSURE_EXPANDED",
                                    listOf(
                                        "interactionId" to turn.interactionId.value,
                                        "tools" to exposure.effective.joinToString(",") { it.value },
                                        "count" to exposure.effective.size,
                                    ),
                                )
                            }

                            val plannedDefinitions = scopeDefinitions(planner.effectiveDefinitions(
                                exposure = exposure,
                                localPolicy = prepared.localToolPolicy,
                                gate = toolExposureGate,
                                exposureContext = exposureContext,
                            ))
                            currentContext = currentContext.copy(availableTools = plannedDefinitions)
                            trace(
                                "PROVIDER_TURN_TOOLS",
                                listOf(
                                    "interactionId" to turn.interactionId.value,
                                    "round" to round,
                                    "protocol" to prepared.toolProtocol,
                                    "tools" to plannedDefinitions.joinToString(",") { it.name },
                                    "count" to plannedDefinitions.size,
                                ),
                            )
                        }

                        val roundTurnId = ProviderTurnId(UUID.randomUUID().toString())
                        val roundRequestId = UUID.randomUUID().toString()
                        eventBus.publish(CognitiveRequestStarted(requestId = roundRequestId, interactionId = turn.interactionId.value))

                        if (durableRun != null) {
                            agentRunCoordinator?.recordStep(
                                AgentStep.ProviderTurnStarted(
                                    id = newStepId(),
                                    runId = durableRun,
                                    createdAt = Instant.now(),
                                    turnId = roundTurnId,
                                    providerId = currentTarget.providerId,
                                    modelId = currentTarget.modelId,
                                    requestIdentity = ToolArgumentCanonicalizer.sha256Hex(
                                        (currentRequest.text ?: "") + ":" + (currentRequest.image?.contentHashCode() ?: 0)
                                    ),
                                    exposedToolIds = currentContext.availableTools.map { it.name }.toSet(),
                                    requiredCapabilities = prepared.requiredCapabilityIds,
                                    contextRequirements = prepared.contextRequirementIds,
                                    toolUseMode = prepared.workload.inference.toolUseMode.name,
                                    workloadKind = prepared.workload.inference.kind.name,
                                    requiredToolIds = prepared.requiredToolIds,
                                    scopedReadToolIds = prepared.scopedReadToolIds,
                                )
                            )
                        }

                        trace("PROVIDER_TURN_CONTEXT", listOf(
                            "interactionId" to turn.interactionId.value,
                            "runId" to durableRun?.value,
                            "round" to round,
                            "turnKind" to ProviderTurnKind.TOOL_CONTINUATION,
                            "historyMessages" to currentContext.conversation.size,
                            "historyRoles" to currentContext.conversation.joinToString(",") { it.role.name },
                            "toolMessages" to currentContext.conversation.count { it.role == Role.TOOL },
                            "exposedToolCount" to currentContext.availableTools.size,
                            "outgoingUserChars" to 0,
                            "continuation" to true,
                        ))
                        val roundOutcome = executeProvider(
                            target = currentTarget,
                            request = currentRequest.copy(
                                modelId = currentTarget.modelId,
                                appendTextAsUserMessage = false,
                                turnKind = ProviderTurnKind.TOOL_CONTINUATION,
                                publishStreamingTokens = false,
                            ),
                            context = currentContext,
                            requestId = roundRequestId,
                            interactionId = turn.interactionId,
                            workload = prepared.workload.inference,
                            runId = durableRun,
                            remoteDispatchRevision = prepared.remoteDispatchRevision,
                            requiredToolIds = prepared.requiredToolIds,
                        )

                        response = when (roundOutcome) {
                            is ProviderTurnResult.Response -> {
                                currentTarget = roundOutcome.target ?: currentTarget
                                roundOutcome.response
                            }
                            is ProviderTurnResult.HandoffStarted -> throw AiProviderException(
                                AiErrorType.INVALID_RESPONSE,
                                "Handoff started during tool loop"
                            )
                        }

                        if (durableRun != null) {
                            agentRunCoordinator?.recordStep(
                                AgentStep.ProviderTurnCompleted(
                                    id = newStepId(),
                                    runId = durableRun,
                                    createdAt = Instant.now(),
                                    turnId = roundTurnId,
                                    assistantText = response.text,
                                    toolCalls = response.toolCalls.map {
                                        ProviderToolCallRecord(it.id, it.functionName, ToolArgumentCanonicalizer.canonicalize(com.halo.runtime.cognition.tools.journalToolArguments(it)), it.providerMetadata)
                                    },
                                    finishReason = response.finishReason ?: "stop", payloadRefId = response.payloadRefId
                                )
                            )
                        }
                    }
                }
            }

            val durableRun = createDurableRunIfNeeded()
            if (!stoppedOnUnknownOutcome) response = withRequiredActionEvidence(response, prepared, durableRun)
            if (durableRun != null) {
                agentRunStore?.get(durableRun)?.let { run ->
                    com.halo.runtime.cognition.ui.UiWorkflowProjector.summary(run)?.let { summary ->
                        response = response.copy(text = summary, payloadRefId = null)
                    }
                }
                agentRunCoordinator?.recordStep(
                    AgentStep.ResponseProduced(
                        id = newStepId(),
                        runId = durableRun,
                        createdAt = Instant.now(),
                        responseId = turn.requestId,
                        text = response.text, payloadRefId = response.payloadRefId,
                    )
                )
            }

            CognitiveResponseCommit(
                remoteProvenance = responseProvenance(),
                runId = durableRun,
                interactionId = turn.interactionId,
                requestId = turn.requestId,
                userText = turn.request.text.orEmpty(),
                response = response,
                responseDelivery = turn.responseDelivery,
                outputTarget = turn.outputTarget ?: com.halo.sdk.runtime.responseTarget(turn.origin?.speechRoute),
                outputFallback = turn.outputFallback ?: com.halo.sdk.runtime.fallbackFor(turn.origin?.speechRoute, turn.voicePolicy.wearablePhoneFallback),
                sourceCaptureId = turn.sourceCaptureId,
                metadata = turn.metadata,
                conversationId = turn.conversationId,
            )
        }
    }

    private suspend fun withRequiredActionEvidence(
        response: AiResponse,
        prepared: PreparedCognitiveTurn,
        runId: AgentRunId?,
    ): AiResponse {
        if (prepared.workload.inference.toolUseMode != com.halo.sdk.provider.ToolUseMode.REQUIRED &&
            prepared.requiredToolIds.isEmpty()) return response
        val run = runId?.let { agentRunStore?.get(it) }
        if (run?.steps?.currentRunGuardStop() != null && response.toolCalls.isEmpty())
            return response
        val message = run.unverifiedRequiredAction(prepared.requiredToolIds) ?: return response
        return response.copy(text = message, payloadRefId = null, finishReason = UNVERIFIED_TOOL_RESULT)
    }
}

internal const val UNVERIFIED_TOOL_RESULT = "unverified_tool_result"

internal class ProviderResponseAfterToolsFailure(val recordedOutcome: String, cause: Exception) :
    RuntimeException("The provider failed after Halo recorded tool outcomes.", cause)

internal fun validateNewToolCallIdentities(response: AiResponse, earlierCalls: Set<String>) {
    val ids = response.toolCalls.map { it.id }
    if (ids.any { it.isBlank() || it in earlierCalls } || ids.size != ids.toSet().size) {
        throw AiProviderException(AiErrorType.INVALID_RESPONSE,
            "The model supplied an invalid action identity. No action from this response was run.")
    }
}

internal fun continueToolConversation(
    context: AiContext,
    response: AiResponse,
    toolMessages: List<AIMessage>,
): AiContext = context.copy(
    remoteDataCategories = context.remoteDataCategories + toolMessages.flatMap { message ->
        val toolName = response.toolCalls.firstOrNull { it.id == message.toolCallId }?.functionName
        toolName?.let { com.halo.runtime.cognition.tools.remoteToolResultCategories(it) }.orEmpty()
    },
    conversation = buildList {
        addAll(context.conversation)
        if (response.text.isNotBlank() || response.toolCalls.isNotEmpty()) {
            add(AIMessage(Role.ASSISTANT, response.text, toolCalls = response.toolCalls))
        }
        addAll(toolMessages)
    },
)
