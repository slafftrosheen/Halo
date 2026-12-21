package com.halo.app.ui.workspace

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import com.halo.app.ui.icons.HaloIcon
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.ui.theme.rememberReducedMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun StudioCreateDialog(service: StudioService, initial: String,
    onCreate: (String, StudioPreset) -> Unit, onDismiss: () -> Unit, initialPreset: StudioPreset = StudioPreset.BLANK) {
    var title by rememberSaveable(initial) { mutableStateOf(initial) }
    var preset by rememberSaveable(initialPreset) { mutableStateOf(initialPreset) }
    val placeholder = stringResource(R.string.studio_project_name)
    var previewHeading by remember { mutableStateOf(title.ifBlank { placeholder }) }
    LaunchedEffect(title) {
        delay(220)
        previewHeading = title.ifBlank { placeholder }
    }
    val preview = remember(preset, previewHeading) { StudioTemplates.document(preset, previewHeading) }
    StudioAlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.studio_new_project)) }, text = {
        Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(title, { title = it.take(120) }, label = { Text(stringResource(R.string.studio_project_name)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Text(stringResource(R.string.mk13_studio_what), Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium)
            StudioTemplateChoices(service, previewHeading, preset) { preset = it }
            Text(stringResource(R.string.zone5_graphics_dimensions, preview.width, preview.height, preview.layers.size),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { Button(onClick = { onCreate(title, preset) }, enabled = title.isNotBlank()) { Text(stringResource(R.string.studio_new_project)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.studio_cancel)) } })
}

@Composable
internal fun StudioTemplateChoices(service: StudioService, heading: String, selection: StudioPreset?, enabled: Boolean = true,
    onSelect: (StudioPreset) -> Unit) {
    val reduced by rememberReducedMotion()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            LocalDensity.current.fontScale >= 1.65f || maxWidth < 256.dp -> 1
            maxWidth >= 550.dp -> 4
            else -> 2
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StudioPreset.entries.chunked(columns).forEach { choices ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    choices.forEach { preset ->
                        val document = remember(preset, heading) { StudioTemplates.document(preset, heading) }
                        StudioTemplateTile(preset, selection == preset, reduced, { onSelect(preset) },
                            Modifier.weight(1f).fillMaxHeight(), enabled) {
                            StudioTemplateImage(service, document)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StudioTemplateTile(preset: StudioPreset, chosen: Boolean, reduced: Boolean, onSelect: () -> Unit,
    modifier: Modifier = Modifier, enabled: Boolean = true, preview: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (chosen) colors.primaryContainer else colors.surfaceContainerLow,
        animationSpec = if (reduced) snap() else tween(160), label = "Template selection")
    val name = when (preset) {
        StudioPreset.CANVAS_POSTER -> R.string.canvas_poster
        StudioPreset.BLANK -> R.string.mk13_studio_blank
        StudioPreset.SQUARE -> R.string.mk13_studio_square
        StudioPreset.POSTCARD -> R.string.mk13_studio_postcard
        StudioPreset.PORTRAIT -> R.string.mk13_studio_tall
    }
    Surface(onClick = onSelect, enabled = enabled, modifier = modifier.semantics { selected = chosen }, shape = MaterialTheme.shapes.medium,
        color = fill, contentColor = if (chosen) colors.onPrimaryContainer else colors.onSurface,
        border = if (chosen) BorderStroke(2.dp, colors.primary) else BorderStroke(1.dp, colors.outlineVariant)) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.fillMaxWidth().height(84.dp), contentAlignment = Alignment.Center) {
                preview()
                if (chosen) CompositionLocalProvider(LocalContentColor provides colors.onPrimary) {
                    HaloIcon(R.drawable.ic_halo_action_check, null,
                        modifier = Modifier.align(Alignment.TopEnd).size(24.dp).background(colors.primary, CircleShape).padding(4.dp))
                }
            }
            Text(stringResource(name), Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelLarge,
                textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun StudioTemplateImage(service: StudioService, document: StudioDocument) {
    if (document.layers.isEmpty()) {
        val tile = MaterialTheme.colorScheme.outlineVariant
        Box(Modifier.size(84.dp).background(MaterialTheme.colorScheme.surface).drawBehind {
            val side = size.width / 12
            repeat(12) { row ->
                for (column in row % 2 until 12 step 2) {
                    drawRect(tile, Offset(column * side, row * side), Size(side, side))
                }
            }
        })
        return
    }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember(document) { mutableStateOf(false) }
    LaunchedEffect(document) {
        try {
            bitmap = service.previewDocument(document)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            bitmap = null
            failed = true
        }
    }
    bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
        ?: if (failed) Text(stringResource(R.string.studio_preview_error), style = MaterialTheme.typography.bodySmall)
        else CircularProgressIndicator(Modifier.size(24.dp))
}

@Composable
internal fun StudioBackgroundDialog(initial: Int, onApply: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember(initial) { mutableStateOf("#" + initial.toUInt().toString(16).padStart(8, '0')) }
    val color = parseStudioColor(value)
    StudioAlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.studio_background)) }, text = {
        Column {
            StudioColorField(value, { value = it })
            StudioColorChoices(value, { value = it })
        }
    }, confirmButton = { TextButton(enabled = color != null, onClick = {
        onApply(requireNotNull(color))
        onDismiss()
    }) { Text(stringResource(R.string.studio_apply)) } }, dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.studio_cancel)) } })
}

internal fun parseStudioColor(input: String): Int? {
    val hex = input.trim().removePrefix("#")
    if ((hex.length != 6 && hex.length != 8) || hex.any { it !in "0123456789abcdefABCDEF" }) return null
    val bits = hex.toLong(16).toInt()
    return if (hex.length == 6) bits or 0xff000000.toInt() else bits
}

@Composable
internal fun StudioColorField(value: String, onChange: (String) -> Unit, enabled: Boolean = true) {
    OutlinedTextField(value, { onChange(it.take(32)) }, label = { Text(stringResource(R.string.studio_color)) },
        supportingText = { Text(stringResource(R.string.studio_color_format)) }, isError = parseStudioColor(value) == null,
        singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioColorChoices(value: String, onChange: (String) -> Unit, enabled: Boolean = true) {
    val choices = listOf(0xff000000.toInt() to R.string.studio_black, 0xffffffff.toInt() to R.string.studio_white,
        MaterialTheme.colorScheme.primary.toArgb() to R.string.studio_accent, 0 to R.string.studio_transparent)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { (color, label) ->
            val encoded = "#" + color.toUInt().toString(16).padStart(8, '0')
            FilterChip(parseStudioColor(value) == color, { onChange(encoded) }, enabled = enabled,
                label = { Text(stringResource(label)) }, modifier = Modifier.heightIn(min = 48.dp),
                leadingIcon = { Box(Modifier.size(16.dp).background(Color(color), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)) })
        }
    }
}
