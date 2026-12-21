package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.halo.app.data.workspace.SheetChartKind
import com.halo.app.data.workspace.sheetColumnName
import com.halo.app.language.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun List<HomeReplyAction>.hasSheetOperation() = any { it.toolId in setOf(SHEET_CHART, SHEET_SAVE, SHEET_STATUS) }

@Composable
internal fun HomeSheetReview(response: PresentedAssistantResponse, enabled: Boolean, model: HomeViewModel) {
    key(response) { SheetReviewContent(response, enabled, model) }
}

@Composable
private fun SheetReviewContent(response: PresentedAssistantResponse, enabled: Boolean, model: HomeViewModel) {
    val scope = rememberCoroutineScope()
    var review by remember { mutableStateOf<HomeSheetEvidence?>(null) }
    var kind by remember { mutableStateOf(SheetChartKind.BAR) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var attempted by remember { mutableStateOf(false) }
    TextButton(enabled = enabled && !busy, onClick = {
        busy = true
        scope.launch {
            try {
                review = model.reviewedSheet(response)
                kind = review?.kind ?: kind
                message = if (review == null) "No verified chart receipt is available for this reply." else null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { message = "Chart review is unavailable." }
            finally { busy = false }
        }
    }) { Text(uiText("Review sheet report")) }
    if (review == null) message?.let { Text(uiText(it)) }
    val source = review ?: return
    var title by remember(source) { mutableStateOf(source.labels.chartTitle.orEmpty()) }
    var series by remember(source) { mutableStateOf(source.labels.seriesName.orEmpty()) }
    val labels = com.halo.app.data.workspace.SheetReportLabels(title.trim().ifEmpty { null }, series.trim().ifEmpty { null })
    fun act(save: Boolean) {
        if (busy || !enabled) return
        busy = true
        if (save) attempted = true
        scope.launch { try { message = model.sheetAction(response, source, kind, save, labels) } finally { busy = false } }
    }
    AlertDialog(onDismissRequest = { if (!busy) review = null }, title = { Text(uiText("Sheet report")) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            val col = sheetColumnName(source.selection.column)
            Text(uiText("Sheet %1\$s · revision %2\$s", source.selection.noteId, source.selection.revision))
            Text(uiText("Selected cells: %1\$s", source.selection.rows.joinToString { "$col${it + 1}" }))
            val editable = enabled && !busy && !attempted && source.state == "PREVIEW"
            OutlinedTextField(title, { if (it.length <= 80 && it.none(Char::isISOControl)) title = it }, enabled = editable,
                label = { Text(uiText("Chart title")) }, singleLine = true)
            OutlinedTextField(series, { if (it.length <= 80 && it.none(Char::isISOControl)) series = it }, enabled = editable,
                label = { Text(uiText("Series name")) }, singleLine = true)
            source.chart?.let { chart ->
                if (chart.points.isEmpty()) Text(uiText("The selected range contains no numbers."))
                else {
                    Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.astra_total,
                        chart.points.sumOf { it.value }.stripTrailingZeros().toPlainString()), style = MaterialTheme.typography.titleLarge)
                    val skipped = source.selection.rows - chart.points.map { it.row }.toSet()
                    if (skipped.isNotEmpty()) Text(androidx.compose.ui.res.stringResource(com.halo.app.R.string.astra_skipped,
                        skipped.joinToString { "$col${it + 1}" }))
                    com.halo.app.ui.toolkit.SheetChartPlot(chart.points.map { it.value.toDouble() }, kind == SheetChartKind.LINE)
                    Text(chart.points.joinToString("\n") { "$col${it.row + 1}: ${it.value.toPlainString()}" })
                }
            }
            if (source.state == "PREVIEW") SheetChartKind.entries.forEach { style ->
                FilterChip(kind == style, { kind = style }, enabled = enabled && !busy && !attempted,
                    label = { Text(uiText(if (style == SheetChartKind.LINE) "Line" else "Bar")) })
            } else source.kind?.let { Text(uiText(if (it == SheetChartKind.LINE) "Line" else "Bar")) }
            when (source.state) {
                "SAVED" -> Text(uiText("Notebook report: %1\$s", source.reportId.orEmpty()))
                "NO_RECEIPT" -> Text(uiText("No saved receipt was found. Do not repeat an uncertain save."))
                "UNAVAILABLE" -> Text(uiText("The saved report is unavailable."))
            }
            TextButton(enabled = enabled && !busy, onClick = { act(false) }) {
                Text(uiText(if (source.reportId == null) "Check report status" else "Revise or export in Notebook"))
            }
            message?.let { Text(uiText(it)) }
        }
    }, confirmButton = {
        if (source.state == "PREVIEW" && !source.chart?.points.isNullOrEmpty()) TextButton(
            enabled = enabled && !busy && !attempted, onClick = { act(true) }) { Text(uiText("Save report to Notebook")) }
    }, dismissButton = { TextButton(enabled = !busy, onClick = { review = null }) { Text(uiText("Close")) } })
}
