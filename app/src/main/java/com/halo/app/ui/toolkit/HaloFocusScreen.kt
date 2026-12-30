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
    val drafts: FocusDrafts = androidx.lifecycle.viewmodel.compose.viewModel()
    val family by ManualDependencyGraph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val pause by ManualDependencyGraph.haloPause.state.collectAsStateWithLifecycle()
    var soundVersion by remember { mutableStateOf<String?>(null) }
    var audioFailure by remember { mutableStateOf(false) }
    var sound by rememberSaveable { mutableStateOf(SleepSound.RAIN) }
    var level by rememberSaveable { mutableFloatStateOf(.45f) }
    var editBreak by remember { mutableStateOf(false) }
    LaunchedEffect(family, pause.paused) {
        if (family || pause.paused) {
            drafts.clearPrivateState()
            soundVersion = null
            editBreak = false
        }
    }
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
        if (soundVersion != session?.version) soundVersion = null
        if (session == null && drafts.panel == FocusPanel.SOUND) drafts.panel = null
        if (session != null) {
            if (session?.rest == true) editBreak = false
            if (drafts.finishing?.version != session?.version) drafts.discard()
            if (drafts.panel == FocusPanel.GOAL) drafts.panel = null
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
            if (active == null) {
                owner.start(minutes, quiet && systemAccess, goal = drafts.goal.takeIf(String::isNotBlank))
                drafts.goal = ""
            }
            else check(owner.end(active.version))
        }
    }
    val canEdit = !family && !pause.paused && !busy && !edit && !editBlocks && !editBreak &&
        drafts.finishing == null && drafts.panel == null
    val playing = soundVersion != null && active?.version == soundVersion
    fun showGoal() {
        drafts.editing = drafts.goal
        drafts.panel = FocusPanel.GOAL
    }
    fun showFinish() {
        if (active != null && !active.rest) drafts.begin(active, note?.sessionId)
    }
    if (!pause.paused && !family) {
        if (active != null && playing) FocusSound(active, sound, level) { failed ->
            soundVersion = null
            audioFailure = failed
        }
        when (drafts.panel) {
            FocusPanel.GOAL -> if (active == null) GoalReview(drafts)
            FocusPanel.LOG -> FocusLog(journal, active?.version, { drafts.panel = null }) { onOpen("screen/brief") }
            FocusPanel.SOUND -> if (active != null) FocusSoundSheet(sound, { sound = it }, level, playing, { level = it },
                { drafts.panel = null }, {
                    audioFailure = false
                    soundVersion = if (playing) null else active.version
                })
            null -> Unit
        }
    }
    val edition = stringResource(R.string.halo_focus_options)
    val help = stringResource(R.string.halo_focus_help)
    BindShellPageActions(ShellPageOwner("focus", sourceIdentity = active?.version,
        canonicalSourceVersion = active?.version, helpDescription = help,
        statusLabel = if (active?.rest == true) stringResource(R.string.halo11_focus_rest)
            else if (active != null) stringResource(R.string.halo_focus_title) else null,
        canonicalToolIds = listOf("halo_focus_status", "halo_focus_start", "halo_focus_end", "halo_focus_complete"),
        guidanceBlocked = !canEdit),
        listOf(ShellPageAction("page.focus.run", primary, if (active == null) HaloGlyph.PLAY else HaloGlyph.STOP, canEdit, primaryAction),
            ShellPageAction("page.focus.appearance", edition, HaloGlyph.SETTINGS, active == null && canEdit) { edit = true },
            ShellPageAction("page.focus.back", stringResource(R.string.sheets_back), HaloGlyph.PREVIOUS, canEdit, onBack)))
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 16.dp)) {
        item {
            TimerHeading(R.drawable.ic_workspace_focus, stringResource(R.string.halo_focus_title), help)
        }
        item {
            HaloInstrumentBar("focus", mapOf(
                "focus.timer" to HaloInstrumentAction(primaryAction, canEdit, selected = active != null),
                "focus.blocks" to HaloInstrumentAction({ editBlocks = true }, canEdit && active == null,
                    unavailableReason = R.string.editor_focus_next),
                "focus.quiet" to HaloInstrumentAction({ edit = true }, canEdit && active == null,
                    selected = active?.quietApplied ?: (quiet && systemAccess), unavailableReason = R.string.editor_focus_next),
                "focus.done" to HaloInstrumentAction(::showFinish, canEdit && active?.rest == false,
                    unavailableReason = R.string.editor_focus_needed),
                "focus.goal" to HaloInstrumentAction(::showGoal, canEdit && active == null,
                    selected = active?.goal != null || drafts.goal.isNotEmpty(), unavailableReason = R.string.editor_focus_next),
                "focus.breaks" to HaloInstrumentAction({ editBreak = true }, canEdit && active?.rest != true,
                    unavailableReason = R.string.editor_focus_next),
                "focus.quiet_mode" to HaloInstrumentAction({ edit = true }, canEdit && active == null,
                    selected = active?.quietApplied ?: (quiet && systemAccess), unavailableReason = R.string.editor_focus_next),
                "focus.ambient_sound" to HaloInstrumentAction({ drafts.panel = FocusPanel.SOUND }, canEdit && active != null,
                    selected = playing, unavailableReason = R.string.editor_focus_needed),
                "focus.done_log" to HaloInstrumentAction({ drafts.panel = FocusPanel.LOG }, canEdit),
            ), primary = "focus.timer")
        }
        item {
            FocusClock(active?.durationMinutes ?: minutes, if (active == null) minutes * 60_000L else left,
                active?.rest == true, deadline = active?.deadlineElapsed, heading = active?.goal)
            com.halo.app.ui.instruments.EditorStrip {
                if (active == null) AssistChip(::showGoal, enabled = canEdit,
                    label = { Text(drafts.goal.ifBlank { stringResource(R.string.editor_focus_set_goal) }, maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 212.dp)) })
                else {
                    if (playing) AssistChip({ soundVersion = null }, label = { Text(stringResource(R.string.editor_focus_sound_off)) })
                    FilterChip(playing, { drafts.panel = FocusPanel.SOUND }, enabled = canEdit,
                        label = { Text(stringResource(if (playing) sound.label else R.string.editor_focus_sound)) })
                }
                AssistChip({ drafts.panel = FocusPanel.LOG }, enabled = canEdit,
                    label = { Text(stringResource(R.string.editor_focus_log)) })
            }
            if (audioFailure) Text(stringResource(R.string.editor_focus_no_audio), color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(8.dp))
            if (active == null) {
                DurationPresets(minutes, listOf(5, 15, 25, 45, 60), !busy, { minutes = it }, { editBlocks = true })
            }
            if (active == null && quiet && systemAccess) {
                Text(stringResource(R.string.halo_focus_quiet), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(4.dp))
            TimerAction(primary, active != null, canEdit, primaryAction)
            if (active?.rest == false) OutlinedButton(::showFinish, enabled = canEdit, modifier = Modifier.fillMaxWidth()) {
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
    if (editBreak && !pause.paused && !family) {
        var rest by rememberSaveable(restMinutes) { mutableStateOf(restMinutes.toString()) }
        val value = rest.toIntOrNull()?.takeIf { it in 1..120 }
        com.halo.app.ui.instruments.EditorReview(stringResource(R.string.editor_focus_break), { editBreak = false },
            stringResource(R.string.dailytool_apply), enabled = value != null && active?.rest != true, onApply = {
                restMinutes = requireNotNull(value)
                durations.edit().putInt("rest", restMinutes).apply()
                editBreak = false
            }) {
            com.halo.app.ui.instruments.EditorStrip {
                listOf(3, 5, 10, 15, 20).forEach { n ->
                    FilterChip(value == n, { rest = n.toString() }, label = { Text(stringResource(R.string.dailytool_minutes, n)) })
                }
            }
            TimerMinuteField(stringResource(R.string.dailytool_rest), rest, { rest = it })
        }
    }
    drafts.finishing?.takeUnless { family || pause.paused }?.let { expected ->
        val current = active == null || active.version == expected.version
        com.halo.app.ui.instruments.EditorReview(stringResource(R.string.halo11_focus_done), drafts::discard,
            stringResource(R.string.halo11_focus_finish), busy = busy,
            enabled = current && (drafts.reflection.isBlank() || note?.sessionId == drafts.previous),
            onApply = {
                val text = drafts.reflection.ifBlank { null }
                val requestedBreak = drafts.takeBreak
                val previous = drafts.previous
                safely {
                    check(owner.finishReview(expected.version, text, previous))
                    drafts.discard()
                    if (requestedBreak) owner.start(restMinutes, quiet = false, rest = true)
                }
            }) {
            if (active == null) Text(stringResource(R.string.editor_focus_ended))
            Text(stringResource(R.string.halo11_focus_keep_hint))
            expected.goal?.let { goal ->
                Text(goal, style = MaterialTheme.typography.titleMedium)
                TextButton({ drafts.reflection = goal }, enabled = drafts.reflection.isBlank() && !busy) {
                    Text(stringResource(R.string.editor_focus_copy))
                }
            }
            com.halo.app.ui.components.HaloTextField(drafts.reflection, {
                drafts.reflection = it.filterNot(Char::isISOControl).take(240)
            }, enabled = !busy, maxChars = 240, kind = com.halo.app.ui.components.VoiceFieldKind.TEXT,
                modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.halo11_focus_done)) })
            if (drafts.reflection.isNotBlank() && note != null) Text(stringResource(R.string.editor_focus_replace))
            if (!current || drafts.reflection.isNotBlank() && note?.sessionId != drafts.previous)
                Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .toggleable(drafts.takeBreak, enabled = !busy, role = Role.Checkbox, onValueChange = { drafts.takeBreak = it }),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Checkbox(drafts.takeBreak, onCheckedChange = null)
                Text(stringResource(R.string.halo11_focus_start_rest, restMinutes))
            }
            if (error) Text(stringResource(R.string.dailytool_timer_failed), color = MaterialTheme.colorScheme.error)
        }
    }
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
