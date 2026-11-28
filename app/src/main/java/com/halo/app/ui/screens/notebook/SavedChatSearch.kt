package com.halo.app.ui.screens.notebook

import com.halo.app.data.PersistedTurn

internal data class SavedChatMatch(val turnId: String?, val excerpt: String?)

/** Prefer the latest matching turn so a result can open exactly where its excerpt came from. */
internal fun matchSavedChat(title: String, chronologicalTurns: List<PersistedTurn>, query: String): SavedChatMatch? {
    val lookup = query.trim()
    if (lookup.isEmpty()) return SavedChatMatch(null, null)
    for (turn in chronologicalTurns.asReversed()) {
        for (text in listOf(turn.userText, turn.assistantText)) {
            val match = text.indexOf(lookup, ignoreCase = true)
            if (match < 0) continue
            val start = (match - 36).coerceAtLeast(0)
            val end = (match + lookup.length + 80).coerceAtMost(text.length)
            val excerpt = text.substring(start, end).replace(Regex("\\s+"), " ").trim()
            return SavedChatMatch(turn.id, excerpt
                .let { if (start > 0) "…$it" else it }
                .let { if (end < text.length) "$it…" else it })
        }
    }
    return SavedChatMatch(null, null).takeIf { title.contains(lookup, ignoreCase = true) }
}
