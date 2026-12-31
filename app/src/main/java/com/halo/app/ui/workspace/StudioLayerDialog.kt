package com.halo.app.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.studio.*
import kotlin.math.roundToInt

private enum class StudioLayerSection(val label: Int) {
    CONTENT(R.string.studio_layer_content), LAYOUT(R.string.studio_position), STYLE(R.string.studio_layer_style),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioLayerDialog(layer: StudioLayer, onApply: (StudioLayer) -> Unit, onDismiss: () -> Unit,
    geometryFirst: Boolean = false, fixedPoster: Boolean = false, current: Boolean = true) {
    var name by remember(layer) { mutableStateOf(layer.name) }
    var text by remember(layer) { mutableStateOf(layer.text) }
    var color by remember(layer) { mutableStateOf("#" + layer.color.toUInt().toString(16).padStart(8, '0')) }
    val exposed = layer.group?.cel == layer.id
    var visible by remember(layer) { mutableStateOf(layer.visible) }
    var locked by remember(layer) { mutableStateOf(layer.locked) }
    var opacity by remember(layer) { mutableFloatStateOf(layer.opacity.toFloat()) }
    var brightness by remember(layer) { mutableFloatStateOf(layer.brightness.toFloat()) }
    var contrast by remember(layer) { mutableFloatStateOf(layer.contrast.toFloat()) }
    var saturation by remember(layer) { mutableFloatStateOf(layer.saturation.toFloat()) }
    var rotation by remember(layer) { mutableStateOf(layer.rotation.toString()) }
    var fontSize by remember(layer) { mutableStateOf((layer.fontSize / 10f).toString()) }
    var strokeWidth by remember(layer) { mutableStateOf((layer.strokeWidth / 10f).toString()) }
    var section by remember(layer, geometryFirst) {
        mutableStateOf(if (geometryFirst) StudioLayerSection.LAYOUT else StudioLayerSection.CONTENT)
    }
    var masked by remember(layer) { mutableStateOf(layer.mask != null) }
    val geometry = remember(layer) { listOf(layer.bounds.x, layer.bounds.y, layer.bounds.width, layer.bounds.height)
        .map { mutableStateOf((it / 10f).toString()) } }
    val mask = remember(layer) { (layer.mask ?: StudioRect(100, 100, 800, 800)).let {
        listOf(it.x, it.y, it.width, it.height).map { value -> mutableStateOf((value / 10f).toString()) }
    } }
    val argb = parseStudioColor(color)
    val size = fontSize.toTenths(1..1000)
    val stroke = strokeWidth.toTenths(1..100)
    val angle = rotation.toIntOrNull()?.takeIf { it in -360..360 }
    val bounds = layerBounds(geometry)
    val crop = if (masked) layerBounds(mask) else null
    val invalid = when {
        name.isBlank() || size == null || stroke == null -> StudioLayerSection.CONTENT
        bounds == null || angle == null || (fixedPoster && !bounds.insidePoster()) -> StudioLayerSection.LAYOUT
        argb == null || (masked && crop == null) -> StudioLayerSection.STYLE
        else -> null
    }
    StudioAlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.studio_edit_layer)) },
        text = {
            key(section) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StudioLayerSection.entries.forEach { choice ->
                            FilterChip(section == choice, { section = choice }, label = { Text(stringResource(choice.label)) })
                        }
                    }
                    if (section == StudioLayerSection.CONTENT) {
                        OutlinedTextField(name, { name = it.take(120) }, label = { Text(stringResource(R.string.studio_layer_name)) },
                            singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !locked, isError = name.isBlank())
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(visible, { visible = !visible }, label = { Text(stringResource(R.string.studio_visible)) }, enabled = !locked && !exposed)
                            FilterChip(locked, { locked = !locked }, label = { Text(stringResource(R.string.studio_locked)) })
                        }
                        if (layer.kind == StudioLayerKind.TEXT) {
                            OutlinedTextField(text, { text = it.take(2000) }, label = { Text(stringResource(R.string.studio_text)) },
                                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4, enabled = !locked)
                            StudioNumberField(stringResource(R.string.studio_font_size), fontSize, { fontSize = it }, "%", enabled = !locked, error = size == null)
                        }
                        if (layer.kind == StudioLayerKind.INK) StudioNumberField(stringResource(R.string.studio_stroke_width),
                            strokeWidth, { strokeWidth = it }, "%", enabled = !locked, error = stroke == null)
                    }
                    if (section == StudioLayerSection.LAYOUT) {
                        StudioRectFields(geometry, !locked, validate = true)
                        StudioNumberField(stringResource(R.string.studio_rotation), rotation, { rotation = it }, "°", enabled = !locked, error = angle == null)
                    }
                    if (section == StudioLayerSection.STYLE) {
                        if (layer.kind != StudioLayerKind.IMAGE) {
                            StudioColorChoices(color, { color = it }, enabled = !locked)
                            StudioColorField(color, { color = it }, enabled = !locked)
                        }
                        StudioSlider(stringResource(R.string.studio_opacity), opacity, if (exposed) 1f..1000f else 0f..1000f, !locked) { opacity = it }
                        StudioSlider(stringResource(R.string.studio_brightness), brightness, -1000f..1000f, !locked) { brightness = it }
                        StudioSlider(stringResource(R.string.studio_contrast), contrast, 0f..3000f, !locked) { contrast = it }
                        StudioSlider(stringResource(R.string.studio_saturation), saturation, 0f..3000f, !locked) { saturation = it }
                        FilterChip(masked, { masked = !masked }, label = { Text(stringResource(R.string.studio_mask)) }, enabled = !locked)
                        if (masked) {
                            Text(stringResource(R.string.studio_mask_help), style = MaterialTheme.typography.bodySmall)
                            StudioRectFields(mask, !locked, validate = true)
                        }
                    }
                    if (!current) Text(stringResource(R.string.zone5_document_changed))
                    if (invalid != null) TextButton(onClick = { section = invalid }) {
                        Text(stringResource(R.string.studio_review_section, stringResource(invalid.label)), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = current && invalid == null, onClick = {
            val updated = layer.copy(name = name, text = text, color = requireNotNull(argb), visible = visible, locked = locked,
                opacity = opacity.roundToInt(), brightness = brightness.roundToInt(), contrast = contrast.roundToInt(),
                saturation = saturation.roundToInt(), rotation = requireNotNull(angle), fontSize = requireNotNull(size),
                strokeWidth = requireNotNull(stroke), bounds = requireNotNull(bounds), mask = crop)
            onApply(updated)
            onDismiss()
        }) { Text(stringResource(R.string.studio_apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.studio_cancel)) } })
}

@Composable
internal fun StudioNumberField(label: String, value: String, onChange: (String) -> Unit, suffix: String = "", enabled: Boolean = true, error: Boolean = false) {
    OutlinedTextField(value, { onChange(it.take(12)) }, label = { Text(label) }, singleLine = true,
        suffix = { if (suffix.isNotEmpty()) Text(suffix) }, enabled = enabled, isError = error, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
}
@Composable
private fun StudioSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, onChange: (Float) -> Unit) {
    Text("$label ${(value / 10).roundToInt()}%", style = MaterialTheme.typography.labelLarge)
    Slider(value, onChange, valueRange = range, enabled = enabled, modifier = Modifier.semantics { contentDescription = label })
}
@Composable
internal fun StudioRectFields(values: List<MutableState<String>>, enabled: Boolean = true, validate: Boolean = false) {
    val labels = listOf(R.string.studio_x, R.string.studio_y, R.string.studio_width, R.string.studio_height)
    labels.forEachIndexed { index, label -> StudioNumberField(stringResource(label), values[index].value,
        { values[index].value = it }, "%", enabled, error = validate && values[index].value.toTenths(layerAxisRange(index)) == null) }
}
private fun layerAxisRange(index: Int) = if (index < 2) -1000..2000 else 1..3000
private fun String.toTenths(range: IntRange): Int? =
    replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() && it >= range.first / 10f && it <= range.last / 10f }
        ?.let { (it * 10).roundToInt() }

private fun layerBounds(values: List<MutableState<String>>): StudioRect? {
    val parsed = values.mapIndexed { index, value -> value.value.toTenths(layerAxisRange(index)) ?: return null }
    return StudioRect(parsed[0], parsed[1], parsed[2], parsed[3])
}
internal fun studioRect(values: List<MutableState<String>>): StudioRect {
    val numbers = values.map { it.value.replace(',', '.').toFloat().also { number -> require(number.isFinite() && number in -1000f..1000f) } }
    return StudioRect((numbers[0] * 10).roundToInt(), (numbers[1] * 10).roundToInt(),
        (numbers[2] * 10).roundToInt(), (numbers[3] * 10).roundToInt())
}
