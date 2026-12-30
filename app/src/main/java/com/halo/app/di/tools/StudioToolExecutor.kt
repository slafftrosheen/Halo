package com.halo.app.di.tools

import com.halo.app.data.studio.*
import com.halo.app.data.workspace.CanvasImageFormat
import com.halo.app.data.workspace.InkBrushPresets
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import com.halo.sdk.provider.ToolDefinition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject

/** Data-only adapter onto the same local Studio commands used by touch controls. */
class StudioToolExecutor(private val studio: StudioService) : ToolExecutor {
    private val text = mapOf("type" to "string", "maxLength" to 120)
    private val id = mapOf("type" to "string", "pattern" to "^[A-Za-z0-9_-]{1,100}$")
    private val revision = mapOf("type" to "integer", "minimum" to 1, "maximum" to 9_007_199_254_740_991L)
    private fun schema(properties: Map<String, Any>, required: List<String> = properties.keys.toList()) =
        mapOf("type" to "object", "properties" to properties, "required" to required, "additionalProperties" to false)
    private fun definition(name: String, description: String, properties: Map<String, Any>, required: List<String> = properties.keys.toList()) =
        ToolDefinition(name, name, description, schema(properties, required))
    private val rect = schema(mapOf("x" to mapOf("type" to "integer", "minimum" to -1000, "maximum" to 2000),
        "y" to mapOf("type" to "integer", "minimum" to -1000, "maximum" to 2000),
        "width" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 3000),
        "height" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 3000)))
    private val changes: Map<String, Any> = mapOf(
        "name" to text, "text" to mapOf("type" to "string", "maxLength" to 2000),
        "color" to mapOf("type" to "string", "pattern" to "^#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?$"),
        "visible" to mapOf("type" to "boolean"), "locked" to mapOf("type" to "boolean"),
        "opacity" to mapOf("type" to "integer", "minimum" to 0, "maximum" to 1000),
        "rotation" to mapOf("type" to "integer", "minimum" to -360, "maximum" to 360),
        "fontSize" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 1000),
        "strokeWidth" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 100),
        "brightness" to mapOf("type" to "integer", "minimum" to -1000, "maximum" to 1000),
        "contrast" to mapOf("type" to "integer", "minimum" to 0, "maximum" to 3000),
        "saturation" to mapOf("type" to "integer", "minimum" to 0, "maximum" to 3000),
        "bounds" to rect, "mask" to mapOf("anyOf" to listOf(rect, mapOf("type" to "null"))))
    private val coordinate = mapOf("type" to "integer", "minimum" to 0, "maximum" to 1000)
    private val percent = mapOf("type" to "integer", "minimum" to 0, "maximum" to 100)
    private val pixelFields = mapOf(
        "selectionId" to id,
        "effect" to mapOf("type" to "string", "enum" to StudioRetouchKind.entries.map { it.id }),
        "shape" to mapOf("type" to "string", "enum" to listOf("rectangle", "ellipse", "lasso", "wand", "subject", "sky", "colour_range", "refine_edge")),
        "points" to mapOf("type" to "array", "minItems" to 1, "maxItems" to 384,
            "items" to schema(mapOf("x" to coordinate, "y" to coordinate))),
        "feather" to mapOf("type" to "integer", "minimum" to 0, "maximum" to 200),
        "combine" to mapOf("type" to "string", "enum" to listOf("REPLACE", "ADD", "SUBTRACT")),
        "tolerance" to percent, "contiguous" to mapOf("type" to "boolean"), "sampleAll" to mapOf("type" to "boolean"),
        "falloff" to percent, "shift" to mapOf("type" to "integer", "minimum" to -50, "maximum" to 50),
        "edgeRefine" to mapOf("type" to "integer", "minimum" to 0, "maximum" to 10),
        "strength" to percent, "radius" to mapOf("type" to "integer", "minimum" to 4, "maximum" to 120),
        "wetMix" to mapOf("type" to "boolean"),
    )
    private val fraction = mapOf("type" to "number", "minimum" to 0, "maximum" to 1)
    private val angle = mapOf("type" to "number", "minimum" to -360, "maximum" to 360)
    private val vector = schema(mapOf(
        "kind" to mapOf("type" to "string", "enum" to StudioShape.entries.map { it.name }),
        "closed" to mapOf("type" to "boolean"),
        "corners" to mapOf("type" to "array", "minItems" to 4, "maxItems" to 4,
            "items" to mapOf("type" to "number", "minimum" to 0, "maximum" to .5)),
        "sides" to mapOf("type" to "integer", "minimum" to 3, "maximum" to 60),
        "innerRadius" to mapOf("type" to "number", "minimum" to .05, "maximum" to 1),
        "startAngle" to angle, "sweep" to angle,
        "stroke" to mapOf("type" to "number", "minimum" to .001, "maximum" to .5),
        "dash" to mapOf("type" to "boolean"),
        "nodes" to mapOf("type" to "array", "minItems" to 2, "maxItems" to 128, "items" to schema(
            listOf("x", "y", "inX", "inY", "outX", "outY").associateWith { fraction }, listOf("x", "y"))),
    ), listOf("kind"))
    private val tone = schema(StudioTone().fields.keys.associateWith { key ->
        val range = when (key) {
            "gamma" -> 20..400
            "black" -> 0..254
            "white" -> 1..255
            "hue" -> -180..180
            "chroma", "lightness" -> -100..100
            "darkRgb", "lightRgb" -> 0..0xffffff
            "mix" -> 0..100
            else -> 0..255
        }
        mapOf("type" to "integer", "minimum" to range.first, "maximum" to range.last)
    }, emptyList())
    private val fields = schema(changes + mapOf(
        "horizontal" to mapOf("type" to "string", "enum" to StudioHorizontalAlignment.entries.map { it.name }),
        "vertical" to mapOf("type" to "string", "enum" to StudioVerticalAlignment.entries.map { it.name }),
        "offsetX" to mapOf("type" to "integer", "minimum" to -3000, "maximum" to 3000),
        "offsetY" to mapOf("type" to "integer", "minimum" to -3000, "maximum" to 3000),
        "otherLayerId" to id,
        "shapeOperation" to mapOf("type" to "string", "enum" to StudioShapeOperation.entries.map { it.name }),
        "keepSources" to mapOf("type" to "boolean"),
        "contour" to mapOf("type" to "integer", "minimum" to 0, "maximum" to StudioVectorGeometry.MAX_CONTOURS - 1),
        "node" to mapOf("type" to "integer", "minimum" to 0, "maximum" to StudioVectorGeometry.MAX_CONTOUR_NODES - 1),
        "control" to mapOf("type" to "string", "enum" to StudioPathControl.entries.map { it.name }),
        "x" to fraction, "y" to fraction,
        "fraction" to mapOf("type" to "number", "minimum" to .01, "maximum" to .99),
        "vector" to vector, "dpi" to mapOf("type" to "integer", "minimum" to 36, "maximum" to 1200),
        "layerId" to mapOf("anyOf" to listOf(id, mapOf("type" to "null"))),
        "changes" to schema(changes, emptyList()), "tone" to tone,
        "ink" to mapOf("type" to "string", "maxLength" to 262144),
        "index" to mapOf("type" to "integer", "minimum" to 0, "maximum" to 31),
        "objectId" to id, "version" to revision,
        "sourceVersion" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 200),
        "width" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 4096),
        "height" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 4096),
        "quarterTurns" to mapOf("type" to "integer", "minimum" to 0, "maximum" to 3),
        "mirror" to mapOf("type" to "boolean"), "squareCrop" to mapOf("type" to "boolean"),
        "maxEdge" to mapOf("type" to "integer", "enum" to listOf(512, 1024, 2048, 4096)),
        "format" to mapOf("type" to "string", "enum" to listOf("PNG", "JPEG")),
        "crop" to mapOf("anyOf" to listOf(rect, mapOf("type" to "null")))) + pixelFields, emptyList())
    private val boardFields = mapOf("canvasId" to id, "canvasVersion" to mapOf("type" to "string", "pattern" to "^canvas:[1-9][0-9]{0,9}$"))
    private val frameFields = boardFields + ("nodeId" to id)
    override fun definitions() = listOf(
        definition("halo_studio_open", "Request presentation of an exact existing Studio project. For a design frame also supply canvasId, canvasVersion, nodeId and project revision together. Dispatch does not prove the page rendered.", mapOf("projectId" to id, "revision" to revision) + frameFields, listOf("projectId")),
        definition("halo_studio_ai_draft", "Request user review of an AI edit to an exact Studio revision. Opens the existing provider/privacy/spend review; does not generate or send pixels by itself. A kept result is a separate copy. Never infer provider billing from proposal status.",
            mapOf("projectId" to id, "revision" to revision, "prompt" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 4000))),
        definition("halo_studio_status", "Read a transient Studio presentation/proposal receipt. UNKNOWN after process death or expiry of retained history; never replay an uncertain action. Proposal disposition does not confirm provider billing.", mapOf("requestId" to id)),
        definition("halo_studio_current", "Read the project currently attached to Halo Studio UI, if any. This is a Studio document reference, not proof of OS foreground or file contents.", emptyMap()),
        definition("halo_studio_list", "Find saved local Studio projects. postersOnly=true searches the Canvas poster library. Results contain IDs and current revisions, never pixels.",
            mapOf("query" to mapOf("type" to "string", "maxLength" to 200), "postersOnly" to mapOf("type" to "boolean")), emptyList()),
        definition("halo_studio_create", "Create a separate local layered Studio project. Use preset CANVAS_POSTER for a fixed 1080 by 1440 Canvas poster, not an ordinary board. Optional sourceId/sourceVersion together create a new project from that exact image; cannot combine with preset/dimensions. No provider or network. Originals remain unchanged.",
            mapOf("title" to text, "handoffId" to id, "sourceId" to id, "sourceVersion" to mapOf("type" to "string", "minLength" to 1, "maxLength" to 200), "width" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 4096),
                "height" to mapOf("type" to "integer", "minimum" to 1, "maximum" to 4096),
                "preset" to mapOf("type" to "string", "enum" to StudioPreset.entries.map { it.name })), listOf("title")),
        definition("halo_studio_get", "Read Studio layer IDs and the current project revision. Alternatively pass only projectId and previewRevision to render-check that exact revision locally. Returns dimensions, not pixels, display or export. Pass vectorLayerId to read one editable path, with optional zero-based contour and nodeOffset. Path nodes and handles use 0 to 1 coordinates within that layer. Set includeBrushes=true with the project summary to discover available local preset IDs and versions for styled Ink.", mapOf(
            "projectId" to id, "previewRevision" to revision, "vectorLayerId" to id,
            "includeBrushes" to mapOf("type" to "boolean"),
            "contour" to mapOf("type" to "integer", "minimum" to 0, "maximum" to StudioVectorGeometry.MAX_CONTOURS - 1),
            "nodeOffset" to mapOf("type" to "integer", "minimum" to 0, "maximum" to StudioVectorGeometry.MAX_CONTOUR_NODES - 1),
        ), listOf("projectId")),
        definition("halo_studio_edit", "Edit a local draft using its exact observed revision. Bounds/mask/crop use thousandths. Add requires name; add_text also text; add_ink/set_ink use bounded portable Ink encoding. add_shape/edit_shape accept vector kind and geometry: corners starting at top left clockwise, sides, innerRadius, startAngle, nonzero signed sweep, stroke, dash, closed and path nodes. A same-kind edit preserves omitted geometry. Use duplicate_layer with layerId and optional name to make an editable copy directly above the unlocked source. Use position_layer with layerId and horizontal and/or vertical alignment of its unrotated frame to the artboard. Optional signed offsetX and offsetY in artboard thousandths apply after alignment, or nudge without alignment. The receipt gives the selected layer ID. update_layer uses layerId and changes; transforms are global. adjust_photo takes layerId and tone for the entire image. Use partial settings. gamma in hundredths, curve outputs shadows/middle/lights at 64/128/192, chroma and lightness relative, hue in degrees, gradient endpoints darkRgb/lightRgb in 24-bit RGB and mix in percent. Optional name keeps a new editable layer and hides the original. Local pixel tools require the project open in Studio. select_pixels takes shape and explicit points in thousandths (two corners, lasso vertices, or a wand seed; subject can infer a foreground without points). Sky estimates blue sky connected to the top edge, or flood-fills one tapped colour. colour_range takes 1 to 8 samples, tolerance and falloff percentages. refine_edge applies shift (-50..50) and feather in pixels to the active mask. Read selectionId again before edits. Pass it for refine_edge or retouch_pixels when there is a selection. Retouch creates a named raster layer from the selected layer and hides the original. Set name, effect, strength (1..100). patch uses source then target points, liquify_gentle uses drag endpoints, frequency_soften takes no points. Optional radius is 4..120 artboard pixels. lut_import needs a pinned .cube objectId and sourceVersion and no points or radius. Smudge takes an explicit points path. Ask for a gesture or explicit coordinates when needed. Copy and erase act on the current pixel selection. Use combine_shapes with layerId as the target, otherLayerId, and WELD, TRIM, or INTERSECT as shapeOperation. TRIM removes the second shape from the target. Sources are kept hidden by default. For path edits use zero-based contour and node indexes and explicit 0 to 1 coordinates. Read vectorLayerId first. Stale revisions are rejected.",
            mapOf("projectId" to id, "revision" to revision, "operation" to mapOf("type" to "string", "enum" to listOf(
                "add_text", "add_rectangle", "add_ellipse", "add_ink", "set_ink", "adjust_photo", "update_layer", "delete_layer", "duplicate_layer", "move_layer", "position_layer", "select_layer",
                "transform", "resize", "background", "undo", "redo", "restore_version", "import_image", "delete_selected_ink",
                "select_pixels", "clear_pixel_selection", "copy_selected_pixels", "erase_selected_pixels", "smudge_pixels", "retouch_pixels",
                "add_shape", "edit_shape", "set_resolution", "combine_shapes", "move_path_node",
                "split_path_segment", "delete_path_node", "reverse_path_contour")), "fields" to fields)),
        definition("halo_studio_save", "Save a local draft as a version, save a separate copy, rename, or discard draft changes. Copy/rename require title. Exact revision required.",
            mapOf("projectId" to id, "revision" to revision, "action" to mapOf("type" to "string", "enum" to listOf("save", "copy", "rename", "discard")),
                "title" to text), listOf("projectId", "revision", "action")),
        definition("halo_studio_export", "Save an exact Studio revision as a new Workspace file. PNG and JPEG render the artwork. SVG and DXF require supported vector-only artwork. PDF uses document scale. PDF and HALO require artwork without external image sources. For frame-only PNG include the exact canvasId, canvasVersion and nodeId together; board contents outside the linked design are not exported.",
            mapOf("projectId" to id, "revision" to revision, "format" to mapOf("type" to "string", "enum" to listOf("PNG", "JPEG", "SVG", "DXF", "PDF", "HALO"))) + frameFields, listOf("projectId", "revision", "format")),
        definition("halo_studio_insert", "Insert a previously exported exact Studio image on an exact current Canvas revision as a new reference. Alternatively link a fixed-size editable design frame: pass projectId and revision instead of outputId and fileVersion. The canonical poster is not copied or exported.",
            boardFields + mapOf("projectId" to id, "revision" to revision, "outputId" to id, "fileVersion" to mapOf("type" to "string", "maxLength" to 200)), boardFields.keys.toList())
    )
    override suspend fun execute(toolCall: ToolCall): ToolExecutionResult {
        fun rejected(kind: ToolRejectionKind = ToolRejectionKind.INVALID_ARGUMENTS) = ToolExecutionResult.Rejected(
            toolCall.id, toolCall.functionName, "Studio could not complete this action. Check the current project revision and source availability.", kind)
        fun success(value: JSONObject) = ToolExecutionResult.Success(toolCall.id, toolCall.functionName, value.toString())
        val args = toolCall.arguments
        fun exact(required: Set<String>, optional: Set<String> = emptySet()) {
            require(args.keys.containsAll(required) && args.keys.all { it in required || it in optional })
        }
        fun string(key: String): String = (args[key] as? String) ?: error("Expected text")
        fun objectId(key: String) = string(key).also { require(it.matches(Regex("[A-Za-z0-9_-]{1,100}"))) }
        fun number(key: String, default: Long? = null): Long {
            if (key !in args && default != null) return default
            val value = args[key]; require(value is Number)
            val numeric = value.toDouble()
            require(numeric.isFinite() && numeric % 1.0 == 0.0 && numeric in 1.0..9_007_199_254_740_991.0)
            return numeric.toLong()
        }
        fun index(key: String, max: Int): Int {
            if (key !in args) return 0
            val value = (args[key] as? Number)?.toDouble() ?: throw IllegalArgumentException("Expected index")
            require(value in 0.0..max.toDouble() && value % 1.0 == 0.0)
            return value.toInt()
        }
        fun frame() = StudioService.Frame(objectId("canvasId"), string("canvasVersion"), objectId("nodeId"))
        val framed = args.keys.any { it in frameFields }
        try {
            when (toolCall.functionName) {
                "halo_studio_open", "halo_studio_ai_draft" -> {
                    val ai = toolCall.functionName == "halo_studio_ai_draft"
                    exact(if (ai) setOf("projectId", "revision", "prompt") else if (framed) frameFields.keys + setOf("projectId", "revision") else setOf("projectId"))
                    val project = objectId("projectId")
                    val request = if (ai) studio.requestAiReview(project, number("revision"), string("prompt")) else if (framed) studio.openFrame(frame(), project, number("revision")) else studio.requestOpen(project)
                    return ToolExecutionResult.Success(toolCall.id, toolCall.functionName,
                        JSONObject().put("requestId", request.id).put("state", "DISPATCHED").put("providerRequestSent", false).toString(),
                        com.halo.runtime.cognition.agent.ActionTruth.DISPATCHED)
                }
                "halo_studio_status" -> {
                    exact(setOf("requestId"))
                    val id = objectId("requestId"); val receipt = studio.uiRequests.receipt(id)
                    return success(JSONObject().put("requestId", id).put("state", receipt?.phase?.name ?: "UNKNOWN")
                        .put("projectId", receipt?.projectId ?: JSONObject.NULL).put("resultProjectId", receipt?.resultProjectId ?: JSONObject.NULL))
                }
                "halo_studio_current" -> {
                    exact(emptySet())
                    return success(studio.currentProject()?.let(::summary) ?: JSONObject().put("attached", false))
                }
                "halo_studio_list" -> {
                    exact(emptySet(), setOf("query", "postersOnly"))
                    val query = if ("query" in args) string("query").also { require(it.length <= 200) } else ""
                    val postersOnly = if ("postersOnly" in args) args["postersOnly"] as? Boolean ?: return rejected() else false
                    val collection = if (postersOnly) studio.projects.observePosters() else studio.projects.observeProjects()
                    val rows = collection.first().filter { it.title.contains(query, ignoreCase = true) }
                    val values = JSONArray()
                    rows.take(20).forEach { row -> studio.projects.get(row.id)?.let { values.put(summary(it)) } }
                    return success(JSONObject().put("projects", values).put("more", rows.size > 20))
                }
                "halo_studio_create" -> {
                    exact(setOf("title"), setOf("width", "height", "preset", "sourceId", "sourceVersion", "handoffId"))
                    if ("sourceId" in args || "sourceVersion" in args || "handoffId" in args) {
                        require(args.keys.containsAll(setOf("title", "sourceId", "sourceVersion")) && args.keys.all { it in setOf("title", "sourceId", "sourceVersion", "handoffId") })
                        return success(summary(studio.createFromImage(string("title"), objectId("sourceId"), string("sourceVersion"), if ("handoffId" in args) objectId("handoffId") else null)))
                    }
                    val title = string("title")
                    val document = if ("preset" in args) {
                        require("width" !in args && "height" !in args)
                        StudioTemplates.document(StudioPreset.valueOf(string("preset")), title)
                    } else {
                        val width = number("width", 1024); val height = number("height", 1024)
                        require(width <= 4096 && height <= 4096)
                        StudioDocument(width.toInt(), height.toInt())
                    }
                    return success(summary(studio.projects.create(title, document)))
                }
                "halo_studio_insert" -> {
                    if ("projectId" in args || "revision" in args) {
                        exact(boardFields.keys + setOf("projectId", "revision"))
                        val canvas = objectId("canvasId"); val id = objectId("projectId"); val rev = number("revision")
                        val node = studio.linkFrame(canvas, string("canvasVersion"), id, rev)
                        return success(JSONObject().put("canvasId", canvas).put("projectId", id).put("revision", rev).put("nodeId", node).put("linked", true))
                    }
                    exact(setOf("canvasId", "canvasVersion", "outputId", "fileVersion"))
                    val version = string("fileVersion").also { require(it.length in 1..200) }
                    val canvas = objectId("canvasId"); val output = objectId("outputId")
                    val node = studio.insertOutput(canvas, output, version, string("canvasVersion"))
                    return success(JSONObject().put("canvasId", canvas).put("outputId", output).put("nodeId", node).put("inserted", true))
                }
                "halo_studio_get" -> {
                    if ("previewRevision" in args) {
                        exact(setOf("projectId", "previewRevision"))
                        val projectId = objectId("projectId"); val rev = number("previewRevision")
                        val bitmap = studio.preview(projectId, rev)
                        try { return success(JSONObject().put("projectId", projectId).put("revision", rev)
                            .put("previewWidth", bitmap.width).put("previewHeight", bitmap.height).put("renderedLocally", true)) }
                        finally { bitmap.recycle() }
                    }
                    exact(setOf("projectId"), setOf("vectorLayerId", "contour", "nodeOffset", "includeBrushes"))
                    val includeBrushes = if ("includeBrushes" in args) args["includeBrushes"] as? Boolean
                        ?: throw IllegalArgumentException("Expected includeBrushes flag") else false
                    val project = requireNotNull(studio.projects.get(objectId("projectId")))
                    if ("vectorLayerId" in args) {
                        require(!includeBrushes)
                        return success(pathPage(project, objectId("vectorLayerId"),
                            index("contour", StudioVectorGeometry.MAX_CONTOURS - 1),
                            index("nodeOffset", StudioVectorGeometry.MAX_CONTOUR_NODES - 1)))
                    }
                    require("contour" !in args && "nodeOffset" !in args)
                    val result = summary(project)
                    result.put("layers", JSONArray().apply { project.session.current.layers.forEach { layer ->
                        put(JSONObject().put("id", layer.id).put("name", layer.name.take(80)).put("kind", layer.kind.name)
                            .put("visible", layer.visible).put("locked", layer.locked).put("opacity", layer.opacity)
                            .put("color", "#" + layer.color.toUInt().toString(16).padStart(8, '0')).put("fontSize", layer.fontSize)
                            .put("rotation", layer.rotation).put("canCombineShape", layer.canCombineShape())
                            .put("tone", layer.tone?.let { JSONObject(it.fields) } ?: JSONObject.NULL)
                        .put("vectorShape", layer.vector?.shape?.name ?: JSONObject.NULL)
                            .put("vectorGeometry", layer.vector?.let { shape -> JSONObject()
                                .put("kind", shape.shape.name).put("corners", JSONArray(shape.corners))
                                .put("sides", shape.sides).put("innerRadius", shape.innerRadius.toDouble())
                                .put("startAngle", shape.startAngle.toDouble()).put("sweep", shape.sweep.toDouble())
                                .put("stroke", shape.stroke.toDouble()).put("dash", shape.dash).put("closed", shape.closed)
                            } ?: JSONObject.NULL)
                            .put("bounds", JSONObject().put("x", layer.bounds.x).put("y", layer.bounds.y).put("width", layer.bounds.width).put("height", layer.bounds.height))
                            .put("text", layer.text.take(120)).put("textTruncated", layer.text.length > 120)
                            .put("sourceId", layer.source?.objectId ?: JSONObject.NULL).put("sourceVersion", layer.source?.version ?: JSONObject.NULL))
                    } })
                    result.put("versions", JSONArray(studio.projects.versions(project.id).map { it.revision }))
                    if (includeBrushes) result.put("brushes", JSONArray().apply {
                        InkBrushPresets.drawingBrushes().forEach { preset ->
                            put(JSONObject().put("id", preset.id).put("version", preset.version)
                                .put("name", preset.name).put("family", preset.family)
                                .put("opacity", preset.opacity).put("blend", preset.blend.name))
                        }
                    })
                    describeMask(result, project)
                    studio.selectedInk(project.id)?.takeIf { it.projectRevision == project.revision }?.let { selected -> result.put("inkSelection", JSONObject()
                        .put("layerId", selected.layerId).put("projectRevision", selected.projectRevision)
                        .put("sourceRevision", selected.selection.sourceRevision).put("strokeCount", selected.selection.selectedStrokeIds.size)
                        .put("bounds", JSONObject().put("left", selected.selection.bounds.left).put("top", selected.selection.bounds.top)
                            .put("right", selected.selection.bounds.right).put("bottom", selected.selection.bounds.bottom))) }
                    return success(result)
                }
                "halo_studio_edit" -> {
                    exact(setOf("projectId", "revision", "operation", "fields"))
                    val fields = args["fields"]; require(fields is Map<*, *> && fields.keys.all { it is String })
                    val values = fields.entries.associate { (key, value) -> key as String to value }
                    val project = studio.edit(objectId("projectId"), number("revision"), string("operation"), values)
                    return success(describeMask(summary(project), project))
                }
                "halo_studio_save" -> {
                    exact(setOf("projectId", "revision", "action"), setOf("title"))
                    val id = objectId("projectId"); val revision = number("revision"); val action = string("action")
                    require((action in setOf("copy", "rename")) == ("title" in args))
                    val result = when (action) {
                        "save" -> studio.projects.save(id, revision)
                        "copy" -> studio.projects.saveAs(id, revision, string("title"))
                        "rename" -> studio.projects.rename(id, revision, string("title"))
                        "discard" -> studio.projects.discardDraft(id, revision)
                        else -> return rejected()
                    }
                    return success(summary(result))
                }
                "halo_studio_export" -> {
                    exact(setOf("projectId", "revision", "format") + if (framed) frameFields.keys else emptySet())
                    val selectedFrame = if (framed) frame() else null
                    val format = string("format")
                    val projectId = objectId("projectId")
                    val source = number("revision")
                    require(!framed || format == "PNG")
                    val output = if (format in setOf("PNG", "JPEG")) studio.export(projectId, source, CanvasImageFormat.valueOf(format), selectedFrame)
                        else studio.exportProject(projectId, source, StudioProjectFormat.valueOf(format))
                    return success(JSONObject().apply { selectedFrame?.let { put("canvasId", it.canvasId); put("canvasVersion", it.canvasVersion); put("nodeId", it.nodeId) } }.put("outputId", output.objectId.value).put("fileVersion", output.version)
                        .put("projectId", projectId).put("revision", source).put("mimeType", output.mimeType).put("bytes", output.sizeBytes).put("savedToWorkspace", true))
                }
                else -> return rejected(ToolRejectionKind.TOOL_UNKNOWN)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: IllegalArgumentException) { return rejected() }
        catch (_: IllegalStateException) { return rejected(ToolRejectionKind.RESOURCE_UNAVAILABLE) }
        catch (_: Exception) { return ToolExecutionResult.Failed(toolCall.id, toolCall.functionName,
            "Studio could not complete this action. Reopen the project before retrying.") }
    }
    private fun pathPage(project: StudioProject, layerId: String, contour: Int, offset: Int): JSONObject {
        val document = project.session.current
        val layer = requireNotNull(document.layers.find { it.id == layerId })
        val vector = requireNotNull(layer.vector).also { require(it.shape == StudioShape.PATH) }
        val nodes = requireNotNull(vector.contours.getOrNull(contour))
        require(offset < nodes.size)
        val page = nodes.drop(offset).take(24)
        val next = (offset + page.size).takeIf { it < nodes.size }
        return summary(project).put("vectorPath", JSONObject()
            .put("layerId", layer.id).put("locked", layer.locked).put("closed", vector.closed)
            .put("contourCount", vector.contours.size).put("contour", contour).put("nodeCount", nodes.size)
            .put("nodeOffset", offset).put("nextOffset", next ?: JSONObject.NULL)
            .put("nodes", JSONArray(page.map { n -> JSONObject()
                .put("x", n.x.toDouble()).put("y", n.y.toDouble())
                .put("inX", n.incomingX.toDouble()).put("inY", n.incomingY.toDouble())
                .put("outX", n.outgoingX.toDouble()).put("outY", n.outgoingY.toDouble())
            })))
    }

    private fun describeMask(result: JSONObject, project: StudioProject): JSONObject {
        val current = studio.currentPixelSelection(project.id, project.revision)
        return result.put("pixelSelectionActive", current != null).put("selectionId", current?.selectionId ?: JSONObject.NULL)
    }

    private fun summary(project: StudioProject) = JSONObject().put("projectId", project.id).put("revision", project.revision)
        .put("title", project.title).put("width", project.session.current.width).put("height", project.session.current.height)
        .put("fixedPoster", project.session.current.fixedPoster).put("layerCount", project.session.current.layers.size).put("localDraft", project.hasUnsavedChanges)
        .put("selectedLayerId", project.session.current.selectedLayerId ?: JSONObject.NULL)
        .put("canUndo", project.session.undo.isNotEmpty()).put("canRedo", project.session.redo.isNotEmpty())
}
