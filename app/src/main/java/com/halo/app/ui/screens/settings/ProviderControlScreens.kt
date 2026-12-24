package com.halo.app.ui.screens.settings

import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.language.uiText

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.halo.app.ui.design.HaloScreenHeader
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.mapSaver
import com.halo.app.ui.design.*
import com.halo.app.ui.icons.HaloGlyph
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.halo.app.ai.label
import com.halo.app.ai.ProviderControlRepository
import com.halo.app.ai.ProviderControlRow
import com.halo.app.ai.GenerationProof
import com.halo.app.ai.ProviderConnectionState
import com.halo.app.R
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ai.providerOutcomeLabel
import com.halo.app.ai.providerKeyPage
import com.halo.sdk.provider.*

@Composable
fun ProviderCenterScreen(control: ProviderControlRepository, onBack: () -> Unit, onProvider: (String) -> Unit) {
    SettingsChildZone("Providers", onBack)
    val rows by control.rows.collectAsStateWithLifecycle()
    val images = remember(control) { control.providers.filterIsInstance<AiImageProvider>().mapTo(hashSetOf()) { it.id } }
    ProviderDirectory(rows, images, onBack, onProvider)
}

internal enum class ProviderFilter { ALL, CONFIGURED, CLOUD, ATTENTION }

private fun ProviderControlRow.needsAttention(): Boolean =
    diagnostic?.outcome?.isSetupFailure() == true || generation == GenerationProof.FAILED ||
        connection in setOf(ProviderConnectionState.ERROR, ProviderConnectionState.AUTH_FAILED,
            ProviderConnectionState.RATE_LIMITED, ProviderConnectionState.OFFLINE)

internal fun providerResults(rows: List<ProviderControlRow>, query: String, filter: ProviderFilter): List<ProviderControlRow> {
    val words = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    return rows.filter { row ->
        // Search the public identity only. Endpoint drafts and keys are never indexed.
        val name = row.descriptor.displayName + " " + row.descriptor.providerId
        words.all { name.contains(it, ignoreCase = true) } && when (filter) {
            ProviderFilter.ALL -> true
            ProviderFilter.CLOUD -> row.descriptor.location == AiExecutionLocation.REMOTE
            ProviderFilter.CONFIGURED -> row.configured
            ProviderFilter.ATTENTION -> row.needsAttention()
        }
    }.sortedWith(compareByDescending<ProviderControlRow> { it.selected }.thenByDescending { it.configured }
        .thenBy { it.descriptor.displayName })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProviderDirectory(rows: List<ProviderControlRow>, images: Set<String>, onBack: () -> Unit, onProvider: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(ProviderFilter.ALL) }
    val results = remember(rows, query, filter) { providerResults(rows, query, filter) }
    val issues = rows.count { it.needsAttention() }
    val groups = listOf(AiExecutionLocation.ON_DEVICE to "On device", AiExecutionLocation.LOCAL_NETWORK to "Local network",
        AiExecutionLocation.REMOTE to "Cloud").sortedByDescending { (location, _) ->
        results.any { it.selected && it.descriptor.location == location }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(com.halo.app.ui.design.HaloSpacing.screen), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(key = "header") { if (!com.halo.app.ui.presence.LocalShellHaloOrb.current) HaloScreenHeader(uiText("Providers"), uiText("Connect Halo to the intelligence you choose."), navigation = onBack) }
        item(key = "provider_diagnostics") {
            ProviderStatusReview(rows)
        }
        item(key = "provider_filters") {
            Column {
                OutlinedTextField(query, { query = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.provider_find)) },
                    leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(22.dp)) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                            HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.find_clear))
                        }
                    })
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProviderFilter.entries.forEach { option ->
                        if (option != ProviderFilter.ATTENTION || issues > 0 || filter == option) {
                            FilterChip(filter == option, { filter = option }, label = { Text(when (option) {
                                ProviderFilter.ALL -> stringResource(R.string.provider_everywhere)
                                ProviderFilter.CLOUD -> uiText("Cloud")
                                ProviderFilter.CONFIGURED -> stringResource(R.string.provider_configured_filter)
                                ProviderFilter.ATTENTION -> stringResource(R.string.beta_attention, issues)
                            }) })
                        }
                    }
                }
                if (results.isEmpty() && (query.isNotEmpty() || filter != ProviderFilter.ALL)) {
                    Text(stringResource(R.string.provider_no_results))
                    TextButton({ query = ""; filter = ProviderFilter.ALL }) { Text(uiText("Clear filters")) }
                }
            }
        }
        groups.forEach { (location, title) ->
            val group = results.filter { it.descriptor.location == location }
            if (group.isNotEmpty()) item(key = "group_${location.name}") {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HaloIcon(when (location) {
                        AiExecutionLocation.ON_DEVICE -> HaloGlyph.LOCAL
                        AiExecutionLocation.LOCAL_NETWORK -> HaloGlyph.WIFI
                        AiExecutionLocation.REMOTE -> HaloGlyph.CLOUD
                    }, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.directory_count, uiText(title), group.size), style = MaterialTheme.typography.titleSmall)
                }
            }
            items(group, key = { it.descriptor.providerId }) { row ->
                Card(shape = com.halo.app.ui.design.HaloShapes.settingsCard, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), onClick = { onProvider(row.descriptor.providerId) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(row.descriptor.displayName, style = MaterialTheme.typography.titleMedium)
                        if (row.selected) Text(uiText("Conversation default"), style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary)
                        val issue = row.diagnostic?.takeIf { it.outcome.isSetupFailure() }
                        Text(when {
                            issue != null -> uiText(providerOutcomeLabel(issue.outcome)) + (issue.httpStatus?.let { " · HTTP $it" } ?: "")
                            row.generation == GenerationProof.FAILED -> uiText(row.generation.label)
                            row.connection == ProviderConnectionState.READY -> uiText(row.connection.label) + " · " + uiText(row.generation.label)
                            else -> uiText(row.connection.label)
                        }, style = MaterialTheme.typography.bodyMedium, color = if (row.needsAttention())
                            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (row.modelCount > 0) Text(uiText("%1\$d cached models", row.modelCount), style = MaterialTheme.typography.labelSmall)
                        if (row.descriptor.providerId in images) Text(uiText("Image creation"))
                        if (row.selected) row.lastSelectedModelId?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProviderDetailScreen(control: ProviderControlRepository, providerId: String, onBack: () -> Unit,
    onModels: (String) -> Unit, onAssignRole: () -> Unit, onDevice: () -> Unit, onDiagnostics: () -> Unit, onImages: () -> Unit = {}) {
    val rows by control.rows.collectAsStateWithLifecycle()
    val catalogue by control.catalogue.state.collectAsStateWithLifecycle()
    val checkGeneration = rememberProviderGenerationCheck(control)
    val row = rows.firstOrNull { it.descriptor.providerId == providerId }
    val remaining = retryCountdown(row?.diagnostic)
    SettingsChildZone(row?.descriptor?.displayName ?: "Provider unavailable", onBack, listOf(settingsChildLink("onAssignRole", "Model roles", onAssignRole), settingsChildLink("onDevice", "On-device models", onDevice), settingsChildLink("onImages", "Image models", onImages), settingsChildLink("onDiagnostics", "Check-up", onDiagnostics)))
    var secret by remember(providerId) { mutableStateOf("") }
    var edits by rememberSaveable(providerId, stateSaver = mapSaver(
        save = { drafts -> drafts.filterKeys { key -> row?.descriptor?.fields?.firstOrNull { it.id == key }?.kind != ProviderFieldKind.ENDPOINT }.toMap() },
        restore = { it.mapValues { entry -> entry.value as String } }
    )) { mutableStateOf(emptyMap<String, String>()) }
    val values = row?.fields.orEmpty() + edits
    var saving by remember(providerId) { mutableStateOf(false) }
    var removeCredential by rememberSaveable(providerId) { mutableStateOf(false) }
    var message by remember(providerId) { mutableStateOf<String?>(null) }
    val refreshing = providerId in catalogue.refreshingProviders
    val editingAllowed = !saving && row?.busy(refreshing) != true
    val unsaved = values != row?.fields.orEmpty() || secret.isNotEmpty()
    val oauth = values["gemini_auth_mode"] == "OAUTH"
    val customNoAuth = values["custom_openai_compatible_auth_mode"] == "NONE"
    fun updateField(key: String, value: String) {
        edits = if (row?.fields?.get(key) == value) edits - key else edits + (key to value)
        message = null
    }
    val pasteProblem = stringResource(R.string.provider_paste_problem)
    val malformedKey = providerId == "openrouter" && invalidOpenRouterDraft(secret)
    val context = LocalContext.current
    val activity = context.controlActivity()
    val client = remember(activity) { activity?.let { Identity.getAuthorizationClient(it) } }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val token = if (result.resultCode == Activity.RESULT_OK) result.data?.let { data -> runCatching { client?.getAuthorizationResultFromIntent(data)?.accessToken }.getOrNull() } else null
        if (token.isNullOrBlank()) message = "Google authorization was cancelled or unavailable"
        else { control.acceptGeminiOAuth(token, values["gemini_project_id"].orEmpty()); message = "OAuth authorized; test connection to check readiness" }
    }
    fun authorize() {
        if (values["gemini_project_id"].isNullOrBlank() || client == null) { message = "Enter a Google Cloud project ID; Google authorization must be available"; return }
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/cloud-platform"), Scope("https://www.googleapis.com/auth/generative-language.retriever"))).build()
        client.authorize(request).addOnSuccessListener { result ->
            if (result.hasResolution()) result.pendingIntent?.let { launcher.launch(IntentSenderRequest.Builder(it.intentSender).build()) }
            else result.accessToken?.takeIf { it.isNotBlank() }?.let { control.acceptGeminiOAuth(it, values["gemini_project_id"].orEmpty()); message = "OAuth authorized; test connection to check readiness" }
        }.addOnFailureListener { message = "Google authorization failed" }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(com.halo.app.ui.design.HaloSpacing.screen), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "header") { if (!com.halo.app.ui.presence.LocalShellHaloOrb.current) HaloScreenHeader(row?.descriptor?.displayName ?: uiText("Provider unavailable"), navigation = onBack) }
        if (row == null) item { HaloEmptyState(uiText("Provider unavailable"), uiText("Return to Providers and choose an available setup."), HaloGlyph.MODEL, action = HaloHeaderAction(uiText("Back"), onBack)) }
        if (row != null) {
            item(key = "summary") { ProviderSetupPanel(row, remaining) }
            if (providerId == com.halo.providers.openai.ChatGptSubscriptionProvider.ID) item { ChatGptAccountSettings() }
            items(row.descriptor.fields.filterNot { it.id == "chatgpt_account" }
                .sortedBy { it.kind != ProviderFieldKind.ENUM }, key = { it.id }) { field ->
                when(field.kind) {
                    ProviderFieldKind.SECRET -> if (!customNoAuth && !oauth) {
                        HaloTextField(secret, { secret = it; message = null }, enabled = editingAllowed,
                            label = { Text(uiText(field.label)) }, isError = malformedKey,
                            placeholder = { Text(uiText(if (row.credentialConfigured) "Credential configured" else "Enter credential")) },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(), singleLine = true,
                            modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.SECRET)
                        if (malformedKey) Text(stringResource(R.string.cloud_key_format),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(enabled = editingAllowed, onClick = {
                                val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                                val pasted = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString()?.trim()
                                if (pasted.isNullOrBlank() || pasted.length > 16_384) message = pasteProblem
                                else { secret = pasted; message = null }
                            }) { Text(uiText("Paste credential")) }
                            providerKeyPage(providerId)?.let { url -> TextButton(onClick = {
                                context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                            }) { Text(uiText("Get API key")) } }
                        }
                    }
                    ProviderFieldKind.TEXT, ProviderFieldKind.ENDPOINT -> if (field.id != "gemini_project_id" || oauth)
                        HaloTextField(values[field.id].orEmpty(), { updateField(field.id, it) }, enabled = editingAllowed,
                            label = { Text(uiText(field.label)) }, singleLine = true, modifier = Modifier.fillMaxWidth(), kind = VoiceFieldKind.URL_ID)
                    ProviderFieldKind.ENUM -> Column {
                        Text(uiText(field.label), style = MaterialTheme.typography.labelLarge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            field.options.forEach { option ->
                                val selected = values[field.id] == option
                                FilterChip(selected, {
                                    if (!selected) { updateField(field.id, option); secret = "" }
                                }, enabled = editingAllowed, label = { Text(uiText(providerOptionLabel(option))) },
                                    leadingIcon = if (selected) {
                                        { HaloIcon(R.drawable.halo_ic_check, null, Modifier.size(18.dp)) }
                                    } else null)
                            }
                        }
                    }
                    ProviderFieldKind.OAUTH_ACTION -> if (oauth) {
                        Text(uiText("Google authorization here uses a Google Cloud project, not a Google AI subscription."))
                        com.halo.app.ui.components.HaloActionButton(onClick = { authorize() }, enabled = editingAllowed && !values["gemini_project_id"].isNullOrBlank()) { Text(uiText("Authorize with Google")) }
                        TextButton(enabled = editingAllowed && row.configured && row.fields["gemini_auth_mode"] == "OAUTH", onClick = { control.disconnectGeminiOAuth() }) { Text(uiText("Disconnect Google OAuth")) }
                    }
                }
            }
            item(key = "actions") {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (row.descriptor.fields.isNotEmpty() && providerId != com.halo.providers.openai.ChatGptSubscriptionProvider.ID) {
                        if (!oauth && (unsaved || !row.configured)) {
                            val canSave = editingAllowed && row.canSave(values, secret)
                            HaloFocusAction(uiText(if (saving) "Saving…" else "Save securely"),
                                HaloGlyph.SECURITY, canSave, onClick = {
                                    if (!canSave || saving) return@HaloFocusAction
                                    saving = true
                                    message = null
                                    control.save(providerId, values, secret.takeIf { it.isNotBlank() }) { ok ->
                                        saving = false
                                        if (ok) { secret = ""; edits = emptyMap() }
                                        message = if (ok) null else control.lastDiagnostic(providerId)?.outcome?.let(::providerOutcomeLabel)
                                            ?: "Unable to save; check the configuration and try again"
                                    }
                                })
                        }
                        if (unsaved && !saving) {
                            if (!oauth) Text(uiText("Save your changes before testing. Checks use the saved configuration."),
                                style = MaterialTheme.typography.bodySmall)
                            TextButton(enabled = editingAllowed, onClick = {
                                secret = ""; edits = emptyMap(); message = null
                            }) { Text(stringResource(R.string.provider_discard)) }
                        }
                        if (row.descriptor.location == AiExecutionLocation.REMOTE)
                            Text(uiText("Saving credentials never enables cloud use. Remote requests use your account’s billing and retention policy."),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    message?.let { Text(uiText(it), Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                    if (!saving && !unsaved) {
                        ProviderCheckActions(row, refreshing, remaining, { onModels(providerId) },
                            { message = null; control.testConnection(providerId) },
                            { message = null; checkGeneration(providerId) },
                            { message = null; control.refreshModels(providerId) },
                            { control.useDefault(providerId) })
                    }
                }
            }
            item(key = "models") {
                HorizontalDivider()
                if (row.modelCount > 0) Text(uiText("%1\$d cached models", row.modelCount),
                    Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
                row.lastSelectedModelId?.let { selected ->
                    val name = catalogue.models.firstOrNull {
                        it.model.providerId == providerId && it.model.id == selected
                    }?.model?.displayName
                    Text(if (name.isNullOrBlank()) uiText("An answer model is selected") else uiText("Current model: %1\$s", name))
                }
                if (control.providers.any { it.id == providerId && it is AiImageProvider }) {
                    TextButton(onClick = onImages) { Text(uiText("Browse image generation models")) }
                    Text(uiText("Image creation uses its own model selection in Canvas and Notebook."), style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = { onModels(providerId) }) { Text(uiText("Browse this provider’s models")) }
                if (row.descriptor.location == AiExecutionLocation.ON_DEVICE) TextButton(onClick = onDevice) { Text(uiText("Manage local models")) }
                if (row.credentialConfigured && providerId != com.halo.providers.openai.ChatGptSubscriptionProvider.ID) {
                    TextButton(enabled = editingAllowed && !unsaved, onClick = { removeCredential = true }) {
                        Text(uiText("Remove credential"), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
    if (removeCredential) AlertDialog(onDismissRequest = { removeCredential = false },
        title = { Text(uiText("Remove credential?")) },
        text = { Text(uiText("This provider will need authorization again. Saved notes and conversations are kept.")) },
        confirmButton = { TextButton(enabled = !saving, onClick = {
            removeCredential = false; secret = ""; control.removeCredential(providerId)
        }) { Text(uiText("Remove credential")) } },
        dismissButton = { TextButton(onClick = { removeCredential = false }) { Text(uiText("Cancel")) } })
}

private tailrec fun Context.controlActivity(): Activity? = when(this) { is Activity -> this; is ContextWrapper -> baseContext.controlActivity(); else -> null }

internal fun providerOptionLabel(option: String): String = when(option) {
    "API_KEY" -> "API key"
    "OAUTH" -> "Advanced Google OAuth"
    "NONE" -> "No authentication"
    "BEARER_TOKEN" -> "Access token"
    else -> option
}

// Only coarse categories and counts. Keep user-supplied names, keys, hosts, raw errors and prompts out.
internal fun providerStatusReport(rows: List<ProviderControlRow>): String {
    val configured = rows.filter { it.selected || it.configured || it.needsAttention() }
    val counts = configured.groupingBy { row ->
        listOf(row.descriptor.location.name,row.connection.name,row.generation.name,
            if (row.selected) "selected" else "other").joinToString(" / ")
    }.eachCount().toSortedMap()
    return buildString {
        appendLine("Halo · Providers")
        appendLine("Configured  ${rows.count { it.configured }}")
        appendLine("Needs attention  ${rows.count { it.needsAttention() }}")
        for ((status,count) in counts) appendLine("$count × $status")
    }
}

@Composable
private fun ProviderStatusReview(rows: List<ProviderControlRow>) {
    val graph = com.halo.app.di.ManualDependencyGraph
    if (!graph.crossToolsAvailable) return
    val enabled by graph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val ready by graph.kidsPreferences.loadedState.collectAsStateWithLifecycle()
    if (!ready || enabled) return
    var open by remember { mutableStateOf(false) }
    TextButton(onClick = { open = !open }) { Text(uiText(if (open) "Close" else "Review provider status")) }
    if (open) {
        val report = remember(rows) { providerStatusReport(rows) }
        val bytes = remember(report) { report.encodeToByteArray() }
        Column(Modifier.fillMaxWidth().padding(12.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(uiText("Local setup and connection results. Android notifications are managed separately."))
            Text(report,style = MaterialTheme.typography.bodyMedium)
            Text(uiText("Only the report above will be saved."),style = MaterialTheme.typography.bodySmall)
            com.halo.app.cross.ExportCopy(bytes,"Halo-providers.txt","text/plain")
        }
    }
}
