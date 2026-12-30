package com.halo.app.ui.toolkit

import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.halo.app.ui.instruments.PhotoSession
import com.halo.app.data.workspace.CanvasImageTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.data.workspace.CanvasImageRecipe
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.PhotoRecipeEditor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Retain the recipe and receipt over rotation. Pixel buffers are owned by one bounded export. */
internal class AlbumPhotoEdits : ViewModel() {
    var target by mutableStateOf<Pair<HaloAlbumPhoto, Boolean>?>(null)
        private set
    var saving by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var saved by mutableStateOf<String?>(null)
        private set
    var session: PhotoSession? = null
        private set

    fun start(photo: HaloAlbumPhoto, crop: Boolean) {
        if (saving || target != null || photo.sourceLink.isNotBlank() || photo.sourceLicense.isNotBlank() || photo.version == null) return
        session = PhotoSession(CanvasImageRecipe(maxEdge = 4096), crop)
        failed = false
        target = photo to crop
    }

    fun close() {
        target = null
        session = null
        failed = false
    }

    fun acknowledge(id: String) { if (saved == id) saved = null }

    fun save(context: android.content.Context, photo: HaloAlbumPhoto, recipe: CanvasImageRecipe) {
        if (saving || target?.first != photo || session?.history?.value?.current != recipe) return
        val app = context.applicationContext
        saving = true
        failed = false
        viewModelScope.launch {
            try {
                val revision = requireAdultToolkit(app)
                val bytes = withContext(Dispatchers.IO) {
                    requireCurrentAlbumPhoto(photo)
                    val bitmap = requireNotNull(loadAlbumBitmap(app, photo.uri, 4096))
                    val adjusted = CanvasImageTools.transformOwnedBitmap(bitmap, recipe, preview = false)
                    try { CanvasImageTools.encodeBitmap(adjusted, recipe.format) }
                    finally { adjusted.recycle() }
                }
                val id = try {
                    check(target?.first == photo)
                    requireAdultToolkit(app, revision)
                    HaloAlbumIndex(app).addEdited(photo, bytes, revision, recipe.format)
                } finally { bytes.fill(0) }
                close()
                saved = id
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (target != null) failed = true }
            catch (_: OutOfMemoryError) { if (target != null) failed = true }
            finally { saving = false }
        }
    }
}

@Composable
internal fun HaloAlbumPhotoEditor(
    photo: HaloAlbumPhoto, startWithCrop: Boolean, busy: Boolean, failed: Boolean,
    session: PhotoSession?, onClose: () -> Unit, onSave: (CanvasImageRecipe) -> Unit,
) {
    val context = LocalContext.current
    key(photo.id, photo.version, photo.uri) {
        PhotoRecipeEditor(uiText("Edit photo"), photo.name, stringResource(R.string.editor_photo_copy),
            CanvasImageRecipe(maxEdge = 4096), busy, startWithCrop = startWithCrop, album = true,
            failed = failed, retained = session, load = {
                val revision = requireAdultToolkit(context)
                requireCurrentAlbumPhoto(photo)
                val image = withContext(Dispatchers.IO) { requireNotNull(loadAlbumBitmap(context, photo.uri, 960)) }
                requireAdultToolkit(context, revision)
                requireCurrentAlbumPhoto(photo)
                image
            }, close = onClose, save = onSave) { adjusted, original ->
            com.halo.app.cross.PictureTools(adjusted, photo.uri, original)
        }
    }
}
