package com.halo.app.ui.workspace

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.*
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.ui.toolkit.HaloRecordAuthority
import kotlinx.coroutines.*
import kotlin.math.*

internal data class RetouchReview(val snapshot: StudioProject, val layer: StudioLayer, val kind: StudioRetouchKind,
                                  val selection: StudioPixelSelection?)

private data class RetouchPreviewKey(val source: Bitmap, val edit: StudioRetouch, val mask: StudioPixelMask?)

@Composable
internal fun StudioRetouchReview(model: StudioViewModel, ticket: RetouchReview, left: Boolean,
                                  current: Boolean, close: () -> Unit) {
    val document = ticket.snapshot.session.current
    val kind = ticket.kind
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val authority = remember { runCatching { HaloRecordAuthority.current(Graph.haloPause) }.getOrNull() }
    val mask = ticket.selection?.mask
    val image = rememberStudioPixelImage(model.service, document, ticket.layer.id)
    val raw = image?.bitmap
    val edge = maxOf(document.width, document.height)
    val (heading, hint) = when (kind) {
        StudioRetouchKind.PATCH -> R.string.editor_studio_patch to R.string.editor_studio_patch_tip
        StudioRetouchKind.PUSH -> R.string.editor_studio_push to R.string.editor_studio_push_tip
        StudioRetouchKind.SOFTEN -> R.string.editor_studio_soften to R.string.editor_studio_soft_tip
        StudioRetouchKind.CUBE -> R.string.editor_studio_lut to R.string.editor_studio_cube_tip
    }
    val title = stringResource(heading)
    val move = kind == StudioRetouchKind.PATCH || kind == StudioRetouchKind.PUSH
    var strength by remember { mutableIntStateOf(if (kind == StudioRetouchKind.CUBE) 100 else 70) }
    var radius by remember { mutableIntStateOf(if (move) (edge / 15).coerceIn(4, 120) else 24) }
    var cube by remember { mutableStateOf<StudioColourCube?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var markers by remember { mutableStateOf(true) }
    var overlay by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf(false) }
    var points by remember { mutableStateOf(emptyList<StudioArtPoint>()) }
    var drag by remember { mutableStateOf(emptyList<StudioArtPoint>()) }
    var precise by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !loading) {
            loading = true
            failed = false
            cube = null
            scope.launch {
                try {
                    val owner = requireNotNull(authority)
                    owner.verify(context, Graph.haloPause)
                    check(uri.scheme == "content")
                    val value = withContext(Dispatchers.IO) {
                        val task = currentCoroutineContext()
                        checkNotNull(context.contentResolver.openInputStream(uri)).use { input ->
                            StudioColourCube.read(input) { task.ensureActive() }
                        }
                    }
                    owner.verify(context, Graph.haloPause)
                    cube = value
                    source = false
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { failed = true }
                finally { loading = false }
            }
        }
    }
    val edit = remember(kind, strength, radius, points, cube) {
        if (move && (points.size != 2 || points.first() == points.last()) ||
            kind == StudioRetouchKind.CUBE && cube == null) null
        else StudioRetouch(kind, strength, radius, points, cube)
    }
    val request = if (raw != null && edit != null) RetouchPreviewKey(raw, edit, mask) else null
    val preview = rememberEffectPreview(request) {
        val frame = requireNotNull(request)
        var owned: Bitmap? = null
        try {
            val value = withContext(Dispatchers.Default) {
                val bitmap = requireNotNull(frame.source.copy(Bitmap.Config.ARGB_8888, true))
                owned = bitmap
                if (studioRetouchPixels(bitmap, frame.edit, frame.mask, edge)) bitmap else null
            }
            if (value != null) owned = null
            value
        } finally { owned?.recycle() }
    }
    val changed = if (request != null && preview?.request == request) preview.bitmap else null
    val pending = loading || image == null || request != null && preview?.request != request
    val frame = if (source || request == null || drag.isNotEmpty()) raw else preview?.bitmap ?: raw
    fun finish(end: StudioArtPoint) {
        val start = drag.firstOrNull() ?: return
        drag = emptyList()
        if (start != end) points = listOf(start, end)
    }
    val input = when (kind) {
        StudioRetouchKind.PATCH -> StudioArtworkInput(StudioArtGesture.TAP, { at, _ ->
            source = false
            points = if (points.size == 1) points + at else listOf(at)
        })
        StudioRetouchKind.PUSH -> StudioArtworkInput(StudioArtGesture.DRAG,
            onStart = { at, _ -> source = false; drag = listOf(at) },
            onMove = { end -> drag.firstOrNull()?.let { drag = listOf(it, end) } },
            onEnd = ::finish, onCancel = { drag = emptyList() })
        else -> StudioArtworkInput(StudioArtGesture.TAP, { _, _ -> })
    }
    StudioEffectReview(title, ticket.layer.name, left, current && changed != null && drag.isEmpty() && !failed,
        pending, source, { source = it }, close, apply = {
            val copy = "$title · ${ticket.layer.name}".take(120).trimEnd(Char::isHighSurrogate)
            model.applyPixels(ticket.snapshot.revision, StudioPixelEdit.Apply(StudioPixelOperation.RETOUCH,
                name = copy, retouch = requireNotNull(edit)), ticket.selection)
            close()
        }, preview = {
            if (frame != null) {
                val trace = drag.ifEmpty { points }
                StudioPixelPreview(frame, current && move, input, if (overlay) mask else null,
                    outline = if (markers) trace else emptyList(), samples = if (markers) trace else emptyList(),
                    radius = radius.toFloat() / edge, fitPane = true)
            } else if (image?.failed == true) Text(stringResource(R.string.studio_preview_error),
                color = Color.White, modifier = Modifier.padding(12.dp))
        }) {
        if (!current) Text(stringResource(R.string.zone5_document_changed), color = MaterialTheme.colorScheme.error)
        Text(stringResource(hint))
        if (kind == StudioRetouchKind.CUBE) {
            Button({
                try { checkNotNull(authority).verify(context, Graph.haloPause); pick.launch(arrayOf("*/*")) }
                catch (_: Exception) { failed = true }
            }, Modifier.fillMaxWidth(), enabled = !loading && current && authority != null) {
                Text(stringResource(R.string.editor_studio_choose_cube))
            }
            cube?.let { Text("${it.size} × ${it.size} × ${it.size} · RGB", style = MaterialTheme.typography.labelLarge) }
            if (failed) Text(stringResource(R.string.editor_studio_cube_error), color = MaterialTheme.colorScheme.error)
        }
        if (request != null && !pending && preview?.failed == true)
            Text(stringResource(R.string.studio_preview_error), color = MaterialTheme.colorScheme.error)
        else if (request != null && !pending && changed == null)
            Text(stringResource(R.string.editor_studio_no_difference), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (move || mask != null) EditorStrip {
            if (move) {
                FilterChip(markers, { markers = !markers }, label = { Text(stringResource(R.string.editor_studio_markers)) })
                TextButton({ points = emptyList(); precise = false; source = false }) { Text(uiText("Reset")) }
            }
            if (mask != null) FilterChip(overlay, { overlay = !overlay },
                label = { Text(stringResource(R.string.editor_studio_show_selection)) })
        }
        ToneSlider(R.string.editor_studio_strength, strength, 1..100, "$strength%") { strength = it; source = false }
        if (kind != StudioRetouchKind.CUBE)
            ToneSlider(R.string.editor_studio_radius, radius, 4..120, "$radius px") { radius = it; source = false }
        if (move) {
            FilterChip(precise, {
                precise = !precise
                if (precise && points.size < 2) {
                    val a = points.firstOrNull() ?: StudioArtPoint(.45f, .5f)
                    points = listOf(a, StudioArtPoint(if (a.x < .9f) a.x + .05f else a.x - .05f, a.y))
                }
            }, label = { Text(stringResource(R.string.editor_studio_position)) })
            if (precise) for (index in points.indices) {
                val point = points[index]
                val label = stringResource(if (index == 0) R.string.editor_studio_sample else R.string.editor_studio_destination)
                fun position(next: StudioArtPoint) {
                    source = false
                    points = points.toMutableList().apply { set(index, next) }
                }
                AxisSlider("$label · X", point.x) { position(point.copy(x = it)) }
                AxisSlider("$label · Y", point.y) { position(point.copy(y = it)) }
            }
        }
        HorizontalDivider()
        if (mask != null) Text(stringResource(R.string.editor_studio_only_mask), color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.editor_studio_raster_copy), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AxisSlider(label: String, value: Float, change: (Float) -> Unit) {
    val n = (value * 1000).roundToInt()
    Text("$label · $n", style = MaterialTheme.typography.labelLarge)
    Slider(value, { change((it * 1000).roundToInt() / 1000f) },
        Modifier.semantics { contentDescription = label; stateDescription = n.toString() }, steps = 999)
}
