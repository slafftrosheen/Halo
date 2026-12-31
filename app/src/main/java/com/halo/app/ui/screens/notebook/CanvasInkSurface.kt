package com.halo.app.ui.screens.notebook

import android.view.MotionEvent
import android.hardware.input.InputManager
import android.os.Handler
import android.os.Looper
import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.RequestDisallowInterceptTouchEvent
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.R
import com.halo.host.android.ink.AndroidInkInput
import com.halo.sdk.runtime.ink.*
import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class InkMode { DRAW, ERASE, PAN, SELECT }

/** Shared for free sketches and page overlays. Only finished edits invoke the draft owner. */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun CanvasInkSurface(
    initial: String,
    onChanged: (String) -> Unit,
    background: ImageBitmap? = null,
    aspectMilli: Int = 1400,
    selectionOwnerId: String? = null,
    selectionPageId: String? = null,
    selectionBaseRevision: String? = null,
    onSelectionChanged: (InkSelectionContext?) -> Unit = {},
    onSaveSelection: ((InkSelectionContext) -> Unit)? = null,
    strokeColor: Color? = null,
    strokeWidthFraction: Float? = null,
    initialMode: InkMode = InkMode.DRAW,
    hardPencil: Boolean = false,
    showBrushes: Boolean = false,
    brushChoice: InkBrushSelection? = null,
    ghostGuide: (DrawScope.(Rect) -> Unit)? = null,
    mirrorCopies: Int = 1,
    immersive: Boolean = false,
    readOnly: Boolean = false,
    continueOnNewSheet: ((String) -> Boolean)? = null,
) {
    val sourceAspect = background?.let { (it.width * 1000f / it.height).roundToInt() } ?: aspectMilli
    val parsed = remember(initial, sourceAspect) {
        InkCodec.decode(initial)?.let { doc ->
            if (initial.isEmpty()) doc.copy(aspectMilli = sourceAspect.takeIf { it in 125..8000 } ?: 0) else doc
        }
    }
    val readable = parsed != null && !readOnly
    val continuation by rememberUpdatedState(continueOnNewSheet)
    val multiSheet = continueOnNewSheet != null
    val editor = remember(initial, sourceAspect, multiSheet) {
        InkEditor(parsed ?: InkDocument(), sourceAspect.takeIf { it in 125..8000 }).apply {
            if (multiSheet) this.continueOnNewSheet = { next -> continuation?.invoke(InkCodec.encode(next)) == true }
        }
    }
    val committedCallback by rememberUpdatedState(onChanged)
    var revision by remember(initial) { mutableIntStateOf(0) }
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var boardSize by remember { mutableStateOf(IntSize.Zero) }
    var hover by remember { mutableStateOf<Pair<Float, Float>?>(null) }
    var selectionHoverDevice by remember { mutableStateOf<Int?>(null) }
    var selectionBounds by remember { mutableStateOf<InkSelectionBounds?>(null) }
    var selectionContext by remember { mutableStateOf<InkSelectionContext?>(null) }
    var selectionStart by remember { mutableStateOf<Offset?>(null) }
    var selectionEnd by remember { mutableStateOf<Offset?>(null) }
    var selectionContact by remember(initial, sourceAspect, selectionOwnerId, selectionPageId, selectionBaseRevision) {
        mutableStateOf<InkContactIdentity?>(null)
    }
    var rejectedChange by remember { mutableStateOf(false) }
    var panContact by remember(initial, sourceAspect) { mutableStateOf<InkContactIdentity?>(null) }
    var lastPan by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current.density
    val focus = remember { FocusRequester() }
    val disallowIntercept = remember { RequestDisallowInterceptTouchEvent() }
    val surfaceLabel = stringResource(R.string.ink_surface_description)
    val selectionClearLabel = stringResource(R.string.ink_selection_clear)
    val zoomOutLabel = stringResource(R.string.ink_zoom_out)
    val zoomInLabel = stringResource(R.string.ink_zoom_in)
    val actualAspect = background?.let { (it.width * 1000f / it.height).roundToInt() }
        ?: parsed?.aspectMilli?.takeIf { it > 0 } ?: aspectMilli

    fun bounds() = inkBounds(boardSize.width.toFloat(), boardSize.height.toFloat(), actualAspect)
    fun clampPan(value: Offset): Offset {
        val rect = bounds()
        return Offset(value.x.coerceIn(-rect.width * (zoom - 1) / 2, rect.width * (zoom - 1) / 2),
            value.y.coerceIn(-rect.height * (zoom - 1) / 2, rect.height * (zoom - 1) / 2))
    }
    fun documentPoint(x: Float, y: Float): Offset? {
        val rect = bounds()
        if (rect.width <= 0f || rect.height <= 0f || !x.isFinite() || !y.isFinite()) return null
        val px = (x - rect.center.x - pan.x) / zoom + rect.center.x
        val py = (y - rect.center.y - pan.y) / zoom + rect.center.y
        if (!rect.contains(Offset(px, py))) return null
        return Offset((1000f * (px - rect.left) / rect.width).coerceIn(0f, 1000f),
            (1000f * (py - rect.top) / rect.height).coerceIn(0f, 1000f))
    }
    fun clearSelection(notify: Boolean = true) {
        val hadSelection = selectionBounds != null || selectionContext != null || selectionStart != null || selectionEnd != null
        selectionBounds = null
        selectionContext = null
        selectionStart = null
        selectionEnd = null
        selectionContact = null
        if (notify && hadSelection) onSelectionChanged(null)
    }
    fun normalizedBounds(from: Offset, to: Offset): InkSelectionBounds? {
        val minX = minOf(from.x, to.x); val maxX = maxOf(from.x, to.x)
        val minY = minOf(from.y, to.y); val maxY = maxOf(from.y, to.y)
        if (abs(maxX - minX) < 1f || abs(maxY - minY) < 1f) return null
        val left = minX.toInt().coerceIn(0, 999)
        val top = minY.toInt().coerceIn(0, 999)
        val right = ceil(maxX).toInt().coerceIn(1, 1000)
        val bottom = ceil(maxY).toInt().coerceIn(1, 1000)
        if (right <= left || bottom <= top) return null
        return InkSelectionBounds(left, top, right, bottom)
    }
    fun finishSelection(from: Offset?, to: Offset?) {
        val region = if (from != null && to != null) normalizedBounds(from, to) else null
        selectionBounds = region
        selectionStart = null
        selectionEnd = null
        selectionContact = null
        val owner = selectionOwnerId
        val context = if (region != null && !owner.isNullOrBlank()) {
            val doc = editor.preview()
            val serialized = (selectionBaseRevision.orEmpty() + "\n" + InkCodec.encode(doc))
            val digest = MessageDigest.getInstance("SHA-256").digest(serialized.toByteArray(Charsets.UTF_8))
            val sourceRevision = digest.joinToString("") { byte -> "%02x".format(byte) }
            InkSelections.create(doc, owner, selectionPageId, sourceRevision, region,
                InkSelectionOrigin.BOX, System.currentTimeMillis())
        } else null
        selectionContext = context
        onSelectionChanged(context)
    }
    fun publish(rollback: () -> Unit = { editor.undo() }) {
        val current = editor.document
        clearSelection()
        try {
            val encoded = if (current == parsed) initial else InkCodec.encode(current)
            committedCallback(encoded); rejectedChange = false
        }
        catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
        catch (_: Exception) {
            // Aggregate page/draft quotas reject the entire edit, never save a truncated drawing.
            rollback(); rejectedChange = true
        }
        revision++
    }
    val previewCallback by rememberUpdatedState<() -> Unit> {
        clearSelection()
        if (!editor.active) disallowIntercept(false)
        revision++
    }
    val commitCallback by rememberUpdatedState<() -> Unit> { publish() }
    val input = remember(editor, density) {
        AndroidInkInput(editor,
            position = { x, y ->
                val rect = bounds()
                if (rect.width <= 0 || rect.height <= 0 || !x.isFinite() || !y.isFinite()) null else {
                    val px = (x - rect.center.x - pan.x) / zoom + rect.center.x
                    val py = (y - rect.center.y - pan.y) / zoom + rect.center.y
                    if (!editor.active && !rect.contains(Offset(px, py))) null
                    else (1000f * (px - rect.left) / rect.width).coerceIn(0f, 1000f) to
                        (1000f * (py - rect.top) / rect.height).coerceIn(0f, 1000f)
                }
            },
            eraserRadius = {
                val rect = bounds()
                (18f * density * 1000 / rect.width.coerceAtLeast(1f) / zoom) to
                    (18f * density * 1000 / rect.height.coerceAtLeast(1f) / zoom)
            },
            eraseSelected = { mode == InkMode.ERASE }, onPreview = { previewCallback() },
            onCommit = { commitCallback() }, onHover = { hover = it })
    }
    fun cancelGestures(clearSavedSelection: Boolean = false) {
        input.abort()
        panContact = null
        selectionContact = null
        selectionStart = null
        selectionEnd = null
        hover = null
        selectionHoverDevice = null
        disallowIntercept(false)
        if (clearSavedSelection) clearSelection()
        revision++
    }
    LaunchedEffect(editor, selectionOwnerId, selectionPageId, selectionBaseRevision) { cancelGestures(clearSavedSelection = true) }
    // The normalized document belongs to the draft owner; the viewport is intentionally ephemeral.
    val inputContext = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cancelCurrentGestures by rememberUpdatedState<(Boolean) -> Unit> { clear -> cancelGestures(clear) }
    DisposableEffect(input, inputContext, lifecycleOwner, selectionOwnerId, selectionPageId, selectionBaseRevision) {
        val manager = inputContext.getSystemService(InputManager::class.java)
        fun deviceUnavailable(deviceId: Int) {
            val lostInk = input.deviceUnavailable(deviceId)
            if (selectionHoverDevice == deviceId) { selectionHoverDevice = null; hover = null }
            if (lostInk || panContact?.deviceId == deviceId || selectionContact?.deviceId == deviceId) cancelCurrentGestures(false)
        }
        val listener = object : InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(deviceId: Int) = Unit
            override fun onInputDeviceRemoved(deviceId: Int) = deviceUnavailable(deviceId)
            override fun onInputDeviceChanged(deviceId: Int) = deviceUnavailable(deviceId)
        }
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP || event == Lifecycle.Event.ON_DESTROY)
                cancelCurrentGestures(true)
        }
        manager?.registerInputDeviceListener(listener, Handler(Looper.getMainLooper()))
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            manager?.unregisterInputDeviceListener(listener)
            input.abort()
            cancelCurrentGestures(true)
        }
    }
    val preview = remember(editor, revision) { editor.preview() }
    fun changeMode(next: InkMode) { cancelGestures(); mode = next }
    fun changeZoom(next: Float) {
        cancelGestures()
        val previous = zoom
        zoom = next.coerceIn(1f, 4f)
        pan = clampPan(pan * (zoom / previous))
    }
    fun undo() { cancelGestures(true); if (editor.undo()) publish { editor.redo() } }
    fun redo() { cancelGestures(true); if (editor.redo()) publish() }

    Column(if (immersive) Modifier.fillMaxSize() else Modifier, verticalArrangement = Arrangement.spacedBy(if (immersive) 2.dp else 8.dp)) {
        if (parsed == null) Text(stringResource(R.string.ink_unreadable), color = MaterialTheme.colorScheme.error)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(InkMode.DRAW to R.string.ink_draw, InkMode.ERASE to R.string.ink_erase,
                InkMode.PAN to R.string.ink_pan).plus(
                if (!selectionOwnerId.isNullOrBlank()) listOf(InkMode.SELECT to R.string.ink_select) else emptyList()
            ).forEach { (choice, label) ->
                FilterChip(mode == choice, { changeMode(choice) }, label = { Text(stringResource(label)) },
                    enabled = readable, modifier = Modifier.heightIn(min = 48.dp))
            }
        }
        val height = (LocalConfiguration.current.screenHeightDp * 0.42f).coerceIn(180f, 440f).dp
        val inkColor = strokeColor ?: if (background != null) Color.Black else MaterialTheme.colorScheme.onSurface
        if (showBrushes && readable) CanvasBrushOptions(inkColor.toArgb(), mode == InkMode.DRAW, brushChoice) { editor.nextBrush = it }
        else SideEffect { editor.nextBrush = null }
        val selectionColor = MaterialTheme.colorScheme.primary
        val paper = MaterialTheme.colorScheme.surfaceVariant
        Canvas(Modifier.fillMaxWidth().then(if (immersive) Modifier.weight(1f) else Modifier.height(height)).clipToBounds()
            .background(if (immersive) Color(0xFF262629) else paper)
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (!readable || event.type != KeyEventType.KeyDown || !event.isCtrlPressed) false else when (event.key) {
                    Key.Z -> { if (event.isShiftPressed) redo() else undo(); true }
                    Key.Y -> { redo(); true }
                    else -> false
                }
            }.focusable().semantics { contentDescription = surfaceLabel }
            .onSizeChanged { if (boardSize != it) { cancelGestures(); boardSize = it; pan = Offset.Zero } }
            .pointerInteropFilter(disallowIntercept) { event ->
                if (!readable || !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) false else {
                    val action = event.actionMasked
                    val index = event.actionIndex
                    val pointerTool = AndroidInkInput.pointerTool(event, index)
                    val starts = action == MotionEvent.ACTION_DOWN && pointerTool != null && event.downTime >= 0 &&
                        (pointerTool != MotionEvent.TOOL_TYPE_MOUSE || event.buttonState and MotionEvent.BUTTON_PRIMARY != 0)
                    fun canReplace(current: InkContactIdentity?) = current == null ||
                        current.deviceId == event.deviceId && event.downTime >= current.downTimeMs
                    fun holdingPointer(i: Int): Boolean {
                        val tool = AndroidInkInput.pointerTool(event, i) ?: return false
                        return tool != MotionEvent.TOOL_TYPE_MOUSE || event.buttonState and MotionEvent.BUTTON_PRIMARY != 0
                    }
                    val handled = if (mode == InkMode.SELECT) {
                        val current = selectionContact
                        val ownsStream = current?.ownsStream(event.deviceId, event.downTime) == true
                        when (event.actionMasked) {
                            MotionEvent.ACTION_HOVER_ENTER, MotionEvent.ACTION_HOVER_MOVE -> {
                                if (pointerTool == null || current != null && !ownsStream) false else {
                                    selectionHoverDevice = event.deviceId
                                    hover = documentPoint(event.getX(index), event.getY(index))?.let { it.x to it.y }
                                    true
                                }
                            }
                            MotionEvent.ACTION_HOVER_EXIT -> {
                                if (selectionHoverDevice == event.deviceId) { hover = null; selectionHoverDevice = null }
                                true
                            }
                            MotionEvent.ACTION_DOWN -> {
                                val start = if (starts && canReplace(current)) documentPoint(event.getX(index), event.getY(index)) else null
                                if (start == null) false else {
                                    hover = null
                                    clearSelection()
                                    selectionContact = InkContactIdentity(event.deviceId, event.getPointerId(index), event.downTime)
                                    selectionStart = start
                                    selectionEnd = start
                                    true
                                }
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (!ownsStream) false else {
                                    val i = event.findPointerIndex(requireNotNull(current).pointerId)
                                    if (!holdingPointer(i)) cancelGestures()
                                    else selectionEnd = documentPoint(event.getX(i), event.getY(i))
                                    true
                                }
                            }
                            MotionEvent.ACTION_UP -> {
                                if (!ownsStream) false else {
                                    val cancelled = Build.VERSION.SDK_INT >= 33 && event.flags and MotionEvent.FLAG_CANCELED != 0
                                    if (pointerTool == null || cancelled || !requireNotNull(current).ownsPointer(event.deviceId, event.downTime, event.getPointerId(index)))
                                        cancelGestures()
                                    else finishSelection(selectionStart, documentPoint(event.getX(index), event.getY(index)))
                                    true
                                }
                            }
                            MotionEvent.ACTION_CANCEL -> if (!ownsStream) false else { cancelGestures(); true }
                            MotionEvent.ACTION_POINTER_UP -> {
                                if (!ownsStream) false else {
                                    if (index in 0 until event.pointerCount && event.getPointerId(index) == current?.pointerId) cancelGestures()
                                    true
                                }
                            }
                            else -> ownsStream
                        }
                    } else if (mode != InkMode.PAN) input.motion(event) else {
                        val current = panContact
                        val ownsStream = current?.ownsStream(event.deviceId, event.downTime) == true
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                if (!starts || !canReplace(current)) false else {
                                    panContact = InkContactIdentity(event.deviceId, event.getPointerId(index), event.downTime)
                                    lastPan = Offset(event.getX(index), event.getY(index))
                                    true
                                }
                            }
                            MotionEvent.ACTION_MOVE -> {
                                if (!ownsStream) false else {
                                    val i = event.findPointerIndex(requireNotNull(current).pointerId)
                                    if (!holdingPointer(i)) cancelGestures() else {
                                        val next = Offset(event.getX(i), event.getY(i))
                                        val moved = pan + next - lastPan
                                        if (!moved.x.isFinite() || !moved.y.isFinite()) cancelGestures()
                                        else { pan = clampPan(moved); lastPan = next }
                                    }
                                    true
                                }
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (!ownsStream) false else { cancelGestures(); true }
                            MotionEvent.ACTION_POINTER_UP -> if (!ownsStream) false else {
                                if (index in 0 until event.pointerCount && event.getPointerId(index) == current?.pointerId) cancelGestures()
                                true
                            }
                            else -> ownsStream
                        }
                    }
                    if (handled && action == MotionEvent.ACTION_DOWN) {
                        focus.requestFocus()
                        disallowIntercept(editor.active || panContact != null || selectionContact != null)
                    }
                    if (handled && (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL)) disallowIntercept(false)
                    handled
                }
            }) {
            val rect = bounds()
            withTransform({ translate(pan.x, pan.y); scale(zoom, zoom, rect.center) }) {
                if (immersive) drawRect(paper, rect.topLeft, rect.size)
                background?.let { image ->
                    drawImage(image, dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                        dstSize = IntSize(rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1)))
                }
                selectionBounds?.let { region ->
                    val topLeft = Offset(rect.left + region.left / 1000f * rect.width,
                        rect.top + region.top / 1000f * rect.height)
                    val bottomRight = Offset(rect.left + region.right / 1000f * rect.width,
                        rect.top + region.bottom / 1000f * rect.height)
                    val selectionRect = Rect(topLeft, bottomRight)
                    drawRect(selectionColor.copy(alpha = 0.1f), topLeft, androidx.compose.ui.geometry.Size(selectionRect.width, selectionRect.height))
                    drawRect(selectionColor, topLeft, androidx.compose.ui.geometry.Size(selectionRect.width, selectionRect.height),
                        style = Stroke(2.dp.toPx() / zoom))
                }
                ghostGuide?.invoke(this, rect)
                drawInkCopies(rect, mirrorCopies) {
                    drawInk(preview, inkColor, rect, strokeWidthFraction?.let { rect.width * it }, hardPencil)
                }
                selectionContext?.let { selected ->
                    val ids = selected.selectedStrokeIds.toSet()
                    drawInk(preview.copy(strokes = preview.strokes.filter { it.strokeId in ids }.map { it.copy(brush = null) }), selectionColor, rect, strokeWidthFraction?.let { rect.width * it }, hardPencil)
                }
                val dragStart = selectionStart
                val dragEnd = selectionEnd
                if (mode == InkMode.SELECT && dragStart != null && dragEnd != null) {
                    val region = normalizedBounds(dragStart, dragEnd)
                    region?.let {
                        val topLeft = Offset(rect.left + it.left / 1000f * rect.width, rect.top + it.top / 1000f * rect.height)
                        val bottomRight = Offset(rect.left + it.right / 1000f * rect.width, rect.top + it.bottom / 1000f * rect.height)
                        drawRect(selectionColor, topLeft, androidx.compose.ui.geometry.Size(bottomRight.x - topLeft.x, bottomRight.y - topLeft.y),
                            style = Stroke(2.dp.toPx() / zoom))
                    }
                }
                hover?.let { (x, y) ->
                    drawCircle(inkColor.copy(alpha = 0.5f), 5.dp.toPx() / zoom,
                        Offset(rect.left + x / 1000 * rect.width, rect.top + y / 1000 * rect.height), style = Stroke(1.dp.toPx() / zoom))
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { undo() }, enabled = readable && editor.canUndo) { Text(stringResource(R.string.ink_undo)) }
            TextButton(onClick = { redo() }, enabled = readable && editor.canRedo) { Text(stringResource(R.string.ink_redo)) }
            TextButton(onClick = { cancelGestures(true); if (editor.clear()) publish() }, enabled = readable && preview.strokes.isNotEmpty()) {
                Text(stringResource(R.string.ink_clear))
            }
            CanvasZoomControls(zoom, zoomOutLabel, zoomInLabel, stringResource(R.string.ink_reset_view),
                { changeZoom(zoom - 0.5f) }, { changeZoom(zoom + 0.5f) }, { changeZoom(1f) })
            if (selectionBounds != null) TextButton(onClick = { clearSelection() },
                modifier = Modifier.semantics { contentDescription = selectionClearLabel }) {
                Text(stringResource(R.string.ink_selection_clear))
            }
        }
        if (selectionContext != null) {
            val selected = requireNotNull(selectionContext)
            Text(stringResource(R.string.ink_selection_count, selected.selectedStrokeIds.size),
                color = selectionColor, style = MaterialTheme.typography.bodySmall)
            if (!readOnly) onSaveSelection?.let { save ->
                TextButton(onClick = { save(selected) }) { Text(com.halo.app.language.uiText("Save selection")) }
            }
        } else if (selectionBounds != null) {
            Text(stringResource(R.string.ink_selection_empty), style = MaterialTheme.typography.bodySmall)
        } else if (mode == InkMode.SELECT) {
            Text(stringResource(R.string.ink_selection_help), style = MaterialTheme.typography.bodySmall)
        }
        if (!immersive) Text(stringResource(R.string.ink_input_help), style = MaterialTheme.typography.bodySmall)
        if (editor.limitReached) {
            Text(stringResource(if (multiSheet) R.string.mk13_sheets_calm else R.string.ink_capacity),
                color = if (multiSheet) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
        }
        if (rejectedChange) Text(stringResource(R.string.ink_draft_rejected), color = MaterialTheme.colorScheme.error)
    }
}

internal fun inkBounds(width: Float, height: Float, aspectMilli: Int): Rect {
    if (aspectMilli == 0 || width <= 0 || height <= 0) return Rect(0f, 0f, width, height)
    val aspect = aspectMilli / 1000f
    val w = minOf(width, height * aspect)
    val h = w / aspect
    return Rect((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
}

/** Same normalized coordinates for editing, thumbnails and page overlays. */
internal fun DrawScope.drawInk(document: InkDocument, ink: Color, rect: Rect, baseWidth: Float? = null, hardPencil: Boolean = false) {
    fun InkPoint.pixel() = Offset(rect.left + x / 1000f * rect.width, rect.top + y / 1000f * rect.height)
    fun width(point: InkPoint) = ((baseWidth ?: (minOf(rect.width, rect.height) * 0.006f)) *
        (point.pressure?.let { 0.3f + 1.4f * it / 1000f } ?: 1f)).coerceAtLeast(0.75f)
    val pixelRect = android.graphics.RectF(rect.left, rect.top, rect.right, rect.bottom)
    for (stroke in document.strokes) {
        if (stroke.brush != null) {
            drawIntoCanvas { com.halo.app.data.workspace.drawStyledInk(it.nativeCanvas, stroke, pixelRect, ink.alpha) }
            continue
        }
        val points = stroke.points
        if (points.isEmpty()) continue
        if (stroke.tool == InkTool.LEGACY && baseWidth == null) {
            if (points.size == 1) drawCircle(ink, 2.5.dp.toPx(), points.first().pixel())
            else {
                val path = Path().apply {
                    val first = points.first().pixel(); moveTo(first.x, first.y)
                    for (i in 1 until points.size) { val p = points[i].pixel(); lineTo(p.x, p.y) }
                }
                drawPath(path, ink, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            continue
        }
        drawCircle(ink, width(points.first()) / 2, points.first().pixel())
        if (points.size == 1) continue
        var start = points.first().pixel()
        val path = Path()
        for (i in 1 until points.size) {
            val control = points[i - 1].pixel()
            val next = points[i].pixel()
            if (hardPencil) {
                drawLine(ink, control, next, width(points[i]), cap = StrokeCap.Round)
                continue
            }
            val end = if (i == points.lastIndex) next else (control + next) / 2f
            path.reset(); path.moveTo(start.x, start.y); path.quadraticBezierTo(control.x, control.y, end.x, end.y)
            drawPath(path, ink, style = Stroke((width(points[i - 1]) + width(points[i])) / 2, cap = StrokeCap.Round))
            start = end
        }
    }
}

internal fun DrawScope.drawInkCopies(rect: Rect, copies: Int, draw: DrawScope.() -> Unit) {
    repeat(copies) { index ->
        when {
            index == 0 -> draw()
            copies == 2 -> withTransform({ scale(-1f, 1f, rect.center) }, draw)
            copies == 4 -> withTransform({ scale(if ((index and 1) == 0) 1f else -1f,
                if ((index and 2) == 0) 1f else -1f, rect.center) }, draw)
            else -> withTransform({ rotate(index * 360f / copies, rect.center) }, draw)
        }
    }
}
