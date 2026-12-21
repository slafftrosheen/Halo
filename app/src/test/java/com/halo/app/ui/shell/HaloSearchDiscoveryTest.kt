package com.halo.app.ui.shell

import android.app.Application
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.di.initializeUnitTestWorkManager
import com.halo.app.ui.theme.HostlessHaloTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w360dp-h800dp")
class HaloSearchDiscoveryTest {
    @get:Rule val compose = createComposeRule()
    private val destinations = mutableListOf<String>()

    private fun showSearch(
        fontScale: Float = 1f,
        search: suspend (String) -> List<LibrarySearchRow> = { throw AssertionError("Browsing must not query the library") },
    ) {
        compose.setContent {
            HostlessHaloTheme(fontScale = fontScale) {
                Surface {
                    HaloLibrarySearch("", search = search,
                        onOpenHit = { error("Unexpected library hit") }, onOpenRoute = { destinations += it })
                }
            }
        }
    }

    @Test fun noLibraryMatchCanExpandToAllAreasWithoutLosingTheQuery() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        initializeUnitTestWorkManager(context)
        ManualDependencyGraph.init(context)
        val queries = mutableListOf<String>()
        showSearch { queries += it; emptyList() }
        compose.onNodeWithText("Library").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Whisper")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Search all areas").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("No saved items match your search.").assertIsDisplayed()
        compose.onNodeWithText("Search all areas").performClick()
        compose.onNodeWithText("Speech input").performClick()
        assertEquals(listOf("Whisper"), queries)
        assertEquals(listOf("settings/voice/input"), destinations)
    }

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "pl-w360dp-h800dp")
    fun polishSettingsCanBeFoundWithoutTypingAccents() {
        showSearch()
        compose.onNodeWithText("Ustawienia").performClick()
        compose.onNodeWithText("Modele na urządzeniu").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        val bitmap = compose.onRoot().captureToImage().asAndroidBitmap()
        val target = java.io.File("build/reports/search-settings.png")
        target.parentFile?.mkdirs()
        target.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        compose.onNode(hasSetTextAction()).performTextInput("polaczenia")
        compose.onNodeWithText("Połączenia i klucze AI").assertIsDisplayed().performClick()
        assertEquals(listOf("settings/intelligence/providers"), destinations)
    }

    @Test fun browseSettingsAtLargeTextOpensLocalModelsOnlyOnTap() {
        showSearch(fontScale = 2f)
        compose.onNodeWithText("Settings").performClick()
        val local = hasText("On-device models")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(local)
        compose.onNode(local).assertIsDisplayed().assertHasClickAction()
        assertEquals(emptyList<String>(), destinations)
        compose.onNode(local).performClick()
        assertEquals(listOf("settings/intelligence/on-device"), destinations)
    }

    @Test fun settingsSearchFindsProviderAfterClearingAnUnsuccessfulSearch() {
        showSearch()
        compose.onNodeWithText("Settings").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("zzzzzz")
        compose.onNodeWithText("No matching settings").assertIsDisplayed()
        compose.onNodeWithText("Search all areas").assertHasClickAction()
        compose.onNodeWithText("Browse all settings").performClick()
        compose.onNodeWithText("On-device models").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("OpenRouter")
        compose.onNodeWithText("On-device models").assertDoesNotExist()
        compose.onNodeWithText("Connections and AI keys").performClick()
        assertEquals(listOf("settings/intelligence/providers"), destinations)
    }

    @Test fun sleepTimerSearchFindsWindDownAndWaitsForAnExplicitTap() {
        showSearch()
        compose.onNodeWithText("Tools").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("sleep timer")
        val result = compose.onNodeWithText("Wind down")
        result.assertIsDisplayed()
        assertEquals(emptyList<String>(), destinations)
        result.performClick()
        assertEquals(listOf("winddown"), destinations)
    }

    @Test fun blankLibraryOffersDirectAccessToSavedItems() {
        showSearch()
        compose.onNodeWithText("Library").performClick()
        compose.onNodeWithText("Open Library").assertIsDisplayed().performClick()
        assertEquals(listOf("notebook"), destinations)
    }

    @Test @Config(qualifiers = "en-w840dp-h480dp-land")
    fun aQueryCanMoveBetweenAreasWithoutRetyping() {
        showSearch()
        compose.onNodeWithText("Tools").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("download Gemma 4")
        compose.onNodeWithText("No matching tools").assertIsDisplayed()
        compose.onNodeWithText("Settings").performClick()
        compose.onNodeWithText("On-device models").performClick()
        assertEquals(listOf("settings/intelligence/on-device"), destinations)
    }

    @Test fun blankSearchOffersTaskShortcutsThatOpenOnlyOnTap() {
        showSearch(fontScale = 2f)
        val scan = hasText("Copy text from a photo")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(scan)
        compose.onNode(scan).assertHasClickAction().assertIsDisplayed()
        assertEquals(emptyList<String>(), destinations)
        compose.onNode(scan).performClick()
        assertEquals(listOf("scan"), destinations)
    }

    @Test fun noMatchCanReturnToTheFullToolListWithoutEnteringAnotherQuery() {
        showSearch()
        compose.onNodeWithText("Tools").performClick()
        compose.onNodeWithText("Draw or edit an image").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextInput("zzzzzz")
        compose.onNodeWithText("No matching tools").assertIsDisplayed()
        compose.onNodeWithText("Browse all tools").performClick()
        val checkout = hasText("Review a checkout request")
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(checkout)
        compose.onNode(checkout).assertIsDisplayed()
        assertEquals(emptyList<String>(), destinations)
    }
}
