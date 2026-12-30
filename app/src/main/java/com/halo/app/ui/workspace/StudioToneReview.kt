package com.halo.app.ui.workspace

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.ui.instruments.EditorStrip
import kotlin.math.*

internal enum class StudioToneTool(val key: String, @StringRes val title: Int) {
    CURVES("studio.curves_layer", R.string.editor_studio_curves),
    LEVELS("studio.levels_layer", R.string.editor_studio_levels),
    HSL("studio.hsl", R.string.editor_studio_hsl),
    GRADIENT("studio.gradient_map", R.string.editor_studio_gradient),
}

internal data class ToneReview(val project: StudioProject, val layer: StudioLayer, val tool: StudioToneTool)

@Composable
internal fun StudioToneReview(
    model: StudioViewModel, ticket: ToneReview, left: Boolean, current: Boolean, close: () -> Unit,
) {
    val document = ticket.project.session.current
    val layer = ticket.layer
    val start = layer.tone ?: StudioTone()
    var tone by remember(ticket) {
        mutableStateOf(if (ticket.tool == StudioToneTool.GRADIENT && start.mix == 0) start.copy(mix = 80) else start)
    }
    var mode by remember(ticket) { mutableStateOf(ticket.tool) }
    val canAdd = document.layers.size < StudioDocument.MAX_LAYERS
    var add by remember(ticket) { mutableStateOf(canAdd && layer.tone == null) }
    var source by remember(ticket) { mutableStateOf(false) }
    var valid by remember(ticket) { mutableStateOf(true) }
    var edit by remember(ticket) { mutableIntStateOf(0) }
    fun change(value: StudioTone) { source = false; tone = value }
    fun reset(value: StudioTone) { edit++; valid = true; change(value) }
    val before = rememberEffectPreview(document) { model.service.previewDocument(document) }
    val adjusted = remember(tone, document) {
        if (tone == start) document else document.apply(document.toneCommand(layer, tone, null))
    }
    val after = rememberEffectPreview(adjusted.takeUnless { it === document }) { model.service.previewDocument(adjusted) }
    val preview = if (source || adjusted === document) before else after
    val updating = before?.request != document || adjusted !== document && after?.request != adjusted
    val title = stringResource(mode.title)
    val ready = current && valid && tone != start && before?.bitmap != null && after?.bitmap != null
    StudioEffectReview(title, layer.name, left, ready, updating, source, { source = it }, close, apply = {
        val fields = buildMap<String, Any> {
            put("layerId", layer.id)
            put("tone", tone.fields)
            if (add) put("name", "$title · ${layer.name}".take(120).trimEnd(Char::isHighSurrogate))
        }
        model.edit(ticket.project.revision, "adjust_photo", fields)
        close()
    }, preview = {
        val photo = preview?.bitmap
        when {
            photo != null -> Image(photo.asImageBitmap(), title, Modifier.fillMaxSize())
            !updating -> Text(stringResource(R.string.studio_preview_error), color = Color.White, modifier = Modifier.padding(12.dp))
        }
    }) {
        if (!current) Text(stringResource(R.string.zone5_document_changed), color = MaterialTheme.colorScheme.error)
        EditorStrip {
            for (choice in StudioToneTool.entries) FilterChip(mode == choice, {
                mode = choice
                valid = true
                source = false
                if (choice == StudioToneTool.GRADIENT && tone.mix == 0) change(tone.copy(mix = 80))
            }, label = { Text(stringResource(choice.title)) })
        }
        key(mode, edit) {
            when (mode) {
                StudioToneTool.CURVES -> {
                    ResponseGraph(tone, ::change)
                    Text(stringResource(R.string.editor_studio_curve_drag), style = MaterialTheme.typography.bodySmall)
                    ToneSlider(R.string.editor_studio_dark, tone.shadows, 0..255) { change(tone.copy(shadows = it)) }
                    ToneSlider(R.string.editor_studio_middle, tone.middle, 0..255) { change(tone.copy(middle = it)) }
                    ToneSlider(R.string.editor_studio_lights, tone.lights, 0..255) { change(tone.copy(lights = it)) }
                }
                StudioToneTool.LEVELS -> {
                    ToneSlider(R.string.editor_studio_black, tone.black, 0..254) { change(tone.copy(black = it,
                        white = maxOf(tone.white, it + 1))) }
                    ToneSlider(R.string.editor_studio_white, tone.white, 1..255) { change(tone.copy(white = it,
                        black = minOf(tone.black, it - 1))) }
                    ToneSlider(R.string.editor_studio_gamma, tone.gamma, 20..400, "%.2f".format(tone.gamma / 100f)) {
                        change(tone.copy(gamma = it))
                    }
                }
                StudioToneTool.HSL -> {
                    ToneSlider(R.string.editor_studio_hue, tone.hue, -180..180, "${tone.hue}°") { change(tone.copy(hue = it)) }
                    ToneSlider(R.string.editor_studio_chroma, tone.chroma, -100..100, "${tone.chroma}%") { change(tone.copy(chroma = it)) }
                    ToneSlider(R.string.editor_studio_light, tone.lightness, -100..100, "${tone.lightness}%") { change(tone.copy(lightness = it)) }
                }
                StudioToneTool.GRADIENT -> ToneGradient(tone, ::change, { valid = it })
            }
        }
        EditorStrip {
            OutlinedButton({
                reset(when (mode) {
                    StudioToneTool.CURVES -> tone.copy(shadows = 64, middle = 128, lights = 192)
                    StudioToneTool.LEVELS -> tone.copy(black = 0, white = 255, gamma = 100)
                    StudioToneTool.HSL -> tone.copy(hue = 0, chroma = 0, lightness = 0)
                    StudioToneTool.GRADIENT -> tone.copy(darkRgb = StudioTone().darkRgb, lightRgb = StudioTone().lightRgb, mix = 0)
                })
            }) { Text(stringResource(R.string.editor_studio_tone_reset)) }
            TextButton({ reset(StudioTone()) }) { Text(stringResource(R.string.editor_studio_tone_all)) }
        }
        HorizontalDivider()
        Text(stringResource(R.string.editor_studio_tone_body), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().toggleable(add, canAdd, Role.Checkbox) { add = it }.heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Checkbox(add, null, enabled = canAdd)
            Text(stringResource(R.string.editor_studio_tone_copy))
        }
        if (!canAdd) Text(stringResource(R.string.editor_studio_limit), style = MaterialTheme.typography.bodySmall)
        if (!updating && (after?.bitmap == null && tone != start || before?.bitmap == null))
            Text(stringResource(R.string.studio_preview_error), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
internal fun ToneSlider(@StringRes res: Int, value: Int, range: IntRange, display: String = value.toString(), change: (Int) -> Unit) {
    val label = stringResource(res)
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text(display, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        Slider(value.toFloat(), { change(it.roundToInt()) }, Modifier.semantics {
            contentDescription = label; stateDescription = display
        }, valueRange = range.first.toFloat()..range.last.toFloat())
    }
}

@Composable
private fun ResponseGraph(tone: StudioTone, change: (StudioTone) -> Unit) {
    val palette = MaterialTheme.colorScheme
    val values = remember(tone) { tone.copy(black = 0, white = 255, gamma = 100).response() }
    val update by rememberUpdatedState(change)
    val latest by rememberUpdatedState(tone)
    Canvas(Modifier.fillMaxWidth().height(126.dp).background(palette.surfaceContainerHighest, MaterialTheme.shapes.medium)
        .padding(10.dp).pointerInput(Unit) {
            var anchor = 1
            fun move(y: Float) {
                val value = (255f * (1f - y / size.height)).roundToInt().coerceIn(0, 255)
                update(when (anchor) {
                    1 -> latest.copy(shadows = value)
                    2 -> latest.copy(middle = value)
                    else -> latest.copy(lights = value)
                })
            }
            detectDragGestures(onDragStart = {
                anchor = (it.x * 4f / size.width).roundToInt().coerceIn(1, 3)
                move(it.y)
            }) { point, _ -> point.consume(); move(point.position.y) }
        }) {
        fun point(i: Int) = Offset(i / 255f * size.width, (1f - values[i] / 255f) * size.height)
        for (i in 0..4) {
            val x = i * size.width / 4f
            val y = i * size.height / 4f
            drawLine(palette.outlineVariant, Offset(x, 0f), Offset(x, size.height))
            drawLine(palette.outlineVariant, Offset(0f, y), Offset(size.width, y))
        }
        val curve = Path().apply {
            moveTo(0f, size.height)
            for (i in 1..255) { val p = point(i); lineTo(p.x, p.y) }
        }
        drawPath(curve, palette.primary, style = Stroke(2.dp.toPx()))
        for (i in listOf(64, 128, 192)) {
            drawCircle(palette.primary, 6.dp.toPx(), point(i))
            drawCircle(palette.onPrimary, 3.dp.toPx(), point(i))
        }
    }
}

private val tonePairs = listOf(0x182444 to 0xffdfa8, 0x151515 to 0xffffff, 0x18252c to 0xc3ebd7,
    0x471633 to 0xffb49a, 0x12226a to 0xffd52a, 0x0d152f to 0xb9baff, 0x291e13 to 0xf6e2cb)

@Composable
private fun ToneGradient(tone: StudioTone, change: (StudioTone) -> Unit, valid: (Boolean) -> Unit) {
    fun hex(value: Int) = "%06X".format(value)
    var dark by remember { mutableStateOf(hex(tone.darkRgb)) }
    var light by remember { mutableStateOf(hex(tone.lightRgb)) }
    fun set(a: String, b: String, amount: Int = tone.mix) {
        dark = a
        light = b
        val good = listOf(a, b).all { it.matches(Regex("[0-9A-Fa-f]{6}")) }
        valid(good)
        if (good) change(tone.copy(darkRgb = a.toInt(16), lightRgb = b.toInt(16), mix = amount))
    }
    fun swatch(a: Int, b: Int) = Brush.horizontalGradient(listOf(Color(a or -0x1000000), Color(b or -0x1000000)))
    Box(Modifier.fillMaxWidth().height(40.dp).background(swatch(tone.darkRgb, tone.lightRgb), MaterialTheme.shapes.medium))
    EditorStrip {
        tonePairs.forEachIndexed { index, (a, b) ->
            val description = stringResource(R.string.editor_studio_gradient_pick, index + 1)
            Surface(onClick = { set(hex(a), hex(b), tone.mix.takeIf { it > 0 } ?: 80) },
                shape = MaterialTheme.shapes.medium, modifier = Modifier.size(52.dp).semantics {
                    contentDescription = description
                    selected = tone.darkRgb == a && tone.lightRgb == b
                }) { Box(Modifier.fillMaxSize().background(swatch(a, b))) }
        }
        OutlinedButton({ set(light, dark) }) { Text(stringResource(R.string.editor_studio_reverse)) }
    }
    OutlinedTextField(dark, { set(it.removePrefix("#").take(6), light) }, singleLine = true,
        label = { Text(stringResource(R.string.editor_studio_dark)) }, prefix = { Text("#") },
        modifier = Modifier.fillMaxWidth())
    OutlinedTextField(light, { set(dark, it.removePrefix("#").take(6)) }, singleLine = true,
        label = { Text(stringResource(R.string.editor_studio_lights)) }, prefix = { Text("#") },
        modifier = Modifier.fillMaxWidth())
    if (listOf(dark, light).any { !it.matches(Regex("[0-9A-Fa-f]{6}")) })
        Text(stringResource(R.string.editor_studio_gradient_color), color = MaterialTheme.colorScheme.error)
    ToneSlider(R.string.editor_studio_mix, tone.mix, 0..100, "${tone.mix}%") { change(tone.copy(mix = it)) }
}
