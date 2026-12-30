package com.halo.app.di.tools.host

import com.halo.app.ui.toolkit.HaloRecordWindows
import com.halo.app.ui.toolkit.HaloRecordSessionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.halo.app.ui.toolkit.HaloRecordSessions
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import java.util.UUID
import kotlinx.coroutines.currentCoroutineContext
import org.json.JSONObject

/** The smartphone user opens the microphone and grants caption output. Tools see control state only. */
class HaloRecordControls(private val canAccess: () -> Boolean) : ToolExecutor {
    override fun definitions(): List<ToolDefinition> = definitionsList()

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        val scope = currentCoroutineContext()[RunToolScope]
        if (scope == null || !scope.targetIsLocal || !canAccess())
            return reject(toolCall, "Use foreground grown-up Halo on this phone.", ToolRejectionKind.PERMISSION_REQUIRED)
        return when (toolCall.functionName) {
            WINDOW, REVIEW -> reviewWindow(toolCall)
            STATUS -> {
                if (toolCall.arguments.isNotEmpty()) return reject(toolCall, "This status query takes no arguments.")
                success(toolCall, HaloRecordSessions.state.value, ActionTruth.ACKNOWLEDGED)
            }
            STOP -> {
                if (toolCall.arguments.keys != setOf("sessionToken", "sourceVersion"))
                    return reject(toolCall, "Use the exact token and version from Record status.")
                val token = (toolCall.arguments["sessionToken"] as? String)?.takeIf {
                    it.length == 36 && runCatching { UUID.fromString(it).toString() == it }.getOrDefault(false)
                } ?: return reject(toolCall, "Use the exact Record session token.")
                val number = toolCall.arguments["sourceVersion"] as? Number
                    ?: return reject(toolCall, "Use the exact positive Record source version.")
                val revision = number.toLong()
                if (revision <= 0 || revision.toDouble() != number.toDouble())
                    return reject(toolCall, "Use the exact positive Record source version.")
                if (!canAccess())
                    return reject(toolCall, "Record access changed.", ToolRejectionKind.PERMISSION_REQUIRED)
                val requested = HaloRecordSessions.stop(token, revision)
                    ?: return reject(toolCall, "Recording changed. Read its current status.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                success(toolCall, requested, ActionTruth.DISPATCHED)
            }
            else -> reject(toolCall, "Unknown Record control.", ToolRejectionKind.TOOL_UNKNOWN)
        }
    }

    private suspend fun reviewWindow(call: ToolCall): ToolExecutionResult = withContext(Dispatchers.Main.immediate) {
        if (!canAccess()) return@withContext reject(call, "Record access changed.", ToolRejectionKind.PERMISSION_REQUIRED)
        val requested = call.functionName == REVIEW
        fun integer(key: String): Int? {
            val value = call.arguments[key] as? Number ?: return null
            return value.toInt().takeIf { it >= 0 && value.toDouble() == it.toDouble() }
        }
        val window = if (requested) {
            val token = call.arguments["reviewToken"] as? String
            val version = integer("sourceVersion")
            val start = integer("startMs")
            val end = integer("endMs")
            if (call.arguments.keys != rangeFields.keys || token == null || token.length != 36 ||
                version == null || version == 0 || start == null || end == null || start >= end)
                return@withContext reject(call, "Read the current draft and supply the exact version and millisecond range.")
            HaloRecordWindows.suggest(token, version.toLong(), start, end)
        } else {
            if (call.arguments.isNotEmpty()) return@withContext reject(call, "Window status takes no arguments.")
            HaloRecordWindows.status()
        } ?: return@withContext reject(call, "Open a stopped Record draft, close other panels and recheck the range.",
            ToolRejectionKind.RESOURCE_UNAVAILABLE)
        ToolExecutionResult.Success(call.id, call.functionName, JSONObject()
            .put("reviewToken", window.token).put("sourceVersion", window.revision)
            .put("durationMs", window.durationMs).put("startMs", window.selection.startMs)
            .put("endMs", window.selection.endMs).put("reviewRequested", requested).toString(),
            if (requested) ActionTruth.DISPATCHED else ActionTruth.ACKNOWLEDGED)
    }

    private fun success(call: ToolCall, state: HaloRecordSessionState?, truth: ActionTruth) = ToolExecutionResult.Success(
        call.id, call.functionName, JSONObject()
            .put("phase", state?.phase?.name ?: "IDLE")
            .put("sessionToken", state?.sessionToken ?: JSONObject.NULL)
            .put("sourceVersion", state?.sourceVersion ?: 0L)
            .toString(), truth)

    private fun reject(call: ToolCall, message: String, kind: ToolRejectionKind = ToolRejectionKind.INVALID_ARGUMENTS) =
        ToolExecutionResult.Rejected(call.id, call.functionName, message, kind)

    companion object {
        const val STATUS = "halo_record_status"
        const val STOP = "halo_record_stop"
        const val WINDOW = "halo_record_window"
        const val REVIEW = "halo_record_review_trim"
        val NAMES = setOf(STATUS, STOP, WINDOW, REVIEW)
        private val token = mapOf("type" to "string", "minLength" to 36, "maxLength" to 36)
        private val version = mapOf("type" to "integer", "minimum" to 1)
        private val millis = mapOf("type" to "integer", "minimum" to 0, "maximum" to Int.MAX_VALUE)
        private val rangeFields = mapOf("reviewToken" to token, "sourceVersion" to version,
            "startMs" to millis, "endMs" to millis)
        private fun schema(fields: Map<String, Any>) = mapOf("type" to "object", "properties" to fields,
            "additionalProperties" to false, "required" to fields.keys.toList())

        fun definitionsList() = listOf(
            ToolDefinition(STATUS, STATUS,
                "Read foreground HaloRecord control state. Returns phase, exact session token and revision. It does not read an audio recording, transcript, speaker evidence, or saved document.",
                schema(emptyMap())),
            ToolDefinition(WINDOW, WINDOW,
                "Read duration and selected milliseconds of a stopped draft in the foreground Record editor on this device. Returns only an ephemeral review token, version and timing. No audio, path, words or playback.",
                schema(emptyMap())),
            ToolDefinition(REVIEW, REVIEW,
                "Propose a trim on the exact stopped foreground draft. Use halo_record_window first. Give startMs inclusive and endMs exclusive, at least 250 ms apart or the whole shorter recording. The owner reviews the handles and taps Apply. No playback, saved clip, changed selection or file write is implied. Never replay.",
                schema(rangeFields)),
            ToolDefinition(STOP, STOP,
                "Request that the exact current recording stop. Use halo_record_status to get its token and revision first. STOPPING means stop requested; it does not assert capture, saving or playback success.",
                schema(mapOf("sessionToken" to token, "sourceVersion" to version))),
        )

        fun operability(name: String) = if (name == WINDOW || name == REVIEW) ToolOperability(
            capabilityId = CapabilityId("host.record.foreground"), owner = "HaloRecordWindows",
            operation = if (name == WINDOW) ToolOperation.QUERY else ToolOperation.PRESENT,
            resultEncoding = ToolResultEncoding.JSON,
            sourceVersionArguments = if (name == REVIEW) setOf("reviewToken", "sourceVersion") else emptySet(),
            resultIdFields = setOf("reviewToken"),
            resultSchema = schema(rangeFields + mapOf("durationMs" to millis,
                "reviewRequested" to mapOf("type" to "boolean"))),
            limitations = setOf("Local, unlocked adult session and exact foreground draft only. A preview is never replayed.",
                "No playback, export, recording or transcript access. The user must apply the range."),
        ) else ToolOperability(
            capabilityId = CapabilityId("host.record.foreground"),
            owner = "HaloRecordSessions",
            operation = if (name == STATUS) ToolOperation.QUERY else ToolOperation.EDIT,
            resultEncoding = ToolResultEncoding.JSON,
            sourceVersionArguments = if (name == STOP) setOf("sessionToken", "sourceVersion") else emptySet(),
            resultIdFields = setOf("sessionToken"),
            resultSchema = schema(mapOf("phase" to mapOf("type" to "string",
                "enum" to listOf("IDLE", "STARTING", "RECORDING", "STOPPING")),
                "sessionToken" to mapOf("type" to listOf("string", "null"), "maxLength" to 36),
                "sourceVersion" to (version + ("minimum" to 0)))),
            limitations = setOf("Microphone permission and recording start are foreground user actions.",
                "Live captions require the user to select and confirm a connected Android presentation display per recording.",
                "No audio, transcript or biometric data is exposed. Stop is requested for an exact ephemeral session."),
        )
    }
}
