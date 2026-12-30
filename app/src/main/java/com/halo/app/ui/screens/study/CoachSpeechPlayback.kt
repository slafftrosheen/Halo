package com.halo.app.ui.screens.study

import android.content.*
import android.media.*
import androidx.core.content.ContextCompat
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.sdk.runtime.resource.*
import java.util.UUID
import kotlinx.coroutines.*

/** Play only the requested take on the current media route. Release on loss, unplug, pause or close. */
internal suspend fun playExplanation(context: Context, samples: ShortArray, verify: () -> Unit, progress: (Float) -> Unit) {
    verify()
    val id = "coach-playback:${UUID.randomUUID()}"
    val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
    val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    val task = currentCoroutineContext()
    val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { if (it < 0) task.cancel() }.build()
    val unplug = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) task.cancel()
        }
    }
    var registered = false
    var granted = false
    val resources = Graph.infra.resourceLeaseManager.tryAcquire(ResourceLeaseRequest(id, ResourceHolder(id), setOf(
        ResourceClaim(ResourceKey(HaloResourceIds.AudioOutput, ResourceEndpointId("host:primary"))),
        ResourceClaim(ResourceKey(HaloResourceIds.AudioSession, ResourceEndpointId("host:android-audio"))),
    ), preemption = ResourcePreemptionPolicy.NEVER))
    check(resources is ResourceAcquireResult.Granted)
    try {
        ContextCompat.registerReceiver(context, unplug, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        registered = true
        granted = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        check(granted)
        val track = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setSampleRate(16000).build()).setBufferSizeInBytes(samples.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC).build()
        try {
            check(track.write(samples, 0, samples.size) == samples.size)
            task.ensureActive()
            verify()
            track.play()
            withTimeout(samples.size / 16L + 1600L) {
                while (track.playbackHeadPosition < samples.size) {
                    verify()
                    progress((track.playbackHeadPosition.toFloat() / samples.size).coerceIn(0f, 1f))
                    delay(40)
                }
            }
        } finally {
            runCatching { track.stop() }
            track.release()
        }
    } finally {
        if (granted) runCatching { audio.abandonAudioFocusRequest(focus) }
        if (registered) runCatching { context.unregisterReceiver(unplug) }
        resources.lease.release()
    }
}
