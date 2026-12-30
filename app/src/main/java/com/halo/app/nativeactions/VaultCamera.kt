package com.halo.app.nativeactions

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.toolkit.HaloScanCamera
import kotlinx.coroutines.*

/** An in-memory CameraX capture. Never pass an output URI, the gallery, or a cache file to the camera. */
private fun decodePaper(image: ImageProxy): Bitmap {
    require(image.format == ImageFormat.JPEG && image.planes.size == 1)
    val plane = image.planes.first().buffer
    val bytes = ByteArray(plane.remaining().also { require(it in 1..24 * 1024 * 1024) })
    try {
        plane.get(bytes)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        require(options.outWidth > 0 && options.outHeight > 0)
        options.inSampleSize = 1
        while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > 2600) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        val source = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
        val scale = (1800f / maxOf(source.width, source.height)).coerceAtMost(1f)
        val transform = Matrix().apply {
            postScale(scale, scale)
            postRotate(image.imageInfo.rotationDegrees.toFloat())
        }
        try {
            return Bitmap.createBitmap(source, 0, 0, source.width, source.height, transform, true)
                .also { if (it !== source) source.recycle() }
        } catch (e: Exception) { source.recycle(); throw e }
    } finally { bytes.fill(0) }
}

@Composable
internal fun VaultCamera(
    access: VaultSession, limit: VaultLimit, close: () -> Unit,
    adopt: (VaultPhotoDraft) -> Boolean,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var permission by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED) }
    var busy by remember { mutableStateOf(false) }
    var live by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permission = allowed
        failure = !allowed
    }
    val capture = remember(retry) {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    fun take() {
        if (busy || !live) return
        busy = true
        failure = false
        try {
            access.requireOpen()
            capture.takePicture(ContextCompat.getMainExecutor(context), object : ImageCapture.OnImageCapturedCallback() {
                override fun onError(exception: ImageCaptureException) { busy = false; failure = true }
                override fun onCaptureSuccess(image: ImageProxy) {
                    // Start synchronously so even a late callback after a lock always closes its image.
                    scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        var bitmap: Bitmap? = null
                        var result: VaultPhotoDraft? = null
                        var kept = false
                        try {
                            ensureActive()
                            access.requireOpen()
                            withContext(Dispatchers.Default) { bitmap = decodePaper(image) }
                            access.requireOpen()
                            withContext(Dispatchers.Default) { result = prepareVaultPhoto(checkNotNull(bitmap)) }
                            ensureActive()
                            access.requireOpen()
                            kept = adopt(checkNotNull(result))
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failure = true }
                        finally {
                            image.close()
                            bitmap?.recycle()
                            if (!kept) result?.bytes?.fill(0)
                            busy = false
                        }
                    }
                }
            })
        } catch (_: Exception) { busy = false; failure = true }
    }
    EditorReview(stringResource(R.string.editor_vault_camera), close,
        confirm = if (permission && !failure) stringResource(R.string.editor_vault_capture) else null,
        busy = busy, enabled = live, onApply = ::take) {
        VaultClock(limit)
        if (permission && !failure) {
            HaloScanCamera(1f, false, {}, { live = it }, { failure = true },
                Modifier.fillMaxWidth().heightIn(max = 420.dp).aspectRatio(.84f), capture)
            Text(stringResource(R.string.editor_vault_camera_tip), style = MaterialTheme.typography.bodyMedium)
        }
        if (failure) {
            Text(stringResource(R.string.editor_vault_camera_failed), color = MaterialTheme.colorScheme.error)
            if (permission) OutlinedButton({ retry++; failure = false }) { Text(uiText("Retry")) }
        }
        if (!permission) {
            Text(stringResource(R.string.editor_vault_camera_grant))
            Button({ request.launch(Manifest.permission.CAMERA) }) { Text(uiText("Allow camera")) }
        }
    }
}

@Composable
internal fun VaultDraftPhoto(bytes: ByteArray) {
    val thumbnail = remember(bytes) {
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = 2 })
    }
    if (thumbnail != null) {
        Image(thumbnail.asImageBitmap(), stringResource(R.string.halo_vault_photo_description),
            Modifier.fillMaxWidth().heightIn(min = 128.dp, max = 280.dp), contentScale = ContentScale.Fit)
        DisposableEffect(thumbnail) { onDispose { thumbnail.recycle() } }
    }
}
