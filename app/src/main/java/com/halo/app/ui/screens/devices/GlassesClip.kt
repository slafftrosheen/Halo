package com.halo.app.ui.screens.devices

import android.os.SystemClock
import com.halo.drivers.heycyan.protocol.*
import com.halo.sdk.runtime.*
import com.halo.sdk.runtime.embodiment.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal data class GlassesClip(val owner: String, val video: Boolean, val remaining: Int = 0,
    val phase: Phase = Phase.STARTING) {
    enum class Phase { STARTING, RUNNING, STOPPING, CHECK, STOPPED }
    val active get() = phase in setOf(Phase.STARTING, Phase.RUNNING, Phase.STOPPING)
}

internal fun HeyCyanDeviceState.ownsClip(owner: HeyCyanTransportIdentity, revision: Long, video: Boolean) =
    connection == HeyCyanConnectionState.READY && transportIdentity === owner && recordingRevision == revision &&
        if (video) videoRecordingState == VideoRecordingState.RECORDING && audioRecordingState == AudioRecordingState.IDLE
        else audioRecordingState == AudioRecordingState.RECORDING && videoRecordingState == VideoRecordingState.IDLE

/** Local countdown for one reviewed start. No firmware writes or retries across a reconnect. */
internal class GlassesClipTimer(private val scope: CoroutineScope, private val events: EventBus,
    private val elapsed: () -> Long = SystemClock::elapsedRealtime) {
    private val current = MutableStateFlow<GlassesClip?>(null)
    val state = current.asStateFlow()
    private var job: Job? = null

    fun cancel(id: String) {
        if (current.value?.owner != id) return
        job?.cancel()
        current.value = null
    }

    fun start(id: String, seconds: Int, video: Boolean, read: () -> HeyCyanDeviceState?,
        dispatch: suspend (EmbodimentIntent, () -> Boolean) -> Unit) {
        if (seconds !in durations || job?.isActive == true) return
        val initial = read() ?: return
        val owner = initial.transportIdentity ?: return
        val clip = GlassesClip(id, video)
        fun idle(): Boolean {
            val value = read() ?: return false
            return value.transportIdentity === owner && value.connection == HeyCyanConnectionState.READY &&
                value.recordingRevision == initial.recordingRevision &&
                value.videoRecordingState == VideoRecordingState.IDLE && value.audioRecordingState == AudioRecordingState.IDLE
        }
        fun sameClip() = read()?.ownsClip(owner, initial.recordingRevision + 1, video) == true
        if (!idle()) return
        current.value = clip
        job = scope.launch {
            suspend fun send(kind: IntentKind, guard: () -> Boolean): Boolean = withTimeoutOrNull(12_000L) {
                val command = EmbodimentIntent(intentId = java.util.UUID.randomUUID().toString(), targetDeviceId = id, kind = kind)
                val result = async(start = CoroutineStart.UNDISPATCHED) {
                    events.observe(EmbodimentExecutionEvent::class.java).first {
                        it.device.deviceId == id && it.result.intentId == command.intentId &&
                            it.result.status in setOf(ExecutionStatus.SUCCEEDED, ExecutionStatus.UNCONFIRMED,
                                ExecutionStatus.REJECTED, ExecutionStatus.DENIED, ExecutionStatus.FAILED)
                    }
                }
                if (!guard()) {
                    result.cancel()
                    return@withTimeoutOrNull false
                }
                dispatch(command, guard)
                result.await().result.status == ExecutionStatus.SUCCEEDED
            } == true
            try {
                if (!send(if (video) IntentKind.START_VIDEO else IntentKind.START_AUDIO_RECORDING, ::idle)) return@launch
                val until = elapsed() + seconds * 1000L
                while (sameClip()) {
                    val left = until - elapsed()
                    if (left <= 0L) break
                    current.value = clip.copy(phase = GlassesClip.Phase.RUNNING, remaining = ((left + 999) / 1000).toInt())
                    delay(minOf(left, 1000L))
                }
                if (!sameClip()) return@launch
                current.value = clip.copy(phase = GlassesClip.Phase.STOPPING)
                if (send(if (video) IntentKind.STOP_VIDEO else IntentKind.STOP_AUDIO_RECORDING, ::sameClip)) {
                    val end = read() ?: return@launch
                    if (end.transportIdentity === owner && end.recordingRevision == initial.recordingRevision + 2 &&
                        end.videoRecordingState == VideoRecordingState.IDLE && end.audioRecordingState == AudioRecordingState.IDLE)
                        current.value = clip.copy(phase = GlassesClip.Phase.STOPPED)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* An uncertain stop must not be retried on another recording. */ }
            finally {
                if (isActive && current.value?.active == true) current.value = clip.copy(phase = GlassesClip.Phase.CHECK)
            }
        }
    }

    companion object { val durations = listOf(15, 30, 60, 180, 300) }
}
