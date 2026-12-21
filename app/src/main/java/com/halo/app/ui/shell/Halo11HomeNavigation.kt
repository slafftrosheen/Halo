package com.halo.app.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.search.WorkspaceSearchHit
import com.halo.app.data.search.ReceiptTotals
import com.halo.app.data.search.parseReceiptQuery
import com.halo.app.data.search.readLibraryReceiptTotals
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.everyday.organizer.PlannerCalendarPreferences
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.presence.BindShellPageActions
import com.halo.app.ui.presence.ShellPageAction
import com.halo.app.ui.presence.ShellPageOwner
import com.halo.app.ui.toolkit.ToolkitShelfRequest
import com.halo.app.ui.toolkit.HaloToolkit
import com.halo.app.ui.toolkit.HaloToolkitShelf
import com.halo.app.ui.toolkit.searchToolkit
import com.halo.app.ui.toolkit.ToolkitActionRow
import com.halo.app.ui.everyday.EverydayRoutes
import com.halo.app.ui.screens.settings.SettingsLink
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.screens.notebook.HaloLibraryKind
import com.halo.app.ui.screens.notebook.parseLibrarySearchPrompt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

internal enum class HaloHomeTab(val route: String, val title: Int, val icon: HaloGlyph) {
    TODAY("home/today", R.string.halo11_home_today, HaloGlyph.HOME),
    CHAT(Screen.Home.route, R.string.home_chat_title, HaloGlyph.CONVERSATION),
    LIBRARY("notebook", R.string.halo11_home_library, HaloGlyph.NOTE),
    TOOLS("home/tools", R.string.halo11_home_tools, HaloGlyph.TOOL),
    READS("home/reads", R.string.halo11_home_reads, HaloGlyph.READ_MODE);

    companion object {
        fun at(route: String?): HaloHomeTab? = entries.firstOrNull { it.route == route?.substringBefore('?') }
    }
}

internal fun haloDockRoot(route: String?): String = when (val page = route?.substringBefore('?')) {
    "home/today", "home/reads", "home/pages", "planner", "screen", "notifications" -> "home/today"
    "home/tools", "notebook", "canvases", "file_tools" -> "notebook"
    else -> when {
        page?.startsWith("screen/") == true -> "home/today"
        primaryNavigationRoute(page) == "devices" -> "devices"
        primaryNavigationRoute(page) == "notebook" || HaloToolkit.tool(page.orEmpty()) != null -> "notebook"
        else -> "home"
    }
}

@Composable
internal fun HaloWorkspaceHeader(route: String?, destinations: List<com.halo.app.ui.presence.HaloOrbDestination>,
    page: com.halo.app.ui.presence.ShellPageProjection?, open: (String) -> Unit) {
    var menu by remember(route) { mutableStateOf("") }
    val localFind = page?.actions?.firstOrNull { it.id in setOf("chat.find", "page.canvas.find", "page.note.find", "page.sheets.find") }
    val root = haloDockRoot(route)
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TextButton({ menu = "places" }, Modifier.heightIn(min = 48.dp)) {
                HaloIcon(HaloGlyph.OPEN_APP, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(uiText("Places"), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            DropdownMenu(expanded = menu == "places", onDismissRequest = { menu = "" }) {
                destinations.forEach { destination ->
                    DropdownMenuItem(text = { Text(when (destination.route) {
                        "home" -> stringResource(R.string.astra_assistant)
                        "notebook" -> stringResource(R.string.astra_work)
                        else -> uiText(destination.title)
                    }) },
                        onClick = { menu = ""; open(destination.route) })
                }
            }
        }
        if (root == "home/today") IconButton({ open("home/reads") }) {
            HaloIcon(HaloGlyph.READ_MODE, stringResource(R.string.halo11_home_reads))
        }
        if (root == "notebook") {
            val switch = page?.actions?.firstOrNull { it.enabled && it.id in setOf("page.notebook.view-library", "page.notebook.view-tools") }
            if (switch == null) IconButton({ open("home/tools") }) {
                HaloIcon(HaloGlyph.TOOL, stringResource(R.string.halo11_home_tools))
            } else TextButton({ page?.invoke(switch.id) }, Modifier.heightIn(min = 48.dp).widthIn(max = 132.dp)) {
                HaloIcon(switch.glyph, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(uiText(switch.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box {
            IconButton({ menu = "search" }) { HaloIcon(HaloGlyph.SEARCH, uiText("Search")) }
            DropdownMenu(expanded = menu == "search", onDismissRequest = { menu = "" }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.astra_everywhere)) },
                    onClick = { menu = ""; open("search") })
                page?.actions?.firstOrNull { it.id == "chat.saved" }?.let { saved ->
                    DropdownMenuItem(text = { Text(saved.title) }, enabled = saved.enabled,
                        onClick = { menu = ""; page?.invoke(saved.id) })
                }
                if (localFind != null) DropdownMenuItem(text = {
                    Text(stringResource(if (localFind.id == "chat.find") R.string.astra_chats else R.string.astra_document))
                }, enabled = localFind.enabled, onClick = { menu = ""; page?.invoke(localFind.id) })
            }
        }
        IconButton({ menu = "profile" }) { HaloIcon(HaloGlyph.SETTINGS, stringResource(R.string.astra_profile)) }
        DropdownMenu(expanded = menu == "profile", onDismissRequest = { menu = "" }) {
            listOf("settings" to "Settings", "voice_settings" to "Voice", "ai_settings" to "Intelligence").forEach { (target, title) ->
                DropdownMenuItem(text = { Text(uiText(title)) }, onClick = { menu = ""; open(target) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaloHomeTabs(active: HaloHomeTab, onOpen: (String) -> Unit) {
    val easy = com.halo.app.ui.theme.rememberVisualPreferences().viewMode == com.halo.app.ui.theme.HaloViewMode.EASY
    val ink = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(17.dp), color = ink.surfaceContainerLow,
        border = BorderStroke(1.dp, ink.outlineVariant)) {
        val configuration = androidx.compose.ui.platform.LocalConfiguration.current
        val fontScale = androidx.compose.ui.platform.LocalDensity.current.fontScale
        val columns = if (configuration.screenWidthDp / fontScale < 290) 3 else HaloHomeTab.entries.size
        FlowRow(Modifier.fillMaxWidth().padding(3.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp), maxItemsInEachRow = columns) {
            for (tab in HaloHomeTab.entries) {
                val selected = active == tab
                Surface(
                    onClick = { if (!selected) onOpen(tab.route) },
                    modifier = Modifier.weight(1f).heightIn(min = if (easy) 56.dp else 48.dp).semantics {
                        role = Role.Tab
                        this.selected = selected
                    },
                    color = if (selected) ink.primary.copy(alpha = .10f) else ink.surfaceContainerLow,
                    shape = RoundedCornerShape(13.dp),
                    border = if (selected) BorderStroke(1.dp, ink.primary.copy(alpha = .65f)) else null,
                ) {
                    Column(Modifier.padding(horizontal = 2.dp, vertical = 4.dp),
                        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        val tint = if (selected) ink.primary else ink.onSurfaceVariant
                        HaloIcon(tab.icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = tint)
                        Text(stringResource(tab.title), style = MaterialTheme.typography.labelLarge,
                            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            color = tint)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HaloHomeTools(onOpen: (String) -> Unit) {
    var request by remember { mutableStateOf<ToolkitShelfRequest?>(null) }
    BindShellPageActions(
        ShellPageOwner("home_tools", canonicalToolIds = listOf("halo_list_screens", "halo_open_screen")),
        listOf(
            ShellPageAction("page.tools.find", stringResource(R.string.toolkit_find_tool), HaloGlyph.SEARCH) {
                request = ToolkitShelfRequest.FIND
            },
            ShellPageAction("page.tools.edit", stringResource(R.string.directory_edit), HaloGlyph.SETTINGS) {
                request = ToolkitShelfRequest.EDIT
            },
        ),
    )
    val visual = com.halo.app.ui.theme.rememberVisualPreferences()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        HaloToolkitShelf(visual.viewMode == com.halo.app.ui.theme.HaloViewMode.EASY,
            onEdit = null, onOpen = onOpen, request = request, onRequestHandled = { request = null })
        val recent = com.halo.app.ui.screens.home.recentLibraryBlock("continue")
        com.halo.app.ui.screens.home.HaloHomeBlockDeck(listOfNotNull(recent),
            com.halo.app.ui.screens.home.rememberHaloBlockChoices("tools"), onOpen)
    }
}

internal data class LibrarySearchRow(
    val kind: HaloLibraryKind,
    val id: String,
    val title: String,
    val snippet: String?,
    val hit: WorkspaceSearchHit? = null,
    val route: String? = null,
)

internal suspend fun searchEveryLibraryKind(query: String): List<LibrarySearchRow> {
    val family = Graph.kidsPreferences.adultActionRevision()
    val sources = Graph.notebookViewModel.librarySourcesSnapshot()
    val visibility = PlannerCalendarPreferences.read(Graph.storage)
    val prompt = parseLibrarySearchPrompt(query)
    val words = prompt.terms.split(Regex("\\s+")).filter(String::isNotBlank)
    fun matches(text: String) = words.all { text.contains(it, ignoreCase = true) }
    val workspace = Graph.workspaceUseCases.searchLibrary(prompt.terms).hits
        .distinctBy { it.objectId.value to it.nodeId }.mapNotNull { hit ->
            val item = Graph.workspaceUseCases.getObject(hit.objectId.value)?.takeIf { prompt.includes(it.createdAt) } ?: return@mapNotNull null
            val kind = sources.kind(item) ?: return@mapNotNull null
            val route = if (kind == HaloLibraryKind.PLACE) "maps?placeId=${android.net.Uri.encode(hit.objectId.value)}" else null
            LibrarySearchRow(kind, "${hit.objectId.value}:${hit.nodeId}", hit.title, hit.snippet, hit, route)
        }
    val existingIds = workspace.mapNotNullTo(hashSetOf()) { it.hit?.objectId?.value }
    val aliases = Graph.notebookViewModel.libraryAliasIds(prompt.terms).asSequence().filterNot(existingIds::contains).take(20).toList()
        .mapNotNull { id ->
            val item = Graph.workspaceUseCases.getObject(id)?.takeIf { prompt.includes(it.createdAt) } ?: return@mapNotNull null
            val kind = sources.kind(item) ?: return@mapNotNull null
            val op = "library/item/$id"
            LibrarySearchRow(kind, "$id:alias", item.title, null, route = HaloDeepLinks.PREFIX + op)
        }
    val cards = sources.cards.asSequence().filter { prompt.includes(it.createdAtEpochMs) && matches(it.question) }.take(20).map { card ->
        val session = android.net.Uri.encode(card.sessionId)
        val id = android.net.Uri.encode(card.id)
        LibrarySearchRow(HaloLibraryKind.CARD, card.id, card.question, null,
            route = "notebook/study/$session?review=true&cardId=$id")
    }.toList()
    val plans = Graph.organizerRepository.records().asSequence()
        .filter { prompt.includes(it.createdAt.toEpochMilli()) && it.deletedAt == null && visibility.appearance(it.calendar).visible &&
            matches("${it.title} ${it.details} ${it.location}") }
        .take(20).map { plan ->
            LibrarySearchRow(HaloLibraryKind.PLAN, plan.id, plan.title, plan.location.takeIf(String::isNotBlank),
                route = EverydayRoutes.organizer(plan.id))
        }.toList()
    val people = sources.people.asSequence().filter { matches(it.name) }.take(20).toList().mapNotNull { person ->
        val photo = Graph.workspaceUseCases.getObject(person.photoId)?.takeIf {
            prompt.includes(it.createdAt) && Graph.workspaceUseCases.getFile(person.photoId)?.version == person.photoVersion
        } ?: return@mapNotNull null
        LibrarySearchRow(HaloLibraryKind.PERSON, person.id, person.name, photo.title,
            route = HaloDeepLinks.PREFIX + "library/item/" + android.net.Uri.encode(person.photoId))
    }
    Graph.kidsPreferences.requireAdultAction(family)
    return workspace + aliases + cards + plans + people
}

private data class SearchPanel(
    val query: String = "",
    val hits: List<LibrarySearchRow> = emptyList(),
    val loading: Boolean = false,
    val failed: Boolean = false,
    val receipts: ReceiptTotals? = null,
)

private enum class SearchArea(val label: Int) {
    ALL(R.string.find_all), LIBRARY(R.string.halo11_home_library),
    TOOLS(R.string.halo11_home_tools), SETTINGS(R.string.halo11_search_settings)
}

private val suggestedTools = listOf("scan", "planner", "translate").mapNotNull(HaloToolkit::tool)

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun HaloLibrarySearch(
    initialQuery: String,
    search: suspend (String) -> List<LibrarySearchRow>,
    onOpenHit: (WorkspaceSearchHit) -> Unit,
    onOpenRoute: (String) -> Unit,
) {
    var query by rememberSaveable(initialQuery) { mutableStateOf(initialQuery.take(200)) }
    var area by rememberSaveable(initialQuery) { mutableStateOf(SearchArea.ALL) }
    var retry by remember { mutableIntStateOf(0) }
    val normalized = query.trim()
    val includeLibrary = area == SearchArea.ALL || area == SearchArea.LIBRARY
    val latestSearch by rememberUpdatedState(search)
    val results by produceState(SearchPanel(), normalized, retry, includeLibrary) {
        if (normalized.isBlank() || !includeLibrary) {
            value = SearchPanel()
            return@produceState
        }
        try {
            Graph.appDatabase.privateLibraryDao().observeEnvelopes().distinctUntilChanged().collectLatest {
                value = SearchPanel(query = normalized, loading = true)
                delay(180)
                try {
                    val receiptQuery = parseReceiptQuery(normalized)
                    value = if (receiptQuery != null) SearchPanel(query = normalized, receipts = readLibraryReceiptTotals(receiptQuery))
                        else SearchPanel(normalized, latestSearch(normalized))
                }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { value = SearchPanel(query = normalized, failed = true) }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { value = SearchPanel(query = normalized, failed = true) }
    }
    val toolNames = HaloToolkit.tools.associateWith { stringResource(it.title) }
    val toolTasks = HaloToolkit.tools.associateWith { stringResource(it.task) }
    val tools = when {
        area != SearchArea.ALL && area != SearchArea.TOOLS -> emptyList()
        normalized.isEmpty() && area == SearchArea.ALL -> suggestedTools
        else -> searchToolkit(HaloToolkit.tools, normalized, toolNames, toolTasks)
    }
    val settings = if (area == SearchArea.SETTINGS || (area == SearchArea.ALL && normalized.isNotEmpty())) {
        val entries = searchableSettings.map { SettingResult(it, stringResource(it.title), stringResource(it.description)) }
        remember(entries, normalized) { matchingSettings(entries, normalized) }
    } else emptyList()
    val current = results.takeIf { includeLibrary && it.query == normalized }
        ?: SearchPanel(query = normalized, loading = includeLibrary && normalized.isNotEmpty())
    val excerpt = current.hits.singleOrNull()
        ?.takeIf { normalized.endsWith('?') && it.hit != null && !it.snippet.isNullOrBlank() }
    fun open(row: LibrarySearchRow) {
        if (row.route != null) onOpenRoute(row.route) else row.hit?.let(onOpenHit)
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text(stringResource(R.string.halo11_search_title), style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            HaloTextField(query, { query = it.take(200) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                kind = VoiceFieldKind.SEARCH, label = { Text(stringResource(R.string.halo11_search_hint)) },
                clearable = true)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SearchArea.entries.forEach { choice ->
                    FilterChip(area == choice, { area = choice }, label = { Text(stringResource(choice.label)) })
                }
            }
        }
        if (area == SearchArea.LIBRARY && normalized.isEmpty()) item("library-start") {
            Text(stringResource(R.string.find_library_hint), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { onOpenRoute("notebook") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(stringResource(R.string.find_open_library))
            }
        }
        if (includeLibrary && parseLibrarySearchPrompt(normalized).monthSaved != null) item {
            Text(stringResource(R.string.halo11_search_previous_month_saved), style = MaterialTheme.typography.bodySmall)
        }
        if (excerpt != null) item("library-excerpt") {
            SearchRow(stringResource(R.string.halo11_search_saved_excerpt, excerpt.title), excerpt.snippet) { open(excerpt) }
        }
        current.receipts?.let { totals ->
            item("library-receipts-summary") {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(stringResource(R.string.halo_receipt_totals), style = MaterialTheme.typography.titleMedium)
                    if (totals.receipts.isEmpty()) Text(stringResource(R.string.halo_receipt_no_totals))
                    else totals.byCurrency.forEach { (currency, amount) ->
                        val count = totals.receipts.count { it.currency == currency }
                        Text(stringResource(R.string.halo_receipt_total_amount, currency, amount.toPlainString(), count))
                    }
                    if (totals.unreadable > 0 || totals.limited) Text(stringResource(R.string.halo_receipt_limited),
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            items(totals.receipts, key = { "receipt:${it.objectId}" }) { receipt ->
                SearchRow(receipt.title, "${receipt.date} · ${receipt.currency} ${receipt.amount.toPlainString()}") {
                    onOpenRoute(HaloDeepLinks.PREFIX + "library/item/" + android.net.Uri.encode(receipt.objectId))
                }
            }
        }
        val browsing = normalized.isEmpty() && area == SearchArea.TOOLS
        val sections = when {
            tools.isEmpty() -> emptyMap()
            browsing -> tools.groupBy { it.group.label }
            normalized.isEmpty() -> mapOf(R.string.search_choose_task to tools)
            else -> mapOf(R.string.halo11_home_tools to tools)
        }
        sections.forEach { (sectionTitle, entries) ->
            item("section:$sectionTitle") {
                Text(stringResource(sectionTitle), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
            }
            items(entries, key = { "tool:${it.route}" }) { tool ->
                val task = toolTasks.getValue(tool)
                val name = toolNames.getValue(tool)
                ToolkitActionRow(tool, if (normalized.isEmpty()) task else name,
                    if (normalized.isEmpty()) name else task, enabled = true) { onOpenRoute(tool.route) }
            }
        }
        val groups = settings.groupBy { if (normalized.isEmpty()) it.setting.section.title else R.string.halo11_search_settings }
        groups.forEach { (label, rows) ->
            item("settings:$label") {
                Text(stringResource(label), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.semantics { heading() })
            }
            items(rows, key = { "setting:${it.setting.route}" }) { row ->
                SettingsLink(row.setting.glyph, row.title, row.detail, { onOpenRoute(row.setting.route) })
            }
        }
        if (current.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        if (current.failed) item {
            Text(uiText("Library search could not load."), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { retry++ }) { Text(uiText("Try again")) }
        }
        val noMatches = !current.loading && !current.failed && normalized.isNotEmpty() &&
            current.hits.isEmpty() && current.receipts == null && tools.isEmpty() && settings.isEmpty()
        if (noMatches) item {
            Text(stringResource(R.string.astra_scope, stringResource(area.label)), style = MaterialTheme.typography.labelLarge)
            Text(stringResource(when (area) {
                SearchArea.TOOLS -> R.string.toolkit_empty_search
                SearchArea.LIBRARY -> R.string.find_no_library
                SearchArea.SETTINGS -> R.string.find_no_settings
                SearchArea.ALL -> R.string.find_no_results
            }))
            if (area != SearchArea.ALL) {
                OutlinedButton(onClick = { area = SearchArea.ALL },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.find_all_areas))
                }
            }
        }
        if (noMatches && area == SearchArea.LIBRARY) item("clear-library") {
            TextButton(onClick = { query = "" }) { Text(stringResource(R.string.find_clear)) }
        }
        if ((area == SearchArea.ALL && normalized.isEmpty()) ||
            (noMatches && area in setOf(SearchArea.ALL, SearchArea.SETTINGS))) {
            item("browse-settings") {
                OutlinedButton(onClick = { area = SearchArea.SETTINGS; query = "" },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.find_browse_settings))
                }
            }
        }
        if ((area == SearchArea.ALL && normalized.isEmpty()) ||
            (noMatches && (area == SearchArea.ALL || area == SearchArea.TOOLS))) {
            item("browse-tools") {
                OutlinedButton(onClick = {
                    area = SearchArea.TOOLS
                    query = ""
                },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.search_browse_tools))
                }
            }
        }
        for ((kind, group) in current.hits.groupBy(LibrarySearchRow::kind)) {
            item("type:${kind.name}") { Text(stringResource(kind.group), style = MaterialTheme.typography.titleSmall) }
            items(group, key = { row -> "hit:${row.kind.name}:${row.id}" }) { row ->
                SearchRow(row.title, row.snippet.takeUnless { row.id == excerpt?.id }) { open(row) }
            }
        }
    }
}

@Composable
private fun SearchRow(title: String, description: String?, onOpen: () -> Unit) {
    Surface(onClick = onOpen, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!description.isNullOrBlank()) Text(description, style = MaterialTheme.typography.bodySmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
