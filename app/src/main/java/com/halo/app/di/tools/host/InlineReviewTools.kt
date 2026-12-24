package com.halo.app.di.tools.host

import android.content.Context
import com.halo.app.cross.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.toolkit.HaloRecordAuthority
import com.halo.app.wasm.changedLines
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** Pure review of explicit input. No ambient clipboard, active transcript, sensor, file or picker access. */
internal class InlineReviewTools(private val context: Context,private val foreground: () -> Boolean) : ToolExecutor {
    override fun definitions() = catalogue

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        val name = toolCall.functionName
        fun rejected() = ToolExecutionResult.Rejected(toolCall.id,name,
            "Use the foreground adult phone with a local model and explicit short input.",ToolRejectionKind.PERMISSION_REQUIRED)
        if (!foreground() || currentCoroutineContext()[RunToolScope]?.targetIsLocal != true) return rejected()
        return try {
            val authority = HaloRecordAuthority.current(Graph.haloPause)
            authority.verify(context,Graph.haloPause)
            val payload = withContext(Dispatchers.Default) { inspect(name,toolCall.arguments).toString() }
            if (!foreground()) return rejected()
            authority.verify(context,Graph.haloPause)
            ToolExecutionResult.Success(toolCall.id,name,payload)
        } catch (e: CancellationException) { throw e }
        catch (_: IllegalArgumentException) {
            ToolExecutionResult.Rejected(toolCall.id,name,"Check the supplied text and length.",ToolRejectionKind.INVALID_ARGUMENTS)
        } catch (_: Exception) { rejected() }
    }

    companion object {
        const val REVIEW = "halo_review_excerpt"
        const val DIFF = "halo_compare_excerpts"
        const val PICK = "halo_pick_line"
        private val descriptions = mapOf(
            REVIEW to "Review supplied scan, receipt or transcript text. Suggest possible private line numbers and a possible total and currency. Empty means unknown. Never a guarantee or a saved edit.",
            DIFF to "Compare two supplied text excerpts. Return counts and up to 40 changed line numbers per side. Large differences can be whole replacements.",
            PICK to "Pick one distinct nonblank line from user-supplied options. Returns its original one-based line number. No actions."
        )
        val names = descriptions.keys
        private fun args(name: String) = if (name == DIFF) listOf("before","after") else listOf("text")
        internal val catalogue = descriptions.map { (name,description) ->
            ToolDefinition(name,name,description,mapOf("type" to "object",
                "properties" to args(name).associateWith { mapOf("type" to "string","maxLength" to 8000) },
                "required" to args(name),"additionalProperties" to false))
        }
        internal fun inspect(name: String,fields: Map<String,*>): JSONObject {
            require(name in names && fields.keys == args(name).toSet())
            fun field(id: String) = requireNotNull(fields[id] as? String).also { require(it.length <= 8000) }
            if (name == DIFF) {
                val changes = changedLines(field("before"),field("after"))
                val old = changes.mapNotNull { it.old }
                val new = changes.mapNotNull { it.new }
                return JSONObject().put("added",new.size).put("removed",old.size)
                    .put("oldLines",JSONArray(old.take(40))).put("newLines",JSONArray(new.take(40)))
            }
            val text = field("text")
            require(text.isNotBlank())
            val lines = text.lines().withIndex()
            if (name == PICK) {
                val options = lines.filter { it.value.isNotBlank() }.distinctBy { it.value.trim() }
                require(options.size in 2..100)
                return JSONObject().put("line",options.random().index+1).put("choices",options.size)
            }
            val guess = receiptGuess(text)
            val matches = lines.filter { privateLine(it.value) }.map { it.index + 1 }
            return JSONObject().put("amount",guess.amount).put("currency",guess.currency)
                .put("possiblePrivateLines",JSONArray(matches.take(80))).put("truncated",matches.size > 80)
        }

        fun descriptor(definition: ToolDefinition): ToolDescriptor? {
            val name = definition.name
            val result = when (name) {
                DIFF -> mapOf("added" to "integer","removed" to "integer","oldLines" to "array","newLines" to "array")
                REVIEW -> mapOf("amount" to "string","currency" to "string","possiblePrivateLines" to "array","truncated" to "boolean")
                PICK -> mapOf("line" to "integer","choices" to "integer")
                else -> return null
            }
            return ToolDescriptor(id = ToolId(name),definition = definition,category = ToolCategory.WORKSPACE,
                keywords = setOf("review","compare","redact","privacy","text","receipt","transcript","choose","pick","dice"),
                security = ToolSecurityPolicy.READ_ONLY,execution = ToolExecutionPolicy(maxOutputChars = 4000),
                presentation = ToolPresentation(title = name.removePrefix("halo_").replace('_',' '),
                    actionVerb = "Review",sensitiveArguments = args(name).toSet()),
                operability = ToolOperability(capabilityId = CapabilityId("halo.inline.review"),owner = "InlineReviewTools",
                    operation = ToolOperation.QUERY,resultEncoding = ToolResultEncoding.JSON,
                    resultSchema = mapOf("type" to "object","properties" to result.mapValues { mapOf("type" to it.value) },
                        "required" to result.keys.toList(),"additionalProperties" to false),
                    limitations = setOf("Adult local phone only. Input text only. Review suggestions before any change or export.")))
        }
    }
}
