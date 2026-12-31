package com.halo.app.data.studio

import com.halo.app.data.workspace.CanvasImageCrop
import com.halo.app.data.workspace.CanvasImageFormat

sealed interface StudioEditRequest {
    data class Command(val value: StudioCommand) : StudioEditRequest
    data object Undo : StudioEditRequest
    data object Redo : StudioEditRequest
    data class Restore(val revision: Long) : StudioEditRequest
    data class Import(val objectId: String, val sourceVersion: String) : StudioEditRequest
}

/** Closed data-only editing vocabulary. No scripts, paths, reflection or external URLs. */
object StudioEditParser {
    fun parse(document: StudioDocument, operation: String, fields: Map<String, Any?>): StudioEditRequest {
        fun only(vararg keys: String) = require(fields.keys.all { it in keys }) { "Unexpected edit field" }
        fun layer(): StudioLayer = requireNotNull(document.layers.find { it.id == fields.text("layerId") }) { "Layer unavailable" }
        stackCommand(operation, fields)?.let { document.apply(it); return StudioEditRequest.Command(it) }
        val command: StudioCommand = when (operation) {
            "undo" -> { only(); return StudioEditRequest.Undo }
            "redo" -> { only(); return StudioEditRequest.Redo }
            "restore_version" -> { only("version"); return StudioEditRequest.Restore(fields.long("version")) }
            "import_image" -> { only("objectId", "sourceVersion"); return StudioEditRequest.Import(fields.text("objectId"), fields.text("sourceVersion").also { require(it.length in 1..200) }) }
            "add_text", "add_rectangle", "add_ellipse", "add_ink" -> {
                only("name", "text", "color", "bounds", "ink")
                val kind = when (operation) {
                    "add_text" -> StudioLayerKind.TEXT
                    "add_rectangle" -> StudioLayerKind.RECTANGLE
                    "add_ellipse" -> StudioLayerKind.ELLIPSE
                    else -> StudioLayerKind.INK
                }
                if (kind != StudioLayerKind.TEXT) require("text" !in fields)
                if (kind != StudioLayerKind.INK) require("ink" !in fields)
                StudioCommand.Add(StudioLayer(name = fields.text("name"), kind = kind,
                    bounds = fields["bounds"]?.let(::rect) ?: StudioRect(),
                    color = fields["color"]?.let(::color) ?: 0xff18203a.toInt(),
                    text = if (kind == StudioLayerKind.TEXT) fields.text("text") else "",
                    ink = if (kind == StudioLayerKind.INK) fields.text("ink") else ""))
            }
            "adjust_photo" -> {
                only("layerId", "tone", "name")
                val current = layer()
                val updated = (current.tone ?: StudioTone()).changed(fields["tone"].objectFields())
                document.toneCommand(current, updated, if ("name" in fields) fields.text("name") else null)
            }
            "update_layer" -> {
                only("layerId", "changes")
                val current = layer()
                val changes = fields["changes"].objectFields()
                require(changes.isNotEmpty() && changes.keys.all { it in setOf("name", "visible", "locked", "opacity", "rotation",
                    "color", "text", "fontSize", "strokeWidth", "mask", "bounds", "brightness", "contrast", "saturation") })
                StudioCommand.Replace(current.copy(
                    name = if ("name" in changes) changes.text("name") else current.name,
                    visible = if ("visible" in changes) changes.flag("visible") else current.visible,
                    locked = if ("locked" in changes) changes.flag("locked") else current.locked,
                    opacity = if ("opacity" in changes) changes.integer("opacity") else current.opacity,
                    rotation = if ("rotation" in changes) changes.integer("rotation") else current.rotation,
                    color = if ("color" in changes) color(changes["color"]) else current.color,
                    text = if ("text" in changes) changes.text("text") else current.text,
                    fontSize = if ("fontSize" in changes) changes.integer("fontSize") else current.fontSize,
                    strokeWidth = if ("strokeWidth" in changes) changes.integer("strokeWidth") else current.strokeWidth,
                    bounds = if ("bounds" in changes) rect(changes["bounds"]) else current.bounds,
                    mask = if ("mask" in changes) changes["mask"]?.let(::rect) else current.mask,
                    brightness = if ("brightness" in changes) changes.integer("brightness") else current.brightness,
                    contrast = if ("contrast" in changes) changes.integer("contrast") else current.contrast,
                    saturation = if ("saturation" in changes) changes.integer("saturation") else current.saturation))
            }
            "add_shape" -> {
                only("name", "bounds", "color", "vector")
                StudioCommand.Add(StudioLayer(name = fields.text("name"), kind = StudioLayerKind.RECTANGLE,
                    bounds = fields["bounds"]?.let(::rect) ?: StudioRect(200, 200, 600, 600),
                    color = fields["color"]?.let(::color) ?: 0xff18203a.toInt(), vector = vector(fields["vector"])))
            }
            "edit_shape" -> {
                only("layerId", "bounds", "color", "vector")
                val current = layer()
                require(current.kind == StudioLayerKind.RECTANGLE || current.kind == StudioLayerKind.ELLIPSE)
                StudioCommand.Replace(current.copy(bounds = fields["bounds"]?.let(::rect) ?: current.bounds,
                    color = fields["color"]?.let(::color) ?: current.color, vector = vector(fields["vector"], current.vector)))
            }
            "combine_shapes" -> {
                only("layerId", "otherLayerId", "shapeOperation", "keepSources", "name")
                val target = layer()
                return StudioEditRequest.Command(StudioCommand.CombineShapes(target.id, fields.text("otherLayerId"),
                    StudioShapeOperation.valueOf(fields.text("shapeOperation")),
                    if ("keepSources" in fields) fields.flag("keepSources") else true,
                    if ("name" in fields) fields.text("name").also { require(it.isNotBlank() && it.length <= 120) } else null))
            }
            "move_path_node", "split_path_segment", "delete_path_node", "reverse_path_contour" -> {
                val contour = if ("contour" in fields) fields.integer("contour") else 0
                val target = layer()
                val edit = when (operation) {
                    "move_path_node" -> {
                        only("layerId", "contour", "node", "control", "x", "y")
                        StudioNodeEdit.Move(fields.integer("node"),
                            if ("control" in fields) StudioPathControl.valueOf(fields.text("control")) else StudioPathControl.NODE,
                            fields.unit("x"), fields.unit("y"))
                    }
                    "split_path_segment" -> {
                        only("layerId", "contour", "node", "fraction")
                        StudioNodeEdit.Split(fields.integer("node"), fields.unit("fraction", .5f))
                    }
                    "delete_path_node" -> {
                        only("layerId", "contour", "node")
                        StudioNodeEdit.Delete(fields.integer("node"))
                    }
                    else -> {
                        only("layerId", "contour")
                        StudioNodeEdit.Reverse
                    }
                }
                StudioCommand.EditPath(target.id, contour, edit)
            }
            "set_resolution" -> { only("dpi"); StudioCommand.SetResolution(fields.integer("dpi")) }
            "set_ink" -> {
                only("layerId", "ink")
                val current = layer(); require(current.kind == StudioLayerKind.INK)
                StudioCommand.Replace(current.copy(ink = fields.text("ink")))
            }
            "delete_layer" -> { only("layerId"); StudioCommand.Remove(fields.text("layerId")) }
            "duplicate_layer" -> {
                only("layerId", "name")
                StudioCommand.Duplicate(fields.text("layerId"), if ("name" in fields) fields.text("name") else null)
            }
            "move_layer" -> { only("layerId", "index"); StudioCommand.Move(fields.text("layerId"), fields.integer("index")) }
            "position_layer" -> {
                only("layerId", "horizontal", "vertical", "offsetX", "offsetY")
                StudioCommand.Position(
                    layer().id,
                    fields["horizontal"]?.let { StudioHorizontalAlignment.valueOf(fields.text("horizontal")) },
                    fields["vertical"]?.let { StudioVerticalAlignment.valueOf(fields.text("vertical")) },
                    if ("offsetX" in fields) fields.integer("offsetX") else 0,
                    if ("offsetY" in fields) fields.integer("offsetY") else 0,
                )
            }
            "select_layer" -> { only("layerId"); document.chooseLayer(fields["layerId"]?.let { require(it is String); it }) }
            "resize" -> { only("width", "height"); StudioCommand.Resize(fields.integer("width"), fields.integer("height")) }
            "background" -> { only("color"); StudioCommand.Background(color(fields["color"])) }
            "transform" -> {
                only("quarterTurns", "mirror", "squareCrop", "maxEdge", "format", "crop")
                require(fields.isNotEmpty())
                val old = document.recipe
                StudioCommand.Transform(old.copy(
                    quarterTurns = if ("quarterTurns" in fields) fields.integer("quarterTurns") else old.quarterTurns,
                    mirrorHorizontal = if ("mirror" in fields) fields.flag("mirror") else old.mirrorHorizontal,
                    squareCrop = if ("squareCrop" in fields) fields.flag("squareCrop") else old.squareCrop,
                    maxEdge = if ("maxEdge" in fields) fields.integer("maxEdge") else old.maxEdge,
                    format = if ("format" in fields) CanvasImageFormat.valueOf(fields.text("format")) else old.format,
                    crop = if ("crop" in fields) fields["crop"]?.let(::rect)?.let { CanvasImageCrop(it.x, it.y, it.width, it.height) } else old.crop))
            }
            else -> error("Unsupported Studio operation")
        }
        document.apply(command) // Validate before admitting a request to any persistence owner.
        return StudioEditRequest.Command(command)
    }
    private fun Any?.objectFields(): Map<String, Any?> {
        require(this is Map<*, *> && keys.all { it is String })
        return entries.associate { (key, value) -> key as String to value }
    }
    private fun stackCommand(operation: String, fields: Map<String, Any?>): StudioStackEdit? {
        fun only(vararg allowed: String) = require(fields.keys.all { it in allowed })
        fun group() = fields.text("groupId")
        fun id() = fields.text("layerId")
        return when (operation) {
            "group_layers" -> {
                only("layerIds", "name")
                val ids = fields["layerIds"] as? List<*> ?: error("Specify adjacent layers")
                require(ids.size in 2..StudioDocument.MAX_LAYERS)
                StudioStackEdit.Group(ids.map { requireNotNull(it as? String) }, fields.text("name"))
            }
            "ungroup_layers" -> { only("groupId"); StudioStackEdit.Ungroup(group()) }
            "update_group" -> {
                only("groupId", "name", "visible", "locked")
                StudioStackEdit.ChangeGroup(group(), if ("name" in fields) fields.text("name") else null,
                    if ("visible" in fields) fields.flag("visible") else null,
                    if ("locked" in fields) fields.flag("locked") else null)
            }
            "position_group" -> {
                only("groupId", "offsetX", "offsetY")
                StudioStackEdit.ShiftGroup(group(), fields.integer("offsetX"), fields.integer("offsetY"))
            }
            "order_group" -> {
                only("groupId", "forward")
                StudioStackEdit.OrderGroup(group(), fields.flag("forward"))
            }
            "clip_layer" -> { only("layerId", "baseId"); StudioStackEdit.Clip(id(), fields.text("baseId")) }
            "release_clip" -> { only("layerId"); StudioStackEdit.Clip(id(), null) }
            "perspective" -> {
                only("layerId", "quad")
                val vertices = fields["quad"] as? List<*> ?: error("Specify four corners")
                require(vertices.size == 4)
                StudioStackEdit.Perspective(id(), StudioQuad(vertices.map { point ->
                    val corner = point.objectFields()
                    require(corner.keys == setOf("x", "y"))
                    StudioCorner(corner.integer("x"), corner.integer("y"))
                }))
            }
            "reset_perspective" -> { only("layerId"); StudioStackEdit.Perspective(id(), null) }
            "insert_frame" -> {
                only("layerId", "name", "duplicate", "seriesName")
                StudioStackEdit.AddFrame(id(), fields.text("name"), fields.flag("duplicate"),
                    if ("seriesName" in fields) fields.text("seriesName") else null)
            }
            "frame_duration" -> {
                only("layerId", "ticks")
                StudioStackEdit.Exposure(id(), fields.integer("ticks"))
            }
            "set_frames", "stop_frames" -> {
                if (operation == "stop_frames") {
                    only("groupId")
                    StudioStackEdit.Frames(group(), null, 220, 6)
                } else {
                    only("groupId", "layerId", "onion", "fps")
                    StudioStackEdit.Frames(group(), id(), fields.integer("onion"), fields.integer("fps"))
                }
            }
            else -> null
        }
    }

    private fun vector(value: Any?, previous: StudioVectorGeometry? = null): StudioVectorGeometry {
        val fields = value.objectFields()
        require(fields.keys.all { it in setOf("kind", "closed", "nodes", "corners", "sides", "innerRadius",
            "startAngle", "sweep", "stroke", "dash") })
        val shape = StudioShape.valueOf(fields.text("kind"))
        val defaults = previous?.takeIf { it.shape == shape } ?: StudioVectorGeometry.default(shape)
        require("corners" !in fields || shape == StudioShape.ROUNDED_RECT || shape == StudioShape.FRAME)
        require("sides" !in fields || shape == StudioShape.POLYGON || shape == StudioShape.STAR)
        require("innerRadius" !in fields || shape == StudioShape.STAR)
        require(("startAngle" !in fields && "sweep" !in fields) || shape == StudioShape.ARC)
        fun scalar(key: String, fallback: Float) = if (key in fields) vectorNumber(fields[key]) else fallback
        fun flag(key: String, fallback: Boolean) = if (key in fields) fields.flag(key) else fallback
        val corners = if ("corners" in fields) (fields["corners"] as? List<*>
            ?: throw IllegalArgumentException("Invalid corners")).also { require(it.size == 4) }
            .map(::vectorNumber) else defaults.corners
        val points = if ("nodes" !in fields) defaults.nodes else {
            val values = fields["nodes"] as? List<*> ?: throw IllegalArgumentException("Invalid vector nodes")
            require(values.size in 2..128 && defaults.shape == StudioShape.PATH)
            values.map { item ->
                val coordinates = item.objectFields()
                require(coordinates.keys.all { it in setOf("x", "y", "inX", "inY", "outX", "outY") })
                val x = coordinates.unit("x")
                val y = coordinates.unit("y")
                StudioPathNode(x, y, coordinates.unit("inX", x), coordinates.unit("inY", y),
                    coordinates.unit("outX", x), coordinates.unit("outY", y))
            }
        }
        val edited = defaults.copy(nodes = points, closed = flag("closed", defaults.closed), corners = corners,
            sides = if ("sides" in fields) fields.integer("sides") else defaults.sides,
            innerRadius = scalar("innerRadius", defaults.innerRadius), startAngle = scalar("startAngle", defaults.startAngle),
            sweep = scalar("sweep", defaults.sweep), stroke = scalar("stroke", defaults.stroke),
            dash = flag("dash", defaults.dash))
        require(("stroke" !in fields && "dash" !in fields) || edited.outlineOnly)
        return edited
    }

    private fun vectorNumber(value: Any?): Float =
        ((value as? Number)?.toFloat() ?: throw IllegalArgumentException("Invalid geometry value")).also { require(it.isFinite()) }

    private fun Map<String, Any?>.unit(key: String, fallback: Float? = null): Float {
        if (key !in this && fallback != null) return fallback
        val number = (get(key) as? Number)?.toDouble() ?: throw IllegalArgumentException("Invalid coordinate")
        require(number in 0.0..1.0)
        return number.toFloat()
    }

    private fun rect(value: Any?): StudioRect {
        val fields = value.objectFields()
        require(fields.keys == setOf("x", "y", "width", "height"))
        return StudioRect(fields.integer("x"), fields.integer("y"), fields.integer("width"), fields.integer("height"))
    }
    private fun color(value: Any?): Int {
        require(value is String && value.matches(Regex("#[0-9A-Fa-f]{6}([0-9A-Fa-f]{2})?")))
        return (if (value.length == 7) "ff" + value.drop(1) else value.drop(1)).toLong(16).toInt()
    }
    private fun Map<String, Any?>.text(key: String): String = (get(key) as? String) ?: error("Expected edit text")
    private fun Map<String, Any?>.flag(key: String): Boolean = (get(key) as? Boolean) ?: error("Expected edit flag")
    private fun Map<String, Any?>.integer(key: String): Int = long(key).also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) }.toInt()
    private fun Map<String, Any?>.long(key: String): Long {
        val value = get(key); require(value is Number)
        val number = value.toDouble()
        require(number.isFinite() && number % 1.0 == 0.0 && number in -9_007_199_254_740_991.0..9_007_199_254_740_991.0)
        return number.toLong()
    }
}
