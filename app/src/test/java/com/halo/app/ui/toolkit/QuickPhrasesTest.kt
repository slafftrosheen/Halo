package com.halo.app.ui.toolkit

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.app.di.tools.host.HaloScanTranslationTools
import com.halo.runtime.cognition.agent.AgentRunId
import com.halo.runtime.cognition.tools.*
import com.halo.sdk.provider.ToolCall
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h720dp")
class QuickPhrasesTest {
    @get:Rule val compose = createComposeRule()

    private fun phrases(from: String, to: String) =
        quickPhrasePairs(RuntimeEnvironment.getApplication().resources, from, to)

    @Test fun onlyWholePhrasesAreTranslatedAndTheLocalAssistantRespectsAccess() = runBlocking {
        val pairs = phrases("en", "lv")
        assertNull(pairs.phraseTranslation("thank"))
        assertNull(pairs.phraseTranslation("thank you for the book"))
        assertEquals("Paldies!", pairs.phraseTranslation("  THANK YOU  "))
        var allowed = true
        val tool = HaloScanTranslationTools(RuntimeEnvironment.getApplication().resources) { allowed }
        val call = ToolCall("phrase", HaloScanTranslationTools.TEXT,
            mapOf("from" to "en", "to" to "lv", "text" to "Thank you"))
        val descriptors = tool.definitions().map { requireNotNull(HaloScanTranslationTools.descriptor(it)) }
        assertTrue(ToolRegistry(listOf(tool), descriptors).operabilityReport(
            listOf(ToolFeatureOperability("quick-translation", setOf(HaloScanTranslationTools.TEXT)))).isEmpty())
        withContext(RunToolScope(AgentRunId("remote"), targetIsLocal = false)) {
            assertTrue(tool.execute(call) is ToolExecutionResult.Rejected)
        }
        withContext(RunToolScope(AgentRunId("local"))) {
            val result = tool.execute(call) as ToolExecutionResult.Success
            assertEquals("Paldies!", JSONObject(result.output).getString("text"))
            allowed = false
            assertTrue(tool.execute(call) is ToolExecutionResult.Rejected)
        }
    }

    @Test fun allSupportedPairsHaveTwelveUniquePhrasesThatReverseExactly() {
        for (from in scanLanguages) for (to in scanLanguages) {
            if (from == to) continue
            val pairs = phrases(from.code, to.code)
            assertEquals(12, pairs.size)
            assertEquals(12, pairs.map { it.original }.distinct().size)
            assertTrue(pairs.all { it.original.isNotBlank() && it.language == to.code })
            assertEquals(pairs.map { it.translated to it.original },
                phrases(to.code, from.code).map { it.original to it.translated })
        }
    }

    @Test fun searchAcceptsEitherLanguageAndPlainKeyboards() {
        val pairs = phrases("pl", "lv")
        assertEquals("Paldies!", pairs.matchingPhrases("  DZIEKUJE ").single().translated)
        assertEquals("Proszę mówić wolniej.", pairs.matchingPhrases("lenak").single().original)
        assertEquals("Vai varu maksāt ar karti?", pairs.matchingPhrases("zaplacic").single().translated)
        assertEquals("Paldies!", pairs.matchingPhrases("paldies dziekuje").single().translated)
        assertTrue(pairs.matchingPhrases("paldies missing").isEmpty())
        assertTrue(pairs.matchingPhrases("missing").isEmpty())
        assertEquals(pairs, pairs.matchingPhrases("  "))
    }

    @Test fun originalOrTranslationCanBeMatchedWithPunctuationAndCyrillic() {
        val pairs = phrases("en", "ru")
        assertEquals("Я не понимаю.", pairs.matchingPhrases("DON'T").single().translated)
        assertEquals("Thank you!", pairs.matchingPhrases("спасиб").single().original)
    }

    @Test fun expandedCardAtLargeTypeHasIndependentEditReadAndKeepTargets() {
        val phrase = phrases("en", "lv").first()
        var edit = 0
        var read = 0
        var keep = 0
        var toggles = 0
        compose.setContent {
            HostlessHaloTheme(fontScale = 1.5f) {
                Column(Modifier.width(232.dp)) {
                    QuickPhraseCard(phrase, expanded = true, busy = false, saved = false, saveFailed = false,
                        onToggle = { toggles++ }, onRead = { read++ }, onKeep = { keep++ }, onEdit = { edit++ })
                }
            }
        }
        compose.onNodeWithText("Edit phrase").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Read aloud").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Keep phrase").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(1, edit)
        assertEquals(1, read)
        assertEquals(1, keep)
        assertEquals(0, toggles)
    }
}
