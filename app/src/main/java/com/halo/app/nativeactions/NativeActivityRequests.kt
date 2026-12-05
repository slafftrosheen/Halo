package com.halo.app.nativeactions

import com.halo.cognition.language.NativePhotoStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.transformLatest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Ephemeral ownership: after process death an old activity cannot replay an action. */
internal object NativeActivityRequests {
    data class Receipt(val completed: Boolean, val details: String, val objectId: String? = null,
        val completionUnknown: Boolean = false) {
        init { require(!completed || !completionUnknown) }
    }
    data class Observation(val receipt: Receipt?, val pending: Boolean)
    data class PhotoOwner(val conversationId: String, val interactionId: String)
    data class PhotoResult(val status: NativePhotoStatus, val requestId: String? = null, val objectId: String? = null)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<Receipt>>()
    private val receipts = LinkedHashMap<String, Receipt>()
    private val sharingOrigins = ConcurrentHashMap<String, com.halo.sdk.provider.RemoteDispatchProvenance>()
    private val deadlines = ConcurrentHashMap<String, Long>()
    private val photoOwners = mutableMapOf<String, PhotoOwner>()
    private val latestPhotoIds = LinkedHashMap<String, String>()
    private val changes = MutableStateFlow(0L)

    @Synchronized fun create(provenance: com.halo.sdk.provider.RemoteDispatchProvenance? =
        com.halo.sdk.provider.RemoteDispatchContext.provenance.get(),
        photoOwner: PhotoOwner? = null): Pair<String, CompletableDeferred<Receipt>> {
        pending.keys.filter { !active(it) }.forEach(::cancel)
        check(pending.size < 32) { "Too many pending native requests" }
        val id = UUID.randomUUID().toString()
        val result = CompletableDeferred<Receipt>()
        check(pending.putIfAbsent(id, result) == null)
        deadlines[id] = System.nanoTime() + 600_000_000_000L
        provenance?.let { sharingOrigins[id] = it.copy(categories = it.categories.toSet()) }
        photoOwner?.let { owner ->
            photoOwners[id] = owner
            latestPhotoIds.remove(owner.conversationId)
            latestPhotoIds[owner.conversationId] = id
            if (latestPhotoIds.size > 64) latestPhotoIds.remove(latestPhotoIds.keys.first())
            changes.value++
        }
        return id to result
    }
    @Synchronized fun active(id: String): Boolean = pending[id]?.isActive == true &&
        deadlines[id]?.let { System.nanoTime() - it < 0 } == true
    @Synchronized fun complete(id: String, result: Receipt) {
        if (active(id)) {
            if (receipts.size >= 64) {
                val evicted = receipts.keys.first()
                receipts.remove(evicted)
                photoOwners.remove(evicted)
            }
            receipts[id] = result
            pending.remove(id)?.complete(result)
        } else {
            pending.remove(id)?.cancel()
            if (id !in receipts) photoOwners.remove(id)
        }
        deadlines.remove(id)
        sharingOrigins.remove(id)
        changes.value++
    }
    @Synchronized fun remoteProvenance(id: String): com.halo.sdk.provider.RemoteDispatchProvenance? =
        sharingOrigins[id].takeIf { active(id) }
    @Synchronized fun observe(id: String) = Observation(receipts[id], active(id))
    @Synchronized fun photoOwner(id: String): PhotoOwner? = photoOwners[id]

    @Synchronized fun latestPhoto(conversationId: String): PhotoResult {
        val id = latestPhotoIds[conversationId] ?: return PhotoResult(NativePhotoStatus.UNKNOWN)
        return photo(id, conversationId).copy(requestId = id)
    }

    /** A lost newest request must never make an older photo look like the answer. */
    @Synchronized fun photo(id: String, conversationId: String, interactionId: String? = null): PhotoResult {
        val owner = photoOwners[id] ?: return PhotoResult(NativePhotoStatus.UNKNOWN)
        if (owner.conversationId != conversationId || (interactionId != null && owner.interactionId != interactionId)) {
            return PhotoResult(NativePhotoStatus.UNKNOWN)
        }
        val receipt = receipts[id]
        return when {
            receipt?.completed == true && !receipt.objectId.isNullOrBlank() ->
                PhotoResult(NativePhotoStatus.SAVED, id, receipt.objectId)
            receipt?.completed == false && !receipt.completionUnknown -> PhotoResult(NativePhotoStatus.NOT_SAVED, id)
            active(id) -> PhotoResult(NativePhotoStatus.WAITING, id)
            else -> PhotoResult(NativePhotoStatus.UNKNOWN, id)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun watchPhoto(id: String, conversationId: String, interactionId: String?): Flow<PhotoResult> =
        changes.transformLatest {
            val current = photo(id, conversationId, interactionId)
            emit(current)
            if (current.status == NativePhotoStatus.WAITING) {
                val deadline = deadlines[id] ?: return@transformLatest
                delay(((deadline - System.nanoTime()) / 1_000_000L + 1L).coerceAtLeast(1L))
                emit(photo(id, conversationId, interactionId))
            }
        }

    @Synchronized fun cancel(id: String) {
        deadlines.remove(id)
        sharingOrigins.remove(id)
        pending.remove(id)?.cancel()
        if (id !in receipts) photoOwners.remove(id)
        changes.value++
    }
    @Synchronized fun cancelAll() { pending.keys.toList().forEach(::cancel) }
}
