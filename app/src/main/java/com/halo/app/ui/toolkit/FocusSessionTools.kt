package com.halo.app.ui.toolkit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.everyday.briefing.DayReportSettings
import com.halo.app.everyday.briefing.FocusDay
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlinx.coroutines.*

internal enum class FocusPanel { GOAL, LOG, SOUND }

/** Reflections and uncommitted goals survive rotation, without writing their content into a saved-state bundle. */
internal class FocusDrafts : ViewModel() {
    var goal by mutableStateOf("")
    var editing by mutableStateOf("")
    var panel by mutableStateOf<FocusPanel?>(null)
    var finishing by mutableStateOf<HaloFocusSession?>(null)
    var previous by mutableStateOf<String?>(null)
    var reflection by mutableStateOf("")
    var takeBreak by mutableStateOf(false)

    fun begin(session: HaloFocusSession, lastNote: String?) {
        if (finishing?.version == session.version) return
        previous = lastNote
        reflection = ""
        takeBreak = false
        finishing = session
    }
    fun discard() {
        reflection = ""
        takeBreak = false
        previous = null
        finishing = null
    }
    fun clearPrivateState() {
        goal = ""
        editing = ""
        panel = null
        discard()
    }
}

@Composable
internal fun GoalReview(draft: FocusDrafts) {
    EditorReview(stringResource(R.string.editor_focus_goal), { draft.panel = null },
        stringResource(R.string.dailytool_apply), enabled = draft.editing.trim().length <= 160, onApply = {
            draft.goal = draft.editing.trim()
            draft.editing = ""
            draft.panel = null
        }) {
        HaloTextField(draft.editing, { draft.editing = it.filterNot(Char::isISOControl).take(160) },
            kind = VoiceFieldKind.TEXT, maxChars = 160, clearable = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.editor_focus_goal)) })
        Text(stringResource(R.string.editor_focus_goal_detail))
    }
}

@Composable
internal fun FocusLog(journal: DayReportSettings, version: String?, close: () -> Unit, today: () -> Unit) {
    val choices by journal.choices.collectAsStateWithLifecycle()
    val note by journal.focusNote.collectAsStateWithLifecycle()
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateTimeFormatter.ofPattern("EEE d MMM", locale) }
    val enabled = choices.focus
    val days by produceState<List<FocusDay>?>(null, enabled, version) {
        value = null
        if (enabled) value = withContext(Dispatchers.IO) { journal.focusWeek() }
    }
    EditorReview(stringResource(R.string.editor_focus_log), close) {
        val log = days
        if (!enabled) Text(stringResource(R.string.editor_focus_log_off))
        else if (log == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            val max = log.maxOf { it.millis }.coerceAtLeast(1)
            val seconds = log.sumOf { it.millis } / 1000
            Text(stringResource(R.string.editor_focus_count, log.sumOf { it.sessions }, seconds / 60, seconds % 60),
                style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.editor_focus_log_detail), style = MaterialTheme.typography.bodySmall)
            log.asReversed().forEach { day ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(day.date.format(date), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.editor_focus_count, day.sessions, day.millis / 60000,
                            day.millis / 1000 % 60), style = MaterialTheme.typography.bodySmall)
                    }
                    LinearProgressIndicator(progress = { day.millis.toFloat() / max },
                        modifier = Modifier.fillMaxWidth().clearAndSetSemantics {})
                }
            }
        }
        note?.let {
            HorizontalDivider()
            Text(stringResource(R.string.halo11_focus_kept), style = MaterialTheme.typography.labelLarge)
            Text(it.text)
        }
        OutlinedButton({ close(); today() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.editor_focus_open_today)) }
    }
}

@Composable
internal fun FocusSoundSheet(tone: SleepSound, choose: (SleepSound) -> Unit, level: Float, playing: Boolean,
                             adjust: (Float) -> Unit, close: () -> Unit, toggle: () -> Unit) {
    EditorReview(stringResource(R.string.editor_focus_sound), close,
        stringResource(if (playing) R.string.editor_focus_sound_off else R.string.editor_focus_tone),
        enabled = playing || level > 0f, onApply = { toggle(); close() }) {
        Text(stringResource(R.string.editor_focus_sound_help))
        EditorStrip {
            SleepSound.entries.forEach { kind ->
                FilterChip(kind == tone, { choose(kind) }, label = { Text(stringResource(kind.label)) })
            }
        }
        val label = stringResource(R.string.editor_focus_audio_level, (level * 100).roundToInt())
        Text(label, style = MaterialTheme.typography.titleMedium)
        Slider(level, adjust, modifier = Modifier.semantics { contentDescription = label })
    }
}

/** Reuses Wind Down's generated noise. Sound is never restored or started by a timer or assistant action. */
@Composable
internal fun FocusSound(session: HaloFocusSession, tone: SleepSound, level: Float, stop: (Boolean) -> Unit) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val phase by lifecycle.currentStateFlow.collectAsState()
    val pause by Graph.haloPause.state.collectAsStateWithLifecycle()
    val latest by rememberUpdatedState(level)
    val cancel by rememberUpdatedState(stop)
    LaunchedEffect(session.version, tone, phase, pause.version, level == 0f) {
        if (phase != Lifecycle.State.RESUMED || pause.paused || level == 0f || session.left() == 0L) {
            cancel(false)
            return@LaunchedEffect
        }
        val unplug = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) cancel(false)
            }
        }
        val audio = context.getSystemService(AudioManager::class.java)
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setOnAudioFocusChangeListener { change -> if (change < 0) cancel(false) }
            .build()
        var installed = false
        var ownsFocus = false
        try {
            val authority = HaloRecordAuthority.current(Graph.haloPause)
            val samples = withContext(Dispatchers.Default) { makeSleepSamples(tone) }
            authority.verify(context, Graph.haloPause)
            if (session.left() == 0L || lifecycle.currentState != Lifecycle.State.RESUMED) {
                cancel(false)
                return@LaunchedEffect
            }
            ContextCompat.registerReceiver(context, unplug, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            installed = true
            ownsFocus = audio?.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
            check(ownsFocus)
            val track = makeSleepTrack(samples)
            try {
                track.setVolume(sleepGain(session.left(), latest))
                track.play()
                while (true) {
                    val left = session.left()
                    if (left <= 0L) break
                    authority.verify(context, Graph.haloPause)
                    track.setVolume(sleepGain(left, latest))
                    delay(minOf(left, if (left < 10000) 100 else 250))
                }
                cancel(false)
            } finally {
                runCatching { track.stop() }
                track.release()
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { cancel(true) }
        finally {
            if (ownsFocus) runCatching { audio?.abandonAudioFocusRequest(focus) }
            if (installed) runCatching { context.unregisterReceiver(unplug) }
        }
    }
}
