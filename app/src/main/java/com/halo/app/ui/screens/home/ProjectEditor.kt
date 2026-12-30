package com.halo.app.ui.screens.home

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.language.uiText
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph
import com.halo.app.wasm.*
import com.halo.runtime.cognition.conversation.ConversationTurn
import kotlinx.coroutines.*

@Composable
internal fun ProjectTabs(names: List<String>, selected: String, select: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEach { name ->
            FilterChip(name == selected, { select(name) }, label = { Text(name, fontFamily = FontFamily.Monospace) })
        }
    }
}

@Composable
internal fun ProjectAnswerCard(turn: ConversationTurn, project: CodeProject, enabled: Boolean) {
    var selected by remember(project) { mutableStateOf(project.entry) }
    var failed by remember(project) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(project.language.title + " · " + stringResource(R.string.project_files, project.files.size),
                style = MaterialTheme.typography.titleMedium)
            ProjectTabs(project.files.keys.toList(), selected) { selected = it }
            Text(project.files.getValue(selected), maxLines = 6, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
            FilledTonalButton(enabled = enabled, onClick = {
                scope.launch {
                    try { ManualDependencyGraph.scriptReviews.fromAnswer(turn) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                }
            }) { Text(stringResource(R.string.project_open)) }
            if (failed) Text(stringResource(R.string.home_tools_changed))
        }
    }
}

/** Editor and file list remain local. Build review is a separate immutable snapshot. */
@Composable
internal fun ProjectEditor(owner: ScriptReviewOwner, desk: ScriptReviewOwner.Desk, chat: String?) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(desk, lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) owner.close(desk) }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); owner.close(desk) }
    }
    LaunchedEffect(desk, chat) {
        while (desk.chat == chat && desk.allowed()) delay(250)
        owner.close(desk)
    }
    if (chat != desk.chat || !desk.allowed()) return
    key(desk) { EditorContent(owner, desk) }
}

@Composable
private fun EditorContent(owner: ScriptReviewOwner, desk: ScriptReviewOwner.Desk) {
    val store = owner.projects
    val scope = rememberCoroutineScope()
    var folder by remember { mutableStateOf(desk.folder) }
    val example = desk.example
    var title by remember { mutableStateOf(example?.language?.title?.replace("++", "pp").orEmpty() + " Lab") }
    val buffers = remember { ProjectBuffers() }
    var files by remember { mutableStateOf(emptyList<String>()) }
    var section by remember { mutableIntStateOf(when (desk.focus) { "libraries" -> 2; "changes" -> 1; else -> 0 }) }
    var tree by remember { mutableStateOf(false) }
    var wideTree by remember { mutableStateOf(true) }
    var expanded by remember { mutableStateOf(emptySet<String>()) }
    var query by remember { mutableStateOf("") }
    var inspector by remember { mutableStateOf<Boolean?>(null) }
    var create by remember { mutableStateOf(false) }
    var copySource by remember { mutableStateOf<String?>(null) }
    var panel by remember { mutableStateOf<ProjectEditCommand?>(null) }
    var review by remember { mutableStateOf<ProjectReviewTab?>(null) }
    var lastBuild by remember { mutableStateOf<ProjectBuildLog?>(null) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var batch by remember { mutableStateOf(false) }
    var savedFiles by remember { mutableIntStateOf(0) }
    var discard by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    var savedPath by remember { mutableStateOf<String?>(null) }
    val working = busy || refreshing
    val dirty = buffers.changed
    val active = buffers.active
    val summary = ScriptReviewOwner.Desk.DraftCounts(buffers.tabs.size, dirty.size,
        dirty.count { (sourceBytes(it.edit.text) ?: Int.MAX_VALUE) > SOURCE_LIMIT })
    SideEffect { desk.counts = summary.takeIf { folder?.directory == desk.folder?.directory && !working } }
    DisposableEffect(desk) { onDispose { desk.counts = null } }
    LaunchedEffect(savedFiles) { if (savedFiles > 0) { delay(3600); savedFiles = 0 } }
    val run by owner.state.collectAsStateWithLifecycle()
    LaunchedEffect(run) {
        val result = run ?: return@LaunchedEffect
        val snapshot = result.script.project ?: return@LaunchedEffect
        val outcome = result.outcome ?: return@LaunchedEffect
        if (result.script.chat == desk.chat && desk.allowed())
            lastBuild = ProjectBuildLog(result.script.sourceDocument?.path ?: snapshot.entry, snapshot, outcome, result.output)
    }
    fun close() {
        if (working) return
        if (buffers.changed.isNotEmpty()) discard = true else owner.close(desk)
    }
    fun launchIO(failure: Int = R.string.project_error, action: suspend () -> Unit) {
        if (busy || refreshing) return
        busy = true
        error = 0
        scope.launch {
            try { check(desk.allowed()); action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = failure }
            finally { busy = false }
        }
    }
    fun show(tab: ProjectBuffer) {
        buffers.show(tab)
        expanded = expanded + projectParents(tab.base.path)
        tree = false
        section = 0
        error = 0
    }
    fun open(path: String) {
        val dir = folder ?: return
        if (!buffers.canOpen(path)) { error = R.string.editor_project_open_limit; return }
        val opened = buffers.tabs.firstOrNull { it.base.path == path }
        if (opened != null) { show(opened); return }
        launchIO {
            val file = withContext(Dispatchers.IO) { store.open(dir, path) }
            check(desk.allowed() && dir == folder)
            show(buffers.open(file))
        }
    }
    fun switch(index: Int) {
        if (working || index == section) return
        if (index != 0 && dirty.isNotEmpty()) { review = ProjectReviewTab.CHANGES; return }
        error = 0
        section = index
        if (index == 0) tree = false
    }
    fun request(action: ProjectEditCommand) {
        if (working) return
        val tab = buffers.active ?: return
        error = 0
        when (action) {
            ProjectEditCommand.TREE -> { tree = true; wideTree = true }
            ProjectEditCommand.DRAFTS -> if (dirty.isNotEmpty()) batch = true
            ProjectEditCommand.CLOSE_TAB -> if (!tab.dirty) buffers.close(tab)
            ProjectEditCommand.COMPARE -> inspector = true
            ProjectEditCommand.COPY -> { copySource = tab.edit.text; create = true }
            ProjectEditCommand.BUILD -> {
                if (buffers.changed.isNotEmpty()) { review = ProjectReviewTab.CHANGES; return }
                val current = tab.base
                launchIO(R.string.project_build_error) {
                    val snapshot = withContext(Dispatchers.IO) { store.build(current) }
                    check(buffers.changed.isEmpty() && tab.base === current)
                    owner.reviewProject(desk, snapshot, current)
                }
            }
            ProjectEditCommand.SAVE -> if (tab.dirty && (sourceBytes(tab.edit.text) ?: Int.MAX_VALUE) <= SOURCE_LIMIT) panel = action
            else -> panel = action
        }
    }
    LaunchedEffect(folder, section) {
        val dir = folder ?: return@LaunchedEffect
        if (section != 0) return@LaunchedEffect
        refreshing = true
        try {
            val paths = buffers.tabs.map { it.base.path }
            val (items, fresh, entry) = withContext(Dispatchers.IO) {
                check(desk.allowed())
                synchronized(store) {
                    val all = store.files(dir)
                    val read = paths.filter { it in all }.mapNotNull { path -> runCatching { store.open(dir, path) }.getOrNull() }
                    val name = all.firstOrNull { it == example?.entry } ?: all.firstOrNull { path ->
                        CommandLanguage.entries.any { path.substringAfterLast('/') == "main." + it.extension }
                    } ?: all.firstOrNull { projectManifest(it) } ?: all.firstOrNull()
                    Triple(all, read, if (name != null && read.isEmpty()) runCatching { store.open(dir, name) }.getOrNull() else null)
                }
            }
            check(desk.allowed())
            files = items
            if (buffers.changed.isEmpty()) buffers.refresh(fresh)
            if (buffers.active == null && entry != null) show(buffers.open(entry))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = R.string.project_error }
        finally { refreshing = false }
    }
    Dialog(onDismissRequest = {
        if (!working) when {
            section != 0 -> switch(0)
            tree && buffers.active != null -> tree = false
            else -> close()
        }
    }, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn,
        dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                val scale = LocalDensity.current.fontScale
                val wide = maxWidth >= (660 * scale.coerceIn(1f, 1.65f)).dp
                val treeWidth = (maxWidth * .32f).coerceIn(224.dp, 360.dp)
                val compact = maxHeight < (404 * scale.coerceAtLeast(1f)).dp
                val showSide = wide && (wideTree || active == null)
                val dir = folder
                Column(Modifier.fillMaxSize().padding(horizontal = if (wide) 16.dp else 10.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!compact || dir == null) Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(dir?.title ?: stringResource(R.string.project_new), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleLarge)
                            if (dir != null) Text(listOfNotNull(dir.head?.take(8), stringResource(R.string.project_files, files.size),
                                if (dirty.isNotEmpty()) stringResource(R.string.editor_project_changed, dirty.size)
                                else if (active != null && savedPath == active.base.path) stringResource(R.string.editor_project_saved) else null)
                                .joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton({ close() }, enabled = !working) { Text(stringResource(R.string.project_close)) }
                    }
                    if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (error != 0 && panel == null && !create && !batch) EditorStrip {
                        Text(stringResource(error), Modifier.widthIn(max = 280.dp), color = MaterialTheme.colorScheme.error)
                        if (error == R.string.project_build_error) TextButton({ review = ProjectReviewTab.LIBRARIES }) {
                            Text(stringResource(R.string.editor_project_dependencies))
                        }
                        TextButton({ error = 0 }) { Text(uiText("Close")) }
                    }
                    if (dir != null) EditorStrip {
                        if (compact) TextButton({ close() }, enabled = !working) { Text(stringResource(R.string.project_close)) }
                        if (section == 0) {
                            if (savedFiles > 0) Text(stringResource(R.string.editor_project_edited_count, savedFiles),
                                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            if (dirty.size > 1) FilledTonalButton({ batch = true; error = 0 }, enabled = !working) {
                                Text(stringResource(R.string.editor_project_review_drafts) + " · " + dirty.size)
                            }
                            if (wide) FilterChip(showSide, { wideTree = !wideTree }, enabled = !working && active != null,
                                label = { Text(stringResource(if (showSide) R.string.editor_project_hide else R.string.project_tree)) })
                            FilledTonalButton({ review = ProjectReviewTab.CHANGES }, enabled = !working) {
                                Text(stringResource(if (dirty.isEmpty()) R.string.editor_project_review else R.string.editor_project_check))
                            }
                            if (lastBuild != null) TextButton({ review = ProjectReviewTab.OUTPUT }, enabled = !working) {
                                Text(stringResource(R.string.editor_project_build_log))
                            }
                            TextButton({ inspector = false }, enabled = !working) { Text(stringResource(R.string.editor_project_search)) }
                        } else FilledTonalButton({ switch(0) }, enabled = !working) { Text(stringResource(R.string.git_editor)) }
                        for (index in 1..2) FilterChip(section == index, {
                            if (dirty.isEmpty()) switch(index) else review =
                                if (index == 1) ProjectReviewTab.CHANGES else ProjectReviewTab.LIBRARIES
                        }, enabled = !working, label = {
                            Text(stringResource(if (index == 1) R.string.git_changes else R.string.git_libraries))
                        })
                    }
                    if (dir != null && section != 0) {
                        ProjectControl(owner, desk, dir, section, { busy = it }) {
                            folder = it
                            savedPath = null
                        }
                    } else if (dir == null && example != null) {
                        var tab by remember { mutableStateOf(example.entry) }
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedTextField(title, { title = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                                label = { Text(stringResource(R.string.project_name)) })
                            Text(stringResource(R.string.project_local), style = MaterialTheme.typography.bodySmall)
                            ProjectTabs(example.files.keys.toList(), tab) { tab = it }
                            Text(example.files.getValue(tab), fontFamily = FontFamily.Monospace)
                        }
                        Button(enabled = !working && title.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                            val name = title.trim()
                            launchIO {
                                folder = withContext(Dispatchers.IO) { store.createExample(name, example, desk.allowed) }
                            }
                        }) { Text(stringResource(R.string.project_save)) }
                    } else if (dir != null) {
                        val onlyTree = !wide && (tree || active == null)
                        Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (showSide || onlyTree) {
                                val side = if (wide && active != null) Modifier.width(treeWidth)
                                    else Modifier.weight(1f)
                                Box(side.fillMaxHeight()) {
                                    ProjectTree(files, expanded, query, buffers, !working, { query = it }, { path ->
                                        expanded = if (path in expanded) expanded - path else expanded + path
                                    }, ::open, { inspector = false }, {
                                        if (buffers.tabs.size >= 12 && dirty.size == buffers.tabs.size)
                                            error = R.string.editor_project_open_limit
                                        else { copySource = null; create = true; error = 0 }
                                    }, if (!wide && active != null) ({ tree = false }) else null)
                                }
                            }
                            if (active != null && !onlyTree) {
                                if (showSide) VerticalDivider()
                                Box(Modifier.weight(1f).fillMaxHeight()) {
                                    key(active) {
                                        ProjectSourcePane(active, buffers, !working, compact, wide, ::show, ::request)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val dir = folder
    if (dir != null) {
        if (batch) ProjectBatchReview(store, dir, buffers, desk.allowed, working, error,
            close = { batch = false; error = 0 }) { plan ->
            launchIO(R.string.editor_project_save_conflict) {
                val sources = plan.edits.map { edit ->
                    buffers.tabs.single { tab -> tab.base === edit.source && tab.edit.text == edit.replacement }
                }
                val written = withContext(Dispatchers.IO) { store.saveChanges(plan, desk.allowed) }
                for ((tab, file) in sources.zip(written)) tab.saved(file)
                savedFiles = written.size
                savedPath = active?.base?.path?.takeIf { path -> written.any { it.path == path } }
                batch = false
            }
        }
        if (create) ProjectPathDialog(files, copySource, working, error, close = { create = false; error = 0 }) { path ->
            if (buffers.canOpen(path)) launchIO {
                val value = copySource.orEmpty()
                val created = withContext(Dispatchers.IO) { store.save(dir, path, null, value, desk.allowed) }
                files = (files + path).sorted()
                create = false
                query = ""
                savedPath = created.path
                show(buffers.open(created))
            } else error = R.string.editor_project_open_limit
        }
        if (active != null) when (panel) {
            ProjectEditCommand.LINE -> ProjectGoToLine(active) { panel = null }
            ProjectEditCommand.FIND -> ProjectFindDialog(active) { panel = null }
            ProjectEditCommand.SAVE, ProjectEditCommand.RESET -> ProjectDraftReview(active,
                panel == ProjectEditCommand.RESET, working, error, onClose = { panel = null; error = 0 }) { original, edit ->
                    launchIO(R.string.editor_project_load_error) {
                        check(active.base === original && active.edit == edit)
                        val updated = withContext(Dispatchers.IO) {
                            store.save(dir, original.path, original.text, edit.text, desk.allowed)
                        }
                        active.saved(updated)
                        savedPath = updated.path
                        panel = null
                    }
                }
            else -> Unit
        }
        inspector?.let { compare ->
            InspectProject(store, dir, files, desk.allowed, active?.base, active?.edit?.text.orEmpty(), compare,
                { inspector = null }, { read, start, length ->
                    val existing = buffers.tabs.firstOrNull { it.base.path == read.path }
                    if (!buffers.canOpen(read.path)) error = R.string.editor_project_open_limit
                    else if (existing != null && existing.dirty) {
                        show(existing)
                        if (existing.base.text != read.text || existing.edit.text != read.text) error = R.string.editor_project_save_first
                    } else show(buffers.open(read, TextRange(start, start + length)).also { it.focusRequest = true })
                }, { updated -> active?.set(TextFieldValue(updated)) })
        }
        review?.let { initial ->
            ProjectReviewDeck(store, dir, desk.allowed, buffers, initial, lastBuild, onClose = { review = null },
                onOpen = { review = null; open(it) }, onControl = { review = null; switch(it) },
                onDrafts = { review = null; error = 0; batch = true })
        }
    }
    if (discard) EditorReview(stringResource(R.string.project_discard), { discard = false },
        confirm = stringResource(R.string.project_close), onApply = { owner.close(desk) }) {
        for (tab in dirty) TextButton({ discard = false; show(tab) }) {
            Text("● " + tab.base.path, fontFamily = FontFamily.Monospace)
        }
    }
}
