package com.halo.app.ui.screens.devices

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.sdk.runtime.wearables.media.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AutoCopyDialog(state: DeviceMediaState, linked: Boolean, low: Boolean, denied: Boolean,
    dismiss: () -> Unit, start: (DeviceMediaWatch) -> Unit) {
    var types by remember(state.sourceVersion) { mutableStateOf(setOf("PHOTO")) }
    var minutes by remember(state.sourceVersion) { mutableIntStateOf(30) }
    var limit by remember(state.sourceVersion) { mutableIntStateOf(DeviceMediaManager.MAX_SELECTION) }
    var maxMiB by remember(state.sourceVersion) { mutableIntStateOf(256) }
    var finish by remember(state.sourceVersion) { mutableStateOf(false) }
    var existing by remember(state.sourceVersion) { mutableStateOf(false) }
    val matches = state.files.count { it.file.kind in types && (it.file.size ?: 0L) <= maxMiB * 1024L * 1024L }
    AlertDialog(onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.gl_auto)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.gl_auto_help), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.gl_duration), style = MaterialTheme.typography.titleSmall)
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 15, 30).forEach { duration ->
                        FilterChip(minutes == duration, { minutes = duration },
                            label = { Text(stringResource(R.string.gl_minutes, duration)) })
                    }
                }
                Text(stringResource(R.string.gl_limit), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 4, 8, DeviceMediaManager.MAX_SELECTION).forEach { n ->
                        FilterChip(limit == n, { limit = n }, label = { Text(n.toString()) })
                    }
                }
                Text(stringResource(R.string.gl_file_size), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(10, 50, 256).forEach { size ->
                        FilterChip(maxMiB == size, { maxMiB = size }, label = { Text(stringResource(R.string.gl_mib, size)) })
                    }
                }
                listOf("PHOTO" to R.string.device_files_photos, "VIDEO" to R.string.device_files_videos,
                    "AUDIO" to R.string.device_files_audio).forEach { (type, label) ->
                    val checked = type in types
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Checkbox,
                        onValueChange = { types = if (it) types + type else types - type }),
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked, null)
                        Text(stringResource(label), Modifier.padding(start = 12.dp))
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(existing, role = Role.Switch,
                    onValueChange = { existing = it }), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.gl_existing, matches), Modifier.weight(1f).padding(end = 8.dp))
                    Switch(existing, null)
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(finish, role = Role.Switch,
                    onValueChange = { finish = it }), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.gl_burst), Modifier.weight(1f).padding(end = 8.dp))
                    Switch(finish, null)
                }
                val warning = when {
                    !linked -> R.string.gl_browse_again
                    low -> R.string.cyan_charge
                    denied -> R.string.gl_sync_failed
                    else -> 0
                }
                if (warning != 0) Text(stringResource(warning), color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            Button(onClick = { start(DeviceMediaWatch(requireNotNull(state.deviceId), state.sourceVersion, types, existing, minutes, limit, maxMiB, finish)) },
                enabled = linked && !low && types.isNotEmpty() && state.phase == "READY") {
                Text(stringResource(R.string.gl_begin_sync))
            }
        }, dismissButton = { TextButton(dismiss) { Text(stringResource(android.R.string.cancel)) } })
}
