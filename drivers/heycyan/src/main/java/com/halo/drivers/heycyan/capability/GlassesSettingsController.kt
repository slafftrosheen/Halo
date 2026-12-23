package com.halo.drivers.heycyan.capability

import com.halo.drivers.heycyan.protocol.*
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull

// Android SDK 2025-07-23 LargeDataHandler.setVolumeControl and QCVolumeInfoModel.h.
// Preserve the other channels, the device limits and current mode exactly.
internal fun volumePayload(v: VolumeState): ByteArray? {
    fun valid(value: Int, limits: IntRange?) = limits != null &&
        limits.first >= 0 && limits.last <= 127 && value in limits
    if (!valid(v.musicCurrent, v.musicRange) || !valid(v.callCurrent, v.callRange) ||
        !valid(v.systemCurrent, v.systemRange) || v.activeType !in setOf(1, 2, 3)) return null
    val m = requireNotNull(v.musicRange)
    val c = requireNotNull(v.callRange)
    val s = requireNotNull(v.systemRange)
    return byteArrayOf(2, 1, m.first.toByte(), m.last.toByte(), v.musicCurrent.toByte(),
        2, c.first.toByte(), c.last.toByte(), v.callCurrent.toByte(),
        3, s.first.toByte(), s.last.toByte(), v.systemCurrent.toByte(), requireNotNull(v.activeType).toByte())
}

enum class GlassesSetting { VOICE_WAKE, WEAR, MUSIC, CALL, SYSTEM }

/** Session-bound readings. The UI can request one change, never supply transport bytes or limits. */
class GlassesPreferences internal constructor(
    private val owner: HeyCyanTransportIdentity,
    internal val features: GlassesFeatures?,
    internal val wake: DetectionReading?,
    internal val wear: DetectionReading?,
    val volume: VolumeState?,
) {
    val voiceEnabled get() = wake?.enabled
    val wearEnabled get() = wear?.enabled
    val modelCode get() = features?.model
    val translationSupported get() = features?.translation
    val adjustable get() = features?.volume == true && volume != null && volumePayload(volume) != null
    internal fun owns(identity: HeyCyanTransportIdentity) = identity === owner
}

class GlassesSettingsController internal constructor(
    private val executor: HeyCyanCommandExecutor,
    private val states: StateFlow<HeyCyanDeviceState>,
    private val available: () -> Boolean,
) {
    private val lock = Mutex()

    /** Returns fresh answers only. A timeout is not evidence that a feature is off. */
    suspend fun refresh(owner: HeyCyanTransportIdentity): GlassesPreferences {
        check(lock.tryLock())
        try {
            val features = read(owner, HeyCyanCommand.ReadFeatures) { it.features }
            val wake = read(owner, HeyCyanCommand.Detection(true)) { it.voiceWake }
            val wear = if (features?.wear == true)
                read(owner, HeyCyanCommand.Detection(false)) { it.wearDetection } else null
            val volume = read(owner, HeyCyanCommand.GetVolume) { it.volumeState }
            checkReady(owner)
            return GlassesPreferences(owner, features, wake, wear, volume)
        } finally { lock.unlock() }
    }

    private fun checkReady(owner: HeyCyanTransportIdentity): HeyCyanDeviceState {
        val s = states.value
        check(s.transportIdentity === owner && s.connection == HeyCyanConnectionState.READY && available() &&
            s.videoRecordingState == VideoRecordingState.IDLE && s.audioRecordingState == AudioRecordingState.IDLE)
        return s
    }

    private suspend fun <T : Any> read(owner: HeyCyanTransportIdentity, command: HeyCyanCommand,
        field: (HeyCyanDeviceState) -> T?): T? {
        val before = field(checkReady(owner))
        if (executor.execute(command).isFailure) return null
        return withTimeoutOrNull(1800L) {
            val state = states.first { it.transportIdentity !== owner || field(it) !== before }
            checkReady(owner)
            field(state)
        }
    }

    suspend fun change(owner: HeyCyanTransportIdentity, seen: GlassesPreferences, setting: GlassesSetting,
        target: Int): Boolean {
        if (!seen.owns(owner) || !lock.tryLock()) return false
        try {
            fun fresh(time: Long) = System.currentTimeMillis() - time in 0L..120_000L
            val state = checkReady(owner)
            if (setting == GlassesSetting.VOICE_WAKE || setting == GlassesSetting.WEAR) {
                val wake = setting == GlassesSetting.VOICE_WAKE
                val old = (if (wake) seen.wake else seen.wear) ?: return false
                fun field(s: HeyCyanDeviceState) = if (wake) s.voiceWake else s.wearDetection
                if (field(state) !== old || !fresh(old.timestampMs) || target !in 0..1 ||
                    old.enabled == (target == 1) || (!wake && (state.features !== seen.features ||
                        state.features?.wear != true))) return false
                executor.execute(HeyCyanCommand.Detection(wake, target == 1)).getOrThrow()
                return read(owner, HeyCyanCommand.Detection(wake), ::field)?.enabled == (target == 1)
            }
            val old = seen.volume ?: return false
            if (!seen.adjustable || state.volumeState !== old || state.features !== seen.features ||
                !fresh(old.timestampMs)) return false
            val next = when (setting) {
                GlassesSetting.MUSIC -> old.copy(musicCurrent = target)
                GlassesSetting.CALL -> old.copy(callCurrent = target)
                GlassesSetting.SYSTEM -> old.copy(systemCurrent = target)
                else -> return false
            }
            if (old == next || volumePayload(next) == null) return false
            executor.execute(HeyCyanCommand.SetVolume(next)).getOrThrow()
            val actual = read(owner, HeyCyanCommand.GetVolume) { it.volumeState } ?: return false
            return actual.copy(timestampMs = next.timestampMs) == next
        } finally { lock.unlock() }
    }
}
