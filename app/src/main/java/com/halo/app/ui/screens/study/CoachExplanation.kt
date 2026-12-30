package com.halo.app.ui.screens.study

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.instruments.*
import com.halo.app.ui.toolkit.EXPLANATION_SECONDS
import com.halo.app.ui.toolkit.HaloRecordAuthority
import com.halo.app.ui.toolkit.HaloRecordCapture
import kotlinx.coroutines.*

@Composable
internal fun CoachExplanation(initial: ExplainView, question: String?, allowed: () -> Boolean, close: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val owner = remember { runCatching { HaloRecordAuthority.current(Graph.haloPause) }.getOrNull() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    var view by remember { mutableStateOf(initial) }
    val takes = remember { mutableStateMapOf<String, CoachTake>() }
    var capturing by remember { mutableStateOf<HaloRecordCapture?>(null) }
    var playing by remember { mutableStateOf<String?>(null) }
    var action by remember { mutableStateOf<Job?>(null) }
    var fraction by remember { mutableFloatStateOf(0f) }
    var level by remember { mutableFloatStateOf(0f) }
    var elapsed by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var permission by remember { mutableStateOf(false) }
    val adult by rememberUpdatedState(allowed)
    fun hasPermission() = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permission = granted
        if (!granted) error = R.string.editor_coach_failed
    }
    fun verify() {
        check(active && lifecycle.currentState == Lifecycle.State.RESUMED && adult())
        checkNotNull(owner).verify(context, Graph.haloPause)
    }
    fun release() {
        active = false
        capturing?.stop()
        action?.cancel()
        takes.values.forEach(CoachTake::clear)
        takes.clear()
    }
    LifecycleResumeEffect(Unit) {
        active = true
        permission = hasPermission()
        onPauseOrDispose { release() }
    }
    LaunchedEffect(capturing) {
        val capture = capturing ?: return@LaunchedEffect
        while (true) {
            level = (capture.takePeak() / 32768f).coerceIn(0f, 1f)
            elapsed = capture.recordedSeconds()
            delay(100)
        }
    }
    fun record(label: String) {
        if (capturing != null || playing != null || label in takes || !active) return
        val capture = HaloRecordCapture(context)
        error = 0
        elapsed = 0
        level = 0f
        capturing = capture
        action = scope.launch {
            var samples: ShortArray? = null
            var kept = false
            try {
                verify()
                val raw = capture.captureExplanation { runCatching { verify(); hasPermission() }.getOrDefault(false) }
                samples = raw
                verify()
                val report = withContext(Dispatchers.Default) {
                    val guard = currentCoroutineContext()
                    describeSpeech(raw) { guard.ensureActive() }
                }
                verify()
                takes[label] = CoachTake(raw, report)
                kept = true
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = R.string.editor_coach_failed }
            finally {
                if (!kept) samples?.fill(0)
                capturing = null
            }
        }
    }
    fun listen(label: String, take: CoachTake) {
        if (capturing != null || !active) return
        if (playing != null) {
            if (playing == label) action?.cancel()
            return
        }
        playing = label
        fraction = 0f
        error = 0
        action = scope.launch {
            try { playExplanation(context, take.samples, ::verify) { fraction = it } }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = R.string.editor_coach_audio_failed }
            finally { playing = null }
        }
    }
    val available = active && capturing == null && playing == null && owner != null
    val takeA = takes["A"]
    val takeB = takes["B"]
    val longest = maxOf(takeA?.speech?.durationMs ?: 0, takeB?.speech?.durationMs ?: 0)
    EditorReview(stringResource(R.string.editor_coach_voice), { release(); close() }) {
        EditorStrip {
            ExplainView.entries.forEach { choice ->
                FilterChip(view == choice, { view = choice }, label = { Text(stringResource(choice.title)) })
            }
        }
        if (question != null) Text(question, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(if (view == ExplainView.HELP) R.string.editor_coach_next_try else R.string.editor_coach_try))
        Text(stringResource(R.string.editor_coach_record_tip, EXPLANATION_SECONDS),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val current = capturing
        when {
            current != null -> {
                LinearProgressIndicator(progress = { level }, modifier = Modifier.fillMaxWidth())
                Button({ current.stop() }, Modifier.fillMaxWidth()) {
                    Text("${stringResource(R.string.editor_coach_stop)} · $elapsed / $EXPLANATION_SECONDS")
                }
            }
            !permission -> Button({ ask.launch(Manifest.permission.RECORD_AUDIO) }, Modifier.fillMaxWidth(),
                enabled = available) { Text(stringResource(R.string.editor_coach_permission)) }
            takeA == null || takeB == null -> {
                val next = if (takeA == null) "A" else "B"
                Button({ record(next) }, Modifier.fillMaxWidth(), enabled = available) {
                    Text(stringResource(R.string.editor_coach_mic, next))
                }
            }
        }
        if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
        if (takeA != null && takeB != null) Text(stringResource(R.string.editor_coach_delta,
            tenths(takeB.speech.durationMs - takeA.speech.durationMs)), style = MaterialTheme.typography.titleSmall)
        if (view == ExplainView.PITCH) Text(stringResource(R.string.editor_coach_range),
            style = MaterialTheme.typography.bodySmall)
        for (label in listOf("A", "B")) {
            val currentTake = takes[label] ?: continue
            HorizontalDivider()
            CoachTakeSummary(currentTake, label, view, longest, available, playing == label, fraction,
                { listen(label, currentTake) }, { takes.remove(label)?.clear() })
        }
    }
}
