package com.halo.app.wearables

import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.screens.devices.DeviceFilesPanel
import com.halo.drivers.heycyan.protocol.BatteryState
import com.halo.sdk.runtime.wearables.*

@Composable
internal fun NativeFileControls(driver: NativeWearableDriver, state: NativeSnapshot,
    enabled: Boolean, current: NativeFileWindow?) {
    val context = LocalContext.current
    val error by NativeFileWindow.failure.collectAsStateWithLifecycle()
    var issue by remember(driver) { mutableIntStateOf(0) }
    var review by remember(driver, enabled, current) { mutableStateOf<Pair<Long, String>?>(null) }
    val access = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        issue = if (it.values.all { ok -> ok }) R.string.gl_permission_ready else R.string.gl_permission_missing
    }
    val window = current?.takeIf { it.driver === driver }
    if (window == null) {
        OutlinedButton(onClick = {
            issue = 0
            NativeFileWindow.failure.value = null
            val permissions = glassesWifiPermissions()
            val revision = runCatching { Graph.kidsPreferences.adultActionRevision() }.getOrNull()
            when {
                revision == null || !Graph.glassesExportAllowed() -> issue = R.string.gl_restricted
                driver.family == NativeFamily.EYEVUE && Build.VERSION.SDK_INT < 29 &&
                    runCatching { EyeLiveProfile.from(state.model.orEmpty()).p2p }.getOrNull() != true ->
                    issue = R.string.gl_requires_q
                permissions.any { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED } -> access.launch(permissions)
                else -> review = revision to state.sourceVersion
            }
        }, enabled = enabled && current == null, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.device_files_browse))
        }
        if (issue != 0 || error == driver.deviceId) Text(stringResource(if (issue != 0) issue else R.string.gl_link_error),
            color = if (issue == R.string.gl_permission_ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        review?.let { (revision, version) ->
            AlertDialog(onDismissRequest = { review = null }, title = { Text(stringResource(R.string.device_files_title)) },
                text = { Text(stringResource(if (driver.family == NativeFamily.EYEVUE)
                    R.string.gl_eye_files else R.string.gl_tune_files), Modifier.verticalScroll(rememberScrollState())) },
                confirmButton = { Button({
                    review = null
                    try { NativeFileWindow.open(context, driver, revision, version) }
                    catch (_: Exception) { issue = R.string.gl_changed }
                }) { Text(stringResource(R.string.device_files_browse)) } },
                dismissButton = { TextButton({ review = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
        return
    }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(window, lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_START -> window.show()
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> window.leave()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); window.leave() }
    }
    val online by window.online.collectAsStateWithLifecycle()
    val phase by window.phase.collectAsStateWithLifecycle()
    val direct by window.direct.collectAsStateWithLifecycle()
    val files by window.files.state.collectAsStateWithLifecycle()
    HorizontalDivider()
    if (!online) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(stringResource(phase))
        direct?.let { link ->
            val choice by link.peerSelection.collectAsStateWithLifecycle()
            choice.peers.forEach { peer ->
                TextButton({ link.selectPeer(driver.deviceId, peer.address) }, Modifier.fillMaxWidth()) {
                    Text(peer.name + " · " + peer.address.takeLast(5))
                }
            }
        }
    }
    OutlinedButton({ window.close() }, enabled = !online || !files.busy,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(if (online) R.string.gl_end_files else android.R.string.cancel))
    }
    if (online) {
        val battery = remember(state.batteryPercent, state.charging) {
            state.batteryPercent?.let { BatteryState(it, state.charging == true) }
        }
        DeviceFilesPanel(driver.deviceId, enabled, battery, native = window.files)
    }
    HorizontalDivider()
}
