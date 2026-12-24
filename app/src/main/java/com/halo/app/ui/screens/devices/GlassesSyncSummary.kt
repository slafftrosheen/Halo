package com.halo.app.ui.screens.devices

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.capture.GlassesSyncQueue
import com.halo.app.capture.SyncSummary
import com.halo.app.di.ManualDependencyGraph as Graph
import java.util.Date

@Composable
internal fun GlassesSyncSummary(deviceId: String) {
    val summaries by GlassesSyncQueue.lastSessions.collectAsStateWithLifecycle()
    val current by GlassesSyncQueue.current.collectAsStateWithLifecycle()
    val summary = summaries[deviceId] ?: return
    val kids by Graph.kidsPreferences.enabled.collectAsStateWithLifecycle()
    val loaded by Graph.kidsPreferences.loadedState.collectAsStateWithLifecycle()
    if (!loaded || kids || current?.batch?.deviceId == deviceId || Graph.isHaloPaused()) return
    val context = LocalContext.current
    SyncSummaryCard(summary) {
        if (Graph.glassesExportAllowed()) com.halo.app.ui.shell.HaloScreenLauncher.dispatch(context, "notebook")
    }
}

@Composable
internal fun SyncSummaryCard(summary: SyncSummary, open: () -> Unit) {
    val time = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(Date(summary.finished))
    val outcome = when (summary.phase) {
        "FAILED" -> R.string.gl_summary_failed
        "CANCELLED" -> R.string.gl_summary_stop
        "PARTIAL" -> R.string.gl_summary_partial
        else -> R.string.gl_summary_done
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(outcome, time), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.gl_summary_count, summary.added, summary.existing),
                style = MaterialTheme.typography.bodyMedium)
            if (summary.finishedQuiet) Text(stringResource(R.string.gl_burst_done), style = MaterialTheme.typography.bodySmall)
            if (summary.skipped + summary.failed + summary.trash > 0) Text(
                stringResource(R.string.gl_summary_other, summary.skipped, summary.failed, summary.trash),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (summary.added + summary.existing > 0)
                TextButton(open) { Text(stringResource(R.string.device_files_library)) }
        }
    }
}
