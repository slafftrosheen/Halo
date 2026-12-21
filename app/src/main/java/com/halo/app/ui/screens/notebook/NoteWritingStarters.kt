package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.NoteBlock
import com.halo.app.data.notebook.NoteBlockType
import com.halo.app.data.notebook.isPendingDeletion
import com.halo.app.ui.design.HaloShapes
import com.halo.app.ui.icons.HaloIcon

// Only an untouched paragraph can be reused. Even a visually empty block may hold
// comments, review history, a drawing or custom formatting.
internal fun NoteEditorUiState.blankStarterBlock(): NoteBlock? {
    if (!isEditable || isGenerating || conflict != null || recoveryCandidate != null ||
        proposal != null || attachments.isNotEmpty() || isAddingAttachment || structuredResult != null
    ) return null
    val block = blocks.singleOrNull() ?: return null
    return block.takeIf { it == NoteBlock(it.id, 0, NoteBlockType.PARAGRAPH, "") }
}

internal fun NoteEditorUiState.withTemplate(inserted: List<NoteBlock>): List<NoteBlock> {
    val blank = blankStarterBlock()
    if (blank != null && inserted.isNotEmpty()) {
        return listOf(inserted.first().copy(id = blank.id)) + inserted.drop(1)
    }
    val index = blocks.indexOfFirst { it.id == selection?.blockId }.takeIf { it >= 0 }?.plus(1) ?: blocks.size
    return blocks.take(index) + inserted + blocks.drop(index)
}

// Match the Markdown serializer's numbering per indentation level, skipping tracked deletions.
internal fun noteListMarkers(blocks: List<NoteBlock>): Map<String, String> = buildMap {
    val ordinals = mutableMapOf<Int, Int>()
    for (block in blocks) {
        if (block.isPendingDeletion()) continue
        if (block.type != NoteBlockType.NUMBERED_LIST) ordinals.clear()
        when (block.type) {
            NoteBlockType.BULLET_LIST -> put(block.id, "•")
            NoteBlockType.NUMBERED_LIST -> {
                val next = (ordinals[block.indent] ?: 0) + 1
                ordinals[block.indent] = next
                put(block.id, "$next.")
            }
            else -> Unit
        }
    }
}

private enum class WritingStarter(val label: Int, val icon: Int, val type: NoteBlockType?) {
    TASKS(R.string.note_start_checklist, R.drawable.halo_ic_task, NoteBlockType.CHECKLIST),
    BULLETS(R.string.note_start_bullets, R.drawable.halo_ic_bullet_list, NoteBlockType.BULLET_LIST),
    STEPS(R.string.note_start_steps, R.drawable.halo_ic_numbered_list, NoteBlockType.NUMBERED_LIST),
    TEMPLATES(R.string.note_start_templates, R.drawable.halo_ic_note_template, null),
}

@Composable
internal fun NoteWritingStarters(onList: (NoteBlockType) -> Unit, onTemplates: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        val columns = if (maxWidth >= 280.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                stringResource(R.string.note_start_with),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            WritingStarter.entries.chunked(columns).forEach { choices ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    choices.forEach { choice ->
                        Surface(
                            onClick = { choice.type?.let(onList) ?: onTemplates() },
                            modifier = Modifier.weight(1f),
                            shape = HaloShapes.control,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .58f),
                        ) {
                            Row(
                                Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HaloIcon(
                                    choice.icon, contentDescription = null,
                                    modifier = Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    stringResource(choice.label),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
