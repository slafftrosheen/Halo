package com.halo.app.di.tools

/** Literal display-name lookup. Never search credentials, action bodies or owner identifiers. */
internal val inventoryQuerySchema = mapOf("type" to "string", "minLength" to 1, "maxLength" to 80)

internal fun Map<String, Any>.inventoryQuery(): String {
    if ("query" !in this) return ""
    val text = requireNotNull(this["query"] as? String)
    require(text.length in 1..80 && text.isNotBlank() && text.none(Char::isISOControl))
    return text.trim()
}

/** Preserve a matching term even when it occurs beyond the normal display preview. */
internal fun String.inventoryExcerpt(query: String): String {
    if (length <= 120) return this
    val match = indexOf(query, ignoreCase = true)
    if (match + query.length <= 119) return take(119).dropLastWhile(Char::isHighSurrogate) + "…"
    val start = (match - 16).coerceAtLeast(0)
    val excerpt = substring(start).dropWhile(Char::isLowSurrogate)
    return if (excerpt.length <= 119) "…" + excerpt
        else "…" + excerpt.take(118).dropLastWhile(Char::isHighSurrogate) + "…"
}
