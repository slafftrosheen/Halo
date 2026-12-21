package com.halo.runtime.cognition.native

import com.halo.cognition.language.HaloRequest
import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer

internal fun sourceReadArguments(kind: HaloRequest): Map<String, Any> = mapOf(
    "view" to if (kind == HaloRequest.ARTICLES) "ARTICLES" else "SOURCES",
    "compact" to true, "selectedOnly" to true, "limit" to 5,
)

private fun Any?.asLabel(): String? = (this as? String)?.replace(Regex("""[\p{C}\s]+"""), " ")
    ?.trim()?.takeIf(String::isNotBlank)?.take(240)

/** Render the confirmed, selected page locally. Treat text as display-only, even for speech. */
internal fun sourceReadResponse(details: String, view: String, filters: Map<String, Any?> = emptyMap()): String {
    val unavailable = "I couldn’t read that saved page. Open Sources to check the selected feeds and their last update."
    val page = runCatching { ToolArgumentCanonicalizer.parseToArgumentsMap(details) }.getOrNull() ?: return unavailable
    if (page["view"] != view || page["compact"] != true || page["fetched"] != false) return unavailable
    val headlines = view == "ARTICLES"
    val rows = page[if (headlines) "articles" else "sources"] as? List<*> ?: return unavailable
    val total = (page["total"] as? Number)?.toInt() ?: return unavailable
    if (rows.isEmpty()) {
        val active = ((page["coverage"] as? Map<*, *>)?.get("activeFeeds") as? Number)?.toInt()
        return when {
            total > 0 -> unavailable
            !headlines -> "There are no selected sources yet. Choose a feed in Sources."
            "articleQuery" in filters || "query" in filters ->
                "No saved headlines matched. Try a different topic or check your selected feeds in Sources."
            active == 0 -> "There are no active news feeds. Select a feed in Sources and check that it’s enabled."
            else -> "No headlines are saved yet. Open Sources and refresh your selected feeds."
        }
    }
    val lines = rows.take(5).mapIndexed { index, item ->
        val row = item as? Map<*, *> ?: return unavailable
        val title = row["title"].asLabel() ?: return unavailable
        val publisher = row["publisher"].asLabel()?.takeIf { !it.equals(title, true) }
        val state = when {
            !headlines && row["selected"] != true -> return unavailable
            !headlines && row["active"] == false -> "inactive"
            !headlines && row["readable"] == false -> "no saved items"
            row["stale"] == true -> "out of date"
            else -> null
        }
        (index + 1).toString() + ". " + listOfNotNull(title, publisher, state).joinToString(" · ")
    }
    val label = if (headlines) "Saved headlines" else "Selected sources"
    val offset = (page["offset"] as? Number)?.toInt() ?: 0
    val range = if (offset > 0) "${offset + 1}–${offset + lines.size}" else lines.size.toString()
    return "$label ($range of $total)\n" + lines.joinToString("\n")
}
