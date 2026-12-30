package com.halo.app.ui.toolkit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.util.UUID

/** Control-only foreground lease. The tool layer never receives a path, audio, text or a chart. */
internal data class RecordWindowStatus(
    val token: String, val revision: Long, val durationMs: Int, val selection: HaloRecordWindow,
)

/** Main-thread owner. Losing focus, replacing the source or opening a panel invalidates the lease. */
internal object HaloRecordWindows {
    private data class Owner(
        val status: RecordWindowStatus, val valid: () -> Boolean, val review: (HaloRecordWindow) -> Unit,
    )
    private var active: Owner? = null
    private var generation = 0L

    fun bind(duration: Int, selection: HaloRecordWindow, valid: () -> Boolean,
        review: (HaloRecordWindow) -> Unit): () -> Unit {
        require(duration > 0 && selection.startMs >= 0 && selection.endMs <= duration &&
            selection.durationMs >= minOf(duration, MIN_RECORD_TRIM_MS))
        val current = Owner(RecordWindowStatus(UUID.randomUUID().toString(), ++generation, duration, selection), valid, review)
        active = current
        return { if (active === current) active = null }
    }

    private fun current(): Owner? = active?.takeIf { it.valid() && HaloRecordSessions.state.value == null }
    fun status(): RecordWindowStatus? = current()?.status

    fun suggest(token: String, version: Long, start: Int, end: Int): RecordWindowStatus? {
        val owner = current() ?: return null
        val source = owner.status
        if (token != source.token || version != source.revision || start < 0 || end !in 1..source.durationMs ||
            start >= end || end - start < minOf(source.durationMs, MIN_RECORD_TRIM_MS)) return null
        val requested = HaloRecordWindow(start, end)
        active = null
        owner.review(requested)
        return source.copy(selection = requested)
    }
}

@Composable
internal fun RecordWindowBinding(
    audio: HaloRecordAudio?, window: HaloRecordWindow?, available: Boolean, current: () -> Boolean,
    request: (HaloRecordWindow) -> Unit,
) {
    val owner = LocalLifecycleOwner.current
    val isReady by rememberUpdatedState(current)
    val openReview by rememberUpdatedState(request)
    DisposableEffect(owner, audio, window, available) {
        if (audio == null || window == null || !available) return@DisposableEffect onDispose { }
        var release: (() -> Unit)? = null
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                release?.invoke()
                release = HaloRecordWindows.bind(audio.durationMs, window, {
                    owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                        isReady() && audio.isCurrent()
                }) { openReview(it) }
            } else if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                release?.invoke()
                release = null
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            release?.invoke()
        }
    }
}
