package com.halo.app.ui.screens.devices

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.workspace.WorkspaceContinueButton
import com.halo.sdk.runtime.wearables.media.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Exact selected device files become ordinary Library files and use its existing actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceFilesPanel(deviceId: String, ready: Boolean,
    battery: com.halo.drivers.heycyan.protocol.BatteryState? = null, onOriginalReviewed: (() -> Unit)? = null) {
    val capture = Graph.hostGraph.captureCoordinator
    val owner = capture?.files
    val review = onOriginalReviewed != null
    val state by (owner?.state ?: remember { MutableStateFlow(DeviceMediaState()) }).collectAsStateWithLifecycle()
    val local = state.takeIf { it.deviceId == deviceId } ?: remember(deviceId) { DeviceMediaState() }
    val context = LocalContext.current
    val wifiState by (Graph.hostGraph.captureCoordinator?.fileWifiState ?: remember {
        MutableStateFlow(com.halo.drivers.heycyan.wifi.WifiConnectionState.DISCONNECTED)
    }).collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var selected by remember(deviceId, local.sourceVersion) { mutableStateOf(emptySet<String>()) }
    var page by remember(deviceId, local.sourceVersion) { mutableIntStateOf(0) }
    var kind by rememberSaveable(deviceId, review) { mutableStateOf(if (review) "PHOTO" else "ALL") }
    var query by rememberSaveable(deviceId) { mutableStateOf("") }
    var permissionDenied by remember(deviceId) { mutableStateOf(false) }
    var failed by remember(deviceId) { mutableStateOf(false) }
    var wifiDisabled by remember(deviceId) { mutableStateOf(false) }
    val wifiSettings = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) {
        wifiDisabled = context.getSystemService(android.net.wifi.WifiManager::class.java)?.isWifiEnabled != true
    }
    fun run(block: suspend () -> Unit) {
        failed = false
        wifiDisabled = false
        scope.launch { try { block() } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                wifiDisabled = error is com.halo.app.capture.HeyCyanWifiDisabledException
                failed = !wifiDisabled
            } }
    }
    val wifiPermission = if (android.os.Build.VERSION.SDK_INT >= 33) android.Manifest.permission.NEARBY_WIFI_DEVICES
        else android.Manifest.permission.ACCESS_FINE_LOCATION
    val permission = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted && ready && !state.busy) run { owner?.refresh(deviceId) }
    }
    var chargeWarning by remember(deviceId, ready) { mutableStateOf(false) }
    fun browse() {
        if (!ready || state.busy) return
        permissionDenied = false
        if (context.checkSelfPermission(wifiPermission) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            run { owner?.refresh(deviceId) }
        else permission.launch(wifiPermission)
    }
    if (chargeWarning && ready) AlertDialog(
        onDismissRequest = { chargeWarning = false },
        title = { Text(stringResource(R.string.cyan_battery)) },
        text = { Text(stringResource(R.string.cyan_charge)) },
        confirmButton = { TextButton({ chargeWarning = false; browse() }, enabled = !state.busy) {
            Text(stringResource(R.string.cyan_continue))
        } },
        dismissButton = { TextButton({ chargeWarning = false }) { Text(stringResource(android.R.string.cancel)) } })
    var batchReview by remember(deviceId, local.sourceVersion, ready) { mutableStateOf<Set<String>?>(null) }
    batchReview?.let { tokens ->
        val names = local.files.filter { it.token in tokens }.map { it.file.name }
        AlertDialog(onDismissRequest = { batchReview = null },
            title = { Text(stringResource(R.string.device_files_import, names.size)) },
            text = { Column(Modifier.heightIn(max = 300.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                names.forEach { Text(it, modifier = Modifier.padding(vertical = 4.dp)) }
                if (battery.needsCharge()) Text(stringResource(R.string.cyan_charge), color = MaterialTheme.colorScheme.error)
            } },
            confirmButton = { Button({
                val version = local.sourceVersion
                batchReview = null
                run { owner?.importSelected(deviceId, version, tokens) }
            }, enabled = ready && !state.busy && names.size == tokens.size) { Text(stringResource(R.string.device_files_import, names.size)) } },
            dismissButton = { TextButton({ batchReview = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
    val files = remember(local.files, kind, query) {
        local.matchingFiles(kind, query)
    }
    val pages = maxOf(1, (files.size + 24) / 25)
    val visible = files.drop(page.coerceAtMost(pages - 1) * 25).take(25)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(if (review) R.string.a2_original_title else R.string.device_files_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(if (review) R.string.a2_original_help else R.string.device_files_help), style = MaterialTheme.typography.bodySmall)
        if (state.deviceId == deviceId && !local.busy && wifiState == com.halo.drivers.heycyan.wifi.WifiConnectionState.CONNECTED)
            Text(stringResource(R.string.a2_wifi_ready), style = MaterialTheme.typography.bodySmall)
        if (wifiDisabled) {
            Text(stringResource(R.string.a2_wifi_disabled))
            OutlinedButton(onClick = { wifiSettings.launch(android.content.Intent(
                if (android.os.Build.VERSION.SDK_INT >= 29) android.provider.Settings.Panel.ACTION_WIFI
                else android.provider.Settings.ACTION_WIFI_SETTINGS)) }) { Text(stringResource(R.string.a2_wifi_settings)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { if (battery.needsCharge()) chargeWarning = true else browse() }, enabled = ready && owner != null && !state.busy,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.device_files_browse)) }
            if (!review) TextButton(onClick = { com.halo.app.ui.shell.HaloScreenLauncher.dispatch(context, "notebook") },
                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.device_files_library)) }
        }
        if (permissionDenied) Text(stringResource(R.string.beta_device_permission), color = MaterialTheme.colorScheme.error)
        if (local.busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(stringResource(when (local.phase) {
                "CONNECTING" -> R.string.device_files_connecting
                "LISTING" -> R.string.device_files_listing
                "SAVING" -> R.string.device_files_saving
                "CANCELLING" -> R.string.device_files_cancelling
                else -> R.string.device_files_downloading
            }))
            if (local.currentItem > 0) Text(stringResource(R.string.device_files_progress, local.currentItem, local.totalItems,
                android.text.format.Formatter.formatShortFileSize(context, local.bytesReceived)))
            OutlinedButton(onClick = { local.operationId?.let { owner?.cancel(deviceId, it) } },
                enabled = local.phase != "CANCELLING", modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.device_files_cancel)) }
        }
        if (!wifiDisabled && (failed || local.phase == "FAILED")) Text(stringResource(R.string.device_files_failed), color = MaterialTheme.colorScheme.error)
        if (local.phase == "CANCELLED") Text(stringResource(R.string.device_files_cancelled))
        if (local.phase == "PARTIAL") Text(stringResource(R.string.device_files_partial, local.failures), color = MaterialTheme.colorScheme.error)
        local.failedFiles.forEach { Text(it.name, color = MaterialTheme.colorScheme.error) }
        if (local.phase == "COMPLETED") Text(stringResource(R.string.device_files_complete, local.saved.size))
        if (local.files.isNotEmpty()) {
            OutlinedTextField(query, { query = it.take(255); page = 0 }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(stringResource(R.string.beta_device_search)) })
            if (!review) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("ALL" to R.string.device_files_all, "PHOTO" to R.string.device_files_photos,
                    "VIDEO" to R.string.device_files_videos, "AUDIO" to R.string.device_files_audio, "UNKNOWN" to R.string.device_files_other).forEach { (value, label) ->
                    FilterChip(selected = kind == value, onClick = { kind = value; page = 0 }, label = { Text(stringResource(label)) })
                }
            }
            if (files.isEmpty()) Text(stringResource(R.string.beta_device_no_matches))
            if (!review && files.isNotEmpty()) {
                val batch = files.filter { (it.file.size ?: 0L) <= DeviceMediaManager.MAX_FILE_BYTES }
                    .take(DeviceMediaManager.MAX_SELECTION).map { it.token }.toSet()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ selected = batch }, enabled = ready && !state.busy && batch.isNotEmpty()) {
                        Text(stringResource(R.string.cyan_batch, batch.size))
                    }
                    if (selected.isNotEmpty()) TextButton({ selected = emptySet() }, enabled = !state.busy) {
                        Text(stringResource(R.string.cyan_clear))
                    }
                }
            }
            visible.forEach { row ->
                val fileSize = row.file.size
                val sizeLimit = if (review) com.halo.sdk.runtime.multimodal.ImageInputLimits().maxSourceBytes.toLong() else DeviceMediaManager.MAX_FILE_BYTES
                val selectable = fileSize == null || fileSize <= sizeLimit
                val checked = row.token in selected
                val enabled = ready && !state.busy && selectable && (review || checked || selected.size < DeviceMediaManager.MAX_SELECTION)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(value = checked, enabled = enabled,
                    role = Role.Checkbox, onValueChange = { add ->
                        selected = if (!add) selected - row.token else if (review) setOf(row.token) else selected + row.token
                    }), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
                    Column(Modifier.weight(1f)) {
                        Text(row.file.name, maxLines = 2)
                        Text(row.file.size?.let { android.text.format.Formatter.formatShortFileSize(context, it) }
                            ?: stringResource(R.string.device_files_unknown_size), style = MaterialTheme.typography.bodySmall)
                        if (!selectable) Text(stringResource(R.string.device_files_too_large), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
            if (pages > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { page-- }, enabled = page > 0) { Text(stringResource(R.string.device_files_previous)) }
                Text("${page.coerceAtMost(pages - 1) + 1} / $pages", Modifier.padding(top = 12.dp))
                TextButton(onClick = { page++ }, enabled = page < pages - 1) { Text(stringResource(R.string.device_files_next)) }
            }
            Button(onClick = { val tokens = selected; val version = local.sourceVersion
                run {
                    if (onOriginalReviewed != null) {
                        requireNotNull(capture).reviewOriginalPhoto(deviceId, version, tokens.single())
                        onOriginalReviewed()
                    } else if (tokens.size > 1 || battery.needsCharge()) batchReview = tokens
                    else owner?.importSelected(deviceId, version, tokens)
                } },
                enabled = selected.isNotEmpty() && !state.busy && ready, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (review) stringResource(R.string.a2_original_review) else stringResource(R.string.device_files_import, selected.size))
            }
            if (!review) Text(stringResource(R.string.device_files_limits), style = MaterialTheme.typography.bodySmall)
        } else if (local.phase == "READY") Text(stringResource(R.string.device_files_empty))
        if (local.saved.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.device_files_saved), style = MaterialTheme.typography.titleSmall)
            local.saved.forEach { saved ->
                Text(saved.name)
                if (saved.inTrash) Text(stringResource(R.string.device_files_in_trash))
                else key(saved.objectId, saved.sourceVersion) {
                    WorkspaceContinueButton(saved.objectId, saved.sourceVersion, enabled = !local.busy)
                    if (android.os.Build.VERSION.SDK_INT >= 29 && saved.mimeType in com.halo.app.capture.galleryTypes)
                        GlassesGalleryButton(saved, !local.busy)
                }
                if (saved.mimeType == "application/octet-stream") Text(stringResource(R.string.device_files_original), style = MaterialTheme.typography.bodySmall)
            }
        }
        Text(stringResource(R.string.device_files_local_only), style = MaterialTheme.typography.bodySmall)
    }
}

/** Shared prompt also serves file operations started by the assistant from another screen. */
@Composable
fun HeyCyanWifiPeerDialog() {
    val capture = Graph.hostGraph.captureCoordinator ?: return
    val peers by capture.wifiPeerSelection.collectAsStateWithLifecycle()
    val operation by capture.files.state.collectAsStateWithLifecycle()
    val deviceId = peers.deviceId ?: return
    if (operation.deviceId != deviceId || !operation.busy) return
    fun cancelSelection() { operation.operationId?.let { capture.files.cancel(deviceId, it) } }
    AlertDialog(onDismissRequest = { cancelSelection() },
        title = { Text(stringResource(R.string.a2_wifi_choose)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.a2_wifi_choose_help))
            if (peers.peers.isEmpty()) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(stringResource(R.string.a2_wifi_searching)) }
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                peers.peers.forEach { peer -> key(peer.address) { TextButton(onClick = { capture.selectWifiPeer(deviceId, peer.address) },
                    modifier = Modifier.fillMaxWidth()) {
                    Column {
                        Text(peer.name)
                        if (peer.advertisesDevice(deviceId)) Text(stringResource(R.string.a2_peer_match), style = MaterialTheme.typography.labelMedium)
                        Text(peer.address, style = MaterialTheme.typography.bodySmall)
                    }
                } } }
            }
        } }, confirmButton = {}, dismissButton = { TextButton(onClick = { cancelSelection() }) { Text(stringResource(R.string.device_files_cancel)) } })
}
