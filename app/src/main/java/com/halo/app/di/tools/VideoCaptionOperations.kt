package com.halo.app.di.tools

import com.halo.app.cross.Cue
import com.halo.app.data.workspace.*
import org.json.JSONArray
import org.json.JSONObject

/** A typed preview and a save use the very same projection. Keep user text out of summaries.
 * Indexes apply to the time-sorted source track, before trimming and shifting. */
internal class VideoCaptionOperations(
    private val video: WorkspaceVideoClips,
    private val permits: suspend (String, Boolean) -> Boolean,
    private val number: (Any?, Int, Int) -> Int,
) {
    suspend fun apply(source: WorkspaceFileVersion, args: Map<String, *>, save: Boolean, local: Boolean,
        receipt: (WorkspaceFile) -> JSONObject): JSONObject {
        fun text(key: String) = args.getValue(key) as String
        fun integer(key: String, low: Int, high: Int) = number(args[key], low, high)
        val start = integer("startMs", 0, VIDEO_DURATION_LIMIT - VIDEO_MINIMUM)
        val end = integer("endMs", VIDEO_MINIMUM, VIDEO_DURATION_LIMIT)
        val format = VideoCaptionFormat.valueOf(text("captionFormat"))
        val boundary = if ("includeBoundary" in args) args["includeBoundary"] as Boolean else false
        val shift = if ("shiftMs" in args) integer("shiftMs", -MAX_CAPTION_SHIFT, MAX_CAPTION_SHIFT) else 0
        val action = if ("captionAction" in args) text("captionAction") else "KEEP"
        val keys = mutableSetOf("objectId", "version", "startMs", "endMs", "captionFormat", "captionAction",
            "includeBoundary", "shiftMs")
        if (save) {
            keys += "mute"
            require(args["mute"] == false)
        }
        val ref = if ("captionId" in args) {
            keys += listOf("captionId", "captionVersion")
            val id = text("captionId")
            val version = text("captionVersion")
            require(WorkspaceActionIds.isValid(id) && version.length in 1..200 && id != source.objectId)
            WorkspaceFileVersion(id, version)
        } else {
            if ("captionText" in args) keys += "captionText" else require(action == "ADD")
            null
        }
        if (action !in listOf("KEEP", "ADD")) keys += "cueIndex"
        when (action) {
            "KEEP", "JOIN" -> Unit
            "ADD", "EDIT" -> keys += listOf("cueStartMs", "cueEndMs", "cueText")
            "SPLIT" -> keys += listOf("splitMs", "splitOffset")
            else -> error("Unsupported caption action")
        }
        require(args.keys.all { it in keys })
        suspend fun access() {
            check(permits(source.objectId, local))
            if (ref != null) check(permits(ref.objectId, local))
        }
        access()
        val details = video.info(source)
        require(end <= details.durationMs && end - start >= VIDEO_MINIMUM)
        val input = when {
            ref != null -> video.readCaptions(ref, details.durationMs)
            "captionText" in args -> VideoCaptions.read(details.durationMs, text("captionText"))
            else -> VideoCaptions(details.durationMs, emptyList())
        }
        fun index() = integer("cueIndex", 0, input.cues.lastIndex)
        val edited = when (action) {
            "ADD", "EDIT" -> input.put(if (action == "EDIT") index() else null, Cue(
                integer("cueStartMs", 0, details.durationMs - 1).toLong(),
                integer("cueEndMs", 1, details.durationMs).toLong(), text("cueText")))
            "SPLIT" -> input.split(index(), integer("splitMs", 1, details.durationMs - 1).toLong(),
                integer("splitOffset", 1, CAPTION_FIELD - 1))
            "JOIN" -> input.join(index())
            else -> input
        }
        val copy = edited.shift(shift).project(start, end, boundary, format)
        if (copy.cues.isNotEmpty()) copy.encode() else require(!save)
        access()
        val result = if (save) receipt(video.saveCaptions(source, copy, ref, access = { access() })) else
            JSONObject().put("objectId", source.objectId).put("version", source.version)
        return result.put("sourceId", source.objectId).put("sourceVersion", source.version)
            .put("captionFormat", format.name).put("startMs", start).put("endMs", end)
            .put("sourceLines", input.cues.size).put("outside", copy.outside).put("crossing", copy.crossing)
            .put("includeBoundary", boundary).put("lines", copy.cues.size).put("saved", save)
            .put("videoEncoded", false).put("firstOutputTimingsMs", JSONArray().apply {
                copy.cues.take(12).forEach { put(JSONArray().put(it.startMs).put(it.endMs)) }
            })
    }
}
