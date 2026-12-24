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
    var files by remember { mutableStateOf(emptyList<String>()) }
    var section by remember { mutableStateOf(if (desk.focus == "libraries") 2 else if (desk.focus == "files") 0 else 1) }
    var reload by remember { mutableIntStateOf(0) }
    var doc by remember { mutableStateOf<ProjectStore.Document?>(null) }
    var edit by remember { mutableStateOf(TextFieldValue()) }
    var previousDraft by remember { mutableStateOf<TextFieldValue?>(null) }
    val text = edit.text
    var inspector by remember { mutableStateOf<Boolean?>(null) }
    var filter by remember { mutableStateOf("") }
    var newFile by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var error by remember { mutableIntStateOf(0) }
    val dirty = doc?.text?.let { it != text } == true
    val mono = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace)
    fun close() { if (dirty) discard = true else owner.close(desk) }
    fun display(file: ProjectStore.Document?) {
        previousDraft = null
        doc = file
        edit = TextFieldValue(file?.text.orEmpty())
        error = 0
    }
    fun launchIO(failure: Int = R.string.project_error, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = 0
        scope.launch {
            try { check(desk.allowed()); action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = failure }
            finally { busy = false }
        }
    }
    LaunchedEffect(folder, reload) {
        val dir = folder ?: return@LaunchedEffect
        launchIO {
            files = withContext(Dispatchers.IO) { store.files(dir) }
            val main = files.firstOrNull { it == example?.entry } ?: files.firstOrNull {
                it.substringAfterLast('/') in CommandLanguage.entries.map { lang -> "main." + lang.extension }
            }
            if (main != null && section == 0) display(withContext(Dispatchers.IO) { store.open(dir, main) })
        }
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false,
        securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val dir = folder
                val current = doc
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(dir?.title ?: stringResource(R.string.project_new), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleLarge)
                        if (dir != null) Text(listOfNotNull(dir.head?.take(8), stringResource(R.string.project_files, files.size))
                            .joinToString(" · "), style = MaterialTheme.typography.labelMedium)
                    }
                    TextButton(onClick = ::close, enabled = !busy) { Text(stringResource(R.string.project_close)) }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (error != 0) Text(stringResource(error), color = MaterialTheme.colorScheme.error)
                if (dir != null) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(R.string.git_editor, R.string.git_changes, R.string.git_libraries).forEachIndexed { index, res ->
                            FilterChip(selected = section == index, enabled = !busy && !dirty,
                                onClick = {
                                    if (section != index) {
                                        section = index
                                        display(null)
                                        if (index == 0) reload++
                                    }
                                }, label = { Text(stringResource(res)) })
                        }
                    }
                }
                if (dir != null && section != 0) {
                    ProjectControl(owner, desk, dir, section, { busy = it }) {
                        folder = it
                        display(null)
                    }
                } else if (dir == null && example != null) {
                    var tab by remember { mutableStateOf(example.entry) }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(title, { title = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true,
                            label = { Text(stringResource(R.string.project_name)) })
                        Text(stringResource(R.string.project_local), style = MaterialTheme.typography.bodySmall)
                        ProjectTabs(example.files.keys.toList(), tab) { tab = it }
                        Text(example.files.getValue(tab), style = mono)
                    }
                    Button(enabled = !busy && title.isNotBlank(), modifier = Modifier.fillMaxWidth(), onClick = {
                        val name = title.trim()
                        launchIO {
                            folder = withContext(Dispatchers.IO) {
                                store.createExample(name, example, desk.allowed)
                            }
                        }
                    }) { Text(stringResource(R.string.project_save)) }
                } else if (dir != null && current == null) {
                    TextButton({ inspector = false }, enabled = !busy) {
                        Text(com.halo.app.language.uiText("Search in project"))
                    }
                    OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(stringResource(R.string.project_find)) })
                    LazyColumn(Modifier.weight(1f)) {
                        items(files.filter { it.contains(filter, true) }, key = { it }) { path ->
                            TextButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                                launchIO { display(withContext(Dispatchers.IO) { store.open(dir, path) }) }
                            }) { Text(path, Modifier.weight(1f), style = mono) }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(newFile, { newFile = it.take(240) }, Modifier.weight(1f), singleLine = true,
                            label = { Text(stringResource(R.string.project_filename)) })
                        FilledTonalButton(enabled = !busy && newFile.isNotBlank(), onClick = {
                            val path = newFile.trim()
                            launchIO {
                                val created = withContext(Dispatchers.IO) { store.save(dir, path, null, "", desk.allowed) }
                                files = (files + path).sorted()
                                newFile = ""
                                display(created)
                            }
                        }) { Text(stringResource(R.string.project_add)) }
                    }
                } else if (current != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(enabled = !busy && !dirty, onClick = { display(null) }) { Text(stringResource(R.string.project_tree)) }
                        Text((if (dirty) "● " else "") + current.path, Modifier.weight(1f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = mono)
                        if (dirty) TextButton(enabled = !busy, onClick = { display(current) }) { Text(stringResource(R.string.project_reset)) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        TextButton({ inspector = true }, enabled = !busy) {
                            Text(com.halo.app.language.uiText("Compare files"))
                        }
                        previousDraft?.let { before ->
                            TextButton({ edit = before; previousDraft = null }, enabled = !busy) {
                                Text(com.halo.app.language.uiText("Undo edit"))
                            }
                        }
                    }
                    key(current) {
                        OutlinedTextField(edit, { edit = it }, Modifier.fillMaxWidth().weight(1f),
                            textStyle = mono, enabled = !busy,
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                autoCorrectEnabled = false, keyboardType = androidx.compose.ui.text.input.KeyboardType.Ascii))
                    }
                    val lang = CommandLanguage.entries.firstOrNull { current.path.endsWith("." + it.extension) }
                    val before = text.take(edit.selection.start)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text("${before.count { it == '\n' } + 1}:${before.length - before.lastIndexOf('\n')}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        listOf("    ", "(", ")", "[", "]", "{", "}", "=", ":", ";", "_", "\"", "'", "/", "\\").forEach { symbol ->
                            TextButton(enabled = !busy, onClick = {
                                val pos = edit.selection.min
                                edit = TextFieldValue(text.replaceRange(pos, edit.selection.max, symbol),
                                    TextRange(pos + symbol.length))
                            }, modifier = Modifier.widthIn(min = 48.dp), contentPadding = PaddingValues(8.dp)) {
                                Text(if (symbol.isBlank()) "⇥" else symbol, style = mono)
                            }
                        }
                    }
                    if (!dirty) Text(stringResource(R.string.project_scope), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(enabled = !busy && dirty, onClick = {
                            val edited = text
                            launchIO {
                                display(withContext(Dispatchers.IO) { store.save(current.folder, current.path, current.text, edited, desk.allowed) })
                            }
                        }) { Text(stringResource(R.string.project_write)) }
                        if (Registry.entries.any { it.manifest == current.path })
                            Button(enabled = !dirty && !busy, modifier = Modifier.weight(1f), onClick = {
                                section = 2
                                display(null)
                            }) { Text(stringResource(R.string.pkg_review)) }
                        if (lang != null) Button(enabled = !dirty && !busy, modifier = Modifier.weight(1f), onClick = {
                            launchIO(R.string.project_build_error) {
                                val snapshot = withContext(Dispatchers.IO) { store.build(current) }
                                owner.reviewProject(desk, snapshot)
                            }
                        }) { Text(stringResource(R.string.project_review)) }
                    }
                }
            }
        }
    }
    inspector?.let { compare ->
        folder?.let { opened ->
            InspectProject(store, opened, files, desk.allowed, doc, text, compare, { inspector = null },
                { read, start, length ->
                    display(read)
                    edit = TextFieldValue(read.text, androidx.compose.ui.text.TextRange(start, start + length))
                }, { previousDraft = edit; edit = TextFieldValue(it) })
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false },
        title = { Text(stringResource(R.string.project_discard)) },
        confirmButton = { TextButton({ owner.close(desk) }) { Text(stringResource(R.string.project_close)) } },
        dismissButton = { TextButton({ discard = false }) { Text(stringResource(R.string.project_keep)) } })
}
