package com.halo.app.data.workspace

/** Navigation carries first-party block IDs only. The request text and any live data stay out of the route. */
internal data class AdaptiveWidgetDraftEntry(val sections: List<AdaptiveSlot>, val familyRevision: Long) {
    init {
        require(sections.size <= MAX_SECTIONS && sections.distinct() == sections && familyRevision >= 0)
    }

    fun route() = "$ROOT/${sections.joinToString(",") { it.name }.ifEmpty { "empty" }}/$familyRevision"

    companion object {
        private const val ROOT = "home/widget-draft"
        const val PATTERN = "$ROOT/{sections}/{familyRevision}"
        const val MAX_SECTIONS = 9

        fun parse(route: String): AdaptiveWidgetDraftEntry? {
            if (!route.startsWith("$ROOT/") || route.length > 200) return null
            val parts = route.removePrefix("$ROOT/").split('/')
            if (parts.size != 2) return null
            return fromArguments(parts[0], parts[1])?.takeIf { it.route() == route }
        }

        fun fromArguments(sections: String?, familyRevision: String?): AdaptiveWidgetDraftEntry? {
            val revision = familyRevision?.toLongOrNull() ?: return null
            val tokens = if (sections == "empty") emptyList() else sections?.split(',') ?: return null
            if (tokens.size > MAX_SECTIONS) return null
            val slots = tokens.map { token -> AdaptiveSlot.entries.firstOrNull { it.name == token } ?: return null }
            return runCatching { AdaptiveWidgetDraftEntry(slots, revision) }.getOrNull()
        }
    }
}
