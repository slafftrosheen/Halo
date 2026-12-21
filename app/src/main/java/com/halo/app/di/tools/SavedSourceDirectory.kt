package com.halo.app.di.tools

import com.halo.app.everyday.collectors.*
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

// Keep JSON below the runtime's 4,096-character truncation boundary, including the envelope.
private const val DIRECTORY_BUDGET = 3_799
private const val COMPACT_ROWS = 5

/** Bound the escaped string, keeping complete UTF-16 pairs when a headline needs shortening. */
private fun String.displayPrefix(budget: Int): String {
    if (JSONObject.quote(this).length <= budget) return this
    var low = 0
    var high = minOf(length, budget)
    while (low < high) {
        val mid = (low + high + 1) / 2
        if (JSONObject.quote(take(mid) + "…").length <= budget) low = mid else high = mid - 1
    }
    if (low > 0 && this[low - 1].isHighSurrogate()) low--
    return take(low) + "…"
}

/** Only the current source revision can provide a read identity. */
internal fun CollectorState.currentSourceSnapshot() = snapshot?.takeIf {
    it.sourceId == source.id && it.sourceVersion == source.version
}

private val CollectorSource.activeForReading get() = selected && enabled && !muted

private fun CollectorPayload.itemCount() = when (this) {
    is CollectorPayload.Articles -> items.size
    is CollectorPayload.Local -> items.size
    is CollectorPayload.Warnings -> items.size
    is CollectorPayload.Calendar -> preview.records.size
    is CollectorPayload.Weather, is CollectorPayload.AirQuality -> 1
}

/** Read-only projection of the same selected feeds as Your Sources. Never schedules a refresh. */
internal class SavedSourceDirectory(private val now: Instant, private val power: Boolean) {
    private val mode = if (power) "Power" else "Local"

    fun summary(row: CollectorState): JSONObject {
        val source = row.source
        val current = row.currentSourceSnapshot()
        val available = current?.takeIf { source.activeForReading }
        val count = available?.payload?.itemCount() ?: 0
        val status = when {
            !source.selected -> "NOT_SELECTED"
            !source.enabled -> "DISABLED"
            source.muted -> "MUTED"
            current == null && row.snapshot != null -> "OUTDATED_CACHE"
            current == null -> "NO_CACHE"
            count == 0 -> "EMPTY"
            else -> "READY"
        }
        return JSONObject().put("id", source.id).put("version", source.version)
            .put("title", source.title).put("publisher", source.publisher)
            .put("kind", source.kind.name).put("category", source.category.name).put("language", source.language)
            .put("selected", source.selected).put("enabled", source.enabled).put("muted", source.muted)
            .put("childApproved", source.childApproved).put("refreshMinutes", source.refreshMinutes)
            .put("active", source.activeForReading).put("readable", count > 0).put("readStatus", status)
            .put("itemCount", count).put("contentRevision", available?.contentRevision)
            .put("retrievedAt", available?.retrievedAt?.toString()).put("verifiedAt", available?.verifiedAt?.toString())
            .put("expiresAt", available?.expiresAt?.toString()).put("attempt", row.attempt.state.name)
            .put("attemptedAt", row.attempt.at?.toString()).put("nextAllowedAt", row.attempt.nextAllowedAt?.toString())
            .put("stale", available?.stale(now, source.external, power) ?: true)
            .put("mode", mode).put("cached", current != null)
            .put("city", source.place?.name).put("followPhoneLocation", source.followPhoneLocation)
            .put("publisherUrl", source.attributionUrl).put("untrustedContent", true)
    }

    private data class Hit(
        val source: CollectorSource, val snapshot: CollectorSnapshot, val article: ArticleFact, val titleMatches: Int,
    )

    private fun articleRow(hit: Hit): JSONObject {
        val (source, snapshot, article) = hit
        return JSONObject().put("id", source.id).put("version", source.version)
            .put("sourceTitle", source.title).put("contentRevision", snapshot.contentRevision)
            .put("articleId", article.id).put("title", article.title.displayPrefix(242)).put("readable", true)
            .put("publisher", article.publisher.take(200)).put("url", article.url)
            .put("summaryPreview", article.text.take(321).displayPrefix(322)).put("contentStatus", article.contentStatus)
            .put("publishedAt", article.publishedAt?.toString() ?: JSONObject.NULL)
            .put("retrievedAt", snapshot.retrievedAt.toString()).put("verifiedAt", snapshot.verifiedAt.toString())
            .put("stale", snapshot.stale(now, source.external, power))
    }

    fun query(states: List<CollectorState>, arguments: Map<String, Any?>, child: Boolean): JSONObject {
        val query = (arguments["query"] as? String).orEmpty().trim()
        val terms = (arguments["articleQuery"] as? String).orEmpty()
            .split(Regex("\\s+")).filter(String::isNotBlank).distinct()
        val articles = arguments["view"] == "ARTICLES" || terms.isNotEmpty()
        val offset = (arguments["offset"] as? Number)?.toInt() ?: 0
        val compact = arguments["compact"] == true
        val requested = (arguments["limit"] as? Number)?.toInt() ?: if (articles) 8 else 12
        val limit = if (compact) minOf(requested, COMPACT_ROWS) else requested
        val language = arguments["language"] as? String
        val matches = states.filter { row ->
            val source = row.source
            (!child || source.childApproved && source.external && source.activeForReading) &&
                (!articles || source.kind == CollectorKind.FEED && source.activeForReading) &&
                (arguments["activeOnly"] != true || source.activeForReading) &&
                (arguments["selectedOnly"] != true || source.selected) &&
                (arguments["kind"] == null || source.kind.name == arguments["kind"]) &&
                (arguments["category"] == null || source.category.name == arguments["category"]) &&
                (language == null || source.language.equals(language, ignoreCase = true)) &&
                (source.title.contains(query, ignoreCase = true) || source.publisher.contains(query, ignoreCase = true))
        }
        val active = matches.filter { it.source.activeForReading }
        val readable = active.filter { (it.currentSourceSnapshot()?.payload?.itemCount() ?: 0) > 0 }
        val coverage = JSONObject().put("matchedSources", matches.size).put("selectedSources", matches.count { it.source.selected })
            .put("activeSources", active.size).put("readableSources", readable.size)
            .put("activeFeeds", active.count { it.source.kind == CollectorKind.FEED })
            .put("readableFeeds", readable.count { it.source.kind == CollectorKind.FEED })
            .put("staleFeeds", readable.count {
                it.source.kind == CollectorKind.FEED && it.currentSourceSnapshot()?.stale(now, true, power) == true
            })
        val result = JSONObject().put("untrustedContent", true).put("mode", mode)
            .put("coverage", coverage).put("fetched", false)
        val rows: List<JSONObject>
        val total: Int
        if (articles) {
            val hits = readable.flatMap { row ->
                val snapshot = requireNotNull(row.currentSourceSnapshot())
                val items = (snapshot.payload as? CollectorPayload.Articles)?.items.orEmpty()
                items.mapNotNull { item ->
                    val titleHits = terms.count { item.title.contains(it, ignoreCase = true) }
                    if (titleHits != terms.size && !terms.all {
                            item.title.contains(it, ignoreCase = true) || item.text.contains(it, ignoreCase = true)
                        }) null
                    else Hit(row.source, snapshot, item, titleHits)
                }
            }.sortedWith(compareByDescending<Hit> { it.titleMatches }
                .thenByDescending { it.article.publishedAt ?: Instant.MIN }
                .thenByDescending { it.snapshot.retrievedAt }
                .thenBy { it.source.id }.thenBy { it.article.id })
            total = hits.size
            rows = hits.drop(offset).take(limit).map(::articleRow)
        } else {
            total = matches.size
            rows = matches.sortedWith(compareBy<CollectorState> { !it.source.activeForReading }
                .thenBy { !it.source.selected }.thenBy { it.source.title }.thenBy { it.source.id })
                .drop(offset).take(limit).map(::summary)
        }
        val page = JSONArray()
        result.put("view", if (articles) "ARTICLES" else "SOURCES").put("compact", compact)
            .put(if (articles) "articles" else "sources", page).put("total", total)
            .put("offset", offset).put("nextOffset", Int.MAX_VALUE)
        var remaining = DIRECTORY_BUDGET - result.toString().length
        for (full in rows) {
            val row = if (compact) compactRow(full, articles) else full
            // A long attribution URL must not crowd out the exact ID of the first matching item.
            if (!compact && page.length() == 0 && row.toString().length > remaining) {
                row.remove(if (articles) "url" else "publisherUrl")
            }
            val cost = row.toString().length + if (page.length() == 0) 0 else 1
            if (page.length() > 0 && cost > remaining) break
            page.put(row)
            remaining -= cost
        }
        if (compact) {
            // Titles come first. Only add the complete read identity when it fits.
            for (index in 0 until page.length()) {
                val full = rows[index]
                if (!full.has("contentRevision")) continue
                val reference = JSONObject().put("contentRevision", full.getString("contentRevision"))
                if (articles) reference.put("articleId", full.getString("articleId"))
                val cost = reference.toString().length - 1 // replace braces with one leading comma
                if (cost > remaining) continue
                val row = page.getJSONObject(index)
                reference.keys().forEach { key -> row.put(key, reference.get(key)) }
                remaining -= cost
            }
        }
        return result.put("nextOffset", (offset + page.length()).takeIf { it < total } ?: JSONObject.NULL)
    }

    private fun compactRow(row: JSONObject, article: Boolean): JSONObject {
        val compact = JSONObject().put("title", row.getString("title").displayPrefix(208))
            .put("publisher", row.getString("publisher").displayPrefix(96))
        val fields = if (article) listOf("publishedAt") else listOf("kind", "selected", "active", "readStatus", "itemCount")
        for (key in listOf("id", "version", "readable", "stale") + fields) compact.put(key, row.get(key))
        return compact
    }
}
