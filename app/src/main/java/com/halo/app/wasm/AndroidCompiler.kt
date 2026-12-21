package com.halo.app.wasm

import android.content.*
import android.content.pm.PackageManager
import android.os.*
import kotlinx.coroutines.*
import java.io.DataInputStream

/** No implicit intent resolution, user-supplied paths, flags, stdin or transcript metadata. */
internal object AndroidCompiler {
    private const val PACKAGE = "com.halo.compiler"
    private const val CONTRACT = "com.halo.compiler.wasi.v1"
    private val service = ComponentName(PACKAGE, "$PACKAGE.CompileService")

    fun installed(context: Context): Boolean = com.halo.app.BuildConfig.DEBUG && runCatching {
        val pm = context.packageManager
        pm.checkSignatures(context.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH &&
            pm.getServiceInfo(service, 0).enabled && pm.getPackageInfo(PACKAGE, 0).longVersionCode == 1L
    }.getOrDefault(false)

    class Result(val module: ByteArray?, val diagnostic: String = "")

    suspend fun compile(app: Context, draft: CommandDraft, allowed: () -> Boolean): Result {
        check(installed(app) && !draft.language.bundled && draft.valid() && allowed())
        val connected = CompletableDeferred<IBinder>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { connected.complete(binder) }
            override fun onServiceDisconnected(name: ComponentName) { connected.cancel() }
            override fun onNullBinding(name: ComponentName) { connected.completeExceptionally(IllegalStateException()) }
        }
        check(app.bindService(Intent().setComponent(service), connection, Context.BIND_AUTO_CREATE))
        try {
            val binder = withTimeoutOrNull(5000) { connected.await() } ?: error("No compiler")
            check(installed(app) && allowed())
            val (reader, writer) = ParcelFileDescriptor.createPipe()
            ParcelFileDescriptor.AutoCloseInputStream(reader).use { stream ->
                writer.use {
                    val request = Parcel.obtain()
                    try {
                        request.writeInterfaceToken(CONTRACT)
                        request.writeInt(draft.language.wire)
                        request.writeByteArray(draft.source.encodeToByteArray())
                        writer.writeToParcel(request, 0)
                        check(binder.transact(IBinder.FIRST_CALL_TRANSACTION, request, null, IBinder.FLAG_ONEWAY))
                    } finally { request.recycle() }
                }
                return withContext(Dispatchers.IO) {
                    val fd = android.system.StructPollfd().apply {
                        this.fd = reader.fileDescriptor
                        events = android.system.OsConstants.POLLIN.toShort()
                    }
                    val input = DataInputStream(stream)
                    while (android.system.Os.poll(arrayOf(fd), 100) == 0) currentCoroutineContext().ensureActive()
                    val length = input.readInt()
                    require(length in -16384..8388608 && length != 0)
                    val data = ByteArray(kotlin.math.abs(length))
                    input.readFully(data)
                    if (length < 0) Result(null, data.decodeToString()) else Result(data)
                }
            }
        } finally { app.unbindService(connection) }
    }
}
