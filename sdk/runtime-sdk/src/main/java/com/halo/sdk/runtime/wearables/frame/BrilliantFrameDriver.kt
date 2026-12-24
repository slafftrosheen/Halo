package com.halo.sdk.runtime.wearables.frame

import com.halo.sdk.runtime.wearables.*
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Frame REPL adapter, deliberately separate from Brilliant Labs Halo.
 * It never sends break/reset, installs scripts, changes callbacks,
 * or starts display/audio streams. A busy user program requires explicit user action.
 */
class BrilliantFrameDriver(
    override val deviceId: String,
    private val linkFactory: () -> NativeByteLink,
    private val requestTimeoutMs: Long = 8_000,
    private val connectionTimeoutMs: Long = 60_000,
) : NativeDeviceDriver {
    override val protocolId = "BRILLIANT_FRAME"
    override val supportedActions: Set<NativeAction> get() {
        val basic = setOf(NativeAction.BATTERY, NativeAction.DEVICE_INFO)
        val capacity = active.get()?.link?.maxWriteBytes ?: return basic
        val needed = FrameStatusProtocol.command(FrameStatusProtocol.Query.DIRECTION, "0".repeat(32)).size
        return if (capacity >= needed && state.value.stage == NativeStage.READY) basic + NativeAction.ORIENTATION else basic
    }
    private class Pending(val decoder: FrameStatusProtocol.Reply, val result: CompletableDeferred<String>)
    private class PhotoPending(val exchange: FramePhoto.Exchange, val result: CompletableDeferred<ByteArray>)
    private class Attempt(val link: NativeByteLink) {
        val pending = AtomicReference<Pending?>(null)
        val photo = AtomicReference<PhotoPending?>(null)
        val cleaned = AtomicBoolean(false)
        var reader: Job? = null
        var monitor: Job? = null
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val workflow = Mutex()
    private val guard = Any()
    private val disposed = AtomicBoolean(false)
    private val active = AtomicReference<Attempt?>(null)
    private val mutableState = MutableStateFlow(NativeSnapshot(cameraAvailable = false))
    override val state: StateFlow<NativeSnapshot> = mutableState.asStateFlow()

    override suspend fun connect() = workflow.withLock {
        check(!disposed.get()) { "Frame owner was disposed" }
        require(deviceId.isNotBlank())
        if (state.value.stage == NativeStage.READY && active.get()?.link?.connected?.value == true) return@withLock
        val attempt = Attempt(linkFactory())
        check(active.compareAndSet(null, attempt)) { "Previous Frame connection is not retired" }
        publish(attempt) { NativeSnapshot(stage = NativeStage.CONNECTING, cameraAvailable = false) }
        try {
            attempt.reader = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    attempt.link.incoming.collect { packet ->
                        if (active.get() === attempt && packet.channel == "command") {
                            attempt.photo.get()?.let { pending ->
                                pending.exchange.accept(packet.bytes)?.let { pending.result.complete(it) }
                            }
                            attempt.pending.get()?.let { pending ->
                                pending.decoder.append(packet.bytes)?.let { pending.result.complete(it) }
                            }
                        }
                    }
                    retire(attempt, IOException("Frame notification stream ended"))
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) { retire(attempt, error) }
            }
            attempt.monitor = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                var connected = false
                attempt.link.connected.collect { value ->
                    if (value) connected = true
                    else if (connected) retire(attempt, IOException("Frame disconnected"))
                }
            }
            withTimeout(connectionTimeoutMs) { attempt.link.open() }
            requireActive(attempt)
            publish(attempt) { it.copy(stage = NativeStage.HANDSHAKE) }
            information(attempt)
            battery(attempt)
            publish(attempt) { it.copy(stage = NativeStage.READY) }
            requireActive(attempt)
        } catch (error: Exception) { retire(attempt, error); throw error }
    }

    override suspend fun execute(action: NativeAction, expectedVersion: String?, requestAllowed: () -> Boolean): NativeReceipt = workflow.withLock {
        require(action in supportedActions) { "Frame adapter currently supports status only" }
        val attempt = active.get() ?: error("Frame is disconnected")
        synchronized(guard) {
            requireActive(attempt)
            check(state.value.stage == NativeStage.READY)
            if (!requestAllowed() || expectedVersion != null && expectedVersion != state.value.sourceVersion) throw NativeRequestRejected()
            mutableState.value = state.value.copy(orientation = null, sourceVersion = UUID.randomUUID().toString())
        }
        try {
            when (action) {
                NativeAction.BATTERY -> battery(attempt, requestAllowed)
                NativeAction.DEVICE_INFO -> information(attempt, requestAllowed)
                NativeAction.ORIENTATION -> {
                    val sample = FrameStatusProtocol.direction(query(attempt, FrameStatusProtocol.Query.DIRECTION, requestAllowed))
                    if (!requestAllowed()) throw NativeRequestRejected()
                    publish(attempt) { it.copy(orientation = sample) }
                }
                else -> error("Unsupported Frame command")
            }
            NativeReceipt(NativeConfirmation.RECEIVED)
        } catch (error: Exception) { retire(attempt, error); throw error }
    }

    // Never opt into unattended requests. Each shutter needs a fresh foreground confirmation.
    override suspend fun captureAiPhoto(): ByteArray = throw UnsupportedOperationException("Open Frame photo in Devices")

    val supportsPhotoReview: Boolean get() = state.value.stage == NativeStage.READY &&
        (active.get()?.link?.maxWriteBytes ?: 0) >= FramePhoto.MIN_PAYLOAD

    suspend fun takeReviewedPhoto(version: String, allowed: () -> Boolean, settings: FrameSettings = FrameSettings(),
        progress: (Int) -> Unit): ByteArray = workflow.withLock {
        val attempt = requireNotNull(active.get())
        synchronized(guard) {
            requireActive(attempt)
            check(supportsPhotoReview && state.value.model == "Frame" && allowed() && state.value.sourceVersion == version)
            mutableState.value = state.value.copy(sourceVersion = UUID.randomUUID().toString())
        }
        try {
            withTimeout(60_000) {
                FramePhoto.take(attempt.link.maxWriteBytes, settings, progress) { request ->
                    exchange(attempt, request, allowed)
                }
            }
        } catch (error: Exception) { retire(attempt, error); throw error }
    }

    private suspend fun exchange(attempt: Attempt, exchange: FramePhoto.Exchange,
        allowed: () -> Boolean): ByteArray {
        requireActive(attempt)
        check(exchange.command.size <= attempt.link.maxWriteBytes)
        val pending = PhotoPending(exchange, CompletableDeferred())
        check(attempt.photo.compareAndSet(null, pending))
        return try {
            withTimeout(requestTimeoutMs) {
                ensureActive()
                check(allowed())
                attempt.link.write(exchange.command)
                pending.result.await().also { requireActive(attempt); check(allowed()) }
            }
        } finally {
            attempt.photo.compareAndSet(pending, null)
            pending.result.cancel()
        }
    }

    /** One explicitly approved readout. A clear only targets the original live link. */
    suspend fun showReviewedPage(version: String, page: String, allowed: () -> Boolean): Unit = workflow.withLock {
        val attempt = requireNotNull(active.get())
        val draw = FrameReadout.draw(page)
        synchronized(guard) {
            requireActive(attempt)
            check(supportsPhotoReview && state.value.model == "Frame" && allowed() &&
                state.value.sourceVersion == version && draw.command.size <= attempt.link.maxWriteBytes)
            mutableState.value = state.value.copy(sourceVersion = UUID.randomUUID().toString())
        }
        try {
            var dispatched = false
            try {
                check(exchange(attempt, draw) { allowed().also { dispatched = dispatched || it } }
                    .decodeToString() == "true")
                repeat(40) { check(allowed()); delay(100) }
            } finally {
                if (dispatched) withContext(NonCancellable) {
                    withTimeout(3_000) {
                        check(exchange(attempt, FrameReadout.clear()) { active.get() === attempt }
                            .decodeToString() == "true")
                    }
                }
            }
        } catch (error: Exception) { retire(attempt, error); throw error }
    }

    private suspend fun information(attempt: Attempt, allowed: () -> Boolean = { true }) {
        val model = query(attempt, FrameStatusProtocol.Query.HARDWARE, allowed)
        check(model == "Frame") { "Selected device is not a Brilliant Labs Frame" }
        val firmware = FrameStatusProtocol.firmware(query(attempt, FrameStatusProtocol.Query.FIRMWARE, allowed))
        publish(attempt) { it.copy(model = model, firmware = firmware) }
    }
    private suspend fun battery(attempt: Attempt, allowed: () -> Boolean = { true }) {
        val value = FrameStatusProtocol.battery(query(attempt, FrameStatusProtocol.Query.BATTERY, allowed))
        publish(attempt) { it.copy(batteryPercent = value) }
    }
    private suspend fun query(attempt: Attempt, query: FrameStatusProtocol.Query, allowed: () -> Boolean): String {
        requireActive(attempt)
        val token = UUID.randomUUID().toString().replace("-", "")
        val bytes = FrameStatusProtocol.command(query, token)
        check(bytes.size <= attempt.link.maxWriteBytes) { "Frame needs a larger negotiated BLE MTU for status queries" }
        val pending = Pending(FrameStatusProtocol.Reply(token), CompletableDeferred())
        check(attempt.pending.compareAndSet(null, pending))
        try {
            check(allowed()) { "Frame access changed" }
            return withTimeout(requestTimeoutMs) {
                attempt.link.write(bytes)
                pending.result.await().also { requireActive(attempt) }
            }
        } finally { attempt.pending.compareAndSet(pending, null); pending.result.cancel() }
    }
    private fun requireActive(attempt: Attempt) {
        check(active.get() === attempt && attempt.link.connected.value) { "Frame connection changed" }
    }
    private fun publish(attempt: Attempt, update: (NativeSnapshot) -> NativeSnapshot) = synchronized(guard) {
        if (active.get() === attempt) mutableState.value = update(state.value).copy(sourceVersion = UUID.randomUUID().toString())
    }
    override suspend fun disconnect() {
        val previous = synchronized(guard) {
            val old = active.getAndSet(null)
            mutableState.value = NativeSnapshot(cameraAvailable = false)
            old
        }
        previous?.let { cleanup(it, CancellationException("Frame disconnected")) }
    }
    override suspend fun dispose() { disposed.set(true); disconnect(); scope.cancel() }
    private suspend fun retire(attempt: Attempt, error: Exception) {
        synchronized(guard) {
            if (active.compareAndSet(attempt, null)) mutableState.value = NativeSnapshot(stage = NativeStage.ERROR, cameraAvailable = false,
                error = if (error is TimeoutCancellationException) "Frame did not answer. It may be running another app; Halo will not interrupt it."
                    else "Frame status connection failed. Check the selected model, pairing and REPL availability.")
        }
        cleanup(attempt, error)
    }
    private suspend fun cleanup(attempt: Attempt, error: Exception) = withContext(NonCancellable) {
        if (!attempt.cleaned.compareAndSet(false, true)) return@withContext
        attempt.pending.getAndSet(null)?.result?.completeExceptionally(error)
        attempt.photo.getAndSet(null)?.result?.completeExceptionally(error)
        try { withTimeout(5_000) { attempt.link.close() } } catch (_: Exception) { }
        attempt.reader?.cancel()
        attempt.monitor?.cancel()
    }
}
