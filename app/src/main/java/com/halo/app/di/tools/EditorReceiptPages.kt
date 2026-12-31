package com.halo.app.di.tools

import com.halo.runtime.cognition.tools.ToolExecutionLimits
import org.json.JSONArray
import org.json.JSONObject

/** Stay inside the registry's actual serialized limit. Its general text truncation would leave
 * incomplete JSON or strand a layer ID. Fill independent lists fairly and advance by returned
 * items only, even when a title, emoji, or backslash expands during JSON serialization. */
internal class EditorRows(val name: String, val next: String, val start: Int, val total: Int,
    val candidates: JSONArray, val more: String? = null) {
    val page = JSONArray()
    var full = false
    init { require(start >= 0 && total >= 0 && (start <= total || candidates.length() == 0)) }
    fun mark(receipt: JSONObject) {
        val offset = start + page.length()
        receipt.put(name, page).put(next, if (offset < total) offset else JSONObject.NULL)
        if (more != null) receipt.put(more, offset < total)
    }
}

internal fun JSONObject.editorPages(vararg lists: EditorRows): JSONObject {
    lists.forEach { it.mark(this) }
    var added: Boolean
    do {
        added = false
        for (list in lists) {
            val at = list.page.length()
            if (list.full || at >= list.candidates.length()) continue
            list.page.put(list.candidates.get(at))
            list.mark(this)
            if (toString().length > ToolExecutionLimits.MAX_TOOL_OUTPUT_CHARS - 16) {
                list.page.remove(at)
                list.mark(this)
                list.full = true
            } else added = true
        }
    } while (added)
    check(lists.all { it.start >= it.total || it.page.length() > 0 })
    return this
}

/** Limit text by its quoted size while preserving a UTF-16 offset for the next page. */
internal fun String.editorExcerpt(offset: Int, maxChars: Int, quotedLimit: Int): String {
    require(offset in 0..length && getOrNull(offset)?.isLowSurrogate() != true)
    var hi = minOf(length - offset, maxChars)
    val full = substring(offset, offset + hi).dropLastWhile { it.isHighSurrogate() }
    if (JSONObject.quote(full).length <= quotedLimit) return full
    var lo = 0
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        if (JSONObject.quote(substring(offset, offset + mid)).length <= quotedLimit) lo = mid else hi = mid - 1
    }
    return substring(offset, offset + lo).dropLastWhile { it.isHighSurrogate() }
}
