package com.halo.app.wasm

import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

/** The assistant gets relative locations or change counts, never file contents. */
internal class ProjectInspectTools(private val owner: ScriptReviewOwner,private val foreground: () -> Boolean) : ToolExecutor {
    override fun definitions() = catalogue
    private fun reject(call: ToolCall) = ToolExecutionResult.Rejected(call.id,call.functionName,
        "Open a saved project in this chat on the unlocked phone and confirm a local inspection.",
        ToolRejectionKind.PERMISSION_REQUIRED)
    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult = reject(toolCall)

    override suspend fun execute(toolCall: ToolCall,context: ToolExecutionContext): ToolExecutionResult {
        val scope = currentCoroutineContext()[RunToolScope] ?: return reject(toolCall)
        val desk = owner.workspace.value ?: return reject(toolCall)
        val folder = desk.folder ?: return reject(toolCall)
        fun allowed() = foreground() && scope.targetIsLocal && context.conversationId == desk.chat &&
            context.directUserAuthority && context.exactApproval && owner.workspace.value === desk && desk.allowed()
        if (!allowed()) return reject(toolCall)
        return try {
            val result = withContext(Dispatchers.IO) {
                val args = toolCall.arguments
                val out = JSONObject()
                val files = owner.projects.files(folder)
                check(allowed())
                if (toolCall.functionName == REVIEW) {
                    require(args.isEmpty() || args.keys == setOf("includeDraftCounts") && args["includeDraftCounts"] is Boolean)
                    val summary = if (args["includeDraftCounts"] == true) requireNotNull(desk.counts) else null
                    val data = owner.projects.reviewData(folder, ::allowed)
                    val state = requireNotNull(data.git)
                    LocalGit(folder.directory, ::allowed).checkCurrent(state)
                    val pins = data.pins
                    check(summary == null || desk.counts == summary)
                    out.put("editableFiles", files.size).put("changedFiles", state.changes.size)
                        .put("openTabs", summary?.open ?: JSONObject.NULL)
                        .put("unsavedFiles", summary?.changed ?: JSONObject.NULL)
                        .put("invalidDrafts", summary?.outsideLimit ?: JSONObject.NULL)
                        .put("hasLocalCommit", state.head != null).put("hasRemote", state.origin != null)
                        .put("manifests", data.manifests.size).put("invalidManifests", data.manifests.count { it.invalid })
                        .put("pinsReadable", pins != null).put("changedPins", pins?.changed?.size ?: JSONObject.NULL)
                        .put("missingPins", pins?.missing?.size ?: JSONObject.NULL).put("unpinned", pins?.extra?.size ?: JSONObject.NULL)
                } else if (toolCall.functionName == FIND) {
                    require(args.keys == setOf("query"))
                    val hits = owner.projects.findIn(folder,files,args.getValue("query") as String,false,::allowed)
                    out.put("matches",JSONArray(hits.hits.take(8).map { JSONObject().put("path",it.path).put("line",it.line) }))
                        .put("more",hits.hits.size > 8 || hits.truncated).put("skipped",hits.skipped)
                } else {
                    require(toolCall.functionName == COMPARE && args.keys == setOf("before","after"))
                    fun read(key: String) = owner.projects.open(folder,(args.getValue(key) as String).also { require(it in files) })
                    val left = read("before")
                    val right = read("after")
                    val diff = changedLines(left.text,right.text)
                    check(read("before").text == left.text && read("after").text == right.text)
                    out.put("added",diff.count { it.new != null }).put("removed",diff.count { it.old != null })
                }
                check(allowed())
                out.toString()
            }
            if (!allowed()) reject(toolCall) else ToolExecutionResult.Success(toolCall.id,toolCall.functionName,result)
        } catch (e: CancellationException) { throw e } catch (_: Exception) { reject(toolCall) }
    }
    companion object {
        const val FIND = "halo_project_find"
        const val COMPARE = "halo_project_compare"
        const val REVIEW = "halo_project_status"
        val names = setOf(FIND,COMPARE,REVIEW)
        internal val catalogue = names.map { name ->
            val find = name == FIND
            val keys = when (name) { FIND -> listOf("query"); COMPARE -> listOf("before","after"); else -> emptyList() }
            ToolDefinition(name,name,if (name == REVIEW) "Review the open local project's saved Git changes and dependency checks. Counts only. Set includeDraftCounts only when asked about unsaved files. Returns totals for open tabs, changed drafts and drafts outside save limits. Excludes unsaved text, output, credentials and file contents. No network, build or changes."
                else if (find) "Find literal text in saved files of the open coding project. Returns relative paths and line numbers only."
                else "Compare two exact relative file paths in the open project. Counts only. Large differences can be whole replacements.",
                mapOf("type" to "object","properties" to if (name == REVIEW)
                    mapOf("includeDraftCounts" to mapOf("type" to "boolean")) else keys.associateWith {
                    mapOf("type" to "string","minLength" to 1,"maxLength" to if (find) 120 else 512)
                },"required" to keys,"additionalProperties" to false))
        }
        fun descriptor(definition: ToolDefinition): ToolDescriptor? {
            if (definition.name !in names) return null
            val find = definition.name == FIND
            val fields = if (definition.name == REVIEW) mapOf("editableFiles" to "integer","changedFiles" to "integer",
                "openTabs" to listOf("integer","null"), "unsavedFiles" to listOf("integer","null"),
                "invalidDrafts" to listOf("integer","null"),"hasLocalCommit" to "boolean","hasRemote" to "boolean","manifests" to "integer","invalidManifests" to "integer",
                "pinsReadable" to "boolean","changedPins" to listOf("integer","null"),"missingPins" to listOf("integer","null"),
                "unpinned" to listOf("integer","null"))
                else if (find) mapOf("matches" to "array","more" to "boolean","skipped" to "integer")
                else mapOf("added" to "integer","removed" to "integer")
            return ToolDescriptor(id = ToolId(definition.name),definition = definition,category = ToolCategory.WORKSPACE,
                keywords = setOf("coding","project","compare","search","diff"),
                security = ToolSecurityPolicy(ToolRiskClass.SENSITIVE,ConfirmationPolicy.ALWAYS,ReplaySafety.NEVER_REPLAY),
                execution = ToolExecutionPolicy(maxOutputChars = 16000),
                presentation = ToolPresentation(title = if (definition.name == REVIEW) "Review saved project" else if (find) "Find in project" else "Compare files",actionVerb = "Inspect",
                    sensitiveArguments = if (definition.name == REVIEW) emptySet() else if (find) setOf("query") else setOf("before","after")),
                operability = ToolOperability(capabilityId = CapabilityId("halo.project.inspect"),owner = "ProjectStore",
                    operation = ToolOperation.QUERY,resultEncoding = ToolResultEncoding.JSON,
                    resultSchema = mapOf("type" to "object","properties" to fields.mapValues { mapOf("type" to it.value) },
                        "required" to fields.keys.toList(),"additionalProperties" to false),
                    limitations = setOf("Only the selected live project. Saved content and optional draft counts. No draft text or automatic file changes.")))
        }
    }
}
