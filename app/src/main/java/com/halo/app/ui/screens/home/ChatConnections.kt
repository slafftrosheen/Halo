package com.halo.app.ui.screens.home

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.mcp.McpConnectionState
import com.halo.app.data.mcp.McpTrustLevel
import com.halo.app.data.settings.AppActionAccessStore
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.mcp.mcpStateLabel
import com.halo.app.ui.toolkit.requireAdultToolkit
import com.halo.runtime.cognition.apps.AppFunctionAvailability
import kotlinx.coroutines.*

internal class ConnectorQuery(query: String) {
    private val words = query.take(80).trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    fun matches(vararg candidates: String) =
        words.all { part -> candidates.any { it.contains(part, ignoreCase = true) } }
}

internal fun connectorName(value: String): String? =
    value.takeIf { it.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}")) }

internal fun appConnectorAction(value: String): String? = when (value) {
    "archive_current" -> "Archive the current item"
    "mark_unread" -> "Mark as unread"
    "media_pause" -> "Pause playback"
    "media_play" -> "Start playback"
    "search" -> "Search in this app"
    else -> null
}

/** Discovery and draft composition only. Dispatch still belongs to the normal turn and approval owners. */
@Composable
internal fun ChatConnections(open: (String) -> Unit, draft: ((String) -> Unit)?, close: () -> Unit) {
    val context = LocalContext.current
    val kids by Graph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val loaded by Graph.kidsPreferences.loadedState.collectAsStateWithLifecycle()
    if (!loaded) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    if (kids || runCatching { requireAdultToolkit(context) }.isFailure) {
        LaunchedEffect(Unit) { close() }
        return
    }
    val snapshot by Graph.appFunctionCapabilityIndex.state.collectAsStateWithLifecycle()
    val blocked by Graph.appActionAccess.disabled.collectAsStateWithLifecycle()
    val servers by Graph.mcpSettingsService.servers.collectAsStateWithLifecycle(emptyList())
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val apps = remember(snapshot.capabilities, blocked) {
        snapshot.capabilities.filter {
            it.enabled && AppActionAccessStore.key(it.packageName, "*") !in blocked &&
                AppActionAccessStore.key(it.packageName, it.action.value) !in blocked
        }.groupBy { it.packageName }.mapValues { (_, rows) -> rows.map { it.action.value }.distinct() }
    }
    val labels by produceState<Map<String, String>>(emptyMap(), apps.keys) {
        value = withContext(Dispatchers.IO) {
            apps.keys.associateWith { pkg ->
                ensureActive()
                runCatching { context.packageManager.getApplicationLabel(
                    context.packageManager.getApplicationInfo(pkg, 0)).toString().take(64) }.getOrDefault(pkg)
            }
        }
    }
    var query by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf(false) }
    var limit by remember(query) { mutableIntStateOf(6) }
    val resources = androidx.compose.ui.platform.LocalResources.current
    val search = remember(query) { ConnectorQuery(query) }
    // Include all enabled tools, even off-screen ones. Filtering must not make an ambiguous name callable.
    val nameCounts = remember(servers) {
        servers.asSequence().filter { it.enabled }.flatMap { it.tools.asSequence() }
            .filter { it.enabled }.groupingBy { it.remoteName }.eachCount()
    }
    val visibleApps = remember(query, labels, apps, resources.configuration.locales[0]) {
        apps.mapValues { (pkg, actions) ->
            actions.filter { action ->
                val label = appConnectorAction(action).orEmpty()
                search.matches(pkg, labels[pkg].orEmpty(), action, label,
                    if (label.isBlank()) "" else com.halo.app.language.resolveUiText(resources, label))
            }
        }.entries.filter { it.value.isNotEmpty() }
    }
    val visibleServers = remember(servers, query) {
        servers.filter { server ->
            search.matches(server.displayName) ||
                (server.enabled && server.state == McpConnectionState.CONNECTED && server.trust != McpTrustLevel.UNTRUSTED &&
                    server.tools.any { it.enabled && search.matches(server.displayName, it.displayName, it.remoteName) })
        }
    }
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(uiText("Apps & services"), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                TextButton(close) { Text(uiText("Close")) }
            }
            Text(stringResource(R.string.preview_draft), style = MaterialTheme.typography.bodySmall)
            if (draft != null) {
                ChatServiceDrafts(draft = draft)
                FilledTonalButton({ phone = !phone }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(if (phone) R.string.quick_hide else R.string.quick_open))
                }
                if (phone) PhoneDrafts(draft)
            }
            if (apps.isNotEmpty() || servers.isNotEmpty() || query.isNotEmpty()) {
                OutlinedTextField(query, { query = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.quick_search)) },
                    trailingIcon = { if (query.isNotEmpty()) TextButton({ query = "" }) { Text(uiText("Clear")) } })
            }
            if (query.isNotBlank() && visibleApps.isEmpty() && visibleServers.isEmpty())
                Text(stringResource(R.string.quick_empty), style = MaterialTheme.typography.bodyMedium)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ open("integrations") }) { Text(stringResource(R.string.preview_access)) }
                TextButton(enabled = !refreshing, onClick = {
                    refreshing = true
                    failed = false
                    scope.launch {
                        try {
                            requireAdultToolkit(context)
                            Graph.appFunctionConsumer.refresh()
                        } catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { failed = true }
                        finally { refreshing = false }
                    }
                }) { Text(uiText("Refresh")) }
            }
            if (refreshing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (failed || snapshot.availability == AppFunctionAvailability.ERROR)
                Text(uiText("App actions could not be read. Open the app and try again."))
            else if (snapshot.availability == AppFunctionAvailability.PERMISSION_DENIED)
                Text(uiText("App action access is blocked. Review access to continue."))
            else if (apps.isEmpty()) Text(uiText("No app actions are available yet. You can still ask halo questions and work in Notebook."))
            visibleApps.take(limit).forEach { (pkg, actions) ->
                Text(labels[pkg] ?: pkg, style = MaterialTheme.typography.titleMedium)
                if (labels[pkg] != null && labels[pkg] != pkg) Text(pkg, style = MaterialTheme.typography.bodySmall)
                Text(uiText("%1\$d available actions", actions.size), style = MaterialTheme.typography.labelMedium)
                actions.mapNotNull(::appConnectorAction).forEach { action ->
                    val label = uiText(action)
                    val target = connectorName(pkg)
                    OutlinedButton({ if (target != null) draft?.invoke("$label ($target)") },
                        enabled = target != null && draft != null, modifier = Modifier.fillMaxWidth()) { Text(label) }
                }
            }
            HorizontalDivider()
            Text(stringResource(R.string.preview_services), style = MaterialTheme.typography.titleMedium)
            if (servers.isEmpty()) Text(stringResource(R.string.preview_empty), style = MaterialTheme.typography.bodyMedium)
            visibleServers.take(limit).forEach { server ->
                TextButton({ open("advanced/servers/" + Uri.encode(server.id)) }, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth()) {
                        Text(server.displayName.take(80), maxLines = 2)
                        Text(uiText(mcpStateLabel(server.state)), style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (server.enabled && server.state == McpConnectionState.CONNECTED && server.trust != McpTrustLevel.UNTRUSTED) {
                    val matchingTools = server.tools.filter { it.enabled &&
                        search.matches(server.displayName, it.displayName, it.remoteName) }
                    var toolLimit by remember(server.id, query) { mutableIntStateOf(6) }
                    matchingTools.take(toolLimit).forEach { tool ->
                        val name = connectorName(tool.remoteName)
                        val prompt = stringResource(R.string.preview_tool, name.orEmpty())
                        val unique = name != null && nameCounts[name] == 1
                        OutlinedButton({ draft?.invoke(prompt) }, enabled = unique && draft != null,
                            modifier = Modifier.fillMaxWidth()) { Text((name ?: tool.displayName.take(64)) + " · " + tool.risk.take(24)) }
                    }
                    if (matchingTools.size > toolLimit) TextButton({ toolLimit += 6 }) { Text(stringResource(R.string.quick_more)) }
                }
            }
            if (maxOf(visibleApps.size, visibleServers.size) > limit) TextButton({ limit += 6 }) {
                Text(stringResource(R.string.quick_more))
            }
            FilledTonalButton({ open("advanced/servers") }, Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.preview_manage))
            }
            TextButton({ open("skills") }, Modifier.fillMaxWidth()) { Text(uiText("Skills")) }
        }
    }
}
