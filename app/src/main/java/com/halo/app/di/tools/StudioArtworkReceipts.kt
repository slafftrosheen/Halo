package com.halo.app.di.tools

/** Data contracts for local artwork operations. A render receipt has no pixels or display claim. */
internal object StudioArtworkReceipts {
    private fun text(max: Int) = mapOf("type" to "string", "maxLength" to max)
    private fun number() = mapOf("type" to "number")
    private val int = mapOf("type" to "integer")
    private val bool = mapOf("type" to "boolean")
    private val id = text(100)
    private val nullableId = mapOf("type" to listOf("string", "null"), "maxLength" to 100)
    private fun obj(fields: Map<String, Any>, required: Collection<String> = fields.keys) = mapOf(
        "type" to "object", "properties" to fields, "required" to required.toList(), "additionalProperties" to false)
    private fun array(items: Map<String, Any>, max: Int) = mapOf("type" to "array", "items" to items, "maxItems" to max)
    private fun nullable(schema: Map<String, Any>) = mapOf("anyOf" to listOf(schema, mapOf("type" to "null")))
    private val identity = mapOf("projectId" to id, "revision" to int)
    private val summary = identity + mapOf("title" to text(120), "width" to int, "height" to int, "layerCount" to int, "hiddenLayers" to int,
        "fixedPoster" to bool, "localDraft" to bool, "selectedLayerId" to nullableId, "canUndo" to bool, "canRedo" to bool)
    private val bounds = obj(listOf("x", "y", "width", "height").associateWith { int })
    private val geometry = obj(mapOf("kind" to text(32), "corners" to array(number(), 4), "sides" to int,
        "innerRadius" to number(), "startAngle" to number(), "sweep" to number(), "stroke" to number(), "dash" to bool, "closed" to bool))
    private val group = obj(mapOf("groupId" to id, "name" to text(120), "visible" to bool, "locked" to bool,
        "cel" to nullableId, "fps" to int, "onion" to int))
    private val layer = obj(mapOf("id" to id, "name" to text(80), "kind" to text(32), "visible" to bool, "locked" to bool,
        "frameTicks" to int, "editLocked" to bool, "inPicture" to bool, "clipTo" to nullableId, "archiveIndex" to nullable(int), "group" to nullable(group),
        "quad" to nullable(array(obj(mapOf("x" to int, "y" to int)), 4)),
        "tone" to nullable(obj(com.halo.app.data.studio.StudioTone().fields.keys.associateWith { int })),
        "opacity" to int, "rotation" to int, "color" to text(9), "fontSize" to int, "canCombineShape" to bool,
        "vectorShape" to nullableId, "vectorGeometry" to nullable(geometry), "bounds" to bounds, "text" to text(120),
        "textTruncated" to bool, "sourceId" to nullableId, "sourceVersion" to nullable(text(200))))
    private val path = obj(mapOf("layerId" to id, "locked" to bool, "closed" to bool, "contourCount" to int,
        "contour" to int, "nodeCount" to int, "nodeOffset" to int, "nextOffset" to nullable(int),
        "nodes" to array(obj(listOf("x", "y", "inX", "inY", "outX", "outY").associateWith { number() }), 24)))
    private val details = mapOf("vectorPath" to path, "versions" to array(int, 100), "layers" to array(layer, 32),
        "nextLayerOffset" to nullable(int), "nextBrushOffset" to nullable(int), "brushCount" to int,
        "pixelSelectionActive" to bool, "selectionId" to nullableId, "brushes" to array(obj(mapOf("id" to id, "version" to int, "name" to text(120),
            "family" to text(120), "opacity" to int, "blend" to text(32))), 256),
        "inkSelection" to obj(mapOf("layerId" to id, "projectRevision" to int, "sourceRevision" to text(200),
            "strokeCount" to int, "bounds" to obj(listOf("left", "top", "right", "bottom").associateWith { int }))))
    fun schema(name: String): Map<String, Any>? = when (name) {
        "halo_studio_create", "halo_studio_save" -> obj(summary)
        "halo_studio_edit" -> obj(summary + mapOf("pixelSelectionActive" to bool, "selectionId" to nullableId))
        "halo_studio_list" -> obj(mapOf("projects" to array(obj(summary), 20), "more" to bool, "nextOffset" to nullable(int)))
        "halo_studio_get" -> {
            val preview = identity + mapOf("previewWidth" to int, "previewHeight" to int, "renderedLocally" to bool)
            obj(summary + details + preview, identity.keys) + ("oneOf" to listOf(
                obj(preview), obj(summary + ("vectorPath" to path)),
                obj(summary + (details - "vectorPath"), summary.keys + listOf("versions", "layers", "pixelSelectionActive"))))
        }
        "halo_studio_open" -> obj(mapOf("requestId" to id, "state" to mapOf("enum" to listOf("DISPATCHED")), "providerRequestSent" to bool))
        "halo_studio_insert" -> {
            val common = mapOf("canvasId" to id, "nodeId" to id)
            val link = common + identity + ("linked" to bool)
            val image = common + mapOf("outputId" to id, "fileVersion" to text(200),
                "canvasVersion" to text(32), "createdCanvas" to bool, "inserted" to bool)
            obj(link + image, common.keys) + ("oneOf" to listOf(obj(link), obj(image)))
        }
        "halo_studio_export" -> {
            val output = identity + mapOf("outputId" to id, "fileVersion" to text(200), "mimeType" to text(128), "bytes" to int, "savedToWorkspace" to bool)
            val framed = output + mapOf("canvasId" to id, "canvasVersion" to text(30), "nodeId" to id)
            obj(framed, output.keys) + ("oneOf" to listOf(obj(output), obj(framed)))
        }
        else -> null
    }
}
