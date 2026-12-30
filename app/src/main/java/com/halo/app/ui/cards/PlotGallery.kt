package com.halo.app.ui.cards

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
import androidx.compose.foundation.horizontalScroll
import com.halo.app.data.workspace.WorkspaceCsv
import com.halo.app.data.workspace.WorkspaceTextFormat
import com.halo.app.ui.toolkit.HaloRecordAuthority

internal val plotPresets = listOf(
    "Wave" to SAMPLE_PLOT,
    "Line" to "function plot(x, a, b) { return a*x + b; }",
    "Parabola" to "function plot(x, a, b) { return a*x*x + b; }",
    "Growth" to "// x 0 24 Months\n// a 0 20 4 Rate (%)\n// b 10 10000 1000 Initial\n// y Balance\nfunction plot(x, a, b) { return b * Math.pow(1+a/100, x); }",
    "Decay" to "// x 0 10 Time\n// a 0 3 1 Rate\nfunction plot(x, a) { return Math.exp(-a*x); }",
    "Distance" to "// x 0 60 Time (min)\n// a 1 130 30 Speed (km/h)\n// y Distance (km)\nfunction plot(x, a) { return a*x/60; }"
)

@Composable
internal fun PlotGallery(extra: String? = null) {
    var selected by rememberSaveableIndex()
    val options = if (extra != null) plotPresets + (uiText("Scenario") to extra) else plotPresets
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEachIndexed { index,entry ->
            FilterChip(selected == index,{ selected = index },label = { Text(uiText(entry.first)) })
        }
    }
    ChatPlot(options.getOrElse(selected) { options.first() }.second)
}

@Composable
private fun rememberSaveableIndex() = androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }

@Composable
internal fun PlotSheet(points: List<Pair<Double,Double?>>, comparison: List<Double?> = emptyList()) {
    if (!Graph.crossToolsAvailable) return
    key(points, comparison) {
        val context = LocalContext.current
        val enabled by Graph.kidsPreferences.enabled.collectAsState()
        val loaded by Graph.kidsPreferences.loadedState.collectAsState()
        val scope = rememberCoroutineScope()
        var saving by remember { mutableStateOf(false) }
        var outcome by remember { mutableStateOf<String?>(null) }
        if (loaded && !enabled && points.any { it.second != null }) {
            TextButton({
                saving = true
                scope.launch {
                    try {
                        val guard = HaloRecordAuthority.current(Graph.haloPause)
                        guard.verify(context,Graph.haloPause)
                        val two = comparison.isNotEmpty()
                        check(!two || comparison.size == points.size)
                        val headings = if (two) listOf("x", "y", "y2") else listOf("x", "y")
                        fun decimal(value: Double?) = value?.toBigDecimal()?.stripTrailingZeros()?.toPlainString().orEmpty()
                        val csv = WorkspaceCsv(listOf(headings) + points.mapIndexed { index, (x, y) ->
                            if (two) listOf(decimal(x), decimal(y), decimal(comparison[index]))
                            else listOf(decimal(x), decimal(y))
                        }).encode()
                        val saved = Graph.workspaceTextDocuments.create("Plot · " + java.time.LocalDate.now(),WorkspaceTextFormat.CSV,csv)
                        guard.verify(context,Graph.haloPause)
                        check(Graph.workspaceTextDocuments.current(saved.id,saved.revision).text == csv)
                        outcome = "Saved in Sheets"
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { outcome = "Check Sheets before retrying." }
                    finally { saving = false }
                }
            },enabled = !saving && outcome == null) { Text(uiText(outcome ?: "Save points to Sheets")) }
        }
    }
}
