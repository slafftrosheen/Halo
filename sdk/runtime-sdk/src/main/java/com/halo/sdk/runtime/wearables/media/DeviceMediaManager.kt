package com.halo.sdk.runtime.wearables.media

import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex

/** Device names/filenames are data, never paths or instructions. */
data class DeviceMediaEntry(val id: String, val name: String, val kind: String,
    val size: Long? = null, val createdAt: Long? = null)
data class DeviceMediaSelection(val token: String, val file: DeviceMediaEntry)
data class DeviceMediaDownload(val localPath: String, val sha256: String, val bytes: Long)
data class DeviceMediaSavedFile(val objectId: String, val sourceVersion: String, val name: String, val mimeType: String,
    val alreadyImported: Boolean = false, val inTrash: Boolean = false)
data class DeviceMediaState(val deviceId: String? = null, val sourceVersion: String = UUID.randomUUID().toString(),
    val files: List<DeviceMediaSelection> = emptyList(), val operationId: String? = null,
    val phase: String = "IDLE", val currentItem: Int = 0, val totalItems: Int = 0,
    val bytesReceived: Long = 0, val totalBytes: Long? = null,
    val saved: List<DeviceMediaSavedFile> = emptyList(), val failures: Int = 0,
    val failedFiles: List<DeviceMediaEntry> = emptyList(), val automatic: Boolean = false,
    val syncVersion: String? = null, val skippedLarge: Int = 0, val quietChecks: Int = 0, val finishedQuiet: Boolean = false) {
    val busy: Boolean get() = phase in setOf("CONNECTING", "LISTING", "WATCHING", "PAUSED", "DOWNLOADING", "SAVING", "CANCELLING")
    fun matchingFiles(kind: String = "ALL", query: String = ""): List<DeviceMediaSelection> {
        val term = query.trim()
        if (kind == "ALL" && term.isEmpty()) return files
        return files.filter { (kind == "ALL" || it.file.kind == kind) && it.file.name.contains(term, ignoreCase = true) }
    }
}
interface DeviceMediaSession {
    val files: List<DeviceMediaEntry>
    /** Wait for the next listing on the same connection. Never discover or reconnect here. */
    suspend fun nextFiles(): List<DeviceMediaEntry>? = null
    suspend fun download(file: DeviceMediaEntry, progress: (Long, Long?) -> Unit): DeviceMediaDownload
}
interface DeviceMediaTransport {
    suspend fun <T> withSession(deviceId: String, allowed: () -> Boolean, block: suspend (DeviceMediaSession) -> T): T
}
fun interface DeviceMediaImporter {
    suspend fun save(deviceId: String, source: DeviceMediaEntry, downloaded: DeviceMediaDownload,
        allowed: () -> Boolean): DeviceMediaSavedFile
}

/** A service grant is tied to this exact instance. No file names or credentials cross IPC. */
sealed interface DeviceMediaGrant {
    val deviceId: String
    val sourceVersion: String
}

class DeviceMediaWatch(override val deviceId: String, override val sourceVersion: String,
    kinds: Set<String>, val includeExisting: Boolean, val minutes: Int = 30,
    val fileLimit: Int = DeviceMediaManager.MAX_SELECTION, val maxMiB: Int = 256,
    val finishAfterBurst: Boolean = false) : DeviceMediaGrant {
    val maxBytes: Long get() = maxMiB * 1024L * 1024L
    private val hold = MutableStateFlow(false)
    val paused = hold.asStateFlow()
    fun setPaused(value: Boolean) { hold.value = value }
    val types: Set<String> = java.util.Collections.unmodifiableSet(LinkedHashSet(kinds))
    init {
        require(types.isNotEmpty() && types.all { it in setOf("PHOTO", "VIDEO", "AUDIO") })
        require(minutes in setOf(5, 15, 30))
        require(fileLimit in 1..DeviceMediaManager.MAX_SELECTION)
        require(maxMiB in setOf(10, 50, 256))
    }
}

class DeviceMediaBatch(override val deviceId: String, override val sourceVersion: String, selected: Set<String>) : DeviceMediaGrant {
    val tokens: Set<String> = java.util.Collections.unmodifiableSet(LinkedHashSet(selected))
    init { require(tokens.size in 1..DeviceMediaManager.MAX_SELECTION) }
}

/** One selected device transfer at a time. Completed Library saves survive a later
 * cancellation; partial downloads never become Library objects. No implicit reconnect,
 * inference, deletion, or restoration of interrupted work after process death. */
class DeviceMediaManager(private val transport: DeviceMediaTransport, private val importer: DeviceMediaImporter,
    private val canAccess: () -> Boolean, private val approved: (DeviceMediaGrant) -> Boolean = { false }) {
    private val workflow = Mutex()
    private val guard = Any()
    private val mutableState = MutableStateFlow(DeviceMediaState())
    val state: StateFlow<DeviceMediaState> = mutableState.asStateFlow()
    private var activeJob: Job? = null
    private fun version() = UUID.randomUUID().toString()
    private fun access(extra: () -> Boolean) { check(canAccess() && extra()) { "Device file access changed" } }
    private fun update(transform: (DeviceMediaState) -> DeviceMediaState) = synchronized(guard) { mutableState.value = transform(state.value) }

    suspend fun refresh(deviceId: String, allowed: () -> Boolean = { true }): DeviceMediaState {
        require(deviceId.length in 1..200 && deviceId.none(Char::isISOControl)); access(allowed)
        check(workflow.tryLock()) { "A device file operation is already running" }
        try {
            start(deviceId, "CONNECTING")
            transport.withSession(deviceId, { canAccess() && allowed() }) { session ->
                access(allowed)
                val files = validate(session.files)
                update { it.copy(sourceVersion = version(), files = files.map { file -> DeviceMediaSelection(version(), file) }, phase = "LISTING") }
            }
            access(allowed)
            update { it.copy(phase = "READY") }
            return state.value
        } catch (cancelled: CancellationException) { update { it.copy(phase = "CANCELLED", files = emptyList(), sourceVersion = version()) }; throw cancelled }
        catch (error: Exception) { update { it.copy(phase = "FAILED", files = emptyList(), sourceVersion = version()) }; throw error }
        finally { synchronized(guard) { activeJob = null }; workflow.unlock() }
    }
    suspend fun importSelected(deviceId: String, sourceVersion: String, tokens: Set<String>,
        allowed: () -> Boolean = { true }): DeviceMediaState =
        transferSelected(deviceId, sourceVersion, tokens, { canAccess() && allowed() }, null)

    suspend fun importApproved(batch: DeviceMediaGrant): DeviceMediaState =
        transferSelected(batch.deviceId, batch.sourceVersion, (batch as? DeviceMediaBatch)?.tokens.orEmpty(),
            { approved(batch) }, null, batch as? DeviceMediaWatch)

    /** The photo remains temporary. The receiver must consume it before the transport releases its staging file. */
    suspend fun reviewPhoto(deviceId: String, sourceVersion: String, token: String, allowed: () -> Boolean,
        receive: suspend (DeviceMediaEntry, DeviceMediaDownload) -> Unit): DeviceMediaState =
        transferSelected(deviceId, sourceVersion, setOf(token), { canAccess() && allowed() }, receive)

    private suspend fun transferSelected(deviceId: String, sourceVersion: String, tokens: Set<String>,
        allowed: () -> Boolean, review: (suspend (DeviceMediaEntry, DeviceMediaDownload) -> Unit)?,
        watch: DeviceMediaWatch? = null): DeviceMediaState {
        require(if (watch == null) tokens.size in 1..MAX_SELECTION else tokens.isEmpty() && review == null); check(allowed()) { "Device file access changed" }
        check(workflow.tryLock()) { "A device file operation is already running" }
        try {
            val before = state.value
            check(before.deviceId == deviceId && before.sourceVersion == sourceVersion && !before.busy) { "Refresh the selected device files" }
            if (watch != null) check(before.phase == "READY") { "Browse before starting automatic import" }
            val selected = tokens.map { token -> before.files.singleOrNull { it.token == token }?.file ?: error("Stale device file selection") }
            val limit = if (review == null) watch?.maxBytes ?: MAX_FILE_BYTES else com.halo.sdk.runtime.multimodal.ImageInputLimits().maxSourceBytes.toLong()
            if (review != null) require(selected.single().kind == "PHOTO") { "Choose an original photo" }
            check(selected.all { it.size == null || it.size in 1..limit }) { "Device file exceeds size limit" }
            start(deviceId, "CONNECTING", watch?.fileLimit ?: selected.size, retainFiles = true, syncVersion = watch?.sourceVersion)
            transport.withSession(deviceId, allowed) { session ->
                val current = validate(session.files).associateBy { it.id }
                check(selected.all { current[it.id] == it }) { "Device manifest changed; refresh before importing" }
                suspend fun copyOne(index: Int, file: DeviceMediaEntry) {
                    currentCoroutineContext().ensureActive(); check(allowed()) { "Device file access changed" }
                    update { it.copy(phase = "DOWNLOADING", currentItem = index + 1, bytesReceived = 0, totalBytes = file.size) }
                    try {
                        if (watch != null && (file.size ?: 0L) > limit) error("File too large")
                        val downloaded = session.download(file) { received, total ->
                            check(allowed()) { "Device file access changed" }
                            check(received in 0..limit && (total == null || total in 1..limit))
                            update { it.copy(bytesReceived = received, totalBytes = total) }
                        }
                        require(downloaded.bytes in 1..limit && downloaded.sha256.matches(Regex("[a-f0-9]{64}")))
                        if (watch != null && file.size != null) check(downloaded.bytes == file.size)
                        currentCoroutineContext().ensureActive(); check(allowed()) { "Device file access changed" }
                        if (review != null) review(file, downloaded)
                        else {
                            update { it.copy(phase = "SAVING") }
                            val saved = importer.save(deviceId, file, downloaded, allowed)
                            update { it.copy(saved = it.saved + saved) }
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) {
                        if (review != null) throw error
                        check(allowed()) { "Device file access changed" }
                        update { it.copy(failures = it.failures + 1, failedFiles = it.failedFiles + file) }
                    }
                }
                if (watch == null) {
                    selected.forEachIndexed { index, file -> copyOne(index, file) }
                } else {
                    val baseline = before.files.associate { it.file.id to it.file }
                    if (current != baseline) update { old ->
                        old.copy(files = current.values.map { DeviceMediaSelection(version(), it) })
                    }
                    val handled = mutableSetOf<String>()
                    val skipped = mutableSetOf<String>()
                    var idle = 0
                    var previous = baseline
                    var listing = current
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        check(allowed()) { "Automatic import stopped" }
                        val candidates = listing.values.filter { item ->
                            item.kind in watch.types && item.id !in handled && previous[item.id] == item &&
                                (item.id !in baseline || watch.includeExisting && baseline[item.id] == item)
                        }
                        val pending = listing.values.any { item ->
                            item.kind in watch.types && item.id !in handled && previous[item.id] != item &&
                                (item.id !in baseline || watch.includeExisting && baseline[item.id] == item)
                        }
                        val attemptsBefore = handled.size
                        for (item in candidates) {
                            if (watch.paused.value) break
                            if ((item.size ?: 0L) > limit) {
                                if (skipped.size < MAX_FILES && skipped.add(item.id))
                                    update { it.copy(skippedLarge = skipped.size) }
                                continue
                            }
                            copyOne(handled.size, item)
                            handled += item.id
                            if (handled.size >= watch.fileLimit) break
                        }
                        if (handled.size >= watch.fileLimit) break
                        if (watch.finishAfterBurst && handled.isNotEmpty()) {
                            idle = if (pending || attemptsBefore != handled.size || watch.paused.value) 0 else idle + 1
                            update { it.copy(quietChecks = idle, finishedQuiet = idle >= 4) }
                            if (idle >= 4) break
                        }
                        if (watch.paused.value) {
                            update { it.copy(phase = "PAUSED", currentItem = 0, bytesReceived = 0, totalBytes = null) }
                            watch.paused.first { !it }
                            check(allowed()) { "Automatic import stopped" }
                        }
                        update { it.copy(phase = "WATCHING", currentItem = 0, bytesReceived = 0, totalBytes = null) }
                        previous = listing
                        val fresh = session.nextFiles() ?: break
                        check(allowed()) { "Automatic import stopped" }
                        listing = validate(fresh).associateBy { it.id }
                        if (listing != previous) update { old ->
                            old.copy(sourceVersion = version(), files = fresh.map { DeviceMediaSelection(version(), it) })
                        }
                    }
                }
            }
            currentCoroutineContext().ensureActive(); check(allowed()) { "Device file access changed" }
            update { it.copy(phase = when {
                review != null -> "REVIEWED"
                it.failures == 0 -> "COMPLETED"
                else -> "PARTIAL"
            }) }
            return state.value
        } catch (cancelled: CancellationException) { update { it.copy(phase = "CANCELLED") }; throw cancelled }
        catch (error: Exception) {
            // An invalid/stale request before start must not overwrite an earlier receipt.
            if (state.value.busy) update { it.copy(phase = "FAILED") }
            throw error
        } finally { synchronized(guard) { activeJob = null }; workflow.unlock() }
    }
    private suspend fun start(deviceId: String, phase: String, total: Int = 0, retainFiles: Boolean = false, syncVersion: String? = null) {
        val job = currentCoroutineContext()[Job] ?: error("Transfer needs an owned job")
        synchronized(guard) {
            activeJob = job
            mutableState.value = DeviceMediaState(deviceId = deviceId, sourceVersion = version(),
                files = if (retainFiles) state.value.files else emptyList(), operationId = version(), phase = phase, totalItems = total, automatic = syncVersion != null,
                syncVersion = syncVersion)
        }
    }
    /** Cancellation is requested, not proof that a just-committed file was rolled back. */
    fun cancel(deviceId: String, operationId: String): Boolean = synchronized(guard) {
        if (!canAccess() || state.value.deviceId != deviceId || state.value.operationId != operationId || !state.value.busy) return false
        mutableState.value = state.value.copy(phase = "CANCELLING")
        activeJob?.cancel(CancellationException("Device file transfer cancelled by user"))
        true
    }
    private fun validate(files: List<DeviceMediaEntry>): List<DeviceMediaEntry> {
        require(files.size <= MAX_FILES && files.map { it.id }.toSet().size == files.size) { "Invalid or oversized device manifest" }
        files.forEach { file ->
            require(file.id.length in 1..512 && file.id.none(Char::isISOControl) && file.name.length in 1..255 && file.name.none(Char::isISOControl))
            require(file.name != "." && file.name != ".." && '/' !in file.name && '\\' !in file.name)
            require(file.kind in setOf("PHOTO", "VIDEO", "AUDIO", "UNKNOWN"))
            require(file.size == null || file.size > 0)
        }
        return files
    }
    companion object { const val MAX_FILES = 5000; const val MAX_SELECTION = 16; const val MAX_FILE_BYTES = 256L * 1024 * 1024 }
}
