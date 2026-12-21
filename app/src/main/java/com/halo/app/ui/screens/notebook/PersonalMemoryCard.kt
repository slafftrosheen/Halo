package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.memory.MemoryPageTagEntity
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloReadAloud
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.workspace.HaloWorkspaceCard
import com.halo.sdk.provider.RemoteDataCategory

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PersonalMemoryCard(
    item: MemoryUiItem,
    tags: List<MemoryPageTagEntity>,
    simple: Boolean,
    easy: Boolean,
    onTag: (String) -> Unit,
    onReview: () -> Unit,
    onPageTool: ((MemoryPageTool) -> Unit)? = null,
) {
    val copy = memoryDetailCopy(item)
    val record = item.record
    val scheme = MaterialTheme.colorScheme
    var organizing by remember(record.id) { mutableStateOf(false) }
    val target = if (easy) 64.dp else 48.dp
    HaloWorkspaceCard {
        if (!simple) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(copy.kind, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
                Text(stringResource(R.string.personal_memory_updated, localizedMemoryDate(record.updatedAt)),
                    style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        Text(record.content, style = MaterialTheme.typography.bodyLarge)
        // Even the simple layout must distinguish an unverified import from an approved fact.
        if (item.stale || !record.userConfirmed) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                HaloIcon(HaloGlyph.WARNING, null, Modifier.size(20.dp), tint = scheme.tertiary)
                Column {
                    if (!record.userConfirmed) Text(copy.confirmation, style = MaterialTheme.typography.labelLarge)
                    if (item.stale) Text(uiText("Needs review · This memory may be outdated."),
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!simple) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (record.userConfirmed) "${copy.origin} · ${copy.confirmation}" else copy.origin,
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            Text(uiText("Where it applies") + " · " + copy.scope,
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            if (record.usageCount > 0) {
                val count = stringResource(R.string.personal_memory_usage, record.usageCount)
                val last = record.lastUsedAt?.let { stringResource(R.string.personal_memory_last, localizedMemoryDate(it)) }
                Text(listOfNotNull(count, last).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant)
            }
        }
        if (tags.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            tags.forEach { tag ->
                AssistChip(onClick = { onTag(tag.label) }, label = { Text("#${tag.label}") })
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onReview, modifier = Modifier.heightIn(min = target)) {
                Text(stringResource(R.string.page_memory_review_forget))
            }
            HaloReadAloud(record.content, category = RemoteDataCategory.MEMORIES)
            if (onPageTool != null) FilterChip(selected = organizing, onClick = { organizing = !organizing },
                label = { Text(stringResource(R.string.mem_chat_organize)) }, modifier = Modifier.heightIn(min = target))
        }
        if (organizing && onPageTool != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(MemoryPageTool.TAG to R.string.mem_chat_tag_tool, MemoryPageTool.LINK to R.string.mem_chat_link_tool,
                MemoryPageTool.MAP to R.string.mem_chat_map_tool).forEach { (tool, label) ->
                TextButton(onClick = { onPageTool(tool) }, modifier = Modifier.heightIn(min = target)) {
                    Text(stringResource(label))
                }
            }
        }
    }
}
