package com.halo.app.capture

import com.halo.sdk.runtime.wearables.media.DeviceMediaState
import com.halo.sdk.runtime.wearables.media.DeviceMediaWatch

/** Process-only totals survive radio teardown. No paths, file tokens or media. */
internal data class SyncSummary(val finished: Long, val phase: String, val added: Int, val existing: Int,
    val trash: Int, val skipped: Int, val failed: Int, val finishedQuiet: Boolean = false) {
    companion object {
        fun from(watch: DeviceMediaWatch, state: DeviceMediaState): SyncSummary? {
            if (state.deviceId != watch.deviceId || state.syncVersion != watch.sourceVersion ||
                !state.automatic || state.phase !in setOf("CANCELLED", "FAILED", "PARTIAL", "COMPLETED")) return null
            return SyncSummary(System.currentTimeMillis(), state.phase,
                state.saved.count { !it.alreadyImported && !it.inTrash },
                state.saved.count { it.alreadyImported && !it.inTrash },
                state.saved.count { it.inTrash }, state.skippedLarge, state.failures, state.finishedQuiet)
        }
    }
}
