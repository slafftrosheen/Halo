package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.workspace.ReportComparison
import com.halo.app.data.workspace.SheetChartData
import com.halo.app.di.ManualDependencyGraph as Graph
import com.halo.app.language.uiText
import com.halo.app.ui.toolkit.requireAdultToolkit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun ReportSourceBar(id: String, revision: Long, open: (String, Long, Int, IntArray) -> Unit, pdf: (() -> Unit)?) {
    key(id, revision) { ReportSourceContent(id, revision, open, pdf) }
}

@Composable
private fun ReportSourceContent(id: String, revision: Long, open: (String, Long, Int, IntArray) -> Unit, pdf: (() -> Unit)?) {
    val context = LocalContext.current
    val owner = Graph.workspaceTextDocuments.sheetReports
    val scope = rememberCoroutineScope()
    var review by remember { mutableStateOf<ReportComparison?>(null) }
    var unavailable by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(id, revision) {
        try {
            review = owner.compare(id)?.takeIf { it.revision == revision }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { unavailable = true }
    }
    if (unavailable) Text(stringResource(R.string.astra_unavailable), Modifier.padding(horizontal = 16.dp))
    val proposal = review ?: return
    fun total(data: SheetChartData) = if (data.points.isEmpty()) "—" else data.points.sumOf { it.value }.stripTrailingZeros().toPlainString()
    val comparison = "Σ ${total(proposal.previous)} → ${total(proposal.latest)}"
    fun perform(write: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val family = requireAdultToolkit(context)
                if (write) owner.refresh(proposal) { requireAdultToolkit(context, family) }
                else {
                    check(owner.compare(id) == proposal)
                    val source = proposal.latest.selection
                    val route = Graph.workspaceContinuity.sheetRoute(source.noteId, source.revision)
                    requireAdultToolkit(context, family)
                    // A change of revision requires fresh selection. Do not silently include hidden rows.
                    val rows = source.rows.takeIf { !proposal.changed && it.last() - it.first() + 1 == it.size }
                    open(route, source.revision, source.column, rows.orEmpty().toIntArray())
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
            finally { busy = false; confirm = false }
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        TextButton({ perform(false) }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !busy) {
            Text(stringResource(R.string.astra_source, proposal.previous.selection.revision.toString()))
        }
        if (proposal.changed) TextButton({ confirm = true }, Modifier.weight(1f).heightIn(min = 48.dp),
            enabled = proposal.canRefresh && !busy && !failed) { Text(comparison) }
        if (pdf != null) FilledTonalButton(pdf, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("PDF")
        }
    }
    if (failed || proposal.changed && !proposal.canRefresh) Text(stringResource(R.string.astra_conflict))
    if (confirm) AlertDialog(onDismissRequest = { if (!busy) confirm = false },
        title = { Text(comparison) }, text = { Text(stringResource(R.string.astra_keep)) },
        confirmButton = { TextButton({ perform(true) }, enabled = !busy) { Text(uiText("Update")) } },
        dismissButton = { TextButton({ confirm = false }, enabled = !busy) { Text(uiText("Cancel")) } })
}
