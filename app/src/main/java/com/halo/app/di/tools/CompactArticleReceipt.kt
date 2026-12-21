package com.halo.app.di.tools

import com.halo.app.everyday.collectors.articleReadingText
import org.json.JSONObject

/** Reuse the canonical saved page and its fallback decision. Never emit image or provider data. */
internal fun compactArticleReceipt(source: JSONObject, content: JSONObject): JSONObject {
    val item = content.getJSONArray("items").getJSONObject(0)
    val offset = content.getInt("textOffset")
    val text = item.getString("text")
    val output = JSONObject().put("compact", true).put("untrustedContent", true)
        .put("id", source.getString("id")).put("version", source.getLong("version"))
        .put("articleId", item.getString("id")).put("contentRevision", source.getString("contentRevision"))
        .put("stale", source.getBoolean("stale")).put("title", articlePrefix(item.getString("title"), 200))
        .put("publisher", articlePrefix(item.getString("publisher"), 200))
        .put("textSource", content.getString("textSource")).put("contentStatus", content.getString("contentStatus"))
        .put("textOffset", offset).put("nextTextOffset", Int.MAX_VALUE).put("text", "")
    val available = 3600 - output.toString().length
    require(available >= 0)
    // The local reader also has a 2,000-character speech limit. Preserve the exact source
    // substring for continuation, and include a complete display rendering only when it fits.
    var excerpt = articleChunk(text, minOf(available, 1950))
    val title = item.getString("title")
    if (articleReadingText(excerpt, title, offset == 0) != excerpt && available > 100) {
        // Flattened paragraphs add escaped newlines. Allow a smaller second pass for dense text.
        for (budget in listOf((available - 40) / 2, available / 3)) {
            val raw = articleChunk(text, budget)
            val rendered = articleReadingText(raw, title, offset == 0)
            if (rendered.isBlank() || rendered == raw || rendered.length > 1950) continue
            val cost = JSONObject.quote(raw).length - 2 + JSONObject.quote(rendered).length + ",\"readingText\":".length
            if (cost <= available) {
                output.put("readingText", rendered)
                excerpt = raw
                break
            }
        }
    }
    require(excerpt.isNotEmpty() || text.isEmpty())
    val next = offset + excerpt.length
    return output.put("text", excerpt)
        .put("nextTextOffset", next.takeIf { it < content.getInt("totalCharacters") } ?: JSONObject.NULL)
}

private fun articleChunk(text: String, budget: Int): String {
    val fits = articlePrefix(text, budget)
    if (fits.length == text.length || fits.length < 80) return fits
    val lowerBound = fits.length * 2 / 3
    val sentenceEnd = fits.indexOfLast { it == '\n' || it in ".!?" }
    if (sentenceEnd >= lowerBound) return fits.take(sentenceEnd + 1)
    val wordEnd = fits.indexOfLast { it.isWhitespace() }
    return if (wordEnd >= lowerBound) fits.take(wordEnd + 1) else fits
}

private fun articlePrefix(text: String, budget: Int): String {
    var low = 0
    var high = minOf(text.length, budget)
    while (low < high) {
        val mid = (low + high + 1) / 2
        if (JSONObject.quote(text.substring(0, mid)).length - 2 <= budget) low = mid else high = mid - 1
    }
    if (low > 0 && text[low - 1].isHighSurrogate()) low--
    return text.substring(0, low)
}
