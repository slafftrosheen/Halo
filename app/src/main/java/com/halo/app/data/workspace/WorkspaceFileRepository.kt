package com.halo.app.data.workspace

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.halo.app.data.AppDatabase
import com.halo.app.data.ObjectProvenance
import com.halo.app.data.notebook.WorkspaceObjectEntity
import com.halo.app.data.notebook.WorkspaceObjectId
import com.halo.app.data.notebook.WorkspaceObjectLifecycle
import com.halo.app.data.notebook.WorkspaceObjectSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import androidx.room.withTransaction
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class WorkspaceFile(
    val objectId: WorkspaceObjectId,
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long?,
    val permissionMode: FilePermissionMode,
    val ownership: ContentOwnership,
    val availability: WorkspaceFileAvailability,
    val sha256: String?,
    /** Stable existing Workspace row version when no content hash is available. */
    val version: String? = sha256,
)

interface WorkspaceFileRepository {
    suspend fun importFile(
        uri: Uri,
        displayName: String? = null,
        mimeType: String? = null,
        sizeBytes: Long? = null,
        source: WorkspaceObjectSource = WorkspaceObjectSource.IMPORT
    ): WorkspaceFile

    /** Enroll one reviewed local layered source together with its new Studio project. */
    suspend fun importLayeredSource(name: String, mime: String, bytes: ByteArray,
        attach: suspend (WorkspaceFile) -> Unit): WorkspaceFile = error("Layered import unavailable")

    /** Publish new local bytes through the canonical managed-file owner; never replace a source. */
    suspend fun createManagedFile(displayName: String, mimeType: String, bytes: ByteArray,
        sourceObjectId: String, sourceRevision: String, metadata: String,
        published: suspend (WorkspaceFile) -> Unit = {},
        validateSource: suspend () -> Unit = {}): WorkspaceFile =
        error("Managed-file creation is unavailable")

    suspend fun getFile(objectId: WorkspaceObjectId): WorkspaceFile?
    fun observeFile(id: WorkspaceObjectId): Flow<WorkspaceFile?> = observeFiles().map { list -> list.firstOrNull { it.objectId == id } }
    fun observeCanvasFiles(canvasId: String): Flow<List<WorkspaceFile>> = kotlinx.coroutines.flow.flowOf(emptyList())
    fun observeFiles(): Flow<List<WorkspaceFile>>
    suspend fun keepLocalCopy(objectId: WorkspaceObjectId): WorkspaceFile
    suspend fun keepLocalCopyBounded(objectId: WorkspaceObjectId, maxBytes: Long): WorkspaceFile {
        require(getFile(objectId)?.sizeBytes?.let { it <= maxBytes } == true) { "Cannot establish a bounded local copy" }
        return keepLocalCopy(objectId)
    }
    /** Compare the observed version under the same owner lock as relink/copy, before reading bytes. */
    suspend fun pinLocalCopy(objectId: WorkspaceObjectId, expectedVersion: String, maxBytes: Long): WorkspaceFile =
        error("Version-bound local copy is unavailable")
    suspend fun relink(objectId: WorkspaceObjectId, uri: Uri): WorkspaceFile
    suspend fun reconcileAvailability()
}

class RoomWorkspaceFileRepository(
    private val context: Context,
    private val db: AppDatabase,
    private val ownedRoot: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val ownedUri: (File) -> Uri = { file -> FileProvider.getUriForFile(context, "${context.packageName}.captures", file) },
) : WorkspaceFileRepository {
    private val copyMutex = Mutex()

    override suspend fun importFile(
        uri: Uri,
        displayName: String?,
        mimeType: String?,
        sizeBytes: Long?,
        source: WorkspaceObjectSource
    ): WorkspaceFile {
        val resolver = context.contentResolver
        var permissionPersisted = false

        try {
            resolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
            permissionPersisted = true
        } catch (_: SecurityException) {
            // Permission couldn't be persisted, URI can still be used for transient reading
        }

        var resolvedName = displayName
        var resolvedSize = sizeBytes
        var resolvedMime = mimeType ?: resolver.getType(uri) ?: "application/octet-stream"

        if (resolvedName == null || resolvedSize == null) {
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (resolvedName == null && nameIdx != -1) {
                        resolvedName = cursor.getString(nameIdx)
                    }
                    if (resolvedSize == null && sizeIdx != -1 && !cursor.isNull(sizeIdx)) {
                        resolvedSize = cursor.getLong(sizeIdx)
                    }
                }
            }
        }

        val finalName = resolvedName?.ifBlank { null } ?: uri.lastPathSegment ?: "Imported File"
        val id = newId()
        val timestamp = now()

        val objectEntity = WorkspaceObjectEntity(
            id = id,
            type = "FILE",
            title = finalName,
            createdAt = timestamp,
            updatedAt = timestamp,
            source = source.name,
            lifecycle = WorkspaceObjectLifecycle.ACTIVE.name,
            inInbox = true,
            indexingState = "READY",
            contentRef = "file:$id"
        )

        val fileEntity = WorkspaceFileEntity(
            objectId = id,
            uri = uri.toString(),
            displayName = finalName,
            mimeType = resolvedMime,
            sizeBytes = resolvedSize,
            modifiedAt = timestamp,
            ownedCopyPath = null,
            permissionPersisted = permissionPersisted,
            ownership = ContentOwnership.EXTERNAL_REFERENCE.name,
            availability = WorkspaceFileAvailability.AVAILABLE.name,
        )

        db.withTransaction {
            db.notebookDao().insertWorkspaceObject(objectEntity)
            db.workspaceFileDao().insertFile(fileEntity)
            db.workspaceContextDao().provenance(com.halo.app.data.ObjectProvenance(id, uri.toString(), timestamp.toString(),
                org.json.JSONObject().put("originalUri", uri.toString()).put("source", source.name)
                    .put("mimeType", resolvedMime).put("permissionPersisted", permissionPersisted).toString()))
        }

        return fileEntity.toDomain()
    }

    override suspend fun createManagedFile(displayName: String, mimeType: String, bytes: ByteArray,
        sourceObjectId: String, sourceRevision: String, metadata: String,
        published: suspend (WorkspaceFile) -> Unit,
        validateSource: suspend () -> Unit): WorkspaceFile = createManaged(displayName, mimeType, bytes,
            sourceObjectId, sourceRevision, metadata, published, validateSource, null)

    /** The manifest and its managed output publish together; a failed owner validation leaves neither row. */
    suspend fun createManagedFileWithPreparedSource(displayName: String, mimeType: String, bytes: ByteArray,
        metadata: String, validateSource: suspend () -> Unit, prepareSource: suspend () -> String): WorkspaceFile =
        createManaged(displayName, mimeType, bytes, "prepared-source", "1", metadata, {}, validateSource, prepareSource)

    /** A reviewed chat turn is not a workspace object. Record its identity without inventing an intermediate note. */
    internal suspend fun saveScriptSource(review: com.halo.app.wasm.ScriptReviewOwner.Review, authorize: () -> Unit,
        protect: (String) -> Unit): WorkspaceFile {
        authorize()
        val script = review.script
        val name = "script.${script.language.extension}"
        return publishManaged(name, "text/plain", review.text.encodeToByteArray(), published = {
            protect(it.objectId.value); authorize()
        }) { id, digest ->
            authorize()
            ObjectProvenance(id, script.turn, script.version, org.json.JSONObject().put("operation", "reviewed-script-source")
                .put("conversationId", script.chat).put("turnId", script.turn).put("sourceVersion", script.version)
                .put("editVersion", review.editVersion).put("sha256", digest).toString())
        }
    }

    /** A reviewed reading is an original capture, with no separate source document or note. */
    internal suspend fun keepMeasurement(displayName: String, jpeg: ByteArray, reviewedText: String,
        authorize: () -> Unit): WorkspaceFile {
        authorize()
        return publishManaged(displayName, "image/jpeg", jpeg, published = { authorize() }) { id, digest ->
            authorize()
            MeasureReading.provenance(id, digest, reviewedText)
        }
    }

    private suspend fun createManaged(displayName: String, mimeType: String, bytes: ByteArray,
        sourceObjectId: String, sourceRevision: String, metadata: String,
        published: suspend (WorkspaceFile) -> Unit, validateSource: suspend () -> Unit,
        prepareSource: (suspend () -> String)?): WorkspaceFile {
        require(WorkspaceActionIds.isValid(sourceObjectId) && sourceRevision.length in 1..200)
        require(metadata.length <= 2_100_000)
        return publishManaged(displayName, mimeType, bytes, published = { file ->
            published(file)
            if (prepareSource != null) validateSource()
        }) { id, _ ->
            if (prepareSource != null) validateSource()
            val sourceId = prepareSource?.invoke() ?: sourceObjectId
            require(WorkspaceActionIds.isValid(sourceId))
            require(db.notebookDao().getWorkspaceObject(sourceId)?.lifecycle == "ACTIVE") { "Source unavailable" }
            validateSource()
            ObjectProvenance(id, sourceId, sourceRevision, metadata)
        }
    }

    override suspend fun importLayeredSource(name: String, mime: String, bytes: ByteArray,
        attach: suspend (WorkspaceFile) -> Unit): WorkspaceFile {
        require(mime in setOf("image/openraster", "image/vnd.adobe.photoshop", "application/zip", "image/apng"))
        return publishManaged(name, mime, bytes, published = attach, imported = true) { _, _ -> null }
    }

    private suspend fun publishManaged(displayName: String, mimeType: String, bytes: ByteArray,
        published: suspend (WorkspaceFile) -> Unit,
        imported: Boolean = false,
        provenance: suspend (String, String) -> ObjectProvenance?): WorkspaceFile = withContext(Dispatchers.IO) {
        require(displayName.isNotBlank() && displayName.length <= 120)
        require(mimeType.length <= 100)
        if (mimeType in setOf("application/zip", "image/openraster", "image/vnd.adobe.photoshop", "application/dxf")) {
            require(bytes.size in 8..20_000_000)
            val prefix = String(bytes, 0, minOf(16, bytes.size), Charsets.US_ASCII)
            when (mimeType) {
                "image/vnd.adobe.photoshop" -> require(prefix.startsWith("8BPS") && displayName.endsWith(".psd", true))
                "application/dxf" -> require(prefix.startsWith("0\nSECTION\n") && displayName.endsWith(".dxf", true))
                "image/openraster" -> require(prefix.startsWith("PK\u0003\u0004") && displayName.endsWith(".ora", true))
                else -> require(prefix.startsWith("PK\u0003\u0004") && displayName.endsWith(".halo", true))
            }
        } else if (mimeType.startsWith("image/")) require(bytes.size in 1..20_000_000)
        else if (mimeType == "application/pdf") {
            // A bounded native PDF projection, not UTF-8 document content.
            require(bytes.size in 8..32 * 1024 * 1024 && bytes.copyOfRange(0, 5).contentEquals("%PDF-".toByteArray(Charsets.US_ASCII))) {
                "Invalid managed PDF output"
            }
        } else if (mimeType == "video/mp4") {
            require(bytes.size in 12..64 * 1024 * 1024)
            require(bytes.copyOfRange(4, 8).contentEquals(byteArrayOf(0x66, 0x74, 0x79, 0x70))) { "Invalid MP4 output" }
        }
        else if (mimeType == NoteEpub.MIME) {
            require(displayName.endsWith(".epub", true))
            NoteEpub.checkPackage(bytes)
        }
        else if (mimeType == "application/x-subrip" || mimeType == "text/vtt") {
            val kind = VideoCaptionFormat.entries.single { it.mime == mimeType }
            require(bytes.size in 1..CAPTION_BYTES && displayName.endsWith("." + kind.extension, true))
            val content = WorkspaceTextEncoding.decode(bytes)
            require((kind == VideoCaptionFormat.WEBVTT) == content.startsWith("WEBVTT"))
            com.halo.app.cross.readTimedCues(content, CAPTION_LIMIT)
        }
        else if (mimeType == "text/calendar") {
            require(bytes.size in 1..2 * 1024 * 1024)
            val text = WorkspaceTextEncoding.decode(bytes)
            require(text.startsWith("BEGIN:VCALENDAR\r\n") && text.endsWith("END:VCALENDAR\r\n")) { "Invalid calendar output" }
        } else {
            val format = WorkspaceTextFormat.entries.firstOrNull { it.mime == mimeType }
                ?: error("Unsupported managed output format")
            val text = WorkspaceTextEncoding.decode(bytes)
            if (format == WorkspaceTextFormat.CSV) WorkspaceCsv.parse(text)
        }
        val id = newId()
        val directory = File(ownedRoot, safe(id)).also { check(it.exists() || it.mkdirs()) }
        val destination = File(directory, safe(displayName))
        check(!destination.exists())
        val temporary = File(directory, ".${destination.name}.creating")
        try {
            temporary.outputStream().use { it.write(bytes) }
            kotlinx.coroutines.currentCoroutineContext().ensureActive()
            check(temporary.renameTo(destination)) { "Cannot publish managed file" }
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            val timestamp = now()
            db.withTransaction {
                val origin = provenance(id, digest) // Owner revalidation shares the publication transaction.
                check((origin == null) == imported)
                db.notebookDao().insertWorkspaceObject(WorkspaceObjectEntity(id, "FILE", displayName, timestamp, timestamp,
                    if (imported) "IMPORT" else "USER_CREATED", "ACTIVE", true, "READY", "file:$id"))
                db.workspaceFileDao().insertFile(WorkspaceFileEntity(objectId = id, uri = ownedUri(destination).toString(),
                    displayName = displayName, mimeType = mimeType, sizeBytes = bytes.size.toLong(), modifiedAt = timestamp,
                    ownedCopyPath = destination.absolutePath, permissionPersisted = false,
                    ownership = ContentOwnership.HALO_OWNED.name, availability = WorkspaceFileAvailability.OWNED_LOCAL.name,
                    sha256 = digest))
                if (origin != null) db.workspaceContextDao().provenance(origin)
                requireNotNull(db.workspaceFileDao().getFile(id)).toDomain().also { published(it) }
            }
        } catch (failure: Throwable) {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                temporary.delete()
                // A commit can win cancellation. On uncertainty preserve bytes still owned by Workspace.
                val referenced = runCatching { db.workspaceFileDao().getFile(id) != null }.getOrDefault(true)
                if (!referenced) { destination.delete(); directory.delete() }
            }
            throw failure
        }
    }

    /** Stream a verified device download into Library through the canonical file owner.
     * Deduplication is device + remote identity + bytes, survives restart and respects Trash. */
    suspend fun importDeviceMedia(source: File, deviceId: String, remoteId: String, displayName: String,
        expectedSha256: String, expectedBytes: Long, allowed: () -> Boolean): com.halo.sdk.runtime.wearables.media.DeviceMediaSavedFile =
        withContext(Dispatchers.IO) { copyMutex.withLock {
            require(deviceId.length in 1..200 && remoteId.length in 1..512 && displayName.length in 1..255)
            require(displayName != "." && displayName != ".." && displayName.none(Char::isISOControl) && '/' !in displayName && '\\' !in displayName)
            require(expectedSha256.matches(Regex("[a-f0-9]{64}")) && expectedBytes in 1..com.halo.sdk.runtime.wearables.media.DeviceMediaManager.MAX_FILE_BYTES)
            check(allowed() && source.isFile && source.length() == expectedBytes)
            fun hash(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
            val origin = "device-media:" + hash(deviceId)
            val revision = hash(remoteId + "\u0000" + expectedSha256)
            val id = newId()
            val directory = File(ownedRoot, safe(id)).also { check(it.exists() || it.mkdirs()) }
            val temporary = File(directory, ".importing")
            val destination = File(directory, safe(displayName))
            var publishedId: String? = null
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                var count = 0L
                source.inputStream().use { input -> java.io.FileOutputStream(temporary).use { output ->
                    val bytes = ByteArray(64 * 1024)
                    while (true) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive(); check(allowed())
                        val n = input.read(bytes); if (n < 0) break
                        count += n; check(count <= expectedBytes)
                        output.write(bytes, 0, n); digest.update(bytes, 0, n)
                    }
                    output.flush(); output.fd.sync()
                } }
                check(count == expectedBytes && digest.digest().joinToString("") { "%02x".format(it) } == expectedSha256) { "Device file changed before Library import" }
                val header = temporary.inputStream().use { input -> ByteArray(256).let { b -> b.copyOf(maxOf(0, input.read(b))) } }
                val mime = com.halo.sdk.runtime.wearables.media.DeviceMediaFormat.mime(header)
                check(temporary.renameTo(destination))
                val timestamp = now()
                val result = db.withTransaction {
                    check(allowed())
                    val previousId = db.workspaceContextDao().captureObject(origin, revision)
                    val previousObject = previousId?.let { db.notebookDao().getWorkspaceObject(it) }
                    val previousFile = previousId?.let { db.workspaceFileDao().getFile(it) }
                    if (previousObject != null && previousFile != null && previousFile.sha256 == expectedSha256 &&
                        previousFile.ownedCopyPath?.let { path ->
                            val existing = File(path)
                            if (!existing.isFile || existing.length() != expectedBytes) false else {
                                val existingDigest = MessageDigest.getInstance("SHA-256")
                                existing.inputStream().use { input ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        kotlinx.coroutines.currentCoroutineContext().ensureActive(); check(allowed())
                                        val n = input.read(buffer); if (n < 0) break
                                        existingDigest.update(buffer, 0, n)
                                    }
                                }
                                existingDigest.digest().joinToString("") { "%02x".format(it) } == expectedSha256
                            }
                        } == true) {
                        return@withTransaction com.halo.sdk.runtime.wearables.media.DeviceMediaSavedFile(previousId,
                            previousFile.contentVersion(), previousFile.displayName, previousFile.mimeType,
                            alreadyImported = true, inTrash = previousObject.lifecycle == "TRASHED")
                    }
                    // Keep an existing object's identity/lifecycle when repairing missing local bytes.
                    val targetId = previousObject?.id ?: id
                    if (previousObject == null) db.notebookDao().insertWorkspaceObject(WorkspaceObjectEntity(targetId, "FILE",
                        displayName.take(160), timestamp, timestamp, "DEVICE_CAPTURE", "ACTIVE", true, "READY", "file:$targetId"))
                    db.workspaceFileDao().insertFile(WorkspaceFileEntity(targetId, ownedUri(destination).toString(),
                        displayName, mime, expectedBytes, timestamp, destination.absolutePath, false,
                        ContentOwnership.HALO_OWNED.name, WorkspaceFileAvailability.OWNED_LOCAL.name, expectedSha256))
                    db.workspaceContextDao().provenance(com.halo.app.data.ObjectProvenance(targetId, origin, revision,
                        org.json.JSONObject().put("kind", "DEVICE_MEDIA_IMPORT").put("deviceId", deviceId)
                            .put("remoteId", remoteId).put("sha256", expectedSha256).put("originalFilename", displayName)
                            .put("bytes", expectedBytes).put("mimeType", mime).put("receivedAt", timestamp).toString()))
                    publishedId = targetId
                    com.halo.sdk.runtime.wearables.media.DeviceMediaSavedFile(targetId, expectedSha256, displayName, mime,
                        alreadyImported = previousObject != null, inTrash = previousObject?.lifecycle == "TRASHED")
                }
                result
            } finally {
                withContext(kotlinx.coroutines.NonCancellable) {
                    temporary.delete()
                    // A transaction can commit while its caller is cancelled; preserve referenced bytes.
                    val keep = runCatching { publishedId?.let { db.workspaceFileDao().getFile(it)?.ownedCopyPath == destination.absolutePath } ?: false }.getOrDefault(true)
                    if (!keep) { destination.delete(); directory.delete() }
                }
            }
        } }

    override suspend fun getFile(objectId: WorkspaceObjectId): WorkspaceFile? {
        val entity = db.workspaceFileDao().getFile(objectId.value) ?: return null
        return entity.toDomain()
    }

    override fun observeFile(id: WorkspaceObjectId): Flow<WorkspaceFile?> = db.workspaceFileDao().observeFile(id.value).map { it?.toDomain() }

    override fun observeCanvasFiles(canvasId: String): Flow<List<WorkspaceFile>> =
        db.workspaceFileDao().observeCanvasFiles(canvasId).map { rows -> rows.map { it.toDomain() } }

    override fun observeFiles(): Flow<List<WorkspaceFile>> {
        return db.workspaceFileDao().observeFiles().map { list ->
            list.map { it.toDomain() }
        }
    }

    override suspend fun keepLocalCopy(objectId: WorkspaceObjectId): WorkspaceFile = copyLocal(objectId,Long.MAX_VALUE)
    override suspend fun keepLocalCopyBounded(objectId: WorkspaceObjectId, maxBytes: Long): WorkspaceFile = copyLocal(objectId,maxBytes)
    override suspend fun pinLocalCopy(objectId: WorkspaceObjectId, expectedVersion: String, maxBytes: Long): WorkspaceFile =
        copyLocal(objectId, maxBytes, expectedVersion)
    private suspend fun copyLocal(objectId: WorkspaceObjectId, maxBytes: Long, expectedVersion: String? = null): WorkspaceFile = copyMutex.withLock { withContext(Dispatchers.IO) {
        require(maxBytes > 0)
        val entity = requireNotNull(db.workspaceFileDao().getFile(objectId.value))
        require(expectedVersion == null || entity.toDomain().version == expectedVersion) { "Source changed before local copy" }
        val minimumBytes = if (WorkspaceTextFormat.fromFile(entity.displayName, entity.mimeType) != null) 0L else 1L
        if (entity.ownership == ContentOwnership.HALO_OWNED.name) {
            val existing = entity.ownedCopyPath?.let(::File)
            check(existing?.isFile == true && existing.length() in minimumBytes..maxBytes) { "Local copy unavailable" }
            val local = requireNotNull(existing)
            val digest = MessageDigest.getInstance("SHA-256")
            local.inputStream().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read; require(total <= maxBytes)
                    digest.update(buffer, 0, read)
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            require(entity.sha256 == null || entity.sha256 == hash) { "Local source bytes changed" }
            val verified = entity.copy(sha256 = hash, sizeBytes = local.length(),
                availability = WorkspaceFileAvailability.OWNED_LOCAL.name)
            db.workspaceFileDao().insertFile(verified)
            return@withContext verified.toDomain()
        }
        val originalDestination = File(ownedRoot, "${safe(entity.objectId)}/${safe(entity.displayName)}")
        // A process may have stopped after rename but before publication. Preserve those bytes;
        // a fresh attempt can publish a separate file without overwriting an uncertain original.
        val destination = if (originalDestination.exists()) File(originalDestination.parentFile,
            UUID.randomUUID().toString() + "_" + safe(entity.displayName)) else originalDestination
        destination.parentFile?.mkdirs()
        val temporary = File(destination.parentFile, ".${destination.name}.copying")
        val digest = MessageDigest.getInstance("SHA-256")
        val input = context.contentResolver.openInputStream(Uri.parse(entity.uri)) ?: error("Unable to read selected file")
        try { input.use { sourceStream ->
            temporary.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var copiedBytes = 0L
                while (true) {
                    kotlinx.coroutines.currentCoroutineContext().ensureActive()
                    val read = sourceStream.read(buffer)
                    if (read < 0) break
                    copiedBytes += read
                    require(copiedBytes <= maxBytes) { "File exceeds the local-copy budget" }
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
        }
        } catch (error: Throwable) { temporary.delete(); throw error }
        if (temporary.length() < minimumBytes || destination.exists() || !temporary.renameTo(destination)) {
            temporary.delete(); error("Unable to keep a supported local copy")
        }
        try {
        val updated = entity.copy(
            uri = ownedUri(destination).toString(),
            sizeBytes = destination.length(),
            ownedCopyPath = destination.absolutePath,
            permissionPersisted = false,
            ownership = ContentOwnership.HALO_OWNED.name,
            availability = WorkspaceFileAvailability.OWNED_LOCAL.name,
            sha256 = digest.digest().joinToString("") { "%02x".format(it) },
        )
        db.workspaceFileDao().insertFile(updated)
        requireNotNull(getFile(objectId))
        } catch (failure: Throwable) {
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                val referenced = runCatching { db.workspaceFileDao().getFile(entity.objectId)?.ownedCopyPath == destination.absolutePath }.getOrDefault(true)
                if (!referenced) destination.delete()
            }
            throw failure
        }
    } }

    override suspend fun relink(objectId: WorkspaceObjectId, uri: Uri): WorkspaceFile = copyMutex.withLock { withContext(Dispatchers.IO) {
        val entity = requireNotNull(db.workspaceFileDao().getFile(objectId.value))
        require(entity.ownership == ContentOwnership.EXTERNAL_REFERENCE.name) { "Owned files cannot be relinked" }
        val metadata = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                cursor.getString(0) to if (!cursor.isNull(1)) cursor.getLong(1) else null
            } else null
        }
        val name = metadata?.first
        val size = metadata?.second
        if (name != null) require(name == entity.displayName) { "Selected file name does not match" }
        if (entity.sizeBytes != null && size != null) require(entity.sizeBytes == size) { "Selected file size does not match" }
        if (entity.sha256 != null) {
            val digest = MessageDigest.getInstance("SHA-256")
            val input = context.contentResolver.openInputStream(uri) ?: error("Unable to read selected file")
            input.use { source ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) { val read = source.read(buffer); if (read < 0) break; digest.update(buffer, 0, read) }
            }
            require(digest.digest().joinToString("") { "%02x".format(it) } == entity.sha256) { "Selected file does not match the saved hash" }
        }
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        db.workspaceFileDao().insertFile(entity.copy(uri = uri.toString(), modifiedAt = if (uri.toString() == entity.uri) entity.modifiedAt else maxOf(now(), (entity.modifiedAt ?: 0) + 1), permissionPersisted = true, availability = WorkspaceFileAvailability.AVAILABLE.name))
        requireNotNull(getFile(objectId))
    } }

    override suspend fun reconcileAvailability() = withContext(Dispatchers.IO) {
        val grants = context.contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
        db.workspaceFileDao().allFiles().forEach { entity ->
            val availability = if (entity.ownership == ContentOwnership.HALO_OWNED.name) {
                if (entity.ownedCopyPath?.let(::File)?.isFile == true) WorkspaceFileAvailability.OWNED_LOCAL else WorkspaceFileAvailability.MISSING
            } else if (entity.permissionPersisted && Uri.parse(entity.uri) !in grants) {
                WorkspaceFileAvailability.NEEDS_RELINK
            } else {
                val readable = runCatching { context.contentResolver.openFileDescriptor(Uri.parse(entity.uri), "r")?.use { true } ?: false }.getOrDefault(false)
                if (readable) WorkspaceFileAvailability.AVAILABLE else WorkspaceFileAvailability.NEEDS_RELINK
            }
            if (availability.name != entity.availability) db.workspaceFileDao().updateAvailabilityIfCurrent(entity.objectId,
                entity.uri, entity.ownership, entity.sha256, entity.modifiedAt, entity.permissionPersisted, availability.name)
        }
    }

    private fun safe(value: String) = value.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(100).ifBlank { "file" }

    private fun WorkspaceFileEntity.toDomain() = WorkspaceFile(
        objectId = WorkspaceObjectId(objectId),
        uri = Uri.parse(uri),
        displayName = displayName,
        mimeType = mimeType,
        sizeBytes = sizeBytes,
        permissionMode = when (ownership) {
            ContentOwnership.HALO_OWNED.name -> FilePermissionMode.OWNED_COPY
            else -> if (permissionPersisted) FilePermissionMode.PERSISTABLE_URI else FilePermissionMode.READ_ONLY
        },
        ownership = ContentOwnership.valueOf(ownership),
        availability = WorkspaceFileAvailability.valueOf(availability),
        sha256 = sha256,
        version = contentVersion(),
    )
}
