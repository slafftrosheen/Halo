package com.halo.app.ui.screens.devices

import androidx.annotation.RequiresApi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.capture.exportGlassesMedia
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.sdk.runtime.wearables.media.DeviceMediaSavedFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@RequiresApi(29)
@Composable
internal fun GlassesGalleryButton(saved: DeviceMediaSavedFile, enabled: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableStateOf<Long?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Boolean?>(null) }
    if (busy) LinearProgressIndicator()
    else if (result == true) Text(stringResource(R.string.cyan_exported))
    else {
        TextButton({
            revision = runCatching { Graph.kidsPreferences.adultActionRevision() }.getOrNull()
            result = if (revision == null) false else null
        }, enabled = enabled) { Text(stringResource(R.string.cyan_gallery)) }
        if (result == false) Text(stringResource(R.string.cyan_export_error), color = MaterialTheme.colorScheme.error)
    }
    revision?.let { token ->
        AlertDialog(onDismissRequest = { revision = null },
            title = { Text(stringResource(R.string.cyan_gallery)) },
            text = { Text(stringResource(R.string.cyan_public, saved.name)) },
            dismissButton = { TextButton({ revision = null }) { Text(stringResource(android.R.string.cancel)) } },
            confirmButton = { Button({
                if (busy || revision != token) return@Button
                revision = null
                busy = true
                scope.launch {
                    try {
                        exportGlassesMedia(context.contentResolver, saved, token)
                        result = true
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { result = false }
                    finally { busy = false }
                }
            }, enabled = enabled) { Text(stringResource(R.string.cyan_gallery)) } })
    }
}
