package com.halo.app.ui.everyday

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.everyday.collectors.ArticleContent
import com.halo.app.everyday.collectors.ArticleFact
import com.halo.app.ui.theme.HostlessHaloTheme
import java.time.Instant
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class SourceArticleReaderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun readerOffersTheSavedBodyAndFallsBackForRestrictedPages() {
        val article = ArticleFact("report", "First snow", "From the feed.", "https://example.org/report",
            "City News", Instant.EPOCH, "en")
        val page = ArticleContent("First snow\n\nThe full story.", emptyList(), "PAGE_CAPTURED",
            requireNotNull(article.url), Instant.EPOCH.toString())
        assertEquals(ArticleReaderCopy(page.text, "The full story.", true), article.readerCopy(page))
        val fallback = ArticleReaderCopy(article.text, article.text, false)
        assertEquals(fallback, article.readerCopy(null))
        assertEquals(fallback, article.readerCopy(page.copy(status = "RESTRICTED_PAGE")))
        assertEquals(fallback, article.readerCopy(page.copy(text = "")))
        assertEquals(ArticleReaderCopy(page.text, "The full story.", false),
            article.readerCopy(page.copy(status = "TEXT_LIMIT")))
    }

    @Test fun pagesPreserveAllCharactersAndNeverCutAnEmojiInHalf() {
        val article = "📚".repeat(234) + "\n\nOne paragraph.\n\n" + "Word ".repeat(120)
        val pages = articleReaderPages(article, 37)
        assertEquals(article, pages.joinToString(""))
        assertTrue(pages.all { it.length in 1..37 && !it.first().isLowSurrogate() && !it.last().isHighSurrogate() })
    }

    @Test fun narrowReaderSupportsLargerTextNavigationAndOriginalText() {
        val body = "word ".repeat(400) + "Last sentence."
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    SourceArticleReader("Saved text", body)
                }
            }
        }
        compose.onNodeWithText("Page 1 of 2").assertExists()
        compose.onNodeWithText("Larger text").performClick().assertIsSelected()
        compose.onNodeWithText("Next page").performScrollTo().performClick()
        compose.onNodeWithText("Page 2 of 2").assertExists()
        compose.onNodeWithText("Last sentence.", substring = true).assertExists()
        compose.onNodeWithText("Previous page").performScrollTo().performClick()
        compose.onNodeWithText("Page 1 of 2").assertExists()
        compose.onNodeWithText("Original text").performScrollTo().performClick()
        compose.onNodeWithText("Saved text").assertExists()
        compose.onNodeWithText("Next page").assertDoesNotExist()
    }
}
