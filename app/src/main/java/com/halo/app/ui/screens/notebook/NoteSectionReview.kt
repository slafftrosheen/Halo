package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorCompare
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorReview
import java.util.UUID

internal class NoteSectionDraft(val source: NoteEditorUiState, val target: NoteInsertTarget, id: String?) {
    val chapters = NotebookSectionTools.sections(source.blocks).filterNot { source.blocks[it.start].isPendingDeletion() }
    private val cursor = source.blocks.indexOfFirst { it.id == source.selection?.blockId }
    var heading by mutableStateOf(chapters.firstOrNull { it.headingId == id } ?:
        chapters.lastOrNull { cursor in it.start until it.endExclusive } ?: chapters.firstOrNull())
        private set
    var plan by mutableStateOf<NoteSectionEdit?>(null)
        private set
    var choosing by mutableStateOf(id == null && chapters.none { cursor in it.start until it.endExclusive })
    var search by mutableStateOf("")
    fun choose(next: NotebookSectionTools.Section) {
        heading = next
        plan = null
        choosing = false
        search = ""
    }
    fun select(action: NoteSectionAction) {
        val section = heading ?: return
        plan = NoteSectionEdit.prepare(source.blocks, section.headingId, action) { UUID.randomUUID().toString() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NoteSectionReview(model: NoteEditorViewModel, draft: NoteSectionDraft, ready: Boolean) {
    val heading = draft.heading ?: return
    val current = ready && model.accepts(draft.target)
    val plan = draft.plan
    val close = { model.sectionReview.value = null }
    if (draft.choosing) {
        EditorReview(stringResource(R.string.desk_pick_chapter), { draft.choosing = false }) {
            OutlinedTextField(draft.search, { draft.search = it.take(100) }, Modifier.fillMaxWidth(),
                label = { Text(uiText("Search")) }, singleLine = true)
            val hits = draft.chapters.filter { it.title.contains(draft.search.trim(), ignoreCase = true) }
            if (hits.isEmpty()) Text(uiText("No matches"))
            EditorResultPage(hits) { chapter ->
                Surface(onClick = { draft.choose(chapter) }, selected = chapter == heading,
                    shape = MaterialTheme.shapes.medium, color = if (chapter == heading)
                        MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                    SectionRow(chapter)
                }
            }
        }
        return
    }
    var blocked by remember(heading) { mutableStateOf<NoteSectionAction?>(null) }
    EditorReview(stringResource(R.string.desk_organize_sections), close, stringResource(R.string.desk_review_apply),
        enabled = current && plan != null,
        onApply = { if (current && plan != null) model.keepSection(draft, plan) }) {
        if (!current) Text(stringResource(R.string.editor_changed), color = MaterialTheme.colorScheme.error)
        Text(heading.title, style = MaterialTheme.typography.titleLarge, maxLines = 4,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.desk_section_summary, heading.level, heading.blockCount,
            draft.chapters.count { it.start > heading.start && it.start < heading.endExclusive }))
        OutlinedButton(onClick = { draft.choosing = true }) { Text(stringResource(R.string.desk_pick_chapter)) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (action in NoteSectionAction.entries) {
                val label = when (action) {
                    NoteSectionAction.EARLIER -> R.string.desk_earlier
                    NoteSectionAction.LATER -> R.string.desk_later
                    NoteSectionAction.PROMOTE -> R.string.desk_promote
                    NoteSectionAction.DEMOTE -> R.string.desk_demote
                    NoteSectionAction.DUPLICATE -> R.string.desk_duplicate
                }
                FilterChip(plan?.action == action, {
                    draft.select(action)
                    blocked = action.takeIf { draft.plan == null }
                }, label = { Text(stringResource(label)) }, modifier = Modifier.heightIn(min = 48.dp), enabled = current)
            }
        }
        val hint = when (blocked ?: plan?.action) {
            NoteSectionAction.PROMOTE -> R.string.desk_promote_hint
            NoteSectionAction.DEMOTE -> R.string.desk_demote_hint
            NoteSectionAction.DUPLICATE -> R.string.desk_section_copy_hint
            else -> R.string.desk_section_hint
        }
        Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium)
        if (blocked != null) Text(stringResource(R.string.desk_section_unavailable),
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
        if (plan != null) EditorCompare { after ->
            val rows = if (after) plan.after else plan.before
            val focus = if (after) plan.focusId else heading.headingId
            val sections = remember(rows) { NotebookSectionTools.sections(rows).filterNot { rows[it.start].isPendingDeletion() } }
            val index = sections.indexOfFirst { it.headingId == focus }
            val window = (index - 3).coerceIn(0, maxOf(0, sections.size - 7))
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                if (window > 0) Text("…")
                sections.drop(window).take(7).forEach { section ->
                    Surface(shape = MaterialTheme.shapes.medium, color = if (section.headingId == focus)
                        MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                        SectionRow(section)
                    }
                }
                if (window + 7 < sections.size) Text("…")
                Text(stringResource(R.string.desk_section_position, index + 1, sections.size),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        if (plan == null) {
            HorizontalDivider()
            Text(stringResource(R.string.desk_section_content), style = MaterialTheme.typography.titleSmall)
            val body = draft.source.blocks.subList(heading.start, heading.endExclusive)
            EditorResultPage(body) { block ->
                val caption = if (block.type == NoteBlockType.REFERENCE && block.text.isBlank())
                    uiText("Reference") else block.text.take(240)
                Text(caption, style = if (block.type.isHeading) MaterialTheme.typography.titleSmall
                    else MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun SectionRow(item: NotebookSectionTools.Section) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 10.dp, vertical = 6.dp)
        .padding(start = ((item.level - 1) * 12).dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("H${item.level}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        Text(item.title, Modifier.weight(1f), maxLines = 3, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium)
    }
}
