package com.halo.app.ui.everyday

import android.Manifest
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.halo.app.R
import com.halo.app.everyday.organizer.android.*
import com.halo.app.language.uiText
import com.halo.app.ui.planner.v13.Busy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.*

@Composable
internal fun PlannerBusyTimes(day: LocalDate, zone: ZoneId, refresh: Int, onSetup: () -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var rows by remember(day, zone, refresh) { mutableStateOf<List<Busy>>(emptyList()) }
    var unavailable by remember(day, zone, refresh) { mutableStateOf(false) }
    LaunchedEffect(lifecycle, day, zone, refresh) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            try {
                while (PlannerCalendarSync.enabled(context)) {
                    try {
                        rows = PlannerCalendarSync.read(context, day, 1, zone).orEmpty()
                        unavailable = false
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { rows = emptyList(); unavailable = true }
                    delay(60_000)
                }
            } finally { rows = emptyList() }
        }
    }
    if (unavailable) TextButton(onSetup) { Text(stringResource(R.string.plan_unavailable)) }
    if (rows.isNotEmpty()) {
        var expanded by remember(day) { mutableStateOf(false) }
        Surface(onClick = { expanded = !expanded }, shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp)) {
                Text(stringResource(R.string.plan_busy) + " · " + rows.size, style = MaterialTheme.typography.labelLarge)
                val visible = if (expanded) rows else rows.take(3)
                Text(visible.joinToString("   ") {
                    val end = if (it.end.toLocalDate() != day) "24:00" else it.end.toLocalTime().toString().take(5)
                    it.start.toLocalTime().toString().take(5) + "–" + end
                } + if (visible.size < rows.size) " …" else "", style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun PlannerSetup(access: OrganizerPermissionAccess, status: OrganizerAccess, allowAlerts: () -> Unit,
    settings: (android.content.Intent) -> Unit, error: Boolean, changed: () -> Unit, close: () -> Unit) {
    val context = LocalContext.current
    var sync by remember { mutableStateOf(PlannerCalendarSync.enabled(context)) }
    var denied by remember { mutableStateOf(false) }
    fun setSync(value: Boolean) {
        PlannerCalendarSync.set(context, value)
        sync = PlannerCalendarSync.enabled(context)
        changed()
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        setSync(granted)
    }
    EverydaySheet(close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.plan_setup), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.plan_owned))
            Text(stringResource(if (!status.notifications) R.string.plan_blocked else if (status.exact) R.string.plan_exact else R.string.plan_late),
                color = if (status.notifications && status.exact) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            if (!status.notifications) Button(allowAlerts) { Text(uiText("Allow notifications")) }
            if (!status.exact) OutlinedButton({ settings(access.exactIntent()) }) { Text(uiText("Allow exact alarms")) }
            if (status.notifications) {
                for (alarm in listOf(true, false)) {
                    val allowed = if (alarm) status.alarmChannel else status.reminderChannel
                    OutlinedButton({ settings(access.channelIntent(alarm)) }, Modifier.fillMaxWidth()) {
                        Text(stringResource(if (alarm) R.string.organizer_alarm_channel else R.string.organizer_reminder_channel) +
                            if (allowed) "" else " · " + stringResource(R.string.plan_blocked),
                            color = if (allowed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                }
            }
            TextButton({ settings(access.notificationIntent()) }) { Text(uiText("Open notification settings")) }
            if (!status.fullScreen) TextButton({ settings(access.fullScreenIntent()) }) { Text(uiText("Full-screen alarm settings")) }
            HorizontalDivider()
            EverydayToggle(stringResource(R.string.plan_sync), sync, true) { on ->
                denied = false
                if (on && !PhoneCalendarAgenda.permitted(context)) request.launch(Manifest.permission.READ_CALENDAR)
                else setSync(on)
            }
            Text(stringResource(R.string.plan_scope), style = MaterialTheme.typography.bodySmall)
            if (denied || sync && !PhoneCalendarAgenda.permitted(context)) TextButton({
                settings(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:${context.packageName}")))
            }) { Text(stringResource(R.string.plan_unavailable)) }
            if (error) EverydayMessage("Android could not open that settings page. Open Halo permissions in system settings.", true)
            HorizontalDivider()
            Text(stringResource(R.string.plan_voice), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.plan_example))
            Button(close, Modifier.fillMaxWidth()) { Text(stringResource(android.R.string.ok)) }
        }
    }
}
