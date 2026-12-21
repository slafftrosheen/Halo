package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import com.halo.app.R
import com.halo.app.di.SheetReviewBinding
import com.halo.app.ui.toolkit.SheetChartInspector
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.halo.app.data.workspace.SheetChartKind
import com.halo.app.language.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun List<HomeReplyAction>.hasSheetOperation() = any { it.toolId in setOf(SHEET_CHART, SHEET_SAVE, SHEET_STATUS) }

@Composable
internal fun HomeSheetReview(response: PresentedAssistantResponse, enabled: Boolean, model: HomeViewModel, latest: Boolean = true) {
    key(response) { SheetReviewContent(response, enabled, model, latest) }
}

@Composable
private fun SheetReviewContent(response: PresentedAssistantResponse, enabled: Boolean, model: HomeViewModel, latest: Boolean) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(latest) }
    var review by remember { mutableStateOf<HomeSheetEvidence?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var attempted by remember { mutableStateOf(false) }
    var kind by remember { mutableStateOf(SheetChartKind.BAR) }
    var title by remember { mutableStateOf("") }
    var series by remember { mutableStateOf("") }
    var initialized by remember { mutableStateOf(false) }
    LaunchedEffect(expanded) {
        if (!expanded) { review = null; return@LaunchedEffect }
        try {
            review = model.reviewedSheet(response)
            review?.let {
                if (!initialized) {
                    kind = it.kind ?: SheetChartKind.BAR
                    title = it.labels.chartTitle.orEmpty()
                    series = it.labels.seriesName.orEmpty()
                    initialized = true
                }
            }
            if (review == null) message = "No verified chart receipt is available for this reply."
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { message = "Chart review is unavailable." }
    }
    if (!expanded) {
        TextButton({ expanded = true }, enabled = enabled) { Text(uiText("Review sheet report")) }
        return
    }
    val source = review
    if (source == null) {
        if (message == null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else TextButton({ expanded = false }) { Text(uiText(message.orEmpty())) }
        return
    }
    var edit by remember { mutableStateOf(false) }
    val labels = com.halo.app.data.workspace.SheetReportLabels(title.trim().ifEmpty { null }, series.trim().ifEmpty { null })
    val editable = enabled && !busy && !attempted && source.state == "PREVIEW"
    if (latest && source.state == "PREVIEW" && !attempted) {
        DisposableEffect(kind, labels, source) {
            val style = SheetReviewBinding.Style(requireNotNull(response.turnId), response.conversationId, source.selection, kind, labels)
            SheetReviewBinding.show(style)
            onDispose { SheetReviewBinding.clear(style) }
        }
    }
    fun act(save: Boolean) {
        if (busy || !enabled || (save && !editable)) return
        busy = true
        if (save) attempted = true
        scope.launch { try { message = model.sheetAction(response, source, kind, save, labels) } finally { busy = false } }
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(title.ifBlank { uiText("Sheet report") }, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            TextButton({ expanded = false }, enabled = !busy) { Text(uiText("Close")) }
        }
        source.chart?.let { chart ->
            if (chart.points.isEmpty()) Text(uiText("The selected range contains no numbers."))
            else {
                if (source.state == "PREVIEW") Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SheetChartKind.entries.forEach { style ->
                        FilterChip(kind == style, { kind = style }, enabled = editable,
                            label = { Text(uiText(if (style == SheetChartKind.LINE) "Line" else "Bar")) })
                    }
                    TextButton({ edit = !edit }, enabled = editable) { Text(uiText(if (edit) "Done" else "Edit")) }
                }
                if (edit) {
                    OutlinedTextField(title, { if (it.length <= 80 && it.none(Char::isISOControl)) title = it }, enabled = editable,
                        label = { Text(uiText("Chart title")) }, singleLine = true)
                    OutlinedTextField(series, { if (it.length <= 80 && it.none(Char::isISOControl)) series = it }, enabled = editable,
                        label = { Text(uiText("Series name")) }, singleLine = true)
                }
                SheetChartInspector(chart, kind == SheetChartKind.LINE, series)
            }
        }
        if (source.state == "PREVIEW" && !source.chart?.points.isNullOrEmpty() && !attempted)
            Button({ act(true) }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = editable) {
                Text(uiText("Save report to Notebook"))
            }
        when (source.state) {
            "NO_RECEIPT" -> Text(uiText("No saved receipt was found. Do not repeat an uncertain save."))
            "UNAVAILABLE" -> Text(uiText("The saved report is unavailable."))
        }
        TextButton({ act(false) }, enabled = enabled && !busy) {
            Text(if (source.reportId == null) uiText("Check report status") else stringResource(R.string.flow_open_report))
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        message?.let { Text(uiText(it)) }
    }
}
