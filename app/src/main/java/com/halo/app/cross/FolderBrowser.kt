package com.halo.app.cross

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.halo.app.language.uiText
import kotlinx.coroutines.*

private data class Entry(val uri: Uri,val title: String,val bytes: Long?)

private suspend fun ContentResolver.directoryEntries(tree: Uri,verify: () -> Unit): List<Entry> {
    verify()
    require(tree.scheme == "content")
    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
    val columns = arrayOf(Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE,Document.COLUMN_SIZE)
    val rows = linkedMapOf<Uri,Entry>()
    requireNotNull(query(children,columns,null,null,null)).use { cursor ->
        while (cursor.moveToNext()) {
            currentCoroutineContext().ensureActive()
            verify()
            require(cursor.position < 2000)
            if (cursor.getString(2) == Document.MIME_TYPE_DIR) continue
            val name = runCatching { copyName(cursor.getString(1)) }.getOrNull() ?: continue
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree,cursor.getString(0))
            val bytes = if (cursor.isNull(3)) null else cursor.getLong(3).takeIf { it >= 0L }
            rows[uri] = Entry(uri,name,bytes)
        }
        check(!cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING,false))
    }
    verify()
    return rows.values.sortedBy { it.title.lowercase() }
}

/** Browse a single user-selected directory. Read file contents only after selection. */
@Composable
internal fun BrowseFolder(enabled: Boolean,verify: () -> Unit,choose: (List<Uri>) -> Unit) {
    val context = LocalContext.current
    var folder by remember { mutableStateOf<Uri?>(null) }
    var error by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { value ->
        if (enabled && value != null && runCatching { verify() }.isSuccess) folder = value
    }
    OutlinedButton({
        error = runCatching { verify(); picker.launch(null) }.isFailure
    },enabled = enabled) { Text(uiText("Browse folder")) }
    if (error) Text(uiText("Unable to open the file picker."))
    val tree = folder
    if (enabled && tree != null) {
        var entries by remember(tree) { mutableStateOf<List<Entry>?>(null) }
        var filter by remember(tree) { mutableStateOf("") }
        var chosen by remember(tree) { mutableStateOf(emptySet<Uri>()) }
        var retry by remember { mutableIntStateOf(0) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(tree,retry) {
            failed = false
            try {
                entries = withContext(Dispatchers.IO) { context.contentResolver.directoryEntries(tree,verify) }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { failed = true }
        }
        val visible = remember(entries,filter) { entries.orEmpty().filter { it.title.contains(filter,true) } }
        Dialog({ folder = null },properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tree.authority.orEmpty(),style = MaterialTheme.typography.titleMedium)
                    Text(uiText("Files in this folder only. Select up to 16 to review."),style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(filter,{ filter = it.take(100) },Modifier.fillMaxWidth(),singleLine = true,
                        label = { Text(uiText("Find files")) })
                    if (failed) {
                        Text(uiText("Check access or choose a smaller folder."),color = MaterialTheme.colorScheme.error)
                        TextButton({ retry++ }) { Text(uiText("Try again")) }
                    } else if (entries == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    else if (visible.isEmpty()) Text(uiText("No matching files"))
                    LazyColumn(Modifier.weight(1f)) {
                        items(visible,key = { it.uri.toString() }) { entry ->
                            val checked = entry.uri in chosen
                            val canAdd = (entry.bytes ?: 0L) <= 32L*1024*1024 && (checked || chosen.size < 16)
                            Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).toggleable(checked,enabled = canAdd,role = Role.Checkbox,
                                onValueChange = { chosen = if (it) chosen + entry.uri else chosen - entry.uri }),
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked,null,enabled = canAdd)
                                Column(Modifier.weight(1f).padding(10.dp)) {
                                    Text(entry.title)
                                    entry.bytes?.let { Text("$it B",style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                    Row {
                        TextButton({ folder = null }) { Text(uiText("Cancel")) }
                        Button({ folder = null; choose(chosen.toList()) },enabled = chosen.isNotEmpty(),modifier = Modifier.weight(1f)) {
                            Text(uiText("Review") + " · " + chosen.size)
                        }
                    }
                }
            }
        }
    }
}
