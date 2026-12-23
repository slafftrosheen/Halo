package com.halo.app.ui.screens.devices

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.shell.HaloScreenLauncher

internal val glassesCompanionTools = listOf(
    "record" to R.string.cyan_notes, "translate" to R.string.cyan_translate,
    "scan" to R.string.cyan_scan, "magnifier" to R.string.cyan_zoom,
    "album" to R.string.cyan_album, "planner" to R.string.cyan_tasks,
)

@Composable
internal fun GlassesCompanionTools(enabled: Boolean) {
    var open by remember(enabled) { mutableStateOf(false) }
    val context = LocalContext.current
    OutlinedButton({ open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text(stringResource(R.string.cyan_companion))
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.cyan_companion)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.cyan_help), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                glassesCompanionTools.forEach { (route, label) ->
                    TextButton({
                        open = false
                        HaloScreenLauncher.dispatch(context, route)
                    }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                        Text(stringResource(label), Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(uiText("Close")) } })
}
