package com.halo.app.ui.workspace

import com.halo.app.data.studio.*
import com.halo.app.ui.screens.notebook.InkBrushSelection
import com.halo.sdk.runtime.ink.InkCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Coalesces complete stroke snapshots, never deltas; external edits stop the session instead of being overwritten. */
internal class StudioInkSession(val initial: StudioProject, val layerId: String, projects: StudioProjectRepository,
    scope: CoroutineScope, onCommitted: (StudioProject) -> Unit, private val onFailure: () -> Unit) {
    val brush = InkBrushSelection()
    val ownerToken: String = java.util.UUID.randomUUID().toString()
    private val project get() = initial
    private val mutableFailed = MutableStateFlow(false)
    val failed = mutableFailed.asStateFlow()
    private val mutableDelayed = MutableStateFlow(false)
    val delayed = mutableDelayed.asStateFlow()
    private data class Snapshot(val sequence: Long, val encoded: String)
    private var latest = Snapshot(0L, requireNotNull(initial.session.current.layers.find { it.id == layerId }).ink)
    private data class PersistedInk(val sequence: Long, val revision: Long)
    val currentInk: String get() = latest.encoded
    private val committed = MutableStateFlow(PersistedInk(0, initial.revision))
    /** Revision written by this input owner, never advanced by unrelated Room emissions. */
    val persistedRevision: Long get() = committed.value.revision
    private val pending = Channel<Snapshot>(Channel.CONFLATED)
    init {
        var revision = project.revision
        var layer = requireNotNull(project.session.current.layers.find { it.id == layerId })
        require(layer.kind == StudioLayerKind.INK && !layer.editLocked)
        scope.launch {
            try {
                for (snapshot in pending) {
                    val updated = projects.apply(project.id, revision, StudioCommand.Replace(layer.copy(ink = snapshot.encoded)))
                    revision = updated.revision
                    layer = requireNotNull(updated.session.current.layers.find { it.id == layerId })
                    committed.value = PersistedInk(snapshot.sequence, updated.revision)
                    if (snapshot.sequence == latest.sequence) mutableDelayed.value = false
                    onCommitted(updated)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { pending.close(); mutableFailed.value = true; onFailure() }
        }
    }
    fun submit(encoded: String) {
        if (InkCodec.decode(encoded) == null) { mutableFailed.value = true; onFailure(); return }
        latest = Snapshot(latest.sequence + 1, encoded)
        if (pending.trySend(latest).isFailure) { mutableFailed.value = true; onFailure() }
    }
    suspend fun awaitPersisted(): Boolean {
        // Undo can return to the same bytes while a previous stroke is still writing.
        val expected = latest.sequence
        return withTimeoutOrNull(10_000) {
            combine(committed, failed) { saved, failed -> saved.sequence >= expected || failed }.first { it }
            !failed.value && latest.sequence == expected && committed.value.sequence == expected
        } ?: false
    }
    suspend fun readyToLeave(): Boolean {
        mutableDelayed.value = false
        val persisted = awaitPersisted()
        if (!persisted && !mutableFailed.value) mutableDelayed.value = true
        return persisted
    }
    fun draft(): StudioDocument {
        val layer = requireNotNull(initial.session.current.layers.find { it.id == layerId })
        return initial.session.current.apply(StudioCommand.Replace(layer.copy(ink = latest.encoded)))
    }
    /** Completed queued edits are drained by the existing worker; dismissal never replays a failed write. */
    fun finish() { pending.close() }
}
