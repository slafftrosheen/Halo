package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.verticalScroll

import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.zone5.*
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalFocusManager
import com.halo.app.language.uiText

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import com.halo.app.ui.design.HaloFocusAction
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.Alignment
import com.halo.app.ui.fx.HaloFxAnimation
import com.halo.app.ui.fx.HaloFxMoment
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.data.memory.MemoryCandidate
import com.halo.app.data.memory.MemoryScope
import com.halo.app.data.memory.MemoryKind
import com.halo.app.data.memory.MemoryRecord
import com.halo.app.ui.workspace.*
import com.halo.runtime.cognition.memory.MemoryConflictKind
import com.halo.runtime.cognition.memory.MemoryLimits
import com.halo.app.ui.zone6.Choose
import com.halo.app.ui.zone6.rememberZone6PageSetting
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MemoryHubScreen(viewModel: MemoryHubViewModel, notebook: NotebookViewModel, onBack: () -> Unit,
    onOpenMemory: (String) -> Unit, onSettings: () -> Unit, initialSection: String = "Memories",
    initialCandidate: MemoryCandidate? = null) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val pendingRows by viewModel.pending.collectAsStateWithLifecycle()
    val pending = remember(pendingRows) { pendingRows.mapNotNull { it.reviewableSuggestion() } }
    val episodes by viewModel.episodes.collectAsStateWithLifecycle()
    val pendingStatus by viewModel.pendingStatus.collectAsStateWithLifecycle()
    val episodeStatus by viewModel.episodeStatus.collectAsStateWithLifecycle()
    val useMemory by viewModel.memoryUse.collectAsStateWithLifecycle()
    val review by viewModel.review.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val scopes by viewModel.scopeChoices.collectAsStateWithLifecycle()
    val savedRevision by viewModel.savedRevision.collectAsStateWithLifecycle()
    var lastObservedSave by remember { mutableLongStateOf(savedRevision) }
    var showRemember by remember { mutableStateOf(false) }
    LaunchedEffect(savedRevision) {
        // A restored / recomposed screen never celebrates an old write.
        val newWrite = savedRevision > lastObservedSave
        lastObservedSave = savedRevision
        if (newWrite) {
            showRemember = true
            delay(2000L) // Supplied Remember is 60 frames at 30 fps.
            showRemember = false
        }
    }
    val easy = com.halo.app.ui.theme.rememberVisualPreferences().viewMode == com.halo.app.ui.theme.HaloViewMode.EASY
    val layout = rememberZone6PageSetting("memory.presentation")
    val initialLayout = if (easy) "simple" else "details"
    var draftLayout by remember { mutableStateOf<String?>(null) }
    val presentation = draftLayout ?: layout.value ?: initialLayout
    val simple = presentation == "simple"
    val editPresentation = { draftLayout = presentation }
    val editLabel = stringResource(R.string.page_layout_edit)
    if (draftLayout != null) layout.Choose(initialLayout, stringResource(R.string.page_memory_layout), listOf(
        "simple" to stringResource(R.string.page_memory_simple), "details" to stringResource(R.string.page_memory_details),
        ), presentation, { draftLayout = it }, { draftLayout = null })
    val suggestionIntro = rememberZone6PageSetting("memory.suggestions.intro")
    val scope = rememberCoroutineScope()
    val initialContent = initialCandidate?.content
    var section by rememberSaveable(initialContent, initialSection) {
        mutableStateOf(initialSection.takeIf { it in listOf("Memories", "Suggestions", "Learning history") } ?: "Memories")
    }
    var editor by rememberSaveable(initialContent, initialSection) { mutableStateOf(initialCandidate != null) }
    var draft by rememberSaveable(initialContent, initialSection) { mutableStateOf(initialContent.orEmpty()) }
    var kind by rememberSaveable(initialContent, initialSection) { mutableStateOf(initialCandidate?.kind ?: MemoryKind.FACT) }
    var scopeChoice by rememberSaveable(stateSaver = listSaver<MemoryScopeChoice, String>(
        save = { listOf(it.scope.name, it.id.orEmpty(), it.label) },
        restore = { MemoryScopeChoice(MemoryScope.valueOf(it[0]), it[1].takeIf(String::isNotEmpty), it[2]) },
    )) { mutableStateOf(MemoryScopeChoice(MemoryScope.GLOBAL, null, "Everywhere")) }
    var search by rememberSaveable(initialContent, initialSection) { mutableStateOf("") }
    LaunchedEffect(search, viewModel) {
        val bounded = search.take(com.halo.runtime.cognition.memory.MemoryRetriever.MAX_QUERY_CHARS)
        if (search != bounded) search = bounded
        viewModel.search(bounded)
    }
    val matchesReady = state.canShowMatches(search)
    val focus = LocalFocusManager.current
    var facts by remember { mutableStateOf<FactTask?>(null) }
    val factsReady = !busy && section == "Memories" && matchesReady && state.items.isNotEmpty()
    fun factTask(task: FactTask) = com.halo.app.ui.instruments.HaloInstrumentAction(
        { focus.clearFocus(); facts = task }, factsReady, unavailableReason = R.string.editor_facts_empty)
    var pageTool by remember { mutableStateOf<MemoryPageTool?>(null) }
    var selectedPage by remember { mutableStateOf<MemoryRecord?>(null) }
    val shellOwnsOrb = com.halo.app.ui.presence.LocalShellHaloOrb.current
    var openMemorySearch by remember { mutableStateOf(false) }
    val pageOwner = com.halo.app.ui.presence.ShellPageOwner("memory", sourceIdentity = "$savedRevision:$section:${state.group}:${state.scope}:${state.sort}:${search.hashCode()}:${state.query.hashCode()}:$editor:${review.hashCode()}:$busy",
        canonicalToolIds = listOf("halo_search_memory", "halo_read_memory", "halo_remember", "halo_propose_memory",
            "halo_memory_page_link", "halo_memory_page_tag", "halo_memory_page_connections"),
        helpDescription = stringResource(R.string.zone5_help_memory),
        defaultDisabledActionReason = stringResource(R.string.action_wait),
        guidanceBlocked = busy || editor || review != null || pageTool != null || facts != null || openMemorySearch || !matchesReady,
        completedGuideIds = if (state.count > 0 && !state.loading && state.error == null) setOf("memory-add.v1") else emptySet(),
        helpSteps = listOf(com.halo.app.ui.presence.ShellGuideStep("memory-add.v1", "page.memory.add", stringResource(R.string.zone5_guide_memory), state.count > 0 && !state.loading && state.error == null)),
        nextStep = if (state.count == 0 && !state.loading && state.error == null && !busy && !editor && review == null &&
            section == "Memories" && search.isBlank()) com.halo.app.ui.presence.ShellNextStep("memory-add.v1", "page.memory.add",
                stringResource(R.string.zone5_guide_memory)) else null)
    com.halo.app.ui.presence.BindShellPageActions(pageOwner, listOf(
        com.halo.app.ui.presence.ShellPageAction("page.memory.layout", editLabel, HaloGlyph.SETTINGS, !busy, editPresentation),
        com.halo.app.ui.presence.ShellPageAction("page.memory.add", "Remember something", HaloGlyph.MEMORY, !busy) { editor = true },
        com.halo.app.ui.presence.ShellPageAction("page.memory.settings", "Learning settings", HaloGlyph.SETTINGS, !busy, onSettings),
        com.halo.app.ui.presence.ShellPageAction("page.memory.view-memories", "Memories", HaloGlyph.MEMORY, !busy) { section = "Memories" },
        com.halo.app.ui.presence.ShellPageAction("page.memory.view-suggestions", "Suggestions", HaloGlyph.MEMORY, !busy) { section = "Suggestions" },
        com.halo.app.ui.presence.ShellPageAction("page.memory.view-history", "Learning history", HaloGlyph.ACTIVITY, !busy) { section = "Learning history" },
    ))
    if (shellOwnsOrb) com.halo.app.ui.presence.BindShellUtilityBand(pageOwner) {
        ToolZoneHeader(stringResource(R.string.zone5_tool_memory) + " · " + uiText(section), onBack)
    }
    val memoryScroll = rememberLazyListState()
    val suggestionsScroll = rememberLazyListState()
    val historyScroll = rememberLazyListState()
    var showUsage by rememberSaveable { mutableStateOf(false) }
    val headingBeforeTabs = shellOwnsOrb && androidx.compose.ui.platform.LocalDensity.current.fontScale < 1.4f
    var searchFocused by remember { mutableStateOf(false) }
    var lastBracketAt by remember { mutableLongStateOf(0) }
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { key ->
        val event = key.nativeKeyEvent
        if (section != "Memories" || searchFocused || editor || review != null || pageTool != null || facts != null || busy ||
            state.pages.isEmpty() || event.action != android.view.KeyEvent.ACTION_DOWN || event.repeatCount != 0 ||
            event.isCtrlPressed || event.isAltPressed) return@onPreviewKeyEvent false
        when (event.unicodeChar) {
            '['.code -> {
                val next = event.eventTime
                if (lastBracketAt > 0 && next - lastBracketAt in 0L..700L) {
                    lastBracketAt = 0
                    pageTool = MemoryPageTool.LINK
                } else lastBracketAt = next
                true
            }
            '#'.code -> { pageTool = MemoryPageTool.TAG; true }
            else -> { lastBracketAt = 0; false }
        }
    }) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
    if (headingBeforeTabs) Zone5InstrumentHeading(uiText("Memory"), "tool_memory",
        state = uiText("%1\$d remembered · %2\$d suggestions", state.count, pending.size))
    if (!shellOwnsOrb) Zone5LocalTabs(listOf(Zone5LocalTab("Memories", uiText("Memories"), "tool_memory"),
        Zone5LocalTab("Suggestions", uiText("Suggestions"), "memory_suggestions"),
        Zone5LocalTab("Learning history", uiText("Learning history"), "memory_history")), section,
        onSelect = { focus.clearFocus(); section = it })
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = when (section) { "Suggestions" -> suggestionsScroll; "Learning history" -> historyScroll; else -> memoryScroll },
        contentPadding = PaddingValues(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!shellOwnsOrb) item { HaloWorkspaceHeader(uiText("Memory"), uiText("What Halo remembers and may use as context"), onBack = onBack) }
        else if (!headingBeforeTabs) item { Zone5InstrumentHeading(uiText("Memory"), "tool_memory", state = uiText("%1\$d remembered · %2\$d suggestions", state.count, pending.size)) }
        item {
            com.halo.app.ui.instruments.HaloInstrumentBar("memory", mapOf(
                "memory.page" to com.halo.app.ui.instruments.HaloInstrumentAction({ editor = true }, !busy),
                "memory.link" to com.halo.app.ui.instruments.HaloInstrumentAction({ pageTool = MemoryPageTool.LINK }, !busy && state.pages.isNotEmpty()),
                "memory.tag" to com.halo.app.ui.instruments.HaloInstrumentAction({ pageTool = MemoryPageTool.TAG }, !busy && state.pages.isNotEmpty()),
                "memory.backlinks" to com.halo.app.ui.instruments.HaloInstrumentAction({ pageTool = MemoryPageTool.BACKLINKS }, !busy && state.pages.isNotEmpty()),
                "memory.link_map" to com.halo.app.ui.instruments.HaloInstrumentAction({ pageTool = MemoryPageTool.MAP }, !busy && state.pages.isNotEmpty()),
                "memory.timeline" to com.halo.app.ui.instruments.HaloInstrumentAction({ section = "Learning history" }, !busy, section == "Learning history"),
                "memory.search" to com.halo.app.ui.instruments.HaloInstrumentAction({ openMemorySearch = true }, !busy),
                "memory.ask_before_using" to com.halo.app.ui.instruments.HaloInstrumentAction(onSettings, !busy),
                "memory.export" to factTask(FactTask.EXPORT),
                "memory.source_of_a_fact" to factTask(FactTask.SOURCE),
                "memory.pin_fact" to factTask(FactTask.PIN),
                "memory.forget_by_topic" to factTask(FactTask.FORGET),
                "memory.export_memory" to factTask(FactTask.EXPORT),
            ), primary = "memory.page")
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiText("Use memory in conversations"), Modifier.weight(1f))
                Switch(useMemory, viewModel::useMemory)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ showUsage = !showUsage }) { Text(stringResource(R.string.zone5_memory_usage_details)) }
                TextButton(editPresentation, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(editLabel) }
            }
            if (showUsage) {
            Text(uiText(if (useMemory) "Halo may retrieve relevant saved memories that fit the current scope and context budget." else
                "Saved memories stay here, but Halo will not use them automatically in conversations."), style = MaterialTheme.typography.bodySmall)
            Text(uiText("Remote AI receives memory only when your existing cloud-memory permission allows it."), style = MaterialTheme.typography.bodySmall)
            }
        }
        state.error?.let { message -> item {
            Text(if (message == "Memory could not be loaded.") stringResource(R.string.zone5_memory_load_error) else uiText(message), color = MaterialTheme.colorScheme.error)
            Zone5ActionButton(uiText("Try again"), "action_refresh", onClick = viewModel::retry)
        } }
        when (section) {
            "Memories" -> {
                item {
                    MemoryBrowseControls(state, search, { search = it }, { searchFocused = it },
                        viewModel::filter, viewModel::filterScope, viewModel::sort, onClear = {
                            focus.clearFocus()
                            search = ""
                            viewModel.filter(MemoryGroup.ALL)
                            viewModel.filterScope(null)
                            viewModel.sort(MemorySort.UPDATED)
                        })
                    if (!shellOwnsOrb && state.count > 0) HaloFocusAction(uiText("Remember something"), HaloGlyph.MEMORY, !busy, { editor = true }, active = state.items.isEmpty())
                }
                if (!pendingStatus.loading && !pendingStatus.failed && pending.isNotEmpty() && search.isBlank()) item {
                    FilledTonalButton(onClick = { focus.clearFocus(); section = "Suggestions" }, enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(HaloGlyph.APPROVAL, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.personal_memory_pending, pending.size))
                    }
                }
                if (state.loading || state.query != search) item { com.halo.app.ui.zone6.Zone6DelayedLoading(true) }
                else if (matchesReady && state.items.isEmpty() && search.isBlank() && state.count == 0 &&
                    state.group == MemoryGroup.ALL && state.scope == null) item {
                    com.halo.app.ui.zone6.Zone6RingEmptyState(
                        stringResource(R.string.z6_empty_memory_t), stringResource(R.string.z6_empty_memory_p), HaloGlyph.MEMORY,
                        if (busy) emptyList() else listOf(com.halo.app.ui.zone6.Zone6Start(uiText("Remember something"), HaloGlyph.MEMORY) { editor = true }),
                    )
                }
                if (matchesReady) items(state.items, key = { it.record.id }) { item ->
                    PersonalMemoryCard(item, state.pageMetadata.tagsOf(item.record.id), simple, easy,
                        onTag = { label ->
                            focus.clearFocus()
                            search = "#$label"
                            scope.launch { memoryScroll.scrollToItem(0) }
                        }, onReview = { onOpenMemory(item.record.id) },
                        onPageTool = if (busy) null else { tool ->
                            focus.clearFocus()
                            selectedPage = item.record
                            pageTool = tool
                        })
                }
                if (matchesReady && state.items.size == 100) item { Text(uiText("Showing up to 100 memories. Search to narrow the list.")) }
            }
            "Suggestions" -> {
                if (suggestionIntro.value != "seen") item("suggestion_intro") {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.page_memory_intro_title), style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(R.string.page_memory_intro_body))
                            TextButton(onClick = { scope.launch { suggestionIntro.apply(suggestionIntro.value, "seen", "new") } },
                                modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Got it")) }
                        }
                    }
                }
                if (pendingStatus.loading) item { Text(stringResource(R.string.zone5_suggestions_loading)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (pendingStatus.failed) item { Text(stringResource(R.string.zone5_memory_load_error), color = MaterialTheme.colorScheme.error); Zone5ActionButton(uiText("Try again"), "action_refresh", onClick = viewModel::retry) }
                else if (pending.isEmpty()) item {
                    HaloWorkspaceCard {
                        Text(uiText("No suggestions awaiting review"), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.personal_memory_no_suggestions), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton({ section = "Memories" }, enabled = !busy) {
                                Text(stringResource(R.string.personal_memory_browse))
                            }
                            TextButton(onSettings, enabled = !busy) { Text(uiText("Learning settings")) }
                        }
                    }
                }
                else items(pending, key = { it.row.id }) { suggestion ->
                    SuggestionCard(suggestion, notebook, viewModel, busy)
                }
            }
            else -> {
                item { Text(uiText("Past tasks Halo may use to understand repeated workflows. These are historical summaries, not current facts about you.")) }
                if (episodeStatus.loading) item { Text(stringResource(R.string.zone5_history_loading)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else if (episodeStatus.failed) item { Text(stringResource(R.string.zone5_memory_load_error), color = MaterialTheme.colorScheme.error); Zone5ActionButton(uiText("Try again"), "action_refresh", onClick = viewModel::retry) }
                else if (episodes.isEmpty()) item { Text(uiText("No meaningful task history yet.")) }
                else items(episodes, key = { it.id.value }) { episode ->
                    HaloWorkspaceCard {
                        Text(uiText(MemoryPresentation.date(episode.endedAt.toEpochMilli())) + " · " + uiText(if (episode.unknownCompletion) "Completion wasn't confirmed" else when (episode.outcome) {
                            com.halo.runtime.cognition.memory.EpisodeOutcome.SUCCESS -> "Completed"
                            com.halo.runtime.cognition.memory.EpisodeOutcome.PARTIAL -> "Partially completed"
                            com.halo.runtime.cognition.memory.EpisodeOutcome.FAILED -> "Failed"
                            com.halo.runtime.cognition.memory.EpisodeOutcome.CANCELLED -> "Cancelled"
                            com.halo.runtime.cognition.memory.EpisodeOutcome.BLOCKED -> "Blocked"
                            com.halo.runtime.cognition.memory.EpisodeOutcome.INTERRUPTED -> "Interrupted"
                        }), style = MaterialTheme.typography.titleSmall)
                        Text(episode.summary)
                        Text(uiText("Referenced %1\$d Workspace items · %2\$d saved memories", episode.referencedObjectIds.size, episode.referencedMemoryIds.size))
                        TextButton({ viewModel.act { viewModel.learning.dao.saveEpisode(episode.id.value) } }, enabled = !busy) { Text(uiText("Keep in learning history")) }
                        Text(uiText("Keep this task in your history instead of letting it expire."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        item {
            HorizontalDivider()
            Text(uiText("Memory: saved information you approved, plus clearly marked imports. Learning controls suggestions. Notebook holds your documents and files."), style = MaterialTheme.typography.bodySmall)
            if (!shellOwnsOrb) TextButton(onSettings) { Text(uiText("Learning settings")) }
        }
    }
    }
    if (showRemember) {
        HaloFxAnimation(
            moment = HaloFxMoment.REMEMBER,
            modifier = Modifier.align(Alignment.TopCenter)
                .padding(top = 24.dp).size(120.dp),
        )
    }
    }
    facts?.let { MemoryFactReview(it, state, viewModel, busy, { facts = null }, onOpenMemory) }
    val activePageTool = pageTool
    if (activePageTool != null) MemoryPageToolsDialog(activePageTool, state.pages, state.pageMetadata, busy, state.error,
        viewModel, close = { pageTool = null; selectedPage = null }, openPage = onOpenMemory, initialPage = selectedPage)
    if (openMemorySearch) {
        var proposed by rememberSaveable { mutableStateOf(search) }
        StudioAlertDialog(onDismissRequest = { openMemorySearch = false }, title = { Text(uiText("Search memory")) },
            text = { HaloTextField(proposed, { proposed = it }, kind = VoiceFieldKind.SEARCH, clearable = true,
                maxChars = com.halo.runtime.cognition.memory.MemoryRetriever.MAX_QUERY_CHARS,
                label = { Text(stringResource(R.string.learnhub_mem_find)) }) },
            confirmButton = { TextButton(onClick = {
                search = proposed
                section = "Memories"
                openMemorySearch = false
                scope.launch { memoryScroll.scrollToItem(0) }
            }) { Text(stringResource(R.string.learnhub_mem_show)) } },
            dismissButton = { TextButton(onClick = { openMemorySearch = false }) {
                Text(stringResource(R.string.learnhub_mem_cancel))
            } })
    }
    if (editor && review == null) StudioAlertDialog(onDismissRequest = { if (!busy) editor = false }, title = { Text(uiText("Remember something")) }, text = {
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (initialCandidate != null) Text(uiText("Review what becomes memory. The original note stays in Notebook."))
            if (draft.length > MemoryLimits.CONTENT) Text(uiText("This note is too long to store as one memory. Write the concise fact Halo should remember."))
            HaloTextField(draft, { draft = it }, enabled = !busy, label = { Text(uiText("What should halo remember?")) }, modifier = Modifier.fillMaxWidth(), maxLines = 6, kind = VoiceFieldKind.TEXT)
            if (draft.length >= 900) Text("${draft.length}/${MemoryLimits.CONTENT}")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(MemoryKind.PREFERENCE, MemoryKind.FACT, MemoryKind.PERSON, MemoryKind.DEVICE, MemoryKind.INSTRUCTION, MemoryKind.WORKFLOW).forEach { type ->
                    FilterChip(kind == type, { kind = type }, enabled = !busy, label = { Text(uiText(MemoryPresentation.kind(type))) })
                }
                if (scopes.any { it.scope == MemoryScope.PROJECT }) FilterChip(kind == MemoryKind.PROJECT, { kind = MemoryKind.PROJECT }, enabled = !busy, label = { Text(uiText("Project")) })
            }
            Text(uiText("Where it applies"))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                scopes.forEach { choice ->
                    FilterChip(scopeChoice == choice, { scopeChoice = choice }, enabled = !busy,
                        label = { Text(if (choice.scope == MemoryScope.GLOBAL) uiText("Everywhere") else choice.label) })
                }
            }
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = { TextButton(enabled = !busy && draft.trim().length in 1..MemoryLimits.CONTENT && (kind != MemoryKind.PROJECT || scopeChoice.scope == MemoryScope.PROJECT), onClick = {
        viewModel.prepare((initialCandidate ?: MemoryCandidate(draft)).copy(content = draft, kind = kind, scope = scopeChoice.scope, scopeId = scopeChoice.id))
    }) { Text(uiText("Review memory")) } }, dismissButton = { TextButton({ editor = false }, enabled = !busy) { Text(uiText("Cancel")) } })
    // NB07: comparing existing memory with a proposed update must stay readable
    // at large font scales. Nothing is persisted until the user chooses an action.
    review?.let { reviewed ->
        StudioAlertDialog(
            onDismissRequest = {
                if (!busy) { viewModel.discardReview(); editor = false }
            },
            title = {
                Text(uiText(when (reviewed.conflict.kind) {
                    MemoryConflictKind.CONFLICTS -> "Update memory?"
                    MemoryConflictKind.REINFORCES -> "Halo already remembers this"
                    else -> "Remember this?"
                }))
            },
            text = {
                Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    reviewed.conflict.records.forEach { previous ->
                        Text(uiText("Currently remembered"), style = MaterialTheme.typography.labelLarge)
                        Text(previous.content, style = MaterialTheme.typography.bodyMedium)
                    }
                    Text(uiText("New information"), style = MaterialTheme.typography.labelLarge)
                    Text(reviewed.candidate.content, style = MaterialTheme.typography.bodyMedium)
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && (reviewed.conflict.kind != MemoryConflictKind.CONFLICTS ||
                        reviewed.conflict.records.size == 1),
                    onClick = { editor = false; viewModel.saveReviewed() },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(uiText(when (reviewed.conflict.kind) {
                        MemoryConflictKind.CONFLICTS -> "Use new"
                        MemoryConflictKind.REINFORCES -> "Confirm existing"
                        else -> "Remember"
                    }))
                }
            },
            dismissButton = {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { viewModel.discardReview(); editor = false },
                        enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(uiText("Keep current"))
                    }
                    TextButton(onClick = { viewModel.discardReview(); editor = true },
                        enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(uiText("Edit new"))
                    }
                }
            }
        )
    }
}
