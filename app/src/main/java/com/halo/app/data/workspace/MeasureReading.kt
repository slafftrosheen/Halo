package com.halo.app.data.workspace

import com.halo.app.BuildConfig
import com.halo.app.data.ObjectProvenance
import com.halo.app.data.notebook.WorkspaceObjectEntity
import org.json.JSONObject

/** The reviewed text belongs to this single managed JPEG revision. Never interpret image bytes or names. */
internal object MeasureReading {
    const val SOURCE_PREFIX = "halo-measure:v1/"
    private const val MAX_TEXT = 16_384 // Includes up to 120 localized wall descriptions.
    private val digest = Regex("[a-f0-9]{64}")

    fun provenance(id: String, version: String, text: String): ObjectProvenance {
        require(WorkspaceActionIds.isValid(id) && digest.matches(version))
        require(text.isNotBlank() && text.length <= MAX_TEXT)
        return ObjectProvenance(id, SOURCE_PREFIX + id, version, JSONObject().put("reviewedText", text).toString())
    }

    fun read(row: WorkspaceObjectEntity, file: WorkspaceFileEntity, source: ObjectProvenance, version: String): String? {
        val id = row.id
        if (row.type != "FILE" || row.source != "USER_CREATED" || row.contentRef != "file:$id" ||
            file.objectId != id || source.objectId != id || source.sourceId != SOURCE_PREFIX + id ||
            file.mimeType != "image/jpeg" || file.ownership != ContentOwnership.HALO_OWNED.name ||
            file.availability != WorkspaceFileAvailability.OWNED_LOCAL.name || file.ownedCopyPath.isNullOrBlank() ||
            !file.uri.startsWith("content://${BuildConfig.APPLICATION_ID}.captures/workspace-owned/$id/") ||
            !digest.matches(version) || file.sha256 != version || source.revision != version) return null
        if (source.metadata.length > MAX_TEXT * 6 + 32) return null
        val text = runCatching { JSONObject(source.metadata).opt("reviewedText") as? String }.getOrNull()
        return text?.takeIf { it.isNotBlank() && it.length <= MAX_TEXT }
    }
}
