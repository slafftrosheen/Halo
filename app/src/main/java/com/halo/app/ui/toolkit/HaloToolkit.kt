package com.halo.app.ui.toolkit

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.icons.HaloIconBadge
import com.halo.app.ui.zone6.Zone6ButtonSheet
import com.halo.app.ui.zone6.Zone6PageApplyRow
import com.halo.app.ui.zone6.rememberZone6PageSetting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal enum class ToolkitGroup(@StringRes val label: Int) {
    MAKE(R.string.toolkit_make),
    CAPTURE(R.string.toolkit_capture),
    PLAN(R.string.toolkit_plan),
}

internal enum class ToolkitShelfRequest { FIND, EDIT }

internal enum class ToolkitWorkspace(@param:StringRes val label: Int, vararg val routes: String) {
    CAPTURE(R.string.directory_capture, "scan", "record", "album", "measure"),
    CREATE(R.string.directory_create, "studio", "canvases"),
    DOCUMENTS(R.string.directory_documents, "file_tools", "sheets", "calc"),
    PLAN(R.string.directory_plan, "planner", "maps", "focus", "winddown", "merchant_checkout"),
    LEARN(R.string.directory_learn, "study", "study?photoCoach=true", "translate"),
    MEMORY(R.string.directory_memory, "notebook/memory");
}

internal data class ToolkitTool(
    val route: String,
    @StringRes val title: Int,
    @StringRes val task: Int,
    @param:DrawableRes val symbol: Int,
    @param:StringRes val shortName: Int,
    val glyph: HaloGlyph,
    val group: ToolkitGroup,
    val tint: Color = Color.Unspecified,
    val introduced: Boolean = false,
)

internal object HaloToolkit {
    fun recentAfter(routes: List<String>, route: String) = (listOf(route) + routes).distinct().take(4)

    const val SHELF = "workspace.shelf.v8"
    const val SEEN = "workspace.new.v8"
    const val DEFAULT_SHELF = "studio|file_tools|study|canvases"

    val tools = listOf(
        ToolkitTool("studio", R.string.zone5_tool_studio, R.string.search_task_studio, R.drawable.ic_workspace_studio, R.string.directory_studio, HaloGlyph.TOOL, ToolkitGroup.MAKE, Color(0xFFC9B8FF)),
        ToolkitTool("canvases", R.string.zone5_tool_canvas, R.string.search_task_canvases, R.drawable.ic_workspace_canvases, R.string.directory_canvases, HaloGlyph.NOTE, ToolkitGroup.MAKE, Color(0xFF0CF2BA)),
        ToolkitTool("sheets", R.string.toolkit_sheets, R.string.search_task_sheets, R.drawable.ic_workspace_sheets, R.string.directory_sheets, HaloGlyph.FILE, ToolkitGroup.MAKE, Color(0xFFD8BC88), true),
        ToolkitTool("file_tools", R.string.zone5_tool_notes, R.string.search_task_files, R.drawable.ic_workspace_file_tools, R.string.directory_file_tools, HaloGlyph.NOTE, ToolkitGroup.CAPTURE, Color(0xFF8EC5FF)),
        ToolkitTool("scan", R.string.toolkit_scan, R.string.search_task_scan, R.drawable.ic_workspace_scan, R.string.directory_scan, HaloGlyph.CAMERA, ToolkitGroup.CAPTURE, Color(0xFFE5C564), true),
        ToolkitTool("record", R.string.toolkit_record, R.string.search_task_record, R.drawable.ic_workspace_record, R.string.directory_record, HaloGlyph.RECORD, ToolkitGroup.CAPTURE, Color(0xFF8DC5EB), true),
        ToolkitTool("album", R.string.toolkit_album, R.string.search_task_album, R.drawable.ic_workspace_album, R.string.directory_album, HaloGlyph.SEE, ToolkitGroup.CAPTURE, Color(0xFFF0C2BF), true),
        ToolkitTool("planner", R.string.toolkit_planner, R.string.search_task_planner, R.drawable.ic_workspace_planner, R.string.directory_planner, HaloGlyph.CALENDAR, ToolkitGroup.PLAN, Color(0xFFACBC8C), true),
        ToolkitTool("study", R.string.zone5_tool_study, R.string.search_task_study, R.drawable.ic_workspace_study, R.string.directory_study, HaloGlyph.QUESTION, ToolkitGroup.PLAN, Color(0xFFFF9EB3)),
        ToolkitTool("notebook/memory", R.string.zone5_tool_memory, R.string.search_task_memory, R.drawable.ic_workspace_memory, R.string.directory_memory, HaloGlyph.MEMORY, ToolkitGroup.PLAN),
        ToolkitTool("maps", R.string.halo11_tool_maps, R.string.search_task_maps, R.drawable.ic_workspace_maps, R.string.directory_maps, HaloGlyph.CALENDAR, ToolkitGroup.PLAN, Color(0xFF76C5B3), true),
        ToolkitTool("study?photoCoach=true", R.string.halo11_tool_coach, R.string.search_task_coach, R.drawable.ic_workspace_coach, R.string.directory_coach, HaloGlyph.QUESTION, ToolkitGroup.PLAN, Color(0xFFBDA9F6), true),
        ToolkitTool("calc", R.string.halo11_tool_calc, R.string.search_task_calc, R.drawable.ic_workspace_calc, R.string.directory_calc, HaloGlyph.TOOL, ToolkitGroup.MAKE, Color(0xFFEACC94), true),
        ToolkitTool("measure", R.string.halo11_tool_measure, R.string.search_task_measure, R.drawable.ic_workspace_measure, R.string.directory_measure, HaloGlyph.CAMERA, ToolkitGroup.CAPTURE, Color(0xFF8CB6EF), true),
        ToolkitTool("translate", R.string.halo11_translate_title, R.string.search_task_translate, R.drawable.ic_workspace_translate, R.string.directory_translate, HaloGlyph.LANGUAGE, ToolkitGroup.CAPTURE, Color(0xFF8CB6EF), true),
        ToolkitTool("focus", R.string.halo11_tool_focus, R.string.search_task_focus, R.drawable.ic_workspace_focus, R.string.directory_focus, HaloGlyph.PLAY, ToolkitGroup.PLAN, Color(0xFF76C5B3), true),
        ToolkitTool("winddown", R.string.halo_winddown_title, R.string.toolbox_sleep_task, R.drawable.ic_workspace_sleep, R.string.halo_winddown_title, HaloGlyph.PAUSE, ToolkitGroup.PLAN, Color(0xFFBDA9F6)),
        ToolkitTool("merchant_checkout", R.string.halo11_checkout_title, R.string.search_task_checkout, R.drawable.ic_workspace_checkout, R.string.directory_checkout, HaloGlyph.ACTION, ToolkitGroup.PLAN),
    )

    fun tool(route: String?): ToolkitTool? = tools.firstOrNull { it.route == route }
    fun pinned(saved: String?): List<ToolkitTool> =
        (saved ?: DEFAULT_SHELF).split('|').distinct().mapNotNull(::tool).take(4)
}

@Composable
internal fun ToolkitActionRow(tool: ToolkitTool, name: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
        ToolkitIdentity(tool)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun HaloToolkitShelf(
    easy: Boolean, onEdit: (() -> Unit)?, availableRoutes: Set<String> = HaloToolkit.tools.mapTo(hashSetOf()) { it.route },
    request: ToolkitShelfRequest? = null, onRequestHandled: () -> Unit = {}, onOpen: (String) -> Unit,
) {
    val shelf = rememberZone6PageSetting(HaloToolkit.SHELF)
    val seen = rememberZone6PageSetting(HaloToolkit.SEEN)
    val scope = rememberCoroutineScope()
    val current = HaloToolkit.pinned(shelf.value)
    val available = HaloToolkit.tools.filter { it.route in availableRoutes }
    var expected by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf<List<ToolkitTool>?>(null) }
    var search by rememberSaveable { mutableStateOf(false) }
    var selectedWorkspace by rememberSaveable { mutableStateOf<ToolkitWorkspace?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var opening by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val names = available.associateWith { stringResource(it.title) }
    val shortNames = available.associateWith { stringResource(it.shortName) }
    val descriptions = available.associateWith { stringResource(it.task) }
    val terms = available.associateWith { "${descriptions.getValue(it)} ${shortNames.getValue(it)}" }
    val witnessed = seen.value.orEmpty().split('|').toSet()

    var recents by rememberSaveable { mutableStateOf(listOf<String>()) }
    fun visit(route: String) {
        recents = HaloToolkit.recentAfter(recents, route)
        onOpen(route)
    }
    fun open(tool: ToolkitTool) {
        if (opening) return
        if (tool.introduced && tool.route !in witnessed) {
            opening = true
            scope.launch {
                try {
                    val former = seen.value
                    val visited = former.orEmpty().split('|').filter(String::isNotBlank).toSet()
                    if (tool.route !in visited) {
                        try { seen.apply(former, (visited + tool.route).joinToString("|"), "") }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { /* A seen marker does not block opening its tool. */ }
                    }
                    visit(tool.route)
                } finally { opening = false }
            }
        } else {
            visit(tool.route)
        }
    }
    fun begin() {
        expected = shelf.value
        failure = false
        draft = current
    }
    LaunchedEffect(request) {
        when (request) {
            ToolkitShelfRequest.FIND -> { search = true; query = "" }
            ToolkitShelfRequest.EDIT -> if (draft == null) begin()
            null -> return@LaunchedEffect
        }
        onRequestHandled()
    }

    ToolDirectory(available, current.filter { it in available }, easy, opening,
        onSearch = { search = true; query = "" }, onEditPins = ::begin, onEditPage = onEdit,
        onWorkspace = { selectedWorkspace = it }, onOpen = ::open)

    val orderedActions = (current.filter { it in available } + available).distinct()
    selectedWorkspace?.let { workspace ->
        Zone6ButtonSheet(stringResource(workspace.label), { selectedWorkspace = null }) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(16.dp)) {
                orderedActions.filter { it.route in workspace.routes }.forEach { tool ->
                    ToolkitActionRow(tool, names.getValue(tool), descriptions.getValue(tool), !opening) {
                        selectedWorkspace = null
                        open(tool)
                    }
                }
            }
        }
    }

    if (search) Zone6ButtonSheet(stringResource(R.string.toolkit_find_tool), { search = false }) {
        val resultsScroll = rememberScrollState()
        LaunchedEffect(query) { resultsScroll.scrollTo(0) }
        Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(resultsScroll).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HaloTextField(query, { query = it.take(80) }, singleLine = true, kind = VoiceFieldKind.SEARCH,
                modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.toolkit_find_tool)) }, readText = null,
                clearable = true)
            val matches = searchToolkit(orderedActions, query, names, terms)
            val hints = if (matches.isEmpty()) similarToolNames(orderedActions, query, shortNames) else emptyList()
            if (matches.isEmpty()) {
                Text(stringResource(if (hints.isEmpty()) R.string.toolkit_empty_search else R.string.directory_suggestions))
                hints.forEach { tool ->
                    ToolkitActionRow(tool, shortNames.getValue(tool), descriptions.getValue(tool), !opening) {
                        search = false
                        open(tool)
                    }
                }
                TextButton(onClick = { query = "" }) { Text(stringResource(R.string.find_clear)) }
            } else if (query.isBlank()) {
                Text(stringResource(R.string.directory_hint), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (matches.isNotEmpty() && query.isNotBlank()) {
                Text(stringResource(R.string.directory_count, stringResource(R.string.directory_all), matches.size),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            }
            if (query.isBlank()) {
                PinInstrumentTile(available)
                var suggestion by remember { mutableStateOf<String?>(null) }
                val suggested = matches.firstOrNull { it.route == suggestion }
                val choices = matches.filter { it != suggested }
                Row(Modifier.fillMaxWidth(),horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({
                        val unused = choices.filter { it.route !in recents && it !in current }
                        suggestion = unused.ifEmpty { choices }.randomOrNull()?.route
                    },enabled = choices.isNotEmpty()) { Text(uiText("Suggest a tool")) }
                    if (recents.isNotEmpty()) TextButton({ recents = emptyList() }) { Text(uiText("Clear recent tools")) }
                }
                if (suggested != null) {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer,shape = MaterialTheme.shapes.medium) {
                        ToolkitActionRow(suggested,shortNames.getValue(suggested),descriptions.getValue(suggested),!opening) {
                            search = false
                            open(suggested)
                        }
                    }
                }
            }
            val recent = if (query.isBlank()) recents.mapNotNull { route ->
                matches.firstOrNull { it.route == route }
            } else emptyList()
            if (recent.isNotEmpty()) {
                Text(stringResource(R.string.ob_recent), style = MaterialTheme.typography.titleSmall)
                recent.forEach { tool ->
                    ToolkitActionRow(tool, shortNames.getValue(tool), descriptions.getValue(tool), !opening) {
                        search = false
                        open(tool)
                    }
                }
                if (matches.size > recent.size) Text(stringResource(R.string.ob_all), style = MaterialTheme.typography.titleSmall)
            }
            matches.filterNot { it in recent }.forEach { tool ->
                ToolkitActionRow(tool, shortNames.getValue(tool), descriptions.getValue(tool), !opening) { search = false; open(tool) }
            }
        }
    }
    draft?.let { configuration ->
        val initial = HaloToolkit.pinned(expected)
        val visible = configuration.filter { it in available }
        var replaceWith by remember(configuration, available) { mutableStateOf<ToolkitTool?>(null) }
        val editorScroll = rememberScrollState()
        var revealPin by remember { mutableStateOf<String?>(null) }
        Zone6ButtonSheet(stringResource(R.string.toolkit_edit_shelf), { if (!busy) draft = null }) {
            Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(editorScroll).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.directory_progress, configuration.size), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
                Text(stringResource(R.string.control_pin_help), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                (visible + available.filterNot { it in configuration }).forEachIndexed { index, tool ->
                    if (index == visible.size && visible.isNotEmpty()) {
                        HorizontalDivider()
                        Text(stringResource(R.string.control_other_tools), style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() })
                    }
                    key(tool.route) {
                        val position = visible.indexOf(tool)
                        val pinned = position >= 0
                        val title = stringResource(tool.shortName)
                        val requester = remember { BringIntoViewRequester() }
                        LaunchedEffect(revealPin, position) {
                            if (pinned && revealPin == tool.route) {
                                withFrameNanos { }
                                requester.bringIntoView()
                                if (revealPin == tool.route) revealPin = null
                            }
                        }
                        ToolkitArrangementRow(tool, title, position, visible.size, enabled = !busy,
                            modifier = Modifier.bringIntoViewRequester(requester),
                            canMoveUp = position > 0, canMoveDown = pinned && position < visible.lastIndex,
                            canPin = pinned || configuration.size < 4 || visible.isNotEmpty(),
                            onPin = {
                                val latest = draft.orEmpty()
                                if (tool in latest) draft = latest - tool
                                else if (latest.size < 4) {
                                    draft = latest + tool
                                    revealPin = tool.route
                                } else replaceWith = tool
                            }, onShift = { movement ->
                                val latest = draft.orEmpty()
                                val from = latest.indexOf(tool)
                                val shown = latest.filter { it in available }
                                val other = shown.getOrNull(shown.indexOf(tool) + movement)
                                if (from >= 0 && other != null) {
                                    draft = latest.toMutableList().apply { java.util.Collections.swap(this, from, latest.indexOf(other)) }
                                    revealPin = tool.route
                                }
                            })
                    }
                }
            }
            replaceWith?.let { replacement ->
                AlertDialog(onDismissRequest = { replaceWith = null },
                    title = { Text(stringResource(R.string.toolbox_swap_title, stringResource(replacement.shortName))) },
                    text = {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            visible.forEach { old ->
                                TextButton(onClick = {
                                    if (!busy && draft == configuration && replacement in available && replacement !in configuration) {
                                        draft = configuration.map { if (it == old) replacement else it }
                                        revealPin = replacement.route
                                    }
                                    replaceWith = null
                                }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                                    ToolkitIdentity(old)
                                    Spacer(Modifier.width(10.dp))
                                    Text(stringResource(old.shortName), Modifier.weight(1f))
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton({ replaceWith = null }) { Text(stringResource(android.R.string.cancel)) } })
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).heightIn(max = 132.dp).verticalScroll(rememberScrollState())) {
                HorizontalDivider()
                Zone6PageApplyRow(configuration != initial, busy, failure, shelf.previous != null,
                    onUndo = { draft = initial; failure = false; scope.launch { editorScroll.scrollTo(0) } },
                    onRestore = { draft = HaloToolkit.pinned(shelf.previous); failure = false; scope.launch { editorScroll.scrollTo(0) } },
                    onApply = {
                        busy = true
                        scope.launch {
                            try {
                                failure = !shelf.apply(expected, configuration.joinToString("|") { it.route }, HaloToolkit.DEFAULT_SHELF)
                                if (!failure) draft = null
                            } finally { busy = false }
                        }
                    })
            }
        }
    }
}

@Composable
internal fun ToolkitIdentity(tool: ToolkitTool) {
    HaloIconBadge(tool.symbol, 36.dp, tool.tint)
}

@Composable
private fun ToolkitArrangementRow(
    tool: ToolkitTool, title: String, position: Int, count: Int, enabled: Boolean, modifier: Modifier,
    canMoveUp: Boolean, canMoveDown: Boolean,
    canPin: Boolean, onPin: () -> Unit, onShift: (Int) -> Unit,
) {
    val pinned = position >= 0
    val shift by rememberUpdatedState(onShift)
    var rowDistance by remember { mutableFloatStateOf(1f) }
    val drag = if (pinned && enabled) Modifier.pointerInput(rowDistance) {
        var offset = 0f
        detectDragGesturesAfterLongPress(onDragStart = { offset = 0f }) { change, delta ->
            change.consume()
            offset += delta.y
            if (offset >= rowDistance) {
                shift(1)
                offset -= rowDistance
            } else if (offset <= -rowDistance) {
                shift(-1)
                offset += rowDistance
            }
        }
    } else Modifier
    val moveUp = stringResource(R.string.directory_up, title)
    val moveDown = stringResource(R.string.directory_down, title)
    val actionLabel = stringResource(if (pinned) R.string.toolkit_unpin else R.string.toolkit_pin, title)
    BoxWithConstraints(modifier.fillMaxWidth().onSizeChanged { rowDistance = it.height.coerceAtLeast(1).toFloat() }) {
        val stack = pinned && maxWidth < 204.dp + 100.dp * LocalDensity.current.fontScale
        val controls: @Composable () -> Unit = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (pinned) {
                    IconButton(onClick = { onShift(-1) }, enabled = enabled && canMoveUp, modifier = Modifier.size(48.dp)) {
                        HaloIcon(R.drawable.halo_control_arrow_up, moveUp, Modifier.size(22.dp))
                    }
                    IconButton(onClick = { onShift(1) }, enabled = enabled && canMoveDown, modifier = Modifier.size(48.dp)) {
                        HaloIcon(R.drawable.halo_control_arrow_down, moveDown, Modifier.size(22.dp))
                    }
                }
                FilledTonalIconButton(onClick = onPin, enabled = enabled && canPin, modifier = Modifier.size(48.dp)) {
                    HaloIcon(if (pinned) R.drawable.halo_control_minus else R.drawable.halo_ic_add,
                        actionLabel, Modifier.size(22.dp))
                }
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ToolkitIdentity(tool)
                Column(Modifier.weight(1f).then(drag)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    if (pinned) Text(stringResource(R.string.control_pin_position, position + 1, count),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
                if (!stack) controls()
            }
            if (stack) Box(Modifier.align(Alignment.End)) { controls() }
        }
    }
}
