package com.halo.app.ui.screens.notebook

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.data.studio.StudioService
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal fun CanvasEditorUiState.pages() = nodes.filter { it.type == CanvasNodeType.FRAME }.sortedBy { it.zIndex }

@Composable
internal fun CanvasPageStage(board: String, state: CanvasEditorUiState, frame: CanvasNode,
    links: CanvasLinkStyle, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val page = remember(state.nodes, frame) { CanvasPrintPage(frame, frame.pageCards(state.nodes)) }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (frame.width > 0 && frame.height > 0 && maxWidth.value > 0 && maxHeight.value > 0) {
            val zoom = minOf(maxWidth.value / frame.width, maxHeight.value / frame.height)
            val actual = LocalDensity.current
            Box(Modifier.size((frame.width * zoom).dp, (frame.height * zoom).dp)
                .clipToBounds().background(colors.surface).border(1.dp, colors.outlineVariant)) {
                if (frame.refObjectId != null) {
                    // A fixed poster shows the current Studio artboard only. Nearby board cards stay private.
                    LinkedPage(board, frame)
                } else {
                    val scale = zoom * actual.density
                    Canvas(Modifier.matchParentSize()) {
                        val target = drawContext.canvas.nativeCanvas
                        val saved = target.save()
                        try {
                            target.scale(scale, scale)
                            target.translate(-frame.x, -frame.y)
                            target.printConnections(page, state.edges, links, true,
                                colors.primary.toArgb(), colors.surfaceContainerHigh.toArgb(), colors.onSurface.toArgb())
                        } finally { target.restoreToCount(saved) }
                    }
                    // Scale typography, insets and card contents along with the board. A layout
                    // scaled only at its corners would clip almost all the text on small screens.
                    CompositionLocalProvider(LocalDensity provides Density(scale, actual.fontScale)) {
                        page.cards.forEach { card ->
                            key(card.id) {
                                CanvasPresentedCard(card, state,
                                    Modifier.absoluteOffset((card.x - frame.x).dp, (card.y - frame.y).dp)
                                        .wrapContentSize(Alignment.TopStart, unbounded = true).requiredSize(card.width.dp, card.height.dp).clipToBounds())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.LinkedPage(board: String, frame: CanvasNode) {
    var image by remember(board, frame) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var unavailable by remember(board, frame) { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(board, frame, retry) {
        image = null
        unavailable = false
        try {
            val graph = ManualDependencyGraph
            val lease = graph.kidsPreferences.adultActionRevision()
            val studio = graph.studioService
            val id = requireNotNull(frame.refObjectId)
            studio.projects.observe(id).collectLatest { project ->
                image = null
                unavailable = false
                try {
                    graph.kidsPreferences.requireAdultAction(lease)
                    val current = requireNotNull(project)
                    val link = StudioService.Frame(board, studio.boardVersion(board), frame.id)
                    studio.validateFrame(link, id, current.revision)
                    val result = studio.preview(id, current.revision)
                    studio.validateFrame(link, id, current.revision)
                    graph.kidsPreferences.requireAdultAction(lease)
                    image = result
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { unavailable = true }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { unavailable = true }
    }
    val shown = image
    when {
        unavailable -> TextButton(onClick = { retry++ }, modifier = Modifier.align(Alignment.Center)) {
            Text(stringResource(R.string.poster_frame_unavailable) + " " + uiText("Try again"))
        }
        shown != null -> Image(shown.asImageBitmap(), frame.text, Modifier.fillMaxSize())
        else -> CircularProgressIndicator(Modifier.align(Alignment.Center))
    }
}

private enum class PagePanel { BROWSE, READ, TIMING }

@Composable
internal fun CanvasPresentDialog(state: CanvasEditorUiState, board: String, links: CanvasLinkStyle, onDismiss: () -> Unit) {
    val frames = remember(state.nodes) { state.pages() }
    if (frames.isEmpty() || state.missing) { LaunchedEffect(Unit) { onDismiss() }; return }
    var anchor by rememberSaveable(board) { mutableStateOf(state.selectedNodeId) }
    val current = frames.indexOfFirst { it.id == anchor }.coerceAtLeast(0)
    val frame = frames[current]
    var speed by rememberSaveable { mutableIntStateOf(5) }
    var playing by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<PagePanel?>(null) }
    val focus = remember { FocusRequester() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) playing = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    fun navigate(index: Int) {
        playing = false
        frames.getOrNull(index)?.let { anchor = it.id }
    }
    fun toggle() {
        if (!playing && current == frames.lastIndex) anchor = frames.first().id
        playing = !playing
    }
    fun show(next: PagePanel) { playing = false; panel = next }
    LaunchedEffect(playing, frame.id, speed, frames) {
        if (playing) {
            delay(speed * 1000L)
            if (current < frames.lastIndex) anchor = frames[current + 1].id else playing = false
        }
    }
    val step = stringResource(R.string.desk_step, current + 1, frames.size)
    val label = canvasNodeLabel(frame)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        LaunchedEffect(panel) { if (panel == null) focus.requestFocus() }
        Surface(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            if (panel != null || key.action != KeyEvent.ACTION_DOWN || key.isCtrlPressed || key.isAltPressed) false
            else when (key.keyCode) {
                KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT -> { navigate(current + 1); true }
                KeyEvent.KEYCODE_PAGE_UP, KeyEvent.KEYCODE_DPAD_LEFT -> { navigate(current - 1); true }
                KeyEvent.KEYCODE_MOVE_HOME -> { navigate(0); true }
                KeyEvent.KEYCODE_MOVE_END -> { navigate(frames.lastIndex); true }
                KeyEvent.KEYCODE_SPACE -> if (frames.size > 1) { if (key.repeatCount == 0) toggle(); true } else false
                KeyEvent.KEYCODE_ESCAPE -> { onDismiss(); true }
                else -> false
            }
        }.focusRequester(focus).focusable(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { HaloIcon(R.drawable.halo_ic_close, uiText("Close")) }
                    Text(label, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton({ show(PagePanel.BROWSE) }, modifier = Modifier.semantics { contentDescription = step }) {
                        Text("${current + 1} / ${frames.size}")
                    }
                }
                CanvasPageStage(board, state, frame, links, Modifier.weight(1f).fillMaxWidth()
                    .pointerInput(frame.id, frames) {
                        var moved = 0f
                        detectHorizontalDragGestures(onDragStart = { moved = 0f },
                            onDragEnd = {
                                if (moved < -48.dp.toPx()) navigate(current + 1)
                                if (moved > 48.dp.toPx()) navigate(current - 1)
                            }) { change, distance -> change.consume(); moved += distance }
                    })
                EditorStrip {
                    IconButton({ navigate(current - 1) }, enabled = current > 0) {
                        HaloIcon(R.drawable.halo_control_arrow_up, stringResource(R.string.desk_prev_frame), Modifier.rotate(-90f))
                    }
                    IconButton(::toggle, enabled = frames.size > 1) {
                        HaloIcon(if (playing) R.drawable.halo_ic_pause else R.drawable.halo_ic_play,
                            stringResource(if (playing) R.string.desk_pause else R.string.desk_play))
                    }
                    IconButton({ navigate(current + 1) }, enabled = current < frames.lastIndex) {
                        HaloIcon(R.drawable.halo_control_arrow_up, stringResource(R.string.desk_next_frame), Modifier.rotate(90f))
                    }
                    TextButton({ show(PagePanel.TIMING) }, enabled = frames.size > 1) {
                        Text(stringResource(R.string.desk_seconds, speed))
                    }
                    if (frame.refObjectId == null) TextButton({ show(PagePanel.READ) }) {
                        Text(stringResource(R.string.desk_read_cards))
                    }
                }
            }
        }
        when (panel) {
            PagePanel.BROWSE -> EditorReview(stringResource(R.string.editor_artboards), { panel = null }) {
                EditorResultPage(frames) { other ->
                    TextButton({ anchor = other.id; panel = null }, modifier = Modifier.fillMaxWidth()) {
                        Text("${frames.indexOf(other) + 1}   " + canvasNodeLabel(other), Modifier.weight(1f))
                    }
                }
            }
            PagePanel.TIMING -> EditorReview(stringResource(R.string.desk_duration), { panel = null }) {
                for (value in listOf(3, 5, 10, 15, 30, 60)) {
                    FilterChip(speed == value, { speed = value; panel = null },
                        label = { Text(stringResource(R.string.desk_seconds, value)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
            PagePanel.READ -> EditorReview(label, { panel = null }) {
                val cards = remember(state.nodes, frame) { frame.pageCards(state.nodes).sortedWith(compareBy({ it.y }, { it.x })) }
                if (cards.isEmpty()) Text(stringResource(R.string.editor_cards, 0))
                EditorResultPage(cards) { card ->
                    Text(canvasKindName(card.type), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    val body = if (card.type in setOf(CanvasNodeType.TEXT, CanvasNodeType.STICKY, CanvasNodeType.TAG))
                        card.readableText() else canvasNodeLabel(card)
                    Text(body, style = MaterialTheme.typography.bodyLarge)
                    HorizontalDivider()
                }
            }
            null -> Unit
        }
    }
}
