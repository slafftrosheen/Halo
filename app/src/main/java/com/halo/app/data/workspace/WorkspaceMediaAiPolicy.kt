package com.halo.app.data.workspace

import com.halo.app.data.AppDatabase
import com.halo.sdk.runtime.Storage
import com.halo.app.ai.PrivacyMode
import com.halo.app.ai.savedPrivacyMode
import com.halo.sdk.runtime.multimodal.MediaAssetRef
import com.halo.sdk.runtime.multimodal.MediaObjectPolicyResolver

/** User configuration only. Captures and probe payloads never enter preferences or backups. */
class WorkspaceMediaAiPolicy(private val database: AppDatabase, private val storage: Storage) : MediaObjectPolicyResolver {
    private val temporaryCloud = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val savedTemporary = java.util.Collections.synchronizedMap(java.util.WeakHashMap<String, String>())
    fun allowTemporaryCloud(refId: String, allow: Boolean) { if(allow) temporaryCloud.add(refId) else temporaryCloud.remove(refId) }
    fun associateSaved(refId: String, objectId: String) { savedTemporary[refId] = objectId; temporaryCloud.remove(refId) }
    // Cache/pending/interaction references may outlive the review lease. Never drop the saved
    // object policy while any existing reference still retains this opaque asset identity.
    fun releaseTemporary(refId: String) { temporaryCloud.remove(refId) }
    fun access(objectId: String): WorkspaceAiAccess =
        runCatching { WorkspaceAiAccess.valueOf(storage.getString("workspace_media_ai:$objectId") ?: "LOCAL_ONLY") }
            .getOrDefault(WorkspaceAiAccess.LOCAL_ONLY)
    fun hasExplicitAccess(objectId: String): Boolean = storage.getString("workspace_media_ai:$objectId") != null
    fun setAccess(objectId: String, access: WorkspaceAiAccess) { storage.putString("workspace_media_ai:$objectId", access.name) }

    /** A derived local copy never carries a source's cloud permission into a new identity. */
    internal fun protectCopy(target: String, sources: Collection<String>) {
        val excluded = sources.any { access(it) == WorkspaceAiAccess.EXCLUDE_FROM_AI }
        setAccess(target, if (excluded) WorkspaceAiAccess.EXCLUDE_FROM_AI else WorkspaceAiAccess.LOCAL_ONLY)
    }

    override suspend fun permits(ref: MediaAssetRef, isLocal: Boolean): Boolean {
        if (storage.savedPrivacyMode() == PrivacyMode.PRIVATE && !isLocal) return false
        if (storage.savedPrivacyMode() == PrivacyMode.CLOUD && ref.workspaceObjectId == null && savedTemporary[ref.id] == null) return true
        val id = ref.workspaceObjectId ?: savedTemporary[ref.id] ?: return isLocal || ref.id in temporaryCloud
        return permitsObject(id, isLocal)
    }
    suspend fun permitsObject(id: String, isLocal: Boolean): Boolean {
        val item = database.notebookDao().getWorkspaceObject(id) ?: return false
        if (item.lifecycle != "ACTIVE") return false
        return permitsActiveObject(id, isLocal)
    }

    /** Only for a row already restricted to ACTIVE by the authoritative workspace query. */
    internal fun permitsActiveObject(id: String, isLocal: Boolean): Boolean {
        // Privacy profiles may narrow transport; they never revoke a per-object exclusion.
        if (access(id) == WorkspaceAiAccess.EXCLUDE_FROM_AI) return false
        if (!isLocal && storage.savedPrivacyMode() == PrivacyMode.PRIVATE) return false
        // Explicit local-only choices include kept Kids projects; switching profiles is not
        // consent to upload them. Unset defaults may still follow the configured mode profile.
        if (hasExplicitAccess(id)) return access(id) == WorkspaceAiAccess.ALLOW_CONFIGURED_CLOUD || isLocal
        storage.savedPrivacyMode()?.let { return isLocal || it == PrivacyMode.CLOUD }
        return when (access(id)) {
            WorkspaceAiAccess.EXCLUDE_FROM_AI -> false
            WorkspaceAiAccess.LOCAL_ONLY -> isLocal
            WorkspaceAiAccess.ALLOW_CONFIGURED_CLOUD -> true
        }
    }
}
