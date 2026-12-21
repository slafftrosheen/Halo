package com.halo.app.ai

internal enum class RelatedState { MODEL, SOURCES, CONSENT, CHANGED, UNAVAILABLE, EMPTY, READY }

internal data class RelatedPassage(val kind: String, val title: String, val excerpt: String, val version: String)

internal data class RelatedSearch(val state: RelatedState, val matches: List<RelatedPassage> = emptyList())

internal fun RelatedSearch.toCompactReply(): String {
    val rows = org.json.JSONArray()
    for (match in matches.take(3)) {
        val row = org.json.JSONObject().put("kind", match.kind).put("title", match.title)
            .put("version", match.version).put("excerpt", match.excerpt.take(280).trimEnd { it.isHighSurrogate() })
        if (rows.toString().length + row.toString().length > 3300) break
        rows.put(row)
    }
    return org.json.JSONObject().put("related", true).put("state", state.name).put("passages", rows).toString()
}

// Study index headers carry internal provenance. They never belong in chat or in a provider prompt.
private val provenance = Regex("""(?m)^Selected source: [^\r\n]*""")
private val spaces = Regex("""[\s\p{Cc}\u2028-\u202e\u2066-\u2069]+""")
internal fun cleanRelatedText(value: String, limit: Int): String =
    value.replace(provenance, "").replace(spaces, " ").trim().trimStart { it.isLowSurrogate() }
        .take(limit).trimEnd { it.isHighSurrogate() }
