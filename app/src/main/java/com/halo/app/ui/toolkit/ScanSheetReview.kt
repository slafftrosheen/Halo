package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.*
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun scanRows(text: String): String = text.lineSequence().filter { it.isNotBlank() }.joinToString("\n") { line ->
    val cells = line.trim().split(Regex("""\t+|\s{2,}|\s+(?=[+-]?\d+(?:[.,]\d+)?$)"""))
    WorkspaceCsv(listOf(cells.map { if (it.startsWith('=')) "'$it" else it })).encode().trimEnd()
}

@Composable
internal fun ScanSheetReview(text: String, enabled: Boolean, open: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var attempted by remember { mutableStateOf(false) }
    val title = stringResource(R.string.astra_scan)
    OutlinedButton({
        if (!expanded) draft = runCatching { scanRows(text) }.getOrDefault("")
        expanded = !expanded
    }, enabled = enabled && !busy && !attempted, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(if (expanded) uiText("Cancel") else title)
    }
    if (!expanded) return
    Text(stringResource(if (text.isBlank()) R.string.astra_manual else R.string.astra_verify))
    val rows = remember(draft) { runCatching { WorkspaceCsv.parse(draft).also { it.requireValid() } }.getOrNull() }
    val valid = rows != null && draft.isNotBlank() && rows.rows.none { row -> row.any { it.trimStart().startsWith('=') } }
    OutlinedTextField(draft, { draft = it }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 7,
        enabled = !attempted, isError = draft.isNotEmpty() && !valid, label = { Text(uiText("Rows")) })
    if (valid) Text(stringResource(R.string.astra_rows, requireNotNull(rows).rows.size.toString()))
    if (attempted && !busy) Text(stringResource(R.string.astra_check_library))
    Button({
        if (!attempted) {
            attempted = true
            busy = true
            scope.launch {
                try {
                    val family = requireAdultToolkit(context)
                    val sheet = Graph.workspaceTextDocuments.create(title, WorkspaceTextFormat.CSV, requireNotNull(rows).encode())
                    Graph.workspaceMediaAiPolicy.setAccess(sheet.id, WorkspaceAiAccess.LOCAL_ONLY)
                    val route = Graph.workspaceContinuity.sheetRoute(sheet.id, sheet.revision)
                    requireAdultToolkit(context, family)
                    open(route)
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { /* An uncertain commit must be checked in the library. */ }
                finally { busy = false }
            }
        }
    }, enabled = enabled && valid && !attempted, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.sheets_create))
    }
}
