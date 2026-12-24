package com.halo.app.cross

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import com.halo.app.ui.toolkit.HaloRecordAuthority
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.sync.Mutex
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

private const val MAX_COPY = 32L * 1024 * 1024
private const val MAX_BATCH = MAX_COPY * 4
private val writingFolder = Mutex()

internal fun copyName(raw: String): String {
    val name = raw.trim()
    require(name.length in 1..160 && name !in setOf(".","..") && name.none {
        it.isISOControl() || it in "/\\:" || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069'
    })
    return name
}

private data class CopySource(val uri: Uri,val name: String,val type: String,val bytes: Long,val digest: ByteArray)
private data class CopyReceipt(val status: String,val bytes: Long = 0,val name: String? = null,val elapsedMs: Long = 0)
private fun ContentResolver.details(uri: Uri): String {
    require(uri.scheme == "content")
    return requireNotNull(query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)).use {
        check(it.moveToFirst())
        copyName(it.getString(0))
    }
}
private suspend fun ContentResolver.stream(uri: Uri,limit: Long,verify: () -> Unit,
    write: (ByteArray,Int,Long) -> Unit = { _,_,_ -> }): Pair<Long,ByteArray> {
    val digest = MessageDigest.getInstance("SHA-256")
    var size = 0L
    verify()
    requireNotNull(openInputStream(uri)).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            currentCoroutineContext().ensureActive()
            verify()
            val n = input.read(buffer)
            if (n < 0) break
            require(n > 0 && size + n <= limit)
            size += n
            digest.update(buffer,0,n)
            write(buffer,n,size)
        }
    }
    verify()
    return size to digest.digest()
}

private suspend fun ContentResolver.inspectCopies(uris: List<Uri>,verify: () -> Unit): List<CopySource> {
    require(uris.size in 1..16 && uris.distinct().size == uris.size)
    var remaining = MAX_BATCH
    return uris.map { uri ->
        verify()
        val name = details(uri)
        val type = getType(uri) ?: "application/octet-stream"
        val (bytes,digest) = stream(uri,minOf(MAX_COPY,remaining),verify)
        remaining -= bytes
        CopySource(uri,name,type,bytes,digest)
    }.also { require(it.map { row -> row.name.lowercase() }.distinct().size == it.size) }
}

private suspend fun ContentResolver.copyOne(source: CopySource,dir: Uri,verify: () -> Unit,
    progress: (Long) -> Unit): CopyReceipt {
    var created: Uri? = null
    var started = false
    return try {
        verify()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(dir,DocumentsContract.getDocumentId(dir))
        requireNotNull(query(children,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)).use { names ->
            while (names.moveToNext()) {
                verify()
                if (source.name.equals(names.getString(0),true)) return CopyReceipt("Skipped · name already exists")
            }
            check(!names.extras.getBoolean(DocumentsContract.EXTRA_LOADING,false))
        }
        // Freeze the reviewed bytes before creating any external document.
        val snapshot = java.io.ByteArrayOutputStream(source.bytes.toInt())
        val (count,digest) = stream(source.uri,source.bytes,verify) { b,n,_ -> snapshot.write(b,0,n) }
        check(count == source.bytes && digest.contentEquals(source.digest))
        verify()
        started = true
        val destination = requireNotNull(DocumentsContract.createDocument(this,dir,source.type,source.name))
        check(destination != source.uri)
        created = destination
        verify()
        val display = details(destination)
        val buffer = snapshot.toByteArray()
        val startedAt = android.os.SystemClock.elapsedRealtime()
        requireNotNull(openOutputStream(destination,"wt")).use { output ->
            var offset = 0
            while (offset < buffer.size) {
                currentCoroutineContext().ensureActive()
                verify()
                val chunk = minOf(65536,buffer.size-offset)
                output.write(buffer,offset,chunk)
                offset += chunk
                progress(offset.toLong())
            }
        }
        val duration = android.os.SystemClock.elapsedRealtime() - startedAt
        val (actual,hash) = stream(destination,source.bytes,verify)
        check(actual == count && hash.contentEquals(source.digest))
        CopyReceipt("Copy verified",actual,display,duration)
    } catch (e: CancellationException) { throw e }
    catch (_: Exception) {
        CopyReceipt(if (started || created != null) "Check destination · copy may be incomplete" else "Stopped before writing")
    }
}

@Composable
internal fun FolderCopies() {
    if (!Graph.crossToolsAvailable) return
    val context = LocalContext.current
    val owner = Graph.haloPause
    val resolver = context.contentResolver
    var auth by remember { mutableStateOf<HaloRecordAuthority?>(null) }
    var sources by remember { mutableStateOf(emptyList<CopySource>()) }
    var folder by remember { mutableStateOf<Uri?>(null) }
    var title by remember { mutableStateOf("") }
    var review by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var consumed by remember { mutableStateOf(false) }
    var expired by remember { mutableStateOf(false) }
    var expiresAt by remember { mutableLongStateOf(0) }
    val receipts = remember { mutableStateMapOf<Int,CopyReceipt>() }
    val scope = rememberCoroutineScope()
    val stopped = remember { AtomicBoolean(false) }
    val ready by Graph.kidsPreferences.loadedState.collectAsState()
    val kids by Graph.kidsPreferences.enabled.collectAsState()
    if (!ready || kids) return
    fun verify() {
        check(!stopped.get() && android.os.SystemClock.elapsedRealtime() < expiresAt)
        requireNotNull(auth).verify(context,owner)
    }
    fun inspect(files: List<Uri>) {
        if (files.isNotEmpty() && !busy && review && !expired && !consumed) {
            folder = null
            sources = emptyList()
            error = false
            busy = true
            scope.launch {
                try {
                    sources = withContext(Dispatchers.IO) { resolver.inspectCopies(files,::verify) }
                } catch (e: CancellationException) { throw e } catch (_: Exception) { error = true }
                finally { busy = false }
            }
        }
    }
    val select = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(),::inspect)
    val directory = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null && !expired && !consumed && review && !busy) {
            busy = true
            scope.launch {
                try {
                    val dir = DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
                    title = withContext(Dispatchers.IO) { verify(); resolver.details(dir) } + " · " + tree.authority
                    folder = dir
                } catch (e: CancellationException) { throw e } catch (_: Exception) { error = true }
                finally { busy = false }
            }
        }
    }
    OutlinedButton({
        auth = runCatching { HaloRecordAuthority.current(owner) }.getOrNull()
        expiresAt = android.os.SystemClock.elapsedRealtime() + 10 * 60_000L
        stopped.set(false)
        error = auth == null
        receipts.clear()
        consumed = false
        expired = false
        sources = emptyList()
        folder = null
        review = true
    },Modifier.fillMaxWidth()) { Text(uiText("Copy to a folder")) }
    if (review) {
        LaunchedEffect(expiresAt) {
            while (android.os.SystemClock.elapsedRealtime() < expiresAt) delay(1000)
            expired = true
            stopped.set(true)
        }
        DisposableEffect(Unit) { onDispose { stopped.set(true) } }
        Dialog({ if (!busy) review = false },properties = DialogProperties(usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(uiText("Copy to a folder"),style = MaterialTheme.typography.titleLarge)
                    Text(uiText("Choose local files or a connected Android storage provider. A cloud folder can upload copies. Up to 16 files, 32 MiB each, 128 MiB total. Access here ends after ten minutes."),
                        style = MaterialTheme.typography.bodySmall)
                    if (expired) Text(uiText("Session expired"))
                    if (error) Text(uiText("Check file names, access and size limits."),color = MaterialTheme.colorScheme.error)
                    if (!consumed && !expired) {
                        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton({
                                error = false
                                runCatching { verify(); select.launch(arrayOf("*/*")) }.onFailure { error = true }
                            },enabled = !busy) { Text(uiText("Select files")) }
                            BrowseFolder(!busy,::verify,::inspect)
                        }
                        if (sources.isNotEmpty()) OutlinedButton({
                            folder = null
                            error = false
                            runCatching { verify(); directory.launch(null) }.onFailure { error = true }
                        },enabled = !busy) { Text(uiText("Choose destination")) }
                    }
                    if (folder != null) Text(title,style = MaterialTheme.typography.titleMedium,maxLines = 2)
                    if (sources.isNotEmpty()) Text("${sources.size}  ·  ${sources.sumOf { it.bytes }} B" +
                        if (consumed) "   ·   " + uiText("Copy verified") + " ${receipts.values.count { it.status == "Copy verified" }}/${sources.size}" else "")
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    LazyColumn(Modifier.weight(1f)) {
                        itemsIndexed(sources) { index,row ->
                            val receipt = receipts[index] ?: if (consumed && !busy) CopyReceipt("Not attempted") else null
                            Row {
                                Text(receipt?.name ?: row.name,Modifier.weight(1f),style = MaterialTheme.typography.titleSmall)
                                if (!busy && !consumed) TextButton({ sources = sources - row }) { Text(uiText("Remove")) }
                            }
                            Text((receipt?.let { uiText(it.status) + " · " + it.bytes + " / " } ?: "") + row.bytes + " B")
                            if (receipt != null && receipt.elapsedMs >= 100 && receipt.bytes > 0) {
                                Text(uiText("Write speed") + "  " + (receipt.bytes * 1000 / receipt.elapsedMs / 1024) + " KiB/s",
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            HorizontalDivider(Modifier.padding(vertical = 8.dp))
                        }
                    }
                    val dir = folder
                    if (!consumed && !expired && dir != null && sources.isNotEmpty()) Button({
                        if (writingFolder.tryLock()) {
                            consumed = true
                            busy = true
                            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                                try {
                                    for ((index,row) in sources.withIndex()) {
                                        if (stopped.get()) break
                                        receipts[index] = CopyReceipt("Checking")
                                        val receipt = withContext(Dispatchers.IO) {
                                            resolver.copyOne(row,dir,::verify) { count -> receipts[index] = CopyReceipt("Writing",count) }
                                        }
                                        receipts[index] = receipt
                                        if (receipt.status != "Copy verified" && !receipt.status.startsWith("Skipped")) break
                                    }
                                } finally { writingFolder.unlock(); busy = false }
                            }
                        } else error = true
                    },enabled = !busy,modifier = Modifier.fillMaxWidth()) { Text(uiText("Confirm copies") + " · " + sources.size) }
                    TextButton({ if (busy) { stopped.set(true); expired = true } else review = false }) {
                        Text(uiText(if (busy) "Stop" else "Close"))
                    }
                }
            }
        }
    }
}
