package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.language.uiText
import com.halo.app.wasm.*
import kotlinx.coroutines.*

@Composable
internal fun InspectProject(store: ProjectStore, folder: ProjectStore.Folder, files: List<String>,
    allowed: () -> Boolean, current: ProjectStore.Document?, draft: String, comparing: Boolean,
    close: () -> Unit, jump: (ProjectStore.Document, Int, Int) -> Unit, replace: (String) -> Unit) {
    var term by remember { mutableStateOf("") }
    var exact by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<ProjectHits?>(null) }
    var other by remember { mutableStateOf<ProjectStore.Document?>(null) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
    val version = current?.let { other ?: it }
    val changes by key(version, draft) {
        produceState<List<LineChange>?>(null) {
            if (version != null && comparing) value = withContext(Dispatchers.Default) { changedLines(draft, version.text) }
        }
    }
    LaunchedEffect(term, exact) {
        results = null
        failed = false
        if (!comparing && term.isNotBlank()) {
            delay(260)
            try {
                results = withContext(Dispatchers.IO) { store.findIn(folder, files, term, exact, allowed) }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
        }
    }
    fun open(path: String, match: ProjectMatch? = null) {
        scope.launch {
            try {
                val read = withContext(Dispatchers.IO) { check(allowed()); store.open(folder,path) }
                check(allowed())
                if (match == null) other = read
                else {
                    check(read.text.regionMatches(match.start, term, 0, term.length, ignoreCase = !exact))
                    jump(read, match.start, term.length)
                    close()
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
        }
    }
    Dialog(close, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row {
                    Text(uiText(if (comparing) "Compare files" else "Search in project"),
                        Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    TextButton(close) { Text(uiText("Close")) }
                }
                if (failed) Text(uiText("Source changed. Reopen the project."), color = MaterialTheme.colorScheme.error)
                if (comparing && current != null) {
                    Text(current.path + "  →  " + (other?.path ?: uiText("Saved version")), style = mono)
                    var choose by remember { mutableStateOf(false) }
                    TextButton({ choose = !choose }) { Text(uiText(if (choose) "Back" else "Compare with…")) }
                    if (choose) {
                        LazyColumn(Modifier.weight(1f)) {
                            items(files) { path ->
                                TextButton({ open(path); choose = false }) { Text(path, style = mono) }
                            }
                        }
                    } else key(version) {
                        val diff = changes
                        if (diff == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        else {
                            val added = diff.count { it.new != null }
                            Text(if (diff.isEmpty()) uiText("Identical") else "+$added    −${diff.size - added}",
                                style = MaterialTheme.typography.labelLarge)
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                items(diff) { change ->
                                    Surface(color = if (change.new != null) MaterialTheme.colorScheme.primaryContainer
                                        else MaterialTheme.colorScheme.errorContainer) {
                                        SelectionContainer {
                                            Text((change.new?.let { "+$it" } ?: "−${change.old}") + "  " +
                                                change.value.replace("\r","␍"), Modifier.fillMaxWidth().padding(8.dp), style = mono)
                                        }
                                    }
                                }
                            }
                            if (diff.isNotEmpty()) FilledTonalButton({
                                val target = requireNotNull(version)
                                scope.launch {
                                    try {
                                        val fresh = withContext(Dispatchers.IO) { check(allowed()); store.open(folder,target.path) }
                                        check(allowed() && fresh.text == target.text && (other ?: current) == target)
                                        replace(fresh.text)
                                        close()
                                    } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
                                }
                            }, Modifier.fillMaxWidth()) { Text(uiText("Use as draft")) }
                        }
                    }
                } else {
                    OutlinedTextField(term, { term = it.take(120) }, Modifier.fillMaxWidth(),
                        singleLine = true, label = { Text(uiText("Find in all files")) })
                    FilterChip(exact, { exact = !exact }, label = { Text(uiText("Match case")) })
                    val found = results
                    if (found == null && term.isNotBlank() && !failed) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (found != null) {
                        Text(uiText("Results") + " · " + found.hits.size + (if (found.truncated) "+" else "") +
                            if (found.skipped > 0) " · " + uiText("Skipped") + " " + found.skipped else "")
                        LazyColumn(Modifier.weight(1f)) {
                            items(found.hits) { hit ->
                                Surface({ open(hit.path, hit) }, Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(vertical = 10.dp)) {
                                        Text(hit.path + " · " + hit.line, color = MaterialTheme.colorScheme.primary)
                                        Text(hit.snippet, style = mono)
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}
