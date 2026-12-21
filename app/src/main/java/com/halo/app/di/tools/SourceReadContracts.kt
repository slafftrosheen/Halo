package com.halo.app.di.tools

import com.halo.app.di.tools.EverydayToolContracts.array
import com.halo.app.di.tools.EverydayToolContracts.choice
import com.halo.app.di.tools.EverydayToolContracts.number
import com.halo.app.di.tools.EverydayToolContracts.obj
import com.halo.app.di.tools.EverydayToolContracts.text

/** Preserve collector identities between discovery, reading and keeping a story. */
internal object SourceReadContracts {
    private val flag = mapOf("type" to "boolean")
    private val count = number(0, 2_000_000)
    private val continuation = mapOf("type" to listOf("integer", "null"), "minimum" to 0, "maximum" to 2_000_000)
    private val instant = text(64)
    private val identity = mapOf("id" to text(160), "version" to number(1, Long.MAX_VALUE),
        "contentRevision" to text(200), "retrievedAt" to instant, "verifiedAt" to instant, "stale" to flag)
    private val summary = identity + mapOf(
        "title" to text(200), "publisher" to text(200), "kind" to text(32), "category" to text(32),
        "language" to text(24), "selected" to flag, "enabled" to flag, "muted" to flag,
        "childApproved" to flag, "refreshMinutes" to number(15, 1440),
        "active" to flag, "readable" to flag, "itemCount" to count, "readStatus" to choice(listOf(
            "NOT_SELECTED", "DISABLED", "MUTED", "OUTDATED_CACHE", "NO_CACHE", "EMPTY", "READY")),
        "expiresAt" to instant, "attempt" to text(64), "attemptedAt" to instant,
        "nextAllowedAt" to instant, "mode" to text(12), "cached" to flag, "city" to text(120),
        "followPhoneLocation" to flag, "publisherUrl" to text(4096), "untrustedContent" to flag,
    )
    private val required = listOf("id", "version", "title", "kind", "active", "readable", "readStatus",
        "itemCount", "cached", "stale", "untrustedContent")

    fun directory(): Map<String, Any> {
        val coverage = listOf("matchedSources", "selectedSources", "activeSources", "readableSources",
            "activeFeeds", "readableFeeds", "staleFeeds")
        val article = obj(identity + mapOf(
            "sourceTitle" to text(200), "articleId" to text(4096), "title" to text(240), "readable" to flag,
            "publisher" to text(200), "url" to text(4096), "summaryPreview" to text(320),
            "contentStatus" to text(64), "publishedAt" to mapOf("type" to listOf("string", "null"), "maxLength" to 64),
        ), listOf("id", "version", "title", "publisher", "publishedAt", "readable", "stale"))
        val sourceFields = listOf("id", "version", "title", "publisher", "kind", "selected", "active", "readable",
            "readStatus", "itemCount", "stale")
        return obj(mapOf("view" to choice(listOf("SOURCES", "ARTICLES")), "compact" to flag, "mode" to text(12), "fetched" to flag,
            "coverage" to obj(coverage.associateWith { count }, coverage), "untrustedContent" to flag,
            "sources" to array(obj(summary, sourceFields), 50), "articles" to array(article, 50),
            "total" to count, "offset" to count, "nextOffset" to continuation),
            listOf("view", "compact", "mode", "fetched", "coverage", "untrustedContent", "total", "nextOffset"))
    }

    fun detail(): Map<String, Any> {
        // The payload also carries kind-specific weather, alert, calendar and local fact properties.
        val content = mapOf("type" to "object", "properties" to mapOf(
            "available" to flag, "untrustedContent" to flag, "type" to text(32),
            "items" to array(mapOf("type" to "object"), 5), "totalItems" to count,
            "nextOffset" to continuation, "nextTextOffset" to continuation, "nextImageOffset" to continuation,
            "contentStatus" to text(64), "bodyAvailable" to flag, "textSource" to text(32),
            "textOffset" to count, "imageOffset" to count, "totalImages" to count, "totalCharacters" to count,
        ), "required" to listOf("available", "untrustedContent"))
        val shortFields = mapOf("compact" to flag, "untrustedContent" to flag, "id" to text(160),
            "version" to number(1, Long.MAX_VALUE), "articleId" to text(4096), "contentRevision" to text(200),
            "title" to text(200), "publisher" to text(200), "stale" to flag,
            "textSource" to choice(listOf("SAVED_ARTICLE", "FEED_SUMMARY")), "contentStatus" to text(64),
            "textOffset" to count, "nextTextOffset" to continuation, "text" to text(3600))
        val articleFields = shortFields + ("readingText" to text(1950))
        val compact = obj(articleFields, shortFields.keys.toList())
        val full = obj(summary + ("content" to content), required + "content")
        return obj(summary + articleFields + ("content" to content)) + ("oneOf" to listOf(full, compact))
    }
}
