package com.halo.app.data.search

import com.halo.app.data.notebook.WorkspaceObjectType
import org.json.JSONArray
import org.json.JSONObject

/** A transient read of one committed item. Never persist search excerpts as assistant memory. */
internal data class SavedLibraryItem(
    val id: String,
    val kind: String,
    val title: String,
    val version: String,
    val body: String?,
    val origin: SavedLibraryOrigin? = null,
) {
    companion object {
        const val MAX_RESULTS = 8
        private const val COMPACT_LIMIT = 3600
        val types = setOf(WorkspaceObjectType.NOTE, WorkspaceObjectType.CANVAS, WorkspaceObjectType.ARTIFACT,
            WorkspaceObjectType.FILE, WorkspaceObjectType.MEDIA)

        /** Budget complete encoded rows, never slice JSON or replace an ID with a shortened value. */
        fun compactResults(items: List<JSONObject>, total: Int, moreCandidates: Boolean,
                           offset: Int = 0, limit: Int = MAX_RESULTS): String {
            val page = JSONArray()
            val result = JSONObject().put("items", page).put("total", total).put("truncated", false)
                .put("offset", offset).put("nextOffset", Int.MAX_VALUE)
            for (item in items.take(limit.coerceIn(1, MAX_RESULTS))) {
                if (result.toString().length + item.toString().length + 1 > COMPACT_LIMIT) break
                page.put(item)
            }
            val end = offset + page.length()
            if (page.length() > 0 && end < total) result.put("nextOffset", end) else result.remove("nextOffset")
            return result.put("truncated", moreCandidates || total > end).toString()
        }
    }

    private fun header() = JSONObject().put("id", id).put("version", version).put("kind", kind)
        .put("title", title.take(96).trimEnd { it.isHighSurrogate() }.replace('\n', ' ').replace('\r', ' '))

    fun summary(query: String): JSONObject {
        // A hit near the end of a short reading must not discard its leading quantity or units.
        val preview = body?.let {
            when {
                // The verified room summary precedes the wall list. A topic query can still match a wall.
                origin == SavedLibraryOrigin.MEASURE && kind == "FILE" && query.isBlank() ->
                    it.substringBefore("\n\n").replace("\n", " • ")
                it.length <= 160 -> it
                else -> WorkspaceLocalContentSearch.snippet(it, query)
            }
        }.orEmpty()
            .trim().trimStart { it.isLowSurrogate() }.take(160).trimEnd { it.isHighSurrogate() }
        return header().put("origin", origin?.name ?: kind).put("preview", preview)
    }

    /** JSON escaping can expand a single character to six units, including ordinary document controls. */
    fun compactRead(offset: Int): String? {
        val text = body ?: return if (offset == 0) header().toString() else null
        if (offset !in 0..text.length || text.getOrNull(offset)?.isLowSurrogate() == true) return null
        var end = offset + minOf(3400, text.length - offset)
        while (true) {
            if (text.getOrNull(end)?.isLowSurrogate() == true) end--
            val output = header().put("offset", offset).put("text", text.substring(offset, end))
            if (end < text.length) output.put("nextOffset", end)
            val encoded = output.toString()
            if (encoded.length <= COMPACT_LIMIT) return encoded
            if (end - offset <= 2) return null
            end = offset + (end - offset) / 2
        }
    }

    fun matches(query: String): Boolean = query.isEmpty() || WorkspaceLocalContentSearch.matches(title, query) ||
        body?.let { WorkspaceLocalContentSearch.matches(it, query) } == true

    /** One line per source, with a bounded excerpt only for a specific search. */
    fun result(query: String): String {
        val excerpt = body?.takeIf { query.isNotEmpty() && it.isNotBlank() }?.let {
            WorkspaceLocalContentSearch.snippet(it, query).trim().trimStart { c -> c.isLowSurrogate() }
                .trimEnd { c -> c.isHighSurrogate() }
        }
        return buildString {
            append("- [").append(id).append("] ").append(kind).append(" · ").append(title.take(120).trimEnd { it.isHighSurrogate() })
            if (!excerpt.isNullOrBlank()) append(" — ").append(excerpt)
        }.replace('\n', ' ').replace('\r', ' ')
    }

    /** UTF-16 offsets match the existing Notebook and file tools. Do not cut a surrogate pair. */
    fun read(offset: Int): String? {
        val text = body.orEmpty()
        if (offset !in 0..text.length || text.getOrNull(offset)?.isLowSurrogate() == true) return null
        var end = (offset + 3400).coerceAtMost(text.length)
        if (text.getOrNull(end)?.isLowSurrogate() == true) end--
        return buildString {
            append("[").append(id).append("] ").append(kind).append(" · ").append(title.take(160).trimEnd { it.isHighSurrogate() })
            append("\nsourceVersion=").append(version)
            if (body == null) append("\nMetadata only. No file or image content was read.")
            else {
                append(" offset=").append(offset)
                if (end < text.length) append(" nextOffset=").append(end)
                append("\n").append(text.substring(offset, end))
            }
        }
    }
}
