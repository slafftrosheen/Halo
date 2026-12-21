package com.halo.app.ui.toolkit

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.icons.HaloIconBadge
import com.halo.app.ui.theme.HaloLookMotion
import com.halo.app.ui.theme.rememberReducedMotion
import com.halo.app.ui.theme.rememberVisualPreferences
import com.halo.app.ui.zone6.editZone6PageOnHold

@Composable
internal fun ToolSymbol(tool: ToolkitTool, modifier: Modifier, tint: Color = LocalContentColor.current) {
    HaloIcon(tool.symbol, contentDescription = null, modifier = modifier, tint = tint)
}

private val ToolkitWorkspace.symbol: Int
    get() = when (this) {
        ToolkitWorkspace.CAPTURE -> R.drawable.ic_workspace_scan
        ToolkitWorkspace.CREATE -> R.drawable.ic_workspace_studio
        ToolkitWorkspace.DOCUMENTS -> R.drawable.halo_ic_collections
        ToolkitWorkspace.PLAN -> R.drawable.ic_workspace_planner
        ToolkitWorkspace.LEARN -> R.drawable.ic_workspace_study
        ToolkitWorkspace.MEMORY -> R.drawable.ic_workspace_memory
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ToolDirectory(
    available: List<ToolkitTool>, pinned: List<ToolkitTool>, easy: Boolean, opening: Boolean,
    onSearch: () -> Unit, onEditPins: () -> Unit, onEditPage: (() -> Unit)?,
    onWorkspace: (ToolkitWorkspace) -> Unit, onOpen: (ToolkitTool) -> Unit,
) {
    var showAll by rememberSaveable { mutableStateOf(false) }
    var category by rememberSaveable { mutableStateOf<ToolkitWorkspace?>(null) }
    var choosing by remember { mutableStateOf(false) }
    val reduced by rememberReducedMotion()
    val motion = rememberVisualPreferences().motionLevel
    val colors = MaterialTheme.colorScheme
    val groups = ToolkitWorkspace.entries.mapNotNull { group ->
        val actions = available.filter { it.route in group.routes }
        if (actions.isEmpty()) null else group to actions
    }
    val selected = category?.takeIf { active -> groups.any { it.first == active } }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(onClick = onSearch, shape = MaterialTheme.shapes.extraLarge,
            color = colors.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(22.dp), tint = colors.primary)
                Text(stringResource(R.string.toolkit_find_tool), style = MaterialTheme.typography.bodyLarge)
            }
        }
        FlowRow(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !showAll, onClick = { showAll = false; category = null },
                leadingIcon = { HaloIcon(R.drawable.halo_ic_grid_view, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(R.string.directory_groups)) })
            FilterChip(selected = showAll, onClick = { showAll = true },
                leadingIcon = { HaloIcon(R.drawable.halo_ic_list_view, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(R.string.directory_all)) })
        }
        if (showAll && groups.size > 1) {
            Box {
                OutlinedButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    val label = selected?.let { stringResource(it.label) } ?: stringResource(R.string.directory_categories)
                    val count = if (selected == null) available.size else available.count { it.route in selected.routes }
                    Text(stringResource(R.string.directory_count, label, count), Modifier.weight(1f))
                    HaloIcon(if (choosing) R.drawable.ic_halo_action_up else R.drawable.halo_ic_chevron_down, null)
                }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.directory_categories)) },
                        trailingIcon = { if (selected == null) HaloIcon(R.drawable.halo_ic_check, null, tint = colors.primary) },
                        onClick = { category = null; choosing = false })
                    groups.forEach { (group, actions) ->
                        DropdownMenuItem(
                            leadingIcon = { HaloIcon(group.symbol, null, Modifier.size(22.dp), colors.primary) },
                            text = { Text(stringResource(R.string.directory_count, stringResource(group.label), actions.size)) },
                            trailingIcon = { if (selected == group) HaloIcon(R.drawable.halo_ic_check, null, tint = colors.primary) },
                            onClick = { category = group; choosing = false })
                    }
                }
            }
        }
        if (!showAll) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    Text(stringResource(R.string.directory_pinned), style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }.then(onEditPage?.let { Modifier.editZone6PageOnHold(it) } ?: Modifier))
                }
                TextButton(onClick = onEditPins, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.directory_edit))
                }
            }
            if (pinned.isEmpty()) {
                OutlinedButton(onClick = onEditPins, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.toolkit_shelf_empty))
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val scaledWidth = maxWidth.value / LocalDensity.current.fontScale.coerceAtLeast(1f)
                    val columns = when {
                        scaledWidth >= 620 && !easy -> 4
                        scaledWidth >= 282 -> 2
                        else -> 1
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pinned.chunked(columns).forEach { line ->
                            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                line.forEach { tool ->
                                    key(tool.route) {
                                        PinnedTool(tool, easy, !opening, reduced || motion == HaloLookMotion.STILL,
                                            Modifier.weight(1f).fillMaxHeight()) { onOpen(tool) }
                                    }
                                }
                                if (line.size < columns && pinned.size > columns) {
                                    Spacer(Modifier.weight((columns - line.size).toFloat()))
                                }
                            }
                        }
                    }
                }
            }
        }
        groups.filter { !showAll || selected == null || it.first == selected }.forEach { (group, actions) ->
            val label = stringResource(group.label)
            if (showAll) {
                if (selected == null) Text(label, style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 6.dp).semantics { heading() })
                actions.forEach { tool ->
                    ToolkitActionRow(tool, stringResource(tool.shortName), stringResource(tool.task), !opening) {
                        onOpen(tool)
                    }
                }
            } else {
                val summary = if (actions.size == 1) stringResource(actions.first().task)
                    else actions.map { stringResource(it.shortName) }.joinToString(" · ")
                Surface(onClick = { actions.singleOrNull()?.let(onOpen) ?: onWorkspace(group) },
                    enabled = !opening, shape = MaterialTheme.shapes.large,
                    color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HaloIconBadge(group.symbol, 42.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(label, style = MaterialTheme.typography.titleSmall)
                            Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                        HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(20.dp),
                            tint = colors.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PinnedTool(tool: ToolkitTool, easy: Boolean, enabled: Boolean, still: Boolean,
    modifier: Modifier, open: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && !still) .97f else 1f,
        animationSpec = if (still) snap() else tween(115), label = "tool press")
    val colors = MaterialTheme.colorScheme
    val accent = tool.tint.takeIf { it != Color.Unspecified } ?: colors.primary
    Surface(onClick = open, enabled = enabled, interactionSource = source, shape = MaterialTheme.shapes.large,
        color = lerp(colors.surfaceContainerLow, accent, .16f), contentColor = colors.onSurface,
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
        Column(Modifier.heightIn(min = if (easy) 118.dp else 100.dp).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                HaloIconBadge(tool.symbol, if (easy) 42.dp else 34.dp, accent)
                HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(18.dp), colors.onSurfaceVariant)
            }
            Text(stringResource(tool.shortName), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(tool.task), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
    }
}
