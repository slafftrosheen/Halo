package com.halo.drivers.heycyan.protocol

enum class VideoRecordingState {
    IDLE,
    STARTING,
    RECORDING,
    STOPPING,
    ERROR,
    UNKNOWN
}

enum class AudioRecordingState {
    IDLE,
    RECORDING,
    ERROR
}

enum class DeviceHealthState {
    HEALTHY,
    WARNING_MEMORY_INSUFFICIENT,
    UNBOUND,
    ERROR
}

enum class WearState {
    WORN,
    NOT_WORN,
    UNKNOWN
}

data class VolumeState(
    val musicCurrent: Int = 0,
    val callCurrent: Int = 0,
    val systemCurrent: Int = 0,
    val timestampMs: Long = 0L,
    val musicRange: IntRange? = null,
    val callRange: IntRange? = null,
    val systemRange: IntRange? = null,
    val activeType: Int? = null,
)

data class HardwareInputState(
    val lastButton: String? = null,
    val lastTouchGesture: String? = null,
    val lastInputTimestampMs: Long? = null
)

data class HeyCyanTransportIdentity(
    val controlBleAddress: String,
    val classicAudioAddress: String? = null,
    val classicAudioName: String? = null
)

data class HeyCyanDeviceState(
    val connection: HeyCyanConnectionState =
        HeyCyanConnectionState.DISCONNECTED,

    val transportIdentity: HeyCyanTransportIdentity? = null,

    val battery: BatteryState? = null,

    val version: VersionInfo? = null,

    val mediaCounts: MediaCounts? = null,

    val mode: HeyCyanMode? = null,

    val rawMode: Int? = null,

    val wifiCredentials: WiFiCredentials? = null,

    /**
     * Latest device-reported HTTP transfer endpoint observed over the control channel.
     *
     * This is intentionally runtime-only state. It is not persisted and must not be
     * confused with the Android Wi-Fi/P2P group-owner address, which may be the phone.
     */
    val wifiIp: String? = null,

    val lastWifiTransferError: WifiTransferErrorState? = null,

    val transports: com.halo.drivers.heycyan.transport.HeyCyanTransportSnapshot =
        com.halo.drivers.heycyan.transport.HeyCyanTransportSnapshot(),

    val operation: com.halo.drivers.heycyan.capability.HeyCyanOperationState =
        com.halo.drivers.heycyan.capability.HeyCyanOperationState.Idle,

    val videoRecordingState: VideoRecordingState = VideoRecordingState.IDLE,

    val audioRecordingState: AudioRecordingState = AudioRecordingState.IDLE,

    val healthState: DeviceHealthState = DeviceHealthState.HEALTHY,

    val wearState: WearState = WearState.UNKNOWN,

    val volumeState: VolumeState? = null,
    val features: GlassesFeatures? = null,
    val voiceWake: DetectionReading? = null,
    val wearDetection: DetectionReading? = null,

    val hardwareInputState: HardwareInputState = HardwareInputState(),

    val lastEventAtMillis: Long? = null,
    val inventoryAtMillis: Long? = null,
    val recordingRevision: Long = 0,
    val videoLimitSeconds: Int? = null,
    val audioLimitSeconds: Int? = null,
)

data class GlassesFeatures(val wear: Boolean, val volume: Boolean, val translation: Boolean,
    val model: Int, val timestampMs: Long)

data class DetectionReading(val enabled: Boolean, val timestampMs: Long)

data class BatteryState(
    val level: Int,
    val charging: Boolean,
    val timestampMs: Long = System.currentTimeMillis()
)

data class VersionInfo(
    val hardware: String,
    val firmware: String,
    val wifiHardware: String,
    val wifiFirmware: String,
)

data class MediaCounts(
    val photos: Int,
    val videos: Int,
    val audio: Int,
    val mediaType: Int,
)

data class WiFiCredentials(
    val ssid: String,
    val password: String,
)

data class WifiTransferErrorState(
    val code: Int,
    val recoverability: WifiTransferRecoverability,
    val timestampMs: Long,
)

/**
 * Type alias for [MediaCounts] using the PR-025 semantic naming.
 */
typealias MediaInventory = MediaCounts
