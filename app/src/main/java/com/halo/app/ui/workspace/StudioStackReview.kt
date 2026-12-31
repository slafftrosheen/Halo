package com.halo.app.ui.workspace

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.selection.selectable
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.HaloInstrumentAction
import com.halo.app.ui.instruments.EditorStrip
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal enum class StudioStackTool(val title: Int, val icon: Int, val key: String) {
    GROUP(R.string.desk_group, R.drawable.ic_halo_studio_group, "studio.layer_group"),
    CLIP(R.string.desk_clip, R.drawable.ic_halo_studio_crop, "studio.clipping_mask"),
    CORNERS(R.string.desk_perspective, R.drawable.ic_halo_studio_transform, "studio.perspective"),
    FRAMES(R.string.desk_frames, R.drawable.halo_ic_timeline, "studio.frame_animation");

    fun active(layer: StudioLayer) = when (this) {
        GROUP -> layer.group != null
        CLIP -> layer.clipTo != null
        CORNERS -> layer.perspective != null
        FRAMES -> layer.group?.cel != null
    }

    fun available(layer: StudioLayer) = !layer.editLocked || this == GROUP && layer.group != null
}

internal fun studioLayerActions(project: StudioProject, ready: Boolean,
    open: (StackTarget) -> Unit): Map<String, HaloInstrumentAction> {
    val page = project.session.current
    val current = page.layers.find { it.id == page.selectedLayerId }
    return StudioStackTool.entries.associate { tool ->
        tool.key to HaloInstrumentAction(run = { if (current != null) open(StackTarget(project, current, tool)) },
            enabled = ready && current != null && tool.available(current),
            selected = current != null && tool.active(current),
            unavailableReason = if (!ready) R.string.action_wait else R.string.editor_studio_need_layer)
    }
}

internal data class StackTarget(val project: StudioProject, val layer: StudioLayer, val tool: StudioStackTool) {
    val document get() = project.session.current
}

@Composable
internal fun StudioStackStrip(layer: StudioLayer, ready: Boolean, launch: (StudioStackTool) -> Unit) {
    EditorStrip(Modifier.padding(horizontal = 8.dp)) {
        StudioStackTool.entries.forEach { tool ->
            FilterChip(tool.active(layer), { launch(tool) }, enabled = ready && tool.available(layer),
                leadingIcon = { HaloIcon(tool.icon, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(tool.title)) }, modifier = Modifier.heightIn(min = 48.dp))
        }
    }
}

@Composable
internal fun StudioStackReview(service: StudioService, target: StackTarget, current: Boolean,
    busy: Boolean, close: () -> Unit, commit: (StudioCommand) -> Unit) {
    val review = remember(service, target, current, busy, close, commit) {
        StackReview(service, target, current, busy, close, commit)
    }
    key(target) {
        when (target.tool) {
            StudioStackTool.GROUP -> review.group()
            StudioStackTool.CLIP -> review.clip()
            StudioStackTool.CORNERS -> review.perspective()
            StudioStackTool.FRAMES -> review.frames()
        }
    }
}

internal class StackReview(val service: StudioService, val target: StackTarget, val current: Boolean, val busy: Boolean,
    val close: () -> Unit, val commit: (StudioCommand) -> Unit) {
    val layer get() = target.layer
    val document get() = target.document
}

/** Keep the last valid image during a drag. A failed or outdated image cannot enable a write. */
@Composable
internal fun StudioLivePlate(service: StudioService, draft: StudioDocument, modifier: Modifier,
    refreshMs: Long = 75, onReady: (StudioDocument) -> Unit, onFailure: () -> Unit = {}) {
    var shown by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember(draft) { mutableStateOf(false) }
    val complete by rememberUpdatedState(onReady)
    val fail by rememberUpdatedState(onFailure)
    LaunchedEffect(service, draft) {
        if (shown != null && refreshMs > 0) delay(refreshMs)
        try {
            shown = service.previewDocument(draft)
            complete(draft)
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { shown = null; failed = true; fail() }
    }
    Box(modifier.clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center) {
        val bitmap = shown
        when {
            failed -> Text(stringResource(R.string.studio_preview_error), Modifier.padding(12.dp),
                color = MaterialTheme.colorScheme.error)
            bitmap != null -> Image(bitmap.asImageBitmap(), stringResource(R.string.desk_after), Modifier.fillMaxSize())
            else -> CircularProgressIndicator()
        }
    }
}

@Composable
internal fun StackReview.sheet(command: StudioCommand?, apply: String = stringResource(R.string.desk_review_apply),
    invalid: String? = null, header: @Composable ColumnScope.() -> Unit = {}, controls: @Composable ColumnScope.() -> Unit) {
    val proposed = remember(document, command) { command?.let { runCatching { document.apply(it) }.getOrNull() } }
    var rendered by remember(proposed) { mutableStateOf(false) }
    var original by remember { mutableStateOf(false) }
    val valid = proposed != null && proposed != document
    val canApply = valid && current && !busy && rendered && !original
    EditorReview(stringResource(target.tool.title), close, apply, enabled = canApply, busy = busy,
        onApply = { if (canApply) command?.let(commit) }) {
        if (!current) Text(stringResource(R.string.zone5_document_changed), color = MaterialTheme.colorScheme.error)
        else {
            header()
            if (valid) EditorStrip {
                FilterChip(!original, { original = false }, label = { Text(stringResource(R.string.desk_after)) })
                FilterChip(original, { original = true }, label = { Text(stringResource(R.string.desk_before)) })
            }
            if (!valid && original) LaunchedEffect(Unit) { original = false }
            StudioLivePlate(service, if (original) document else proposed ?: document, Modifier.fillMaxWidth().height(170.dp),
                onReady = { rendered = it == proposed }, onFailure = { rendered = false })
            if (invalid != null || command != null && proposed == null) {
                Text(invalid ?: stringResource(R.string.desk_not_available), color = MaterialTheme.colorScheme.error)
            }
            controls()
        }
    }
}

@Composable
private fun StackReview.clip() {
    val release = layer.clipTo != null
    val base = if (release) document.layers.find { it.id == layer.clipTo } else document.clipCandidate(layer)
    val command = remember(target) { base?.let { StudioStackEdit.Clip(layer.id, if (release) null else it.id) }
        ?.takeIf { runCatching { document.applyStack(it) }.isSuccess } }
    sheet(command, stringResource(if (release) R.string.desk_release_clip else R.string.desk_add_clip),
        invalid = if (command == null) stringResource(R.string.desk_clip_missing) else null,
        header = { Text(layer.name, style = MaterialTheme.typography.titleMedium) }) {
        if (base != null) {
            Text(stringResource(R.string.desk_clip_target, base.name), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(if (release) R.string.desk_clip_release_hint else R.string.desk_clip_hint))
        }
    }
}

internal class StudioRange(val document: StudioDocument, val layer: StudioLayer, val id: String, name: String) {
    val anchor = document.layers.indexOf(layer)
    val available = document.layers.indices.filter { index ->
        (minOf(index, anchor)..maxOf(index, anchor)).all { i ->
            document.layers[i].let { !it.editLocked && it.group == null }
        }
    }
    var end by mutableIntStateOf(available.lastOrNull { it < anchor } ?: available.firstOrNull { it > anchor } ?: anchor)
    var name by mutableStateOf(name)
    val range get() = minOf(anchor, end)..maxOf(anchor, end)
    val members get() = range.map { document.layers[it] }
    val command get() = if (range.count() < 2 || name.isBlank()) null else
        StudioStackEdit.Group(members.map { it.id }, name.trim(), id)
}

@Composable
internal fun StackReview.rememberRange(): StudioRange {
    val default = stringResource(R.string.desk_group)
    return remember(target) { StudioRange(document, layer, java.util.UUID.randomUUID().toString(),
        studioCopyName(default, document.layers.mapNotNull { item -> item.group?.let { item.copy(name = it.name) } })) }
}

@Composable
internal fun GroupNameField(selection: StudioRange) {
    OutlinedTextField(selection.name, { selection.name = it.filterNot(Char::isISOControl).take(120) },
        Modifier.fillMaxWidth(), singleLine = true, label = { Text(stringResource(R.string.desk_group_name)) })
}

@Composable
internal fun GroupPicker(selection: StudioRange) {
    GroupNameField(selection)
    Text(stringResource(R.string.desk_group_select), style = MaterialTheme.typography.bodyMedium)
    for (index in selection.available.asReversed()) {
        val item = selection.document.layers[index]
        val included = index in selection.range
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small)
            .background(if (included) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface)
            .selectable(included, role = Role.Checkbox, enabled = index != selection.anchor) { selection.end = index }
            .heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(included, null)
            Spacer(Modifier.width(10.dp))
            Text(item.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (index == selection.anchor) HaloIcon(R.drawable.ic_halo_studio_layers, stringResource(R.string.studio_select))
        }
    }
}

@Composable
internal fun PointEntry(x: String, y: String, updateX: (String) -> Unit, updateY: (String) -> Unit,
    range: IntRange, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        for ((axis, value, update) in listOf(Triple("X", x, updateX), Triple("Y", y, updateY))) {
            OutlinedTextField(value, { text ->
                if (text.length <= 5 && (text.isEmpty() || text == "-" && range.first < 0 || text.toIntOrNull() != null))
                    update(text)
            }, Modifier.weight(1f), singleLine = true, label = { Text(axis) },
                isError = value.toIntOrNull()?.let { it in range } != true,
                keyboardOptions = KeyboardOptions(keyboardType = if (range.first < 0) KeyboardType.Text else KeyboardType.Number))
        }
    }
}

private enum class GroupMode(val label: Int) {
    INFO(R.string.desk_rename_visibility), MOVE(R.string.desk_nudge), ORDER(R.string.desk_order), FREE(R.string.desk_ungroup)
}

@Composable
private fun StackReview.group() {
    val group = layer.group
    if (group == null) {
        val range = rememberRange()
        sheet(range.command, stringResource(R.string.desk_new_group),
            invalid = if (range.available.size < 2) stringResource(R.string.desk_no_range) else null,
            header = { Text(stringResource(R.string.desk_group_count, range.members.size)) }) { GroupPicker(range) }
        return
    }
    var mode by remember { mutableStateOf(GroupMode.INFO) }
    var name by remember { mutableStateOf(group.name) }
    var visible by remember { mutableStateOf(group.visible) }
    var locked by remember { mutableStateOf(group.locked) }
    var dx by remember { mutableStateOf("0") }
    var dy by remember { mutableStateOf("0") }
    var forward by remember { mutableStateOf(document.layers.last().group != group) }
    val command = when (mode) {
        GroupMode.INFO -> if (group.locked) if (locked) null else StudioStackEdit.ChangeGroup(group.id, locked = false)
            else StudioStackEdit.ChangeGroup(group.id, name.trim(), visible, locked)
        GroupMode.MOVE -> if (dx.toIntOrNull() != null && dy.toIntOrNull() != null && (dx.toInt() != 0 || dy.toInt() != 0))
            StudioStackEdit.ShiftGroup(group.id, dx.toInt(), dy.toInt()) else null
        GroupMode.ORDER -> StudioStackEdit.OrderGroup(group.id, forward)
        GroupMode.FREE -> StudioStackEdit.Ungroup(group.id)
    }
    sheet(command, if (mode == GroupMode.FREE) stringResource(R.string.desk_ungroup) else stringResource(R.string.desk_review_apply),
        header = {
            Text(group.name, style = MaterialTheme.typography.titleMedium)
            if (!group.locked) EditorStrip {
                GroupMode.entries.forEach { option ->
                    FilterChip(mode == option, { mode = option }, label = { Text(stringResource(option.label)) })
                }
            }
        }) {
        when (mode) {
            GroupMode.INFO -> {
                if (group.locked) Text(stringResource(R.string.desk_group_lock))
                else OutlinedTextField(name, { name = it.filterNot(Char::isISOControl).take(120) }, Modifier.fillMaxWidth(),
                    singleLine = true, label = { Text(stringResource(R.string.desk_group_name)) })
                EditorStrip {
                    FilterChip(visible, { visible = !visible }, enabled = !group.locked,
                        label = { Text(stringResource(R.string.studio_visible)) })
                    FilterChip(locked, { locked = !locked }, label = { Text(stringResource(R.string.studio_locked)) })
                }
            }
            GroupMode.MOVE -> {
                Text(stringResource(R.string.desk_shift_hint))
                PointEntry(dx, dy, { dx = it }, { dy = it }, -3000..3000)
            }
            GroupMode.ORDER -> EditorStrip {
                FilterChip(forward, { forward = true }, label = { Text(stringResource(R.string.studio_move_up)) })
                FilterChip(!forward, { forward = false }, label = { Text(stringResource(R.string.studio_move_down)) })
            }
            GroupMode.FREE -> Text(stringResource(R.string.desk_group_free))
        }
        HorizontalDivider()
        Text(stringResource(R.string.desk_group_count, document.members(group).size), style = MaterialTheme.typography.labelLarge)
        document.members(group).asReversed().forEach { Text(it.name, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}
