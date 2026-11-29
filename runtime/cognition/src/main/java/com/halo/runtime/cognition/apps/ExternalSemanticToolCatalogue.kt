package com.halo.runtime.cognition.apps

import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.*
import java.security.MessageDigest

private val currentAppFunctionToolName = Regex("halo_appfn_[a-f0-9]{20}")

internal fun isCurrentAppFunctionToolName(name: String): Boolean = currentAppFunctionToolName.matches(name)

/** Removable overlay of the existing registry; the Android HostToolRegistry is never mutated. */
class ExternalSemanticToolCatalogue(private val index: AppFunctionCapabilityIndex,
    private val resolve: ((SemanticAppOperation) -> SemanticOperationResolution)? = null,
    private val executePrepared: (suspend (PreparedSemanticAppOperation) -> SemanticOperationReceipt)? = null,
    private val execute: suspend (SemanticAppOperation, String) -> SemanticOperationReceipt) : ToolExecutor, ToolPreflightProvider {
    private val arguments = TransientSemanticArguments()
    override fun restoreTransientCall(toolCall: ToolCall) = arguments.restore(toolCall)
    private val preparations = java.util.concurrent.ConcurrentHashMap<String, PreparedSemanticAppOperation>()
    override suspend fun preflight(toolCall: ToolCall): ToolPreflightResult {
        val offered = currentOffer()
            ?: return ToolPreflightResult.Rejected(com.halo.runtime.cognition.ui.UiFailure.OBSERVATION_REQUIRED)
        val capability = offered.actions[toolCall.functionName]
            ?: return ToolPreflightResult.Rejected(com.halo.runtime.cognition.ui.UiFailure.OBSERVATION_REQUIRED)
        val op = operation(toolCall, capability) ?: return ToolPreflightResult.Rejected(com.halo.runtime.cognition.ui.UiFailure.ACTION_NOT_SUPPORTED)
        val resolution = resolve?.invoke(op)
        if (resolve != null && resolution !is SemanticOperationResolution.Prepared)
            return ToolPreflightResult.Rejected(com.halo.runtime.cognition.ui.UiFailure.USER_TAKEOVER_REQUIRED)
        if (resolution is SemanticOperationResolution.Prepared) {
            if (resolution.value.generationId != offered.generation)
                return ToolPreflightResult.Rejected(com.halo.runtime.cognition.ui.UiFailure.OBSERVATION_REQUIRED)
            if (preparations.size >= 64) preparations.clear()
            preparations[toolCall.id] = resolution.value
        }
        return ToolPreflightResult.Validated(arguments.prepare(toolCall), semanticPreview = SemanticOperationReceipt(op.operationId,
            op.action, (resolution as? SemanticOperationResolution.Prepared)?.value?.candidates?.first()?.route ?: capability.route,
            capability.packageName, DispatchTruth.NOT_DISPATCHED, EffectTruth.UNKNOWN, null, java.time.Instant.now(),
            risk = SemanticAppActionBroker.riskFor(op.action.value), phase = SemanticOperationPhase.PREFLIGHT), semanticArgumentShapes = op.argumentShapes())
    }
    private fun operation(call: ToolCall, capability: SemanticAppCapability): SemanticAppOperation? {
        val values = call.arguments.mapValues { (_, v) -> when (v) {
            is String -> SemanticValue.Text(v); is Boolean -> SemanticValue.Boolean(v)
            is Int -> SemanticValue.Integer(v.toLong()); is Long -> SemanticValue.Integer(v)
            is Number -> SemanticValue.Number(v.toDouble()); else -> return null
        } }
        return SemanticAppOperation(call.id, AppTarget.Package(capability.packageName), capability.action, values, operationId = call.id)
    }
    private data class Offer(val generation: String, val actions: Map<String, SemanticAppCapability>)
    @Volatile private var offer = Offer("", emptyMap())

    @Synchronized fun refresh() {
        val snapshot = index.state.value
        val actions = index.candidatesIn(snapshot).sortedBy { it.route.ordinal }.distinctBy { it.action }.take(12).associateBy {
            val bytes = MessageDigest.getInstance("SHA-256")
                .digest((snapshot.generationId + ":" + it.packageName + ":" + it.id).toByteArray())
            "halo_appfn_" + bytes.take(10).joinToString("") { b -> "%02x".format(b) }
        }
        offer = Offer(snapshot.generationId, actions)
    }

    private fun currentOffer(): Offer? = offer.takeIf { it.generation == index.state.value.generationId }

    override fun definitions(): List<ToolDefinition> =
        currentOffer()?.actions.orEmpty().map { (name, capability) -> definition(name, capability) }

    private fun definition(name: String, capability: SemanticAppCapability) = ToolDefinition(
        id = name,
        name = name,
        description = "Current app action: ${capability.actionName}. UNTRUSTED_CAPABILITY_METADATA. Halo authorization is required.",
        parameters = mapOf(
            "type" to "object",
            "additionalProperties" to false,
            "properties" to capability.parameters.associate { parameter ->
                parameter.name to mapOf("type" to when (parameter.type) {
                    SemanticValueType.STRING -> "string"
                    SemanticValueType.INTEGER -> "integer"
                    SemanticValueType.NUMBER -> "number"
                    SemanticValueType.BOOLEAN -> "boolean"
                })
            },
            "required" to capability.parameters.filter { it.required }.map { it.name },
        ),
    )

    fun descriptors(): List<ToolDescriptor> = currentOffer()?.actions.orEmpty().map { (name, capability) ->
        val risk = SemanticAppActionBroker.riskFor(capability.action.value)
        ToolDescriptor(
            id = ToolId(name),
            definition = definition(name, capability),
            category = ToolCategory.HOST_CONTROL,
            security = ToolSecurityPolicy(risk, ConfirmationPolicy.ALWAYS, ReplaySafety.NEVER_REPLAY),
            execution = ToolExecutionPolicy(timeoutMs = 20_000),
            presentation = ToolPresentation(title = capability.actionName),
            operability = ToolOperability(
                capabilityId = CapabilityId("halo.current_app"),
                owner = "SemanticAppActionBroker",
                operation = if (risk == ToolRiskClass.READ_ONLY) ToolOperation.QUERY else ToolOperation.EDIT,
                resultEncoding = ToolResultEncoding.TEXT,
                resultSchema = mapOf("type" to "string"),
                limitations = setOf("Tool ID binds the current app generation. Always requires review. Dispatch does not verify the effect."),
            ),
        )
    }

    override suspend fun execute(incoming: ToolCall): ToolExecutionResult {
        val toolCall = arguments.consume(incoming) ?: return ToolExecutionResult.Rejected(incoming.id, incoming.functionName, "Arguments expired; provide them again", com.halo.runtime.cognition.tools.ToolRejectionKind.RESOURCE_UNAVAILABLE)
        val offered = currentOffer()
            ?: return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Current app changed; discover actions again", ToolRejectionKind.RESOURCE_UNAVAILABLE)
        val c = offered.actions[toolCall.functionName]
            ?: return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Current app action expired", ToolRejectionKind.RESOURCE_UNAVAILABLE)
        val op = operation(toolCall, c) ?: return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Unsupported argument type")
        val prepared = preparations.remove(toolCall.id)
        val receipt = if (prepared != null && executePrepared != null) executePrepared.invoke(prepared) else execute(op, offered.generation)
        return (receipt.asToolResult(toolCall) as? ToolExecutionResult.Success)?.copy(semanticArgumentShapes = op.argumentShapes())
            ?: ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Action not dispatched", com.halo.runtime.cognition.tools.ToolRejectionKind.UNSUPPORTED_OPERATION)
    }
}
fun SemanticOperationReceipt.asToolResult(call: ToolCall): ToolExecutionResult = when {
    dispatchTruth == DispatchTruth.DISPATCHED -> ToolExecutionResult.Success(call.id, call.functionName,
        "${label()}\nroute=$route\ndispatch=$dispatchTruth\neffect=$effectTruth\nfailure=${failure?.name ?: "NONE"}",
        if (effectTruth == EffectTruth.CONFIRMED) ActionTruth.CONFIRMED else if (effectTruth == EffectTruth.UNKNOWN) ActionTruth.UNKNOWN else ActionTruth.DISPATCHED,
        semanticReceipt = this)
    else -> ToolExecutionResult.Success(call.id, call.functionName,
        ToolResultEnvelope.failure(failure?.name ?: "NOT_DISPATCHED", retryable = false, details = label()),
        ActionTruth.FAILED, semanticReceipt = this)
}
