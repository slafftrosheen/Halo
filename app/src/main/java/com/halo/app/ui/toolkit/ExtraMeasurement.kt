package com.halo.app.ui.toolkit

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.CanvasRoomPlan
import com.halo.app.data.notebook.CanvasRoomReceipt
import com.halo.app.data.toolkit.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.*
import com.halo.app.ui.screens.notebook.drawCanvasShape
import java.math.BigDecimal
import kotlin.math.*
import kotlinx.coroutines.*

internal enum class MeasureExtra(val label: Int) {
    BOARD(R.string.editor_measure_plan), ANGLE(R.string.editor_measure_angle), HEIGHT(R.string.editor_measure_height),
    MARKS(R.string.editor_measure_marks), SCREEN(R.string.editor_measure_screen)
}

@Composable
internal fun ExtraMeasurement(tool: MeasureExtra, walls: List<RoomWall>, photo: Bitmap?, pins: List<MeasurementPoint>,
                              close: () -> Unit, open: (String, String) -> Unit, review: (MeasureReview) -> Unit) {
    val context = LocalContext.current.applicationContext
    val owner = remember { runCatching { HaloRecordAuthority.current(Graph.haloPause) }.getOrNull() }
    fun verify() = requireNotNull(owner).verify(context, Graph.haloPause)
    val title = stringResource(tool.label)
    var denied by remember { mutableStateOf(false) }
    if (tool == MeasureExtra.BOARD) {
        RoomBoardReview(walls, close, open, ::verify)
        return
    }
    EditorReview(title, close) {
        val summary = when (tool) {
            MeasureExtra.HEIGHT -> HeightEstimate()
            MeasureExtra.MARKS -> EqualMarks()
            MeasureExtra.ANGLE -> if (photo != null && pins.size == 4) MarkedAngle(photo, pins) else null
            MeasureExtra.SCREEN -> CalibratedRuler()
            MeasureExtra.BOARD -> null
        }
        if (summary != null) {
            Button({
                try {
                    verify()
                    val image = photo.takeIf { tool == MeasureExtra.ANGLE }
                    review(MeasureReview(title, title, summary, image, if (image != null) pins else emptyList(),
                        emptyList(), ::verify))
                } catch (_: Exception) { denied = true }
            }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.measure_review_action)) }
        }
        if (denied) Text(stringResource(R.string.editor_measure_bad), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun RoomBoardReview(walls: List<RoomWall>, close: () -> Unit, open: (String, String) -> Unit, verify: () -> Unit) {
    val scope = rememberCoroutineScope()
    val suggested = stringResource(R.string.halo11_tool_room)
    var name by rememberSaveable { mutableStateOf(suggested) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CanvasRoomReceipt?>(null) }
    val snapshot = remember { walls.toList() }
    val plan = remember { runCatching { CanvasRoomPlan.from(snapshot) }.getOrNull() }
    val valid = name.trim().isNotEmpty() && name.length <= 80 && name.none(Char::isISOControl) && snapshot == walls
    EditorReview(stringResource(R.string.editor_measure_plan), close,
        confirm = stringResource(if (result != null) R.string.editor_measure_plan_open else R.string.editor_measure_plan_save),
        busy = busy, enabled = result != null || valid && plan != null && !failed, onApply = {
            val receipt = result
            if (receipt != null) {
                try { verify(); open(receipt.canvasId, receipt.shapeId); close() } catch (_: Exception) { failed = true }
            } else if (plan != null && valid && !busy) {
                busy = true
                scope.launch {
                    try {
                        result = Graph.notebookCanvasRepository.createRoomPlan(name, plan, verify)
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                    finally { busy = false }
                }
            }
        }) {
        if (failed) Text(stringResource(R.string.editor_measure_plan_error), color = MaterialTheme.colorScheme.error)
        if (walls != snapshot) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        if (plan == null) Text(stringResource(R.string.editor_measure_plan_small), color = MaterialTheme.colorScheme.error)
        else {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), enabled = !busy && result == null,
                singleLine = true, isError = !valid, label = { Text(stringResource(R.string.editor_measure_plan_name)) })
            Surface(shape = MaterialTheme.shapes.large, color = androidx.compose.ui.graphics.Color(0xfffaf9fc)) {
                Canvas(Modifier.fillMaxWidth().height(238.dp)) {
                    val side = minOf(size.width, size.height)
                    drawIntoCanvas {
                        val target = it.nativeCanvas
                        val save = target.save()
                        try {
                            target.translate((size.width - side) / 2, (size.height - side) / 2)
                            drawCanvasShape(target, plan.shape, side, side, side / 448f, android.graphics.Color.BLACK)
                        } finally { target.restoreToCount(save) }
                    }
                }
            }
            Text(roomSummary(HaloMeasurement.roomPoints(snapshot)), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.editor_measure_plan_detail))
            EditorResultPage(plan.schedule.flatMap { it.lines() }) { Text(it) }
        }
    }
}

private fun String.manualNumber() = trim().replace(',', '.').replace('−', '-')
    .takeIf { it.length <= 15 && it.matches(Regex("-?[0-9]+([.][0-9]+)?")) }?.toDoubleOrNull()

@Composable
private fun reading(value: Double) = String.format(LocalConfiguration.current.locales[0], "%.2f", value)

@Composable
private fun MarkedAngle(image: Bitmap, pins: List<MeasurementPoint>): String? {
    MarkMeasurementImage(image, pins, null, false) {}
    val angle = remember(image, pins) {
        val points = pins.map { MeasurementPoint(it.x * image.width, it.y * image.height) }
        runCatching { HaloMeasurement.angle(points[0], points[1], points[2], points[3]) }.getOrNull()
    }
    if (angle == null) {
        Text(stringResource(R.string.editor_measure_bad))
        return null
    }
    val note = stringResource(R.string.editor_measure_angle_note)
    val summary = reading(angle) + "°"
    RoomReadout(summary)
    Text(note)
    return "$summary\n$note"
}

@Composable
private fun HeightEstimate(): String? {
    var distance by rememberSaveable { mutableStateOf("") }
    var top by rememberSaveable { mutableStateOf("") }
    var bottom by rememberSaveable { mutableStateOf("0") }
    val distanceTitle = stringResource(R.string.editor_measure_horizontal)
    val topTitle = stringResource(R.string.editor_measure_top)
    val bottomTitle = stringResource(R.string.editor_measure_bottom)
    val note = stringResource(R.string.editor_measure_estimate_note)
    Text(note)
    OutlinedTextField(distance, { distance = it }, Modifier.fillMaxWidth(), label = { Text(distanceTitle) }, singleLine = true)
    OutlinedTextField(top, { top = it }, Modifier.fillMaxWidth(), label = { Text(topTitle) }, singleLine = true)
    OutlinedTextField(bottom, { bottom = it }, Modifier.fillMaxWidth(), label = { Text(bottomTitle) }, singleLine = true)
    if (distance.isBlank() || top.isBlank() || bottom.isBlank()) return null
    val estimate = remember(distance, top, bottom) { runCatching {
        HaloMeasurement.height(requireNotNull(distance.manualNumber()), requireNotNull(top.manualNumber()), requireNotNull(bottom.manualNumber()))
    }.getOrNull() }
    if (estimate == null) {
        Text(stringResource(R.string.editor_measure_height_bad), color = MaterialTheme.colorScheme.error)
        return null
    }
    val summary = "≈ " + reading(estimate) + " m"
    RoomReadout(summary)
    return "$summary\n$distanceTitle   $distance\n$topTitle   $top\n$bottomTitle   $bottom\n$note"
}

@Composable
private fun EqualMarks(): String? {
    var length by rememberSaveable { mutableStateOf("") }
    var edge by rememberSaveable { mutableStateOf("0") }
    var count by rememberSaveable { mutableStateOf("5") }
    val start = stringResource(R.string.editor_measure_length)
    val margin = stringResource(R.string.editor_measure_margin)
    val total = stringResource(R.string.editor_measure_count)
    val note = stringResource(R.string.editor_measure_marks_note)
    Text(note)
    OutlinedTextField(length, { length = it }, Modifier.fillMaxWidth(), label = { Text(start) }, singleLine = true)
    OutlinedTextField(edge, { edge = it }, Modifier.fillMaxWidth(), label = { Text(margin) }, singleLine = true)
    OutlinedTextField(count, { count = it }, Modifier.fillMaxWidth(), label = { Text(total) }, singleLine = true)
    if (length.isBlank()) return null
    val positions = remember(length, edge, count) {
        fun decimal(s: String): BigDecimal {
            require(s.manualNumber() != null)
            return s.trim().replace(',', '.').toBigDecimal()
        }
        runCatching { HaloMeasurement.marks(decimal(length), decimal(edge), count.toInt()) }.getOrNull()
    }
    if (positions == null) {
        Text(stringResource(R.string.editor_measure_marks_bad), color = MaterialTheme.colorScheme.error)
        return null
    }
    val ink = MaterialTheme.colorScheme.primary
    val baseline = MaterialTheme.colorScheme.outline
    Canvas(Modifier.fillMaxWidth().height(64.dp)) {
        drawLine(baseline, Offset(0f, center.y), Offset(size.width, center.y), 2.dp.toPx())
        val factor = (size.width - 4.dp.toPx()) / requireNotNull(length.manualNumber())
        positions.forEach { mark ->
            val x = (mark.toDouble() * factor).toFloat() + 2.dp.toPx()
            drawLine(ink, Offset(x, center.y - 16.dp.toPx()), Offset(x, center.y + 16.dp.toPx()), 2.dp.toPx())
        }
    }
    val lines = positions.mapIndexed { i, p -> "${i + 1}   ${p.stripTrailingZeros().toPlainString()} mm" }
    EditorResultPage(lines) { Text(it, style = MaterialTheme.typography.titleMedium) }
    return "$start   $length\n$margin   $edge\n$note\n" + lines.joinToString("\n")
}

@Composable
private fun CalibratedRuler(): String? {
    var pixels by remember { mutableIntStateOf(0) }
    var known by remember { mutableStateOf("") }
    var marker by remember(pixels) { mutableFloatStateOf(pixels * .6f) }
    var scale by remember(pixels) { mutableStateOf<Double?>(null) }
    val unit = scale
    val ink = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val description = stringResource(if (unit == null) R.string.editor_measure_screen_note else R.string.editor_measure_drag)
    Text(description)
    if (unit == null) OutlinedTextField(known, { known = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.editor_measure_known)) })
    val width = (pixels - 1).coerceAtLeast(1).toFloat()
    fun drag(x: Float) { marker = x.coerceIn(1f, width) }
    Canvas(Modifier.fillMaxWidth().height(136.dp).onSizeChanged { pixels = it.width }
        .pointerInput(pixels) { detectTapGestures { drag(it.x) } }
        .pointerInput(pixels) { detectHorizontalDragGestures { change, _ -> change.consume(); drag(change.position.x) } }
        .semantics { contentDescription = description }) {
        if (unit != null) {
            val end = (size.width * unit).toInt().coerceIn(0, 1000)
            for (mark in 1..end) {
                val x = (mark / unit).toFloat()
                val height = when { mark % 10 == 0 -> 34.dp; mark % 5 == 0 -> 24.dp; else -> 14.dp }
                drawLine(muted, Offset(x, 0f), Offset(x, height.toPx()), 1f)
            }
        }
        drawLine(muted, Offset(0f, center.y), Offset(marker, center.y), 2.dp.toPx())
        listOf(0f, marker).forEach { x ->
            drawLine(ink, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            drawCircle(ink, 7.dp.toPx(), Offset(x, center.y))
        }
    }
    Slider(marker.coerceIn(1f, width), { drag(it) }, valueRange = 1f..width.coerceAtLeast(2f),
        modifier = Modifier.semantics { contentDescription = description })
    val knownMm = known.manualNumber()
    EditorStrip {
        OutlinedButton({ drag(marker - 1) }, enabled = marker > 1f) { Text("−1 px") }
        Text("${marker.roundToInt()} px")
        OutlinedButton({ drag(marker + 1) }, enabled = marker < width) { Text("+1 px") }
        if (unit == null) FilledTonalButton({ scale = requireNotNull(knownMm) / marker.toDouble() },
            enabled = knownMm != null && knownMm in 1.0..500.0 && marker >= 8f && pixels > 8) {
            Text(stringResource(R.string.editor_measure_calibrate))
        } else TextButton({ scale = null }) { Text(uiText("Reset")) }
    }
    if (unit == null) return null
    val result = "≈ " + reading(marker * unit) + " mm"
    RoomReadout(result)
    return "$result\n" + stringResource(R.string.editor_measure_known) + "  $known"
}
