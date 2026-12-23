package com.halo.app.wearables

import com.halo.sdk.runtime.wearables.media.*
import java.io.*
import java.net.InetAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import okhttp3.*

/** One user-selected link. Never poll, redirect or reconnect over the phone's default route. */
internal class NativeFileTransport(
    private val id: String,
    private val link: LiveLink,
    private val catalog: NativeMediaCatalog,
    private val root: File,
    private val connected: () -> Boolean,
) : DeviceMediaTransport, Closeable {
    private val client = OkHttpClient.Builder().proxy(Proxy.NO_PROXY)
        .socketFactory(link.sockets)
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                if (hostname != link.target.uri.host) throw UnknownHostException("Unexpected file host")
                return listOf(link.target.remote)
            }
        }).followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS)).protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(6, TimeUnit.SECONDS).readTimeout(12, TimeUnit.SECONDS).build()

    override fun close() {
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }

    private suspend fun <T> read(item: DeviceMediaEntry?, allowed: () -> Boolean,
        consume: (InputStream, Long?, () -> Unit) -> T): T = coroutineScope {
        val job = currentCoroutineContext()
        fun checkAccess() {
            job.ensureActive()
            check(allowed() && connected()) { "File connection expired" }
        }
        checkAccess()
        val url = catalog.url(link.target, item)
        check(url.host == link.target.uri.host && url.port == link.target.port)
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
            .header("Connection", "close").apply {
                if (catalog == NativeMediaCatalog.TUNE) header("User-Agent", "TSClient/1.0")
            }.get().build()
        val call = client.newCall(request)
        val monitor = launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try {
                while (isActive && connected() && allowed()) delay(300)
            } finally { call.cancel() }
        }
        try {
            call.execute().use { response ->
                checkAccess()
                check(response.code == 200 && response.header("Content-Range") == null)
                val body = requireNotNull(response.body)
                val length = body.contentLength().takeIf { it >= 0L }
                consume(body.byteStream(), length, ::checkAccess)
            }
        } finally { monitor.cancel() }
    }

    override suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean,
        block: suspend (DeviceMediaSession) -> T): T = withContext(Dispatchers.IO) {
        check(deviceId == id && connected() && allowed())
        suspend fun list() = read(null, allowed) { input, size, guard ->
            val limit = NativeMediaCatalog.MAX_MANIFEST
            require(size == null || size in 0L..limit.toLong())
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                guard()
                val count = input.read(buffer)
                if (count < 0) break
                require(bytes.size() + count <= limit)
                bytes.write(buffer, 0, count)
            }
            catalog.parse(bytes.toByteArray().decodeToString(throwOnInvalidSequence = true))
        }
        var listing = list()
        val folder = File(root, UUID.randomUUID().toString())
        check(folder.mkdirs())
        try {
            block(object : DeviceMediaSession {
                override val files = listing
                override suspend fun nextFiles(): List<DeviceMediaEntry> {
                    delay(15_000)
                    return list().also { listing = it }
                }

                override suspend fun download(file: DeviceMediaEntry,
                    progress: (Long, Long?) -> Unit): DeviceMediaDownload {
                    check(file in listing)
                    return read(file, allowed) { input, size, guard ->
                        val total = size ?: file.size
                        require(total == null || total in 1..DeviceMediaManager.MAX_FILE_BYTES)
                        require(file.size == null || size == null || file.size == size)
                        val destination = File(folder, UUID.randomUUID().toString())
                        val hash = MessageDigest.getInstance("SHA-256")
                        var copied = 0L
                        destination.outputStream().buffered().use { output ->
                            val bytes = ByteArray(64 * 1024)
                            while (true) {
                                guard()
                                val count = input.read(bytes)
                                if (count < 0) break
                                copied += count
                                require(copied <= DeviceMediaManager.MAX_FILE_BYTES && (total == null || copied <= total))
                                hash.update(bytes, 0, count)
                                output.write(bytes, 0, count)
                                progress(copied, total)
                            }
                        }
                        guard()
                        require(copied > 0 && (total == null || copied == total))
                        val digest = hash.digest().joinToString("") { "%02x".format(it) }
                        DeviceMediaDownload(destination.absolutePath, digest, copied)
                    }
                }
            })
        } finally { folder.deleteRecursively() }
    }
}
