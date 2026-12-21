package com.halo.app.ui.screens.settings

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ai.LocalModelDeviceFit
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloIcon
import com.halo.providers.litert.models.DownloadState
import com.halo.providers.litert.models.LiteRtArtifactTask
import com.halo.providers.litert.models.LiteRtCatalogModel

// Keep the full card list in place. The overview never selects a runtime or starts a transfer.
internal fun comparisonOrder(models: List<LiteRtCatalogModel>, smallestFirst: Boolean) =
    if (smallestFirst) models.sortedBy { it.expectedBytes } else models

internal fun catalogScrollIndex(models: List<LiteRtCatalogModel>, id: String): Int? =
    models.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.plus(1) // browse_controls

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ModelQuickList(
    models: List<LiteRtCatalogModel>,
    states: Map<String, DownloadState>,
    validIds: Set<String>,
    capacity: LocalModelCapacity,
    close: () -> Unit,
    onInspect: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        ModelQuickListContent(models, states, validIds, capacity, close, onInspect)
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
internal fun ModelQuickListContent(
    models: List<LiteRtCatalogModel>,
    states: Map<String, DownloadState>,
    validIds: Set<String>,
    capacity: LocalModelCapacity,
    close: () -> Unit,
    onInspect: (String) -> Unit,
) {
    var smallestFirst by rememberSaveable { mutableStateOf(false) }
    val list = rememberLazyListState()
    LaunchedEffect(smallestFirst) { list.scrollToItem(0) }
    val scheme = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxWidth(), state = list, contentPadding = PaddingValues(horizontal = 16.dp)) {
        stickyHeader(key = "title") {
            Surface(color = scheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.model_quick_list), Modifier.weight(1f).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge)
                    IconButton(onClick = close) { HaloIcon(R.drawable.halo_ic_close, uiText("Close")) }
                }
            }
        }
        item(key = "overview") {
            Text(stringResource(R.string.model_quick_hint), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!smallestFirst, { smallestFirst = false }, label = { Text(stringResource(R.string.model_browse_order)) })
                FilterChip(smallestFirst, { smallestFirst = true }, label = { Text(stringResource(R.string.model_smallest_first)) })
            }
        }
        items(comparisonOrder(models, smallestFirst), key = { it.id }) { model ->
            val installed = model.id in validIds
            val transfer = states[model.id]
            val state = when {
                transfer is DownloadState.Failed -> stringResource(R.string.model_quick_failed)
                transfer is DownloadState.Paused -> uiText("Download paused")
                transferPriority(transfer) == 0 -> uiText("In progress")
                installed -> uiText("Downloaded")
                model.requiresLicenseAcceptance -> stringResource(R.string.model_access_required)
                model.directDownloadAllowed -> stringResource(R.string.model_public)
                else -> uiText("Import")
            }
            val fit = LocalModelDeviceFit.assess(model.expectedBytes, capacity.freeStorage, capacity.availMem,
                capacity.totalMem, model.minDeviceRamGb, installed = installed)
            val features = buildList {
                if (model.task == LiteRtArtifactTask.EMBEDDING) add(uiText("Embeddings / search"))
                else add(uiText("Text"))
                if (model.supportsVision) add(uiText("Vision"))
                if (model.supportsAudio) add(uiText("Audio"))
            }
            HorizontalDivider()
            Surface(onClick = { onInspect(model.id) }, color = scheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(model.displayName, style = MaterialTheme.typography.titleSmall)
                        Text(modelFileSize(model.expectedBytes) + " · " + features.joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium)
                        Text(state, style = MaterialTheme.typography.labelLarge,
                            color = if (transfer is DownloadState.Failed) scheme.error else scheme.primary)
                        if (transferPriority(transfer) == 2) {
                            Text(uiText(fit.label), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                    }
                    HaloIcon(R.drawable.halo_control_chevron_right, null, tint = scheme.onSurfaceVariant)
                }
            }
        }
    }
}
