package com.halo.app.ui.screens.settings

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.halo.app.ai.*
import com.halo.app.ui.theme.HostlessHaloTheme
import com.halo.sdk.provider.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class, qualifiers = "w360dp-h800dp")
class VoiceProviderControlsTest {
    @get:Rule val compose = createComposeRule()

    private val ready = VoiceSettingsUiState(isInstalled = true, recognitionPhase = "Ready", effectiveModelId = "whisper")
    private val saved = ProviderControlRow(
        ProviderConfigurationDescriptor("openrouter", "OpenRouter", AiExecutionLocation.REMOTE,
            listOf(ProviderConfigurationField("key", "API key", ProviderFieldKind.SECRET)), "CHAT", "CLOUD"),
        true, true, false, ProviderConnectionState.READY, ProviderCatalogueState.LIVE, 1,
        generation = GenerationProof.PROVEN, lastSelectedModelId = "fixture"
    )

    @Test fun noProbeOnEntryAndMissingEngineLeadsToSetup() {
        val state = mutableStateOf(VoiceSettingsUiState(recognitionPhase = "Missing"))
        val calls = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                VoiceCheckContent(state.value, false, { calls += "start" }, { calls += "finish" },
                    { calls += "cancel" }, { calls += "clear" }, { calls += "setup" }, { calls += "settings" })
            }
        }
        compose.onNodeWithText("Start mic test").assertDoesNotExist()
        compose.onNodeWithText("Listening").performClick()
        compose.runOnIdle { assertEquals(listOf("setup"), calls); state.value = ready }
        compose.onNodeWithText("Start mic test").performClick()
        compose.runOnIdle { state.value = ready.copy(isTesting = true, testRecording = true) }
        compose.onNodeWithText("Finish recording").performClick()
        compose.runOnIdle { state.value = ready.copy(isTesting = true) }
        compose.onNodeWithText("Start mic test").assertDoesNotExist()
        compose.onNodeWithText("Cancel test").performClick()
        compose.runOnIdle { state.value = ready.copy(testResult = MicCheckResult.Heard("Sample phrase")) }
        compose.onNodeWithText("Sample phrase").assertIsDisplayed()
        compose.onNodeWithText("Clear result").performClick()
        compose.runOnIdle { assertEquals(listOf("setup", "start", "finish", "cancel", "clear"), calls) }
    }

    @Test fun recognizerAndLocaleChangesInvalidateAnOutstandingPermissionRequest() {
        assertNotNull(ready.testTarget())
        assertNull(ready.copy(isInstalled = false).testTarget())
        assertNull(ready.copy(recognitionPhase = "Loading").testTarget())
        assertNull(ready.copy(isDownloading = true).testTarget())
        assertNull(ready.copy(isTesting = true).testTarget())
        assertNotEquals(ready.testTarget(), ready.copy(selectedLocale = "lv").testTarget())
        assertNotEquals(ready.testTarget(), ready.copy(effectiveModelId = "provider.openrouter.stt").testTarget())
    }

    @Test fun explicitCloudNoticeAndPermissionRecoveryBeforeCapture() {
        var settings = false
        compose.setContent {
            HostlessHaloTheme {
                VoiceCheckContent(ready.copy(effectiveModelId = "provider.openrouter.stt"), true,
                    { fail("Unexpected recording") }, {}, {}, {}, {}, { settings = true })
            }
        }
        compose.onNodeWithText("sends audio", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Open Android app settings").performClick()
        compose.runOnIdle { assertTrue(settings) }
    }

    @Test fun disabledAudioSharingExplainsRecoveryWithoutStartingCapture() {
        compose.setContent {
            HostlessHaloTheme {
                VoiceCheckContent(ready.copy(effectiveModelId = "provider.openrouter.stt"), false,
                    { fail("Unexpected recording") }, {}, {}, {}, {}, {}, sharingDisabled = true)
            }
        }
        compose.onNodeWithText("Cloud transcription needs audio sharing", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Start mic test").assertDoesNotExist()
    }

    @Test fun rejectedTranscriptionPointsToKeySettingsAndDoesNotDisplayRemoteDetail() {
        var setup = false
        compose.setContent {
            HostlessHaloTheme {
                VoiceCheckContent(ready.copy(effectiveModelId = "provider.openrouter.stt",
                    testResult = MicCheckResult.ServiceError(SpeechErrorCode.AUTHENTICATION_FAILED)),
                    false, {}, {}, {}, {}, { setup = true }, {})
            }
        }
        compose.onNodeWithText("Check your OpenRouter key", substring = true).assertIsDisplayed()
        compose.onNodeWithText("OpenRouter transcription").performClick()
        compose.runOnIdle { assertTrue(setup) }
    }

    @Test fun preserveCredentialsAndProofOnEmptyOrMalformedSaves() {
        assertFalse(saved.canSave(emptyMap(), "   "))
        assertFalse(saved.copy(credentialConfigured = false).canSave(emptyMap(), ""))
        assertFalse(saved.canSave(emptyMap(), "Authorization: Bearer placeholder"))
        assertTrue(saved.canSave(emptyMap(), "example-token"))
        val endpoint = "custom_openai_compatible_endpoint"
        val mode = "custom_openai_compatible_auth_mode"
        val local = saved.copy(credentialConfigured = false, descriptor = saved.descriptor.copy(
            providerId = "custom", fields = saved.descriptor.fields + ProviderConfigurationField(
                endpoint, "Endpoint", ProviderFieldKind.ENDPOINT)))
        assertFalse(local.canSave(mapOf(mode to "NONE"), ""))
        val fields = mapOf(mode to "NONE", endpoint to "http://localhost:9000")
        assertTrue(local.canSave(fields, ""))
        assertFalse(local.canSave(fields + (mode to "API_KEY"), ""))
        assertTrue(local.copy(credentialConfigured = true).canSave(fields + (mode to "API_KEY"), ""))
        assertFalse(saved.canSave(mapOf("gemini_auth_mode" to "OAUTH"), ""))
    }

    @Test fun successfulSetupAllowsManualRecheckButNeverRunsARequestOnEntryOrCooldown() {
        val delay = mutableStateOf(0L)
        val refreshing = mutableStateOf(false)
        val calls = mutableListOf<String>()
        compose.setContent {
            HostlessHaloTheme {
                ProviderCheckActions(saved, refreshing.value, delay.value, { calls += "browse" },
                    { calls += "connect" }, { calls += "request consent" }, { calls += "fetch" }, { calls += "default" })
            }
        }
        compose.runOnIdle { assertTrue(calls.isEmpty()) }
        compose.onNodeWithText("Check connection").performClick()
        compose.onNodeWithText("Check answers").performClick()
        compose.onNodeWithText("Fetch my models").performClick()
        compose.runOnIdle { delay.value = 10L }
        compose.onNodeWithText("Check connection").assertDoesNotExist()
        compose.onNodeWithText("Check answers").assertDoesNotExist()
        compose.onNodeWithText("Fetch my models").assertDoesNotExist()
        compose.runOnIdle { delay.value = 0L; refreshing.value = true }
        compose.onNodeWithText("Check answers").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("connect", "request consent", "fetch"), calls) }
    }
}
