package com.halo.app.ui.cards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.*

internal data class ChatPin(val lat: Float, val lon: Float, val name: String)

internal fun parseChatMap(text: String): List<ChatPin>? {
    if (text.length !in 1..2048) return null
    val lines = text.lines().filterNot(String::isBlank)
    if (lines.size !in 1..16) return null
    return lines.map { line ->
        val cells = line.split('|').map(String::trim)
        if (cells.size != 3 || cells[2].length !in 1..64 || cells[2].any { it.isISOControl() }) return null
        val lat = cells[0].toFloatOrNull()?.takeIf { it in -90f..90f } ?: return null
        val lon = cells[1].toFloatOrNull()?.takeIf { it in -180f..180f } ?: return null
        ChatPin(lat, lon, cells[2])
    }
}

@Composable
internal fun ChatMap(pins: List<ChatPin>) = key(LocalChatTableOwner.current, pins) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var zoom by rememberSaveable { mutableIntStateOf(1) }
    val pin = pins[index.coerceIn(pins.indices)]
    val resources = LocalContext.current.resources
    val land by produceState<Path?>(null, resources) {
        value = withContext(Dispatchers.IO) {
            // Natural Earth 1:110m. Read only packaged outlines. Never request device location or tiles.
            val path = Path()
            resources.openRawResource(R.raw.halo_world_lines).bufferedReader().useLines { lines ->
                for (line in lines) {
                    val coords = line.split(' ').map(String::toInt)
                    for (i in coords.indices step 2) {
                        val x = coords[i] / 100f
                        val y = -coords[i+1] / 100f
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close()
                }
            }
            path
        }
    }
    val colors = MaterialTheme.colorScheme
    val zoomIn = stringResource(R.string.preview_zoom_in)
    val zoomOut = stringResource(R.string.preview_zoom_out)
    val label = pin.name + " · " + pin.lat + ", " + pin.lon
    val projection = remember(pins, pin, zoom) {
        val x = if (zoom == 1) 0f else pin.lon
        val y = if (zoom == 1) 0f else pin.lat.coerceIn(-90f + 90f/zoom, 90f - 90f/zoom)
        Offset(x, y)
    }
    fun position(p: ChatPin, width: Float): Offset {
        val dx = p.lon - projection.x
        val scale = width * zoom / 360f
        return Offset(width / 2 + (if (abs(dx) > 180) dx - sign(dx) * 360 else dx) * scale,
            width / 4 - (p.lat - projection.y) * scale)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Canvas(Modifier.fillMaxWidth().aspectRatio(2f).clip(RoundedCornerShape(14.dp))
            .semantics { contentDescription = label }
            .pointerInput(pins, projection, zoom) {
                detectTapGestures { point ->
                    val nearest = pins.indices.minByOrNull { (position(pins[it], size.width.toFloat()) - point).getDistance() }
                    if (nearest != null && (position(pins[nearest], size.width.toFloat()) - point).getDistance() < 24.dp.toPx()) index = nearest
                }
            }) {
            drawRect(colors.secondaryContainer)
            val factor = size.width * zoom / 360f
            land?.let { shape ->
                for (wrap in -1..1) withTransform({
                    translate(center.x + (360 * wrap - projection.x) * factor, center.y + projection.y * factor)
                    scale(factor, factor, Offset.Zero)
                }) {
                    drawPath(shape, colors.surface)
                    drawPath(shape, colors.outline.copy(alpha = .55f), style = Stroke(width = 0.6.dp.toPx() / factor))
                }
            }
            for (p in pins) drawCircle(colors.secondary, 4.dp.toPx(), position(p, size.width))
            val centerPin = position(pin, size.width)
            drawCircle(colors.primary.copy(alpha = .22f), 14.dp.toPx(), centerPin)
            drawCircle(colors.surface, 8.dp.toPx(), centerPin)
            drawCircle(colors.primary, 6.dp.toPx(), centerPin)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.preview_map_credit), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall)
            IconButton({ zoom /= 2 }, Modifier.semantics { contentDescription = zoomOut }, enabled = zoom > 1) { Text("−", style = MaterialTheme.typography.titleLarge) }
            Text("×$zoom")
            IconButton({ zoom *= 2 }, Modifier.semantics { contentDescription = zoomIn }, enabled = zoom < 16) { Text("+", style = MaterialTheme.typography.titleLarge) }
        }
        PageButtons(index, pins.size) { index = it }
        com.halo.app.ui.screens.home.ChatPinDirections(pin.lat, pin.lon)
    }
}
