package com.halo.app.di.tools

import com.halo.app.data.workspace.*
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

/** Typed editing extension of FileToolExecutor. All effects stay with existing local owners. */
class WorkspaceFileEditingActions(private val tools: WorkspaceFileTools,
    private val reviewAllowed: suspend (ToolCall) -> Boolean = { false },
    private val permitsSheet: suspend (String, Boolean) -> Boolean = { _, _ -> false }) : ToolExecutor {
    private val id = mapOf("type" to "string", "pattern" to WorkspaceActionIds.PATTERN)
    private val version = mapOf("type" to "string", "minLength" to 1, "maxLength" to 200)
    private val revision = mapOf("type" to "integer", "minimum" to 1, "maximum" to Int.MAX_VALUE)
    private fun text(max: Int) = mapOf("type" to "string", "maxLength" to max)
    private fun integer(min: Int, max: Int) = mapOf("type" to "integer", "minimum" to min, "maximum" to max)
    private fun enumeration(values: List<String>) = mapOf("type" to "string", "enum" to values)
    private fun schema(properties: Map<String, Any>, required: List<String> = properties.keys.toList()) =
        mapOf("type" to "object", "properties" to properties, "required" to required, "additionalProperties" to false)
    private val tableTransfer = mapOf("tableBlockId" to id, "copyRequest" to
        mapOf("type" to "string", "pattern" to "^[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}$"))
    private val videoFields = mapOf("objectId" to id, "version" to version,
        "startMs" to integer(0, VIDEO_DURATION_LIMIT - 1), "endMs" to integer(VIDEO_MINIMUM, VIDEO_DURATION_LIMIT),
        "captionFormat" to enumeration(VideoCaptionFormat.entries.map { it.name }),
        "captionText" to text(CAPTION_LIMIT), "captionId" to id, "captionVersion" to version,
        "includeBoundary" to mapOf("type" to "boolean"), "shiftMs" to integer(-MAX_CAPTION_SHIFT, MAX_CAPTION_SHIFT),
        "captionAction" to enumeration(listOf("KEEP", "ADD", "EDIT", "JOIN", "SPLIT")),
        "cueIndex" to integer(0, 998), "cueStartMs" to integer(0, VIDEO_DURATION_LIMIT - 1),
        "cueEndMs" to integer(1, VIDEO_DURATION_LIMIT), "cueText" to text(CAPTION_FIELD),
        "splitMs" to integer(1, VIDEO_DURATION_LIMIT - 1), "splitOffset" to integer(1, CAPTION_FIELD - 1))
    private val captionHint = " With captionFormat + startMs + endMs (exclusive), use captionText (SRT or WebVTT) OR a local captionId + captionVersion. " +
        "Use ADD/EDIT with cueStartMs, cueEndMs and cueText. ADD can start empty. EDIT, JOIN next or SPLIT (splitMs + UTF-16 splitOffset) need zero-based cueIndex in time order. " +
        "shiftMs applies after editing. Crossing lines are excluded unless includeBoundary is true. Times are rebased to the clip."
    private val source = schema(mapOf("objectId" to id, "version" to version))
    private fun sources(min: Int) = mapOf("type" to "array", "minItems" to min, "maxItems" to 6, "items" to source)
    private val format = enumeration(WorkspaceTextFormat.entries.map { it.name })
    private val crop = schema(mapOf("x" to integer(0, 999), "y" to integer(0, 999), "width" to integer(1, 1000), "height" to integer(1, 1000)))
    private val recipe = schema(mapOf("quarterTurns" to integer(0, 3), "mirror" to mapOf("type" to "boolean"),
        "squareCrop" to mapOf("type" to "boolean"), "maxEdge" to mapOf("type" to "integer", "enum" to listOf(512, 1024, 2048, 4096)),
        "format" to enumeration(CanvasImageFormat.entries.map { it.name }), "crop" to crop,
        "light" to integer(-100, 100), "colour" to integer(-100, 100), "warmth" to integer(-100, 100),
        "contrast" to integer(-100, 100), "tilt" to integer(-450, 450)), emptyList())
    private val stitch = schema(mapOf("mode" to enumeration(CanvasStitchMode.entries.map { it.name }),
        "gap" to integer(0, 24), "maxEdge" to integer(1024, 4096), "format" to enumeration(CanvasImageFormat.entries.map { it.name }),
        "background" to enumeration(CanvasStitchBackground.entries.map { it.name })), emptyList())
    private val editFields = schema(mapOf("text" to text(200000), "start" to integer(0, 200000), "end" to integer(0, 200000),
        "expectedText" to text(200000), "replacement" to text(200000), "row" to integer(0, 999), "column" to integer(0, 63),
        "rows" to mapOf("type" to "array", "items" to integer(0, 999), "minItems" to 1, "maxItems" to 1000, "uniqueItems" to true),
        "delimiter" to enumeration(listOf(",", ";", "|", "\t", " ", ":", "/", "-")),
        "name" to text(48), "firstRow" to integer(0, 999), "lastRow" to integer(0, 999),
        "firstColumn" to integer(0, 63), "lastColumn" to integer(0, 63),
        "index" to integer(0, 1000), "value" to text(16000),
        "header" to mapOf("type" to "boolean"), "descending" to mapOf("type" to "boolean")), emptyList())
    private fun definition(name: String, description: String, fields: Map<String, Any>, required: List<String> = fields.keys.toList()) =
        ToolDefinition(name, name, description, schema(fields, required))
    override fun definitions() = listOf(
        definition("halo_file_tool_capabilities", "Read actual deterministic file tool states and limits. PDF page images are raster output, never native PDF editing. Office roundtrips are unavailable.", emptyMap()),
        definition("halo_file_tools_open", "Request presentation of local File tools, optionally for an exact active Workspace file/note. Dispatch does not prove rendering or perform an edit.", mapOf("objectId" to id), emptyList()),
        definition("halo_text_create", "Create a local literal UTF-8 TXT/Markdown/CSV document using the canonical Notebook owner. For a saved Notes table use format CSV, title, noteId, revision, tableBlockId and fresh lowercase UUID copyRequest instead of text. Copies literal cells into a new editable sheet. Do not retry an uncertain create.",
            mapOf("title" to text(120), "format" to format, "text" to text(200000), "noteId" to id, "revision" to revision) + tableTransfer, listOf("title", "format")),
        definition("halo_text_import", "Create an editable copy from an exact imported UTF-8 TXT/Markdown/CSV version. Pin the source; preserve original bytes and permissions. Unsupported encodings are rejected.", mapOf("objectId" to id, "version" to version)),
        definition("halo_text_get", "Read a bounded chunk of a local literal file document, its exact revision/format and total length. Chunk offsets are UTF-16 code units; truncated output is not the whole document. For CSV set includeRanges=true to read saved address ranges.",
            mapOf("noteId" to id, "offset" to integer(0, 200000), "length" to integer(1, 4000), "includeRanges" to mapOf("type" to "boolean")), listOf("noteId")),
        definition("halo_sheets_note_preview", "Preview a Sheets selection as an editable Notes table. Provide the exact sheet noteId, revision, title, zero-based ascending absolute rows and inclusive firstColumn/lastColumn. Only listed rows travel. header uses the first selected row as headings, false adds column letters. displayed chooses results instead of formula text. Max 20 columns, 50 body rows. Read offset=nextOffset while hasMore. Keep proof.",
            SheetNoteOperations.preview, SheetNoteOperations.source.keys.toList()),
        definition("halo_sheets_note_save", "Create one local note from the reviewed sheet range. Repeat the exact preview inputs with its proof, omitting offset. A matching existing table returns created false. Never retry an uncertain write automatically.", SheetNoteOperations.save),
        definition("halo_sheets_chart", "Preview local numeric chart points from one exact CSV note revision. Pass one zero-based column and 1–40 strictly increasing absolute zero-based row indices. For example B2 and B4 means column 1, rows [1,3]. Only selected cells with supported numeric display values produce points. Clarify unknown sheet, column or rows; never infer from chart prose. No save or export. Optional focusRow highlights one numeric row in this selection and returns its absolute zero-based index. Optional chartTitle and seriesName are display labels only.", SheetReportContract.source + SheetReportContract.focus + SheetReportContract.labels + SheetReportContract.turn + ("chartKind" to SheetReportContract.kind), SheetReportContract.source.keys.toList()),
        definition("halo_sheets_report_status", "Read the existing Notebook report ID/current revision for an original sheet selection and chart kind. Use after an uncertain save even if the sheet has changed. NO_RECEIPT is not permission to retry. Never creates a report.", SheetReportContract.source + ("chartKind" to SheetReportContract.kind) + SheetReportContract.turn + SheetReportContract.labels, SheetReportContract.source.keys.toList() + listOf("chartKind", "reviewTurnId")),
        definition("halo_sheets_save_report", "Save the exact chart selection as a paged Notebook chart and CSV table. Requires a verified committed chart review turn; never guess reviewTurnId. Read the sheet revision and preview the selected rows first; ask which rows/column if unclear. Supply BAR or LINE. The owner recomputes values locally. Returns the saved report ID and revision, not an exported chart image or file. Never repeat an uncertain write.", SheetReportContract.source + ("chartKind" to SheetReportContract.kind) + SheetReportContract.turn + SheetReportContract.labels, SheetReportContract.source.keys.toList() + listOf("chartKind", "reviewTurnId")),
        definition("halo_sheets_analyze", "Calculate the total, average, highest or lowest of literal numbers in one CSV column at its exact source revision. By default skip blanks, text and formulas. Set displayed=true for locally evaluated visible cells. Optional rows are 1–40 absolute zero-based indices. Optional rowText filters rows. Only highest and lowest return matching zero-based indices. Optional view SERIES returns points. PIVOT groups by groupColumn. EQUAL_SHARES needs groupColumn for participant names, TOTAL, all paid amounts nonnegative down to cents, and a zero for nonpayers. Repeated names combine, extra cents in first appearance order. Read nextOffset via resultOffset. No edits.",
            mapOf("noteId" to id, "revision" to revision, "column" to integer(0, 63), "header" to mapOf("type" to "boolean"),
                "calculation" to enumeration(SheetCalculation.entries.map { it.name }), "rowText" to text(120),
                "view" to SheetReportContract.insight, "groupColumn" to integer(0, 63), "resultOffset" to integer(0, 1999),
                "displayed" to mapOf("type" to "boolean"), "rows" to SheetReportContract.source.getValue("rows")),
            listOf("noteId", "revision", "column", "header", "calculation")),
        definition("halo_sheets_delete", "Delete one row or column from the exact current CSV revision. This is a hard stop and always requires user approval. Indices are zero-based.",
            mapOf("noteId" to id, "revision" to revision, "axis" to enumeration(listOf("ROW", "COLUMN")), "index" to integer(0, 999))),
        definition("halo_text_edit", "Edit the exact observed local document revision. replace_range also requires matching expectedText; CSV row/column/cell edits use zero-based indices. Undo/redo refer only to bounded live-session history and also require the exact revision. Stale writes never refresh or replay. CSV split_text appends new columns for exact rows, column, delimiter. name_range and remove_range use exact name, firstRow, lastRow, firstColumn, lastColumn inclusive and save local bookmarks, outside undo.",
            mapOf("noteId" to id, "revision" to revision, "operation" to enumeration(listOf("replace", "replace_range", "set_cell", "insert_row", "add_row", "sort_rows", "insert_column", "split_text", "name_range", "remove_range", "undo", "redo")), "fields" to editFields)),
        definition("halo_text_export", "Export an exact saved revision to a new managed file. EPUB copies visible text and chapter links without pictures, comments, attachments or layout. Optional bookLanguage defaults to und. PDF uses the saved note page layout, optional page range and explicit includeComments. CSV from a report uses its identified table. To copy a single saved Notes table as literal CSV include tableBlockId and fresh lowercase UUID copyRequest. Never retry an uncertain save. No external share.",
            mapOf("noteId" to id, "revision" to revision, "format" to enumeration(WorkspaceTextFormat.entries.map { it.name } + listOf("PDF", "EPUB")),
                "bookLanguage" to enumeration(com.halo.app.data.workspace.NoteEpub.languages),
                "includeComments" to mapOf("type" to "boolean"), "firstPage" to integer(1,300), "lastPage" to integer(1,300)) + tableTransfer, listOf("noteId", "revision", "format")),
        definition("halo_video_info", "Read exact local video duration, dimensions and audio. No playback. Use Files to prepare linked video. Optional caption preview." + captionHint,
            videoFields, listOf("objectId", "version")),
        definition("halo_video_trim", "After halo_video_info, save a new local MP4, min 500 ms. Mute removes audio. With captionFormat, set mute=false to save ONLY a separate subtitle file. Do not retry an uncertain save." + captionHint,
            videoFields + ("mute" to mapOf("type" to "boolean")), listOf("objectId", "version", "startMs", "endMs", "mute")),
        definition("halo_image_transform", "Transform/convert an exact image into a new local PNG/JPEG. Original is retained. Crop coordinates use thousandths and cannot combine with squareCrop. Light, colour, warmth and contrast range from -100 to 100. Tilt in tenths of a degree straightens with automatic zoom.",
            mapOf("objectId" to id, "version" to version, "recipe" to recipe)),
        definition("halo_image_batch", "Serially transform 1–6 exact images. Creates a durable Notebook receipt before processing; each output and receipt item commit together. Partial/cancelled work is never automatically replayed.",
            mapOf("title" to text(120), "sources" to sources(1), "recipe" to recipe)),
        definition("halo_image_collage", "Combine 2–6 exact source images using canonical horizontal/vertical/grid/hero composition; creates a separate managed output with every exact source link.",
            mapOf("sources" to sources(2), "recipe" to stitch)),
        definition("halo_file_batch_status", "Read a durable local batch receipt and saved per-item output IDs. INTERRUPTED means no active owner, not permission to replay. File availability must be checked before opening.", mapOf("noteId" to id)),
        definition("halo_pdf_page_info", "Read actual page count for an exact supported PDF. Does not read PDF text or claim native editing.", mapOf("objectId" to id, "version" to version)),
        definition("halo_pdf_page_copy", "Save an image-only local PDF from 1–6 unique pages in the requested order. Use the exact version of a Halo-owned PDF and read halo_pdf_page_info first. Pages are one-based. quarterTurns is clockwise 0–3. archive=true makes PDF/A-1b. No original text layer, attachments, OCR or redaction. Use Files for manual masking. Never retry an uncertain save.",
            mapOf("objectId" to id, "version" to version, "archive" to mapOf("type" to "boolean"),
                "pages" to mapOf("type" to "array", "minItems" to 1, "maxItems" to CanvasPdfPageSelection.MAX_PAGES,
                    "items" to schema(mapOf("page" to integer(1, 1_000_000), "quarterTurns" to integer(0, 3)))))),
        definition("halo_pdf_extract_page_image", "Rasterize one exact PDF page into a new source-linked PNG. Original vector/text PDF is unchanged. This is page-image extraction, not a modified PDF.",
            mapOf("objectId" to id, "version" to version, "page" to integer(1, 9999))),
        definition("halo_pdf_annotation_create", "Create a local vector annotation note linked to an exact immutable PDF source. Does not alter or rewrite the PDF.",
            mapOf("objectId" to id, "version" to version, "title" to text(120))),
        definition("halo_pdf_annotation_get", "Read annotation-note revision, exact PDF source and marked pages; optionally a bounded portable Ink page. Omitted Ink is never an empty drawing. No OCR or handwriting recognition.",
            mapOf("noteId" to id, "page" to integer(1, 9999)), listOf("noteId")),
        definition("halo_pdf_annotation_edit", "Replace marks on one page at the exact annotation-note revision using bounded portable Halo Ink. Empty Ink clears that page. Original PDF remains untouched.",
            mapOf("noteId" to id, "revision" to revision, "page" to integer(1, 9999), "ink" to text(262144))),
        definition("halo_pdf_annotation_export_page_image", "Export an exact annotation-note page as a new PNG, retaining original PDF and vector annotation note. Raster output, not native PDF editing.",
            mapOf("noteId" to id, "revision" to revision, "page" to integer(1, 9999))),
        definition("halo_file_attach_canvas", "Create a linked reference card on a Canvas board from an existing Workspace note or file. Source remains authoritative; this does not copy its text or share it externally. Read the exact source revision and Canvas version before attaching; never guess or substitute attachment-list or editor identity tokens.",
            mapOf("canvasId" to (id + ("description" to "Exact target Canvas objectId from halo_workspace_canvases.")),
                "canvasVersion" to (version + ("description" to "Exact observed version for this canvasId from halo_workspace_canvases (or halo_canvas_get). Never infer a Canvas revision.")),
                "objectId" to (id + ("description" to "Exact existing source NOTE or FILE Workspace object ID.")),
                "version" to (version + ("description" to "For an ordinary NOTE, read halo_note_get and pass its numeric revision as a decimal string, not its version or sourceVersion and not halo_note_attachments.version. For a FILE, pass the exact Version value from halo_get_file_metadata. Specialized note documents require their own reader's numeric revision as a decimal string."))))
    )
    private val names by lazy { definitions().map { it.name }.toSet() }
    fun owns(name: String) = name in names
    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        val args = toolCall.arguments
        fun exact(required: Set<String>, optional: Set<String> = emptySet()) = require(args.keys.containsAll(required) && args.keys.all { it in required || it in optional })
        fun string(key: String) = args[key] as? String ?: error("Expected text")
        fun id(key: String) = string(key).also { require(WorkspaceActionIds.isValid(it)) }
        fun number(key: String, min: Int = 1, max: Int = Int.MAX_VALUE, default: Int? = null): Int =
            if (key !in args && default != null) default else exactInteger(args[key], min, max)
        fun source() = WorkspaceFileVersion(id("objectId"), string("version"))
        fun success(value: JSONObject) = ToolExecutionResult.Success(toolCall.id, toolCall.functionName, value.toString())
        try {
            val local = kotlinx.coroutines.currentCoroutineContext()[RunToolScope]?.targetIsLocal != false &&
                com.halo.sdk.provider.RemoteDispatchContext.provenance.get() == null
            if (toolCall.functionName in setOf("halo_text_import", "halo_video_info", "halo_video_trim", "halo_pdf_page_info", "halo_pdf_page_copy") && !permitsSheet(id("objectId"), local))
                return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Source access is unavailable.", ToolRejectionKind.PERMISSION_REQUIRED)
            if (toolCall.functionName in setOf("halo_text_get", "halo_sheets_analyze", "halo_text_export") && !permitsSheet(id("noteId"), local))
                return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Source access is unavailable.", ToolRejectionKind.PERMISSION_REQUIRED)
            if ("captionFormat" in args && toolCall.functionName in setOf("halo_video_info", "halo_video_trim")) {
                if ("captionId" in args && !permitsSheet(id("captionId"), local))
                    return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Caption access is unavailable.", ToolRejectionKind.PERMISSION_REQUIRED)
                val save = toolCall.functionName == "halo_video_trim"
                val result = VideoCaptionOperations(tools.media.video, permitsSheet, ::exactInteger)
                    .apply(source(), args, save, local, ::file)
                return if (!save) success(result) else ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                    result.toString(), com.halo.runtime.cognition.agent.ActionTruth.CONFIRMED)
            }
            return when (toolCall.functionName) {
                "halo_file_tool_capabilities" -> { exact(emptySet()); success(JSONObject().put("capabilities", JSONArray().apply {
                    WorkspaceFileToolCatalog.capabilities.forEach { put(JSONObject().put("id", it.id).put("state", it.state.name).put("limits", it.limits)) }
                })) }
                "halo_file_tools_open" -> {
                    exact(emptySet(), setOf("objectId")); val request = tools.requestOpen(if ("objectId" in args) id("objectId") else null)
                    ToolExecutionResult.Success(toolCall.id, toolCall.functionName, JSONObject().put("requestId", request.id).put("state", "DISPATCHED").toString(),
                        com.halo.runtime.cognition.agent.ActionTruth.DISPATCHED)
                }
                "halo_text_create" -> if ("tableBlockId" in args) {
                    exact(setOf("title", "format", "noteId", "revision", "tableBlockId", "copyRequest"))
                    require(string("format") == "CSV")
                    val note = id("noteId")
                    if (!permitsSheet(note, local)) return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName,
                        "Source access is unavailable.", ToolRejectionKind.PERMISSION_REQUIRED)
                    val saved = tools.text.createTableSheet(note, number("revision").toLong(), id("tableBlockId"),
                        string("title"), string("copyRequest")) { check(permitsSheet(note, local)) }
                    ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        document(saved).toString(), com.halo.runtime.cognition.agent.ActionTruth.CONFIRMED)
                } else {
                    exact(setOf("title", "format"), setOf("text"))
                    success(document(tools.text.create(string("title"), WorkspaceTextFormat.valueOf(string("format")),
                        if ("text" in args) string("text") else "")))
                }
                "halo_text_import" -> { exact(setOf("objectId", "version")); success(document(tools.text.import(id("objectId"), string("version")))) }
                "halo_text_get" -> {
                    exact(setOf("noteId"), setOf("offset", "length", "includeRanges")); val current = requireNotNull(tools.text.get(id("noteId")))
                    val offset = number("offset", 0, current.text.length, 0); val length = number("length", 1, 4000, 3500)
                    val end = minOf(current.text.length, offset + length)
                    val result = document(current)
                    if ("includeRanges" in args && args["includeRanges"] as Boolean) {
                        require(current.format == WorkspaceTextFormat.CSV)
                        result.put("ranges", JSONArray(tools.text.sheetBookmarks(current.id).map { it.json() }))
                    }
                    success(result.put("offset", offset).put("text", current.text.substring(offset, end)).put("totalChars", current.text.length).put("hasMore", end < current.text.length))
                }
                "halo_sheets_note_preview", "halo_sheets_note_save" -> {
                    val write = toolCall.functionName == "halo_sheets_note_save"
                    if (!permitsSheet(id("noteId"), local)) return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName,
                        "Source access is unavailable.", ToolRejectionKind.PERMISSION_REQUIRED)
                    val value = SheetNoteOperations.apply(tools.text, args, write, ::exactInteger) {
                        check(permitsSheet(it, local))
                    }
                    if (write) ToolExecutionResult.Success(toolCall.id, toolCall.functionName, value.toString(),
                        com.halo.runtime.cognition.agent.ActionTruth.CONFIRMED)
                    else success(value)
                }
                "halo_sheets_chart", "halo_sheets_save_report", "halo_sheets_report_status" -> {
                    val save = toolCall.functionName == "halo_sheets_save_report"
                    val status = toolCall.functionName == "halo_sheets_report_status"
                    val focus = if (save || status) emptySet() else SheetReportContract.focus.keys
                    exact(SheetReportContract.source.keys + (if (save || status) setOf("chartKind", "reviewTurnId") else emptySet()),
                        SheetReportContract.labels.keys + "reviewTurnId" + "chartKind" + focus)
                    if ("chartKind" in args) SheetChartKind.valueOf(string("chartKind"))
                    val labels = SheetReportLabels(args["chartTitle"]?.let { string("chartTitle") }, args["seriesName"]?.let { string("seriesName") })
                    if ("reviewTurnId" in args && (!WorkspaceActionIds.isValid(string("reviewTurnId")) || !reviewAllowed(toolCall)))
                        return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Reopen the original chart review.", ToolRejectionKind.PERMISSION_REQUIRED)
                    val rows = args["rows"] as? List<*> ?: error("Expected row indices")
                    require(rows.size in 1..SheetChartSelection.MAX_ROWS)
                    fun index(value: Any?): Int = (value as? Number)?.toString()?.toBigDecimalOrNull()?.intValueExact() ?: error("Expected integer")
                    val selection = SheetChartSelection(id("noteId"), index(args["revision"]).toLong(), index(args["column"]), rows.map(::index))
                    if (!permitsSheet(selection.noteId, local)) return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName,
                        "This sheet is unavailable under the current access policy.", ToolRejectionKind.PERMISSION_REQUIRED)
                    if (save) ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        tools.text.sheetReports.save(selection, SheetChartKind.valueOf(string("chartKind")), labels).toString(),
                        com.halo.runtime.cognition.agent.ActionTruth.CONFIRMED)
                    else if (status) success(tools.text.sheetReports.lookup(selection, SheetChartKind.valueOf(string("chartKind")), labels))
                    else {
                        val chart = tools.text.sheetReports.preview(selection)
                        val result = chart.json()
                        if ("focusRow" in args) {
                            val row = index(args["focusRow"])
                            require(chart.points.any { it.row == row })
                            result.put("focusRow", row)
                        }
                        success(result)
                    }
                }
                "halo_sheets_analyze" -> {
                    exact(setOf("noteId", "revision", "column", "header", "calculation"), setOf("rowText", "displayed", "rows", "view", "groupColumn", "resultOffset"))
                    val current = tools.text.current(id("noteId"), number("revision").toLong())
                    require(current.format == WorkspaceTextFormat.CSV)
                    val selected = if ("rows" in args) (args["rows"] as List<*>).map {
                        (it as Number).toString().toBigDecimal().intValueExact()
                    }.also { require(it.size in 1..SheetChartSelection.MAX_ROWS && it.zipWithNext().all { (a,b) -> a < b }) }.toSet() else null
                    val displayed = if ("displayed" in args) args["displayed"] as Boolean else false
                    val table = WorkspaceCsv.parse(current.text)
                    val column = number("column", 0, 63)
                    val header = args["header"] as Boolean
                    val operation = SheetCalculation.valueOf(string("calculation"))
                    val filter = if ("rowText" in args) string("rowText") else ""
                    val view = if ("view" in args) SheetInsight.valueOf(string("view")) else null
                    require(view != null || ("groupColumn" !in args && "resultOffset" !in args))
                    val result = view?.let { table.insight(it, column, if ("groupColumn" in args) number("groupColumn", 0, 63) else null,
                        header, operation, selected, displayed, filter) }
                    val answer = result?.answer ?: table.calculate(column, header, operation, filter, displayed, selected)
                    val output = document(current).put("calculation", answer.operation.name)
                        .put("value", answer.value?.stripTrailingZeros()?.toPlainString() ?: JSONObject.NULL)
                        .put("displayed", displayed).put("skipped", JSONObject(answer.skipped.entries.take(40).associate { it.toPair() }))
                        .put("skippedCount", answer.skipped.size).put("skippedTruncated", answer.skipped.size > 40)
                        .put("matchingRows", JSONArray(answer.matchingRows.take(100)))
                        .put("matchingRowsTruncated", answer.matchingRows.size > 100)
                        .put("numbersCount", answer.numbers.size)
                    if (result != null) output.addSheetRecords(requireNotNull(view), result, number("resultOffset", 0, 1999, 0))
                    success(output)
                }
                "halo_sheets_delete" -> {
                    exact(setOf("noteId", "revision", "axis", "index"))
                    val command = when (string("axis")) {
                        "ROW" -> WorkspaceCsvCommand.DeleteRow(number("index", 0, WorkspaceCsv.MAX_ROWS - 1))
                        "COLUMN" -> WorkspaceCsvCommand.DeleteColumn(number("index", 0, WorkspaceCsv.MAX_COLUMNS - 1))
                        else -> error("Choose a row or a column")
                    }
                    success(document(tools.text.editCsv(id("noteId"), number("revision").toLong(), command)))
                }
                "halo_text_edit" -> {
                    exact(setOf("noteId", "revision", "operation", "fields")); val note = id("noteId"); val revision = number("revision").toLong(); val fields = objectFields(args["fields"])
                    fun fields(vararg keys: String) = require(fields.keys == keys.toSet())
                    fun value(key: String) = fields[key] as? String ?: error("Expected text")
                    fun index(key: String) = exactInteger(fields[key], 0, 200000)
                    val changed = when (string("operation")) {
                        "name_range", "remove_range" -> {
                            fields("name", "firstRow", "lastRow", "firstColumn", "lastColumn")
                            tools.text.updateSheetBookmark(note, revision, SheetBookmark(value("name"), index("firstRow"),
                                index("lastRow"), index("firstColumn"), index("lastColumn")), string("operation") == "remove_range")
                        }
                        "undo" -> { fields(); tools.text.undo(note, revision) }
                        "redo" -> { fields(); tools.text.redo(note, revision) }
                        "replace" -> { fields("text"); tools.text.replace(note, revision, value("text")) }
                        "replace_range" -> { fields("start", "end", "expectedText", "replacement"); tools.text.replaceRange(note, revision, index("start"), index("end"), value("expectedText"), value("replacement")) }
                        else -> {
                            val command = when (string("operation")) {
                                "split_text" -> {
                                    fields("column", "rows", "delimiter")
                                    val rows = fields["rows"] as List<*>
                                    require(rows.size in 1..WorkspaceCsv.MAX_ROWS)
                                    val selected = rows.map { exactInteger(it, 0, WorkspaceCsv.MAX_ROWS - 1) }.toSet()
                                    require(selected.size == rows.size)
                                    WorkspaceCsvCommand.SplitText(index("column"), selected, value("delimiter"))
                                }
                                "set_cell" -> { fields("row", "column", "value"); WorkspaceCsvCommand.SetCell(index("row"), index("column"), value("value")) }
                                "add_row" -> { fields(); WorkspaceCsvCommand.AddRow }
                                "sort_rows" -> { fields("column", "header", "descending")
                                    WorkspaceCsvCommand.SortRows(index("column"), fields["header"] as Boolean, fields["descending"] as Boolean) }
                                "insert_row" -> { fields("index"); WorkspaceCsvCommand.InsertRow(index("index")) }
                                "insert_column" -> { fields("index"); WorkspaceCsvCommand.InsertColumn(index("index")) }
                                else -> error("Unsupported edit")
                            }; tools.text.editCsv(note, revision, command)
                        }
                    }; success(document(changed))
                }
                "halo_text_export" -> {
                    val required = setOf("noteId", "revision", "format")
                    val exported = if (string("format") == "PDF") {
                        exact(required + "includeComments", setOf("firstPage", "lastPage"))
                        tools.text.exportPaginatedNote(id("noteId"), number("revision").toLong(), args["includeComments"] as Boolean,
                            args["firstPage"]?.let { number("firstPage", 1, 300) }, args["lastPage"]?.let { number("lastPage", 1, 300) })
                    } else if (string("format") == "EPUB") {
                        exact(required, setOf("bookLanguage"))
                        tools.text.exportReadingCopy(id("noteId"), number("revision").toLong(),
                            if ("bookLanguage" in args) string("bookLanguage") else "und")
                    } else if ("tableBlockId" in args) {
                        exact(required + setOf("tableBlockId", "copyRequest"))
                        require(string("format") == "CSV")
                        val note = id("noteId")
                        tools.text.exportTable(note, number("revision").toLong(), id("tableBlockId"),
                            string("copyRequest")) { check(permitsSheet(note, local)) }
                    } else { exact(required); tools.text.exportNote(id("noteId"), number("revision").toLong(), WorkspaceTextFormat.valueOf(string("format"))) }
                    ToolExecutionResult.Success(toolCall.id, toolCall.functionName, file(exported).toString(), com.halo.runtime.cognition.agent.ActionTruth.CONFIRMED)
                }
                "halo_video_info" -> {
                    exact(setOf("objectId", "version"))
                    val video = source()
                    success(JSONObject().put("objectId", video.objectId).put("version", video.version).video(tools.media.video.info(video)))
                }
                "halo_video_trim" -> {
                    exact(setOf("objectId", "version", "startMs", "endMs", "mute"))
                    val cut = VideoCut(number("startMs", 0, VIDEO_DURATION_LIMIT - 1),
                        number("endMs", VIDEO_MINIMUM, VIDEO_DURATION_LIMIT), args["mute"] as Boolean)
                    val result = tools.media.video.trim(source(), cut)
                    success(file(result.file).video(result.details))
                }
                "halo_image_transform" -> { exact(setOf("objectId", "version", "recipe")); success(file(tools.media.transform(source(), imageRecipe(objectFields(args["recipe"]))))) }
                "halo_image_batch" -> { exact(setOf("title", "sources", "recipe")); success(receipt(tools.media.batch(string("title"), sources(args["sources"]), imageRecipe(objectFields(args["recipe"]))))) }
                "halo_image_collage" -> { exact(setOf("sources", "recipe")); success(file(tools.media.collage(sources(args["sources"]), stitchRecipe(objectFields(args["recipe"]))))) }
                "halo_file_batch_status" -> { exact(setOf("noteId")); success(receipt(tools.receipts.get(id("noteId")))) }
                "halo_pdf_page_info" -> { exact(setOf("objectId", "version")); success(JSONObject().put("pages", tools.media.pdfPageCount(source())).put("nativePdfEditing", false)) }
                "halo_pdf_page_copy" -> {
                    exact(setOf("objectId", "version", "pages", "archive"))
                    val order = pdfCopyOrder(args["pages"])
                    val archive = args["archive"] as Boolean
                    val saved = tools.media.pdfCopies.compose(source(), order, archive)
                    val receipt = file(saved).put("pages", JSONArray(order.numbers)).put("imageOnly", true)
                        .put("archive", archive).put("masked", false)
                    ToolExecutionResult.Success(toolCall.id, toolCall.functionName, receipt.toString(),
                        com.halo.runtime.cognition.agent.ActionTruth.CONFIRMED)
                }
                "halo_pdf_extract_page_image" -> { exact(setOf("objectId", "version", "page")); success(file(tools.media.extractPdfPageImage(source(), number("page", 1, 9999)))) }
                "halo_pdf_annotation_create" -> { exact(setOf("objectId", "version", "title")); success(annotation(tools.annotations.create(source(), string("title")))) }
                "halo_pdf_annotation_get" -> {
                    exact(setOf("noteId"), setOf("page")); val note = requireNotNull(tools.annotations.get(id("noteId"))); val result = annotation(note)
                    if ("page" in args) {
                        val ink = note.markup.pages[number("page", 1, 9999)].orEmpty()
                        result.put("inkChars", ink.length).put("inkOmitted", ink.length > 6000)
                        if (ink.length <= 6000) result.put("ink", ink)
                    }; success(result)
                }
                "halo_pdf_annotation_edit" -> { exact(setOf("noteId", "revision", "page", "ink")); success(annotation(tools.annotations.setPage(id("noteId"), number("revision").toLong(), number("page", 1, 9999), string("ink")))) }
                "halo_pdf_annotation_export_page_image" -> { exact(setOf("noteId", "revision", "page")); success(file(tools.annotations.exportPageImage(id("noteId"), number("revision").toLong(), number("page", 1, 9999)))) }
                "halo_file_attach_canvas" -> { exact(setOf("canvasId", "canvasVersion", "objectId", "version")); success(JSONObject().put("nodeId", tools.attachToCanvas(id("canvasId"), id("objectId"), string("version"), string("canvasVersion")))) }
                else -> ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName, "Unsupported file action", ToolRejectionKind.TOOL_UNKNOWN)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { return ToolExecutionResult.Rejected(toolCall.id, toolCall.functionName,
            "File tools could not complete this action. Check the exact source version, supported format and limits; completed batch outputs remain in the receipt.", ToolRejectionKind.INVALID_ARGUMENTS) }
    }
    private fun document(value: WorkspaceTextDocument) = JSONObject().put("noteId", value.id).put("revision", value.revision).put("format", value.format.name).put("title", value.document.title)
        .put("canUndo", tools.text.historyStatus(value.id, value.revision).canUndo).put("canRedo", tools.text.historyStatus(value.id, value.revision).canRedo)
    private fun JSONObject.video(details: VideoDetails) = put("durationMs", details.durationMs)
        .put("width", details.width).put("height", details.height).put("audio", details.audio)
    private fun file(value: WorkspaceFile) = JSONObject().put("objectId", value.objectId.value).put("version", value.version).put("name", value.displayName).put("mimeType", value.mimeType)
    private fun annotation(value: WorkspacePdfAnnotations) = JSONObject().put("noteId", value.id).put("revision", value.revision)
        .put("pdfSourceId", value.source.objectId).put("pdfSourceVersion", value.source.version).put("markedPages", JSONArray(value.markup.pages.keys.sorted())).put("nativePdfEditing", false)
    private fun receipt(value: WorkspaceBatchReceipt) = JSONObject().put("noteId", value.id).put("revision", value.revision).put("state", value.phase.name)
        .put("items", JSONArray().apply { value.items.forEach { put(JSONObject().put("sourceId", it.source.objectId).put("state", it.phase.name)
            .put("outputId", it.output?.objectId ?: JSONObject.NULL).put("outputVersion", it.output?.version ?: JSONObject.NULL)) } })
    private fun objectFields(value: Any?): Map<String, Any?> {
        require(value is Map<*, *> && value.keys.all { it is String })
        return value.entries.associate { it.key as String to it.value }
    }
    private fun JSONObject.addSheetRecords(kind: SheetInsight, result: SheetInsightResult, offset: Int) {
        val points = kind == SheetInsight.SERIES
        val count = if (points) result.answer.numbers.size else result.groups.size + result.transfers.size
        require(offset == 0 || offset in 1 until count)
        val end = minOf(offset + 20, count)
        val records = JSONArray()
        for (index in offset until end) {
            val item = JSONObject()
            if (points) {
                val point = result.answer.numbers[index]
                item.put("type", "POINT").put("row", point.row).put("amount", point.value.toPlainString())
            } else if (index < result.groups.size) {
                val group = result.groups[index]
                item.put("type", "GROUP").put("name", group.name).put("count", group.values.size)
                    .put("amount", group.value.toPlainString()).put("row", group.values.first().row)
                result.shares[group.name]?.let { item.put("share", it.toPlainString()) }
            } else {
                val transfer = result.transfers[index - result.groups.size]
                item.put("type", "TRANSFER").put("from", transfer.from).put("to", transfer.to)
                    .put("amount", transfer.amount.toPlainString())
            }
            records.put(item)
        }
        put("view", kind.name).put("records", records)
        if (end < count) put("nextOffset", end)
    }

    private fun exactInteger(value: Any?, min: Int, max: Int): Int {
        require(value is Number); val number = value.toDouble()
        require(number.isFinite() && number % 1.0 == 0.0 && number in min.toDouble()..max.toDouble())
        return number.toInt()
    }
    internal fun pdfCopyOrder(value: Any?): PdfCopyOrder {
        require(value is List<*> && value.size in 1..CanvasPdfPageSelection.MAX_PAGES)
        return PdfCopyOrder(value.map { item ->
            val stage = objectFields(item)
            require(stage.keys == setOf("page", "quarterTurns"))
            PdfCopyPage(exactInteger(stage["page"], 1, 1_000_000), exactInteger(stage["quarterTurns"], 0, 3))
        })
    }

    private fun sources(value: Any?): List<WorkspaceFileVersion> {
        require(value is List<*> && value.size in 1..6)
        return value.map { row -> val fields = objectFields(row); require(fields.keys == setOf("objectId", "version"))
            WorkspaceFileVersion(fields["objectId"] as String, fields["version"] as String) }
    }
    private fun imageRecipe(fields: Map<String, Any?>): CanvasImageRecipe {
        require(fields.values.none { it == null })
        require(fields.keys.all { it in setOf("quarterTurns", "mirror", "squareCrop", "maxEdge", "format", "crop", "light", "colour", "warmth", "contrast", "tilt") })
        fun flag(key: String) = if (key in fields) fields[key] as Boolean else false
        val crop = fields["crop"]?.let { value -> val rect = objectFields(value); require(rect.keys == setOf("x", "y", "width", "height"))
            CanvasImageCrop(exactInteger(rect["x"], 0, 999), exactInteger(rect["y"], 0, 999), exactInteger(rect["width"], 1, 1000), exactInteger(rect["height"], 1, 1000)) }
        fun correction(name: String, cap: Int = 100) = fields[name]?.let { exactInteger(it, -cap, cap) } ?: 0
        return CanvasImageRecipe(if ("quarterTurns" in fields) exactInteger(fields["quarterTurns"], 0, 3) else 0,
            flag("mirror"), flag("squareCrop"), if ("maxEdge" in fields) exactInteger(fields["maxEdge"], 512, 4096) else 2048,
            fields["format"]?.let { CanvasImageFormat.valueOf(it as String) } ?: CanvasImageFormat.PNG, crop,
            PhotoTuning(correction("light"), correction("colour"), correction("warmth"), correction("contrast"), correction("tilt", 450)))
    }
    private fun stitchRecipe(fields: Map<String, Any?>): CanvasStitchRecipe {
        require(fields.values.none { it == null })
        require(fields.keys.all { it in setOf("mode", "gap", "maxEdge", "format", "background") })
        return CanvasStitchRecipe(fields["mode"]?.let { CanvasStitchMode.valueOf(it as String) } ?: CanvasStitchMode.GRID,
            if ("gap" in fields) exactInteger(fields["gap"], 0, 24) else 8,
            if ("maxEdge" in fields) exactInteger(fields["maxEdge"], 1024, 4096) else 2048,
            fields["format"]?.let { CanvasImageFormat.valueOf(it as String) } ?: CanvasImageFormat.PNG,
            fields["background"]?.let { CanvasStitchBackground.valueOf(it as String) } ?: CanvasStitchBackground.WHITE)
    }
}
