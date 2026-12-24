package com.halo.sdk.runtime.wearables.frame

import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlinx.coroutines.delay

enum class FrameResolution(val pixels: Int) { STANDARD(512), LARGE(720) }
enum class FramePan(val offset: Int) { NEGATIVE(-140), CENTER(0), POSITIVE(140) }
data class FrameSettings(val resolution: FrameResolution = FrameResolution.STANDARD, val pan: FramePan = FramePan.CENTER)

/** Single-shot REPL operations from the Frame Lua camera API. The only variable
 * bytes in a command are a fresh token, bounded read length and enumerated camera options. */
internal object FramePhoto {
    const val MIN_PAYLOAD = 180
    private const val MAX_BYTES = 512 * 1024
    private fun tag() = "~P" + UUID.randomUUID().toString().replace("-", "") + ":"

    class Exchange(operation: String, val binary: Boolean = false, draw: Boolean = false) {
        private val token = tag()
        private val prefix = byteArrayOf(1) + token.toByteArray(Charsets.US_ASCII)
        val command = (if (draw) "$operation;print('${token}true:P~')"
            else if (binary) "frame.bluetooth.send('$token'..($operation or ''))"
            else "print('$token'..tostring($operation)..':P~')").toByteArray(Charsets.US_ASCII)
        private var line = ""
        fun accept(packet: ByteArray): ByteArray? {
            require(packet.size <= 512)
            if (binary) {
                if (packet.size < prefix.size || prefix.indices.any { packet[it] != prefix[it] }) return null
                return packet.copyOfRange(prefix.size, packet.size)
            }
            if (packet.firstOrNull() == 1.toByte()) return null
            line += packet.toString(Charsets.ISO_8859_1)
            val index = line.indexOf(token)
            if (index < 0) { line = line.takeLast(token.length - 1); return null }
            line = line.substring(index)
            val end = line.indexOf(":P~", token.length)
            if (end < 0) { require(line.length <= token.length + 7); return null }
            val value = line.substring(token.length, end)
            require(value == "true" || value == "false")
            return value.toByteArray()
        }
    }

    suspend fun take(capacity: Int, settings: FrameSettings, progress: (Int) -> Unit, send: suspend (Exchange) -> ByteArray): ByteArray {
        require(capacity >= MIN_PAYLOAD)
        suspend fun success(op: String) = send(Exchange(op)).decodeToString() == "true"
        repeat(10) {
            check(success("(function() frame.camera.auto{} return true end)()"))
            delay(100)
        }
        check(success("(function() frame.camera.capture{resolution=${settings.resolution.pixels},quality='HIGH',pan=${settings.pan.offset}} return true end)()"))
        repeat(30) {
            delay(100)
            if (success("frame.camera.image_ready()")) return read(capacity, progress, send)
        }
        error("Frame did not finish capture")
    }

    private suspend fun read(capacity: Int, progress: (Int) -> Unit, send: suspend (Exchange) -> ByteArray): ByteArray {
        val chunk = minOf(capacity, 509) - 40
        val image = ByteArrayOutputStream()
        repeat(4096) {
            val part = send(Exchange("frame.camera.read(math.min($chunk,frame.bluetooth.max_length()-40))", true))
            if (part.isEmpty()) {
                val jpeg = image.toByteArray()
                require(jpeg.size >= 4 && jpeg[0] == 0xff.toByte() && jpeg[1] == 0xd8.toByte() &&
                    jpeg[jpeg.lastIndex - 1] == 0xff.toByte() && jpeg.last() == 0xd9.toByte())
                return jpeg
            }
            require(part.size <= chunk && image.size() + part.size <= MAX_BYTES)
            image.write(part)
            progress(image.size())
        }
        error("Frame exceeded the packet limit")
    }
}
