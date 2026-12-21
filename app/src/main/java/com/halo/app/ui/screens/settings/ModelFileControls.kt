package com.halo.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.icons.HaloIconBadge
import com.halo.providers.litert.models.DownloadState
import com.halo.providers.litert.models.LocalModelDescriptor

@Composable
internal fun ModelShelfHeading(art: Int, title: String, subtitle: String? = null) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        HaloIconBadge(art, 44.dp)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun ModelCapabilityFilter(current: LocalModelUse, onChoose: (LocalModelUse) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { expanded = true }) {
            HaloIcon(R.drawable.halo_ic_filter, stringResource(R.string.learnhub_mem_filters),
                Modifier.size(20.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.size(8.dp))
            Text(uiText(current.label))
        }
        DropdownMenu(expanded, { expanded = false }) {
            LocalModelUse.entries.filterNot { it == LocalModelUse.TOOLS }.forEach { use ->
                DropdownMenuItem(text = { Text(uiText(use.label)) },
                    trailingIcon = { if (current == use) HaloIcon(R.drawable.halo_ic_check, uiText("Selected")) },
                    onClick = { expanded = false; onChoose(use) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadScopeControls(selected: DownloadScope, onSelect: (DownloadScope) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DownloadScope.entries.forEach { option ->
            FilterChip(selected = selected == option, onClick = { if (selected != option) onSelect(option) },
                label = { Text(stringResource(when (option) {
                    DownloadScope.ALL -> R.string.model_browse
                    DownloadScope.MINE -> R.string.model_mine
                    DownloadScope.PUBLIC -> R.string.model_public
                })) })
        }
    }
}

@Composable
internal fun ModelSizePicker(current: ModelSizeLimit, onSelect: (ModelSizeLimit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    @Composable fun label(option: ModelSizeLimit) = if (option == ModelSizeLimit.ANY)
        stringResource(R.string.beta_file_size) else stringResource(R.string.beta_file_limit, option.gb)
    androidx.compose.foundation.layout.Box {
        OutlinedButton(onClick = { expanded = true }) { Text(label(current)) }
        DropdownMenu(expanded, { expanded = false }) {
            ModelSizeLimit.entries.forEach { option ->
                DropdownMenuItem(text = { Text(label(option)) },
                    trailingIcon = { if (current == option) HaloIcon(R.drawable.halo_ic_check, uiText("Selected")) },
                    onClick = { expanded = false; onSelect(option) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TransferShortcuts(counts: Pair<Int, Int>, filter: LocalInventoryFilter,
    change: (LocalInventoryFilter) -> Unit) {
    if (counts == (0 to 0) && filter == LocalInventoryFilter.ALL) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (option in listOf(LocalInventoryFilter.TRANSFERRING, LocalInventoryFilter.ATTENTION)) {
            val active = option == LocalInventoryFilter.TRANSFERRING
            val count = if (active) counts.first else counts.second
            if (count > 0 || filter == option) {
                FilterChip(filter == option, { change(if (filter == option) LocalInventoryFilter.ALL else option) },
                    label = { Text(stringResource(if (active) R.string.beta_in_progress else R.string.beta_attention, count)) })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModelResultsActions(count: Int, filtered: Boolean, showResults: () -> Unit, clearFilters: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (count > 0) OutlinedButton(onClick = showResults) {
            Text(stringResource(R.string.model_show_results, count))
        }
        if (filtered) TextButton(onClick = clearFilters) { Text(uiText("Clear filters")) }
    }
}

internal data class ModelRemoval(
    val id: String,
    val name: String,
    val file: LocalModelDescriptor?,
    val transfer: DownloadState?,
    val partial: Boolean = false,
) {
    fun stillApplies(current: LocalModelDescriptor?, state: DownloadState?): Boolean {
        if (file != current || transfer != state || transferPriority(state) == 0) return false
        if (!partial) return current != null && current.id == id
        return state.hasSavedPartial()
    }
}

@Composable
internal fun ModelRemovalDialog(request: ModelRemoval, selected: Boolean, blocked: Boolean,
    onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val action = uiText(if (request.partial) "Discard partial" else "Delete")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(request.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if (request.partial) R.string.model_discard_warning else R.string.model_delete_warning))
                if (selected && !request.partial) Text(stringResource(R.string.model_selected_warning))
                if (blocked) Text(stringResource(R.string.model_busy_warning))
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = !blocked) { Text(action, color = if (blocked)
                androidx.compose.ui.graphics.Color.Unspecified else MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(uiText("Cancel")) } },
    )
}
