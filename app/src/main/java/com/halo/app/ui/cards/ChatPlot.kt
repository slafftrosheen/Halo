package com.halo.app.ui.cards

import android.content.ClipData
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.halo.app.R
import com.halo.app.language.uiText
import kotlinx.coroutines.launch
import kotlin.math.*

@Composable
internal fun PlotDialog(onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            var calculator by rememberSaveable { mutableStateOf(false) }
            val example = stringResource(R.string.plot_example)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!calculator, { calculator = false }, { Text("sin(x)") })
                FilterChip(calculator, { calculator = true }, { Text(stringResource(R.string.plot_scenario)) })
            }
            if (calculator) ChatPlot(example) else ChatPlot(SAMPLE_PLOT)
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text(uiText("Close")) } })
}

@Composable
internal fun ChatPlot(source: String) = key(LocalChatTableOwner.current, source) {
    var draft by remember { mutableStateOf(source) }
    var built by remember { mutableStateOf(source) }
    val result = remember(built) {
        try { PlotProgram.compile(built) to null } catch (e: PlotError) { null to e.offset }
    }
    val program = result.first
    var error by remember(built) { mutableStateOf(result.second) }
    var editing by remember { mutableStateOf(program == null) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer, shape = MaterialTheme.shapes.medium) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.halo_chat_plot), null, tint = colors.primary)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.plot_title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton(onClick = { editing = !editing }, enabled = program != null) {
                    Icon(painterResource(R.drawable.halo_chat_source), stringResource(R.string.plot_edit))
                }
            }
            if (editing) {
                Text(stringResource(R.string.plot_hint), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.plot_ranges), style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(draft, {
                    if (it.length <= MAX_PLOT_SOURCE) { draft = it; error = null }
                }, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 8,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    label = { Text(stringResource(R.string.plot_code)) }, isError = error != null)
                error?.let { Text(stringResource(R.string.plot_error, it + 1), color = colors.error) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { draft = source; built = source; error = result.second }) {
                        Text(stringResource(R.string.plot_reset))
                    }
                    Button(onClick = {
                        try {
                            PlotProgram.compile(draft)
                            built = draft
                            error = null
                            editing = false
                        } catch (e: PlotError) { error = e.offset }
                    }) { Text(stringResource(R.string.plot_compile)) }
                }
            } else if (program != null) {
                key(built) { FunctionView(program) }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(if (draft == source && built == source) R.string.plot_local else R.string.plot_volatile),
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                val copy = if (editing) draft else built
                TextButton(onClick = {
                    scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("plot.js", copy))) }
                }) { Text(uiText("Copy")) }
            }
        }
    }
}

@Composable
private fun FunctionView(program: PlotProgram) {
    val spec = program.spec
    var a by rememberSaveable { mutableDoubleStateOf(spec.a.initial) }
    var b by rememberSaveable { mutableDoubleStateOf(spec.b.initial) }
    var zoom by rememberSaveable { mutableDoubleStateOf(1.0) }
    val domain = remember(spec.x, zoom) {
        List(161) { i -> spec.x.initial + (spec.x.at(i / 160.0) - spec.x.initial) * zoom }
    }
    val labels = remember(domain) { domain.map(::plotNumber) }
    val data = remember(program, a, b, domain) {
        domain.mapIndexed { i, x -> labels[i] to program.sample(x, a, b) }
    }
    if (data.any { it.second != null }) PlotCanvas(data, bars = false, function = spec)
    else Text(stringResource(R.string.plot_undefined))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(spec.x.label + "   " + labels.first() + " … " + labels.last(), Modifier.weight(1f),
            style = MaterialTheme.typography.labelLarge)
        IconButton(onClick = { zoom *= 2 }, enabled = zoom < 8) { Text("−", Modifier.semantics {
            contentDescription = "×" + plotNumber(0.5 / zoom)
        }, style = MaterialTheme.typography.titleLarge) }
        IconButton(onClick = { zoom /= 2 }, enabled = zoom > 0.125) { Text("+", Modifier.semantics {
            contentDescription = "×" + plotNumber(2 / zoom)
        }, style = MaterialTheme.typography.titleLarge) }
    }
    if (program.parameters > 0) Parameter(spec.a, a) { a = it }
    if (program.parameters > 1) Parameter(spec.b, b) { b = it }
}

@Composable
private fun Parameter(range: PlotRange, value: Double, onChange: (Double) -> Unit) {
    val current = plotNumber(value)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(range.label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        Text(current, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
    }
    Slider(range.fraction(value), { onChange(range.fromSlider(it)) },
        Modifier.fillMaxWidth().semantics { contentDescription = range.label; stateDescription = current })
}

@Composable
internal fun TablePlot(points: List<Pair<String, Double>>) {
    if (points.size < 2) return
    val owner = LocalChatTableOwner.current
    var bars by rememberSaveable(owner, points) { mutableStateOf(true) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(bars, { bars = true }, { Text(stringResource(R.string.plot_bars)) })
        FilterChip(!bars, { bars = false }, { Text(stringResource(R.string.plot_line)) })
    }
    key(owner, points) { PlotCanvas(points, bars) }
}

@Composable
private fun PlotCanvas(data: List<Pair<String, Double?>>, bars: Boolean, function: PlotSpec? = null) {
    val ink = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    var selected by rememberSaveable(data.size) { mutableIntStateOf(data.lastIndex / 2) }
    val values = data.mapNotNull { it.second }
    val scale = values.maxOf { abs(it) }.takeIf { it > 0 } ?: 1.0
    val low = min(0.0, values.min() / scale)
    val high = max(0.0, values.max() / scale)
    val range = (high - low).takeIf { it > 0 } ?: 1.0
    val (label, value) = data[selected.coerceIn(data.indices)]
    val readout = (if (function != null) function.x.label + " = " + label + "    " + function.output + " = "
        else label + "   →   ") + (value?.let(::plotNumber) ?: "—")
    Text(readout, style = MaterialTheme.typography.titleMedium, color = ink)
    fun select(x: Float, width: Int) {
        if (width <= 0) return
        val t = (x / width).coerceIn(0f, 1f)
        selected = if (bars) (t * data.size).toInt().coerceAtMost(data.lastIndex)
            else (t * data.lastIndex).roundToInt()
    }
    Canvas(Modifier.fillMaxWidth().height(144.dp).padding(horizontal = 6.dp, vertical = 8.dp)
        .pointerInput(data.size, bars) {
            detectTapGestures { select(it.x, size.width) }
        }
        .pointerInput(data.size, bars) {
            detectHorizontalDragGestures { change, _ -> select(change.position.x, size.width) }
        }) {
        fun x(i: Int) = if (bars) (i + .5f) * size.width / data.size else i * size.width / data.lastIndex
        fun y(v: Double) = ((high - v / scale) / range).toFloat() * size.height
        for (i in 0..4) {
            val py = size.height * i / 4
            drawLine(grid.copy(alpha = .55f), Offset(0f, py), Offset(size.width, py), 1.dp.toPx())
        }
        drawLine(grid, Offset(0f, y(0.0)), Offset(size.width, y(0.0)), 1.5.dp.toPx())
        val focus = x(selected)
        drawLine(ink.copy(alpha = .4f), Offset(focus, 0f), Offset(focus, size.height), 1.dp.toPx())
        var previous: Offset? = null
        data.forEachIndexed { index, (_, v) ->
            val point = v?.let { Offset(x(index), y(it)) }
            if (point != null) {
                if (bars) drawLine(if (index == selected) ink else ink.copy(alpha = .55f),
                    Offset(point.x, y(0.0)), point, size.width * .6f / data.size)
                else previous?.let { drawLine(ink, it, point, 2.dp.toPx()) }
            }
            previous = point
        }
        value?.let { drawCircle(ink, 5.dp.toPx(), Offset(focus, y(it))) }
    }
    if (function == null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(data.first().first, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(data.last().first, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Slider(selected.toFloat(), { selected = it.roundToInt() },
        Modifier.fillMaxWidth().semantics { contentDescription = readout },
        valueRange = 0f..data.lastIndex.toFloat(), steps = if (data.size > 24) 0 else data.size - 2)
}
