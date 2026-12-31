package com.halo.app.ui.workspace

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.EditorReview
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Relative to a pinned project revision. Slider and seek changes never consume history.
 * Saving replays the exact commands, including generated IDs, through one project undo step. */
private data class FramePlan(val page: StudioDocument, val commands: List<StudioCommand>, val focus: String)

private class FrameHistory(private val initial: FramePlan) {
    private val steps = mutableStateListOf(initial)
    private var cursor by mutableIntStateOf(0)
    var selected by mutableStateOf(initial.focus)
    var failed by mutableStateOf(false)
    val current get() = steps[cursor]
    val canUndo get() = cursor > 0
    val canRedo get() = cursor < steps.lastIndex
    val canEdit get() = current.commands.size < 62
    fun seek(to: Int) {
        if (to !in steps.indices) return
        cursor = to
        selected = current.focus
        failed = false
    }
    fun undo() = seek(cursor - 1)
    fun redo() = seek(cursor + 1)

    fun edit(action: StudioCommand, group: StudioGroup?, fps: Int, onion: Int) {
        if (!canEdit) return
        val additions = buildList {
            if (group != null && group.cel == null) add(StudioStackEdit.Frames(group.id, selected, onion, fps))
            add(action)
        }
        val step = try {
            val page = current.page.apply(StudioCommand.Batch(additions))
            val focus = (action as? StudioStackEdit.AddFrame)?.resultId ?: selected
            FramePlan(page, current.commands + additions, focus)
        } catch (_: IllegalArgumentException) { failed = true; return }
        steps[cursor] = current.copy(focus = selected)
        while (canRedo) steps.removeAt(steps.lastIndex)
        steps.add(step)
        seek(steps.lastIndex)
    }
}

private class FrameFilm {
    val images = mutableStateMapOf<String, Bitmap>()
    var failed by mutableStateOf(false)
}

@Composable
private fun StackReview.film(sequence: List<StudioLayer>, page: StudioDocument, group: StudioGroup?,
    position: Int): FrameFilm {
    // Relabeling, timing or reordering can reuse the same pixels. These previews have no onion skin.
    val pages = remember(sequence, page, group) {
        if (group == null) emptyMap() else sequence.associate { frame ->
            val still = page.frameView(group, frame.id)
            frame.id to still.copy(layers = still.layers.map {
                if (it.id == frame.id) it.copy(frameTicks = 1) else it
            })
        }
    }
    val film = remember(service, pages, current) { FrameFilm() }
    LaunchedEffect(film) {
        if (!current || pages.isEmpty()) return@LaunchedEffect
        delay(120)
        val frames = pages.entries.toList()
        try {
            service.previewFrames(frames.map { it.value }, position) { i, image ->
                film.images[frames[i].key] = image
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { film.failed = true }
    }
    return film
}

@Composable
internal fun StackReview.frames() {
    val original = layer.group
    val pick = rememberRange()
    var fromRange by remember { mutableStateOf(false) }
    val grouping = if (original == null && fromRange) pick.command else null
    val seed = remember(document, grouping, fromRange) {
        val page = grouping?.let { runCatching { document.apply(it) }.getOrNull() }
        FramePlan(page ?: document, if (page == null) emptyList() else listOfNotNull(grouping), original?.cel ?: layer.id)
    }
    val history = remember(seed) { FrameHistory(seed) }
    val plan = history.current
    val base = plan.page
    val group = base.layers.first { it.id == layer.id }.group
    val members = if (group == null) emptyList() else base.members(group)
    val usable = group != null && group.visible && !group.locked && members.none { it.clipTo != null }
    val items = if (usable) members.filter { it.visible && it.opacity > 0 } else emptyList()
    val position = items.indexOfFirst { it.id == history.selected }.coerceAtLeast(0)
    val explicit = items.getOrNull(position)
    val single = original == null && !fromRange && group == null
    var playing by remember(history) { mutableStateOf(false) }
    var stop by remember(history) { mutableStateOf(false) }
    var fps by remember { mutableIntStateOf(original?.fps ?: 6) }
    var opacity by remember { mutableIntStateOf(original?.onion ?: 220) }
    val enabled = items.size > 1
    val choice = group?.takeIf { enabled || stop }?.let {
        StudioStackEdit.Frames(it.id, if (stop) null else explicit?.id, opacity, fps)
    }
    val proposed = remember(base, choice, playing) {
        if (playing) null else choice?.let { runCatching { base.apply(it) }.getOrNull() }
    }
    val picture = remember(base, group, explicit, opacity, stop, proposed, playing) {
        if (stop) proposed ?: document
        else if (!playing && explicit != null && group != null) base.frameView(group, explicit.id, opacity)
        else base
    }
    val film = film(if (stop) emptyList() else items, base, group, position)
    val ready = enabled && film.images.size == items.size
    var rendered by remember(picture, playing) { mutableStateOf(false) }
    FramePlayback(items.map { it.frameTicks }, fps, position, playing, ready && current && !busy,
        pause = { playing = false }, move = { items.getOrNull(it)?.let { frame -> history.selected = frame.id } })
    val canApply = !busy && current && !playing && choice != null && proposed != null && proposed != document &&
        rendered && (stop || ready)
    val confirm = when {
        stop -> R.string.desk_stop_frames
        original?.cel == null -> R.string.desk_enable_frames
        history.canUndo -> R.string.desk_save_sequence
        else -> R.string.desk_apply_frame
    }
    EditorReview(stringResource(R.string.desk_frames), close, stringResource(confirm), enabled = canApply,
        busy = busy, onApply = {
            if (canApply && choice != null) commit(StudioCommand.Batch(plan.commands + choice))
        }) {
        if (!current) Text(stringResource(R.string.zone5_document_changed), color = MaterialTheme.colorScheme.error)
        else {
            if (original?.cel != null) FrameActions {
                FilterChip(!stop, { stop = false }, label = { Text(stringResource(R.string.desk_frames)) })
                FilterChip(stop, { playing = false; stop = true },
                    label = { Text(stringResource(R.string.desk_stop_frames)) })
            }
            if (original == null && !history.canUndo && !playing && pick.available.size > 1) FrameActions {
                FilterChip(!fromRange, { fromRange = false }, label = { Text(stringResource(R.string.desk_one_layer)) })
                FilterChip(fromRange, { fromRange = true }, label = { Text(stringResource(R.string.desk_layer_range)) })
            }
            val plate = Modifier.fillMaxWidth().height(192.dp)
            val actual = film.images[explicit?.id ?: ""]
            if (playing && actual != null) {
                Image(actual.asImageBitmap(), null, plate.clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh))
            } else StudioLivePlate(service, picture, plate, refreshMs = 45,
                onReady = { rendered = it == picture }, onFailure = { rendered = false; playing = false })
            if (stop) Text(stringResource(R.string.desk_group_free))
            else {
                if (!single && explicit != null) {
                    FrameStrip(items, position, film, fps, playing, ready, { playing = !playing }) { at ->
                        playing = false
                        history.selected = items[at].id
                    }
                    if (film.failed) Text(stringResource(R.string.studio_preview_error), color = MaterialTheme.colorScheme.error)
                    else if (!ready && enabled) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                if (!playing && (single || explicit != null)) {
                    if (single) {
                        Text(stringResource(R.string.desk_new_series), style = MaterialTheme.typography.bodyMedium)
                        GroupNameField(pick)
                    }
                    FrameTools(history, explicit ?: layer, group, pick.name.trim(), items, position, fps, opacity, !busy)
                }
                if (enabled) {
                    FrameRate(fps, opacity, !playing && !busy, { fps = it }, { opacity = it })
                    Text(stringResource(R.string.desk_frame_help), style = MaterialTheme.typography.bodyMedium)
                } else if (!single) Text(stringResource(R.string.desk_need_frames), color = MaterialTheme.colorScheme.error)
                if (fromRange && !playing && !history.canUndo) GroupPicker(pick)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FrameActions(content: @Composable () -> Unit) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

@Composable
private fun FrameTools(history: FrameHistory, frame: StudioLayer, group: StudioGroup?, seriesName: String,
    items: List<StudioLayer>, index: Int, fps: Int, onion: Int, ready: Boolean) {
    val page = history.current.page
    val enabled = ready && !frame.editLocked && history.canEdit
    val free = page.layers.size < StudioDocument.MAX_LAYERS
    val canSeed = frame.visible && frame.opacity > 0 && frame.clipTo == null && page.layers.none { it.clipTo == frame.id }
    val add = enabled && free && canSeed && (group != null || seriesName.isNotBlank())
    val frameName = stringResource(R.string.desk_frame_name, items.size.coerceAtLeast(1) + 1)
    fun insert(duplicate: Boolean) {
        val name = if (duplicate) studioCopyName(frame.name, page.layers)
            else if (page.layers.none { it.name == frameName }) frameName else studioCopyName(frameName, page.layers)
        history.edit(StudioStackEdit.AddFrame(frame.id, name, duplicate, seriesName.takeIf { group == null }), group, fps, onion)
    }
    fun hold(delta: Int) = history.edit(StudioStackEdit.Exposure(frame.id, frame.frameTicks + delta), group, fps, onion)
    if (group != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.desk_hold, frame.frameTicks, frame.frameTicks * 1000 / fps),
                Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            IconButton({ hold(-1) }, enabled = enabled && frame.frameTicks > 1, modifier = Modifier.size(48.dp)) {
                val description = stringResource(R.string.desk_shorter)
                Text("−", Modifier.clearAndSetSemantics { contentDescription = description },
                    style = MaterialTheme.typography.titleLarge)
            }
            IconButton({ hold(1) }, enabled = enabled && frame.frameTicks < 48, modifier = Modifier.size(48.dp)) {
                val description = stringResource(R.string.desk_longer)
                Text("+", Modifier.clearAndSetSemantics { contentDescription = description },
                    style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    FrameActions {
        FilledTonalButton({ insert(false) }, enabled = add, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.desk_blank_frame))
        }
        OutlinedButton({ insert(true) }, enabled = add, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.desk_duplicate))
        }
    }
    if (group != null || history.canRedo) FrameActions {
        IconButton(history::undo, enabled = ready && history.canUndo, modifier = Modifier.size(48.dp)) {
            HaloIcon(R.drawable.halo_ic_undo, uiText("Undo"))
        }
        IconButton(history::redo, enabled = ready && history.canRedo, modifier = Modifier.size(48.dp)) {
            HaloIcon(R.drawable.halo_ic_redo, uiText("Redo"))
        }
        for (delta in listOf(-1, 1)) {
            val neighbor = page.layers.indexOfFirst { it.id == items.getOrNull(index + delta)?.id }
            TextButton({ history.edit(StudioCommand.Move(frame.id, neighbor), group, fps, onion) },
                enabled = enabled && page.canMoveLayer(frame, neighbor), modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(if (delta < 0) R.string.desk_earlier else R.string.desk_later))
            }
        }
    }
    val hint = when {
        history.failed -> R.string.desk_frame_failed
        !history.canEdit -> R.string.desk_save_first
        !free -> R.string.desk_no_room
        !canSeed -> R.string.desk_seed_error
        else -> null
    }
    if (hint != null) Text(stringResource(hint), color = if (history.failed) MaterialTheme.colorScheme.error
        else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun FrameRate(fps: Int, opacity: Int, enabled: Boolean, speed: (Int) -> Unit, onion: (Int) -> Unit) {
    val rate = stringResource(R.string.desk_fps, fps)
    val ghosts = stringResource(R.string.desk_onion, opacity / 10)
    Text(rate, style = MaterialTheme.typography.labelLarge)
    Slider(fps.toFloat(), { speed(it.roundToInt()) }, enabled = enabled, valueRange = 1f..24f, steps = 22,
        modifier = Modifier.semantics { contentDescription = rate })
    Text(ghosts, style = MaterialTheme.typography.labelLarge)
    Slider(opacity.toFloat(), { onion(it.roundToInt()) }, enabled = enabled, valueRange = 0f..800f,
        modifier = Modifier.semantics { contentDescription = ghosts })
}

@Composable
private fun FrameStrip(items: List<StudioLayer>, index: Int, film: FrameFilm, fps: Int, playing: Boolean, ready: Boolean,
    toggle: () -> Unit, select: (Int) -> Unit) {
    val scroll = rememberLazyListState()
    LaunchedEffect(index, items.size) {
        val layout = scroll.layoutInfo
        if (layout.visibleItemsInfo.none { it.index == index && it.offset >= layout.viewportStartOffset &&
                it.offset + it.size <= layout.viewportEndOffset }) scroll.scrollToItem(index)
    }
    val current = items[index]
    val duration = items.sumOf { it.frameTicks } * 1000 / fps
    val heading: @Composable () -> Unit = {
        Text(stringResource(R.string.desk_step, index + 1, items.size), style = MaterialTheme.typography.labelMedium)
        Text(current.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.desk_run_time, duration), style = MaterialTheme.typography.labelSmall)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val split = maxWidth < 144.dp + 116.dp * LocalDensity.current.fontScale
        Column {
            if (split) heading()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledIconButton(onClick = toggle, enabled = ready, modifier = Modifier.size(48.dp)) {
                    HaloIcon(if (playing) R.drawable.halo_ic_pause else R.drawable.halo_ic_play,
                        stringResource(if (playing) R.string.desk_pause else R.string.desk_play))
                }
                if (split) Spacer(Modifier.weight(1f))
                else Column(Modifier.weight(1f).padding(horizontal = 8.dp)) { heading() }
                IconButton(onClick = { select((index + items.size - 1) % items.size) }, enabled = items.size > 1,
                    modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_control_arrow_down, stringResource(R.string.desk_prev_frame))
                }
                IconButton(onClick = { select((index + 1) % items.size) }, enabled = items.size > 1, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.halo_control_arrow_up, stringResource(R.string.desk_next_frame))
                }
            }
        }
    }
    LazyRow(Modifier.fillMaxWidth(), state = scroll, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        itemsIndexed(items, key = { _, frame -> frame.id }) { i, frame ->
            val label = stringResource(R.string.desk_step, i + 1, items.size) + " · " + frame.name + " · " +
                stringResource(R.string.desk_hold, frame.frameTicks, frame.frameTicks * 1000 / fps)
            val colors = MaterialTheme.colorScheme
            Surface(selected = i == index, onClick = { select(i) }, shape = MaterialTheme.shapes.small,
                modifier = Modifier.widthIn(min = 74.dp).semantics { contentDescription = label },
                color = if (i == index) colors.secondaryContainer else colors.surfaceContainerHigh,
                border = BorderStroke(if (i == index) 2.dp else 1.dp, if (i == index) colors.primary else colors.outlineVariant)) {
                Column(Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val picture = film.images[frame.id]
                    if (picture == null) Spacer(Modifier.size(62.dp, 44.dp))
                    else Image(picture.asImageBitmap(), null, Modifier.size(62.dp, 44.dp))
                    Text(if (frame.frameTicks == 1) (i + 1).toString() else "${i + 1} ×${frame.frameTicks}",
                        Modifier.clearAndSetSemantics { }, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** Measure elapsed display time instead of accumulating integer-millisecond delays per frame. */
@Composable
private fun FramePlayback(holds: List<Int>, fps: Int, index: Int, playing: Boolean, enabled: Boolean,
    pause: () -> Unit, move: (Int) -> Unit) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val pauseNow by rememberUpdatedState(pause)
    val advance by rememberUpdatedState(move)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) pauseNow() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(playing, enabled, holds, fps) {
        if (!enabled || holds.size < 2) pauseNow()
        else if (playing) {
            val offset = holds.take(index).sum()
            val total = holds.sum()
            val start = withFrameNanos { it }
            while (true) {
                val elapsed = withFrameNanos { it } - start
                var tick = ((offset + elapsed * fps / 1_000_000_000L) % total).toInt()
                val next = holds.indexOfFirst { tick -= it; tick < 0 }
                advance(next.coerceAtLeast(0))
            }
        }
    }
}

/** The same control in file review, the output inspector and a chat file card. */
@Composable
internal fun StudioLoopPlayer(movie: StudioMovie, label: String, enabled: Boolean = true) {
    var playing by remember(movie) { mutableStateOf(false) }
    var index by remember(movie) { mutableIntStateOf(0) }
    FramePlayback(movie.holds, movie.fps, index, playing, enabled, { playing = false }, { index = it })
    val count = movie.slides.size
    val current = stringResource(R.string.desk_step, index + 1, count)
    val hold = movie.holds[index]
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Image(movie.slides[index].asImageBitmap(), label,
            Modifier.fillMaxWidth().height(210.dp).clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            FilledIconButton({ playing = !playing }, enabled = enabled, modifier = Modifier.size(48.dp)) {
                HaloIcon(if (playing) R.drawable.halo_ic_pause else R.drawable.halo_ic_play,
                    stringResource(if (playing) R.string.desk_pause else R.string.desk_play))
            }
            Slider(index.toFloat(), { playing = false; index = it.roundToInt().coerceIn(0, count - 1) },
                Modifier.weight(1f).padding(horizontal = 8.dp).semantics { stateDescription = current },
                enabled = enabled, valueRange = 0f..(count - 1).toFloat(), steps = count - 2)
        }
        Text(listOf(current, stringResource(R.string.desk_hold, hold, hold * 1000 / movie.fps),
            stringResource(R.string.desk_run_time, movie.durationMs)).joinToString("  ·  "),
            style = MaterialTheme.typography.labelMedium)
    }
}
