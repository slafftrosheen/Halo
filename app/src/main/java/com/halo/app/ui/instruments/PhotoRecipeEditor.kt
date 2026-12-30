package com.halo.app.ui.instruments

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.*
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import kotlinx.coroutines.*
import kotlin.math.roundToInt

internal enum class PhotoPanel(val label: Int) {
    ADJUST(R.string.editor_adjust), CROP(R.string.editor_crop), LOOKS(R.string.editor_looks), OUTPUT(R.string.editor_output),
}

internal fun ratioCrop(width: Int, height: Int, ratio: Float, turns: Int): CanvasImageCrop {
    require(width > 0 && height > 0 && ratio > 0 && ratio.isFinite())
    val target = if (turns % 2 == 0) ratio else 1f / ratio
    val current = width.toFloat() / height
    val w = (1000f * target / current).roundToInt().coerceIn(1, 1000)
    val h = (1000f * current / target).roundToInt().coerceIn(1, 1000)
    return CanvasImageCrop((1000 - w) / 2, (1000 - h) / 2, w, h)
}

/** A drag is a single history step. Discrete controls finish immediately. */
internal data class PhotoHistory(
    val current: CanvasImageRecipe, val past: List<CanvasImageRecipe> = emptyList(),
    val redo: List<CanvasImageRecipe> = emptyList(), val start: CanvasImageRecipe? = null,
) {
    fun drag(next: CanvasImageRecipe) = copy(current = next, start = start ?: current)
    fun finish(): PhotoHistory {
        if (start == null || start == current) return copy(start = null)
        return PhotoHistory(current, (past + start).takeLast(32))
    }
    fun set(next: CanvasImageRecipe) = finish().drag(next).finish()
    fun undo() = if (past.isEmpty()) this else PhotoHistory(past.last(), past.dropLast(1), redo + current)
    fun forward() = if (redo.isEmpty()) this else PhotoHistory(redo.last(), past + current, redo.dropLast(1))
}

/** A screen session can retain edit values and a bounded history without holding the preview pixels. */
internal class PhotoSession(initial: CanvasImageRecipe, cropFirst: Boolean = false) {
    val panel = mutableStateOf(if (cropFirst) PhotoPanel.CROP else PhotoPanel.ADJUST)
    val history = mutableStateOf(PhotoHistory(initial))
}

private val photoLooks = listOf(
    R.string.editor_natural to PhotoTuning(), R.string.editor_warm to PhotoTuning(light = 8, warmth = 33, colour = 7),
    R.string.editor_cool to PhotoTuning(warmth = -25, contrast = 6),
    R.string.editor_mono to PhotoTuning(colour = -100, contrast = 18),
    R.string.editor_vivid to PhotoTuning(colour = 30, contrast = 14, light = 3),
    R.string.editor_soft to PhotoTuning(light = 8, contrast = -18, warmth = 6),
)

@Composable
internal fun PhotoRecipeEditor(
    title: String, subtitle: String, saveLabel: String, initial: CanvasImageRecipe, busy: Boolean,
    startWithCrop: Boolean = false, album: Boolean = false, failed: Boolean = false,
    retained: PhotoSession? = null, load: suspend () -> Bitmap, close: () -> Unit, save: (CanvasImageRecipe) -> Unit,
    extra: @Composable (Bitmap, Bitmap) -> Unit = { _, _ -> },
) {
    val session = retained ?: remember { PhotoSession(initial, startWithCrop) }
    var panel by session.panel
    var history by session.history
    DisposableEffect(session) { onDispose { session.history.value = session.history.value.finish() } }
    val recipe = history.current
    var readFailed by remember { mutableStateOf(false) }
    var previewFailed by remember(recipe) { mutableStateOf(false) }
    val original by produceState<Bitmap?>(null) {
        try { value = load() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { readFailed = true }
        catch (_: OutOfMemoryError) { readFailed = true }
    }
    // Keep the last frame during a drag. A stale frame can never enable the save button.
    var preview by remember { mutableStateOf<Pair<CanvasImageRecipe, Bitmap>?>(null) }
    LaunchedEffect(recipe, original) {
        val source = original ?: return@LaunchedEffect
        val edit = recipe
        try {
            delay(65)
            val image = withContext(Dispatchers.Default) {
                val owned = requireNotNull(source.copy(Bitmap.Config.ARGB_8888, false))
                CanvasImageTools.transformOwnedBitmap(owned, edit, preview = true)
            }
            preview = edit to image
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { previewFailed = true }
        catch (_: OutOfMemoryError) { previewFailed = true }
    }
    val ready = preview?.first == recipe && !readFailed && !previewFailed
    val canChange = !busy && original != null
    val selected = recipe.tuning
    fun discrete(next: CanvasImageRecipe) { history = history.set(next) }
    fun continuous(next: CanvasImageRecipe) { history = history.drag(next) }
    fun finish() { history = history.finish() }
    EditorReview(title, close, saveLabel, enabled = ready && (!album || recipe != initial), busy = busy,
        onApply = { if (ready) save(recipe) }) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(subtitle, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 3,
                overflow = TextOverflow.Ellipsis)
            IconButton({ history = history.undo() }, enabled = canChange && history.past.isNotEmpty()) {
                HaloIcon(R.drawable.halo_ic_undo, uiText("Undo"))
            }
            IconButton({ history = history.forward() }, enabled = canChange && history.redo.isNotEmpty()) {
                HaloIcon(R.drawable.halo_ic_redo, uiText("Redo"))
            }
        }
        val source = original
        val adjusted = preview?.second
        if (readFailed || previewFailed) Text(uiText("Image preview unavailable"), color = MaterialTheme.colorScheme.error)
        if (source != null && adjusted != null) {
            EditorCompare { after ->
                val bitmap = if (after) adjusted else source
                Image(bitmap.asImageBitmap(), if (after) stringResource(R.string.editor_after) else stringResource(R.string.editor_before),
                    Modifier.fillMaxWidth().height(192.dp), contentScale = ContentScale.Fit)
            }
        } else if (!readFailed && !previewFailed) Box(Modifier.fillMaxWidth().height(192.dp), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.editor_preview_load))
        }
        if (!ready && !readFailed && !previewFailed) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
        else Spacer(Modifier.height(3.dp))
        if (failed) Text(stringResource(R.string.editor_photo_failed), color = MaterialTheme.colorScheme.error)
        EditorStrip {
            PhotoPanel.entries.forEach { option ->
                FilterChip(panel == option, { finish(); panel = option }, enabled = !busy,
                    label = { Text(stringResource(option.label)) })
            }
        }
        when (panel) {
            PhotoPanel.ADJUST -> PhotoTuningControls(selected, canChange, { continuous(recipe.copy(tuning = it)) }, ::finish)
            PhotoPanel.CROP -> if (source != null) PhotoCropControls(source, recipe, canChange, ::discrete, ::continuous, ::finish)
            PhotoPanel.LOOKS -> EditorStrip {
                photoLooks.forEach { (name, tuning) ->
                    val choice = tuning.copy(tilt = selected.tilt)
                    FilterChip(selected == choice, { discrete(recipe.copy(tuning = choice)) }, enabled = canChange,
                        label = { Text(stringResource(name)) })
                }
            }
            PhotoPanel.OUTPUT -> {
                Text(uiText("Maximum output size"), style = MaterialTheme.typography.labelLarge)
                if (album) Text(stringResource(R.string.editor_photo_budget), style = MaterialTheme.typography.bodySmall)
                EditorStrip {
                    listOf(512, 1024, 2048, 4096).forEach { edge ->
                        FilterChip(recipe.maxEdge == edge, { discrete(recipe.copy(maxEdge = edge)) },
                            enabled = canChange, label = { Text("$edge px") })
                    }
                }
                EditorStrip {
                    CanvasImageFormat.entries.forEach { format ->
                        FilterChip(recipe.format == format, { discrete(recipe.copy(format = format)) },
                            enabled = canChange, label = { Text(format.name) })
                    }
                }
                if (ready && !busy && source != null && adjusted != null) extra(adjusted, source)
            }
        }
        Text(recipe.format.name + "  ·  " + stringResource(R.string.editor_pixel_cap, recipe.maxEdge),
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (recipe.format == CanvasImageFormat.JPEG) Text(uiText("PNG retains transparency; JPEG uses a white background."),
            style = MaterialTheme.typography.bodySmall)
        TextButton({ discrete(initial) }, enabled = canChange && recipe != initial) { Text(uiText("Reset")) }
    }
}

@Composable
internal fun PhotoTuningControls(
    edit: PhotoTuning, enabled: Boolean, change: (PhotoTuning) -> Unit, finish: () -> Unit,
) {
    @Composable fun adjust(label: String, number: Int, angle: Boolean = false, apply: (Int) -> PhotoTuning) {
        val value = if (angle) "${number / 10f}°" else number.toString()
        Column {
            Row(Modifier.fillMaxWidth()) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text(value, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Slider(number.toFloat(), { change(apply(it.roundToInt())) }, enabled = enabled,
                valueRange = if (angle) -450f..450f else -100f..100f, onValueChangeFinished = finish,
                modifier = Modifier.semantics { contentDescription = label; stateDescription = value })
        }
    }
    adjust(uiText("Light"), edit.light) { edit.copy(light = it) }
    adjust(stringResource(R.string.editor_contrast), edit.contrast) { edit.copy(contrast = it) }
    adjust(uiText("Colour"), edit.colour) { edit.copy(colour = it) }
    adjust(uiText("Warmth"), edit.warmth) { edit.copy(warmth = it) }
    adjust(stringResource(R.string.editor_scan_correct), edit.tilt, true) { edit.copy(tilt = it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoCropControls(
    image: Bitmap, edit: CanvasImageRecipe, enabled: Boolean, set: (CanvasImageRecipe) -> Unit,
    drag: (CanvasImageRecipe) -> Unit, finish: () -> Unit,
) {
    val free = CanvasImageCrop(0, 0, 1000, 1000)
    val crop = edit.crop ?: if (edit.squareCrop) ratioCrop(image.width, image.height, 1f, 0) else free
    fun custom(value: CanvasImageCrop) = edit.copy(squareCrop = false, crop = value.takeUnless { value == free })
    val latestCrop by rememberUpdatedState(crop)
    val applyDrag by rememberUpdatedState(drag)
    val onFinish by rememberUpdatedState(finish)
    val current by rememberUpdatedState(edit)
    EditorStrip {
        FilterChip(crop == free, { set(custom(free)) }, enabled = enabled, label = { Text(uiText("Free")) })
        listOf("1:1" to 1f, "4:5" to .8f, "3:2" to 1.5f, "16:9" to 16f / 9f, "9:16" to 9f / 16f).forEach { (name, ratio) ->
            val shape = ratioCrop(image.width, image.height, ratio, edit.quarterTurns)
            FilterChip(crop != free && shape.width == crop.width && shape.height == crop.height,
                { set(custom(shape)) }, enabled = enabled, label = { Text(name) })
        }
    }
    EditorStrip {
        TextButton({ set(edit.copy(quarterTurns = (edit.quarterTurns + 3) % 4)) }, enabled = enabled) { Text(uiText("Rotate left")) }
        TextButton({ set(edit.copy(quarterTurns = (edit.quarterTurns + 1) % 4)) }, enabled = enabled) { Text(uiText("Rotate right")) }
        FilterChip(edit.mirrorHorizontal, { set(edit.copy(mirrorHorizontal = !edit.mirrorHorizontal)) },
            enabled = enabled, label = { Text(uiText("Mirror horizontally")) })
    }
    BoxWithConstraints(Modifier.fillMaxWidth().height(172.dp), contentAlignment = Alignment.Center) {
        val scale = minOf(maxWidth.value / image.width, maxHeight.value / image.height)
        Box(Modifier.size((scale * image.width).dp, (scale * image.height).dp)) {
            Image(image.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Canvas(Modifier.matchParentSize().pointerInput(image, enabled) {
                if (!enabled) return@pointerInput
                var start = latestCrop
                var delta = Offset.Zero
                var tracking = false
                detectDragGestures(onDragStart = { pos ->
                    start = latestCrop
                    delta = Offset.Zero
                    val x = pos.x * 1000f / size.width
                    val y = pos.y * 1000f / size.height
                    tracking = x >= start.x && x <= start.x + start.width && y >= start.y && y <= start.y + start.height
                }, onDragEnd = { onFinish() }, onDragCancel = { onFinish() }) { event, movement ->
                    if (tracking) {
                        event.consume()
                        delta += movement
                        val x = (start.x + delta.x * 1000f / size.width).roundToInt().coerceIn(0, 1000 - start.width)
                        val y = (start.y + delta.y * 1000f / size.height).roundToInt().coerceIn(0, 1000 - start.height)
                        if (x != latestCrop.x || y != latestCrop.y)
                            applyDrag(current.copy(crop = start.copy(x = x, y = y), squareCrop = false))
                    }
                }
            }) {
                val x = crop.x / 1000f * size.width
                val y = crop.y / 1000f * size.height
                val w = crop.width / 1000f * size.width
                val h = crop.height / 1000f * size.height
                val shade = Color.Black.copy(alpha = .56f)
                drawRect(shade, Offset.Zero, Size(size.width, y))
                drawRect(shade, Offset(0f, y + h), Size(size.width, (size.height - y - h).coerceAtLeast(0f)))
                drawRect(shade, Offset(0f, y), Size(x, h))
                drawRect(shade, Offset(x + w, y), Size((size.width - x - w).coerceAtLeast(0f), h))
                drawRect(Color.White, Offset(x, y), Size(w, h), style = Stroke(width = 1.5.dp.toPx()))
                for (n in 1..2) {
                    val line = Color.White.copy(alpha = .58f)
                    drawLine(line, Offset(x + n * w / 3, y), Offset(x + n * w / 3, y + h))
                    drawLine(line, Offset(x, y + h * n / 3), Offset(x + w, y + h * n / 3))
                }
            }
        }
    }
    Text(stringResource(R.string.editor_photo_drag), style = MaterialTheme.typography.bodySmall)
    @Composable fun edges(label: String, start: Int, extent: Int, update: (Int, Int) -> CanvasImageCrop) {
        Column {
            Text("$label  ·  ${extent / 10f}%", style = MaterialTheme.typography.labelLarge)
            RangeSlider(value = start.toFloat()..(start + extent).toFloat(),
                onValueChange = { v ->
                    val low = v.start.roundToInt()
                    val high = v.endInclusive.roundToInt()
                    if (high - low >= 10) drag(custom(update(low, high - low)))
                }, modifier = Modifier.semantics { contentDescription = label },
                valueRange = 0f..1000f, enabled = enabled, onValueChangeFinished = finish)
        }
    }
    edges(stringResource(R.string.editor_width), crop.x, crop.width) { x, w -> crop.copy(x = x, width = w) }
    edges(stringResource(R.string.editor_height), crop.y, crop.height) { y, h -> crop.copy(y = y, height = h) }
}
