package com.halo.app.ui.screens.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ai.*
import com.halo.app.language.uiText
import com.halo.app.ui.design.HaloFocusAction
import com.halo.app.ui.design.HaloProgressPresentation
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.sdk.provider.AiExecutionLocation
import com.halo.sdk.provider.ProviderFieldKind

internal fun ProviderControlRow.busy(refreshing: Boolean) = refreshing ||
    connection == ProviderConnectionState.CHECKING || generation == GenerationProof.CHECKING

/** A blank key retains a stored credential. Never invalidate a working setup on an empty save. */
internal fun ProviderControlRow.canSave(values: Map<String, String>, secret: String): Boolean {
    if (secret.isBlank() && values.mapValues { it.value.trim() } == fields) return false
    if (descriptor.providerId == "openrouter" && invalidOpenRouterDraft(secret)) return false
    if (descriptor.fields.any { it.kind == ProviderFieldKind.ENDPOINT && values[it.id].isNullOrBlank() }) return false
    // Google authorization persists its own project and mode after the user signs in.
    if (values["gemini_auth_mode"] == "OAUTH") return false
    return descriptor.fields.none { it.kind == ProviderFieldKind.SECRET } ||
        values["custom_openai_compatible_auth_mode"] == "NONE" || credentialConfigured || secret.isNotBlank()
}

@Composable
internal fun ProviderSetupPanel(row: ProviderControlRow, remaining: Long) {
    val type = MaterialTheme.typography
    val scheme = MaterialTheme.colorScheme
    val id = row.descriptor.providerId
    val issue = row.diagnostic?.takeIf { it.outcome.isSetupFailure() }
    val location = row.descriptor.location
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = MaterialTheme.shapes.medium, color = scheme.primaryContainer) {
                HaloIcon(when (location) {
                    AiExecutionLocation.ON_DEVICE -> HaloGlyph.LOCAL
                    AiExecutionLocation.LOCAL_NETWORK -> HaloGlyph.WIFI
                    AiExecutionLocation.REMOTE -> HaloGlyph.CLOUD
                }, null, Modifier.padding(12.dp).size(24.dp), tint = scheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(row.descriptor.displayName, Modifier.semantics { heading() }, style = type.titleLarge)
                Text(uiText(executionLocationLabel(location)) + " · " + uiText(row.connection.label),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = type.bodyMedium,
                    color = scheme.onSurfaceVariant)
            }
        }
        if (row.configured || row.credentialConfigured) {
            val status = buildList {
                if (row.credentialConfigured) add(uiText("Credential configured"))
                if (row.configured) add(uiText(row.generation.label))
            }
            Text(status.joinToString(" · "), style = type.bodyMedium)
        }
        if (issue != null) {
            Surface(color = scheme.errorContainer, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(uiText(providerOutcomeLabel(issue.outcome)), style = type.titleSmall)
                    ProviderCheckDetail(issue, remaining)
                    if (issue.outcome == ProviderTestOutcome.ONLINE_ACCESS_BLOCKED) {
                        LocalOpenDownloadSettings.current?.let { open ->
                            OutlinedButton(onClick = open) { Text(stringResource(R.string.mode47_power_profile)) }
                        }
                    }
                    if (id == "openrouter" && issue.outcome == ProviderTestOutcome.AUTH_FAILED) {
                        Text(stringResource(R.string.cloud_key_recovery))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProviderCheckActions(row: ProviderControlRow, refreshing: Boolean, remaining: Long,
    onModels: () -> Unit, onConnect: () -> Unit, onReply: () -> Unit, onFetch: () -> Unit, onUse: () -> Unit) {
    if (!row.configured) return
    val modelChosen = !row.lastSelectedModelId.isNullOrBlank()
    val step = intelligenceNextStep(true, row.connection, modelChosen, row.generation)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (row.busy(refreshing)) {
            HaloProgressPresentation(if (refreshing) stringResource(R.string.provider_fetching)
                else uiText("Checking this setup…"))
            return@Column
        }
        if (remaining == 0L) {
            when (step) {
                IntelligenceStep.CHECK_CONNECTION -> HaloFocusAction(uiText("Check connection"),
                    HaloGlyph.DIAGNOSTICS, true, onConnect)
                IntelligenceStep.CHOOSE_MODEL -> HaloFocusAction(uiText("Choose a model"),
                    HaloGlyph.MODEL, true, onModels)
                IntelligenceStep.TEST_REPLY -> HaloFocusAction(uiText("Check answers"),
                    HaloGlyph.CONVERSATION, true, onReply)
                else -> Unit
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (step != IntelligenceStep.CHECK_CONNECTION)
                    OutlinedButton(onClick = onConnect) { Text(uiText("Check connection")) }
                if (step == IntelligenceStep.VERIFIED)
                    OutlinedButton(onClick = onReply) { Text(uiText("Check answers")) }
                OutlinedButton(onClick = onFetch) { Text(uiText("Fetch my models")) }
            }
        }
        if (row.selected) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HaloIcon(HaloGlyph.SUCCESS, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Text(uiText("Conversation default"), style = MaterialTheme.typography.labelLarge)
            }
        } else if (modelChosen) {
            OutlinedButton(onClick = onUse) { Text(uiText("Use for Chat")) }
        }
        Text(uiText("Reply tests apply to this provider, not every model. Saving configuration clears previous checks."),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
