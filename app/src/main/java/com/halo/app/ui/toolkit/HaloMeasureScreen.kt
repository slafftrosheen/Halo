package com.halo.app.ui.toolkit

import com.halo.app.ui.workspace.ToolNoteOrigin
import com.halo.app.ui.workspace.WorkspaceAskHaloButton

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.data.toolkit.HaloMeasurement
import com.halo.app.data.toolkit.MeasurementPoint
import com.halo.app.data.toolkit.RoomWall
import com.halo.app.data.workspace.RoomWorkspaceFileRepository
import com.halo.app.data.workspace.WorkspaceDestination
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.HaloInstrumentBar
import java.io.ByteArrayOutputStream
import java.text.DecimalFormatSymbols
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

private enum class MeasurePane(@StringRes val label: Int) {
    RULER(R.string.halo11_tool_ruler),
    LEVEL(R.string.halo11_tool_level),
    ROOM(R.string.halo11_tool_room),
}

private data class PhoneTilt(val side: Double, val forward: Double)
private data class ImageFit(val left: Float, val top: Float, val width: Float, val height: Float)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaloMeasureScreen(onBack: () -> Unit, onCanvas: (String, String) -> Unit = { _, _ -> }) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val family = Graph.kidsPreferences
    val loaded by family.loadedState.collectAsStateWithLifecycle()
    val kids by family.enabled.collectAsStateWithLifecycle()
    val adult = loaded && !kids
    val locale = LocalConfiguration.current.locales[0]
    var mode by rememberSaveable { mutableStateOf(MeasurePane.RULER) }
    var permission by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var camera by remember { mutableStateOf(false) }
    var streaming by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<PreviewView?>(null) }
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var ruler by remember { mutableStateOf(RulerHistory()) }
    val points = ruler.points
    var reference by remember { mutableStateOf("") }
    val paneViews = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    var extra by remember { mutableStateOf<MeasureExtra?>(null) }
    var room by rememberSaveable(stateSaver = roomHistorySaver) { mutableStateOf(RoomHistory()) }
    val walls = room.current
    var tilt by remember { mutableStateOf<PhoneTilt?>(null) }
    var holdLevel by remember(mode) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var review by remember { mutableStateOf<MeasureReview?>(null) }
    var receipt by remember { mutableStateOf<WorkspaceFile?>(null) }
    val image = photo
    val length = rulerCentimetres(reference)
    val estimate = remember(image, points, length) {
        if (image == null || length == null || points.size != 4) null
        else runCatching { HaloMeasurement.imageEstimate(image.width, image.height, points, length) }.getOrNull()
    }
    val outline = remember(walls) { HaloMeasurement.roomPoints(walls) }
    val estimateLabel = if (estimate == null) null else stringResource(R.string.halo11_tool_measure_estimate,
        if (estimate < .01) "< " + measurementNumber(.01, locale) else measurementNumber(estimate, locale))
    val tiltReading = tilt
    val tiltLabel = tiltReading?.let { stringResource(R.string.halo11_tool_measure_level_axes,
        measurementNumber(it.side, locale), measurementNumber(it.forward, locale)) }
    val roomLabel = if (walls.isEmpty()) null else roomSummary(outline)
    val summary = when (mode) { MeasurePane.RULER -> estimateLabel; MeasurePane.ROOM -> roomLabel; MeasurePane.LEVEL -> tiltLabel }
    val title = stringResource(R.string.halo11_tool_measure_title)
    val detailLabel = stringResource(mode.label)
    val pause = Graph.haloPause
    val paused by pause.state.collectAsStateWithLifecycle()
    val keepLabel = R.string.measure_review_action
    val editingPoint = mode == MeasurePane.RULER && ruler.moving != null
    val ready = adult && !busy && !camera && !paused.paused && summary != null && !editingPoint && review == null
    val wallLabel = if (mode == MeasurePane.ROOM && walls.isNotEmpty()) {
        val template = stringResource(R.string.measure_wall_row)
        val left = stringResource(R.string.room_turn_left)
        val right = stringResource(R.string.room_turn_right)
        remember(walls, locale, template, left, right) {
            val decimal = DecimalFormatSymbols.getInstance(locale).decimalSeparator
            walls.mapIndexed { index, wall ->
                String.format(locale, template, index + 1, wallInputText(wall.metres, decimal),
                    if (wall.left) left else right)
            }.joinToString("\n")
        }
    } else null

    LaunchedEffect(loaded, adult, paused.paused) {
        if (!adult || paused.paused) {
            extra = null
            review = null
            receipt = null
            error = 0
        }
        if (paused.paused) {
            camera = false
            holdLevel = false
            tilt = null
        }
        if (loaded && !adult) {
            paneViews.removeState("room")
            camera = false
            photo = null
            reference = ""
            ruler = RulerHistory()
            room = RoomHistory()
            tilt = null
        }
    }

    fun newPhoto(bitmap: Bitmap) {
        photo = bitmap
        ruler = RulerHistory()
        reference = ""
        camera = false
        error = 0
    }

    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permission = allowed
        camera = allowed && adult && !pause.isPaused()
        if (!allowed) error = R.string.halo11_tool_measure_camera_error
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && adult && !busy && !pause.isPaused()) {
            busy = true
            scope.launch {
                try {
                    val approved = family.adultActionRevision()
                    val privacyRevision = Graph.privacyModes.revision
                    val pauseVersion = pause.state.value.version
                    val imported = withContext(Dispatchers.IO) { requireNotNull(loadAlbumBitmap(context, uri, 2000)) }
                    family.requireAdultAction(approved)
                    check(privacyRevision == Graph.privacyModes.revision && pauseVersion == pause.state.value.version && !pause.isPaused())
                    newPhoto(imported)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { error = R.string.halo11_tool_measure_photo_error }
                finally { busy = false }
            }
        }
    }

    fun change(next: MeasurePane) {
        camera = false
        mode = next
        error = 0
        if (next != MeasurePane.LEVEL) tilt = null
    }

    fun reviewMeasurement() {
        val text = summary ?: return
        if (!ready || pause.isPaused() || review != null) return
        val measuredImage = image.takeIf { mode == MeasurePane.RULER }
        val result = measurementAskText(text, wallLabel)
        val approval = runCatching { family.adultActionRevision() }.getOrNull() ?: return
        val modeVersion = Graph.privacyModes.revision
        val pauseVersion = pause.state.value.version
        receipt = null
        error = 0
        if (mode == MeasurePane.LEVEL) holdLevel = true
        review = MeasureReview("$title · $detailLabel", detailLabel, result, measuredImage,
            points.takeIf { measuredImage != null }.orEmpty(), outline.takeIf { mode == MeasurePane.ROOM }.orEmpty()) {
            family.requireAdultAction(approval)
            check(modeVersion == Graph.privacyModes.revision && !pause.isPaused() && pauseVersion == pause.state.value.version)
        }
    }

    fun saveMeasurement(expected: MeasureReview, filename: String, previewImage: Bitmap) {
        if (busy || review !== expected || receipt != null || !adult || pause.isPaused()) return
        busy = true
        error = 0
        scope.launch {
            try {
                val file = keepMeasurement(Graph.workspaceFileRepository, filename, previewImage, expected)
                if (review === expected) receipt = file
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (review === expected) error = R.string.halo11_tool_measure_keep_failed }
            finally { busy = false }
        }
    }

    fun closeReview() {
        review = null
        receipt = null
        error = 0
    }

    fun openMeasurement(expected: MeasureReview, file: WorkspaceFile) {
        if (busy || review !== expected || receipt !== file || !adult || pause.isPaused()) return
        busy = true
        error = 0
        scope.launch {
            try {
                requireAdultToolkit(context)
                expected.authorize()
                Graph.workspaceContinuity.requestOpen(file.objectId.value, requireNotNull(file.version), WorkspaceDestination.STUDIO)
                if (review === expected) closeReview()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (review === expected) error = R.string.measure_polish_open_failed }
            finally { busy = false }
        }
    }

    if (adult && !paused.paused && review == null) extra?.let { tool ->
        ExtraMeasurement(tool, walls, photo, points, { extra = null }, onCanvas) {
            extra = null
            receipt = null
            error = 0
            review = it
        }
    }
    if (adult && !paused.paused) review?.let { expected ->
        MeasureReviewSheet(expected, saving = busy, failed = error != 0, receipt = receipt,
            cancel = { if (!busy) closeReview() }, open = { openMeasurement(expected, it) },
            save = { filename, bitmap -> saveMeasurement(expected, filename, bitmap) })
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Halo11ToolHeader(R.string.halo11_tool_measure_title, onBack)
        val scroll = MeasurePane.entries.map { key(it) { rememberScrollState() } }[mode.ordinal]
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (adult) when (mode) {
                MeasurePane.RULER -> {
                    Text(stringResource(R.string.halo11_tool_measure_instructions))
                    if (!camera) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({
                            error = 0
                            permission = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                            if (permission) camera = true else cameraPermission.launch(Manifest.permission.CAMERA)
                        }, enabled = !busy && !paused.paused) { Text(stringResource(R.string.halo11_tool_measure_camera)) }
                        TextButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            enabled = !busy && !paused.paused) { Text(stringResource(R.string.halo11_tool_measure_photo)) }
                    }
                    if (camera && permission && !paused.paused) {
                        HaloScanCamera(1f, false, onView = { preview = it }, onAvailable = { streaming = it },
                            onFailure = { camera = false; error = R.string.halo11_tool_measure_camera_error },
                            modifier = Modifier.fillMaxWidth().height(252.dp))
                        Button({
                            val frame = preview?.scanBitmap()
                            if (frame != null) newPhoto(frame) else error = R.string.halo11_tool_measure_camera_error
                        }, enabled = streaming && !busy) { Text(stringResource(R.string.halo11_tool_measure_snap)) }
                        TextButton(onClick = { camera = false; error = 0 }) { Text(stringResource(android.R.string.cancel)) }
                    } else if (image != null) {
                        val editable = !busy && !paused.paused
                        fun update(next: RulerHistory) {
                            ruler = next
                            error = 0
                        }
                        if (ruler.moving == null) RulerProgress(points.size)
                        MarkMeasurementImage(image, points, ruler.moving,
                            editable && (points.size < 4 || ruler.moving != null)) { tap -> update(ruler.tap(tap)) }
                        RulerEndpointChooser(ruler, editable, ::update)
                        RulerAdjustments(points, editable,
                            undo = if (ruler.past.isEmpty()) null else ({ update(ruler.undo()) }),
                            redo = if (ruler.future.isEmpty()) null else ({ update(ruler.redo()) })) {
                            update(ruler.commit(it))
                        }
                        RulerReferenceInput(reference, editable, points.size == 4) { reference = it; error = 0 }
                        val issue = rulerIssue(image.width, image.height, points, reference)
                        if (issue != null && (reference.isBlank() || length != null)) {
                            Text(stringResource(when (issue) {
                                R.string.ruler_reference_short -> R.string.measure_polish_ref_short
                                R.string.ruler_object_short -> R.string.measure_polish_object_short
                                else -> issue
                            }), color = MaterialTheme.colorScheme.error)
                        }
                        estimateLabel?.let { RoomReadout(it) }
                        if (points.size == 4) TextButton({ extra = MeasureExtra.ANGLE }, enabled = editable && ruler.moving == null) {
                            Text(stringResource(R.string.editor_measure_angle))
                        }
                    } else {
                        Text(stringResource(R.string.halo11_tool_measure_none))
                        OutlinedButton({ change(MeasurePane.ROOM) }, enabled = !busy && !paused.paused,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.measure_room_open))
                        }
                    }
                }
                MeasurePane.LEVEL -> if (!paused.paused) {
                    if (adult) {
                        FieldSensors()
                        if (!busy) com.halo.app.cross.ScreenCheckButton()
                    }
                    MeasureLevel(tilt, tiltLabel, onReading = { reading ->
                        if (reading == null) holdLevel = false
                        if (!holdLevel) tilt = reading
                    })
                    if (tilt != null) FilterChip(selected = holdLevel, onClick = { holdLevel = !holdLevel },
                        enabled = !busy, modifier = Modifier.heightIn(min = 48.dp),
                        label = { Text(stringResource(if (holdLevel) R.string.ask_more_level_resume else R.string.ask_more_level_hold)) })
                }
                MeasurePane.ROOM -> paneViews.SaveableStateProvider("room") {
                    fun updateRoom(next: RoomHistory) {
                        room = next
                        error = 0
                    }
                    MeasureRoom(walls, outline, roomLabel, enabled = !busy && !paused.paused,
                        undo = if (room.past.isEmpty()) null else ({ updateRoom(room.undo()) }),
                        redo = if (room.future.isEmpty()) null else ({ updateRoom(room.redo()) }),
                        onWalls = { updateRoom(room.commit(it)) })
                    if (walls.isNotEmpty()) FilledTonalButton({ extra = MeasureExtra.BOARD }, enabled = !busy && !paused.paused,
                        modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.editor_measure_plan)) }
                }
            } else Text(stringResource(R.string.halo11_tool_measure_unavailable))
            if (adult && summary != null && !camera && !paused.paused) {
                Button(onClick = ::reviewMeasurement, enabled = ready, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(keepLabel))
                }
                if (mode != MeasurePane.LEVEL || holdLevel) {
                    val question = when (mode) {
                        MeasurePane.ROOM -> R.string.ask_more_room
                        MeasurePane.RULER -> R.string.ask_more_ruler
                        MeasurePane.LEVEL -> R.string.ask_more_level
                    }
                    WorkspaceAskHaloButton("$title · $detailLabel", measurementAskText(summary, wallLabel),
                        stringResource(question), enabled = ready, origin = ToolNoteOrigin.MEASURE,
                        notice = stringResource(R.string.ask_more_measure_scope))
                }
            }
            if (busy && review == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != 0 && review == null) Text(stringResource(error), color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        if (adult) {
            fun paneAction(pane: MeasurePane) = HaloInstrumentAction({ change(pane) }, !busy, mode == pane, paneLabel = pane.label)
            fun feature(kind: MeasureExtra, ok: Boolean = true, reason: Int? = null) =
                HaloInstrumentAction({ extra = kind }, ok && !busy && review == null && !camera && !paused.paused,
                    selected = kind == extra, unavailableReason = if (!ok) reason else R.string.action_wait)
            HaloInstrumentBar("measure", mapOf(
                "measure.ruler" to paneAction(MeasurePane.RULER),
                "measure.level" to paneAction(MeasurePane.LEVEL),
                "measure.room" to paneAction(MeasurePane.ROOM),
                "measure.keep" to HaloInstrumentAction(::reviewMeasurement, ready, paneLabel = keepLabel,
                    unavailableReason = R.string.editor_measure_review_need),
                "measure.room_to_plan" to feature(MeasureExtra.BOARD, walls.isNotEmpty(), R.string.editor_measure_plan_need),
                "measure.angle" to feature(MeasureExtra.ANGLE, image != null && points.size == 4 && ruler.moving == null,
                    R.string.editor_measure_angle_need),
                "measure.height" to feature(MeasureExtra.HEIGHT),
                "measure.screen_ruler" to feature(MeasureExtra.SCREEN),
                "measure.check_marks" to feature(MeasureExtra.MARKS),
            ), primary = "measure.ruler")
        }
    }
}

internal fun appendRulerPoint(points: List<MeasurementPoint>, tap: MeasurementPoint): List<MeasurementPoint> =
    if (points.size < 4) points + tap else points

@StringRes
internal fun rulerIssue(width: Int, height: Int, points: List<MeasurementPoint>, reference: String): Int? {
    val length = rulerCentimetres(reference)
    if (reference.isNotBlank() && (length == null || length <= 0 || length > 100_000))
        return R.string.halo11_tool_measure_invalid
    if (points.size < 2) return null
    fun pixels(i: Int) = hypot((points[i].x - points[i + 1].x) * width, (points[i].y - points[i + 1].y) * height)
    if (pixels(0) < 8) return R.string.ruler_reference_short
    if (points.size < 4) return null
    if (pixels(2) < 2) return R.string.ruler_object_short
    if (length != null && runCatching { HaloMeasurement.imageEstimate(width, height, points, length) }.isFailure)
        return R.string.halo11_tool_measure_invalid
    return null
}

@Composable
internal fun RulerProgress(count: Int) {
    val instruction = when (count) {
        0 -> R.string.ruler_first
        1 -> R.string.ruler_second
        2 -> R.string.ruler_third
        3 -> R.string.ruler_fourth
        else -> R.string.ruler_complete
    }
    Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(instruction), style = MaterialTheme.typography.titleSmall)
        LinearProgressIndicator(progress = { count / 4f }, modifier = Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RulerAdjustments(points: List<MeasurementPoint>, enabled: Boolean, undo: (() -> Unit)? = null,
    redo: (() -> Unit)? = null, change: (List<MeasurementPoint>) -> Unit) {
    if (points.isEmpty() && undo == null && redo == null) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (undo != null || points.isNotEmpty()) OutlinedButton(onClick = { undo?.invoke() ?: change(points.dropLast(1)) },
            enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.halo_ic_undo, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(if (undo == null) R.string.ruler_undo else R.string.file52_undo))
        }
        if (redo != null) OutlinedButton(onClick = redo, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.halo_ic_redo, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.file52_redo))
        }
        if (points.size == 4) TextButton(onClick = { change(points.take(2)) }, enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ruler_again)) }
        if (points.isNotEmpty()) TextButton(onClick = { change(emptyList()) }, enabled = enabled,
            modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.halo11_tool_measure_reset)) }
    }
}

private fun fitImage(width: Float, height: Float, image: Bitmap): ImageFit {
    val ratio = minOf(width / image.width, height / image.height)
    val dw = image.width * ratio
    val dh = image.height * ratio
    return ImageFit((width - dw) / 2f, (height - dh) / 2f, dw, dh)
}

@Composable
internal fun MarkMeasurementImage(photo: Bitmap, points: List<MeasurementPoint>, moving: Int?,
    enabled: Boolean, onPoint: (MeasurementPoint) -> Unit) {
    val source = remember(photo) { photo.asImageBitmap() }
    val latestPoint by rememberUpdatedState(onPoint)
    Canvas(Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 350.dp).aspectRatio(photo.width.toFloat() / photo.height)
        .pointerInput(photo, enabled, moving) {
            if (!enabled) return@pointerInput
            detectTapGestures { tap ->
                val fit = fitImage(size.width.toFloat(), size.height.toFloat(), photo)
                val x = (tap.x - fit.left) / fit.width
                val y = (tap.y - fit.top) / fit.height
                if (x in 0f..1f && y in 0f..1f) latestPoint(MeasurementPoint(x.toDouble(), y.toDouble()))
            }
        }) {
        val fit = fitImage(size.width, size.height, photo)
        drawImage(source, dstOffset = IntOffset(fit.left.roundToInt(), fit.top.roundToInt()),
            dstSize = IntSize(fit.width.roundToInt().coerceAtLeast(1), fit.height.roundToInt().coerceAtLeast(1)))
        val pins = points.map { Offset(fit.left + it.x.toFloat() * fit.width, fit.top + it.y.toFloat() * fit.height) }
        pins.chunked(2).forEachIndexed { index, line ->
            val ink = if (index == 0) Color(0xFFD7BCF8) else Color.White
            if (line.size == 2) {
                drawLine(Color.Black, line[0], line[1], strokeWidth = 5.dp.toPx())
                drawLine(ink, line[0], line[1], strokeWidth = 2.dp.toPx())
            }
            for (pin in line) {
                drawCircle(Color.Black, 7.dp.toPx(), pin)
                drawCircle(ink, 5.dp.toPx(), pin)
            }
        }
        drawIntoCanvas { target ->
            val label = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                textSize = 12.dp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
                isFakeBoldText = true
                color = android.graphics.Color.WHITE
            }
            val radius = 11.dp.toPx()
            val baseline = (label.ascent() + label.descent()) / 2
            pins.forEachIndexed { index, pin ->
                val dx = if (index % 2 == 0) -radius else radius
                val at = Offset((pin.x + dx).coerceIn(radius, size.width - radius),
                    if (pin.y > radius * 3) pin.y - radius * 2 else pin.y + radius * 2)
                if (index == moving) drawCircle(Color.White, radius, pin, style = Stroke(2.dp.toPx()))
                drawCircle(if (moving == index) Color(0xFF7052A3) else Color(0xDD231F2B), radius, at)
                target.nativeCanvas.drawText((index + 1).toString(), at.x, at.y - baseline, label)
            }
        }
    }
}

@Composable
private fun MeasureLevel(tilt: PhoneTilt?, label: String?, onReading: (PhoneTilt?) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val manager = remember(context) { context.getSystemService(SensorManager::class.java) }
    val sensor = remember(manager) { manager?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) }
    val update by rememberUpdatedState(onReading)
    var available by remember { mutableStateOf(sensor != null) }
    DisposableEffect(manager, sensor, lifecycle) {
        val activeSensor = sensor
        val service = manager
        if (activeSensor == null || service == null) return@DisposableEffect onDispose {}
        val filtered = FloatArray(3)
        var initialized = false
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                val active = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                if (!active) return
                val values = event.values
                val totalSquared = values.take(3).sumOf { (it * it).toDouble() }
                if (totalSquared !in 55.0..150.0) return
                for (i in filtered.indices) filtered[i] = if (initialized) filtered[i] * .85f + values[i] * .15f else values[i]
                initialized = true
                val x = filtered[0].toDouble()
                val y = filtered[1].toDouble()
                val z = filtered[2].toDouble()
                update(PhoneTilt(Math.toDegrees(atan2(x, sqrt(y * y + z * z))), Math.toDegrees(atan2(y, sqrt(x * x + z * z)))))
            }
        }
        fun register() { available = service.registerListener(listener, activeSensor, SensorManager.SENSOR_DELAY_UI) }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> register()
                Lifecycle.Event.ON_PAUSE -> { service.unregisterListener(listener); initialized = false; update(null) }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); service.unregisterListener(listener) }
    }
    Text(stringResource(R.string.halo11_tool_measure_level_hint))
    if (!available) Text(stringResource(R.string.halo11_tool_measure_level_unavailable))
    else {
        val outline = MaterialTheme.colorScheme.outline
        val bubble = if (tilt != null && hypot(tilt.side, tilt.forward) < 1.0) Color(0xFF75C8AC)
            else MaterialTheme.colorScheme.primary
        Canvas(Modifier.fillMaxWidth().height(190.dp)) {
            val radius = minOf(size.width, size.height) * .44f
            drawCircle(outline, radius, style = Stroke(2.dp.toPx()))
            drawLine(outline, center - Offset(radius, 0f), center + Offset(radius, 0f))
            drawLine(outline, center - Offset(0f, radius), center + Offset(0f, radius))
            if (tilt != null) {
                val x = (tilt.side / 25.0).coerceIn(-1.0, 1.0).toFloat()
                val y = (tilt.forward / 25.0).coerceIn(-1.0, 1.0).toFloat()
                val length = hypot(x.toDouble(), y.toDouble()).coerceAtLeast(1.0).toFloat()
                drawCircle(bubble, 12.dp.toPx(), center + Offset(x, -y) * (radius * .76f / length))
            }
        }
        Text(label ?: stringResource(R.string.halo11_tool_measure_level_wait), style = MaterialTheme.typography.titleMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MeasureRoom(
    walls: List<RoomWall>, outline: List<MeasurementPoint>, label: String?, enabled: Boolean,
    undo: (() -> Unit)? = null, redo: (() -> Unit)? = null, onWalls: (List<RoomWall>) -> Unit,
) {
    var mode by rememberSaveable { mutableStateOf<RoomEntry?>(RoomEntry.RECTANGLE) }
    var wall by rememberSaveable { mutableStateOf("") }
    var clear by remember(walls) { mutableStateOf(false) }
    fun resetDraft() {
        wall = ""
        if (mode != RoomEntry.WALL) mode = null
    }
    if (walls.isNotEmpty() || redo != null) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton({ undo?.invoke(); resetDraft() }, enabled = enabled && undo != null) {
                HaloIcon(R.drawable.halo_ic_undo, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.file52_undo))
            }
            TextButton({ redo?.invoke(); resetDraft() }, enabled = enabled && redo != null) {
                HaloIcon(R.drawable.halo_ic_redo, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.file52_redo))
            }
            TextButton({ clear = true }, enabled = enabled && walls.isNotEmpty()) {
                HaloIcon(R.drawable.halo_ic_trash, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.measure_room_clear))
            }
        }
    }
    if (clear) AlertDialog(
        onDismissRequest = { clear = false },
        title = { Text(stringResource(R.string.measure_room_clear_question)) },
        confirmButton = {
            Button({
                clear = false
                wall = ""
                mode = RoomEntry.RECTANGLE
                onWalls(emptyList())
            }, enabled = enabled) { Text(stringResource(R.string.measure_room_clear)) }
        },
        dismissButton = { TextButton({ clear = false }) { Text(stringResource(android.R.string.cancel)) } },
    )
    val entry = mode ?: RoomEntry.RECTANGLE.takeIf { walls.isEmpty() }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        RoomEntry.entries.forEach { option ->
            FilterChip(selected = entry == option, enabled = enabled,
                onClick = { mode = if (option == entry && walls.isNotEmpty()) null else option },
                label = { Text(stringResource(option.title)) })
        }
    }
    if (entry != null && entry != RoomEntry.WALL) {
        RoomTemplate(entry, walls, enabled) {
            resetDraft()
            onWalls(it)
        }
        if (walls.isNotEmpty()) {
            HorizontalDivider()
            Text(stringResource(R.string.measure_room_current), style = MaterialTheme.typography.labelLarge)
        }
    }
    if (walls.isNotEmpty()) RoomSketch(walls, outline, label, enabled) {
        resetDraft()
        onWalls(it)
    }
    if (entry == RoomEntry.WALL) {
        WallEntry(walls, wall, enabled, { wall = it }) {
            resetDraft()
            onWalls(it)
        }
    }
}

internal fun measurePlot(points: List<MeasurementPoint>, width: Float, height: Float): List<Offset> {
    if (points.isEmpty()) return emptyList()
    val left = points.minOf { it.x }
    val top = points.minOf { it.y }
    val w = (points.maxOf { it.x } - left).coerceAtLeast(.01)
    val h = (points.maxOf { it.y } - top).coerceAtLeast(.01)
    val scale = minOf(width / w, height / h) * .8
    val dx = (width - w * scale) / 2
    val dy = (height - h * scale) / 2
    return points.map { Offset((dx + (it.x - left) * scale).toFloat(), (dy + (it.y - top) * scale).toFloat()) }
}

internal fun measurementAskText(summary: String, walls: String?): String =
    listOfNotNull(summary, walls?.takeIf(String::isNotBlank)).joinToString("\n\n")

internal suspend fun keepMeasurement(files: RoomWorkspaceFileRepository, filename: String, reviewed: Bitmap,
    review: MeasureReview): WorkspaceFile {
    val jpeg = withContext(Dispatchers.Default) {
        review.authorize()
        val output = ByteArrayOutputStream()
        check(reviewed.compress(Bitmap.CompressFormat.JPEG, 91, output))
        output.toByteArray()
    }
    return files.keepMeasurement(filename, jpeg, review.summary, review.authorize)
}

internal fun measurementReceipt(instrument: String, summary: String, image: Bitmap?, points: List<MeasurementPoint>,
                               outline: List<MeasurementPoint>): Bitmap {
    val wide = image?.width?.coerceAtLeast(700) ?: 950
    val pictureHeight = image?.height ?: if (outline.isEmpty()) 0 else 500
    val textPaint = android.text.TextPaint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.rgb(33, 28, 47)
        textSize = 25f
    }
    val layout = android.text.StaticLayout.Builder.obtain(summary, 0, summary.length, textPaint, wide - 52).build()
    val footer = Bitmap.createBitmap(wide, pictureHeight + 92 + layout.height, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(footer)
    canvas.drawColor(android.graphics.Color.rgb(247, 244, 251))
    val pen = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.rgb(33, 28, 47) }
    if (image != null) {
        val inset = (wide - image.width) / 2f
        canvas.drawBitmap(image, inset, 0f, pen)
        points.chunked(2).forEachIndexed { index, pair ->
            pen.color = if (index == 0) android.graphics.Color.rgb(199, 149, 255) else android.graphics.Color.WHITE
            pen.strokeWidth = 6f
            val pins = pair.map { Offset(inset + (it.x * image.width).toFloat(), (it.y * image.height).toFloat()) }
            if (pins.size == 2) canvas.drawLine(pins[0].x, pins[0].y, pins[1].x, pins[1].y, pen)
            for (p in pins) canvas.drawCircle(p.x, p.y, 9f, pen)
        }
    } else if (outline.isNotEmpty()) {
        pen.strokeWidth = 5f
        val plot = measurePlot(outline, wide.toFloat(), pictureHeight.toFloat())
        plot.zipWithNext().forEach { (first, last) ->
            canvas.drawLine(first.x, first.y, last.x, last.y, pen)
        }
        val labels = roomWallLabels(plot, wide.toFloat(), pictureHeight.toFloat(), 22f, null)
        if (labels.isNotEmpty()) {
            val numbers = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 23f
                textAlign = android.graphics.Paint.Align.CENTER
            }
            val baseline = (numbers.ascent() + numbers.descent()) / 2f
            labels.forEach { (index, center) ->
                canvas.drawCircle(center.x, center.y, 22f, pen)
                canvas.drawText((index + 1).toString(), center.x, center.y - baseline, numbers)
            }
        }
    }
    pen.color = android.graphics.Color.rgb(33, 28, 47)
    pen.textSize = 29f
    canvas.drawText(instrument, 26f, pictureHeight + 46f, pen)
    canvas.translate(26f, pictureHeight + 64f)
    layout.draw(canvas)
    return footer
}

internal val roomWallSaver = Saver<List<RoomWall>, DoubleArray>(
    save = { walls -> encodeWalls(walls) }, restore = ::decodeWalls,
)

@Composable
internal fun roomSummary(outline: List<MeasurementPoint>): String {
    val locale = LocalConfiguration.current.locales[0]
    val measurements = remember(outline) { HaloMeasurement.roomMeasurements(outline) }
    val status = when {
        measurements.area != null -> stringResource(R.string.beta_room_area, if (measurements.area < .01)
            "< " + measurementNumber(.01, locale) else measurementNumber(measurements.area, locale))
        measurements.gap == 0.0 -> stringResource(R.string.beta_room_crossed)
        else -> stringResource(R.string.halo11_tool_measure_room_open, if (measurements.gap < .01)
            "< " + measurementNumber(.01, locale) else measurementNumber(measurements.gap, locale))
    }
    return status + "\n" + stringResource(R.string.beta_wall_total, measurementNumber(measurements.wallLength, locale))
}

private fun measurementNumber(number: Double, locale: Locale): String = String.format(locale, "%.2f", number)
