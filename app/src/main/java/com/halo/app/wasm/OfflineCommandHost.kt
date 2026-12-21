package com.halo.app.wasm

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal enum class CommandOutcome(val recovery: String) {
    FINISHED("The command exited successfully."),
    FAILED("The command failed. Review a corrected script before trying again."),
    OUTPUT_LIMIT("Reduce printed output and review again."),
    UNAVAILABLE("Check this installation's offline worker and bundled modules. No fallback was attempted."),
    REVIEW_REQUIRED("Review the current session, revision, language, source and input again."),
    TIME_LIMIT("Use a shorter command and review again."),
    LOST("The worker disconnected. Completion is unknown; nothing will be retried."),
    BUSY("Another reviewed command is active. Review again after it ends."),
    POLICY_DENIED("The current session does not permit this run."),
}
internal class CommandReceipt(val outcome: CommandOutcome, val output: String = "")

/** Not a ToolDescriptor. Only a live trusted review owner can supply confirmation and current policy. */
internal class OfflineCommandHost(context: Context, private val allows: (CommandDraft) -> Boolean) {
    private val app = context.applicationContext
    private val admission = CommandAdmission(SystemClock::elapsedRealtime)
    fun confirmed(draft: CommandDraft): UUID? = admission.confirmed(draft)
    fun revoke() = admission.revoke()

    suspend fun execute(id: UUID, current: CommandDraft): CommandReceipt = withContext(Dispatchers.Main.immediate) {
        val reviewed = admission.consume(id, current) ?: return@withContext CommandReceipt(CommandOutcome.REVIEW_REQUIRED)
        if (!CommandQualification.enabled) return@withContext CommandReceipt(CommandOutcome.UNAVAILABLE)
        if (Build.VERSION.SDK_INT < 29) return@withContext CommandReceipt(CommandOutcome.UNAVAILABLE)
        if (!active.compareAndSet(false, true)) return@withContext CommandReceipt(CommandOutcome.BUSY)
        val result = CompletableDeferred<CommandReceipt>()
        var bound = false
        var sent = false
        var worker: IOfflineCommand? = null
        val cb = object : ICommandReceipt.Stub() {
            override fun complete(status: Int, output: ByteArray) {
                val outcome = when (status) {
                    0 -> CommandOutcome.FINISHED
                    1 -> CommandOutcome.FAILED
                    2 -> CommandOutcome.OUTPUT_LIMIT
                    3 -> CommandOutcome.UNAVAILABLE
                    4 -> CommandOutcome.REVIEW_REQUIRED
                    5 -> CommandOutcome.TIME_LIMIT
                    else -> CommandOutcome.LOST
                }
                result.complete(if (output.size > 16384) CommandReceipt(CommandOutcome.LOST)
                    else CommandReceipt(outcome, output.decodeToString()))
            }
        }
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, service: IBinder) {
                if (sent || result.isCompleted) return // Android reconnect is never authorization to replay.
                sent = true
                try {
                    if (!allows(reviewed)) { result.complete(CommandReceipt(CommandOutcome.POLICY_DENIED)); return }
                    worker = IOfflineCommand.Stub.asInterface(service)
                    worker!!.execute(reviewed.language.wire, reviewed.source.encodeToByteArray(), reviewed.stdin.encodeToByteArray(), cb)
                } catch (_: Exception) { result.complete(CommandReceipt(CommandOutcome.LOST)) }
            }
            override fun onServiceDisconnected(name: ComponentName) { result.complete(CommandReceipt(CommandOutcome.LOST)) }
            override fun onBindingDied(name: ComponentName) { result.complete(CommandReceipt(CommandOutcome.LOST)) }
            override fun onNullBinding(name: ComponentName) { result.complete(CommandReceipt(CommandOutcome.UNAVAILABLE)) }
        }
        try {
            bound = app.bindIsolatedService(Intent(app, OfflineCommandService::class.java), Context.BIND_AUTO_CREATE,
                "b2" + id.toString().replace("-", ""), app.mainExecutor, connection)
            if (!bound) CommandReceipt(CommandOutcome.UNAVAILABLE)
            else withTimeoutOrNull(12_000) { result.await() } ?: CommandReceipt(CommandOutcome.TIME_LIMIT)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
          catch (_: Exception) { CommandReceipt(CommandOutcome.UNAVAILABLE) }
        finally {
            result.cancel()
            try { worker?.cancel() } catch (_: android.os.RemoteException) { }
            finally { try { if (bound) app.unbindService(connection) } finally { active.set(false) } }
        }
    }
    private companion object { val active = AtomicBoolean() }
}
