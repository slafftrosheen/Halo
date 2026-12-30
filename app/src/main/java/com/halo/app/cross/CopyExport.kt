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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.halo.app.ui.toolkit.HaloRecordAuthority
import android.net.Uri

private class PendingCopy(val authority: HaloRecordAuthority, val bytes: ByteArray)

@Composable
internal fun ExportCopy(bytes: ByteArray?, name: String, mime: String, source: Uri? = null,
    label: String = "Save a copy",checkSource: () -> Unit = {},onBusy: (Boolean) -> Unit = {},
    originals: Set<Uri> = emptySet(),checkBoundary: suspend () -> Unit = {},checkRevision: suspend () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pending by remember { mutableStateOf<PendingCopy?>(null) }
    var writing by remember { mutableStateOf(false) }
    var uncertain by remember(bytes) { mutableStateOf(false) }
    var outcome by remember(bytes) { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        val ticket = pending
        pending = null
        if (uri != null && ticket != null && ticket.bytes === bytes) {
            writing = true
            scope.launch {
                try {
                    outcome = withContext(Dispatchers.IO) {
                        val resolver = context.contentResolver
                        val task = currentCoroutineContext()
                        suspend fun verify() {
                            task.ensureActive()
                            ticket.authority.verify(context,Graph.haloPause)
                            checkSource()
                            checkRevision()
                            ticket.authority.verify(context,Graph.haloPause)
                        }
                        verify()
                        checkBoundary()
                        verify()
                        require(uri.scheme == "content" && uri != source && uri !in originals)
                        requireNotNull(resolver.openOutputStream(uri,"wt")).use { stream ->
                            verify()
                            var written = 0
                            while (written < ticket.bytes.size) {
                                verify()
                                val chunk = minOf(65536,ticket.bytes.size-written)
                                stream.write(ticket.bytes,written,chunk)
                                written += chunk
                            }
                        }
                        verify()
                        val checked = runCatching {
                            requireNotNull(resolver.openInputStream(uri)).use { input ->
                                val buffer = ByteArray(16384)
                                var offset = 0
                                while (offset < ticket.bytes.size) {
                                    task.ensureActive()
                                    val count = input.read(buffer,0,minOf(buffer.size,ticket.bytes.size-offset))
                                    require(count > 0 && (0 until count).all { ticket.bytes[offset+it] == buffer[it] })
                                    offset += count
                                }
                                require(input.read() == -1)
                            }
                        }.isSuccess
                        verify()
                        checkBoundary()
                        verify()
                        if (checked) "Copy verified" else "Written. Check the destination before using the copy."
                    }
                    uncertain = outcome != "Copy verified"
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { uncertain = true; outcome = "Could not verify the copy. Check the destination." }
                finally { writing = false; onBusy(false) }
            }
        } else onBusy(false)
    }
    Button({
        try {
            val authority = HaloRecordAuthority.current(Graph.haloPause)
            authority.verify(context,Graph.haloPause)
            checkSource()
            onBusy(true)
            pending = PendingCopy(authority,requireNotNull(bytes))
            outcome = null
            picker.launch(name)
        } catch (_: Exception) { pending = null; onBusy(false); outcome = "Unable to open the file picker." }
    },Modifier.fillMaxWidth().heightIn(min = 50.dp),enabled = !uncertain && pending == null && !writing && bytes != null) {
        Text(uiText(label))
    }
    outcome?.let { Text(uiText(it),style = MaterialTheme.typography.bodySmall) }
}
