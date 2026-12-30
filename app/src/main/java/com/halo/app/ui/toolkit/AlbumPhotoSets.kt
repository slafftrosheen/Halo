package com.halo.app.ui.toolkit

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import androidx.lifecycle.Lifecycle
import androidx.room.withTransaction
import com.halo.app.data.notebook.NotebookCollection
import com.halo.app.di.ManualDependencyGraph as Graph
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*

internal data class AlbumSet(val collection: NotebookCollection, val photos: List<HaloAlbumPhoto>)
internal class AlbumPicture(val bytes: ByteArray, val width: Int, val height: Int)

/** A mixed collection must never turn into a silently shortened photo selection. */
internal fun matchingAlbumSets(collections: List<NotebookCollection>, members: Map<String, List<String>>,
                               library: List<HaloAlbumPhoto>, filter: String): List<AlbumSet> {
    val index = library.associateBy { it.id }
    return collections.mapNotNull { collection ->
        val ids = members[collection.id] ?: return@mapNotNull null
        if (!collection.name.contains(filter.trim(), ignoreCase = true) || ids.size !in 1..5 ||
            ids.size != collection.activeItems || ids.distinct().size != ids.size) return@mapNotNull null
        val photos = ids.map { index[it]?.takeIf { photo -> !photo.version.isNullOrEmpty() } ?: return@mapNotNull null }
        AlbumSet(collection, photos)
    }
}

internal fun HaloAlbumPhoto.canSharePicture() = !version.isNullOrBlank() &&
    sourceLink.isBlank() && sourceLicense.isBlank() && sourceCredit.isBlank()

internal class AlbumSetOwner(private val context: Context, private val authority: HaloRecordAuthority) {
    private fun verify() = authority.verify(context, Graph.haloPause)

    private suspend fun recheck(photos: List<HaloAlbumPhoto>) {
        verify()
        require(photos.size in 1..5 && photos.distinctBy { it.id }.size == photos.size)
        photos.forEach { require(!it.version.isNullOrBlank()); requireCurrentAlbumPhoto(it) }
        verify()
    }

    suspend fun keep(name: String, photos: List<HaloAlbumPhoto>) = Graph.appDatabase.withTransaction {
        recheck(photos)
        val saved = Graph.notebookOrganizationRepository.createOrderedCollection(name, photos.map { it.id })
        verify()
        saved
    }

    suspend fun review(photos: List<HaloAlbumPhoto>): List<AlbumPicture> = withContext(Dispatchers.IO) {
        recheck(photos)
        require(photos.all { it.canSharePicture() })
        var total = 0
        val pictures = photos.map { photo ->
            ensureActive()
            verify()
            val original = requireNotNull(loadAlbumBitmap(context, photo.uri, 2048))
            val encoded = try {
                val opaque = Bitmap.createBitmap(original.width, original.height, Bitmap.Config.ARGB_8888)
                try {
                    // Render pixels on white. Do not copy EXIF, filenames, Album tags or source metadata.
                    Canvas(opaque).apply {
                        drawColor(Color.WHITE)
                        drawBitmap(original, 0f, 0f, null)
                    }
                    val out = ByteArrayOutputStream()
                    check(opaque.compress(Bitmap.CompressFormat.JPEG, 92, out))
                    total += out.size()
                    require(total <= 24 * 1024 * 1024)
                    out.toByteArray()
                } finally { opaque.recycle() }
            } finally { original.recycle() }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(encoded, 0, encoded.size, bounds)
            check(bounds.outMimeType == "image/jpeg" && bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048)
            AlbumPicture(encoded, bounds.outWidth, bounds.outHeight)
        }
        recheck(photos)
        pictures
    }

    /** Publish only reviewed bytes, one temporary grant per picture. Returning means chooser opened only. */
    suspend fun choose(host: Context, lifecycle: Lifecycle, photos: List<HaloAlbumPhoto>, pictures: List<AlbumPicture>) {
        require(photos.size == pictures.size && photos.all { it.canSharePicture() })
        val files = mutableListOf<File>()
        val links = arrayListOf<Uri>()
        var launched = false
        try {
            withContext(Dispatchers.IO) {
                recheck(photos)
                val dir = File(context.cacheDir, "album-picture-staging")
                check(dir.isDirectory || dir.mkdirs())
                pictures.forEach { image ->
                    ensureActive()
                    verify()
                    val file = File(dir, "picture-${UUID.randomUUID()}.jpg")
                    check(file.createNewFile())
                    files += file
                    file.writeBytes(image.bytes)
                    check(file.length() == image.bytes.size.toLong() && file.readBytes().contentEquals(image.bytes))
                }
                Graph.appDatabase.withTransaction {
                    recheck(photos)
                    photos.forEachIndexed { index, photo ->
                        links += AlbumStoryShares.grantPicture(context, photo, files[index], index + 1, authority)
                    }
                }
            }
            val send = Intent(if (links.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
                type = "image/jpeg"
                if (links.size == 1) putExtra(Intent.EXTRA_STREAM, links.single())
                else putParcelableArrayListExtra(Intent.EXTRA_STREAM, links)
                clipData = ClipData("Halo", arrayOf("image/jpeg"), ClipData.Item(links.first())).apply {
                    links.drop(1).forEach { addItem(ClipData.Item(it)) }
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            currentCoroutineContext().ensureActive()
            verify()
            check(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            host.startActivity(Intent.createChooser(send, null))
            launched = true
        } finally {
            if (!launched) links.forEach { runCatching { AlbumStoryShares.revoke(context, it) } }
            files.forEach { AlbumStoryShares.release(it) }
        }
    }
}
