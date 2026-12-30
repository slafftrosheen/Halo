package com.halo.app.ui.toolkit

import android.app.Activity
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.SystemClock
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.everyday.organizer.OrganizerKind
import com.halo.app.ui.components.HaloVoiceTextActions
import com.halo.app.ui.components.LocalPrivateSpeech
import com.halo.app.everyday.organizer.OrganizerOccurrence
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.zone6.Zone6ButtonSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate

@Composable
internal fun HaloWindDownScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val recordsFlow = remember { ManualDependencyGraph.organizerRepository.observe() }
    val records by recordsFlow.collectAsStateWithLifecycle(emptyList())
    val now by produceState(LocalDate.now(), lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                value = LocalDate.now()
                delay(60_000L)
            }
        }
    }
    val agenda by produceState<Result<OrganizerOccurrence?>?>(null, now, records) {
        value = null
        val zone = java.time.ZoneId.systemDefault()
        val tomorrow = now.plusDays(1)
        val start = tomorrow.atStartOfDay(zone).toInstant()
        val end = tomorrow.plusDays(1).atStartOfDay(zone).toInstant()
        value = withContext(Dispatchers.IO) {
            try { Result.success(ManualDependencyGraph.organizerUseCases.agenda(start, end, setOf(OrganizerKind.EVENT))
                .firstOrNull { !it.completed && !it.start.isBefore(start) }) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { Result.failure(error) }
        }
    }
    val scope = rememberCoroutineScope()
    val owner = remember(context) { HaloFocusOwner.get(context) }
    val focus by owner.state.collectAsStateWithLifecycle()
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val canStartQuiet = remember(context, lifecycleState) {
        android.os.Build.VERSION.SDK_INT >= 29 &&
            context.getSystemService(android.app.NotificationManager::class.java)?.isNotificationPolicyAccessGranted == true
    } && focus == null
    var setQuiet by remember { mutableStateOf(false) }
    LaunchedEffect(canStartQuiet) { if (!canStartQuiet) setQuiet = false }
    var controls by remember { mutableStateOf(false) }
    var soundMinutes by rememberSaveable { mutableIntStateOf(15) }
    var error by remember { mutableStateOf(false) }
    var until by remember { mutableStateOf<Long?>(null) }
    val sound = until != null
    var audioError by remember { mutableStateOf(false) }
    var tone by rememberSaveable { mutableStateOf(SleepSound.SOFT) }
    var level by rememberSaveable { mutableFloatStateOf(1f) }
    val playbackLevel by rememberUpdatedState(level)
    val muted = level <= 0f
    val toggle = {
        audioError = false
        until = if (until != null) null else SystemClock.elapsedRealtime() + soundMinutes * 60_000L
    }
    val dark = isSystemInDarkTheme()
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                until = null
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    // A new tone replaces the loop, never the deadline. Temporary pauses release
    // the track but keep the stop control available until ON_STOP or expiry.
    LaunchedEffect(until, tone, lifecycle, muted) {
        val deadline = until ?: return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Mute frees the track. Restoring sound uses the original deadline, including the final fade.
            if (muted) {
                delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
                until = null
                return@repeatOnLifecycle
            }
            try {
                val samples = withContext(Dispatchers.Default) { makeSleepSamples(tone) }
                if (deadline <= SystemClock.elapsedRealtime()) {
                    until = null
                    return@repeatOnLifecycle
                }
                val track = makeSleepTrack(samples)
                try {
                    track.setVolume(sleepGain(deadline - SystemClock.elapsedRealtime(), playbackLevel))
                    track.play()
                    // React to slider changes without polling until the final fade.
                    withTimeoutOrNull(deadline - SystemClock.elapsedRealtime() - 10_000L) {
                        snapshotFlow { playbackLevel }.collect { track.setVolume(it) }
                    }
                    // A transient interruption must never extend the original deadline.
                    while (true) {
                        val remaining = deadline - SystemClock.elapsedRealtime()
                        if (remaining <= 0L) break
                        track.setVolume(sleepGain(remaining, playbackLevel))
                        delay(minOf(remaining, 100L))
                    }
                    until = null
                } finally {
                    runCatching(track::stop)
                    track.release()
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                audioError = true
                until = null
            }
        }
    }
    DisposableEffect(context) {
        val window = (context as? Activity)?.window
        val old = window?.attributes?.screenBrightness
        if (window != null) window.attributes = window.attributes.apply { screenBrightness = .18f }
        onDispose { if (window != null && old != null) window.attributes = window.attributes.apply { screenBrightness = old } }
    }
    val title = stringResource(R.string.halo_winddown_title)
    val explanation = stringResource(R.string.halo_winddown_help)
    val tomorrowTitle = agenda?.getOrNull()?.let { event ->
        val titleText = event.record.title
        if (event.allDay) titleText
        else android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date.from(event.start)) + " · " + titleText
    }
    val tomorrowLine = when {
        agenda == null -> stringResource(R.string.action_loading)
        agenda?.isFailure == true -> stringResource(R.string.halo_winddown_unavailable)
        tomorrowTitle != null -> stringResource(R.string.halo_winddown_tomorrow, tomorrowTitle)
        else -> stringResource(R.string.halo_winddown_clear)
    }
    Surface(color = if (dark) Color(0xFF1E1820) else Color(0xFFF6E8D5),
        contentColor = if (dark) Color(0xFFEFE0CC) else Color(0xFF3E2D22), modifier = Modifier.fillMaxSize()) {
        LifePage("winddown", title, explanation,
            stringResource(sleepTimerCommand(sound, muted)),
            !controls && !setQuiet, toggle, onBack, guidanceBlocked = controls || setQuiet, inlinePrimary = true,
            extra = listOf(ShellPageAction("page.winddown.appearance", stringResource(R.string.halo_winddown_settings),
                HaloGlyph.SETTINGS, !sound) { controls = true })) {
            SleepTimerPanel(soundMinutes, sound, until, { soundMinutes = it }, { controls = true },
                tone = tone, chooseTone = { tone = it }, toggle = toggle, audioError = audioError,
                level = level, setLevel = { level = it }, interrupted = lifecycleState != Lifecycle.State.RESUMED)
            HorizontalDivider()
            Text(tomorrowLine, style = MaterialTheme.typography.titleMedium)
            CompositionLocalProvider(LocalPrivateSpeech provides true) {
                HaloVoiceTextActions(tomorrowLine, {}, allowDictation = false,
                    readActionLabel = stringResource(R.string.halo_winddown_read))
            }
            TextButton({
                if (canStartQuiet) setQuiet = true else onOpen("focus")
            }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(when {
                    canStartQuiet -> R.string.halo_focus_quiet
                    sound -> R.string.timer_open_focus_stop
                    else -> R.string.timer_open_focus
                }))
            }
            if (error) Text(stringResource(R.string.page_layout_error))
        }
    }
    if (controls && !sound) Zone6ButtonSheet(stringResource(R.string.halo_winddown_settings), { controls = false }) {
        SleepDurationEditor(soundMinutes, { controls = false }) {
            soundMinutes = it
            controls = false
        }
    }
    if (setQuiet && canStartQuiet) AlertDialog(onDismissRequest = { setQuiet = false },
        title = { Text(stringResource(R.string.halo_focus_quiet)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.timer_quiet_duration, soundMinutes))
                Text(stringResource(R.string.halo_focus_quiet_help))
            }
        },
        confirmButton = { Button({
            setQuiet = false
            error = false
            scope.launch {
                try { owner.start(soundMinutes, quiet = true) }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { error = true }
            }
        }) { Text(stringResource(R.string.halo_focus_start)) } },
        dismissButton = { TextButton({ setQuiet = false }) { Text(stringResource(android.R.string.cancel)) } })
}

private const val SLEEP_SAMPLE_RATE = 16_000

internal enum class SleepSound(val label: Int) {
    SOFT(R.string.timer_soft), WAVES(R.string.timer_waves), RAIN(R.string.timer_rain)
}

internal fun sleepGain(remainingMs: Long, level: Float = 1f) =
    level.coerceIn(0f, 1f) * (remainingMs.coerceIn(0L, 10_000L) / 10_000f)

internal fun makeSleepSamples(tone: SleepSound, random: kotlin.random.Random = kotlin.random.Random.Default): ShortArray {
    val frames = SLEEP_SAMPLE_RATE * 8
    var filtered = 0.0
    val smoothing = if (tone == SleepSound.RAIN) .20 else .04
    return ShortArray(frames) { frame ->
        filtered += smoothing * (random.nextDouble() * 2.0 - 1.0 - filtered)
        val level = when (tone) {
            SleepSound.SOFT -> 4700.0
            SleepSound.RAIN -> 1900.0
            SleepSound.WAVES -> 3200.0 - 1800.0 * kotlin.math.cos(frame * 2.0 * kotlin.math.PI / frames)
        }
        val distance = minOf(frame, frames - 1 - frame)
        (filtered * level * (distance / 600f).coerceAtMost(1f)).toInt().toShort()
    }
}

internal fun makeSleepTrack(samples: ShortArray): AudioTrack {
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(SLEEP_SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setBufferSizeInBytes(samples.size * 2).setTransferMode(AudioTrack.MODE_STATIC).build()
    try {
        // A static track enters STATE_INITIALIZED only after its first successful write.
        check(track.state != AudioTrack.STATE_UNINITIALIZED)
        check(track.write(samples, 0, samples.size) == samples.size)
        check(track.state == AudioTrack.STATE_INITIALIZED)
        check(track.setLoopPoints(0, samples.size, -1) == AudioTrack.SUCCESS)
        return track
    } catch (failure: Exception) {
        track.release()
        throw failure
    }
}
