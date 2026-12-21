package com.halo.app.data.workspace

import com.halo.app.data.AppDatabase
import com.halo.app.data.ObjectProvenance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

internal data class ScanOriginal(val noteId: String, val digest: String, val attachmentId: String) {
    init {
        require(WorkspaceActionIds.isValid(noteId) && digest.matches(Regex("[a-f0-9]{64}")))
        require(WorkspaceActionIds.isValid(attachmentId))
    }

    suspend fun checkCurrent(db: AppDatabase, policy: WorkspaceMediaAiPolicy?): NoteAttachment {
        check(db.notebookDao().getWorkspaceObject(noteId)?.lifecycle == "ACTIVE")
        check(policy?.permitsObject(noteId, true) != false)
        val meta = JSONObject(requireNotNull(db.workspaceContextDao().provenanceMetadata(noteId)))
        check(meta.optString("quality") == "ORIGINAL" && meta.optString("sha256") == digest)
        return requireNotNull(db.workspaceAssetDao().attachment(noteId, attachmentId)).also {
            check(it.type == "IMAGE" && it.storageType == "APP_OWNED")
        }
    }
}

internal suspend fun NotebookAssetRepository.openScanOriginal(db: AppDatabase, policy: WorkspaceMediaAiPolicy?,
    id: String, digest: String): Pair<ScanOriginal, ByteArray> = withContext(Dispatchers.IO) {
    val image = observe(id).first().single { it.type == "IMAGE" }
    val original = ScanOriginal(id, digest, image.id)
    check(image == original.checkCurrent(db, policy))
    val bytes = readImage(image)
    val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    check(actual == digest && image == original.checkCurrent(db, policy))
    original to bytes
}

internal data class ScanSheetSource(val original: ScanOriginal?, val column: Int, val header: Boolean, val revision: Long) {
    fun provenance(sheetId: String, request: String): ObjectProvenance {
        val fields = JSONObject().put("operation", "scan-sheet-v1").put("scanRequest", request)
            .put("column", column).put("header", header).put("sheetRevision", revision)
        original?.let { fields.put("attachmentId", it.attachmentId) }
        return ObjectProvenance(sheetId, original?.noteId ?: "manual-scan", original?.digest ?: request, fields.toString())
    }

    companion object {
        fun read(origin: ObjectProvenance): ScanSheetSource? {
            val fields = JSONObject(origin.metadata)
            if (fields.optString("operation") != "scan-sheet-v1") return null
            return ScanSheetSource(if (fields.has("attachmentId")) ScanOriginal(origin.sourceId, origin.revision,
                fields.getString("attachmentId")) else null, fields.getInt("column"), fields.getBoolean("header"),
                fields.getLong("sheetRevision"))
        }
    }
}
