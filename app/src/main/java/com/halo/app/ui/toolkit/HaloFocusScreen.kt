package com.halo.app.ui.toolkit

import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.everyday.briefing.DayReportSettings
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.zone6.Zone6ButtonSheet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaloFocusScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val owner = remember(context) { HaloFocusOwner.get(context) }
    val journal = remember(context) { DayReportSettings.get(context) }
    val note by journal.focusNote.collectAsStateWithLifecycle()
    val session by owner.state.collectAsStateWithLifecycle()
    val messageSource = remember { ManualDependencyGraph.notificationRepository.observeRecent() }
    val messages by messageSource.collectAsStateWithLifecycle(emptyList())
    val listener by ManualDependencyGraph.notificationBridge.state.collectAsStateWithLifecycle()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val systemAccess = remember(lifecycle, context) {
        Build.VERSION.SDK_INT >= 29 && context.getSystemService(NotificationManager::class.java)
            ?.isNotificationPolicyAccessGranted == true
    }
    val durations = remember(context) { context.getSharedPreferences("halo_timer_defaults", 0) }
    var pairs by remember(durations) { mutableStateOf(focusPairs(durations.getString("pairs", null))) }
    var minutes by rememberSaveable { mutableIntStateOf(durations.getInt("work", 25).coerceIn(1, 120)) }
    var quiet by rememberSaveable { mutableStateOf(false) }
    var restMinutes by rememberSaveable { mutableIntStateOf(durations.getInt("rest", 5).coerceIn(1, 120)) }
    var edit by remember { mutableStateOf(false) }
    var editBlocks by remember { mutableStateOf(false) }
    var finish by remember(session?.version) { mutableStateOf(false) }
    var reflection by remember(session?.version) { mutableStateOf("") }
    var takeBreak by remember(session?.version) { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var left by remember(session?.version) { mutableLongStateOf(session?.left() ?: 0L) }
    val scope = rememberCoroutineScope()
    fun safely(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = false
        scope.launch {
            try { operation() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { error = true }
            finally { busy = false }
        }
    }
    LaunchedEffect(session?.version) {
        if (session != null) {
            edit = false
            editBlocks = false
        }
        val active = owner.current()?.takeIf { it.version == session?.version } ?: return@LaunchedEffect
        while (true) {
            left = active.left()
            if (left == 0L) {
                runCatching { owner.end(active.version, onlyExpired = true) }
                break
            }
            delay((left - 1L) % 1_000L + 1L)
        }
    }
    val active = session
    val primary = stringResource(when {
        active == null -> R.string.halo_focus_start
        active.rest -> R.string.halo11_focus_end_rest
        else -> R.string.halo_focus_end
    })
    val primaryAction = {
        safely {
            if (active == null) owner.start(minutes, quiet && systemAccess)
            else check(owner.end(active.version))
        }
    }
    val showFinish = {
        reflection = ""
        takeBreak = false
        finish = true
    }
    val edition = stringResource(R.string.halo_focus_options)
    val help = stringResource(R.string.halo_focus_help)
    BindShellPageActions(ShellPageOwner("focus", sourceIdentity = active?.version,
        canonicalSourceVersion = active?.version, helpDescription = help,
        statusLabel = if (active?.rest == true) stringResource(R.string.halo11_focus_rest)
            else if (active != null) stringResource(R.string.halo_focus_title) else null,
        guidanceBlocked = edit || editBlocks || finish || busy),
        listOf(ShellPageAction("page.focus.run", primary, if (active == null) HaloGlyph.PLAY else HaloGlyph.STOP, !busy, primaryAction),
            ShellPageAction("page.focus.appearance", edition, HaloGlyph.SETTINGS, active == null) { edit = true },
            ShellPageAction("page.focus.back", stringResource(R.string.sheets_back), HaloGlyph.PREVIOUS, !busy, onBack)))
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item {
            TimerHeading(R.drawable.ic_workspace_focus, stringResource(R.string.halo_focus_title), help)
        }
        item {
            HaloInstrumentBar("focus", mapOf(
                "focus.timer" to HaloInstrumentAction(primaryAction, !busy, selected = active != null),
                "focus.blocks" to HaloInstrumentAction({ editBlocks = true }, !busy && active == null),
                "focus.quiet" to HaloInstrumentAction({ edit = true }, !busy && active == null, selected = active?.quietApplied ?: (quiet && systemAccess)),
                "focus.done" to HaloInstrumentAction(showFinish, !busy && active?.rest == false),
            ), primary = "focus.timer")
        }
        item {
            FocusClock(active?.durationMinutes ?: minutes, if (active == null) minutes * 60_000L else left,
                active?.rest == true, deadline = active?.deadlineElapsed)
            Spacer(Modifier.height(8.dp))
            if (active == null) {
                DurationPresets(minutes, listOf(5, 15, 25, 45, 60), !busy, { minutes = it }, { editBlocks = true })
            }
            if (active == null && quiet && systemAccess) {
                Text(stringResource(R.string.halo_focus_quiet), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(4.dp))
            TimerAction(primary, active != null, !busy, primaryAction)
            if (active?.rest == false) OutlinedButton(showFinish, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.timer_finish_options))
            }
            if (error) Text(stringResource(R.string.dailytool_timer_failed), color = MaterialTheme.colorScheme.error)
        }
        if (active == null) item {
            OutlinedButton({
                safely { owner.start(restMinutes, quiet = false, rest = true) }
            }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.halo11_focus_start_rest, restMinutes))
            }
            TextButton({ edit = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(edition) }
        } else if (!active.rest) {
            item {
                Text(stringResource(R.string.halo_focus_messages), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(if (active.quietApplied) R.string.halo_focus_quiet_active
                    else if (active.quietRequested) R.string.halo_focus_quiet_requested
                    else R.string.halo_focus_quiet_inactive))
                if (listener != com.halo.app.notification.NotificationListenerState.Connected) {
                    TextButton({ onOpen("notification_settings") }) { Text(stringResource(R.string.halo_focus_message_access)) }
                }
            }
            items(messages.filter { it.postedAt.toEpochMilli() >= active.startedAt && it.category == "msg" }.take(30),
                key = { it.key }) { message ->
                ListItem(headlineContent = { Text(message.content.title ?: message.appLabel.orEmpty()) },
                    supportingContent = { Text(message.appLabel.orEmpty()) })
            }
        }
        note?.let { kept ->
            item(key = "focus-note") {
                ListItem(headlineContent = { Text(kept.text) }, supportingContent = { Text(stringResource(R.string.halo11_focus_kept)) },
                    trailingContent = { TextButton({
                        safely { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { journal.removeFocusNote(kept.sessionId) } }
                    }, enabled = !busy) { Text(stringResource(R.string.halo11_focus_remove)) } })
            }
        }
    }
    if (edit && active == null) Zone6ButtonSheet(edition, { edit = false }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.halo_focus_quiet_help))
            if (systemAccess) Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .toggleable(quiet, role = Role.Switch, onValueChange = { quiet = it }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.halo_focus_quiet), Modifier.weight(1f))
                Switch(quiet, onCheckedChange = null)
            } else if (Build.VERSION.SDK_INT >= 29) OutlinedButton({
                runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                    .onFailure { error = true }
            }) { Text(stringResource(R.string.halo_focus_access)) }
        }
    }
    if (editBlocks && active == null) Zone6ButtonSheet(stringResource(R.string.dailytool_times), { editBlocks = false }) {
        FocusDurations(minutes, restMinutes, onDismiss = { editBlocks = false }, pairs = pairs) { work, rest ->
            pairs = recentFocusPairs(pairs, work, rest)
            durations.edit().putInt("work", work).putInt("rest", rest)
                .putString("pairs", pairs.joinToString(",") { "${it.first}/${it.second}" }).apply()
            minutes = work
            restMinutes = rest
            editBlocks = false
        }
    }
    if (finish && active?.rest == false) AlertDialog(
        onDismissRequest = { finish = false },
        title = { Text(stringResource(R.string.halo11_focus_done)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.halo11_focus_keep_hint))
            OutlinedTextField(reflection, {
                reflection = it.filterNot(Char::isISOControl).take(240)
            }, label = { Text(stringResource(R.string.halo11_focus_done)) }, singleLine = true)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(takeBreak, role = Role.Checkbox, onValueChange = { takeBreak = it }),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Checkbox(takeBreak, onCheckedChange = null)
                Text(stringResource(R.string.halo11_focus_start_rest, restMinutes))
            }
        } },
        confirmButton = { TextButton({
            finish = false
            val requestedBreak = takeBreak
            safely {
                check(owner.end(active.version, note = reflection.ifBlank { null }))
                if (requestedBreak) owner.start(restMinutes, quiet = false, rest = true)
            }
        }, enabled = !busy) { Text(stringResource(R.string.halo11_focus_finish)) } },
        dismissButton = { TextButton({ finish = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FocusDurations(work: Int, rest: Int, onDismiss: () -> Unit,
    pairs: List<Pair<Int, Int>> = emptyList(), onApply: (Int, Int) -> Unit) {
    var focusText by rememberSaveable(work) { mutableStateOf(work.toString()) }
    var restText by rememberSaveable(rest) { mutableStateOf(rest.toString()) }
    val focusValue = focusText.toIntOrNull()?.takeIf { it in 1..120 }
    val restValue = restText.toIntOrNull()?.takeIf { it in 1..120 }
    Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (pairs.isNotEmpty()) {
            Text(stringResource(R.string.timer_work_break), style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pairs.forEach { (focus, pause) ->
                    FilterChip(selected = focusValue == focus && restValue == pause,
                        onClick = {
                            focusText = focus.toString()
                            restText = pause.toString()
                        },
                        label = { Text(stringResource(R.string.timer_pair, focus, pause)) })
                }
            }
        }
        TimerMinuteField(stringResource(R.string.dailytool_work), focusText, { focusText = it }, next = true)
        TimerMinuteField(stringResource(R.string.dailytool_rest), restText, { restText = it })
        Text(stringResource(R.string.dailytool_range), style = MaterialTheme.typography.bodyMedium,
            color = if (focusValue == null || restValue == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
            Button(onClick = { if (focusValue != null && restValue != null) onApply(focusValue, restValue) },
                enabled = focusValue != null && restValue != null) { Text(stringResource(R.string.dailytool_apply)) }
        }
    }
}

private val defaultFocusPairs = listOf(15 to 3, 25 to 5, 50 to 10)

internal fun focusPairs(saved: String?): List<Pair<Int, Int>> {
    val parsed = saved.orEmpty().split(',').mapNotNull { item ->
        val fields = item.split('/')
        if (fields.size != 2) return@mapNotNull null
        val work = fields.first().toIntOrNull()?.takeIf { it in 1..120 } ?: return@mapNotNull null
        val rest = fields.last().toIntOrNull()?.takeIf { it in 1..120 } ?: return@mapNotNull null
        work to rest
    }
    return (parsed + defaultFocusPairs).distinct().take(4)
}

internal fun recentFocusPairs(pairs: List<Pair<Int, Int>>, work: Int, rest: Int): List<Pair<Int, Int>> {
    require(work in 1..120 && rest in 1..120)
    return (listOf(work to rest) + pairs).distinct().take(4)
}
