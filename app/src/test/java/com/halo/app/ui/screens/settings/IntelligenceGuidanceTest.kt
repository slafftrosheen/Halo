package com.halo.app.ui.screens.settings

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import com.halo.app.ai.GenerationProof
import com.halo.app.ai.ProviderConnectionState
import com.halo.app.ai.ProviderTestOutcome
import com.halo.app.ui.theme.HostlessHaloTheme as HaloTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class IntelligenceGuidanceTest {
    @Test fun retryDelayFollowsCheckTimeAndRoundsUp() {
        val diagnostic = com.halo.app.ai.ProviderTestDiagnostic(
            com.halo.app.ai.ProviderTestStage.TEST_GENERATION, ProviderTestOutcome.RATE_LIMITED,
            retryAfterMs = 1500L, checkedAtMs = 10_000L)
        assertEquals(2L, diagnostic.retrySeconds(10_000L))
        assertEquals(1L, diagnostic.retrySeconds(11_499L))
        assertEquals(0L, diagnostic.retrySeconds(11_500L))
        assertEquals(0L, diagnostic.copy(retryAfterMs = null).retrySeconds(10_000L))
        assertEquals(0L, diagnostic.copy(outcome = ProviderTestOutcome.AUTH_FAILED).retrySeconds(10_000L))
    }
    @get:Rule val compose = createComposeRule()

    @Test fun speechListsFindLongTailByNameOrIdWithoutPickingAReplacement() {
        val entries = List(502) { SpeechChoice("vendor/model-$it", "Rīga Voice $it") }
        assertEquals("vendor/model-501", speechChoices(entries, "riga 501", null).single().id)
        assertEquals("vendor/model-499", speechChoices(entries, "vendor 499", "vendor/model-100").single().id)
        assertEquals("vendor/model-500", speechChoices(entries, "", "vendor/model-500").first().id)
        assertTrue(speechChoices(entries, "no match", null).isEmpty())
    }

    @Test fun cloudVoiceRequiresModeCredentialModelAndVoice() {
        val power = com.halo.app.ai.PrivacyMode.CLOUD
        assertFalse(cloudVoiceReady(com.halo.app.ai.PrivacyMode.PRIVATE, true, "model", "voice"))
        assertFalse(cloudVoiceReady(power, false, "model", "voice"))
        assertFalse(cloudVoiceReady(power, true, "   ", "voice"))
        assertFalse(cloudVoiceReady(power, true, "model", null))
        assertTrue(cloudVoiceReady(power, true, "model", "voice"))
    }

    @Test fun failedAuthenticationOpensTheAffectedProviderWithoutRetrying() {
        var edits = 0
        compose.setContent { HaloTheme(darkTheme = false) {
            ProviderRecovery("OpenRouter", "openrouter", ProviderTestOutcome.AUTH_FAILED,
                { edits++ }, { fail("Unexpected model change") }, { fail("Unexpected network request") })
        } }
        compose.onNodeWithText("OpenRouter rejected", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Review OpenRouter settings").performClick()
        assertEquals(1, edits)
    }

    @Test fun policyRecoveryOffersSettingsWithoutRepeatingARequest() {
        var opens = 0
        val diagnostic = com.halo.app.ai.ProviderTestDiagnostic(
            com.halo.app.ai.ProviderTestStage.FETCH_MY_MODELS, ProviderTestOutcome.ONLINE_ACCESS_BLOCKED)
        compose.setContent { HaloTheme(darkTheme = false) {
            ProviderRecovery("OpenRouter", "openrouter", diagnostic.outcome,
                { fail("Unexpected credentials") }, { fail("Unexpected model change") }, { fail("Unexpected network request") },
                diagnostic = diagnostic, onPrivacy = { opens++ })
        } }
        compose.onNodeWithText("Fetch my models").assertExists()
        compose.onNodeWithText("Power profile").performClick()
        compose.runOnIdle { assertEquals(1, opens) }
    }

    @Test fun failedChecksAreDistinctFromPendingAndSuccessfulChecks() {
        assertTrue(ProviderTestOutcome.AUTH_FAILED.isSetupFailure())
        assertTrue(ProviderTestOutcome.PERMISSION_DENIED.isSetupFailure())
        assertTrue(ProviderTestOutcome.TIMEOUT.isSetupFailure())
        assertFalse(ProviderTestOutcome.SAVED_UNTESTED.isSetupFailure())
        assertFalse(ProviderTestOutcome.READY_AUTH.isSetupFailure())
        assertFalse(ProviderTestOutcome.CHECKING.isSetupFailure())
        assertFalse(ProviderTestOutcome.GENERATION_PROVEN.isSetupFailure())
    }

    @Test fun rejectsPastedHeadersAndQuotedValuesButAllowsEmptyDraftAndOuterWhitespace() {
        assertTrue(invalidOpenRouterDraft("Bearer example"))
        assertTrue(invalidOpenRouterDraft("Authorization:example"))
        assertTrue(invalidOpenRouterDraft("\"example\""))
        assertTrue(invalidOpenRouterDraft("example\nsecond"))
        assertFalse(invalidOpenRouterDraft("  example-key\n"))
        assertFalse(invalidOpenRouterDraft(""))
    }

    @Test fun rawModelIdentifierIsNeverTheUserFacingSummary() {
        assertEquals("No model selected", intelligenceModelSummary(null))
        assertEquals("No model selected", intelligenceModelSummary(" "))
        assertEquals("Model selected", intelligenceModelSummary("provider/internal/sha123"))
    }

    @Test fun readinessNeverSkipsMissingConfigurationConnectionOrModel() {
        assertEquals(IntelligenceStep.CONFIGURE, intelligenceNextStep(false, ProviderConnectionState.READY, true, GenerationProof.PROVEN))
        assertEquals(IntelligenceStep.CHECK_CONNECTION, intelligenceNextStep(true, ProviderConnectionState.OFFLINE, true, GenerationProof.PROVEN))
        assertEquals(IntelligenceStep.CHOOSE_MODEL, intelligenceNextStep(true, ProviderConnectionState.READY, false, GenerationProof.PROVEN))
        assertEquals(IntelligenceStep.TEST_REPLY, intelligenceNextStep(true, ProviderConnectionState.READY, true, GenerationProof.FAILED))
        assertEquals(IntelligenceStep.WAIT, intelligenceNextStep(true, ProviderConnectionState.READY, true, GenerationProof.CHECKING))
    }

    @Test fun setupOnNarrowLargeTextScreenIsExplicitAndMakesNoProviderCall() {
        val calls = mutableListOf<String>()
        compose.setContent { HaloTheme(darkTheme = true, fontScale = 2f) {
            Column(Modifier.width(320.dp).verticalScroll(rememberScrollState())) {
                IntelligenceGuidance(IntelligenceStep.CONFIGURE, { calls += "setup" }, { calls += "models" }, { calls += "connection" }, { calls += "reply" })
            }
        } }
        assertTrue(calls.isEmpty())
        compose.onNodeWithText("Set up answers").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        assertEquals(listOf("setup"), calls)
    }

    @Test fun replyCheckIsExplicitAndRunningCheckCannotBeStartedAgain() {
        val step = mutableStateOf(IntelligenceStep.TEST_REPLY)
        var replies = 0
        compose.setContent { HaloTheme(darkTheme = false) {
            IntelligenceGuidance(step.value, {}, {}, {}, { replies++; step.value = IntelligenceStep.WAIT })
        } }
        assertEquals(0, replies)
        compose.onNodeWithText("Check answers").performClick()
        compose.onNodeWithText("Check answers").assertDoesNotExist()
        compose.onNodeWithText("Check connection").assertDoesNotExist()
        assertEquals(1, replies)
    }

    @Test fun providerProofDoesNotPromiseEveryModelOrFutureRequest() {
        compose.setContent { HaloTheme { IntelligenceGuidance(IntelligenceStep.VERIFIED, {}, {}, {}, {}) } }
        compose.onNodeWithText("halo answered").assertExists()
        compose.onNodeWithText("halo answered with this choice. Future requests show their own result.").assertExists()
        compose.onNodeWithText("Check answers").assertDoesNotExist()
    }
}
