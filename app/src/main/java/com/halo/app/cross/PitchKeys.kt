package com.halo.app.cross

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.language.uiText
import kotlinx.coroutines.*
import java.util.Locale
import kotlin.math.*

private val pitches = listOf("C","C#","D","D#","E","F","F#","G","G#","A","A#","B")
internal fun keyPitch(note: String): Double {
    require(note.length in 2..3 && note.last() in '2'..'6')
    val index = pitches.indexOf(note.dropLast(1))
    require(index >= 0)
    return 440.0 * 2.0.pow(((note.last()-'4')*12 + index-9)/12.0)
}

// Generate a single short note only after the user touches a key.
private suspend fun playKey(note: String) = withContext(Dispatchers.IO) {
    val rate = 24000
    val step = 2*PI*keyPitch(note)/rate
    val samples = ShortArray(rate*3/5) { i ->
        val gain = minOf(1.0,i/160.0)*exp(-9.0*i/rate)
        (gain*6200*(sin(step*i)+.18*sin(2*step*i)+.07*sin(3*step*i))).toInt().toShort()
    }
    ensureActive()
    val track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size*2).build()
    try {
        check(track.write(samples,0,samples.size) == samples.size)
        ensureActive()
        track.play()
        delay(660)
    } finally { track.release() }
}

@Composable
internal fun PitchKeys(seed: String) {
    if (!canUseScenarios()) return
    key(seed) { Keyboard(seed) }
}

@Composable
private fun Keyboard(seed: String) {
    var note by remember { mutableStateOf(seed) }
    var sound by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _,event -> if (event == Lifecycle.Event.ON_PAUSE) {
            job?.cancel()
            sound = false
        } }
        owner.lifecycle.addObserver(observer)
        onDispose { job?.cancel(); owner.lifecycle.removeObserver(observer) }
    }
    fun hit(pitch: String) {
        note = pitch
        failed = false
        job?.cancel()
        if (sound && owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            job = scope.launch {
                try { playKey(pitch) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true; sound = false }
            }
        }
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(note+"  ·  "+String.format(Locale.ROOT,"%.2f Hz",keyPitch(note)),style = MaterialTheme.typography.titleLarge)
        Strip {
            FilterChip(sound,{ job?.cancel(); sound = !sound },label = { Text(uiText("Sound")) })
            for (n in '2'..'6') FilterChip(note.last() == n,{ note = note.dropLast(1)+n },label = { Text("C"+n) })
        }
        if (failed) Text(uiText("Playback unavailable"),color = MaterialTheme.colorScheme.error)
        Box(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).width(420.dp).height(172.dp)) {
            fun pitchName(i: Int) = pitches[i]+note.last()
            for ((position,i) in listOf(0,2,4,5,7,9,11).withIndex()) {
                val name = pitchName(i)
                Surface({ hit(name) },Modifier.offset(x = (position*60).dp).width(58.dp).height(170.dp),
                    color = if (name == note) MaterialTheme.colorScheme.primaryContainer else Color.White,
                    contentColor = if (name == note) MaterialTheme.colorScheme.onPrimaryContainer else Color.Black,
                    shape = MaterialTheme.shapes.small,border = androidx.compose.foundation.BorderStroke(1.dp,Color.Gray)) {
                    Box(contentAlignment = Alignment.BottomCenter) { Text(name,Modifier.padding(bottom = 12.dp)) }
                }
            }
            for ((position,i) in listOf(1 to 1,2 to 3,4 to 6,5 to 8,6 to 10)) {
                val name = pitchName(i)
                Surface({ hit(name) },Modifier.offset(x = (position*60-24).dp).width(48.dp).height(98.dp),
                    color = if (name == note) MaterialTheme.colorScheme.primary else Color(0xff171923),
                    contentColor = if (name == note) MaterialTheme.colorScheme.onPrimary else Color.White,
                    shape = MaterialTheme.shapes.small) {
                    Box(contentAlignment = Alignment.Center) { Text(name,style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
    }
}
