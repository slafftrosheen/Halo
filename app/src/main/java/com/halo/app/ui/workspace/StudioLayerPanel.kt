package com.halo.app.ui.workspace

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.studio.*
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.screens.notebook.CanvasAnnotatedFilePreview
import com.halo.app.ui.theme.rememberReducedMotion

/** Leave room for a numbered suffix even when the source name fills the entire field. */
internal fun studioCopyName(base: String, layers: List<StudioLayer>): String {
    val names = layers.map { it.name }.toSet()
    var number = 1
    while (true) {
        val suffix = if (number == 1) "" else " $number"
        val stem = base.take(120 - suffix.length).trimEnd().dropLastWhile { it.isHighSurrogate() }
        val candidate = stem + suffix
        if (candidate !in names) return candidate
        number++
    }
}

private data class RenameTarget(val revision: Long, val layer: StudioLayer)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioLayerPanel(
    project: StudioProject, busy: Boolean, images: List<WorkspaceFile>,
    onCommand: (StudioCommand) -> Unit, onAdd: () -> Unit, onEdit: (StudioLayer) -> Unit,
    onPosition: (StudioLayer) -> Unit, onRemove: (StudioLayer) -> Unit,
    undo: () -> Unit, redo: () -> Unit, service: StudioService? = null, preview: @Composable () -> Unit,
) {
    val document = project.session.current
    val layers = document.layers
    var review by remember(project.id) { mutableStateOf<StackTarget?>(null) }
    if (service != null) review?.let { target ->
        val fresh = project.revision == target.project.revision && target.layer in layers
        StudioStackReview(service, target, fresh, busy, { review = null }) { command ->
            if (fresh && !busy) {
                review = null
                onCommand(command)
            }
        }
    }
    val canAdd = !busy && layers.size < StudioDocument.MAX_LAYERS
    var showPreview by rememberSaveable(project.id) { mutableStateOf(false) }
    var rename by remember(project.id) { mutableStateOf<RenameTarget?>(null) }
    val reduced by rememberReducedMotion()
    val list = rememberLazyListState()
    val rows = layers.asReversed()
    val activeIndex = rows.indexOfFirst { it.id == document.selectedLayerId }
    LaunchedEffect(document.selectedLayerId, activeIndex, showPreview) {
        if (activeIndex < 0) return@LaunchedEffect
        withFrameNanos { }
        val info = list.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.key == document.selectedLayerId }
        if (row == null || row.offset < info.viewportStartOffset || row.offset + row.size > info.viewportEndOffset) {
            list.scrollToItem(activeIndex)
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
        val compact = maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.4f
        val previewHeight = (maxHeight - 144.dp).coerceIn(48.dp, 104.dp)
        val editWidth = (maxWidth - 224.dp).coerceIn(48.dp, 160.dp)
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onClick = onAdd, enabled = canAdd, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                    val label = stringResource(R.string.z6_sheet_layers_add)
                    HaloIcon(R.drawable.ic_halo_studio_layer_add, if (compact) label else null, Modifier.size(22.dp))
                    Spacer(Modifier.width(6.dp))
                    if (compact) Text(uiText("Add"), Modifier.clearAndSetSemantics { })
                    else Text(label)
                }
                IconToggleButton(checked = showPreview, onCheckedChange = { showPreview = it },
                    modifier = Modifier.size(48.dp), colors = IconButtonDefaults.iconToggleButtonColors(
                        checkedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        checkedContentColor = MaterialTheme.colorScheme.onPrimaryContainer)) {
                    HaloIcon(R.drawable.ic_halo_setting_vision, uiText("Preview"), Modifier.size(22.dp))
                }
                LayerButton(R.drawable.ic_halo_action_undo, stringResource(R.string.studio_undo),
                    !busy && project.session.undo.isNotEmpty(), undo)
                LayerButton(R.drawable.ic_halo_action_redo, stringResource(R.string.studio_redo),
                    !busy && project.session.redo.isNotEmpty(), redo)
            }
            if (showPreview) Box(Modifier.heightIn(max = previewHeight)) { preview() }
            LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = list,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (layers.isEmpty()) item { Text(stringResource(R.string.zone5_no_layers), Modifier.padding(12.dp)) }
                itemsIndexed(rows, key = { _, layer -> layer.id }) { rowIndex, layer ->
                    val index = layers.lastIndex - rowIndex
                    val isSelected = layer.id == document.selectedLayerId
                    val editable = !busy && !layer.editLocked
                    val name = stringResource(R.string.studio_stack_copy_name, layer.name)
                    val duplicate = { onCommand(StudioCommand.Duplicate(layer.id, studioCopyName(name, layers))) }
                    val up = editable && document.canMoveLayer(layer, index + 1)
                    val down = editable && document.canMoveLayer(layer, index - 1)
                    val moveUp = { onCommand(StudioCommand.Move(layer.id, index + 1)) }
                    val moveDown = { onCommand(StudioCommand.Move(layer.id, index - 1)) }
                    val canDuplicate = editable && canAdd
                    val colors = MaterialTheme.colorScheme
                    var menu by remember(project.revision, busy) { mutableStateOf(false) }
                    Surface(modifier = if (reduced) Modifier else Modifier.animateItem(), shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) lerp(colors.surface, colors.primary, .11f) else colors.surface,
                        contentColor = colors.onSurface,
                        border = if (isSelected) BorderStroke(1.dp, colors.primary) else null) {
                        Column {
                            FlowRow(Modifier.fillMaxWidth().padding(start = 8.dp, top = 4.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.End) {
                                val action = stringResource(if (isSelected) R.string.studio_edit_layer else R.string.studio_select)
                                Row((if (compact) Modifier.fillMaxWidth() else Modifier.weight(1f))
                                    .heightIn(min = 56.dp).semantics { selected = isSelected }
                                    .clickable(enabled = !busy, role = Role.Button, onClickLabel = action) {
                                        if (!isSelected) onCommand(document.chooseLayer(layer.id))
                                        else if (layer.group?.locked == true) review = StackTarget(project, layer, StudioStackTool.GROUP)
                                        else onEdit(layer)
                                    }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    LayerSwatch(layer, images)
                                    Column(Modifier.weight(1f)) {
                                        Text(layer.name, style = MaterialTheme.typography.labelLarge, maxLines = 2,
                                            overflow = TextOverflow.Ellipsis)
                                        val detail = listOfNotNull(
                                            stringResource(layer.kind.studioKindLabel()),
                                            layer.group?.name,
                                            if (layer.group?.cel == layer.id) stringResource(R.string.desk_active_frame) else null,
                                            if (layer.clipTo != null) stringResource(R.string.desk_clip) else null,
                                            if (layer.perspective != null) stringResource(R.string.desk_perspective) else null,
                                            if (layer.editLocked) stringResource(R.string.studio_layer_locked_short) else null,
                                            if (!layer.inPicture) stringResource(R.string.studio_layer_hidden_short) else null,
                                            if (layer.visible && layer.opacity < 1000)
                                                stringResource(R.string.studio_stack_opacity, layer.opacity / 10) else null,
                                        )
                                        Text(detail.joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                }
                                LayerButton(if (layer.visible) R.drawable.ic_halo_vision_see else R.drawable.halo_control_eye_off,
                                    stringResource(if (layer.visible) R.string.studio_stack_hide else R.string.studio_stack_show, layer.name),
                                    enabled = editable && layer.group?.cel != layer.id) {
                                    onCommand(StudioCommand.Replace(layer.copy(visible = !layer.visible)))
                                }
                                LayerButton(if (layer.locked) R.drawable.ic_halo_action_lock else R.drawable.ic_halo_action_unlock,
                                    stringResource(if (layer.locked) R.string.studio_stack_unlock else R.string.studio_stack_lock, layer.name),
                                    enabled = !busy && layer.group?.locked != true) {
                                    onCommand(StudioCommand.Replace(layer.copy(locked = !layer.locked)))
                                }
                                Box {
                                    LayerButton(R.drawable.ic_halo_action_more, stringResource(R.string.studio_controls_more, layer.name),
                                        !busy) { menu = true }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        LayerMenuItem(R.drawable.ic_halo_office_edit_text,
                                            stringResource(R.string.studio_edit_layer), !busy && layer.group?.locked != true) { menu = false; onEdit(layer) }
                                        LayerMenuItem(R.drawable.ic_halo_action_rename,
                                            uiText("Rename"), editable) { menu = false; rename = RenameTarget(project.revision, layer) }
                                        LayerMenuItem(R.drawable.ic_halo_action_duplicate,
                                            stringResource(R.string.studio_stack_duplicate), canDuplicate) { menu = false; duplicate() }
                                        LayerMenuItem(R.drawable.halo_control_move,
                                            stringResource(R.string.studio_stack_position), editable) { menu = false; onPosition(layer) }
                                        HorizontalDivider()
                                        LayerMenuItem(R.drawable.halo_control_arrow_up,
                                            stringResource(R.string.studio_move_up), up) { menu = false; moveUp() }
                                        LayerMenuItem(R.drawable.halo_control_arrow_down,
                                            stringResource(R.string.studio_move_down), down) { menu = false; moveDown() }
                                        if (layers.size > 2) {
                                            LayerMenuItem(R.drawable.ic_halo_action_up,
                                                stringResource(R.string.studio_controls_front), editable && document.canMoveLayer(layer, layers.lastIndex)) {
                                                menu = false
                                                onCommand(StudioCommand.Move(layer.id, layers.lastIndex))
                                            }
                                            LayerMenuItem(R.drawable.ic_halo_action_down,
                                                stringResource(R.string.studio_controls_back), editable && document.canMoveLayer(layer, 0)) {
                                                menu = false
                                                onCommand(StudioCommand.Move(layer.id, 0))
                                            }
                                        }
                                        HorizontalDivider()
                                        LayerMenuItem(R.drawable.ic_halo_action_trash,
                                            stringResource(R.string.z6_sheet_delete), editable && layers.none { it.clipTo == layer.id }, destructive = true) {
                                            menu = false; onRemove(layer)
                                        }
                                    }
                                }
                            }
                            if (isSelected) {
                                HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = colors.outlineVariant)
                                FlowRow(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                                    val edit = stringResource(R.string.studio_edit_layer)
                                    if (compact) {
                                        LayerButton(R.drawable.ic_halo_office_edit_text, edit, !busy && layer.group?.locked != true) { onEdit(layer) }
                                    } else {
                                        TextButton(onClick = { onEdit(layer) }, enabled = !busy && layer.group?.locked != true,
                                            modifier = Modifier.widthIn(max = editWidth).heightIn(min = 48.dp),
                                            contentPadding = PaddingValues(horizontal = 6.dp)) {
                                            HaloIcon(R.drawable.ic_halo_office_edit_text, edit, Modifier.size(22.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(uiText("Edit"), Modifier.clearAndSetSemantics { })
                                        }
                                    }
                                    LayerButton(R.drawable.halo_control_arrow_up, stringResource(R.string.studio_move_up), up, moveUp)
                                    LayerButton(R.drawable.halo_control_arrow_down, stringResource(R.string.studio_move_down), down, moveDown)
                                    LayerButton(R.drawable.ic_halo_action_duplicate, stringResource(R.string.studio_stack_duplicate),
                                        canDuplicate, duplicate)
                                    LayerButton(R.drawable.halo_control_move, stringResource(R.string.studio_stack_position),
                                        editable) { onPosition(layer) }
                                }
                                if (service != null) StudioStackStrip(layer, !busy) { tool ->
                                    review = StackTarget(project, layer, tool)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    rename?.let { target ->
        val valid = !busy && target.revision == project.revision && target.layer in layers && !target.layer.editLocked
        StudioNameDialog(target.layer.name, { name ->
            if (valid && name != target.layer.name) onCommand(StudioCommand.Replace(target.layer.copy(name = name)))
            rename = null
        }, { rename = null }, enabled = valid, title = stringResource(R.string.studio_layer_name))
    }
}

@Composable
private fun LayerButton(@DrawableRes icon: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        HaloIcon(icon, label, Modifier.size(22.dp))
    }
}

@Composable
private fun LayerMenuItem(@DrawableRes icon: Int, label: String, enabled: Boolean,
    destructive: Boolean = false, onClick: () -> Unit) {
    val tint = if (enabled && destructive) MaterialTheme.colorScheme.error else Color.Unspecified
    DropdownMenuItem(
        text = { Text(label, color = tint) },
        leadingIcon = { HaloIcon(icon, null, Modifier.size(22.dp),
            tint = if (tint == Color.Unspecified) LocalContentColor.current else tint) },
        enabled = enabled, onClick = onClick, modifier = Modifier.heightIn(min = 48.dp),
    )
}

@Composable
private fun LayerSwatch(layer: StudioLayer, images: List<WorkspaceFile>) {
    val image = layer.source?.let { source ->
        images.firstOrNull { it.objectId.value == source.objectId && it.version == source.version }
    }
    val scheme = MaterialTheme.colorScheme
    Box(Modifier.size(36.dp).background(scheme.surfaceContainerHighest, MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center) {
        when {
            image != null -> CanvasAnnotatedFilePreview(image, "", Modifier.size(36.dp), maxDimension = 96)
            layer.kind == StudioLayerKind.IMAGE -> HaloIcon(R.drawable.ic_halo_type_image, null, Modifier.size(22.dp))
            layer.kind == StudioLayerKind.TEXT -> HaloIcon(R.drawable.ic_halo_studio_text, null, Modifier.size(22.dp))
            layer.kind == StudioLayerKind.INK -> HaloIcon(R.drawable.ic_halo_studio_brush, null, Modifier.size(22.dp))
            else -> Box(Modifier.size(24.dp).background(Color(layer.color),
                if (layer.kind == StudioLayerKind.ELLIPSE) CircleShape else MaterialTheme.shapes.extraSmall))
        }
    }
}
