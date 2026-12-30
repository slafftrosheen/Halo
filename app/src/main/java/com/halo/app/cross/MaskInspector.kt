package com.halo.app.cross

import android.graphics.Bitmap
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip

/** Right and bottom are exclusive, just like the bitmap writer. Never clip a reviewed size silently. */
internal fun maskBounds(fields: List<String>, width: Int, height: Int): Rect? {
    if (fields.size != 4) return null
    val (left, top, w, h) = fields.map { it.toIntOrNull() ?: return null }
    if (left < 0 || top < 0 || w !in 1..width || h !in 1..height || left > width - w || top > height - h) return null
    return Rect(left, top, left + w, top + h)
}

private fun Rect.toFields() = listOf(left, top, width(), height()).map(Int::toString)

@Composable
internal fun MaskInspectorButton(image: Bitmap, areas: List<Rect>, enabled: Boolean, commit: (List<Rect>) -> Unit) {
    var open by remember(image, areas) { mutableStateOf(false) }
    TextButton({ open = true }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(stringResource(if (areas.isEmpty()) R.string.editor_mask_new else R.string.editor_mask_precise))
    }
    if (!open || !enabled) return
    var index by remember { mutableIntStateOf(areas.lastIndex) }
    var zoom by remember { mutableStateOf(false) }
    val start = areas.getOrNull(index)
    val width = image.width
    val height = image.height
    val initial = start ?: Rect(width / 4, height / 3, (width - width / 4), (height / 3 + maxOf(1, height / 10)).coerceAtMost(height))
    var fields by remember(index) { mutableStateOf(initial.toFields()) }
    val preview = maskBounds(fields, width, height)
    val others = remember(index, areas) { areas.filterIndexed { number, _ -> number != index } }
    val ready = preview != null && preview !in others && preview != start && (index >= 0 || areas.size < 256)
    EditorReview(stringResource(R.string.editor_mask_resize), { open = false },
        confirm = uiText("Apply"), enabled = ready, onApply = {
            if (ready && preview != null) {
                val next = areas.toMutableList()
                if (index >= 0) next[index] = preview else next.add(preview)
                commit(next)
                open = false
            }
        }) {
        if (areas.isNotEmpty()) {
            Text(stringResource(R.string.editor_mask_choose), style = MaterialTheme.typography.bodySmall)
            EditorStrip {
                OutlinedButton({ index = (index - 1).coerceAtLeast(0) }, enabled = index > 0) { Text(uiText("Previous")) }
                OutlinedButton({ index++ }, enabled = index < areas.lastIndex) { Text(uiText("Next")) }
                OutlinedButton({ index = -1 }, enabled = index >= 0 && areas.size < 256) { Text(stringResource(R.string.editor_mask_new)) }
            }
        }
        Text(if (start == null) stringResource(R.string.editor_mask_new)
             else stringResource(R.string.editor_mask_select, index + 1, areas.size),
            style = MaterialTheme.typography.titleMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        val picture = remember(image) { image.asImageBitmap() }
        val window = if (!zoom || preview == null) Rect(0, 0, width, height) else {
            val padding = maxOf(8, maxOf(preview.width(), preview.height()) / 4)
            Rect(maxOf(0, preview.left - padding), maxOf(0, preview.top - padding),
                minOf(width, preview.right + padding), minOf(height, preview.bottom + padding))
        }
        val accent = MaterialTheme.colorScheme.primary
        Box(Modifier.fillMaxWidth(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            val ratio = window.width().toFloat() / window.height()
            Canvas(Modifier.widthIn(max = (280f * ratio).dp).fillMaxWidth().aspectRatio(ratio)) {
                drawImage(picture, srcOffset = IntOffset(window.left, window.top),
                    srcSize = IntSize(window.width(), window.height()),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()))
                val sx = size.width / window.width()
                val sy = size.height / window.height()
                fun point(r: Rect) = Offset((r.left - window.left) * sx, (r.top - window.top) * sy)
                fun extent(r: Rect) = Size(r.width() * sx, r.height() * sy)
                clipRect {
                    others.forEach { drawRect(Color.Black, point(it), extent(it)) }
                    preview?.let {
                        drawRect(Color.Black, point(it), extent(it))
                        drawRect(Color.White, point(it), extent(it), style = Stroke(3.dp.toPx()))
                        drawRect(accent, point(it), extent(it), style = Stroke(1.5.dp.toPx()))
                    }
                }
            }
        }
        EditorStrip {
            Text("$width × $height px", style = MaterialTheme.typography.labelLarge)
            TextButton({ zoom = !zoom }, enabled = preview != null) {
                Text(stringResource(if (zoom) R.string.editor_mask_show_all else R.string.editor_mask_zoom))
            }
        }
        Text(stringResource(R.string.editor_mask_instructions), style = MaterialTheme.typography.bodySmall)
        val labels = listOf(R.string.editor_mask_left, R.string.editor_mask_top, R.string.editor_width, R.string.editor_height)
        val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val widthDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
        val columns = if (widthDp < 280 * scale || scale > 1.4f) 1 else 2
        fields.indices.chunked(columns).forEach { group ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                group.forEach { i ->
                    OutlinedTextField(fields[i], { input ->
                        fields = fields.toMutableList().apply { set(i, input.filter(Char::isDigit).take(7)) }
                    }, Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        label = { Text(stringResource(labels[i])) }, isError = preview == null)
                }
            }
        }
        if (preview == null) Text(stringResource(R.string.editor_mask_invalid), color = MaterialTheme.colorScheme.error)
        if (start != null) TextButton({ commit(others); open = false }, Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.editor_mask_remove), color = MaterialTheme.colorScheme.error)
        }
    }
}
