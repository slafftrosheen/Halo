package com.halo.app.ui.screens.notebook

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.CanvasNode
import com.halo.app.data.notebook.CanvasNodeType
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

private data class CanvasListLink(val targetId: String, val outgoing: Boolean, val label: String?)

internal val CanvasNode.isLinkedPosterFrame: Boolean get() = type == CanvasNodeType.FRAME && refObjectId != null

internal fun CanvasNode.canEditListText(): Boolean =
    refObjectId == null && type in setOf(CanvasNodeType.TEXT, CanvasNodeType.STICKY, CanvasNodeType.GROUP, CanvasNodeType.FRAME, CanvasNodeType.TAG)

@Composable
internal fun canvasTouchExplorationEnabled(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager }
    var enabled by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}

@Composable
internal fun CanvasBoardModeSwitch(
    list: Boolean,
    onFind: (() -> Unit)?,
    onFit: (() -> Unit)?,
    onUndo: (() -> Unit)?,
    onRedo: (() -> Unit)? = null,
    onInspect: (() -> Unit)? = null,
    onPresent: (() -> Unit)? = null,
    onNavigation: (() -> Unit)? = null,
    onSelect: (Boolean) -> Unit,
) {
    val labels = listOf(stringResource(R.string.canvas_presentation_board), stringResource(R.string.canvas_presentation_list))
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val labelWidth = with(density) {
        labels.maxOf { measurer.measure(it, style = style, softWrap = false).size.width }.toDp()
    }
    val commands = buildList {
        if (onInspect != null) add(BoardCommand(R.drawable.halo_ic_select, stringResource(R.string.editor_inspect), onInspect))
        // Preserve the two entry points while undoing. A second tap must not silently redo.
        if (onUndo != null || onRedo != null) {
            add(BoardCommand(R.drawable.ic_halo_action_undo, stringResource(R.string.canvas_find_undo), onUndo))
            add(BoardCommand(R.drawable.halo_ic_redo, uiText("Redo"), onRedo))
        }
        if (onFind != null) add(BoardCommand(R.drawable.ic_halo_action_search, stringResource(R.string.canvas_find_title), onFind))
        if (onPresent != null) add(BoardCommand(R.drawable.halo_ic_play, uiText("Present"), onPresent))
        if (onFit != null) add(BoardCommand(R.drawable.ic_halo_canvas_fit, stringResource(R.string.canvas_find_fit), onFit))
        if (onNavigation != null) add(BoardCommand(R.drawable.halo_ic_grid_view, stringResource(R.string.editor_board_tools), onNavigation))
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        // Use the current typeface, translation and accessibility settings. Prefer dropping the
        // decorative icons to wrapping a word, or to leaving half an action outside the viewport.
        val textWidth = maxOf(48.dp, labelWidth + 16.dp) * 2 + 6.dp
        val withIcons = textWidth + 48.dp
        val separate = maxWidth < textWidth + 48.dp * minOf(commands.size, 2)
        val modeWidth = if (separate) maxWidth else
            (maxWidth - 48.dp * commands.size).coerceIn(textWidth, maxOf(320.dp, withIcons))
        val modes: @Composable () -> Unit = {
            Row(Modifier.width(modeWidth).selectableGroup().background(MaterialTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(16.dp)).padding(3.dp)) {
                for (i in labels.indices) {
                    val isList = i == 1
                    val chosen = isList == list
                    val ink = if (chosen) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    Row(Modifier.weight(1f).clip(RoundedCornerShape(13.dp))
                        .then(if (chosen) Modifier.background(MaterialTheme.colorScheme.primary) else Modifier)
                        .selectable(chosen, role = Role.Tab) { onSelect(isList) }
                        .heightIn(min = 48.dp).padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically) {
                        if (modeWidth >= withIcons) {
                            HaloIcon(if (isList) R.drawable.halo_ic_list_view else R.drawable.halo_ic_canvas,
                                null, Modifier.size(18.dp), tint = ink)
                        }
                        Text(labels[i], color = ink, style = style)
                    }
                }
            }
        }
        if (separate) Column {
            modes()
            if (commands.isNotEmpty()) CanvasBoardCommands(commands, Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            modes()
            if (commands.isNotEmpty()) CanvasBoardCommands(commands, Modifier.weight(1f))
        }
    }
}

private data class BoardCommand(val icon: Int, val label: String, val invoke: (() -> Unit)?)

@Composable
private fun CanvasBoardCommands(commands: List<BoardCommand>, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val slots = (maxWidth / 48.dp).toInt().coerceAtLeast(1)
        val direct = if (commands.size <= slots) commands.size else slots - 1
        val overflow = commands.drop(direct)
        var expanded by remember(overflow.map { it.icon }) { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            for (command in commands.take(direct)) key(command.icon) {
                IconButton(onClick = { command.invoke?.invoke() }, enabled = command.invoke != null,
                    modifier = Modifier.size(48.dp)) {
                    HaloIcon(command.icon, command.label)
                }
            }
            if (overflow.isNotEmpty()) Box {
                IconButton(onClick = { expanded = true }, modifier = Modifier.size(48.dp)) {
                    HaloIcon(R.drawable.ic_halo_action_more, uiText("More"))
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    overflow.forEach { command ->
                        DropdownMenuItem(text = { Text(command.label) }, enabled = command.invoke != null,
                            leadingIcon = { HaloIcon(command.icon, null) },
                            onClick = { expanded = false; command.invoke?.invoke() })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun CanvasBoardList(
    state: CanvasEditorUiState,
    connectionNodes: Set<String>?,
    boardEditingEnabled: Boolean,
    onSelect: (String) -> Unit,
    onEdit: (CanvasNode) -> Unit,
    onCardActions: (String) -> Unit,
    onOpenSource: (String) -> Unit,
    onShowOnBoard: (String) -> Unit,
    onFollowLink: (String) -> Unit,
    appearance: CanvasAppearance = CanvasAppearance(),
    modifier: Modifier = Modifier,
    jumpTo: String? = null,
    onJumpHandled: () -> Unit = {},
    onReviewPoster: ((CanvasNode) -> Unit)? = null,
) {
    val cards = remember(state.nodes) { state.nodes.sortedWith(compareBy<CanvasNode> { it.y }.thenBy { it.x }.thenBy { it.id }) }
    val references = remember(state.references) { state.references.associateBy { it.id.value } }
    val nodes = remember(state.nodes) { state.nodes.associateBy { it.id } }
    val links = remember(state.edges, nodes) {
        buildMap<String, MutableList<CanvasListLink>> {
            state.edges.forEach { edge ->
                if (edge.fromNodeId !in nodes || edge.toNodeId !in nodes) return@forEach
                getOrPut(edge.fromNodeId) { mutableListOf() }.add(CanvasListLink(edge.toNodeId, true, edge.label))
                if (edge.fromNodeId != edge.toNodeId) {
                    getOrPut(edge.toNodeId) { mutableListOf() }.add(CanvasListLink(edge.fromNodeId, false, edge.label))
                }
            }
        }
    }
    val listState = rememberLazyListState()
    var detailsId by rememberSaveable { mutableStateOf<String?>(null) }
    val browsing = connectionNodes == null && !state.selectionMode
    val detail = detailsId?.let(nodes::get)
    LaunchedEffect(browsing, detail?.id) {
        if (!browsing || detail == null) detailsId = null
    }
    if (browsing && detail != null) {
        val connections = links[detail.id].orEmpty()
        val index = cards.indexOfFirst { it.id == detail.id }
        val readerScroll = key(detail.id) { rememberLazyListState() }
        ModalBottomSheet(onDismissRequest = { detailsId = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CanvasKindIcon(detail, appearance)
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.canvas_reader_title), Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium)
                        if (cards.size > 1) Text(stringResource(R.string.dynamic_card_position, index + 1, cards.size),
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { detailsId = null }) { Text(stringResource(R.string.canvas_find_close)) }
                }
                HorizontalDivider(Modifier.padding(top = 8.dp))
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), state = readerScroll,
                    contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        SelectionContainer {
                            Text(canvasListTitle(detail, references[detail.refObjectId]?.title), Modifier.padding(vertical = 6.dp),
                                style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    if (detail.isLinkedPosterFrame && onReviewPoster != null) item {
                        PosterFrameReviewButton(detail, canvasListTitle(detail, references[detail.refObjectId]?.title), boardEditingEnabled) {
                            detailsId = null
                            onReviewPoster(it)
                        }
                    }
                    if (connections.isNotEmpty()) item {
                        HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        Text(stringResource(R.string.canvas_reader_connections, connections.size),
                            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                    }
                    items(connections) { link ->
                        val target = nodes.getValue(link.targetId)
                        val targetTitle = canvasListTitle(target, references[target.refObjectId]?.title)
                            .lineSequence().first().take(100)
                        TextButton(onClick = {
                            detailsId = null
                            onFollowLink(target.id)
                        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(stringResource(if (link.outgoing) R.string.canvas_presentation_linked_to
                                    else R.string.canvas_presentation_linked_from, targetTitle))
                                link.label?.takeIf(String::isNotBlank)?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (cards.size > 1) IconButton(enabled = index > 0, onClick = { detailsId = cards[index - 1].id }) {
                        HaloIcon(R.drawable.halo_ic_back, uiText("Previous"))
                    }
                    Button(onClick = {
                        detailsId = null
                        onShowOnBoard(detail.id)
                    }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        HaloIcon(R.drawable.halo_ic_canvas, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.canvas_reader_show_board))
                    }
                    if (cards.size > 1) IconButton(enabled = index < cards.lastIndex, onClick = { detailsId = cards[index + 1].id }) {
                        HaloIcon(R.drawable.halo_control_chevron_right, uiText("Next"))
                    }
                }
            }
        }
    }
    val reducedMotion = com.halo.app.ui.fx.rememberHaloReducedMotion()
    val selectedId = state.selectedNodeId
    // The creation callback can select a card before Room publishes its first row.
    LaunchedEffect(selectedId, selectedId != null && nodes.containsKey(selectedId)) {
        // Deselecting a card may move the action target back to a distant
        // sibling. Keep the reader where the user is picking cards.
        if (state.selectionMode) return@LaunchedEffect
        val position = cards.indexOfFirst { it.id == selectedId }
        if (jumpTo == null && position >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.key == selectedId }) {
            listState.scrollToItem(position)
        }
    }
    LaunchedEffect(jumpTo) {
        if (jumpTo == null) return@LaunchedEffect
        val position = cards.indexOfFirst { it.id == jumpTo }
        try {
            if (position >= 0) {
                if (!reducedMotion && kotlin.math.abs(position - listState.firstVisibleItemIndex) <= 5) {
                    listState.animateScrollToItem(position)
                } else listState.scrollToItem(position)
            }
        } finally {
            onJumpHandled()
        }
    }
    LazyColumn(modifier.fillMaxWidth(), state = listState,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(cards, key = { it.id }) { node ->
            val reference = references[node.refObjectId]
            val title = canvasListTitle(node, reference?.title)
            val selectedCard = if (connectionNodes != null) node.id in connectionNodes
                else if (state.selectionMode) node.id in state.selectedNodeIds else node.id == selectedId
            Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(if (selectedCard) 2.dp else 1.dp, if (selectedCard) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant)) {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { onSelect(node.id) },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 10.dp),
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp).semantics { selected = selectedCard }) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CanvasKindIcon(node, appearance, selectedCard,
                                    node.refObjectId?.let { it in state.images || state.files[it]?.mimeType?.startsWith("image/") == true } == true)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(if (node.isLinkedPosterFrame) stringResource(R.string.poster_frame_kind) else canvasKindName(node.type), style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        links[node.id]?.let { connections ->
                                            Text(stringResource(R.string.canvas_reader_connections, connections.size),
                                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                    Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                        if (browsing) IconButton(onClick = { detailsId = node.id }, modifier = Modifier.size(48.dp)) {
                            HaloIcon(R.drawable.halo_control_chevron_right, stringResource(
                                R.string.canvas_reader_open, title.lineSequence().first().take(100)))
                        }
                    }
                    if (browsing && node.isLinkedPosterFrame && onReviewPoster != null) {
                        PosterFrameReviewButton(node, title, boardEditingEnabled, onReviewPoster)
                    }
                    if (browsing && selectedCard) {
                        HorizontalDivider(Modifier.padding(horizontal = 6.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            when {
                                node.canEditListText() -> TextButton(onClick = { onEdit(node) }, enabled = boardEditingEnabled,
                                    modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Edit")) }
                                reference != null && !node.isLinkedPosterFrame -> TextButton(onClick = { onOpenSource(node.id) },
                                    modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Open source")) }
                            }
                            TextButton(onClick = { onCardActions(node.id) }, enabled = boardEditingEnabled,
                                modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Card actions")) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun canvasKindName(type: CanvasNodeType): String = when (type) {
    CanvasNodeType.INK_SELECTION -> uiText("Ink selection")
    CanvasNodeType.COMMENT -> uiText("Comment pin")
    CanvasNodeType.STICKY -> stringResource(R.string.canvas_kind_sticky)
    else -> uiText(type.name.lowercase().replaceFirstChar { it.uppercase() })
}

@Composable
internal fun CanvasKindIcon(node: CanvasNode, appearance: CanvasAppearance, selected: Boolean = false, image: Boolean = false) {
    val icon = when (node.type) {
        CanvasNodeType.FILE, CanvasNodeType.IMAGE -> null
        CanvasNodeType.INK_SELECTION, CanvasNodeType.SKETCH -> R.drawable.halo_ic_sketch
        CanvasNodeType.GROUP -> R.drawable.halo_ic_moodboard
        CanvasNodeType.FRAME -> R.drawable.halo_ic_frame_slide
        CanvasNodeType.TAG -> R.drawable.halo_ic_tag
        CanvasNodeType.SHAPE -> R.drawable.halo_ic_shapes
        CanvasNodeType.TEXT, CanvasNodeType.STICKY, CanvasNodeType.NOTE, CanvasNodeType.COMMENT -> R.drawable.halo_ic_card
    }
    val ink = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Box(Modifier.size(38.dp).background(if (selected) MaterialTheme.colorScheme.primary else
        canvasCardColor(appearance, node, image), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
        if (selected) HaloIcon(HaloGlyph.SUCCESS, null, Modifier.size(20.dp), tint = ink)
        else if (icon != null) HaloIcon(icon, null, Modifier.size(21.dp), tint = ink)
        else HaloIcon(if (image || node.type == CanvasNodeType.IMAGE) HaloGlyph.SEE else HaloGlyph.FILE,
            null, Modifier.size(21.dp), tint = ink)
    }
}

@Composable
internal fun canvasListTitle(node: CanvasNode, reference: String?): String = (reference ?: when (node.type) {
    CanvasNodeType.SKETCH -> uiText("Sketch")
    CanvasNodeType.INK_SELECTION -> uiText("Ink selection")
    CanvasNodeType.COMMENT -> uiText("Comment pin")
    else -> node.readableText()
}).trim().ifBlank { uiText("Untitled card") }
