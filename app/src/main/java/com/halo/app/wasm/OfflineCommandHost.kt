package com.halo.app.wasm

import android.content.Context
import android.os.Build
import android.os.SystemClock
import androidx.concurrent.futures.await
import androidx.javascriptengine.IsolateStartupParameters
import androidx.javascriptengine.JavaScriptSandbox
import java.io.DataInputStream
import java.security.MessageDigest
import java.security.SecureRandom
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
    fun available(language: CommandLanguage, project: Boolean = false) = sandboxAvailable() && (language.bundled || AndroidCompiler.installed(app, project))
    fun confirmed(draft: CommandDraft): UUID? = admission.confirmed(draft)
    fun revoke() = admission.revoke()

    suspend fun execute(id: UUID, current: CommandDraft): CommandReceipt = withContext(Dispatchers.Main.immediate) {
        val reviewed = admission.consume(id, current) ?: return@withContext CommandReceipt(CommandOutcome.REVIEW_REQUIRED)
        if (!available(reviewed.language, reviewed.project != null)) return@withContext CommandReceipt(CommandOutcome.UNAVAILABLE)
        if (!active.compareAndSet(false, true)) return@withContext CommandReceipt(CommandOutcome.BUSY)
        var dispatched = false
        try {
            withTimeoutOrNull(if (reviewed.language.bundled) 12_000L else 120_000L) {
                if (!allows(reviewed)) return@withTimeoutOrNull CommandReceipt(CommandOutcome.POLICY_DENIED)
                val compiled = if (reviewed.language.bundled) null else {
                    val result = AndroidCompiler.compile(app, reviewed) { allows(reviewed) }
                    if (!allows(reviewed)) return@withTimeoutOrNull CommandReceipt(CommandOutcome.POLICY_DENIED)
                    result.module ?: return@withTimeoutOrNull CommandReceipt(CommandOutcome.FAILED, result.diagnostic)
                }
                val assets = withContext(Dispatchers.IO) { loadAssets(reviewed.language, compiled) }
                JavaScriptSandbox.createConnectedInstanceAsync(app).await().use { sandbox ->
                    if (!supportsCommands(sandbox)) return@withTimeoutOrNull CommandReceipt(CommandOutcome.UNAVAILABLE)
                    val limits = IsolateStartupParameters().apply {
                        setMaxHeapSizeBytes(192L * 1024 * 1024)
                        setMaxEvaluationReturnSizeBytes(32769)
                    }
                    sandbox.createIsolate(limits).use { isolate ->
                        if (!allows(reviewed)) return@withTimeoutOrNull CommandReceipt(CommandOutcome.POLICY_DENIED)
                        isolate.provideNamedData("image", assets.image)
                        isolate.provideNamedData("random", assets.entropy)
                        isolate.provideNamedData("source", if (compiled == null) (reviewed.project?.program() ?: reviewed.source).encodeToByteArray() else byteArrayOf())
                        isolate.provideNamedData("stdin", reviewed.stdin.encodeToByteArray())
                        val result = withTimeoutOrNull(8_000) {
                            dispatched = true
                            decodeCommandFrame(isolate.evaluateJavaScriptAsync(assets.adapter).await())
                        } ?: CommandReceipt(CommandOutcome.TIME_LIMIT)
                        if (allows(reviewed)) result else CommandReceipt(CommandOutcome.POLICY_DENIED)
                    }
                }
            } ?: CommandReceipt(CommandOutcome.TIME_LIMIT)
        } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
          catch (_: Exception) { CommandReceipt(if (dispatched) CommandOutcome.LOST else CommandOutcome.UNAVAILABLE) }
          finally { active.set(false) }
    }

    private class Assets(val image: ByteArray, val adapter: String, val entropy: ByteArray)

    private fun loadAssets(language: CommandLanguage, compiled: ByteArray?): Assets {
        fun read(name: String, length: Int, expected: String): ByteArray {
            val bytes = ByteArray(length)
            DataInputStream(app.assets.open("b2/$name")).use { it.readFully(bytes); check(it.read() == -1) }
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            check(digest == expected)
            return bytes
        }
        val adapter = read("command.js", 7143, "ebf11fea271afbfda6a98d4694633997b934674fbe6dfc78b3e18735ba2f4f01")
        return Assets(compiled ?: read(language.asset, language.bytes, language.sha256), adapter.decodeToString(),
            ByteArray(16384).also { SecureRandom().nextBytes(it) })
    }

    private fun supportsCommands(sandbox: JavaScriptSandbox): Boolean = listOf(
        JavaScriptSandbox.JS_FEATURE_ISOLATE_TERMINATION,
        JavaScriptSandbox.JS_FEATURE_PROMISE_RETURN,
        JavaScriptSandbox.JS_FEATURE_PROVIDE_CONSUME_ARRAY_BUFFER,
        JavaScriptSandbox.JS_FEATURE_WASM_COMPILATION,
        JavaScriptSandbox.JS_FEATURE_ISOLATE_MAX_HEAP_SIZE,
        JavaScriptSandbox.JS_FEATURE_EVALUATE_WITHOUT_TRANSACTION_LIMIT,
    ).all(sandbox::isFeatureSupported)

    private companion object { val active = AtomicBoolean() }
}

// Beta only. The native worker has a separate, closed qualification gate.
internal fun sandboxAvailable(): Boolean = com.halo.app.BuildConfig.DEBUG && Build.VERSION.SDK_INT >= 29 &&
    runCatching { JavaScriptSandbox.isSupported() }.getOrDefault(false)

internal fun decodeCommandFrame(frame: String): CommandReceipt {
    val invalid = CommandReceipt(CommandOutcome.LOST)
    if (frame.length !in 1..32769 || frame.length % 2 == 0) return invalid
    val outcome = when (frame.first()) {
        '0' -> CommandOutcome.FINISHED
        '1' -> CommandOutcome.FAILED
        '2' -> CommandOutcome.OUTPUT_LIMIT
        else -> return invalid
    }
    val bytes = ByteArray(frame.length / 2)
    for (i in bytes.indices) {
        val high = frame[2 * i + 1].digitToIntOrNull(16) ?: return invalid
        val low = frame[2 * i + 2].digitToIntOrNull(16) ?: return invalid
        bytes[i] = (high * 16 + low).toByte()
    }
    return CommandReceipt(outcome, bytes.decodeToString())
}
