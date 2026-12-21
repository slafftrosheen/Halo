package com.halo.app.ui.screens.notebook

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.data.memory.MemoryScope
import com.halo.app.data.memory.MemoryKind
import com.halo.app.data.memory.MemoryPageMetadata
import com.halo.app.data.memory.MemoryPageTagEntity
import com.halo.app.data.memory.MemoryRecord
import com.halo.app.data.memory.MemoryStatus
import com.halo.app.ui.saveToolPreview
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class MemoryBrowseControlsTest {
    @get:Rule val compose = createComposeRule()
    private var current by mutableStateOf(MemoryHubState(count = 5, loading = false))

    private fun show(scale: Float = 1f) {
        compose.setContent {
            HostlessHaloTheme(fontScale = scale) {
                Surface {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                        MemoryBrowseControls(current, current.query,
                            { current = current.copy(query = it) }, {},
                            { current = current.copy(group = it) }, { current = current.copy(scope = it) },
                            { current = current.copy(sort = it) },
                            { current = MemoryHubState(count = 5, loading = false) })
                    }
                }
            }
        }
    }

    @Test fun staleLoadingAndFailedResultsRemainUnavailable() {
        val result = current.copy(query = "old")
        assertTrue(result.canShowMatches("old"))
        assertFalse(result.canShowMatches("new"))
        assertFalse(result.copy(loading = true).canShowMatches("old"))
        assertFalse(result.copy(error = "load error").canShowMatches("old"))
    }

    private fun tagged(): MemoryHubState {
        val fact = MemoryRecord("a", "Basil", MemoryKind.FACT, MemoryScope.GLOBAL, null,
            1, 2, null, null, null, MemoryStatus.ACTIVE)
        val tags = listOf(
            MemoryPageTagEntity("a", "dārzs", "Dārzs"),
            MemoryPageTagEntity("b", "dārzs", "dārzs"),
            MemoryPageTagEntity("p", "dāvana", "Dāvana"),
            MemoryPageTagEntity("s", "dārzeņi", "Dārzeņi"),
            MemoryPageTagEntity("unavailable", "dārgums", "Dārgums"),
        )
        return MemoryHubState(loading = false, query = "#DĀ", count = 4,
            pages = listOf(fact, fact.copy(id = "b"), fact.copy(id = "p", kind = MemoryKind.PERSON),
                fact.copy(id = "s", scope = MemoryScope.PROJECT, scopeId = "project")),
            pageMetadata = MemoryPageMetadata(tags = tags))
    }

    @Test fun completionsRespectTypeScopeVisibilityAndFreshness() {
        val state = tagged()
        assertEquals(setOf("Dārzs", "Dāvana", "Dārzeņi"), state.tagCompletions("#DĀ").toSet())
        val narrow = state.copy(group = MemoryGroup.FACTS, scope = MemoryScope.GLOBAL)
        assertEquals(listOf("Dārzs"), narrow.tagCompletions("#DĀ"))
        assertTrue(narrow.tagCompletions("#").isEmpty())
        assertTrue(narrow.copy(loading = true).tagCompletions("#DĀ").isEmpty())
        assertTrue(narrow.copy(error = "offline").tagCompletions("#DĀ").isEmpty())
        assertTrue(narrow.copy(query = "DĀ").tagCompletions("DĀ").isEmpty())
        assertTrue(narrow.copy(query = "#Dārzs").tagCompletions("#Dārzs").isEmpty())
    }

    @Test fun tagReuseExcludesAssignedAndUnavailablePagesAndMatchesLocalizedPrefixes() {
        val state = tagged()
        val available = state.pages.mapTo(mutableSetOf()) { it.id }
        assertEquals(setOf("Dārzeņi", "Dāvana"), availableMemoryTags("a", available, state.pageMetadata, "#DĀ").toSet())
        assertEquals(listOf("Dāvana"), availableMemoryTags("a", available, state.pageMetadata, "dāv"))
        assertTrue(availableMemoryTags("a", setOf("a", "b"), state.pageMetadata, "").isEmpty())
    }

    @Test fun cardCanOpenTagLinkAndMapToolsWithLargeText() {
        val page = tagged().pages.first()
        val selected = mutableListOf<MemoryPageTool>()
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    PersonalMemoryCard(MemoryPresentation.item(page, now = 10L), emptyList(),
                        simple = false, easy = true, onTag = {}, onReview = {}, onPageTool = { selected += it })
                }
            }
        }
        compose.onNodeWithText("Tags and links").performScrollTo().performClick()
        listOf("Edit tags", "Edit links", "Explore connections").forEach {
            compose.onNodeWithText(it).performScrollTo().performClick()
        }
        assertEquals(listOf(MemoryPageTool.TAG, MemoryPageTool.LINK, MemoryPageTool.MAP), selected)
    }

    @Test fun cloudDisclosureIsShownAndStaleReviewHidesTheFactAndDisablesConfirmation() {
        val page = tagged().pages.first()
        var current by mutableStateOf(true)
        val review = MemoryChatReview(page, add = true, cloud = true, familyRevision = 1L)
        compose.setContent {
            HostlessHaloTheme {
                MemoryChatReviewDialog(review, current, busy = false, onConfirm = {}, onDismiss = {})
            }
        }
        compose.onNodeWithText("cloud AI provider", substring = true).assertExists()
        compose.onNodeWithText("Add to chat context").assertIsEnabled()
        compose.runOnIdle { current = false }
        compose.onNodeWithText(page.content).assertDoesNotExist()
        compose.onNodeWithText("Add to chat context").assertIsNotEnabled()
    }

    @Test fun completingATagAndRemovingOneFilterPreservesTheOtherAtLargeText() {
        current = tagged().copy(group = MemoryGroup.FACTS, scope = MemoryScope.GLOBAL)
        show(2f)
        compose.onNodeWithText("#Dārzs").performScrollTo().performClick()
        assertEquals("#Dārzs", current.query)
        compose.onNodeWithText("Type · Facts").performScrollTo().performClick()
        assertEquals(MemoryGroup.ALL, current.group)
        assertEquals(MemoryScope.GLOBAL, current.scope)
        assertEquals("#Dārzs", current.query)
    }

    @Test fun sortAloneDoesNotTurnAnEmptyLibraryIntoASearchFailure() {
        current = MemoryHubState(loading = false, sort = MemorySort.USED)
        show()
        compose.onNodeWithText("No matching memories").assertDoesNotExist()
    }

    @Test fun simpleLayoutKeepsUnverifiedAndExpiredWarningsAndReviewAction() {
        val page = tagged().pages.first().copy(validUntil = 10L)
        var reviewed = false
        compose.setContent {
            HostlessHaloTheme(fontScale = 2f) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    PersonalMemoryCard(MemoryPresentation.item(page, now = 10L), emptyList(),
                        simple = true, easy = true, onTag = {}, onReview = { reviewed = true })
                }
            }
        }
        compose.onNodeWithText("Imported · not verified").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Needs review · This memory may be outdated.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Review or forget").performScrollTo().performClick()
        assertTrue(reviewed)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun filtersAreVisibleAndResetTogether() {
        show()
        compose.onNodeWithText("Filters").performClick()
        compose.onNodeWithText("People").performClick()
        compose.onNodeWithText("Workspace").performScrollTo().performClick()
        compose.onNodeWithText("Most used").performScrollTo().performClick()
        compose.saveToolPreview("memory")
        compose.onNodeWithText("Show results").performScrollTo().performClick()
        compose.onNodeWithText("Filters (3)").assertIsDisplayed()
        assertEquals(MemoryGroup.PEOPLE, current.group)
        assertEquals(MemoryScope.WORKSPACE_OBJECT, current.scope)
        assertEquals(MemorySort.USED, current.sort)
        compose.onNodeWithText("Clear search and filters").performClick()
        assertEquals(MemoryHubState(count = 5, loading = false), current)
    }

    @Test fun searchKeepsRetrievalOrderAndAllowsRecoveryAtLargeText() {
        show(2f)
        compose.onNode(hasSetTextAction()).performTextInput("missing")
        compose.onNodeWithText("Filters").performScrollTo().performClick()
        compose.onNodeWithText("Sort by").assertDoesNotExist()
        compose.onNodeWithText("No matching memories").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Clear search and filters").performScrollTo().performClick()
        assertEquals("", current.query)
        compose.onNodeWithText("No matching memories").assertDoesNotExist()
    }
}
