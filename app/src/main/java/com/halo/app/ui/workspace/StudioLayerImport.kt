package com.halo.app.ui.workspace

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import kotlinx.coroutines.CancellationException

private data class StudioPickedFile(val uri: Uri, val lease: Long)

internal fun verifyStudioImport(lease: Long) {
    ManualDependencyGraph.kidsPreferences.requireAdultAction(lease)
    ManualDependencyGraph.haloPause.requireActive()
}

/** Keep the result owner above the lazy library rows. A picker lease never crosses an account change. */
@Composable
internal fun rememberStudioLayerPicker(model: StudioViewModel, library: Boolean, busy: Boolean): () -> Unit {
    var lease by rememberSaveable { mutableStateOf<Long?>(null) }
    var selected by remember { mutableStateOf<StudioPickedFile?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val token = lease
        lease = null
        if (uri != null && token != null && library && !busy) selected = StudioPickedFile(uri, token)
    }
    LaunchedEffect(library) { if (!library) { lease = null; selected = null } }
    selected?.takeIf { library }?.let { source ->
        key(source) {
            var review by remember { mutableStateOf<StudioLayerImport?>(null) }
            var failed by remember { mutableStateOf(false) }
            var denied by remember { mutableStateOf(false) }
            val default = stringResource(R.string.desk_import_default)
            var title by remember { mutableStateOf(default) }
            LaunchedEffect(source) {
                try {
                    review = model.service.inspectLayers(source.uri) { verifyStudioImport(source.lease) }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: SecurityException) { denied = true }
                catch (_: Exception) { failed = true }
                catch (_: OutOfMemoryError) { failed = true }
            }
            val checked = review
            EditorReview(stringResource(R.string.desk_import_title), { selected = null },
                if (checked != null) stringResource(R.string.desk_import_keep) else null,
                enabled = checked != null && title.isNotBlank() && !busy, busy = busy,
                onApply = {
                    if (checked != null && title.isNotBlank() && !busy && model.state.value.project == null) {
                        model.keepLayerImport(checked, title.trim()) { verifyStudioImport(source.lease) }
                        selected = null
                    }
                }) {
                when {
                    denied -> Text(stringResource(R.string.desk_import_access), color = MaterialTheme.colorScheme.error)
                    failed -> {
                        Text(stringResource(R.string.desk_import_problem), color = MaterialTheme.colorScheme.error)
                        Text(stringResource(R.string.desk_animation_limits), style = MaterialTheme.typography.bodyMedium)
                    }
                    checked == null -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.desk_import_read))
                    }
                    else -> {
                        if (checked.motion != null)
                            StudioLoopPlayer(checked.motion, stringResource(R.string.desk_frames), !busy)
                        else {
                            val art = remember(checked) { checked.thumbnail.studioBitmap().asImageBitmap() }
                            Image(art, stringResource(R.string.desk_after), Modifier.fillMaxWidth().height(192.dp)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium))
                        }
                        Text(checked.format.name + " · " + stringResource(R.string.desk_dimensions, checked.width, checked.height),
                            style = MaterialTheme.typography.titleMedium)
                        if (checked.motion != null) Text(stringResource(R.string.desk_apng_open))
                        else Text(stringResource(R.string.desk_layer_summary, checked.names.size, checked.hidden))
                        OutlinedTextField(title, { title = it.take(100).filterNot(Char::isISOControl) }, Modifier.fillMaxWidth(),
                            label = { Text(uiText("Title")) }, singleLine = true)
                        Text(stringResource(R.string.desk_source_keep), style = MaterialTheme.typography.bodyMedium)
                        HorizontalDivider()
                        if (checked.motion == null) checked.names.asReversed().forEach { Text(it, style = MaterialTheme.typography.labelLarge) }
                    }
                }
            }
        }
    }
    return {
        if (library && !busy) {
            try {
                val token = ManualDependencyGraph.kidsPreferences.adultActionRevision()
                verifyStudioImport(token)
                lease = token
                picker.launch(arrayOf("image/apng", "image/png", "image/openraster", "image/vnd.adobe.photoshop", "image/x-photoshop",
                    "application/x-photoshop", "application/zip", "application/octet-stream"))
            } catch (_: android.content.ActivityNotFoundException) {
                lease = null
                model.reportError(StudioOperation.IMPORT)
            } catch (_: IllegalStateException) {
                lease = null
                model.reportError(StudioOperation.IMPORT, StudioFailureReason.ACCESS)
            } catch (_: SecurityException) {
                lease = null
                model.reportError(StudioOperation.IMPORT, StudioFailureReason.ACCESS)
            }
        }
    }
}
