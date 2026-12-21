package com.halo.app.ui.screens.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.providers.openrouter.OpenRouterRecognitionProvider
import com.halo.providers.sherpa.stt.SherpaSpeechModelCatalog
import java.util.Locale
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "en-w320dp-h640dp")
class ListeningLibraryTest {
    @get:Rule val compose = createComposeRule()
    private val tiny = SherpaSpeechModelCatalog.whisperTiny
    private val base = SherpaSpeechModelCatalog.whisperBase

    @Test fun pickerFindsPolishUsingNativeNameEnglishNameAndLanguageCode() {
        val options = VoiceSettingsUiState().availableLocales
        assertEquals(options.size, options.distinctBy { it.tag }.size)
        assertTrue(options.size <= 32)
        assertTrue(options.all { tiny.supportsLanguage(it.tag) && base.supportsLanguage(it.tag) })
        listOf(" POLSKI ", "Polish", "pl").forEach { query ->
            assertTrue(matchingSpeechLanguages(options, query, Locale.US).any { it.tag == "pl" })
        }
        assertEquals(listOf("pl"), matchingSpeechLanguages(options, "Polnisch", Locale.GERMAN).map { it.tag })
    }

    @Test fun sortPutsCurrentTransferAheadOfSelectedAndSavedModels() {
        val small = SherpaSpeechModelCatalog.whisperSmall
        val state = VoiceSettingsUiState(downloadingModelId = small.id, effectiveModelId = base.id,
            models = mapOf(base.id to true), savedDownloadBytes = mapOf(tiny.id to 1024L))
        assertEquals(listOf(small, base, tiny), state.listeningOrder().take(3))
        assertEquals(SherpaSpeechModelCatalog.recognitionModels.toSet(), state.listeningOrder().toSet())
    }

    @Test fun testNoticeReflectsTheEffectiveRecognizerDuringLocalFallback() {
        val cloud = VoiceSettingsUiState(selectedProviderId = OpenRouterRecognitionProvider.ID)
        assertTrue(cloud.cloudListening())
        assertFalse(cloud.copy(effectiveModelId = tiny.id).cloudListening())
        assertTrue(VoiceSettingsUiState(effectiveModelId = OpenRouterRecognitionProvider.ID).cloudListening())
    }

    @Test fun inspectingAResumableModelRequiresExplicitDownloadAction() {
        val actions = mutableListOf<String>()
        val state = VoiceSettingsUiState(savedDownloadBytes = mapOf(base.id to 1_000_000L))
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    ListeningModels(state, true, { actions += it }, { actions += "select" },
                        { actions += "remove" }, { actions += "pause" })
                }
            }
        }
        compose.onNodeWithText(base.displayName).performClick()
        compose.runOnIdle { assertTrue(actions.isEmpty()) }
        compose.onNodeWithText("Resume download").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(base.id), actions) }
    }

    @Test fun activeModelHasNoRemovalActionAndOfflineSwitchNeverStartsDownload() {
        val actions = mutableListOf<String>()
        val state = VoiceSettingsUiState(models = mapOf(tiny.id to true, base.id to true), effectiveModelId = base.id,
            selectedProviderId = base.providerId)
        compose.setContent {
            HostlessHaloTheme {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    ListeningModels(state, false, { actions += "download" }, { actions += it },
                        { actions += "remove" }, { actions += "pause" })
                }
            }
        }
        compose.onNodeWithText(base.displayName).performClick()
        compose.onNodeWithText("Remove download").assertDoesNotExist()
        compose.onNodeWithText(tiny.displayName).performScrollTo().performClick()
        compose.onNodeWithText("Select").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(tiny.providerId), actions) }
    }
}
