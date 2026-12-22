package com.halo.app.ui.screens.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ai.OnlineFeature
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.wasm.*
import com.halo.runtime.cognition.conversation.ConversationTurn
import kotlinx.coroutines.*

@Composable
internal fun PackageAnswerCard(turn: ConversationTurn, enabled: Boolean) {
    val packages = remember(turn) { packageAnswer(turn) } ?: return
    val scope = rememberCoroutineScope()
    var failed by remember(turn) { mutableStateOf(false) }
    var expanded by remember(turn) { mutableStateOf(false) }
    var selected by remember(turn) { mutableStateOf(packages.toSet()) }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.pkg_card, packages.size), style = MaterialTheme.typography.titleMedium)
            packages.take(if (expanded) 10 else 3).forEach { spec ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(spec in selected, role = Role.Checkbox) {
                        selected = if (it) selected + spec else selected - spec
                    }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(spec in selected, null, Modifier.padding(end = 10.dp))
                    PackageLine(spec)
                }
            }
            if (packages.size > 3) TextButton({ expanded = !expanded }) {
                Text(stringResource(if (expanded) R.string.pkg_less else R.string.pkg_all))
            }
            Text(stringResource(R.string.pkg_latest), style = MaterialTheme.typography.bodySmall)
            FilledTonalButton(onClick = {
                val subset = selected
                scope.launch {
                    try { ManualDependencyGraph.scriptReviews.packagesFromAnswer(turn, subset); failed = false }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                }
            }, enabled = enabled && selected.isNotEmpty()) { Text(stringResource(R.string.pkg_selected, selected.size)) }
            if (failed) Text(stringResource(R.string.pkg_missing), color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun PackageLine(spec: PackageSpec) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(spec.registry.title, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        Text(spec.label.substringAfter(' '), Modifier.weight(1f), fontFamily = FontFamily.Monospace,
            style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun PackagePanel(owner: ScriptReviewOwner, desk: ScriptReviewOwner.Desk, folder: ProjectStore.Folder,
                          busy: Boolean, block: (Boolean) -> Unit, refresh: (ProjectStore.Folder) -> Unit) {
    val scope = rememberCoroutineScope()
    val packages = remember(folder) { ProjectPackages(owner.projects, folder) }
    val graph = ManualDependencyGraph
    var registry by remember { mutableStateOf(Registry.NPM) }
    var value by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf(desk.packages) }
    var info by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf("") }
    var installed by remember { mutableStateOf(emptyList<String>()) }
    var manifest by remember { mutableStateOf<List<PackageSpec>?>(null) }
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val request = remember(value, registry) { runCatching { PackageSpec.parse(registry, value) }.getOrNull() }
    LaunchedEffect(packages) {
        installed = withContext(Dispatchers.IO) { runCatching { packages.records() }.getOrDefault(emptyList()) }
        manifest = withContext(Dispatchers.IO) { runCatching { packages.requested() }.getOrNull() }
    }

    fun runStep(review: ProjectPackages.Plan?, specs: List<PackageSpec>? = null) {
        if (active != null || busy) return
        val online = review != null
        block(true)
        info = 0
        progress = ""
        val work = scope.launch(start = CoroutineStart.LAZY) {
            val job = currentCoroutineContext().job
            val allowed = { job.isActive && desk.allowed() && owner.workspace.value === desk &&
                (!online || graph.powerModeEnabled() &&
                    OnlineFeature.CONNECTED_SERVICES in graph.privacyModes.activeProfile().onlineFeatures) }
            try {
                if (!allowed()) { info = R.string.pkg_power; return@launch }
                if (review == null) {
                    plan = withContext(Dispatchers.IO) { packages.plan(specs, allowed) }
                } else if (review.downloads.isEmpty()) {
                    plan = withContext(Dispatchers.IO) {
                        packages.download(review, allowed, { progress = it })
                    }
                } else {
                    val updated = withContext(Dispatchers.IO) {
                        packages.install(review, allowed)
                        owner.projects.list().single { it.directory == folder.directory }
                    }
                    plan = null
                    value = ""
                    info = R.string.pkg_saved
                    refresh(updated)
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                info = when {
                    !allowed() -> R.string.pkg_power
                    review == null || review.downloads.isNotEmpty() -> R.string.pkg_conflict
                    else -> R.string.pkg_failed
                }
            } finally { active = null; block(false) }
        }
        active = work
        work.start()
    }

    val pending = plan
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = MaterialTheme.shapes.large) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (info != 0) Text(stringResource(info), color = if (info == R.string.pkg_saved)
                MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            if (pending == null) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Registry.entries.forEach { option ->
                        FilterChip(option == registry, { registry = option; value = ""; info = 0 },
                            label = { Text(option.title) }, enabled = !busy)
                    }
                }
                OutlinedTextField(value, { value = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true,
                    enabled = !busy, label = { Text(stringResource(R.string.pkg_name)) },
                    placeholder = { Text(registry.sample, style = mono) },
                    isError = value.isNotBlank() && request == null,
                    supportingText = { Text(stringResource(R.string.pkg_hint, registry.sample)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false))
                Button(onClick = { request?.let { runStep(null, listOf(it)) } }, enabled = !busy && request != null,
                    modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.pkg_review)) }
                val detected = manifest
                if (!detected.isNullOrEmpty()) {
                    FilledTonalButton(onClick = { runStep(null) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.pkg_manifest, detected.size))
                    }
                } else Text(stringResource(if (detected == null) R.string.pkg_formats else R.string.pkg_empty),
                    style = MaterialTheme.typography.bodySmall)
            } else {
                val fetched = pending.downloads.isNotEmpty()
                Text(stringResource(if (fetched) R.string.pkg_verified else R.string.pkg_review),
                    style = MaterialTheme.typography.titleMedium)
                if (fetched) {
                    PackageSources(pending.downloads, pending.requests)
                    Text(stringResource(R.string.pkg_trust), style = MaterialTheme.typography.bodySmall)
                } else {
                    pending.requests.forEach { PackageLine(it) }
                    Text(stringResource(R.string.pkg_privacy), style = MaterialTheme.typography.bodySmall)
                }
                if (active != null && !fetched) {
                    Text(progress, style = mono)
                    TextButton({ active?.cancel() }) { Text(stringResource(R.string.pkg_cancel)) }
                } else {
                    Button(onClick = { runStep(pending) }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(if (fetched) R.string.pkg_install else R.string.pkg_fetch))
                    }
                    TextButton({ plan = null; info = 0 }, enabled = !busy) { Text(stringResource(R.string.pkg_cancel)) }
                }
            }
        }
    }
    installed.forEach { record ->
        Text(record.substringBeforeLast(' '), style = mono, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PackageSources(downloads: List<PackageDownload>, requests: List<PackageSpec>) {
    var selected by remember(downloads) { mutableStateOf(downloads.first().spec.label) }
    val item = downloads.first { it.spec.label == selected }
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    if (downloads.size == 1) PackageLine(item.spec)
    else ProjectTabs(downloads.map { it.spec.label }, selected) { selected = it }
    val parents = downloads.filter { pkg -> pkg.dependencies.any { it.id == item.spec.id } }
    val direct = requests.any { it.id == item.spec.id }
    if (direct) Text(stringResource(R.string.pkg_direct), style = MaterialTheme.typography.labelLarge)
    if (parents.isNotEmpty()) Text(stringResource(R.string.pkg_required_by, parents.joinToString { it.spec.name }),
        style = MaterialTheme.typography.bodySmall)
    if (item.dependencies.isNotEmpty()) Text(stringResource(R.string.pkg_needs, item.dependencies.joinToString { it.label }),
        style = MaterialTheme.typography.bodySmall)
    var full by remember(item) { mutableStateOf(false) }
    val digest = item.integrity.substringAfter("sha512-")
    TextButton(onClick = { full = !full }) {
        Text((if (item.integrity.startsWith("sha512-")) "SHA-512  " else "SHA-256  ") +
            if (full) digest else digest.take(16) + "…", style = mono)
    }
    val files = item.sources + item.notices
    var path by remember(item) { mutableStateOf(files.keys.first()) }
    ProjectTabs(files.keys.toList(), path) { path = it }
    key(item, path) {
        Surface(color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium) {
            Text(files.getValue(path), Modifier.fillMaxWidth().heightIn(max = 200.dp)
                .verticalScroll(rememberScrollState()).padding(10.dp), style = mono)
        }
    }
    Text(stringResource(R.string.pkg_total, downloads.size, downloads.sumOf { it.sources.size }),
        style = MaterialTheme.typography.labelLarge)
}
