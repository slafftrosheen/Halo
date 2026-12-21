package com.halo.app.ui.screens.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ai.ProviderControlRow
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.sdk.provider.AiExecutionLocation

@Composable
internal fun ChatProviderPicker(
    rows: List<ProviderControlRow>,
    selected: String?,
    onSelect: (String) -> Boolean,
    onSettings: (String) -> Unit,
    onDismiss: () -> Unit,
    onModels: ((String) -> Unit)? = null,
) {
    var failed by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.chat_choose_provider)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.chat_provider_notice), style = MaterialTheme.typography.bodyMedium)
                if (failed) Text(stringResource(R.string.chat_provider_changed), color = MaterialTheme.colorScheme.error)
                if (rows.isEmpty()) Text(stringResource(R.string.chat_provider_empty))
                rows.sortedBy { it.descriptor.location.ordinal }.groupBy { it.descriptor.location }.forEach { (location, group) ->
                    Text(stringResource(when (location) {
                        AiExecutionLocation.ON_DEVICE -> R.string.chat_provider_device
                        AiExecutionLocation.LOCAL_NETWORK -> R.string.chat_provider_network
                        AiExecutionLocation.REMOTE -> R.string.chat_provider_cloud
                    }), Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    group.sortedByDescending { it.configured }.forEach { row ->
                        val id = row.descriptor.providerId
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            TextButton(onClick = {
                                if (!row.configured) onSettings(id)
                                else if (onSelect(id)) onDismiss() else failed = true
                            }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text(row.descriptor.displayName, color = MaterialTheme.colorScheme.onSurface)
                                    val line = if (row.configured) row.lastSelectedModelId
                                        else stringResource(R.string.chat_provider_setup)
                                    if (line != null) Text(line, maxLines = 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (selected == id) HaloIcon(HaloGlyph.SUCCESS, uiText("Selected"))
                                else if (!row.configured) HaloIcon(HaloGlyph.NEXT, null)
                            }
                            if (row.configured && onModels != null) {
                                val models = uiText("Models")
                                TextButton(onClick = { onModels(id) }, modifier = Modifier.semantics {
                                    contentDescription = models + " · " + row.descriptor.displayName
                                }) { Text(models) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(uiText("Close")) } },
        dismissButton = { selected?.let { id ->
            TextButton(onClick = { onSettings(id) }) { Text(uiText("Provider setup")) }
        } })
}
