package com.halo.app.ui.toolkit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.workspace.WorkspaceNoteDestination
import com.halo.app.ui.workspace.WorkspaceAskHaloButton

internal enum class RecordNoteStep { WRITE, PREVIEW, TASK }

// Show the exact Planner draft title, including its limit, before handing it off.
internal fun recordingTaskChoices(text: String): List<String> = text.lineSequence()
    .map { it.trim().trimStart('-', '•').trim().take(160).trimEnd { char -> char.isHighSurrogate() }.trimEnd() }
    .filter(String::isNotBlank).distinct().toList()

internal data class RecordNoteLabels(
    val decisions: String = "Decided", val tasks: String = "To do",
    val transcript: String = "Transcript", val shortened: String = "Transcript shortened.",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecordNotesSheet(
    initial: RecordNoteStep, title: String, decisions: String, tasks: String, includeWords: Boolean,
    captions: List<HaloRecordCaption>, translations: Map<Int, String>, speakerPrefix: String,
    onTitle: (String) -> Unit, onDecisions: (String) -> Unit, onTasks: (String) -> Unit,
    onInclude: (Boolean) -> Unit, onReminder: (String) -> Unit, onClose: () -> Unit,
    onKeep: (WorkspaceNoteDestination, String, String) -> Unit,
    onAskOpen: (String) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        RecordNotesContent(initial, title, decisions, tasks, includeWords, captions, translations, speakerPrefix,
            onTitle, onDecisions, onTasks, onInclude, onReminder, onClose, onKeep, onAskOpen)
    }
}

@Composable
internal fun RecordNotesContent(
    initial: RecordNoteStep, title: String, decisions: String, tasks: String, includeWords: Boolean,
    captions: List<HaloRecordCaption>, translations: Map<Int, String>, speakerPrefix: String,
    onTitle: (String) -> Unit, onDecisions: (String) -> Unit, onTasks: (String) -> Unit,
    onInclude: (Boolean) -> Unit, onReminder: (String) -> Unit, onClose: () -> Unit,
    onKeep: (WorkspaceNoteDestination, String, String) -> Unit,
    onAskOpen: ((String) -> Unit)? = null,
) {
    val fallback = stringResource(R.string.rec_note_default)
    val labels = RecordNoteLabels(uiText("Decided"), uiText("To do"), uiText("Transcript"),
        stringResource(R.string.rec_note_shortened))
    val choices = remember(tasks) { recordingTaskChoices(tasks) }
    var step by remember { mutableStateOf(initial) }
    // Freeze the preview. Live translation callbacks must not add unseen lines to the saved note.
    var preview by remember { mutableStateOf("") }
    val finalTitle = title.trim().ifBlank { fallback }
    fun back() {
        if (step == RecordNoteStep.WRITE) onClose()
        else { preview = ""; step = RecordNoteStep.WRITE }
    }
    val hasWords = captions.isNotEmpty()
    BackHandler(enabled = step != RecordNoteStep.WRITE) { back() }
    val titleId = when (step) {
        RecordNoteStep.WRITE -> R.string.rec_note_write
        RecordNoteStep.PREVIEW -> R.string.rec_note_preview
        RecordNoteStep.TASK -> R.string.rec_note_choose
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).imePadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(titleId), Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = ::back) { Text(uiText(if (step == RecordNoteStep.WRITE) "Close" else "Back")) }
        }
        val scroll = key(step) { androidx.compose.foundation.lazy.rememberLazyListState() }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false), state = scroll,
            contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (step) {
                RecordNoteStep.WRITE -> {
                    item { Text(stringResource(R.string.rec_note_hint), style = MaterialTheme.typography.bodyMedium) }
                    item {
                        OutlinedTextField(title, { onTitle(it.take(100).trimEnd { char -> char.isHighSurrogate() }) }, Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.rec_note_title)) },
                            placeholder = { Text(fallback) }, singleLine = true)
                    }
                    item {
                        OutlinedTextField(decisions, { onDecisions(it.take(4000).trimEnd { char -> char.isHighSurrogate() }) }, Modifier.fillMaxWidth(),
                            label = { Text(labels.decisions) }, minLines = 2, maxLines = 5)
                    }
                    item {
                        OutlinedTextField(tasks, { onTasks(it.take(4000).trimEnd { char -> char.isHighSurrogate() }) }, Modifier.fillMaxWidth(),
                            label = { Text(labels.tasks) }, minLines = 2, maxLines = 5,
                            supportingText = { Text(stringResource(R.string.rec_note_per_line)) })
                    }
                    if (hasWords) item {
                        FilterChip(selected = includeWords, onClick = { onInclude(!includeWords) },
                            modifier = Modifier.heightIn(min = 48.dp),
                            leadingIcon = { Checkbox(includeWords, onCheckedChange = null) },
                            label = { Text(uiText("Include timestamped transcript")) })
                    }
                    if (choices.isNotEmpty()) item {
                        OutlinedButton(onClick = { step = RecordNoteStep.TASK }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            HaloIcon(HaloGlyph.CALENDAR, null, Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(uiText("Prepare reminder"))
                        }
                    }
                }
                RecordNoteStep.PREVIEW -> {
                    item {
                        Text(finalTitle, style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.rec_note_text_only), style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider(Modifier.padding(top = 12.dp))
                    }
                    if (onAskOpen != null) item {
                        WorkspaceAskHaloButton(finalTitle, preview, stringResource(R.string.ask_tool_record),
                            enabled = preview.isNotBlank(), origin = com.halo.app.ui.workspace.ToolNoteOrigin.RECORD,
                            onOpen = onAskOpen)
                    }
                    items(preview.lines()) { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
                RecordNoteStep.TASK -> {
                    item { Text(stringResource(R.string.rec_note_planner), style = MaterialTheme.typography.bodyMedium) }
                    items(choices) { task ->
                        OutlinedButton(onClick = { onReminder(task) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                            Text(task, Modifier.weight(1f))
                            HaloIcon(HaloGlyph.NEXT, null, Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
        if (step == RecordNoteStep.WRITE) {
            Button(onClick = {
                preview = recordingNotesText(decisions, tasks, if (includeWords) captions else emptyList(),
                    translations, speakerPrefix, labels)
                if (preview.isNotBlank()) step = RecordNoteStep.PREVIEW
            }, enabled = decisions.isNotBlank() || tasks.isNotBlank() || hasWords && includeWords,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp)) {
                Text(stringResource(R.string.rec_note_preview))
            }
        } else if (step == RecordNoteStep.PREVIEW) {
            var choosing by remember { mutableStateOf(false) }
            Box {
                Button(onClick = { choosing = true },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp)) {
                    Text(uiText("Keep notes"))
                }
                DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                    WorkspaceNoteDestination.entries.forEach { destination ->
                        DropdownMenuItem(text = { Text(uiText(destination.label)) },
                            onClick = { choosing = false; onKeep(destination, finalTitle, preview) })
                    }
                }
            }
        }
    }
}
