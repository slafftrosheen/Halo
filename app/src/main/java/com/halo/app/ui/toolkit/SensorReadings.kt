package com.halo.app.ui.toolkit

import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.language.uiText
import kotlinx.coroutines.delay
import java.util.Locale

internal data class Reading(val value: Float,val accuracy: Int,val time: Long)

internal fun sensorAge(now: Long,stamp: Long): Long? =
    (now - stamp).takeIf { it in 0..5_000_000_000L }?.div(1_000_000_000L)

@Composable
internal fun FieldSensors() {
    var running by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current
    val service = remember(context) { context.getSystemService(SensorManager::class.java) }
    val compass = remember(service) { service?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) }
    val barometer = remember(service) { service?.getDefaultSensor(Sensor.TYPE_PRESSURE) }
    TextButton({ running = !running }) {
        Text(uiText(if (running) "Stop sensors" else "Compass and elevation"))
    }
    if (running) {
        var heading by remember { mutableStateOf<Reading?>(null) }
        var pressure by remember { mutableStateOf<Reading?>(null) }
        var baseline by remember { mutableStateOf<Float?>(null) }
        var now by remember { mutableLongStateOf(SystemClock.elapsedRealtimeNanos()) }
        var hasCompass by remember { mutableStateOf(false) }
        var hasPressure by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { while (true) { delay(600); now = SystemClock.elapsedRealtimeNanos() } }
        DisposableEffect(service,owner) {
            val listener = object : SensorEventListener {
                override fun onAccuracyChanged(sensor: Sensor?,accuracy: Int) = Unit
                override fun onSensorChanged(event: SensorEvent) {
                    if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
                    val timestamp = event.timestamp
                    if (event.sensor == compass && event.values.size >= 3) {
                        val rotation = FloatArray(9)
                        SensorManager.getRotationMatrixFromVector(rotation,event.values)
                        val azimuth = SensorManager.getOrientation(rotation,FloatArray(3))[0]
                        val degrees = ((Math.toDegrees(azimuth.toDouble()) + 360) % 360).toFloat()
                        if (degrees.isFinite()) heading = Reading(degrees,event.accuracy,timestamp)
                    } else if (event.sensor == barometer && event.values.firstOrNull()?.let { it in 200f..1200f } == true)
                        pressure = Reading(event.values[0],event.accuracy,timestamp)
                }
            }
            val observer = LifecycleEventObserver { _,event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> {
                        hasCompass = compass != null && service?.registerListener(listener,compass,SensorManager.SENSOR_DELAY_UI) == true
                        hasPressure = barometer != null && service?.registerListener(listener,barometer,SensorManager.SENSOR_DELAY_UI) == true
                    }
                    Lifecycle.Event.ON_PAUSE -> {
                        service?.unregisterListener(listener)
                        running = false
                    }
                    else -> Unit
                }
            }
            owner.lifecycle.addObserver(observer)
            onDispose { service?.unregisterListener(listener); owner.lifecycle.removeObserver(observer) }
        }
        Surface(color = MaterialTheme.colorScheme.surfaceContainer,shape = MaterialTheme.shapes.large) {
            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("Magnetic heading",hasCompass,heading),Triple("Air pressure",hasPressure,pressure)).forEachIndexed { index,(name,available,reading) ->
                    val age = reading?.let { sensorAge(maxOf(now,it.time),it.time) }
                    val status = when {
                        !available -> "Unavailable"
                        reading == null -> "Waiting for a reading"
                        age == null -> "Reading is stale"
                        reading.accuracy == SensorManager.SENSOR_STATUS_ACCURACY_HIGH -> "High accuracy"
                        reading.accuracy == SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM -> "Medium accuracy"
                        reading.accuracy == SensorManager.SENSOR_STATUS_ACCURACY_LOW -> "Low accuracy"
                        else -> "Accuracy unknown"
                    }
                    Text(uiText(name) + " · " + uiText(status),style = MaterialTheme.typography.labelLarge)
                    if (reading != null && age != null) {
                        Text(String.format(Locale.getDefault(),"%.1f",reading.value) + if (index == 0) "°" else " hPa",
                            style = MaterialTheme.typography.headlineSmall)
                        if (index == 1) {
                            val metres = SensorManager.getAltitude(baseline ?: SensorManager.PRESSURE_STANDARD_ATMOSPHERE,reading.value)
                            Text(uiText(if (baseline == null) "Estimated elevation" else "Height change") +
                                String.format(Locale.getDefault(),"  %.1f m",metres))
                            TextButton({ baseline = if (baseline == null) reading.value else null }) {
                                Text(uiText(if (baseline == null) "Set zero here" else "Reset"))
                            }
                        }
                    }
                }
                Text(uiText("Use the top edge of the phone. Weather and nearby metal can affect readings."),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

internal fun recordingPeakDb(peak: Int): Float? {
    require(peak in 0..32768)
    return if (peak == 0) null else (20 * kotlin.math.log10(peak / 32768.0)).toFloat()
}

@Composable
internal fun RecordingMeter(capture: HaloRecordCapture) {
    var visible by remember(capture) { mutableStateOf(false) }
    TextButton({ visible = !visible }) { Text(uiText(if (visible) "Hide level" else "Show recording level")) }
    if (visible) {
        var level by remember { mutableStateOf<Float?>(null) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(capture,lifecycle) {
            capture.takePeak()
            while (true) {
                delay(180)
                val peak = capture.takePeak()
                level = if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) recordingPeakDb(peak) else null
            }
        }
        val db = level
        Text((db?.let { String.format(Locale.getDefault(),"%.1f",it) } ?: "—") + " dBFS")
        LinearProgressIndicator(progress = { (((db ?: -72f) + 72f)/72f).coerceIn(0f,1f) },
            modifier = Modifier.fillMaxWidth(),color = if ((db ?: -72f) > -1f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        Text(uiText("Digital peak only. This does not measure sound pressure."),style = MaterialTheme.typography.bodySmall)
    }
}
