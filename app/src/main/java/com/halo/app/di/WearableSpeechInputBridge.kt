package com.halo.app.di

import android.content.Context
import android.util.Log
import com.halo.app.audio.ForegroundAudioSource
import com.halo.app.audio.HaloAudioForegroundService
import com.halo.drivers.heycyan.*
import com.halo.drivers.heycyan.protocol.HeyCyanEvent
import com.halo.engines.speech.AudioPerceptionEngine
import com.halo.engines.speech.RecognitionFailed
import com.halo.sdk.host.ObservationSource
import com.halo.sdk.runtime.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

/** All vendor boundaries, disconnects and watchdogs share one capture owner. */
class WearableSpeechInputBridge(
    context: Context,
    private val driver: RealHeyCyanDriver,
    private val engine: AudioPerceptionEngine,
    private val events: EventBus,
    private val scope: CoroutineScope,
    private val cancelSpeechOutput: () -> Unit,
    private val prepareInference: suspend () -> Unit = {},
) {
    private val source = HeyCyanAudioSource(driver, externallyManaged = true)
    private val foregroundSource = ForegroundAudioSource(context, source, HaloAudioForegroundService.Kind.WEARABLE_INPUT)
    private val mutex = Mutex()
    private var captureId: String? = null
    private var owner: Any? = null
    private var ownerId: String? = null
    private var lastActivation: Any? = null
    private var startedAt = 0L
    private fun stillConnected() = driver.activeDeviceId == ownerId &&
        owner != null && driver.deviceState.value.transportIdentity === owner
    private var worker: Job? = null
    private var watchdog: Job? = null

    fun start() {
        if (worker?.isActive == true) return
        worker = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            launch {
                driver.state.collect { state ->
                    if (state is com.halo.sdk.driver.DriverState.Disconnected || state is com.halo.sdk.driver.DriverState.Error) {
                        mutex.withLock { abort("Wearable disconnected during capture") }
                    }
                }
            }
            try {
                driver.heyCyanEvents.collect { event ->
                    mutex.withLock {
                        try {
                            if (captureId != null && !stillConnected()) {
                                abort("Wearable connection changed")
                                return@withLock
                            }
                            when (event) {
                                HeyCyanEvent.VoiceActivationStarted -> {
                                    val deviceId = driver.activeDeviceId ?: return@withLock
                                    val identity = driver.deviceState.value.transportIdentity ?: return@withLock
                                    val now = android.os.SystemClock.elapsedRealtime()
                                    if (captureId != null || (identity === lastActivation && now - startedAt < 400L)) return@withLock
                                    lastActivation = identity
                                    startedAt = now
                                    // Physical voice activation is explicit barge-in; do not block the packet consumer on TTS cooldowns.
                                    // Explicit activation is evaluated by the shared interruption owner.
                                    // Start expensive local-model initialization while the user is still speaking.
                                    // This is deliberately fire-and-forget: microphone ownership and STT must never
                                    // wait for model loading, and failures remain recoverable at normal inference time.
                                    scope.launch(Dispatchers.IO) {
                                        try {
                                            prepareInference()
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (error: Throwable) {
                                            Log.w("WEARABLE_AI_PRELOAD", "Inference preload skipped/failed", error)
                                        }
                                    }
                                    val turn = SpeechInputTurn(UUID.randomUUID().toString(),
                                        SpeechInputRoute.Device(deviceId, null, "HeyCyan", AudioDeviceKind.WEARABLE), ObservationSource.HeyCyanGlasses,
                                        CaptureBoundary.EXTERNAL, activation = SpeechActivationKind.EXPLICIT_USER)
                                    if (engine.acquireInput(turn, foregroundSource)) {
                                        captureId = turn.captureId
                                        owner = identity
                                        ownerId = deviceId
                                        if (!stillConnected()) {
                                            abort("Wearable disconnected while opening microphone")
                                            return@withLock
                                        }
                                        watchdog = launch {
                                            delay(90_000L)
                                            mutex.withLock {
                                                if (captureId == turn.captureId) {
                                                    watchdog = null
                                                    abort("Wearable capture timed out waiting for its end signal")
                                                }
                                            }
                                        }
                                    }
                                }
                                is HeyCyanEvent.RawAudioFrame -> if (captureId != null) source.accept(event.payload)
                                HeyCyanEvent.VoiceActivationEnded -> {
                                    val id = captureId ?: return@withLock
                                    watchdog?.cancel(); watchdog = null
                                    withTimeout(5_000L) {
                                        source.finish()
                                        if (!stillConnected()) abort("Wearable connection changed")
                                        else engine.finishExternalInput(id)
                                    }
                                    captureId = null
                                    owner = null
                                    ownerId = null
                                }
                                else -> Unit
                            }
                        } catch (error: TimeoutCancellationException) {
                            abort("Wearable audio did not finish in time")
                        } catch (cancelled: CancellationException) { throw cancelled
                        } catch (error: Exception) {
                            Log.e("WEARABLE_AUDIO_END", "Capture failed", error)
                            abort(error.message ?: "Wearable capture failed")
                        }
                    }
                }
            } finally {
                withContext(NonCancellable) { mutex.withLock { abort("Wearable audio stopped") } }
            }
        }
    }

    private suspend fun abort(reason: String) {
        val id = captureId ?: return
        captureId = null
        owner = null
        ownerId = null
        watchdog?.cancel(); watchdog = null
        try { engine.cancelExternalInput(id) }
        finally {
            foregroundSource.stop()
            events.publish(RecognitionFailed(id = id, reason = reason))
        }
    }
}
