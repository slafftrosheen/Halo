package com.halo.app.ui.screens.home

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HaloTheme
import com.halo.cognition.language.HaloRequest
import com.halo.cognition.language.HaloToolLanguage
import com.halo.cognition.language.SavedSearchArea
import com.halo.cognition.language.sameTopicDraft
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w360dp-h800dp")
class HomeSavedSearchTest {
    @get:Rule val compose = createComposeRule()

    @Test fun everyScopeStaysReachableWithLargeTextAndTheChooserKeepsTheDraft() {
        val drafts = mutableListOf<String>()
        compose.setContent {
            HaloTheme {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                    Box(Modifier.size(280.dp, 420.dp)) {
                        SavedSearchForm(SavedSearchArea.NOTES) { drafts += it }
                    }
                }
            }
        }
        compose.onNode(hasSetTextAction()).performScrollTo().performTextInput("Skylark")
        compose.onNodeWithText("Notes").performScrollTo().performClick()
        compose.onNodeWithText("Notes").assertIsSelected()
        for (area in SavedSearchArea.entries) {
            compose.onNodeWithText(area.label("en")).performScrollTo()
                .assertIsDisplayed().assertHasClickAction().assertHeightIsAtLeast(48.dp)
        }
        compose.onNodeWithText("Studio").performClick()
        val expected = requireNotNull(SavedSearchArea.STUDIO.draft("Skylark", "en"))
        compose.onNodeWithText(expected).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertTrue(drafts.isEmpty()) }
        compose.onNodeWithText("Add to draft").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(expected), drafts) }
    }

    @Test fun switchingToPlacesRechecksTheNameAndDoneDoesNotSubmit() {
        var draft: String? = null
        compose.setContent { HaloTheme { SavedSearchForm(SavedSearchArea.MAPS) { draft = it } } }
        val field = compose.onNode(hasSetTextAction())
        val action = compose.onNodeWithText("Add to draft")
        field.performTextInput("Near me")
        action.assertIsEnabled()
        compose.onNodeWithText("Map notes").performClick()
        compose.onNodeWithText("Saved places").performScrollTo().performClick()
        field.assertTextContains("Near me")
        action.assertIsNotEnabled()
        field.performClick().performTextReplacement("Rīga")
        field.performImeAction()
        compose.onNodeWithText("Find “Rīga” in Saved places").assertIsDisplayed()
        compose.runOnIdle { assertNull(draft) }
        action.assertIsEnabled().performClick()
        compose.runOnIdle {
            val read = requireNotNull(HaloToolLanguage.localRead(requireNotNull(draft)))
            assertEquals(HaloRequest.MAPS, read.kind)
            assertNull(read.origin)
            assertEquals("rīga", read.topic)
        }
    }

    @Test fun clearingAFilterLetsYouBrowseTheChosenToolWithoutSubmitting() {
        var draft: String? = null
        compose.setContent { HaloTheme { SavedSearchForm(SavedSearchArea.SCANS) { draft = it } } }
        compose.onNode(hasSetTextAction()).performTextInput("ferries")
        compose.onNodeWithContentDescription("Clear topic").performClick()
        compose.onNodeWithText("Show entries in Scans").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertNull(draft) }
        compose.onNodeWithText("Add to draft").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("Show entries in Scans", draft) }
    }

    @Test fun reusingSearchTermsShowsOnlyTheNewDestinationAndRequiresAnExplicitTap() {
        var draft: String? = null
        compose.setContent {
            HaloTheme { SavedSearchForm(SavedSearchArea.STUDY, sameTopic = true) { draft = it } }
        }
        compose.onNodeWithText("Study goals").assertIsSelected()
        compose.onNodeWithText("Today pages").performScrollTo().performClick()
        compose.onNode(hasSetTextAction()).assertDoesNotExist()
        val expected = SavedSearchArea.PAGES.sameTopicDraft("en")
        compose.onNodeWithText(expected).assertIsDisplayed()
        compose.runOnIdle { assertNull(draft) }
        compose.onNodeWithText("Add to draft").assertIsEnabled().performClick()
        compose.runOnIdle { assertEquals(expected, draft) }
    }
}
