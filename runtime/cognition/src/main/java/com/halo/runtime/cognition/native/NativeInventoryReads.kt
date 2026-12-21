package com.halo.runtime.cognition.native

import com.halo.cognition.language.HaloRequest
import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer
import com.halo.sdk.runtime.study.TutorStage

private const val VOICES = "halo_get_voice_configuration"
private const val SPEECH = "halo_speech_inventory"
private const val PROVIDERS = "halo_provider_catalog"
private const val ROUTINES = "halo_routines_list"
private const val PAGES = "halo_page_list"
private const val PLACES = "halo_maps_saved_places"
private const val STUDY = "halo_study_sessions"
private const val PAGE_SIZE = 5

private val inventories = mapOf(
    HaloRequest.OUTPUT_VOICES to VOICES,
    HaloRequest.VOICES to SPEECH,
    HaloRequest.PROVIDERS to PROVIDERS,
    HaloRequest.ROUTINES to ROUTINES,
    HaloRequest.PAGES to PAGES,
    HaloRequest.MAPS to PLACES,
    HaloRequest.STUDY_SESSIONS to STUDY,
)
internal val inventoryReadTools: Set<String> = inventories.values.toSet()

internal fun inventoryRead(kind: HaloRequest, topic: String = ""): NativeRead? {
    val tool = inventories[kind] ?: return null
    if (topic.length > 80 || topic != topic.trim() || topic.any(Char::isISOControl)) return null
    val args = buildMap<String, Any> {
        if (tool == PROVIDERS || tool == PAGES || tool == PLACES || tool == STUDY) put("compact", true)
        if (tool == ROUTINES) put("limit", PAGE_SIZE)
        if (topic.isNotEmpty()) {
            if (tool == VOICES) put("voiceId", topic.toIntOrNull()?.takeIf { it in 0..102 } ?: return null)
            else put("query", topic)
        }
    }
    return NativeRead(kind, tool, args)
}

/** Project only owner-approved display fields. Credentials, identifiers and edit tokens stay out of speech. */
internal fun inventoryResponse(tool: String, details: String, args: Map<String, Any> = emptyMap()): String? {
    if (tool !in inventoryReadTools || details.length !in 2..4096) return null
    val page = runCatching { ToolArgumentCanonicalizer.parseToArgumentsMap(details) }.getOrNull() ?: return null
    if (tool == VOICES) return outputVoices(page, args)
    val query = args["query"] as? String ?: ""
    if ("query" in args && (query.isBlank() || query.length > 80 || query != query.trim() || query.any(Char::isISOControl))) return null
    if (tool == PLACES || tool == STUDY) {
        if (args["compact"] != true || args.keys.any { it != "compact" && it != "query" } || page["compact"] != true) return null
        val truncated = page["truncated"] as? Boolean ?: return null
        return if (tool == PLACES) savedPlaces(page, query, truncated) else activeStudySessions(page, query, truncated)
    }
    val limited = page["catalogueLimitReached"] == true
    val display = when (tool) {
        SPEECH -> recognitionModels(page, query)
        PROVIDERS -> providers(page, query)
        ROUTINES -> routines(page, query)
        PAGES -> savedPages(page, query)
        else -> null
    } ?: return null
    return when {
        limited && tool == PROVIDERS -> "$display\nOnly the first 64 provider entries were checked."
        limited && tool == SPEECH -> "$display\nOnly the first 16 catalogue matches were checked."
        else -> display
    }
}

private val spacing = Regex("""[\p{C}\p{Z}\s]+""")
private val privateLabel = Regex("""(?i)://|www\.|\b(?:api[ _-]?key|password|token|secret)\s*[:=]|\b(?:sk-|bearer )\S+""")
private fun Any?.displayName(limit: Int = 88): String? {
    val name = (this as? String)?.replace(spacing, " ")?.trim()?.takeIf(String::isNotEmpty) ?: return null
    if (privateLabel.containsMatchIn(name)) return "Hidden name"
    return if (name.length <= limit) name else name.take(limit - 1).dropLastWhile(Char::isHighSurrogate) + "…"
}

private fun outputVoices(page: Map<*, *>, args: Map<String, Any>): String? {
    if (page["captureStarted"] != false || page["playbackStarted"] != false) return null
    val config = page["configuration"] as? Map<*, *> ?: return null
    val ids = (page["choices"] as? Map<*, *>)?.get("kokoroVoiceIds") as? List<*> ?: return null
    if (ids.size > 103 || ids.indices.any { ids[it] != it.toLong() }) return null
    if ("kokoroVoiceId" !in config) return null
    val selected = config["kokoroVoiceId"]
    val requested = if ("voiceId" in args) {
        val number = args["voiceId"] as? Number ?: return null
        val id = number.toInt()
        if (number.toDouble() != id.toDouble() || id !in 0..102 || page["voiceAvailable"] != (id in ids.indices)) return null
        id
    } else null
    if (ids.isEmpty()) {
        if (selected != null) return null
        return "No local Kokoro voices are available. Check the voice pack in Voice settings."
    }
    if (selected !is Long || selected !in 0L..ids.lastIndex.toLong() || (config["kokoroVersion"] as? String).isNullOrBlank()) return null
    if (requested != null) return when {
        requested !in ids.indices -> "Kokoro voice $requested is outside this pack’s range of 0–${ids.lastIndex}."
        requested.toLong() == selected -> "Kokoro voice $requested is available and selected."
        else -> "Kokoro voice $requested is available. Voice $selected is selected for Kokoro."
    }
    return "Local Kokoro voices · ${ids.size} (0–${ids.lastIndex})\nSaved Kokoro choice · Voice $selected"
}

private fun recognitionModels(page: Map<*, *>, query: String): String? {
    if (page["qualification"] != "NOT_TESTED") return null
    val assets = page["assets"] as? List<*> ?: return null
    if (assets.size > 16) return null
    val installed = mutableListOf<String>()
    var found = false
    for (asset in assets) {
        val row = asset as? Map<*, *> ?: return null
        val id = (row["modelId"] as? String)?.takeIf(String::isNotBlank) ?: return null
        val present = row["installed"] as? Boolean ?: return null
        // The same inventory includes a voice activity detector. It cannot transcribe speech.
        if (id == "silero-vad") continue
        val name = row["name"] as? String ?: return null
        if (!name.contains(query, ignoreCase = true)) return null
        found = true
        if (present) installed += name.displayName() ?: return null
    }
    if (installed.isEmpty()) return when {
        query.isEmpty() -> "No installed recognition models in the results. Check downloads in Voice settings."
        found -> "The matching speech models shown here aren’t installed. Check downloads in Voice settings."
        else -> "No matching recognition model in the results. Try a shorter model name."
    }
    return listText("Installed speech recognition models", installed.take(PAGE_SIZE), installed.size) +
        "\nThis check only lists installed files."
}

private fun listText(heading: String, lines: List<String>, total: Int): String {
    val count = if (lines.size < total) " (${lines.size} of $total)" else ""
    return "$heading$count\n" + lines.mapIndexed { i, text -> "${i + 1}. $text" }.joinToString("\n")
}

private inline fun compactList(page: Map<*, *>, key: String, max: Int, title: String, empty: String,
    format: (Map<*, *>) -> String?): String? {
    val total = page["total"] as? Long ?: return null
    val rows = page[key] as? List<*> ?: return null
    if (total !in 0L..max.toLong() || rows.size != minOf(PAGE_SIZE, total.toInt())) return null
    if (rows.isEmpty()) return empty
    val lines = rows.map { format(it as? Map<*, *> ?: return null) ?: return null }
    return listText(title, lines, total.toInt())
}

private fun providers(page: Map<*, *>, query: String): String? {
    if (page["networkRequested"] != false) return null
    val empty = if (query.isEmpty()) "No providers were listed. Check your answer settings."
        else "No matching provider name in the results. Try part of its display name."
    return compactList(page, "providers", 64, "Answer providers · saved settings", empty) { row ->
        if ((row["name"] as? String)?.contains(query, ignoreCase = true) != true) return@compactList null
        val name = row["name"].displayName() ?: return@compactList null
        val configured = row["configured"] as? Boolean ?: return@compactList null
        val selected = row["selected"] as? Boolean ?: return@compactList null
        val location = when (row["location"]) {
            "ON_DEVICE" -> "On device"
            "LOCAL_NETWORK" -> "Local network"
            "REMOTE" -> "Remote"
            else -> return@compactList null
        }
        listOfNotNull(name, location, if (configured) "Configured" else "Setup needed",
            if (selected) "Selected" else null).joinToString(" · ")
    }
}

private fun routines(page: Map<*, *>, query: String): String? {
    val rows = page["routines"] as? List<*> ?: return null
    val next = page["nextOffset"]
    if ("nextOffset" !in page || rows.size > PAGE_SIZE ||
        next != null && (rows.size != PAGE_SIZE || next != PAGE_SIZE.toLong())) return null
    if (rows.isEmpty()) return if (query.isEmpty()) "No saved routines yet. Create one in Routines."
        else "No saved routine name matched. Try a shorter name or ask for all your routines."
    val lines = rows.map {
        val row = it as? Map<*, *> ?: return null
        if ((row["name"] as? String)?.contains(query, ignoreCase = true) != true) return null
        val name = row["name"].displayName() ?: return null
        val status = when {
            row["editable"] == false && "enabled" in row && row["enabled"] == null -> "Unavailable"
            row["editable"] != true -> return null
            row["enabled"] == true -> "Enabled"
            row["enabled"] == false -> "Disabled"
            else -> return null
        }
        "$name · $status"
    }
    return listText("Saved routines", lines, lines.size) +
        if (next != null) "\nMore routines matched. Try a longer name to narrow the list." else ""
}

private fun savedPages(page: Map<*, *>, query: String): String? {
    val empty = if (query.isEmpty()) "No saved Today pages yet. Save a layout in Today."
        else "No saved Today page title matched. Try a shorter title or ask for all your Today pages."
    return compactList(page, "pages", 24, "Saved Today pages", empty) { row ->
        val title = row["title"] as? String ?: return@compactList null
        if (!title.contains(query, ignoreCase = true)) return@compactList null
        val sections = row["sections"] as? List<*> ?: return@compactList null
        if (sections.size > 9 || sections.any { it !is String || it.isBlank() }) return@compactList null
        val count = if (sections.size == 1) "1 section" else "${sections.size} sections"
        (title.displayName() ?: "Untitled page") + " · " + count
    }
}

private fun savedPlaces(page: Map<*, *>, query: String, truncated: Boolean): String? {
    val empty = if (query.isEmpty()) "No saved places found in the Maps records checked."
        else "No saved place name matched in the Maps records checked. Try a shorter name."
    val result = compactList(page, "items", 1000, "Saved places in Maps", empty) { row ->
        val name = row["title"] as? String ?: return@compactList null
        if (name.length > 120 || !name.contains(query, ignoreCase = true)) return@compactList null
        name.displayName(120)
    } ?: return null
    return if (truncated) "$result\nOnly the 1,000 most recently updated Maps records were checked." else result
}

private fun activeStudySessions(page: Map<*, *>, query: String, truncated: Boolean): String? {
    if (page["includeFinished"] != false || page["offset"] != 0L || "nextOffset" !in page) return null
    val total = page["total"] as? Long ?: return null
    if (query.isEmpty() && truncated && total != 1000L) return null
    val next = if (total > PAGE_SIZE) PAGE_SIZE.toLong() else null
    if (page["nextOffset"] != next) return null
    val empty = if (query.isEmpty()) "No active Study sessions found."
        else "No matching goal in the active Study sessions checked. Try a shorter goal."
    val result = compactList(page, "sessions", 1000, "Active Study sessions · goals", empty) { row ->
        if (row["lifecycle"] != "ACTIVE" || "goal" !in row) return@compactList null
        val stage = TutorStage.entries.firstOrNull { it.name == row["stage"] } ?: return@compactList null
        val goal = when (val value = row["goal"]) {
            null -> if (query.isEmpty()) "No goal set" else return@compactList null
            is String -> if (value.length <= 120 && value.contains(query, ignoreCase = true)) value.displayName(120) else null
            else -> null
        } ?: return@compactList null
        "$goal · " + stage.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }
    } ?: return null
    return if (truncated) "$result\nOnly the 1,000 most recently updated active Study sessions were checked." else result
}
