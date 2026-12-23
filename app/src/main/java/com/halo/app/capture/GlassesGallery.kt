package com.halo.app.capture

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import com.halo.app.data.workspace.WorkspaceFileVersion
import com.halo.app.data.workspace.privateLibraryClaim
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.sdk.runtime.wearables.media.*
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.*

internal val galleryTypes = mapOf("image/jpeg" to "jpg", "image/png" to "png", "image/heif" to "heif",
    "video/mp4" to "mp4", "video/quicktime" to "mov")

@RequiresApi(29)
internal suspend fun exportGlassesMedia(resolver: ContentResolver, saved: DeviceMediaSavedFile, revision: Long) =
    withContext(Dispatchers.IO) {
        val source = WorkspaceFileVersion(saved.objectId, saved.sourceVersion)
        suspend fun current(): Uri {
            Graph.kidsPreferences.requireAdultAction(revision)
            check(Graph.glassesExportAllowed() && !saved.inTrash)
            val file = Graph.workspaceFileVersions.current(source)
            check(file.mimeType == saved.mimeType && file.sha256 == saved.sourceVersion)
            check(Graph.appDatabase.privateLibraryDao().claims(listOf(privateLibraryClaim(saved.objectId))).isEmpty())
            return file.uri
        }
        val original = current()
        requireNotNull(resolver.openInputStream(original)).use { input ->
            publishGlassesMedia(resolver, saved, input) { check(current() == original) }
        }
    }

/** Only verified local bytes become a visible Gallery item. Never delete or overwrite a source. */
@RequiresApi(29)
internal suspend fun publishGlassesMedia(resolver: ContentResolver, saved: DeviceMediaSavedFile, input: InputStream,
    authorize: suspend () -> Unit): Uri {
    val mime = saved.mimeType
    val ext = requireNotNull(galleryTypes[mime])
    check(!saved.inTrash && saved.sourceVersion.matches(Regex("[a-f0-9]{64}")))
    val video = mime.startsWith("video/")
    val collection = if (video) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
    val header = ByteArray(64)
    val length = java.io.DataInputStream(input).let { stream ->
        var used = 0
        while (used < header.size) {
            val read = stream.read(header, used, header.size - used)
            if (read <= 0) break
            used += read
        }
        used
    }
    check(DeviceMediaFormat.mime(header.copyOf(length)) == mime)
    val values = ContentValues().apply {
        put(MediaStore.MediaColumns.IS_PENDING, 1)
        put(MediaStore.MediaColumns.DISPLAY_NAME, "Halo_${saved.sourceVersion.take(16)}.$ext")
        put(MediaStore.MediaColumns.MIME_TYPE, mime)
        put(MediaStore.MediaColumns.RELATIVE_PATH, if (video) "Movies/Halo" else "Pictures/Halo")
    }
    authorize()
    val uri = requireNotNull(resolver.insert(collection, values))
    var visible = false
    try {
        val hash = MessageDigest.getInstance("SHA-256")
        requireNotNull(resolver.openOutputStream(uri)).use { output ->
            output.write(header, 0, length)
            hash.update(header, 0, length)
            val buffer = ByteArray(65536)
            var size = length.toLong()
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                size += count
                check(size <= DeviceMediaManager.MAX_FILE_BYTES)
                output.write(buffer, 0, count)
                hash.update(buffer, 0, count)
            }
        }
        check(hash.digest().joinToString("") { "%02x".format(it) } == saved.sourceVersion)
        authorize()
        currentCoroutineContext().ensureActive()
        check(resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) == 1)
        visible = true
        return uri
    } finally {
        if (!visible) runCatching { resolver.delete(uri, null, null) }
    }
}
