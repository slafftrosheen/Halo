package com.halo.drivers.heycyan.codec

import com.halo.drivers.heycyan.protocol.HeyCyanEvent
import com.halo.drivers.heycyan.protocol.HeyCyanMode
import java.util.UUID

/**
 * Characteristic-aware event router for HeyCyan devices.
 *
 * This router receives both characteristic UUID and payload, allowing it to
 * distinguish between different protocol families on different characteristics.
 */
class HeyCyanEventRouter(
    private val responseDecoder: HeyCyanResponseDecoder,
    private val structuralDecoder: HeyCyanStructuralDecoder = HeyCyanStructuralDecoder(),
    private val audioProbe: ((com.halo.drivers.heycyan.debug.AudioStreamPacket) -> Unit)? = null
) {

    fun decode(
        characteristicUuid: UUID,
        payload: ByteArray,
        timestampMillis: Long = System.currentTimeMillis()
    ): HeyCyanEvent {

        val rawFrame = RawHeyCyanFrame(
            timestampMillis = timestampMillis,
            direction = PacketDirection.RX,
            characteristicUuid = characteristicUuid,
            bytes = payload.copyOf()
        )

        /*
         * The de5bf729 stream has now been observed physically and
         * correlated with button interaction.
         */
        if (characteristicUuid == DE5BF729) {
            val decoded = structuralDecoder.decode(rawFrame)
            if (decoded.action == HeyCyanWireFrameCodec.ACTION_GLASSES_BATTERY &&
                (!decoded.isValidCrc || payload.size != 8 || decoded.payload.size != 2 ||
                    decoded.payload[0].toInt() !in 0..100 || decoded.payload[1].toInt() !in 0..1))
                return HeyCyanEvent.Unknown(characteristicUuid.toString(), payload.copyOf())
            if (decoded.actionFamily == HeyCyanActionFamily.DEVICE_INFO && decoded.isValidCrc &&
                payload.size == decoded.payloadLength + HeyCyanWireFrameCodec.HEADER_SIZE) {
                val info = responseDecoder.decode(payload) as? HeyCyanResponse.DeviceInfo
                if (info != null) {
                    val lengths = listOf(info.twsFwLength, info.twsHwLength, info.socFwLength, info.socHwLength)
                    if (lengths.all { it in 0..96 } && lengths.sum() == payload.size - 15 && lengths.sum() > 0) {
                        var offset = 15
                        val fields = lengths.map { size ->
                            String(payload, offset, size, Charsets.UTF_8).trimEnd('\u0000').also { offset += size }
                        }
                        if (fields.none { value -> value.any { it.isISOControl() || it == '\uFFFD' } })
                            return HeyCyanEvent.VersionUpdated(fields[1], fields[0], fields[3], fields[2])
                    }
                }
            }
            if (decoded.action == HeyCyanWireFrameCodec.ACTION_VOLUME_CONTROL && decoded.isValidCrc &&
                decoded.payload.size == 14 && payload.size == 20 && decoded.payload[0].toInt() == 1) {
                return HeyCyanEvent.VolumeChange(decoded.payload.copyOfRange(1, 14))
            }
            // Never interpret a write acknowledgement as a settings readback.
            val report = decoded.payload
            if (decoded.isValidCrc && payload.size == report.size + 6 && report.firstOrNull()?.toInt() == 1) {
                val settings = when (decoded.action) {
                    HeyCyanWireFrameCodec.ACTION_DEVICE_AI_VOICE, HeyCyanWireFrameCodec.ACTION_DEVICE_WEAR ->
                        if (report.size == 2 && report[1].toInt() in 0..1)
                            mapOf("enabled" to report[1].toInt()) else null
                    HeyCyanWireFrameCodec.ACTION_DEVICE_WEAR_SUPPORT ->
                        if (report.size in 3..5 && report[2].toInt() in 0..1 &&
                            (report.size < 4 || report[3].toInt() in 0..1))
                            mapOf("wearSupported" to (if (report.size < 4 || report[3].toInt() == 0) 1 else 0),
                                "volumeSupported" to (report.getOrNull(4)?.toInt()?.and(1) ?: 0),
                                "translateSupported" to report[2].toInt(),
                                "modelCode" to (report[1].toInt() and 255)) else null
                    else -> null
                }
                if (settings != null) return HeyCyanEvent.DecodedProprietaryFrame(
                    decoded.actionFamily, decoded.action, decoded.payloadLength, true,
                    decoded.raw.hex(), decoded.fields + settings)
            }
            if (decoded.actionFamily != HeyCyanActionFamily.UNKNOWN) {
                // Real A2 start/stop captures (HeyCyanRecordingCaptureTest),
                // corroborated by vendor SDK guide pp9-10. 00 is a busy response;
                // only the four observed FF acknowledgements establish these states.
                val p = decoded.payload
                if (decoded.actionFamily == HeyCyanActionFamily.GLASSES_CONTROL && decoded.isValidCrc &&
                    p.size == 5 && p[0] == 0x02.toByte() && p[1] == 0x01.toByte() && p[3] == 0xff.toByte()) {
                    val recording = when ((p[2].toInt() and 0xff) to (p[4].toInt() and 0xff)) {
                        0x02 to 0xff -> HeyCyanEvent.RecordingStateChanged(HeyCyanMode.VIDEO, true)
                        0x03 to 0x02 -> HeyCyanEvent.RecordingStateChanged(HeyCyanMode.VIDEO, false)
                        0x08 to 0xff -> HeyCyanEvent.RecordingStateChanged(HeyCyanMode.AUDIO, true)
                        0x0c to 0x08 -> HeyCyanEvent.RecordingStateChanged(HeyCyanMode.AUDIO, false)
                        else -> null
                    }
                    if (recording != null) return recording
                }
                // Vendor SDK guide p13 and the real A2 reply in
                // HeyCyanPendingInventoryCaptureTest: 02 04 carries unsynced counts.
                // Invalid frames remain observable below, never proof of an empty list.
                if (decoded.actionFamily == HeyCyanActionFamily.GLASSES_CONTROL && decoded.isValidCrc &&
                    decoded.payload.size >= 8 && decoded.payload[0] == 0x02.toByte() &&
                    decoded.payload[1] == 0x04.toByte()) {
                    val counts = responseDecoder.decode(payload) as? HeyCyanResponse.GlassControl.MediaCounts
                    if (counts != null) return HeyCyanEvent.MediaCountsUpdated(
                        counts.images, counts.videos, counts.records,
                        counts.images + counts.videos + counts.records, 0, 4)
                }
                if (decoded.actionFamily == HeyCyanActionFamily.AUDIO_STREAM) {
                    val p = decoded.payload
                    if (audioProbe != null) {
                    var trailingZeroes = 0
                    for (i in p.indices.reversed()) {
                        if (p[i] == 0.toByte()) trailingZeroes++ else break
                    }
                    val packet = com.halo.drivers.heycyan.debug.AudioStreamPacket(
                        timestampMs = timestampMillis,
                        payload = p,
                        length = p.size,
                        firstBytes = if (p.size >= 4) p.copyOfRange(0, 4) else p,
                        trailingZeroCount = trailingZeroes
                    )
                    audioProbe.invoke(packet)
                    }
                    return HeyCyanEvent.RawAudioFrame(p)
                }

                if (decoded.actionFamily == HeyCyanActionFamily.DEVICE_DATA_REPORTING && decoded.isValidCrc &&
                    payload.size == HeyCyanWireFrameCodec.HEADER_SIZE + decoded.payloadLength) {
                    if (decoded.payload.isNotEmpty()) {
                        when (decoded.payload[0]) {
                            0x02.toByte() -> return HeyCyanEvent.AiImageRecognition
                            0x03.toByte() -> if (p.getOrNull(1)?.toInt() == 1) return HeyCyanEvent.VoiceActivationStarted
                            0x04.toByte() -> return HeyCyanEvent.OtaProgress(decoded.payload.copyOfRange(1, decoded.payload.size))
                            0x08.toByte() -> if (decoded.payload.size >= 5) {
                                val ip = decoded.payload.copyOfRange(1, 5)
                                    .joinToString(".") { (it.toInt() and 0xFF).toString() }
                                return HeyCyanEvent.WifiDeviceIpReported(ip)
                            }
                            0x09.toByte() -> return HeyCyanEvent.WifiTransferError(
                                decoded.payload.getOrNull(1)?.toInt()?.and(0xFF) ?: -1,
                            )
                            0x05.toByte() -> if (p.size >= 3 && p[1].toInt() in 0..100 && p[2].toInt() in 0..1)
                                return HeyCyanEvent.BatteryUpdated(p[1].toInt(), p[2].toInt() == 1)
                            0x0A.toByte() -> return HeyCyanEvent.VoiceActivationEnded
                            0x0C.toByte() -> if (p.getOrNull(1)?.toInt() == 1) return HeyCyanEvent.VoicePlaybackPause
                            0x0D.toByte() -> if (p.getOrNull(1)?.toInt() == 1) return HeyCyanEvent.UnbindApp
                            0x0E.toByte() -> return HeyCyanEvent.MemoryInsufficient
                            0x12.toByte() -> if (decoded.isValidCrc && decoded.payload.size == 14 && payload.size == 20)
                                return HeyCyanEvent.VolumeChange(decoded.payload.copyOfRange(1, 14))
                        }
                    }
                }

                return HeyCyanEvent.DecodedProprietaryFrame(
                    actionFamily = decoded.actionFamily,
                    action = decoded.action,
                    length = decoded.payloadLength,
                    isValidCrc = decoded.isValidCrc,
                    rawHex = decoded.raw.hex(),
                    fields = if (decoded.isValidCrc && decoded.actionFamily == HeyCyanActionFamily.GLASSES_CONTROL &&
                        p.size == 5 && payload.size == 11) when (val limits = responseDecoder.decode(payload)) {
                        is HeyCyanResponse.GlassControl.Video -> decoded.fields + ("videoSeconds" to limits.duration)
                        is HeyCyanResponse.GlassControl.Recording -> decoded.fields + ("audioSeconds" to limits.duration)
                        else -> decoded.fields
                    } else decoded.fields
                )
            }
        }

        val decoded = responseDecoder.decode(payload)
        return when (decoded) {
            is HeyCyanResponse.Battery -> HeyCyanEvent.BatteryUpdated(decoded.level, decoded.charging)
            is HeyCyanResponse.ClassBluetooth -> HeyCyanEvent.Unknown(characteristicUuid.toString(), payload.copyOf())
            is HeyCyanResponse.GlassControl.P2pIp -> HeyCyanEvent.WiFiIpReceived(decoded.ip)
            is HeyCyanResponse.GlassControl.WorkType -> {
                if (decoded.errorCode != 0) {
                    HeyCyanEvent.WifiTransferError(decoded.errorCode)
                } else {
                    HeyCyanEvent.ModeChanged(decoded.glassWorkType)
                }
            }            is HeyCyanResponse.VoiceState -> {
                if (decoded.payload.isNotEmpty()) {
                    when (decoded.payload[0]) {
                        0x02.toByte() -> HeyCyanEvent.AiImageRecognition
                        0x03.toByte() -> HeyCyanEvent.VoiceActivationStarted
                        0x04.toByte() -> HeyCyanEvent.OtaProgress(decoded.payload.copyOfRange(1, decoded.payload.size))
                        0x08.toByte() -> {
                            if (decoded.payload.size >= 5) {
                                val ip = "${decoded.payload[1].toInt() and 0xFF}.${decoded.payload[2].toInt() and 0xFF}.${decoded.payload[3].toInt() and 0xFF}.${decoded.payload[4].toInt() and 0xFF}"
                                HeyCyanEvent.WifiDeviceIpReported(ip)
                            } else {
                                HeyCyanEvent.Unknown(characteristicUuid.toString(), payload.copyOf())
                            }
                        }
                        0x09.toByte() -> {
                            val code = if (decoded.payload.size >= 2) decoded.payload[1].toInt() and 0xFF else -1
                            HeyCyanEvent.WifiTransferError(code)
                        }
                        0x0A.toByte() -> HeyCyanEvent.VoiceActivationEnded
                        0x0C.toByte() -> HeyCyanEvent.VoicePlaybackPause
                        0x0D.toByte() -> HeyCyanEvent.UnbindApp
                        0x0E.toByte() -> HeyCyanEvent.MemoryInsufficient
                        0x12.toByte() -> HeyCyanEvent.Unknown(characteristicUuid.toString(), payload.copyOf())
                        else -> HeyCyanEvent.Unknown(characteristicUuid.toString(), payload.copyOf())
                    }
                } else {
                    HeyCyanEvent.Unknown(characteristicUuid.toString(), payload.copyOf())
                }
            }
            null, is HeyCyanResponse.Unknown -> HeyCyanEvent.Unknown(
                characteristicUuid = characteristicUuid.toString(),
                payload = payload.copyOf()
            )
            else -> HeyCyanEvent.Unknown(characteristicUuid.toString(), payload.copyOf())
        }
    }

    companion object {
        private val DE5BF729 =
            UUID.fromString("de5bf729-d711-4e47-af26-65e3012a5dc7")
    }
}
