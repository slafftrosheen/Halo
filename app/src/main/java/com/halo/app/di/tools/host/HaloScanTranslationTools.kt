package com.halo.app.di.tools.host

import com.halo.app.ui.toolkit.HaloScanTranslationSessions
import com.halo.app.ui.toolkit.HaloScanLine
import com.halo.app.ui.toolkit.ScanTranslationReceipt
import com.halo.app.ui.toolkit.scanLanguages
import com.halo.app.ui.toolkit.quickPhrasePairs
import com.halo.app.ui.toolkit.phraseTranslation
import com.halo.app.ui.toolkit.scanTranslationReady
import com.halo.app.ui.toolkit.translateScanLines
import com.halo.app.ui.toolkit.translateLayout
import com.halo.app.ui.toolkit.HaloRecordAuthority
import com.halo.app.di.ManualDependencyGraph as Graph
import org.json.JSONArray
import com.halo.runtime.cognition.agent.ActionTruth
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Saved results are app-owned; tool responses contain identifiers and state only. */
internal class HaloScanTranslationTools(
    private val resources: android.content.res.Resources,
    private val canAccess: () -> Boolean,
) : ToolExecutor {
    override fun definitions() = listOf(
        ToolDefinition(STATUS, STATUS,
            "Read the foreground translated scan's save state and exact token/version. It does not read photo pixels or translated text.",
            schema(emptyMap())),
        ToolDefinition(KEEP, KEEP,
            "Keep the exact visible translated scan as one local PDF in Workspace, with its camera photo and translated text. Use the current token and version from halo_scan_translation_status. Does not start a camera, translate, share or send anything.",
            schema(keepArgs)),
        ToolDefinition(TEXT, TEXT,
            "Translate provided text on device. Built-in quick phrases work offline without packs. Other text needs installed languages. Optional preserveLayout keeps tabs, list prefixes, blank lines and code fences. Does not download models or save text.",
            schema(textArgs + ("preserveLayout" to mapOf("type" to "boolean")), textArgs.keys.toList())),
        ToolDefinition(PHRASES, PHRASES, "List the built-in travel vocabulary in a pair of supported languages. No session text or saved cards are read.",
            schema(mapOf("from" to languageCode, "to" to languageCode))),
        ToolDefinition(DECK, DECK, "Save an explicitly reviewed bilingual set as a new Study lesson. Supply the approved pairs exactly. Never read conversation history or infer missing cards. Confirm first and do not replay.",
            schema(deckArgs)),
    )

    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        fun reject(reason: String, kind: ToolRejectionKind) =
            ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, reason, kind)
        val runtime = currentCoroutineContext()[RunToolScope]
        if (runtime?.targetIsLocal != true)
            return reject("Use on-device Halo to control the visible translation.", ToolRejectionKind.PERMISSION_REQUIRED)
        return withContext(Dispatchers.Main.immediate) {
            if (!canAccess()) return@withContext reject("Open the translation on the unlocked adult phone.", ToolRejectionKind.PERMISSION_REQUIRED)
            val draft = HaloScanTranslationSessions.current()
            val current = draft?.state?.value
            when (toolCall.functionName) {
                PHRASES, DECK -> {
                    val fields = toolCall.arguments
                    val from = (fields["from"] as? String)?.takeIf(languageCodes::contains)
                    val to = (fields["to"] as? String)?.takeIf(languageCodes::contains)
                    if (from == null || to == null || from == to) return@withContext reject(
                        "Choose two different supported languages.", ToolRejectionKind.INVALID_ARGUMENTS)
                    if (toolCall.functionName == PHRASES) {
                        if (fields.keys != setOf("from", "to")) return@withContext reject("Supply a language pair.", ToolRejectionKind.INVALID_ARGUMENTS)
                        val rows = quickPhrasePairs(resources, from, to).map {
                            JSONObject().put("front", it.original).put("back", it.translated)
                        }
                        return@withContext ToolExecutionResult.Success(toolCall.id, PHRASES,
                            JSONObject().put("pairs", JSONArray(rows)).toString(), ActionTruth.ACKNOWLEDGED)
                    }
                    try {
                        require(fields.keys == deckArgs.keys)
                        val pairs = requireNotNull(fields["pairs"] as? List<*>).map { raw ->
                            val item = requireNotNull(raw as? Map<*, *>)
                            require(item.keys == setOf("front", "back"))
                            requireNotNull(item["front"] as? String) to requireNotNull(item["back"] as? String)
                        }
                        val guard = HaloRecordAuthority.current(Graph.haloPause)
                        val session = Graph.studyRepository.keepVocabulary(requireNotNull(fields["title"] as? String), from, to, pairs) {
                            guard.verify(Graph.applicationContext, Graph.haloPause)
                            check(canAccess())
                        }
                        ToolExecutionResult.Success(toolCall.id, DECK, JSONObject().put("sessionId", session.id)
                            .put("version", session.updatedAtEpochMs).put("count", pairs.size).toString(), ActionTruth.CONFIRMED)
                    } catch (e: CancellationException) { throw e }
                    catch (_: IllegalArgumentException) { reject("Check the 1–24 unique approved pairs and title.", ToolRejectionKind.INVALID_ARGUMENTS) }
                    catch (_: Exception) { reject("Check Study before trying again.", ToolRejectionKind.RESOURCE_UNAVAILABLE) }
                }
                TEXT -> {
                    val fields = toolCall.arguments
                    val text = fields["text"] as? String
                    val from = (fields["from"] as? String)?.takeIf(languageCodes::contains)
                    val to = (fields["to"] as? String)?.takeIf(languageCodes::contains)
                    if (!fields.keys.all { it in textArgs || it == "preserveLayout" } ||
                        "preserveLayout" in fields && fields["preserveLayout"] !is Boolean || text.isNullOrBlank() || text.length > 4000 || from == null || to == null)
                        return@withContext reject("Use 1 to 4000 characters and supported source and target language codes.", ToolRejectionKind.INVALID_ARGUMENTS)
                    try {
                        val structured = fields["preserveLayout"] == true
                        val phrase = if (!structured && from != to) quickPhrasePairs(resources, from, to).phraseTranslation(text) else null
                        if (!structured && phrase == null && from != to && !scanTranslationReady(from, to))
                            return@withContext reject("Download the language pair in Translate first.", ToolRejectionKind.CAPABILITY_UNAVAILABLE)
                        val output = if (structured) translateLayout(text, from, to, quickPhrasePairs(resources, from, to)) {
                            check(canAccess())
                        } else phrase ?: translateScanLines(listOf(HaloScanLine(text, null, 0)), from, to, download = false).single().text
                        if (!canAccess()) return@withContext reject("The on-device session changed.", ToolRejectionKind.PERMISSION_REQUIRED)
                        ToolExecutionResult.Success(toolCall.id, TEXT, JSONObject().put("text", output).put("from", from)
                            .put("to", to).toString(), ActionTruth.ACKNOWLEDGED)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { reject("Translation could not finish on this phone.", ToolRejectionKind.CAPABILITY_UNAVAILABLE) }
                }
                STATUS -> if (toolCall.arguments.isEmpty()) success(toolCall, current, ActionTruth.ACKNOWLEDGED)
                    else reject("This query takes no arguments.", ToolRejectionKind.INVALID_ARGUMENTS)
                KEEP -> {
                    val token = toolCall.arguments["sessionToken"] as? String
                    val version = toolCall.arguments["sourceVersion"] as? Number
                    if (toolCall.arguments.keys != keepArgs.keys || token == null || version == null ||
                        !runCatching { UUID.fromString(token).toString() == token }.getOrDefault(false) ||
                        version.toDouble() != version.toLong().toDouble() || version.toLong() < 1)
                        return@withContext reject("Use the exact token and version from translation status.", ToolRejectionKind.INVALID_ARGUMENTS)
                    if (draft == null || current == null || current.sessionToken != token || current.sourceVersion != version.toLong())
                        return@withContext reject("The visible translation changed.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                    try {
                        val saved = draft.keep(current)
                            ?: return@withContext reject("The translation is no longer ready to keep.", ToolRejectionKind.RESOURCE_UNAVAILABLE)
                        success(toolCall, saved, ActionTruth.CONFIRMED)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { reject("Could not finish keeping this translation.", ToolRejectionKind.RESOURCE_UNAVAILABLE) }
                }
                else -> reject("Unknown Scan action.", ToolRejectionKind.TOOL_UNKNOWN)
            }
        }
    }

    private fun success(call: ToolCall, value: ScanTranslationReceipt?, truth: ActionTruth) =
        ToolExecutionResult.Success(call.id, call.functionName, JSONObject()
            .put("phase", value?.phase?.name ?: "IDLE")
            .put("sessionToken", value?.sessionToken ?: JSONObject.NULL)
            .put("sourceVersion", value?.sourceVersion ?: 0L)
            .put("objectId", value?.objectId ?: JSONObject.NULL)
            .toString(), truth)

    companion object {
        const val STATUS = "halo_scan_translation_status"
        const val KEEP = "halo_scan_keep_translation"
        const val TEXT = "halo_translate_text"
        const val PHRASES = "halo_translate_phrases"
        const val DECK = "halo_translate_deck"
        val NAMES = setOf(STATUS, KEEP, TEXT, PHRASES, DECK)
        private val languageCodes = scanLanguages.map { it.code }
        private val languageCode = mapOf("type" to "string", "enum" to languageCodes)
        private val textArgs = mapOf("text" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 4000),
            "from" to languageCode, "to" to languageCode)
        private val deckArgs = mapOf("title" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 100),
            "from" to languageCode, "to" to languageCode, "pairs" to mapOf("type" to "array", "minItems" to 1,
                "maxItems" to 24, "items" to schema(mapOf(
                    "front" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 600),
                    "back" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 2000)))))
        private val keepArgs = mapOf(
            "sessionToken" to mapOf("type" to "string", "minLength" to 36, "maxLength" to 36),
            "sourceVersion" to mapOf("type" to "integer", "minimum" to 1),
        )
        private fun schema(fields: Map<String, Any>, required: List<String> = fields.keys.toList()): Map<String, Any> =
            mapOf("type" to "object", "additionalProperties" to false, "properties" to fields, "required" to required)

        fun descriptor(definition: ToolDefinition): ToolDescriptor? {
            if (definition.name !in NAMES) return null
            if (definition.name in setOf(PHRASES, DECK)) {
                val save = definition.name == DECK
                return ToolDescriptor(id = ToolId(definition.name), definition = definition,
                    category = if (save) ToolCategory.WORKSPACE else ToolCategory.INFORMATION,
                    keywords = setOf("vocabulary", "flashcards", "translate", "phrases", "карточки"),
                    security = if (save) ToolSecurityPolicy(ToolRiskClass.REVERSIBLE, ConfirmationPolicy.ALWAYS, ReplaySafety.NEVER_REPLAY)
                        else ToolSecurityPolicy.READ_ONLY,
                    presentation = if (save) ToolPresentation(title = "Save vocabulary in Study", actionVerb = "Save",
                        targetArgument = "title", sensitiveArguments = setOf("pairs")) else null,
                    operability = ToolOperability(capabilityId = CapabilityId("halo.scan.translation"),
                        owner = if (save) "StudyRepository" else "HaloTranslateScreen",
                        operation = if (save) ToolOperation.CREATE else ToolOperation.QUERY,
                        resultEncoding = ToolResultEncoding.JSON,
                        resultSchema = if (save) schema(mapOf("sessionId" to mapOf("type" to "string"),
                            "version" to mapOf("type" to "integer"), "count" to mapOf("type" to "integer")))
                            else schema(mapOf("pairs" to mapOf("type" to "array"))),
                        resultIdFields = if (save) setOf("sessionId") else emptySet(),
                        limitations = setOf("On-device unlocked adult sessions only. No private phrase history.")))
            }
            if (definition.name == TEXT) return ToolDescriptor(
                id = ToolId(TEXT), definition = definition, category = ToolCategory.INFORMATION,
                keywords = setOf("translate", "translation", "offline", "перевод", "переведи"),
                security = ToolSecurityPolicy.READ_ONLY,
                operability = ToolOperability(capabilityId = CapabilityId("halo.scan.translation"), owner = "HaloTranslateScreen",
                    operation = ToolOperation.QUERY, resultEncoding = ToolResultEncoding.JSON,
                    resultSchema = schema(mapOf("text" to mapOf("type" to "string"), "from" to languageCode, "to" to languageCode)),
                    limitations = setOf("Local, unlocked adult sessions. Outside built-in phrases, install languages in Translate.")),
            )
            val keep = definition.name == KEEP
            return ToolDescriptor(id = ToolId(definition.name), definition = definition, category = ToolCategory.FILES,
                keywords = setOf("scan", "translate", "translation", "keep", "pdf"),
                security = if (keep) ToolSecurityPolicy(ToolRiskClass.REVERSIBLE, ConfirmationPolicy.USER_POLICY, ReplaySafety.NEVER_REPLAY)
                    else ToolSecurityPolicy.READ_ONLY,
                operability = ToolOperability(capabilityId = CapabilityId("halo.scan.translation"), owner = "HaloScanTranslationDraft",
                    operation = if (keep) ToolOperation.CREATE else ToolOperation.QUERY, resultEncoding = ToolResultEncoding.JSON,
                    sourceVersionArguments = if (keep) keepArgs.keys else emptySet(), resultIdFields = setOf("objectId", "sessionToken"),
                    resultSchema = schema(mapOf(
                        "phase" to mapOf("type" to "string", "enum" to listOf("IDLE", "READY", "KEEPING", "KEPT")),
                        "sessionToken" to mapOf("type" to listOf("string", "null"), "maxLength" to 36),
                        "sourceVersion" to mapOf("type" to "integer", "minimum" to 0),
                        "objectId" to mapOf("type" to listOf("string", "null"), "maxLength" to 160),
                    )), limitations = setOf("On-device assistant and resumed adult Scan only. Camera and translation are user-operated.")))
        }
    }
}
