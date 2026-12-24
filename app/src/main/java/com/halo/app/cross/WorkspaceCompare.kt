package com.halo.app.cross

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.language.uiText
import com.halo.app.di.ManualDependencyGraph as Graph
import kotlinx.coroutines.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.text.font.FontFamily
import com.halo.app.data.workspace.PreviewFormats
import com.halo.app.data.workspace.WorkspaceFile
import com.halo.app.data.workspace.WorkspaceFileAvailability
import com.halo.app.ui.toolkit.loadAlbumBitmap
import com.halo.app.wasm.LineChange
import com.halo.app.wasm.changedLines

private fun WorkspaceFile.comparable() = version != null && uri.scheme == "content" &&
    availability in setOf(WorkspaceFileAvailability.AVAILABLE,WorkspaceFileAvailability.OWNED_LOCAL) &&
    (mimeType.startsWith("image/") || PreviewFormats.text(displayName,mimeType))

@Composable
internal fun CompareSources(files: List<WorkspaceFile>) {
    if (!Graph.crossToolsAvailable) return
    var open by remember { mutableStateOf(false) }
    val ready by Graph.kidsPreferences.loadedState.collectAsState()
    val child by Graph.kidsPreferences.enabled.collectAsState()
    if (!ready || child) return
    val pool = remember(files) { files.filter { it.comparable() } }
    if (pool.size < 2) return
    TextButton({ open = true }) { Text(uiText("Compare files")) }
    if (open) {
        val context = LocalContext.current
        var sources by remember { mutableStateOf(listOf<WorkspaceFile>()) }
        var filter by remember { mutableStateOf("") }
        val fresh = sources.all { file -> pool.any { it.objectId == file.objectId && it.uri == file.uri && it.version == file.version } }
        Dialog({ open = false },properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row {
                        TextButton({ open = false }) { Text(uiText("Close")) }
                        TextButton({ sources = emptyList() }) { Text(uiText("Reset")) }
                    }
                    sources.forEachIndexed { index,file ->
                        Text("${index + 1}   ${file.displayName}",style = MaterialTheme.typography.titleMedium)
                    }
                    if (!fresh) Text(uiText("Source changed. Choose the files again."))
                    else if (sources.size < 2) {
                        val image = sources.firstOrNull()?.mimeType?.startsWith("image/")
                        OutlinedTextField(filter,{ filter = it.take(100) },Modifier.fillMaxWidth(),
                            label = { Text(uiText("Find files")) },singleLine = true)
                        LazyColumn(Modifier.weight(1f)) {
                            items(pool.filter { file -> file !in sources && file.displayName.contains(filter,true) &&
                                (image == null || image == file.mimeType.startsWith("image/")) }) { file ->
                                TextButton({ sources = sources + file; filter = "" },Modifier.fillMaxWidth()) { Text(file.displayName) }
                            }
                        }
                    } else key(sources) {
                        val image = sources.first().mimeType.startsWith("image/")
                        var diff by remember { mutableStateOf<List<LineChange>?>(null) }
                        var images by remember { mutableStateOf<List<android.graphics.Bitmap>?>(null) }
                        var failed by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) {
                            try {
                                if (image) images = withContext(Dispatchers.IO) {
                                    sources.map { requireNotNull(loadAlbumBitmap(context,it.uri,1800)) }
                                } else diff = withContext(Dispatchers.IO) {
                                    val strings = sources.map { file ->
                                        requireNotNull(context.contentResolver.openInputStream(file.uri)).use { input ->
                                            val buffer = ByteArray(65537)
                                            var length = 0
                                            while (length < buffer.size) {
                                                ensureActive()
                                                val n = input.read(buffer,length,buffer.size-length)
                                                if (n < 0) break
                                                require(n > 0)
                                                length += n
                                            }
                                            require(length <= 65536)
                                            buffer.decodeToString(0,length,throwOnInvalidSequence = true).also { require('\u0000' !in it) }
                                        }
                                    }
                                    changedLines(strings.first(),strings.last())
                                }
                            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
                        }
                        if (failed) Text(uiText("Choose two readable images or UTF-8 files up to 64 KiB."))
                        else if (image) {
                            val pair = images
                            if (pair != null) PictureStudio(pair[1],sources[1].uri,pair[0],{ sources = emptyList() },initialTab = 2)
                            else LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            val changes = diff
                            if (changes == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else {
                                val plus = changes.count { it.new != null }
                                Text(if (changes.isEmpty()) uiText("Identical") else "+$plus  −${changes.size-plus}")
                                LazyColumn(Modifier.weight(1f)) {
                                    items(changes) { line ->
                                        Surface(color = if (line.new == null) MaterialTheme.colorScheme.errorContainer
                                            else MaterialTheme.colorScheme.primaryContainer) {
                                            Text((line.new?.let { "+$it" } ?: "−${line.old}") + "  " + line.value.replace("\r","␍"),
                                                Modifier.fillMaxWidth().padding(8.dp),fontFamily = FontFamily.Monospace)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
