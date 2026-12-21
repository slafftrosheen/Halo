package com.halo.app.wasm

import android.app.Service
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.annotation.Keep
import java.io.DataInputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** One process, one command. No host descriptor, callback authority other than delivery of a receipt, or URI grants. */
class OfflineCommandService : Service() {
    private val taken = AtomicBoolean()
    private fun isolated() = Build.VERSION.SDK_INT >= 29 && Process.isIsolated() && Process.myUid() != applicationInfo.uid
    private fun stopWorker() { if (isolated()) Process.killProcess(Process.myPid()) }
    private fun authenticate() {
        if (!isolated() || Binder.getCallingUid() != applicationInfo.uid) throw SecurityException("Not the owning host")
    }
    private val endpoint = object : IOfflineCommand.Stub() {
        override fun cancel() { authenticate(); stopWorker() }
        override fun execute(language: Int, source: ByteArray, stdinBytes: ByteArray, result: ICommandReceipt) {
            authenticate()
            if (!CommandQualification.enabled) { result.complete(3, byteArrayOf()); stopWorker(); return }
            val module = CommandLanguage.entries.find { it.bundled && it.wire == language }
            if (module == null || source.size !in 1..32768 || source.contains(0.toByte()) || stdinBytes.size > 16384 || !taken.compareAndSet(false, true)) {
                result.complete(4, byteArrayOf()); return
            }
            val delivered = AtomicBoolean()
            fun reply(status: Int, bytes: ByteArray) {
                if (delivered.compareAndSet(false, true)) try { result.complete(status, bytes) } finally { stopWorker() }
            }
            try { result.asBinder().linkToDeath({ stopWorker() }, 0) }
            catch (_: android.os.RemoteException) { stopWorker(); return }
            thread(name = "b2-deadline", isDaemon = true) {
                Thread.sleep(8_000)
                reply(5, byteArrayOf())
                stopWorker()
            }
            thread(name = "b2-command") {
                try {
                    check(CommandNative.limitProcess())
                    val bytes = ByteArray(module.bytes)
                    DataInputStream(assets.open("b2/${module.asset}")).use { it.readFully(bytes); check(it.read() == -1) }
                    val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                    check(digest == module.sha256)
                    val frame = CommandNative.run(module, bytes, source, stdinBytes)
                    check(frame != null && frame.size in 1..16385 && frame[0].toInt() in 0..3)
                    reply(frame[0].toInt(), frame.copyOfRange(1, frame.size))
                } catch (_: Exception) { reply(3, byteArrayOf()) }
                  catch (_: LinkageError) { reply(3, byteArrayOf()) }
            }
        }
    }
    override fun onBind(intent: Intent): IBinder? = if (isolated()) endpoint else null
    override fun onUnbind(intent: Intent?): Boolean { stopWorker(); return false }
}

@Keep
private object CommandNative {
    init { System.loadLibrary("halo_b2") }
    private external fun installLimits(): Boolean
    fun limitProcess() = CommandQualification.enabled && Build.VERSION.SDK_INT >= 29 && Process.isIsolated() && installLimits()
    private external fun invoke(language: Int, module: ByteArray, source: ByteArray, stdin: ByteArray): ByteArray?
    fun run(language: CommandLanguage, module: ByteArray, source: ByteArray, stdin: ByteArray): ByteArray? {
        require(module.size == language.bytes && source.size in 1..32768 && stdin.size <= 16384)
        return invoke(language.wire, module, source, stdin)
    }
}
