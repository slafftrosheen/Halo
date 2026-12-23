package com.halo.app.wearables

import java.io.IOException
import java.net.*
import javax.net.SocketFactory

/** Only a private IPv4 address on the selected glasses link is eligible. Never resolve a supplied hostname. */
internal class StreamTarget private constructor(val uri: URI, val remote: Inet4Address, val port: Int) {
    companion object {
        fun parse(value: String) = parse(value, false)
        fun media(value: String) = parse(value, true)
        private fun parse(value: String, files: Boolean): StreamTarget {
            require(value.length in 1..1024 && value.all { it.code in 33..126 })
            val uri = URI(value)
            require(if (files) uri.scheme in setOf("http", "https") else uri.scheme == "rtsp")
            require(uri.rawUserInfo == null && uri.rawFragment == null)
            val host = requireNotNull(uri.host)
            val parts = host.split('.')
            require(parts.size == 4 && parts.all { it.toIntOrNull() in 0..255 && it.toInt().toString() == it })
            val address = InetAddress.getByAddress(parts.map { it.toInt().toByte() }.toByteArray()) as Inet4Address
            require(address.isSiteLocalAddress && !host.endsWith(".0") && !host.endsWith(".255"))
            val port = if (uri.port != -1) uri.port else if (files) 8080 else 554
            require(port in 1..65535 && uri.rawAuthority == if (uri.port < 0) host else "$host:$port")
            // URI.normalize retains leading /../ and ignores escaped dot segments.
            val path = uri.path.orEmpty()
            require(uri.normalize() == uri && path.split('/').none { it == "." || it == ".." })
            require('\\' !in path && path.none(Char::isISOControl) && uri.query.orEmpty().none(Char::isISOControl))
            require(listOf("%2f", "%5c", "%25").none { uri.rawPath.orEmpty().contains(it, ignoreCase = true) })
            return StreamTarget(uri, address, port)
        }
    }

    fun belongsTo(local: Inet4Address, prefix: Int): Boolean {
        if (prefix !in 16..30 || remote == local || !local.isSiteLocalAddress) return false
        fun bits(address: Inet4Address) = address.address.fold(0) { a, b -> (a shl 8) or (b.toInt() and 255) }
        val mask = -1 shl (32 - prefix)
        val ip = bits(remote)
        return (bits(local) and mask) == (ip and mask) && (ip and mask.inv()) !in setOf(0, mask.inv())
    }
}

internal enum class EyeLiveProfile(val p2p: Boolean, url: String, val needsStart: Boolean) {
    T(false, "rtsp://192.168.169.1/h264", false),
    SK(false, "rtsp://192.168.1.254/xxx.mov", true),
    DIRECT(true, "rtsp://192.168.49.207/xxx.mov", true);
    val target = StreamTarget.parse(url)
    companion object {
        fun from(project: String): EyeLiveProfile {
            require(project.matches(Regex("[a-zA-Z0-9_-]{1,4}")))
            return when {
                "SK" in project.uppercase() -> SK
                'T' in project.uppercase() -> T
                else -> DIRECT
            }
        }
    }
}

/** Media3 can reconnect, but may never redirect the socket off this device or into another network. */
internal class StreamSockets(private val target: StreamTarget, private val open: () -> Socket) : SocketFactory() {
    private fun connect(port: Int): Socket {
        val socket = open()
        return try {
            socket.connect(InetSocketAddress(target.remote, port), 6000)
            socket
        } catch (error: Exception) { socket.close(); throw error }
    }
    // OkHttp requests an unconnected socket. Only the file client uses this path,
    // with an exact-host DNS adapter, no proxy, redirects or connection reuse.
    override fun createSocket(): Socket {
        if (target.uri.scheme !in setOf("http", "https")) throw IOException("Unexpected stream socket")
        return open()
    }
    override fun createSocket(host: String, port: Int): Socket {
        if (host != target.uri.host || port != target.port) throw IOException("Stream endpoint changed")
        return connect(port)
    }
    override fun createSocket(host: InetAddress, port: Int) = createSocket(host.hostAddress ?: "", port)
    override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int): Socket =
        throw IOException("Unexpected stream binding")
    override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int): Socket =
        throw IOException("Unexpected stream binding")

    fun startEyeVideo() {
        check(target === EyeLiveProfile.SK.target || target === EyeLiveProfile.DIRECT.target)
        connect(80).use { socket ->
            socket.soTimeout = 5000
            socket.getOutputStream().write(("GET /?custom=1&cmd=3001&par=1 HTTP/1.1\r\n" +
                "Host: ${target.uri.host}\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII))
            val status = ByteArray(13)
            java.io.DataInputStream(socket.getInputStream()).readFully(status)
            check(String(status, Charsets.US_ASCII).matches(Regex("HTTP/1[.][01] 2[0-9]{2} ")))
        }
    }
}
