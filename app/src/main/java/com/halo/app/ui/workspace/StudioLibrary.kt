package com.halo.app.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.zone5.Zone5Icon
import java.text.Collator
import java.text.DateFormat
import java.text.Normalizer
import java.util.Date
import java.util.Locale

internal data class StudioLibraryItem(val id: String, val title: String, val updatedAt: Long)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioLibraryHeader(
    canvas: Boolean, empty: Boolean, enabled: Boolean, onSwitch: (() -> Unit)?,
) {
    val title = stringResource(if (canvas) R.string.studio_browse_boards else R.string.studio_browse_projects)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, Modifier.align(Alignment.CenterVertically).semantics { heading() },
                style = MaterialTheme.typography.titleLarge)
            if (onSwitch != null) {
                TextButton(onClick = onSwitch, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                    Zone5Icon(if (canvas) "studio_layers" else "type_canvas", HaloGlyph.TOOL, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (canvas) R.string.studio_browse_projects else R.string.studio_browse_boards))
                }
            }
        }
        if (empty) {
            Text(stringResource(if (canvas) R.string.studio_board_hint else R.string.studio_start_hint),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun StudioLibraryLimits() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val label = stringResource(if (expanded) R.string.studio_limits_hide else R.string.studio_limits_show)
    Column {
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(label)
        }
        if (expanded) {
            Text(stringResource(R.string.studio_limits), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val accentMarks = Regex("\\p{M}+")
private fun String.searchKey(): String =
    Normalizer.normalize(lowercase(Locale.ROOT).replace('ł', 'l'), Normalizer.Form.NFD).replace(accentMarks, "")

/** Only filter the recent rows the library owner already gave this screen. */
internal fun studioLibraryRows(
    items: List<StudioLibraryItem>, query: String, byName: Boolean, locale: Locale,
): List<StudioLibraryItem> {
    val words = query.searchKey().split(Regex("\\s+")).filter(String::isNotEmpty)
    val matches = if (words.isEmpty()) items else items.filter { row ->
        val name = row.title.searchKey()
        words.all { name.contains(it) }
    }
    val recent = compareByDescending<StudioLibraryItem> { it.updatedAt }.thenBy { it.id }
    if (!byName) return matches.sortedWith(recent)
    val names = Collator.getInstance(locale)
    return matches.sortedWith(Comparator<StudioLibraryItem> { a, b -> names.compare(a.title, b.title) }.then(recent))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StudioLibraryFilter(
    canvas: Boolean, query: String, onQuery: (String) -> Unit, byName: Boolean, onOrder: (Boolean) -> Unit,
    count: Int,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        HaloTextField(query, onQuery, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
            label = { Text(stringResource(if (canvas) R.string.studio_find_boards else R.string.studio_find_recent)) },
            leadingIcon = { Zone5Icon("action_search", HaloGlyph.SEARCH, Modifier.size(22.dp)) },
            maxChars = 120, clearable = true)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(if (canvas) R.string.studio_board_count else R.string.studio_project_count, count),
                Modifier.align(Alignment.CenterVertically).semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            Box {
                var choosing by remember { mutableStateOf(false) }
                TextButton(onClick = { choosing = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Zone5Icon("action_sort", HaloGlyph.TOOL, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (byName) R.string.studio_sort_name else R.string.studio_sort_recent))
                }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    listOf(false, true).forEach { name ->
                        DropdownMenuItem(
                            text = { Text(stringResource(if (name) R.string.studio_sort_name else R.string.studio_sort_recent)) },
                            leadingIcon = { RadioButton(selected = byName == name, onClick = null) },
                            onClick = { choosing = false; onOrder(name) },
                        )
                    }
                }
            }
        }
        if (count == 0) {
            Text(stringResource(R.string.studio_no_recent_matches), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = { onQuery("") }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.studio_clear_filter))
            }
        }
    }
}

@Composable
internal fun StudioLibraryRow(item: StudioLibraryItem, canvas: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val modified = remember(item.updatedAt, locale) {
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale).format(Date(item.updatedAt))
    }
    Surface(onClick = onClick, enabled = enabled, shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.primaryContainer) {
                Zone5Icon(if (canvas) "type_canvas" else "studio_layers", HaloGlyph.FILE, Modifier.padding(10.dp).size(24.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.studio_edited_time, modified), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Zone5Icon("action_forward", HaloGlyph.NEXT, Modifier.size(20.dp))
        }
    }
}
