package com.halo.drivers.heycyan.protocol

class HeyCyanDeviceStateReducer {

    fun reduce(
        state: HeyCyanDeviceState,
        event: HeyCyanEvent,
        timestamp: Long,
    ): HeyCyanDeviceState {

        return when (event) {

            is HeyCyanEvent.BatteryUpdated ->
                state.copy(
                    battery = BatteryState(
                        level = event.level,
                        charging = event.isCharging,
                        timestampMs = timestamp,
                    ),
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.VersionUpdated ->
                state.copy(
                    version = VersionInfo(
                        hardware = event.hardwareVersion,
                        firmware = event.firmwareVersion,
                        wifiHardware = event.wifiHardwareVersion,
                        wifiFirmware = event.wifiFirmwareVersion,
                    ),
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.MediaCountsUpdated ->
                state.copy(
                    inventoryAtMillis = timestamp,
                    mediaCounts = MediaCounts(
                        photos = event.photoCount,
                        videos = event.videoCount,
                        audio = event.audioCount,
                        mediaType = event.mediaType,
                    ),
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.RecordingStateChanged -> {
                val mode = if (event.recording) event.mode else state.mode.takeUnless { it == event.mode }
                state.copy(
                    mode = mode,
                    recordingRevision = state.recordingRevision + 1,
                    rawMode = state.rawMode.takeIf { mode == state.mode },
                    videoRecordingState = if (event.mode == HeyCyanMode.VIDEO)
                        (if (event.recording) VideoRecordingState.RECORDING else VideoRecordingState.IDLE)
                        else state.videoRecordingState,
                    audioRecordingState = if (event.mode == HeyCyanMode.AUDIO)
                        (if (event.recording) AudioRecordingState.RECORDING else AudioRecordingState.IDLE)
                        else state.audioRecordingState,
                    lastEventAtMillis = timestamp,
                )
            }

            is HeyCyanEvent.ModeChanged -> {
                val mappedMode = HeyCyanMode.fromValue(event.mode)
                val videoState = when (mappedMode) {
                    HeyCyanMode.VIDEO -> VideoRecordingState.RECORDING
                    HeyCyanMode.PHOTO, HeyCyanMode.AUDIO -> VideoRecordingState.IDLE
                    else -> state.videoRecordingState
                }
                val audioState = when (mappedMode) {
                    HeyCyanMode.AUDIO -> AudioRecordingState.RECORDING
                    HeyCyanMode.PHOTO, HeyCyanMode.VIDEO -> AudioRecordingState.IDLE
                    else -> state.audioRecordingState
                }
                state.copy(
                    mode = mappedMode,
                    recordingRevision = if (mappedMode != state.mode) state.recordingRevision + 1 else state.recordingRevision,
                    rawMode = event.mode,
                    videoRecordingState = videoState,
                    audioRecordingState = audioState,
                    lastEventAtMillis = timestamp,
                )
            }

            is HeyCyanEvent.WiFiHotspotReady ->
                state.copy(
                    wifiCredentials = WiFiCredentials(
                        ssid = event.ssid,
                        password = event.password,
                    ),
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.WiFiIpReceived ->
                state.copy(
                    wifiIp = event.ip.takeIf(::isValidIpv4),
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.WifiDeviceIpReported ->
                state.copy(
                    wifiIp = event.ip.takeIf(::isValidDeviceIpv4),
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.WifiTransferError ->
                state.copy(
                    lastWifiTransferError = WifiTransferErrorState(
                        code = event.code,
                        recoverability = event.recoverability,
                        timestampMs = timestamp,
                    ),
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.MemoryInsufficient ->
                state.copy(
                    healthState = DeviceHealthState.WARNING_MEMORY_INSUFFICIENT,
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.UnbindApp ->
                state.copy(
                    healthState = DeviceHealthState.UNBOUND,
                    connection = HeyCyanConnectionState.DISCONNECTED,
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.DecodedProprietaryFrame -> {
                if (event.isValidCrc && event.fields["payloadByte0"] == 1) {
                    val flag = event.fields["enabled"]
                    if (event.length == 2 && flag in setOf(0, 1)) {
                        val value = DetectionReading(flag == 1, timestamp)
                        when (event.action) {
                            HeyCyanCommandCatalog.ACTION_DEVICE_AI_VOICE ->
                                return state.copy(voiceWake = value, lastEventAtMillis = timestamp)
                            HeyCyanCommandCatalog.ACTION_DEVICE_WEAR ->
                                return state.copy(wearDetection = value, lastEventAtMillis = timestamp)
                        }
                    }
                    if (event.action == HeyCyanCommandCatalog.ACTION_DEVICE_WEAR_SUPPORT && event.length in 3..5) {
                        val model = event.fields["modelCode"] ?: return state
                        return state.copy(features = GlassesFeatures(event.fields["wearSupported"] == 1,
                            event.fields["volumeSupported"] == 1, event.fields["translateSupported"] == 1,
                            model, timestamp), lastEventAtMillis = timestamp)
                    }
                }
                // Preserve the original frame. These values come from the vendor response decoder.
                val video = event.fields["videoSeconds"]?.takeIf { it in 1..65535 }
                val audio = event.fields["audioSeconds"]?.takeIf { it in 1..65535 }
                if (!event.isValidCrc || event.actionFamily != com.halo.drivers.heycyan.codec.HeyCyanActionFamily.GLASSES_CONTROL ||
                    (video == null) == (audio == null)) state
                else state.copy(videoLimitSeconds = video ?: state.videoLimitSeconds,
                    audioLimitSeconds = audio ?: state.audioLimitSeconds, lastEventAtMillis = timestamp)
            }

            is HeyCyanEvent.VolumeChange -> {
                // SDK volume offsets 10/14/18, after removing six header bytes and one report byte.
                if (event.payload.size != 13) return state
                fun byte(i: Int) = event.payload[i].toInt() and 0xff
                if (byte(0) != 1 || byte(4) != 2 || byte(8) != 3) return state
                for (i in listOf(3, 7, 11)) if (byte(i) !in byte(i - 2)..byte(i - 1)) return state
                val vol = VolumeState(byte(3), byte(7), byte(11), timestamp,
                    musicRange = byte(1)..byte(2), callRange = byte(5)..byte(6),
                    systemRange = byte(9)..byte(10), activeType = byte(12))
                state.copy(
                    volumeState = vol,
                    lastEventAtMillis = timestamp,
                )
            }

            is HeyCyanEvent.ButtonPressed ->
                state.copy(
                    hardwareInputState = HardwareInputState(
                        lastButton = event.type.name,
                        lastInputTimestampMs = timestamp
                    ),
                    lastEventAtMillis = timestamp,
                )

            is HeyCyanEvent.Ready,
            is HeyCyanEvent.AiImageData,
            is HeyCyanEvent.AiImageRecognition,
            is HeyCyanEvent.OtaProgress,
            is HeyCyanEvent.VoicePlaybackPause,
            is HeyCyanEvent.ObservedProprietaryFrame,
            is HeyCyanEvent.RawAudioFrame,
            is HeyCyanEvent.VoiceActivationStarted,
            is HeyCyanEvent.VoiceActivationEnded,
            is HeyCyanEvent.Unknown ->
                state.copy(
                    lastEventAtMillis = timestamp,
                )
        }
    }

    private fun isValidIpv4(value: String): Boolean {
        val parts = value.split('.')
        return parts.size == 4 && parts.all { part ->
            part.toIntOrNull()?.let { octet -> octet in 0..255 } == true
        }
    }

    private fun isValidDeviceIpv4(value: String): Boolean {
        val octets = value.split('.')
        if (octets.size != 4) return false
        return octets.all { part ->
            part.isNotEmpty() && part.length <= 3 && part.all(Char::isDigit) &&
                part.toIntOrNull() in 0..255
        } && value != "0.0.0.0" && value != "255.255.255.255"
    }
}
