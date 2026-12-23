package com.halo.app.ui.screens.devices

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.halo.app.R
import com.halo.drivers.heycyan.capability.GlassesPreferences
import com.halo.drivers.heycyan.capability.GlassesSetting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private data class EditSetting(val key: GlassesSetting, val label: String, val current: Int,
    val range: IntRange? = null)

@Composable
internal fun GlassesPreferencesPanel(id: String, enabled: Boolean,
    read: suspend () -> GlassesPreferences?,
    change: suspend (GlassesPreferences, GlassesSetting, Int) -> Boolean) {
    var busy by remember(id) { mutableStateOf(false) }
    var data by remember(id) { mutableStateOf<GlassesPreferences?>(null) }
    var edit by remember(id) { mutableStateOf<EditSetting?>(null) }
    var status by remember(id) { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(enabled) { if (!enabled) { edit = null; data = null; status = 0 } }
    fun request(pending: EditSetting? = null, target: Int = 0) {
        if (busy || !enabled) return
        val seen = data
        busy = true
        edit = null
        data = null
        status = 0
        scope.launch {
            try {
                if (pending != null) {
                    status = if (change(requireNotNull(seen), pending.key, target))
                        R.string.cyan_verified else R.string.cyan_unconfirmed
                } else {
                    val updated = read()
                    if (updated?.voiceEnabled == null && updated?.wearEnabled == null &&
                        updated?.volume == null && updated?.modelCode == null) status = R.string.cyan_missing
                    else data = updated
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { status = if (pending == null) R.string.cyan_missing else R.string.cyan_unconfirmed }
            finally { busy = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ request() }, enabled = enabled && !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(stringResource(R.string.cyan_settings))
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (status != 0) Text(stringResource(status), color = if (status == R.string.cyan_verified)
            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        val seen = data
        if (seen != null && enabled && !busy) {
            Text(stringResource(R.string.cyan_settings_help), style = MaterialTheme.typography.bodySmall)
            seen.modelCode?.let { code ->
                Text(stringResource(R.string.cyan_model, code, stringResource(
                    if (seen.translationSupported == true) R.string.cyan_yes else R.string.cyan_no)),
                    style = MaterialTheme.typography.labelMedium)
            }
            @Composable fun field(key: GlassesSetting, label: Int, value: Int, limits: IntRange? = null) {
                val name = stringResource(label)
                TextButton({ edit = EditSetting(key, name, value, limits) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(name, Modifier.weight(1f))
                    Text(if (limits != null) "$value / ${limits.last}" else
                        stringResource(if (value == 1) R.string.cyan_on else R.string.cyan_off))
                }
            }
            seen.voiceEnabled?.let { field(GlassesSetting.VOICE_WAKE, R.string.cyan_wake, if (it) 1 else 0) }
            seen.wearEnabled?.let { field(GlassesSetting.WEAR, R.string.cyan_wear, if (it) 1 else 0) }
            if (seen.adjustable) seen.volume?.let { levels ->
                if (levels.musicRange?.let { it.last > it.first } == true)
                    field(GlassesSetting.MUSIC, R.string.cyan_music, levels.musicCurrent, levels.musicRange)
                if (levels.callRange?.let { it.last > it.first } == true)
                    field(GlassesSetting.CALL, R.string.cyan_calls, levels.callCurrent, levels.callRange)
                if (levels.systemRange?.let { it.last > it.first } == true)
                    field(GlassesSetting.SYSTEM, R.string.cyan_system, levels.systemCurrent, levels.systemRange)
            }
            if (seen.wearEnabled == null && seen.voiceEnabled == null && !seen.adjustable)
                Text(stringResource(R.string.cyan_missing))
        }
    }
    edit?.takeIf { enabled }?.let { item ->
        val limits = item.range
        var target by remember(item) { mutableIntStateOf(if (limits == null) 1 - item.current else item.current) }
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(item.label) },
            text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (limits != null) {
                    Text("${item.current} → $target", style = MaterialTheme.typography.headlineSmall)
                    Slider(target.toFloat(), { target = it.roundToInt() },
                        valueRange = limits.first.toFloat()..limits.last.toFloat(), steps = limits.last - limits.first - 1,
                        modifier = Modifier.semantics { contentDescription = item.label })
                    Text(stringResource(R.string.cyan_volume_review))
                } else {
                    Text(stringResource(if (target == 1) R.string.cyan_on else R.string.cyan_off),
                        style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(if (item.key == GlassesSetting.VOICE_WAKE) R.string.cyan_wake_review else R.string.cyan_wear_review))
                }
            } },
            confirmButton = { Button({ if (edit == item) request(item, target) },
                enabled = !busy && target != item.current) { Text(stringResource(R.string.cyan_apply)) } },
            dismissButton = { TextButton({ edit = null }) { Text(stringResource(android.R.string.cancel)) } })
    }
}
