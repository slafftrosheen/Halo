package com.halo.app.everyday.collectors

import org.junit.Assert.*
import org.junit.Test

class ArticleReadingTest {
    @Test fun capturedBlocksAndInlineMetadataKeepTheirBoundaries() {
        val html = "<article><header><h1>Coast</h1><div>By<span>Jane Doe</span><time>Today</time></div></header>" +
            "<figure><figcaption>Photo credit</figcaption></figure><p>First <em>real</em> sentence.</p>" +
            "<p>Second paragraph.</p><script>hidden</script><div hidden>hidden</div></article>"
        val content = ArticleExtractor.extract(html, "https://example.org/coast", "2026-12-01T10:00:00Z")
        assertEquals("PAGE_CAPTURED", content.status)
        assertEquals(listOf("Coast", "By Jane Doe Today", "Photo credit", "First real sentence.", "Second paragraph."),
            content.text.lines().filter { it.isNotBlank() })
    }

    @Test fun oldJoinedHeaderIsSeparatedOnlyForPresentation() {
        val title = "The coastal path reopens"
        val raw = title + "Image source, City ImagesByJane DoeInternational Business Correspondent" +
            "Published4 minutes agoFamilies returned.The path is open."
        assertEquals("Image source, City Images\nBy Jane Doe\nInternational Business Correspondent\n" +
            "Published 4 minutes ago\n\nFamilies returned.\n\nThe path is open.", articleReadingText(raw, title))
        val continued = "$title\nA second report."
        assertEquals(continued, articleReadingText(continued, title, firstPage = false))
    }

    @Test fun titlePrefixesLiteralTagsAndAddressesRemainPlainText() {
        val body = "Newsroom reports <b>literal</b> at https://example.org/News.Today and a@News.Today today."
        assertEquals(body, articleReadingText(body, "News"))
        assertEquals("News", articleReadingText("News", "News"))
    }

    @Test fun captureDoesNotSplitSurrogatesAtTheStorageLimit() {
        val before = "x".repeat(ArticleExtractor.MAX_TEXT - 1)
        val captured = ArticleExtractor.extract("<article>$before🌊</article>", "https://example.org/path", "")
        assertEquals("TEXT_LIMIT", captured.status)
        assertEquals(before.length, captured.text.length)
        assertEquals(before, captured.text)
    }
}
