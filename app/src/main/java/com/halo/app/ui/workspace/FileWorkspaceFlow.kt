package com.halo.app.ui.workspace

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.WorkspaceObject
import com.halo.app.data.notebook.WorkspaceObjectLifecycle
import com.halo.app.data.notebook.WorkspaceObjectType
import com.halo.app.data.workspace.*
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.toolkit.normalizeToolQuery
import com.halo.app.ui.zone5.Zone5Icon
import java.text.Collator
import java.text.DateFormat
import java.util.Date
import java.util.Locale

internal enum class FileWorkspaceFilter(@param:StringRes val label: Int) {
    ALL(R.string.file_flow_all), NOTES(R.string.file_flow_notes), FILES(R.string.file_flow_files),
    TABLES(R.string.file_flow_tables), PDF(R.string.file_flow_pdf), IMAGES(R.string.file_flow_images), VIDEO(R.string.editor_video),
}

internal data class FileWorkspaceRow(
    val id: String, val title: String, val updatedAt: Long, val type: FileWorkspaceFilter,
    val unavailable: Boolean, val keywords: String, val spreadsheet: Boolean = false,
)

/** Search only metadata already observed by this workspace, never URIs, contents or hidden objects. */
internal fun fileWorkspaceIndex(objects: List<WorkspaceObject>, files: List<WorkspaceFile>,
    sheetIds: Set<String> = emptySet()): List<FileWorkspaceRow> {
    val metadata = files.associateBy { it.objectId }
    return objects.mapNotNull { item ->
        if (item.lifecycle != WorkspaceObjectLifecycle.ACTIVE) return@mapNotNull null
        val source = if (item.type == WorkspaceObjectType.FILE) metadata[item.id] else null
        val type = when {
            item.type == WorkspaceObjectType.NOTE -> FileWorkspaceFilter.NOTES
            item.type != WorkspaceObjectType.FILE -> return@mapNotNull null
            source?.mimeType == "application/pdf" -> FileWorkspaceFilter.PDF
            source?.mimeType?.startsWith("image/") == true -> FileWorkspaceFilter.IMAGES
            source?.mimeType?.startsWith("video/") == true -> FileWorkspaceFilter.VIDEO
            else -> FileWorkspaceFilter.FILES
        }
        val unavailable = source != null && source.availability !in setOf(
            WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)
        val title = item.title.ifBlank { source?.displayName.orEmpty() }
        val spreadsheet = if (type == FileWorkspaceFilter.NOTES) item.id.value in sheetIds
            else source != null && WorkspaceTextFormat.fromFile(source.displayName, source.mimeType) == WorkspaceTextFormat.CSV
        FileWorkspaceRow(item.id.value, title, item.updatedAt, type, unavailable,
            normalizeToolQuery("$title ${source?.displayName.orEmpty()}" + if (spreadsheet) " csv" else ""), spreadsheet)
    }
}

internal fun fileWorkspaceMatches(index: List<FileWorkspaceRow>, query: String, filter: FileWorkspaceFilter,
    byName: Boolean, locale: Locale): List<FileWorkspaceRow> {
    val terms = normalizeToolQuery(query).split(' ').filter(String::isNotEmpty)
    val rows = index.filter { row ->
        val accepts = when (filter) {
            FileWorkspaceFilter.ALL -> true
            FileWorkspaceFilter.TABLES -> row.spreadsheet
            FileWorkspaceFilter.FILES -> row.type != FileWorkspaceFilter.NOTES
            else -> row.type == filter
        }
        accepts && if (terms.isEmpty()) row.title.contains(query.trim()) else terms.all { it in row.keywords }
    }
    val recent = compareByDescending<FileWorkspaceRow> { it.updatedAt }.thenBy { it.id }
    if (!byName) return rows.sortedWith(recent)
    val collator = Collator.getInstance(locale)
    return rows.sortedWith(Comparator<FileWorkspaceRow> { a, b -> collator.compare(a.title, b.title) }.then(recent))
}

internal enum class FileWorkspaceStep(@param:StringRes val label: Int) {
    EDIT(R.string.file_flow_edit), TABLE(R.string.file_flow_table), COPY(R.string.file_flow_copy),
    IMAGE(R.string.file_flow_image_tools), PDF(R.string.file_flow_extract), VIDEO(R.string.editor_video_trim), OPEN(R.string.file_flow_open),
}

/** Metadata decides which button is useful. Execution still requires the source owner's version checks. */
internal fun fileWorkspaceStep(state: WorkspaceFileToolsState): FileWorkspaceStep? {
    val source = state.selected ?: return null
    return when (source.kind) {
        WorkspaceFileToolsKind.NOTE -> FileWorkspaceStep.EDIT
        WorkspaceFileToolsKind.TEXT_DOCUMENT -> state.text?.takeIf {
            it.id == source.id && it.revision.toString() == source.version
        }?.let { if (it.format == WorkspaceTextFormat.CSV) FileWorkspaceStep.TABLE else FileWorkspaceStep.EDIT }
        WorkspaceFileToolsKind.FILE -> {
            val file = state.file?.takeIf { it.objectId.value == source.id } ?: return null
            when {
                file.version != source.version || file.availability !in setOf(
                    WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL) -> FileWorkspaceStep.OPEN
                file.mimeType == "application/pdf" -> FileWorkspaceStep.PDF
                file.mimeType.startsWith("image/") -> FileWorkspaceStep.IMAGE
                file.mimeType in videoTypes -> FileWorkspaceStep.VIDEO
                WorkspaceTextFormat.fromFile(file.displayName, file.mimeType) != null -> FileWorkspaceStep.COPY
                else -> FileWorkspaceStep.OPEN
            }
        }
        WorkspaceFileToolsKind.PDF_ANNOTATIONS, WorkspaceFileToolsKind.BATCH_RECEIPT -> null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileWorkspaceStart(enabled: Boolean, onNew: () -> Unit, onImport: () -> Unit, onTools: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = onNew, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.file_flow_new))
        }
        OutlinedButton(onClick = onImport, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.file_flow_import))
        }
        TextButton(onClick = onTools, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(stringResource(R.string.file_flow_image_tools))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FileWorkspaceControls(query: String, filter: FileWorkspaceFilter, byName: Boolean, count: Int,
    onQuery: (String) -> Unit, onFilter: (FileWorkspaceFilter) -> Unit, onSort: (Boolean) -> Unit,
    showNoResults: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HaloTextField(query, onQuery, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(stringResource(R.string.file_flow_search)) }, maxChars = 120, clearable = true,
            leadingIcon = { Zone5Icon("action_search", HaloGlyph.SEARCH, Modifier.size(20.dp)) })
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                var open by remember { mutableStateOf(false) }
                OutlinedButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Zone5Icon("action_filter", HaloGlyph.TOOL, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(filter.label))
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    FileWorkspaceFilter.entries.forEach { choice ->
                        DropdownMenuItem(text = { Text(stringResource(choice.label)) },
                            modifier = Modifier.semantics { selected = filter == choice },
                            leadingIcon = { RadioButton(selected = filter == choice, onClick = null) },
                            onClick = { open = false; onFilter(choice) })
                    }
                }
            }
            Box {
                var open by remember { mutableStateOf(false) }
                TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Zone5Icon("action_sort", HaloGlyph.TOOL, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(if (byName) R.string.file_flow_name else R.string.file_flow_recent))
                }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    listOf(false, true).forEach { sort ->
                        DropdownMenuItem(text = { Text(stringResource(if (sort) R.string.file_flow_name else R.string.file_flow_recent)) },
                            modifier = Modifier.semantics { selected = byName == sort },
                            leadingIcon = { RadioButton(selected = byName == sort, onClick = null) },
                            onClick = { open = false; onSort(sort) })
                    }
                }
            }
        }
        if (showNoResults) {
            Text(stringResource(R.string.file_flow_no_matches), style = MaterialTheme.typography.bodyMedium)
            TextButton(onClick = { onQuery(""); onFilter(FileWorkspaceFilter.ALL) },
                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.file_flow_reset)) }
        } else if (count > 0) Text(stringResource(R.string.file_flow_count, count),
            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
internal fun FileWorkspaceEntry(row: FileWorkspaceRow, enabled: Boolean, onOpen: () -> Unit, onDetails: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val title = row.title.ifBlank { stringResource(R.string.file_flow_untitled) }
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(row.updatedAt, locale) { DateFormat.getDateInstance(DateFormat.MEDIUM, locale).format(Date(row.updatedAt)) }
    val note = row.type == FileWorkspaceFilter.NOTES
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Surface(onClick = onOpen, enabled = enabled, shape = MaterialTheme.shapes.medium,
            color = colors.surfaceContainerLow, modifier = Modifier.weight(1f)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Zone5Icon(when (row.type) {
                    FileWorkspaceFilter.NOTES -> "type_note"
                    FileWorkspaceFilter.IMAGES -> "type_image"
                    else -> "type_file"
                }, HaloGlyph.FILE, Modifier.size(24.dp), tint = colors.primary)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val kind = stringResource(if (row.spreadsheet) {
                        if (note) R.string.file_flow_sheet else R.string.file_flow_csv
                    } else when (row.type) {
                        FileWorkspaceFilter.NOTES -> R.string.file_flow_note
                        FileWorkspaceFilter.PDF -> R.string.file_flow_pdf
                        FileWorkspaceFilter.IMAGES -> R.string.file_flow_image
                        FileWorkspaceFilter.VIDEO -> R.string.editor_video
                        else -> R.string.file_flow_file
                    })
                    Text("$kind · $date", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    if (row.unavailable) Text(stringResource(R.string.file_flow_relink),
                        style = MaterialTheme.typography.labelMedium, color = colors.error)
                }
                if (!note) HaloIcon(R.drawable.halo_control_chevron_right, null, Modifier.size(20.dp))
            }
        }
        if (note) IconButton(onClick = onDetails, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Zone5Icon("action_more", HaloGlyph.TOOL, Modifier.size(22.dp),
                contentDescription = stringResource(R.string.file_flow_details, title))
        }
    }
}
