package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.language.uiText
import com.halo.sdk.provider.AiExecutionLocation

internal enum class HomeAnswerOrigin(val label: Int, val explanation: Int, val icon: HaloGlyph) {
    PHONE(R.string.halo_origin_phone, R.string.halo_origin_phone_info, HaloGlyph.LOCAL),
    ONLINE(R.string.halo_origin_online, R.string.halo_origin_online_info, HaloGlyph.CLOUD),
    LOCAL_NETWORK(R.string.halo_origin_lan, R.string.halo_origin_lan_info, HaloGlyph.WIFI),
    UNKNOWN(R.string.halo_origin_unknown, R.string.halo_origin_unknown_info, HaloGlyph.QUESTION),
}

internal fun homeAnswerOrigin(location: AiExecutionLocation?, walkedNativePath: Boolean = false) = when {
    location == AiExecutionLocation.REMOTE -> HomeAnswerOrigin.ONLINE
    location == AiExecutionLocation.LOCAL_NETWORK -> HomeAnswerOrigin.LOCAL_NETWORK
    location == AiExecutionLocation.ON_DEVICE || walkedNativePath -> HomeAnswerOrigin.PHONE
    else -> HomeAnswerOrigin.UNKNOWN
}

@Composable
internal fun HomeReplyHeading(
    origin: HomeAnswerOrigin, provider: String?, model: String?, actions: List<HomeReplyAction>,
    messageActions: @Composable () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        HaloIcon(HaloGlyph.HALO, uiText("halo"), Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary)
        Box(Modifier.weight(1f)) { HomeAnswerOriginChip(origin, provider, model, actions) }
        messageActions()
    }
}

@Composable
internal fun HomeAnswerOriginChip(origin: HomeAnswerOrigin, providerName: String? = null, modelId: String? = null,
    actions: List<HomeReplyAction> = emptyList()) {
    val localFact = origin == HomeAnswerOrigin.UNKNOWN && providerName == "local" && modelId == "fact-resolver"
    val replyOrigin = if (localFact) HomeAnswerOrigin.PHONE else origin
    var showing by remember(replyOrigin) { mutableStateOf(false) }
    AssistChip({ showing = true }, label = {
        val label = stringResource(replyOrigin.label)
        Text(if (actions.isEmpty()) label else uiText("%s · Actions", label))
    },
        modifier = Modifier.heightIn(min = 48.dp), leadingIcon = { HaloIcon(replyOrigin.icon, null, Modifier) })
    if (showing) AlertDialog(onDismissRequest = { showing = false },
        title = { Text(stringResource(replyOrigin.label)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val provider = if (localFact) uiText("Halo local facts") else safeReplyIdentity(providerName)
                val source = listOfNotNull(provider, safeReplyIdentity(modelId)).distinct().joinToString(" · ")
                if (source.isNotBlank()) Text(source, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(replyOrigin.explanation))
                ReplyToolAvailability()
                if (actions.isNotEmpty()) Text(uiText("Actions for this reply"), style = MaterialTheme.typography.titleSmall)
                actions.forEach { action ->
                    val name = safeReplyIdentity(action.toolId)?.let { id ->
                        homeActionDescription(id) ?: homeFxTool(id)?.let(::homeFxToolLabel)
                            ?: id.removePrefix("halo_").replace('_', ' ').replaceFirstChar(Char::uppercaseChar)
                    } ?: uiText("Action")
                    Text("$name · ${uiText(action.status.label)}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = { TextButton({ showing = false }) { Text(stringResource(android.R.string.ok)) } })
}

@Composable
internal fun HomeShareReview(onDismiss: () -> Unit, onShare: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.halo_share_message_title)) },
        text = { Text(stringResource(R.string.halo_share_message_info)) },
        confirmButton = { TextButton(onShare) { Text(stringResource(R.string.halo_family_share)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(android.R.string.cancel)) } })
}

@Composable
private fun ReplyToolAvailability() {
    var open by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val graph = com.halo.app.di.ManualDependencyGraph
    TextButton({ open = !open }) { Text(uiText(if (open) "Hide available actions" else "Check available actions")) }
    if (open) {
        var result by remember(refresh) { mutableStateOf<HomeToolCatalogSnapshot?>(null) }
        var failed by remember(refresh) { mutableStateOf(false) }
        LaunchedEffect(refresh) {
            try { result = graph.inspectHomeActions() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { failed = true }
        }
        Text(uiText("Current availability. Actions taken for this reply are listed separately."),
            style = MaterialTheme.typography.bodySmall)
        if (failed) Text(uiText("Check access on the unlocked phone."))
        else if (result == null) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth())
        result?.entries?.filter { it.status != HomeToolStatus.IN_DEVELOPMENT }?.forEach { entry ->
            Text(stringResource(entry.descriptor.title) + " · " + stringResource(entry.status.label),
                style = MaterialTheme.typography.titleSmall)
            if (entry.status != HomeToolStatus.READY) Text(stringResource(entry.reason.text),style = MaterialTheme.typography.bodySmall)
        }
        TextButton({ refresh++ }) { Text(uiText("Refresh")) }
    }
}
