package com.halo.app.ui.screens.home

import android.app.Application
import android.content.res.Configuration
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.halo.app.R
import com.halo.app.ui.theme.HaloTheme
import com.halo.cognition.language.HaloToolLanguage
import com.halo.cognition.language.SavedReadNavigation
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w360dp-h800dp")
class HomeFeedFollowingTest {
    @get:Rule val compose = createComposeRule()
    @Test fun verifiedResultActionsDraftOnlyFixedPrompts() {
        val drafts = mutableListOf<String>()
        compose.setContent {
            HaloTheme {
                Column(Modifier.width(296.dp)) {
                    HomeReadActions(HomeReadChoices(keepResult = true)) { drafts += it }
                }
            }
        }
        compose.onNodeWithText("Remember").performClick()
        compose.onNodeWithText("Save note").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Remember this result", "Save this result to Notebook"), drafts)
            assertTrue(drafts.all { homeRequestKind(it) == HomeRequestKind.LOCAL_ACTION })
        }
    }

    @Test fun roomUnitChipsPrepareSpecificLocalRequests() {
        val drafts = mutableListOf<String>()
        compose.setContent {
            HaloTheme {
                Column(Modifier.width(296.dp)) {
                    HomeReadActions(HomeReadChoices(keepResult = true, roomUnits = true)) { drafts += it }
                }
            }
        }
        compose.onNodeWithText("Area in ft²").performClick()
        compose.onNodeWithText("Perimeter in ft").performClick()
        compose.runOnIdle {
            assertEquals(listOf("Convert the area to square feet", "Convert the perimeter to feet"), drafts)
            assertTrue(drafts.all { homeRequestKind(it) == HomeRequestKind.LOCAL_ACTION })
        }
    }

    @Test fun savedSearchNeedsOneTopicAndOnlyPreparesAnEditableDraft() {
        var draft: String? = null
        compose.setContent {
            HaloTheme { SavedSearchForm(com.halo.cognition.language.SavedSearchArea.ALL) { draft = it } }
        }
        val action = compose.onNodeWithText("Add to draft")
        val field = compose.onNode(hasSetTextAction())
        action.assertIsNotEnabled()
        field.performTextInput("Skylark and delete")
        action.assertIsNotEnabled()
        field.performTextReplacement("Skylark")
        action.assertIsEnabled()
        compose.runOnIdle { assertNull(draft) }
        action.performClick()
        compose.runOnIdle { assertEquals("Find “Skylark” in Saved work", draft) }
    }

    private lateinit var scroll: ScrollState
    private lateinit var following: MutableState<Boolean>
    private var rows by mutableIntStateOf(12)
    private var recoveryRequest by mutableStateOf<String?>(null)
    private var retries = 0
    private var conversation by mutableStateOf("chat")

    @Test fun longAnswersOpenAtTheirBeginningAndDoNotResetWhileReading() {
        val anchor = HomeReplyAnchor()
        compose.setContent {
            scroll = rememberScrollState()
            following = rememberHomeFeedFollowing(scroll, conversation, anchor = anchor)
            HomeTranscriptFeed(Modifier.width(320.dp).height(160.dp).testTag("feed"), scroll) {
                Spacer(Modifier.height(500.dp))
                Column(anchor.measure()) {
                    Text("Beginning", Modifier.height(48.dp))
                    repeat(rows) { Text("Part $it", Modifier.height(60.dp)) }
                    Text("End")
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Beginning").assertIsDisplayed()
        compose.onNodeWithText("End").assertIsNotDisplayed()
        compose.runOnIdle { rows++ }
        compose.waitForIdle()
        compose.onNodeWithText("Beginning").assertIsDisplayed()
        val beginning = scroll.value
        compose.onNodeWithTag("feed").performTouchInput { swipeUp(durationMillis = 600) }
        compose.waitForIdle()
        val position = scroll.value
        compose.runOnIdle {
            assertTrue(position > beginning)
            assertFalse(following.value)
            rows++
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(position, scroll.value) }
    }

    @Test fun shortReplyAndExplicitEndRequestReachBottom() {
        val anchor = HomeReplyAnchor()
        compose.setContent {
            scroll = rememberScrollState()
            following = rememberHomeFeedFollowing(scroll, conversation, anchor = anchor)
            HomeTranscriptFeed(Modifier.width(320.dp).height(160.dp), scroll) {
                Spacer(Modifier.height(480.dp))
                Column(anchor.measure()) {
                    Text("Short answer", Modifier.height(48.dp))
                }
                if (rows > 12) Spacer(Modifier.height(500.dp))
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(scroll.maxValue, scroll.value); rows++ }
        compose.waitForIdle()
        compose.onNodeWithText("Short answer").assertIsDisplayed()
        compose.runOnIdle { anchor.preferEnd = true }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(scroll.maxValue, scroll.value) }
    }

    @Test fun resultButtonsDraftOnlyTheChosenCommand() {
        val drafts = mutableListOf<String>()
        compose.setContent {
            Column(Modifier.width(260.dp)) {
                HomeReadActions(HomeReadChoices(listOf(1, 3, 5))) { drafts += it }
                HomeReadActions(HomeReadChoices(more = true)) { drafts += it }
            }
        }
        compose.onNodeWithContentDescription("Read item 2").assertDoesNotExist()
        compose.onNodeWithContentDescription("Read item 3").assertIsDisplayed().performClick()
        compose.onNodeWithText("Keep reading").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("Read item 3", "Keep reading"), drafts) }
    }

    @Test fun fiveReadingTargetsFitOneRegularPhoneRow() {
        compose.setContent {
            HaloTheme {
                Column(Modifier.width(296.dp)) { HomeReadActions(HomeReadChoices((1..5).toList())) {} }
            }
        }
        val targets = (1..5).map { index ->
            compose.onNodeWithContentDescription("Read item $index").assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp).fetchSemanticsNode().boundsInRoot
        }
        assertEquals(1, targets.map { it.top }.distinct().size)
        assertTrue(targets.zipWithNext().all { (left, right) -> left.right < right.left })
    }

    @Test fun narrowLargeTextResultsWrapWithoutOverlappingAndDraftOnlyOnTap() {
        val drafts = mutableListOf<String>()
        val choices = HomeReadChoices((1..5).toList(), previous = true, moreResults = true)
        compose.setContent {
            HaloTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.8f)) {
                    Column(Modifier.width(232.dp).testTag("results")) {
                        HomeReadActions(choices) { drafts += it }
                    }
                }
            }
        }
        val container = compose.onNodeWithTag("results").fetchSemanticsNode().boundsInRoot
        val numbers = (1..5).map { "Read item $it" }
        val pages = listOf("Read the previous page", "Show more results")
        val buttons = numbers.map { compose.onNodeWithContentDescription(it) } + pages.map { compose.onNodeWithText(it) }
        compose.runOnIdle { assertTrue(drafts.isEmpty()) }
        val bounds = buttons.map { button ->
            val node = button.assertIsDisplayed().assertHasClickAction().assertWidthIsAtLeast(48.dp)
                .assertHeightIsAtLeast(48.dp).fetchSemanticsNode()
            assertEquals("Add to draft", node.config[SemanticsActions.OnClick].label)
            assertTrue(node.boundsInRoot.left >= container.left && node.boundsInRoot.right <= container.right)
            node.boundsInRoot
        }
        assertTrue(bounds[4].top > bounds[0].top)
        bounds.forEachIndexed { index, rect ->
            assertTrue(bounds.take(index).none { it.overlaps(rect) })
        }
        buttons.forEach { it.performClick() }
        compose.runOnIdle { assertEquals(numbers + pages, drafts) }
    }

    @Test fun detailChipsDraftNavigationAndRemoveUnavailableActionsAtTheEnd() {
        val drafts = mutableListOf<String>()
        var choices by mutableStateOf(HomeReadChoices(more = true, previous = true, backToResults = true))
        compose.setContent {
            Column(Modifier.width(240.dp)) {
                HomeReadActions(choices) { drafts += it }
            }
        }
        compose.onNodeWithText("Show more results").assertDoesNotExist()
        compose.onNodeWithText("Keep reading").assertIsDisplayed().performClick()
        compose.runOnIdle { choices = choices.copy(more = false) }
        compose.onNodeWithText("Keep reading").assertDoesNotExist()
        compose.onNodeWithText("Read the previous page").assertIsDisplayed().performClick()
        compose.onNodeWithText("Back to results").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(listOf("Keep reading", "Read the previous page", "Back to results"), drafts) }
    }

    @Test fun localizedReaderDraftsMatchTheCommandParserInAllFourLanguages() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prompts = mapOf(
            R.string.home_read_previous_part to SavedReadNavigation.PREVIOUS,
            R.string.home_read_next_part to SavedReadNavigation.NEXT,
            R.string.home_read_back_to_results to SavedReadNavigation.LIST,
            R.string.home_read_more_results to SavedReadNavigation.MORE_RESULTS,
        )
        for (tag in listOf("en", "lv", "ru", "pl")) {
            val resources = app.createConfigurationContext(Configuration(app.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(tag))
            }).resources
            for ((id, action) in prompts) {
                val draft = resources.getString(id)
                assertEquals("$tag $draft", action, HaloToolLanguage.navigation(draft))
            }
            for (position in 1..5) {
                val draft = resources.getString(R.string.home_read_item, position)
                assertEquals("$tag $draft", (position - 1) to "item", HaloToolLanguage.reference(draft))
            }
        }
    }

    private fun show() {
        compose.setContent {
            scroll = rememberScrollState()
            following = rememberHomeFeedFollowing(scroll, conversation, recoveryRequest)
            Column(Modifier.width(320.dp).height(120.dp).testTag("feed").verticalScroll(scroll)) {
                Column(Modifier.height(60.dp)) {
                    Text("Orb header")
                    if (recoveryRequest != null) Text("Retry", Modifier.clickable { retries++ })
                }
                repeat(rows) { Text("Turn $it", Modifier.height(60.dp)) }
            }
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(scroll.maxValue, scroll.value) }
    }

    @Test fun failureNeverSeizesManualHistoryAndExplicitReturnFollowsAgain() {
        show()
        compose.onNodeWithTag("feed").performTouchInput { swipeDown(durationMillis = 600) }
        compose.waitForIdle()
        val readingPosition = scroll.value
        compose.runOnIdle { recoveryRequest = "failed-request"; rows += 2 }
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse(following.value)
            assertEquals(readingPosition, scroll.value)
            following.value = true
        }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(scroll.maxValue, scroll.value) }
    }

    @Test fun successiveSmallGesturesKeepTheirProgressTowardTheOrb() {
        show()
        var previous = scroll.value
        repeat(3) {
            compose.onNodeWithTag("feed").performTouchInput { swipeDown(durationMillis = 600) }
            compose.waitForIdle()
            compose.runOnIdle {
                assertFalse(following.value)
                assertTrue("Upward progress must survive gesture completion", scroll.value < previous)
                previous = scroll.value
            }
        }
        repeat(12) { compose.onNodeWithTag("feed").performTouchInput { swipeDown(durationMillis = 600) } }
        compose.onNodeWithText("Orb header").assertIsDisplayed()
    }

    @Test fun replyGrowthFollowsUntilAnUpwardGestureReleasesIt() {
        show()
        compose.runOnIdle { rows += 2 }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(scroll.maxValue, scroll.value) }
        compose.onNodeWithTag("feed").performTouchInput { swipeDown(durationMillis = 600) }
        compose.waitForIdle()
        val releasedPosition = scroll.value
        compose.runOnIdle { rows += 2 }
        compose.waitForIdle()
        compose.runOnIdle {
            assertFalse(following.value)
            assertEquals(releasedPosition, scroll.value)
        }
    }

    @Test fun returningToTheBottomRearmsFollowingForTheNextReply() {
        show()
        compose.onNodeWithTag("feed").performTouchInput { swipeDown(durationMillis = 600) }
        compose.runOnIdle { assertFalse(following.value) }
        compose.runOnIdle { following.value = true }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(following.value); rows += 2 }
        compose.waitForIdle()
        compose.runOnIdle { assertEquals(scroll.maxValue, scroll.value) }
    }
    @Test fun switchingConversationsRestoresManualReadingPosition() {
        show()
        compose.onNodeWithTag("feed").performTouchInput { swipeDown(durationMillis = 600) }
        compose.waitForIdle()
        val readingPosition = scroll.value
        compose.runOnIdle { conversation = "other" }
        compose.waitForIdle()
        compose.runOnIdle { assertTrue(following.value); assertEquals(scroll.maxValue, scroll.value) }
        compose.runOnIdle { conversation = "chat" }
        compose.waitForIdle()
        compose.runOnIdle { assertFalse(following.value); assertEquals(readingPosition, scroll.value) }
    }

}
