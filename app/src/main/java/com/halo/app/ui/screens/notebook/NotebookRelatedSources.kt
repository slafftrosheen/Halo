package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

/** Source IDs remain opaque to readers. Never infer a media type from a filename or excerpt. */
internal enum class RelatedSourceKind(val label: String, val filter: String, val icon: Int) {
    NOTE("Note", "Notes", R.drawable.halo_ic_notebook),
    CANVAS("Canvas", "Canvases", R.drawable.halo_ic_canvas),
    STUDY("Study", "Study", R.drawable.halo_ic_study),
    MEDIA("Media", "Media", R.drawable.halo_ic_file_doc),
}

internal fun relatedSourceKind(id: String): RelatedSourceKind? = when (id.substringBefore(':')) {
    "note" -> RelatedSourceKind.NOTE
    "canvas" -> RelatedSourceKind.CANVAS
    "study" -> RelatedSourceKind.STUDY
    "attachment", "workspace-audio", "canvas-image" -> RelatedSourceKind.MEDIA
    else -> null
}

/** These filters only change which checkboxes are shown. They never alter source consent. */
internal data class RelatedSourceFilters(
    val title: String = "",
    val kind: RelatedSourceKind? = null,
    val selectedOnly: Boolean = false,
) {
    fun applyTo(choices: List<LocalSearchSourceChoice>, selected: Set<String>): List<LocalSearchSourceChoice> {
        val term = title.trim()
        return choices.filter {
            (!selectedOnly || it.id in selected) && (kind == null || relatedSourceKind(it.id) == kind) &&
                (term.isEmpty() || it.title.contains(term, ignoreCase = true))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RelatedSourceControls(
    choices: List<LocalSearchSourceChoice>,
    selected: Set<String>,
    filters: RelatedSourceFilters,
    shownCount: Int,
    enabled: Boolean,
    edit: (RelatedSourceFilters) -> Unit,
) {
    val focus = LocalFocusManager.current
    val kinds = remember(choices) { choices.mapNotNull { relatedSourceKind(it.id) }.toSet() }
    val titleOnlyEmpty = filters.title.isNotBlank() && filters.kind == null && !filters.selectedOnly && shownCount == 0
    if (choices.size > 8 || filters.title.isNotEmpty()) {
        RelatedSourceFilter(filters.title, empty = titleOnlyEmpty, enabled = enabled) { edit(filters.copy(title = it)) }
    }
    if (kinds.size > 1 || filters.kind != null || selected.isNotEmpty() || filters.selectedOnly) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (selected.isNotEmpty() || filters.selectedOnly) {
                FilterChip(selected = filters.selectedOnly, enabled = enabled,
                    onClick = {
                        focus.clearFocus()
                        edit(filters.copy(selectedOnly = !filters.selectedOnly))
                    }, label = { Text(stringResource(R.string.related_picker_selected)) })
            }
            if (kinds.size > 1 || filters.kind != null) {
                RelatedSourceKind.entries.filter { it in kinds || it == filters.kind }.forEach { kind ->
                    val active = kind == filters.kind
                    FilterChip(selected = active, enabled = enabled,
                        onClick = {
                            focus.clearFocus()
                            edit(filters.copy(kind = if (active) null else kind))
                        }, label = { Text(uiText(kind.filter)) })
                }
            }
        }
    }
    if (!titleOnlyEmpty && filters != RelatedSourceFilters()) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically) {
            Text(when {
                shownCount > 0 -> stringResource(R.string.related_picker_shown, shownCount, choices.size)
                filters.selectedOnly && selected.isEmpty() -> stringResource(R.string.related_picker_none)
                else -> stringResource(R.string.related_picker_no_matches)
            }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            TextButton(onClick = { focus.clearFocus(); edit(RelatedSourceFilters()) }, enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.related_clear_filter))
            }
        }
    }
}

@Composable
internal fun RelatedSourceTitle(choice: LocalSearchSourceChoice, modifier: Modifier = Modifier) {
    val kind = relatedSourceKind(choice.id)
    Column(modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (kind != null) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HaloIcon(kind.icon, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
            Text(uiText(kind.label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text(choice.title, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun RelatedLibrarySearchButton(enabled: Boolean, reuseQuery: Boolean = false, onClick: () -> Unit) {
    OutlinedButton(onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (reuseQuery) R.string.related_picker_search_words else R.string.related_picker_library))
    }
}
