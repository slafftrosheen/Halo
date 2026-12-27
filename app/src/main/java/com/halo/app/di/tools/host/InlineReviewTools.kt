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
        const val TEXT = "halo_transform_excerpt"
        const val TABLE = "halo_explore_csv"
        const val JSON = "halo_inspect_json"
        const val CUES = "halo_inspect_captions"
        const val COLOR = "halo_color_pair"
        private val descriptions = mapOf(
            TEXT to "Count words, approximate minutes at 200 words/min, and duplicate cleaned lines. Choose CLEAN for spacing, UNIQUE, SORT, LINKS, MASK for heuristic whole-line masking, or CHECKLIST. Returns a short preview only. Never claim all sensitive information is gone.",
            TABLE to "Explore literal rectangular CSV with header row. Supply one-based column as digits, filter text (empty for all), and ORIGINAL, ASC or DESC. Returns counts, plain decimal stats for numeric columns and the first visible cells in that column. No formulas run.",
            JSON to "Inspect a supplied JSON object or array. Returns leaf count, matching JSON Pointer paths with types, and whether a flat table is possible. Empty filter for all.",
            CUES to "Inspect supplied SRT or WebVTT subtitles. Returns cue count, time bounds in milliseconds and up to 20 matching start times. Use empty filter for all.",
            COLOR to "Evaluate the first two supplied #RRGGBB colors. Return contrast and a CSS gradient. Use HORIZONTAL or VERTICAL. No theme changes.",
            REVIEW to "Review supplied scan, receipt or transcript text. Suggest possible private line numbers and a possible total and currency. Empty means unknown. Never a guarantee or a saved edit.",
            DIFF to "Compare two supplied text excerpts. Return counts and up to 40 changed line numbers per side. Large differences can be whole replacements.",
            PICK to "Pick one distinct nonblank line from user-supplied options. Returns its original one-based line number. No actions."
        )
        val names = descriptions.keys
        private fun args(name: String) = when (name) {
            DIFF -> listOf("before","after")
            TEXT -> listOf("text","pass")
            TABLE -> listOf("text","column","filter","order")
            JSON, CUES -> listOf("text","filter")
            COLOR -> listOf("text","direction")
            else -> listOf("text")
        }
        private fun schema(key: String): Map<String,Any> {
            val options = when (key) {
                "order" -> listOf("ASC","DESC","ORIGINAL")
                "pass" -> TextPass.entries.map { it.name }
                "direction" -> listOf("HORIZONTAL","VERTICAL")
                else -> emptyList()
            }
            return if (options.isNotEmpty()) mapOf("type" to "string","enum" to options)
            else mapOf("type" to "string","maxLength" to when (key) { "filter" -> 80; "column" -> 2; else -> 8000 })
        }
        internal val catalogue = descriptions.map { (name,description) ->
            ToolDefinition(name,name,description,mapOf("type" to "object",
                "properties" to args(name).associateWith(::schema),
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
            fun clip(value: String, size: Int) = value.take(size).dropLastWhile { it.isHighSurrogate() }
            fun filter() = field("filter").also { require(it.length <= 80) }
            when (name) {
                TEXT -> {
                    val clean = cleanExcerpt(text,TextPass.valueOf(field("pass")))
                    return JSONObject().put("words",clean.words).put("minutes",clean.minutes)
                        .put("duplicates",clean.duplicates).put("masked",clean.privateLines.size)
                        .put("preview",clip(clean.result,480)).put("truncated",clean.result.length > 480)
                }
                TABLE -> {
                    val col = field("column").also { require(it.matches(Regex("[1-9][0-9]?"))) }.toInt()-1
                    val order = when (field("order")) {
                        "ASC" -> 1
                        "DESC" -> -1
                        "ORIGINAL" -> 0
                        else -> throw IllegalArgumentException()
                    }
                    val table = DataGrid.csv(text).view(filter(),col,order)
                    val stats = table.summary(col)
                    return JSONObject().put("rows",table.rows.size).put("columns",table.header.size)
                        .put("total",stats.getOrNull(0).orEmpty()).put("mean",stats.getOrNull(1).orEmpty())
                        .put("min",stats.getOrNull(2).orEmpty()).put("max",stats.getOrNull(3).orEmpty())
                        .put("preview",JSONArray(table.rows.take(5).map { clip(it[col],60) }))
                }
                JSON -> {
                    val data = try { reviewJson(text) } catch (e: Exception) { throw IllegalArgumentException(e) }
                    val term = filter()
                    val matches = data.entries.filter { it.path.contains(term,true) || it.value.contains(term,true) }
                    return JSONObject().put("fields",data.entries.size).put("matches",matches.size)
                        .put("table",data.table != null).put("paths",JSONArray(matches.take(6).map {
                            clip(it.path,60) + " (" + it.type + ")"
                        }))
                }
                CUES -> {
                    val cues = readCues(text)
                    val term = filter()
                    val matches = cues.filter { it.words.contains(term,true) }
                    return JSONObject().put("cues",cues.size).put("startMs",cues.minOf { it.startMs })
                        .put("endMs",cues.maxOf { it.endMs }).put("matches",matches.size)
                        .put("starts",JSONArray(matches.take(20).map { it.startMs }))
                }
                COLOR -> {
                    val colors = paletteValues(text,distinct = false)
                    require(colors.size >= 2)
                    val direction = field("direction")
                    require(direction in setOf("HORIZONTAL","VERTICAL"))
                    val ratio = contrastRatio(colors[0],colors[1])
                    return JSONObject().put("ratio",ratio).put("meets4_5",ratio >= 4.5)
                        .put("css",gradientCss(colors[0],colors[1],direction == "VERTICAL"))
                }
            }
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
                TEXT -> mapOf("words" to "integer","minutes" to "integer","duplicates" to "integer",
                    "masked" to "integer","preview" to "string","truncated" to "boolean")
                TABLE -> mapOf("rows" to "integer","columns" to "integer","total" to "string","mean" to "string",
                    "min" to "string","max" to "string","preview" to "array")
                JSON -> mapOf("fields" to "integer","matches" to "integer","table" to "boolean","paths" to "array")
                CUES -> mapOf("cues" to "integer","startMs" to "integer","endMs" to "integer",
                    "matches" to "integer","starts" to "array")
                COLOR -> mapOf("ratio" to "number","meets4_5" to "boolean","css" to "string")
                DIFF -> mapOf("added" to "integer","removed" to "integer","oldLines" to "array","newLines" to "array")
                REVIEW -> mapOf("amount" to "string","currency" to "string","possiblePrivateLines" to "array","truncated" to "boolean")
                PICK -> mapOf("line" to "integer","choices" to "integer")
                else -> return null
            }
            return ToolDescriptor(id = ToolId(name),definition = definition,category = ToolCategory.WORKSPACE,
                keywords = setOf("review","compare","redact","privacy","text","receipt","transcript","choose","pick","dice","json","csv","subtitles","vtt","srt","gradient","contrast","duplicates","checklist"),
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
