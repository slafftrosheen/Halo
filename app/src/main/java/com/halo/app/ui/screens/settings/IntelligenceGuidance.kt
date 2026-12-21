package com.halo.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.halo.app.ai.GenerationProof
import com.halo.app.ai.ProviderConnectionState
import com.halo.app.ai.ProviderTestOutcome
import com.halo.app.ai.ProviderTestDiagnostic
import com.halo.app.ai.ProviderTestStage
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.design.HaloFocusAction
import com.halo.app.ui.design.HaloProgressPresentation
import com.halo.app.ui.design.HaloStatus
import com.halo.app.ui.design.HaloStatusPresentation
import com.halo.app.ui.icons.HaloGlyph

internal enum class IntelligenceStep { CONFIGURE, CHECK_CONNECTION, CHOOSE_MODEL, TEST_REPLY, VERIFIED, WAIT }

// Empty means retain the existing credential. Only the provider can validate a key.
internal fun invalidOpenRouterDraft(draft: String): Boolean {
    val key = draft.trim()
    return key.isNotEmpty() && (key.any { it.isWhitespace() || it.code !in 33..126 || it == '"' || it == '\'' } ||
        key.startsWith("Authorization:", ignoreCase = true))
}

internal fun ProviderTestOutcome.isSetupFailure() = when (this) {
    ProviderTestOutcome.SAVED_UNTESTED, ProviderTestOutcome.CHECKING, ProviderTestOutcome.READY_AUTH,
    ProviderTestOutcome.MODELS_AVAILABLE, ProviderTestOutcome.GENERATION_PROVEN, ProviderTestOutcome.CANCELLED -> false
    else -> true
}

internal fun ProviderTestDiagnostic.retrySeconds(now: Long): Long {
    if (outcome != ProviderTestOutcome.RATE_LIMITED) return 0L
    val delayMs = retryAfterMs?.takeIf { it > 0L } ?: return 0L
    val elapsed = (now - checkedAtMs).coerceAtLeast(0L)
    if (elapsed >= delayMs) return 0L
    return 1L + (delayMs - elapsed - 1L) / 1000L
}

@Composable
internal fun retryCountdown(diagnostic: ProviderTestDiagnostic?): Long {
    if (diagnostic == null) return 0L
    val remaining by produceState(diagnostic.retrySeconds(System.currentTimeMillis()), diagnostic) {
        do {
            value = diagnostic.retrySeconds(System.currentTimeMillis())
            if (value > 0L) kotlinx.coroutines.delay(1000L)
        } while (value > 0L)
    }
    return remaining
}

@Composable
internal fun ProviderCheckDetail(diagnostic: ProviderTestDiagnostic, remaining: Long = retryCountdown(diagnostic)) {
    val stage = when (diagnostic.stage) {
        ProviderTestStage.SAVE_SECURELY -> uiText("Save securely")
        ProviderTestStage.AUTHENTICATE -> uiText("Check connection")
        ProviderTestStage.FETCH_MY_MODELS -> uiText("Fetch my models")
        ProviderTestStage.TEST_GENERATION -> uiText("Check answers")
    }
    val hint = when (diagnostic.outcome) {
        ProviderTestOutcome.ONLINE_ACCESS_BLOCKED -> R.string.access_provider_policy
        ProviderTestOutcome.DNS_ERROR, ProviderTestOutcome.OFFLINE -> R.string.access_provider_network
        ProviderTestOutcome.TIMEOUT, ProviderTestOutcome.SERVER_ERROR -> R.string.access_provider_later
        ProviderTestOutcome.RATE_LIMITED -> R.string.access_provider_limit
        ProviderTestOutcome.NO_FINAL_ANSWER -> R.string.access_provider_empty
        else -> null
    }
    Text(stage + (diagnostic.httpStatus?.let { " · HTTP $it" } ?: ""),
        style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (remaining > 0L) Text(stringResource(R.string.cloud_retry_seconds, remaining),
        style = MaterialTheme.typography.bodyMedium)
    else if (hint != null) Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun ProviderRecovery(name: String, id: String, failure: ProviderTestOutcome,
    onEdit: () -> Unit, onModels: () -> Unit, onRetry: () -> Unit,
    diagnostic: ProviderTestDiagnostic? = null, onPrivacy: () -> Unit = onEdit) {
    val edit = failure in setOf(ProviderTestOutcome.AUTH_FAILED, ProviderTestOutcome.PERMISSION_DENIED,
        ProviderTestOutcome.SECRET_STORE_ERROR, ProviderTestOutcome.BAD_ENDPOINT, ProviderTestOutcome.PAYMENT_OR_CREDITS)
    val choose = failure == ProviderTestOutcome.MODEL_NOT_FOUND || failure == ProviderTestOutcome.MODEL_REQUIRED
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(name, style = MaterialTheme.typography.titleMedium)
        val current = diagnostic?.takeIf { it.outcome == failure }
        val remaining = retryCountdown(current)
        current?.let { ProviderCheckDetail(it, remaining) }
        if (failure == ProviderTestOutcome.AUTH_FAILED && id == "openrouter") {
            Text(stringResource(R.string.cloud_key_recovery))
        }
        when {
            failure == ProviderTestOutcome.ONLINE_ACCESS_BLOCKED -> {
                HaloFocusAction(stringResource(R.string.mode47_power_profile), HaloGlyph.SECURITY, true, onPrivacy)
                androidx.compose.material3.OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.cloud_retry)) }
            }
            edit -> HaloFocusAction(stringResource(R.string.cloud_review_provider, name), HaloGlyph.MODEL, true, onEdit)
            choose -> HaloFocusAction(uiText("Choose a model"), HaloGlyph.MODEL, true, onModels)
            else -> HaloFocusAction(stringResource(R.string.cloud_retry), HaloGlyph.MODEL, remaining == 0L, onRetry)
        }
    }
}

internal fun intelligenceNextStep(configured: Boolean, connection: ProviderConnectionState?,
    modelSelected: Boolean, generation: GenerationProof?): IntelligenceStep = when {
    !configured -> IntelligenceStep.CONFIGURE
    connection == ProviderConnectionState.CHECKING || generation == GenerationProof.CHECKING -> IntelligenceStep.WAIT
    connection != ProviderConnectionState.READY -> IntelligenceStep.CHECK_CONNECTION
    !modelSelected -> IntelligenceStep.CHOOSE_MODEL
    generation != GenerationProof.PROVEN -> IntelligenceStep.TEST_REPLY
    else -> IntelligenceStep.VERIFIED
}

@Composable
internal fun IntelligenceGuidance(step: IntelligenceStep, onConfigure: () -> Unit,
    onModels: () -> Unit, onConnection: () -> Unit, onReply: () -> Unit) {
    val instruction = when (step) {
        IntelligenceStep.CONFIGURE -> "Choose this phone, a computer at home or a cloud service."
        IntelligenceStep.CHECK_CONNECTION -> "Your choice is saved. Check that halo can reach it."
        IntelligenceStep.CHOOSE_MODEL -> "Connected. Choose a model before asking your first question."
        IntelligenceStep.TEST_REPLY -> "A model is selected. Check that it can answer."
        IntelligenceStep.VERIFIED -> "halo answered with this choice. Future requests show their own result."
        IntelligenceStep.WAIT -> "halo is checking your choice. This may take a moment."
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(uiText("Next step"), style = MaterialTheme.typography.titleMedium)
        Text(uiText(instruction), style = MaterialTheme.typography.bodyMedium)
        when (step) {
            IntelligenceStep.CONFIGURE -> HaloFocusAction(uiText("Set up answers"), HaloGlyph.MODEL, true, onConfigure)
            IntelligenceStep.CHECK_CONNECTION -> HaloFocusAction(uiText("Check connection"), HaloGlyph.MODEL, true, onConnection)
            IntelligenceStep.CHOOSE_MODEL -> HaloFocusAction(uiText("Choose a model"), HaloGlyph.MODEL, true, onModels)
            IntelligenceStep.TEST_REPLY -> HaloFocusAction(uiText("Check answers"), HaloGlyph.MODEL, true, onReply)
            IntelligenceStep.VERIFIED -> HaloStatusPresentation(HaloStatus.COMPLETED, label = uiText("halo answered"))
            IntelligenceStep.WAIT -> HaloProgressPresentation(uiText("Checking this setup…"))
        }
    }
}
