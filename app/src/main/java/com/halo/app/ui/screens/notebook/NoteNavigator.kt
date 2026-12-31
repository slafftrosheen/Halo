package com.halo.app.ui.screens.notebook

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.NoteBlock
import com.halo.app.data.notebook.NoteBlockType
import com.halo.app.data.notebook.NotebookSectionTools
import com.halo.app.data.notebook.isPendingDeletion
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.HaloInstrumentMotion
import kotlinx.coroutines.delay

internal fun NoteEditorUiState.hasNoteControls(showTools: Boolean) =
    showTools || isGenerating || attachments.isNotEmpty()

/** The edit list has one page header, plus the optional toolbar and attachment row. */
internal fun NoteEditorUiState.noteListIndex(id: String, showTools: Boolean): Int? {
    if (mode != EditorMode.EDIT) return null
    val index = blocks.indexOfFirst { it.id == id && !it.isPendingDeletion() }
    return if (index < 0) null else index + if (hasNoteControls(showTools)) 2 else 1
}

internal fun List<NoteBlock>.noteTasks() = filter { it.type == NoteBlockType.CHECKLIST && !it.isPendingDeletion() }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteNavigatorShortcuts(blocks: List<NoteBlock>, onNavigate: (Boolean) -> Unit) {
    val hasSections = remember(blocks) { blocks.any { it.type.isHeading && !it.isPendingDeletion() } }
    val tasks = remember(blocks) { blocks.noteTasks() }
    if (!hasSections && tasks.isEmpty()) return
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (hasSections) TextButton(onClick = { onNavigate(false) }, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.halo_ic_bullet_list, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.note_nav_sections))
        }
        if (tasks.isNotEmpty()) TextButton(onClick = { onNavigate(true) }, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.halo_ic_task, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.note_nav_progress, tasks.count { it.checked }, tasks.size))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteNavigator(
    state: NoteEditorUiState, startWithTasks: Boolean, editTasks: Boolean,
    onCheck: (NoteBlock, Boolean) -> Unit, onJump: (String) -> Unit, onDismiss: () -> Unit,
    readChapter: String? = null, onReadAll: (() -> Unit)? = null, docked: Boolean = false,
    onOrganize: ((String) -> Unit)? = null,
) {
    val visible = remember(state.blocks) { state.blocks.filterNot { it.isPendingDeletion() } }
    val sections = remember(visible) { visible.filter { it.type.isHeading } }
    val tasks = remember(visible) { visible.noteTasks() }
    val chapter = remember(visible, state.selection?.blockId, readChapter, state.mode) {
        if (state.mode == EditorMode.READ) readChapter else {
            val position = visible.indexOfFirst { it.id == state.selection?.blockId }
            if (position < 0) null else visible.subList(0, position + 1).lastOrNull { it.type.isHeading }?.id
        }
    }
    var showTasks by rememberSaveable(startWithTasks) { mutableStateOf(startWithTasks || (sections.isEmpty() && tasks.isNotEmpty())) }
    var remainingOnly by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    LaunchedEffect(copied) {
        if (copied != null) { delay(2200); copied = null }
    }
    val done = tasks.count { it.checked }
    val progress by animateFloatAsState(done.toFloat() / tasks.size.coerceAtLeast(1),
        animationSpec = HaloInstrumentMotion.spec(180, HaloInstrumentMotion.level()), label = "Note task completion")
    LazyColumn(Modifier.fillMaxWidth().padding(horizontal = if (docked) 12.dp else 20.dp),
        contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item("header") {
            if (!docked) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.note_nav_title), style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f).semantics { heading() })
                IconButton(onClick = onDismiss) {
                    HaloIcon(R.drawable.halo_ic_close, stringResource(R.string.note_nav_close))
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!showTasks, { showTasks = false }, label = { Text(stringResource(R.string.note_nav_sections)) })
                FilterChip(showTasks, { showTasks = true }, label = { Text(stringResource(R.string.note_nav_tasks)) })
            }
        }
        if (showTasks) {
            if (tasks.isEmpty()) item { Text(stringResource(R.string.note_nav_no_tasks)) }
            else {
                item("progress") {
                    Text(stringResource(R.string.note_nav_progress, done, tasks.size),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
                    FilterChip(remainingOnly, { remainingOnly = !remainingOnly },
                        label = { Text(stringResource(R.string.note_nav_remaining)) })
                }
                if (remainingOnly && done == tasks.size) item { Text(stringResource(R.string.note_nav_complete)) }
                items(if (remainingOnly) tasks.filterNot { it.checked } else tasks, key = { "task:${it.id}" }) { task ->
                    val label = task.text.ifBlank { stringResource(R.string.note_nav_untitled_task) }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = task.checked,
                            onCheckedChange = if (editTasks) ({ onCheck(task, it) }) else null,
                            enabled = editTasks, modifier = Modifier.size(48.dp).semantics { contentDescription = label })
                        NoteJumpButton(label, Modifier.weight(1f)) { onJump(task.id) }
                    }
                }
            }
        } else {
            if (onReadAll != null && sections.isNotEmpty()) item("read-scope") {
                Text(stringResource(R.string.editor_read_scope), style = MaterialTheme.typography.bodyMedium)
                FilterChip(readChapter == null, onReadAll, label = { Text(stringResource(R.string.editor_read_whole)) })
            }
            if (sections.isEmpty()) item { Text(stringResource(R.string.note_nav_no_sections)) }
            items(sections, key = { "section:${it.id}" }) { block ->
                val label = block.text.ifBlank { stringResource(R.string.note_nav_untitled_section) }
                Row(Modifier.fillMaxWidth().padding(start = (12 * (block.type.headingLevel - 1)).dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    NoteJumpButton(label, Modifier.weight(1f), chapter == block.id) { onJump(block.id) }
                    if (onOrganize != null) IconButton(onClick = { onOrganize(block.id) }) {
                        HaloIcon(R.drawable.halo_control_move, stringResource(R.string.desk_organize_one, label))
                    }
                    IconButton(onClick = {
                        val section = NotebookSectionTools.extract(visible, block.id)
                        clipboard.setText(AnnotatedString(section.joinToString("\n\n") { it.text }))
                        copied = block.id
                    }) {
                        if (copied == block.id) HaloIcon(R.drawable.halo_ic_check,
                            stringResource(R.string.note_nav_copied), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        else HaloIcon(R.drawable.ic_halo_action_copy, stringResource(R.string.note_nav_copy, label))
                    }
                }
            }
        }
    }
}

@Composable
private fun NoteJumpButton(label: String, modifier: Modifier, active: Boolean = false, jump: () -> Unit) {
    Surface(onClick = jump, modifier = modifier.heightIn(min = 52.dp).semantics { selected = active }, shape = MaterialTheme.shapes.medium,
        color = if (active) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge)
            HaloIcon(R.drawable.halo_control_chevron_right, stringResource(R.string.note_nav_go),
                tint = MaterialTheme.colorScheme.primary)
        }
    }
}
