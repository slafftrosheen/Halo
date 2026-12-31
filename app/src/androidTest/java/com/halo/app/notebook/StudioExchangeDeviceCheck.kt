package com.halo.app.notebook

import android.graphics.Color
import com.halo.app.data.studio.*
import org.json.JSONObject
import org.junit.Assert.*
import java.util.UUID

/** Round trips go through the registered Studio executor, a FileProvider URI and the actual decoder.
 * No comparison is made against a poster supplied by the writer. */
internal class StudioExchangeDeviceCheck(
    private val fixture: CreativeWorkspaceDeviceCheck, private val studio: StudioService,
) {
    private val base = StudioLayer(name = "Silhouette", kind = StudioLayerKind.ELLIPSE,
        bounds = StudioRect(160, 160, 680, 680), color = Color.RED)
    private val fill = StudioLayer(name = "Zils · Синий", kind = StudioLayerKind.RECTANGLE, color = Color.BLUE)
    private suspend fun project(id: String) = requireNotNull(studio.projects.get(id))
    private fun StudioProject.keys() = mapOf("projectId" to id, "revision" to revision)
    private suspend fun StudioProject.change(operation: String, fields: Map<String, Any>): StudioProject {
        val args = keys() + mapOf("operation" to operation, "fields" to fields)
        val saved = fixture.saved("halo_studio_edit", args)
        return project(id).also { assertEquals(saved.getLong("revision"), it.revision) }
    }
    private suspend fun restore(copy: JSONObject): StudioProject {
        val input = mapOf("title" to "Returned drawing", "sourceId" to copy.getString("outputId"),
            "sourceVersion" to copy.getString("fileVersion"), "layeredFormat" to copy.getString("format"))
        val result = fixture.saved("halo_studio_create", input)
        fixture.rejects("halo_studio_create", input + ("sourceVersion" to "changed"))
        return project(result.getString("projectId"))
    }
    private suspend fun checkPixels(project: StudioProject) {
        val image = studio.preview(project.id, project.revision)
        try {
            assertEquals(0, Color.alpha(image.getPixel(1, 1)))
            assertEquals(Color.BLUE, image.getPixel(image.width / 2, image.height / 2))
        } finally { image.recycle() }
    }

    suspend fun exercise() {
        val first = studio.projects.create("Ink exchange", StudioDocument(96, 80, layers = listOf(base, fill)))
        val members = mapOf("layerIds" to listOf(base.id, fill.id), "name" to "Rīga · Рига")
        val grouped = first.change("group_layers", members)
        fixture.rejects("halo_studio_edit", first.keys() + mapOf("operation" to "group_layers", "fields" to members))
        val id = requireNotNull(grouped.session.current.layers.first().group).id
        val clip = grouped.change("clip_layer", mapOf("layerId" to fill.id, "baseId" to base.id))
        fun point(x: Int, y: Int) = mapOf("x" to x, "y" to y)
        fun corners(p: List<Map<String, Int>>) = mapOf("layerId" to fill.id, "quad" to p)
        val folded = corners(listOf(point(0, 0), point(1000, 1000), point(1000, 0), point(0, 1000)))
        fixture.rejects("halo_studio_edit", clip.keys() + mapOf("operation" to "perspective", "fields" to folded))
        val mapped = clip.change("perspective", corners(listOf(point(40, 0), point(960, 0), point(1000, 1000), point(0, 1000))))
        val locked = mapped.change("update_group", mapOf("groupId" to id, "locked" to true))
        val release = mapOf("operation" to "release_clip", "fields" to mapOf("layerId" to fill.id))
        fixture.rejects("halo_studio_edit", locked.keys() + release)
        val inspected = fixture.saved("halo_studio_get", locked.keys())
        assertTrue(inspected.getJSONArray("layers").getJSONObject(0).getJSONObject("group").getBoolean("locked"))
        checkPixels(locked)

        for (format in listOf("HALO", "ORA", "PSD")) {
            val exported = fixture.saved("halo_studio_export", locked.keys() + ("format" to format))
            val opened = restore(exported)
            val planes = opened.session.current.layers
            assertEquals(listOf(base.name, fill.name), planes.map { it.name })
            assertEquals(planes.first().id, planes.last().clipTo)
            assertTrue(planes.all { it.group?.name == "Rīga · Рига" })
            assertEquals(format == "HALO", planes.last().perspective != null)
            checkPixels(opened)
            if (format == "PSD") {
                val save = opened.keys() + ("format" to "HALO")
                fixture.rejects("halo_studio_export", save)
                val portable = fixture.saved("halo_studio_export", save + ("includeSources" to true))
                assertTrue(portable.getBoolean("embeddedPictures"))
                checkPixels(restore(portable))
                val place = mapOf("newCanvasTitle" to "Exchange", "placementRequest" to UUID.randomUUID().toString(),
                    "outputId" to portable.getString("outputId"), "fileVersion" to portable.getString("fileVersion"))
                val placed = fixture.saved("halo_studio_insert", place)
                fixture.rejects("halo_studio_insert", place)
                val board = fixture.saved("halo_canvas_get", mapOf("canvasId" to placed.getString("canvasId")))
                assertEquals(placed.getString("canvasVersion"), board.getString("version"))
                assertEquals(1, board.getJSONArray("nodes").length())
                assertEquals(portable.getString("outputId"), board.getJSONArray("nodes").getJSONObject(0).getString("sourceId"))
            }
        }
        val unlocked = locked.change("update_group", mapOf("groupId" to id, "locked" to false))
        val stack = unlocked.change("release_clip", mapOf("layerId" to fill.id))
        val start = stack.change("set_frames", mapOf("groupId" to id, "layerId" to base.id, "fps" to 8, "onion" to 400))
        val held = start.change("frame_duration", mapOf("layerId" to base.id, "ticks" to 3))
        val expanded = held.change("insert_frame", mapOf("layerId" to fill.id, "duplicate" to false, "name" to "Clear"))
        fixture.rejects("halo_studio_export", expanded.keys() + ("format" to "HALO"))
        val projectCopy = fixture.saved("halo_studio_export", expanded.keys() + mapOf("format" to "HALO", "includeHidden" to true))
        assertEquals(400, restore(projectCopy).session.current.layers.first().group?.onion)
        val apng = fixture.saved("halo_studio_export", expanded.keys() + ("format" to "APNG"))
        assertEquals(3, apng.getInt("frames"))
        assertEquals(625, apng.getInt("durationMs"))
        val restored = restore(apng)
        val animation = requireNotNull(restored.session.current.animation())
        assertEquals(3, animation.frames.size)
        assertEquals(625, animation.durationMs)
        val last = animation.frames.last()
        val empty = restored.change("set_frames", mapOf("groupId" to animation.group.id, "layerId" to last.id,
            "fps" to animation.group.fps, "onion" to 600))
        val preview = studio.preview(empty.id, empty.revision)
        try {
            assertEquals(0, Color.alpha(preview.getPixel(preview.width / 2, preview.height / 2)))
        } finally { preview.recycle() }
    }
}
