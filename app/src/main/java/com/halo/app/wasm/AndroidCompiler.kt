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

    fun installed(context: Context, project: Boolean = false): Boolean = com.halo.app.BuildConfig.DEBUG && runCatching {
        val pm = context.packageManager
        pm.checkSignatures(context.packageName, PACKAGE) == PackageManager.SIGNATURE_MATCH &&
            pm.getServiceInfo(service, 0).enabled && pm.getPackageInfo(PACKAGE, 0).longVersionCode in (if (project) 3L..4L else 1L..4L)
    }.getOrDefault(false)

    class Result(val module: ByteArray?, val diagnostic: String = "")

    suspend fun compile(app: Context, draft: CommandDraft, allowed: () -> Boolean): Result {
        check(installed(app, draft.project != null) && !draft.language.bundled && draft.valid() && allowed())
        if (draft.project?.files?.keys?.any { it.endsWith("/crate.deps") || it.count { c -> c == '/' } > 1 } == true)
            check(app.packageManager.getPackageInfo(PACKAGE, 0).longVersionCode == 4L)
        val connected = CompletableDeferred<IBinder>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { connected.complete(binder) }
            override fun onServiceDisconnected(name: ComponentName) { connected.cancel() }
            override fun onNullBinding(name: ComponentName) { connected.completeExceptionally(IllegalStateException()) }
        }
        check(app.bindService(Intent().setComponent(service), connection, Context.BIND_AUTO_CREATE))
        try {
            val binder = withTimeoutOrNull(5000) { connected.await() } ?: error("No compiler")
            check(installed(app, draft.project != null) && allowed())
            val (reader, writer) = ParcelFileDescriptor.createPipe()
            ParcelFileDescriptor.AutoCloseInputStream(reader).use { stream ->
                writer.use {
                    val request = Parcel.obtain()
                    try {
                        val project = draft.project
                        request.writeInterfaceToken(if (project == null) CONTRACT else "com.halo.compiler.wasi.v2")
                        request.writeInt(draft.language.wire)
                        request.writeByteArray(project?.packet() ?: draft.source.encodeToByteArray())
                        writer.writeToParcel(request, 0)
                        val transaction = IBinder.FIRST_CALL_TRANSACTION + if (project == null) 0 else 1
                        check(binder.transact(transaction, request, null, IBinder.FLAG_ONEWAY))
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
