package com.halo.app.di.tools

import android.app.Application
import com.halo.app.everyday.collectors.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class SavedSourceDirectoryTest {
    private val now = Instant.parse("2026-12-01T10:00:00Z")
    private val directory = SavedSourceDirectory(now, power = true)
    private val article = ArticleFact("report", "First snow", "A summary from the feed.",
        "https://example.org/report", "City News", now, "en")
    private val source = CollectorSource("city", "Weather desk", "City News", CollectorKind.FEED,
        SourceCategory.WORLD, "en", "https://example.org/weather", selected = true, childApproved = true)
    private val snapshot = CollectorSnapshot(source.id, source.version, CollectorPayload.Articles(listOf(article)),
        "saved-revision", now, now, now.plusSeconds(60))
    private fun row(s: CollectorSource, saved: CollectorSnapshot? = snapshot) = CollectorState(s, saved,
        CollectorAttempt(s.id, now, CollectorAttemptState.CURRENT))

    @Test fun kidsCoverageOnlyCountsPermittedSources() {
        val secret = source.copy(id = "adult", title = "Adults only", childApproved = false)
        val states = listOf(row(source), row(secret, snapshot.copy(sourceId = secret.id)),
            row(source.copy(id = "muted", muted = true)), row(source.copy(id = "off", enabled = false)),
            row(source.copy(id = "unselected", selected = false)))
        val feeds = directory.query(states, mapOf("kind" to "FEED"), child = true)
        assertEquals(1, feeds.getInt("total"))
        assertEquals(1, feeds.getJSONObject("coverage").getInt("matchedSources"))
        assertFalse(feeds.toString().contains("Adults only"))
        val headlines = directory.query(states, mapOf("view" to "ARTICLES"), child = true)
        assertEquals(1, headlines.getInt("total"))
        assertEquals("city", headlines.getJSONArray("articles").getJSONObject(0).getString("id"))
        assertFalse(headlines.getJSONArray("articles").getJSONObject(0).getBoolean("stale"))
    }

    @Test fun anObsoleteCacheHasNoReadIdentityOrHeadline() {
        for (old in listOf(snapshot.copy(sourceVersion = 2), snapshot.copy(sourceId = "other"))) {
            val state = row(source, old)
            val summary = directory.summary(state)
            assertFalse(summary.getBoolean("cached"))
            assertFalse(summary.has("contentRevision"))
            assertEquals("OUTDATED_CACHE", summary.getString("readStatus"))
            assertEquals(0, directory.query(listOf(state), mapOf("view" to "ARTICLES"), false).getInt("total"))
        }
    }

    @Test fun boundedPagesPreserveIdentityAndEveryResult() {
        val entries = (1..40).map { article.copy(id = it.toString().padStart(2000, 'x')) }
        val state = row(source, snapshot.copy(payload = CollectorPayload.Articles(entries)))
        var offset = 0
        val ids = mutableListOf<String>()
        do {
            val page = directory.query(listOf(state), mapOf("view" to "ARTICLES", "query" to "city",
                "limit" to 50, "offset" to offset), false)
            assertTrue(page.toString().length < 3_800)
            val items = page.getJSONArray("articles")
            for (i in 0 until items.length()) ids += items.getJSONObject(i).getString("articleId")
            if (page.isNull("nextOffset")) break
            val next = page.getInt("nextOffset")
            assertTrue(next > offset)
            offset = next
        } while (true)
        assertEquals(entries.map { it.id }.sorted(), ids)
    }

    @Test fun fiveCompactTitlesFitEvenWithEscapingAndLongIds() {
        val label = "🌐\n\"\\".repeat(40)
        val rows = (1..7).map { i ->
            val id = i.toString().padStart(160, 's')
            val item = article.copy(id = i.toString().padStart(2000, 'a'), title = label, publisher = label,
                url = "https://example.org/" + "u".repeat(4000))
            val publisher = source.copy(id = id, title = label, publisher = label, version = Long.MAX_VALUE)
            row(publisher, snapshot.copy(sourceId = id, sourceVersion = publisher.version,
                payload = CollectorPayload.Articles(listOf(item)), contentRevision = "r".repeat(200)))
        }
        for (view in listOf("ARTICLES", "SOURCES")) {
            val args = mapOf("view" to view, "compact" to true, "limit" to 5)
            val encoded = directory.query(rows, args, child = false).toString()
            assertTrue(encoded.length < 3800)
            val page = JSONObject(encoded)
            assertEquals(7, page.getJSONObject("coverage").getInt("readableFeeds"))
            assertEquals(7, page.getInt("total"))
            assertEquals(5, page.getInt("nextOffset"))
            val items = page.getJSONArray(view.lowercase())
            assertEquals(5, items.length())
            for (i in 0 until items.length()) {
                val item = items.getJSONObject(i)
                assertTrue(item.getString("title").isNotBlank())
                assertTrue(item.getString("publisher").isNotBlank())
                assertTrue(item.getBoolean("readable"))
                assertFalse(item.getBoolean("stale"))
                assertEquals(160, item.getString("id").length)
                assertFalse(item.has("articleId"))
            }
            val last = directory.query(rows, args + ("offset" to page.getInt("nextOffset")), false)
            assertEquals(2, last.getJSONArray(view.lowercase()).length())
            assertTrue(last.isNull("nextOffset"))
        }
    }

    @Test fun pagedArticlePreservesTextAndAllImageReferences() {
        val text = "a".repeat(SavedSourcePages.TEXT_PAGE - 1) + "🌨" + " tomorrow"
        val images = List(ArticleExtractor.MAX_IMAGES) { index -> ArticleImage("https://example.org/$index.jpg") }
        val body = ArticleContent(text, images, "PAGE_CAPTURED", requireNotNull(article.url), now.toString())
        val payload = CollectorPayload.Articles(listOf(article.copy(images = images, contentKey = "a".repeat(64))))
        val index = SavedSourcePages.read(payload, emptyMap()) { error("Index must not open the saved article") }
        assertTrue(index.getBoolean("previewOnly"))
        assertEquals(images.size, index.getJSONArray("items").getJSONObject(0).getInt("imageCount"))
        val request = mapOf("articleId" to article.id)
        val first = SavedSourcePages.read(payload, request) { body }
        assertEquals("SAVED_ARTICLE", first.getString("textSource"))
        assertTrue(first.getBoolean("bodyAvailable"))
        val next = first.getInt("nextTextOffset")
        assertEquals(SavedSourcePages.TEXT_PAGE - 1, next)
        val last = SavedSourcePages.read(payload, request + ("textOffset" to next)) { body }
        assertEquals(text, first.getJSONArray("items").getJSONObject(0).getString("text") +
            last.getJSONArray("items").getJSONObject(0).getString("text"))
        val urls = mutableListOf<String>()
        var page = first
        while (true) {
            val refs = page.getJSONArray("items").getJSONObject(0).getJSONArray("images")
            for (i in 0 until refs.length()) urls += refs.getJSONObject(i).getString("url")
            if (page.isNull("nextImageOffset")) break
            page = SavedSourcePages.read(payload, request + ("imageOffset" to page.getInt("nextImageOffset"))) { body }
        }
        assertEquals(images.map { it.url }, urls)
    }

    @Test fun missingOrRestrictedPagesUseAttributedFeedText() {
        val payload = CollectorPayload.Articles(listOf(article.copy(contentKey = "b".repeat(64))))
        val request = mapOf("articleId" to article.id)
        val missing = SavedSourcePages.read(payload, request) { null }
        assertEquals("MISSING_BODY", missing.getString("contentStatus"))
        val restricted = SavedSourcePages.read(payload, request) {
            ArticleContent("Page shell", emptyList(), "RESTRICTED_PAGE", requireNotNull(article.url), now.toString())
        }
        assertEquals("RESTRICTED_PAGE", restricted.getString("contentStatus"))
        for (page in listOf(missing, restricted)) {
            assertFalse(page.getBoolean("bodyAvailable"))
            assertEquals("FEED_SUMMARY", page.getString("textSource"))
            assertEquals(article.text, page.getJSONArray("items").getJSONObject(0).getString("text"))
        }
    }

    @Test fun compactBylineUsesRawContinuationAndOnlyCompleteDisplayExcerpts() {
        val raw = article.title + "Image source, City ImagesByJane DoeInternational Business Correspondent" +
            "Published4 minutes agoSnow returned.The forecast is clear. " + "Snow covered the city. ".repeat(310)
        val body = ArticleContent(raw, emptyList(), "PAGE_CAPTURED", requireNotNull(article.url), now.toString())
        val payload = CollectorPayload.Articles(listOf(article.copy(contentKey = "a".repeat(64))))
        val summary = directory.summary(row(source))
        fun read(offset: Int) = compactArticleReceipt(summary, SavedSourcePages.read(payload,
            mapOf("articleId" to article.id, "textOffset" to offset)) { body })
        val first = read(0)
        assertTrue(first.toString().length <= 3600)
        assertTrue(first.getString("readingText").contains("\nBy Jane Doe\n"))
        assertEquals(articleReadingText(first.getString("text"), article.title), first.getString("readingText"))
        val next = first.getInt("nextTextOffset")
        assertEquals(raw.take(next), first.getString("text"))
        val second = read(next)
        assertEquals(next, second.getInt("textOffset"))
        assertEquals(raw.substring(next, second.getInt("nextTextOffset")), second.getString("text"))
        assertFalse(second.has("readingText"))
    }

    @Test fun compactArticleReadsRemainComplete() {
        val text = "Forecast 🌦️\n\"wind\" and rain. ".repeat(600)
        val images = List(8) { ArticleImage("https://example.org/$it.jpg") }
        val body = ArticleContent(text, images, "PAGE_CAPTURED", requireNotNull(article.url), now.toString())
        val payload = CollectorPayload.Articles(listOf(article.copy(images = images, contentKey = "a".repeat(64))))
        val summary = directory.summary(row(source))
        var offset = 0
        val read = StringBuilder()
        do {
            val page = SavedSourcePages.read(payload, mapOf("articleId" to article.id, "textOffset" to offset)) { body }
            val encoded = compactArticleReceipt(summary, page).toString()
            assertTrue(encoded.length <= 3600)
            val receipt = JSONObject(encoded)
            assertEquals(source.id, receipt.getString("id"))
            assertEquals(source.version, receipt.getLong("version"))
            assertEquals(snapshot.contentRevision, receipt.getString("contentRevision"))
            assertEquals(article.id, receipt.getString("articleId"))
            assertEquals("SAVED_ARTICLE", receipt.getString("textSource"))
            assertFalse(receipt.has("images"))
            assertFalse(receipt.has("items"))
            val section = receipt.getString("text")
            assertFalse(section.last().isHighSurrogate())
            read.append(section)
            if (receipt.isNull("nextTextOffset")) break
            val next = receipt.getInt("nextTextOffset")
            assertEquals(offset + section.length, next)
            offset = next
        } while (true)
        assertEquals(text, read.toString())
    }
}
