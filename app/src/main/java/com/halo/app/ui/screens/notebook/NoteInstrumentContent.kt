package com.halo.app.ui.screens.notebook

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.halo.app.R
import com.halo.app.data.notebook.*
import com.halo.app.ui.icons.HaloIcon
import com.halo.app.ui.instruments.EditorStrip
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.halo.app.language.uiText
import com.halo.app.ui.zone6.Zone6ButtonSheet

@Composable
internal fun NoteInstrumentTable(table: NoteTable, cursor: NoteCell? = null,
    select: ((NoteCell) -> Unit)? = null, pageSize: Int = 8, displayed: List<List<String>> = table.rows) {
    val colors = MaterialTheme.colorScheme
    val horizontal = rememberScrollState()
    var start by remember(table.height, pageSize) { mutableIntStateOf(1) }
    val count = table.bodyRows
    val last = minOf(count, start + pageSize - 1)
    LaunchedEffect(cursor?.row, pageSize, count) {
        val row = cursor?.row ?: 0
        if (row > 0 && row !in start..last) start = 1 + (row - 1) / pageSize * pageSize
    }
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val field = (maxWidth / minOf(3, table.width)).coerceAtLeast(108.dp * density.fontScale.coerceIn(1f, 1.55f))
            val stride = with(density) { field.roundToPx() }
            val viewport = with(density) { maxWidth.roundToPx() }
            LaunchedEffect(cursor?.column, stride, viewport, table.width) {
                val at = cursor?.column ?: return@LaunchedEffect
                val x = stride * at
                if (x < horizontal.value || x + stride > horizontal.value + viewport)
                    horizontal.scrollTo((x - (viewport - stride) / 2).coerceAtLeast(0))
            }
            Column(Modifier.horizontalScroll(horizontal).semantics {
                collectionInfo = CollectionInfo(table.height, table.width)
            }) {
                for (row in listOf(0) + (start..last)) {
                    Row(Modifier.height(IntrinsicSize.Min)) {
                        for (column in table.columns.indices) {
                            val coordinate = NoteCell(row, column)
                            val text = displayed[coordinate.row][coordinate.column]
                            val picked = cursor == coordinate
                            val color = when {
                                picked -> colors.primaryContainer
                                row == 0 -> colors.secondaryContainer
                                row % 2 == 0 -> colors.surfaceContainerLow
                                else -> colors.surface
                            }
                            val cell = Modifier.width(field).fillMaxHeight().heightIn(min = 48.dp)
                                .border(if (picked) 2.dp else .5.dp, if (picked) colors.primary else colors.outlineVariant)
                                .background(color).semantics(mergeDescendants = true) {
                                    collectionItemInfo = CollectionItemInfo(row, 1, column, 1)
                                    if (row == 0) heading()
                                    if (cursor != null) selected = picked
                                    contentDescription = coordinate.name
                                }
                            val interaction = if (select == null) Modifier else Modifier.clickable { select(coordinate) }
                            Box(cell.then(interaction).padding(9.dp), contentAlignment = Alignment.CenterStart) {
                                Text(if (text.isEmpty()) coordinate.name.takeIf { cursor != null }.orEmpty() else text,
                                    modifier = Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (row == 0) FontWeight.SemiBold else FontWeight.Normal,
                                    color = when {
                                        picked -> colors.onPrimaryContainer
                                        row == 0 -> colors.onSecondaryContainer
                                        text.isEmpty() -> colors.onSurfaceVariant
                                        else -> colors.onSurface
                                    },
                                    textAlign = when (table.columns[column]) {
                                        NoteColumn.CENTER -> TextAlign.Center
                                        NoteColumn.RIGHT -> TextAlign.Right
                                        NoteColumn.LEFT -> TextAlign.Left
                                        NoteColumn.PLAIN -> TextAlign.Start
                                    },
                                    maxLines = if (cursor != null) 3 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        if (count > pageSize) EditorStrip {
            IconButton({ start = (start - pageSize).coerceAtLeast(1) }, enabled = start > 1) {
                HaloIcon(R.drawable.ic_halo_action_up, uiText("Previous"))
            }
            Text("$start–$last / $count", style = MaterialTheme.typography.labelLarge)
            IconButton({ start += pageSize }, enabled = last < count) {
                HaloIcon(R.drawable.ic_halo_action_down, uiText("Next"))
            }
        }
    }
}

@Composable
internal fun NoteInstrumentTemplates(onChoose: (String?) -> Unit) {
    val letter = uiText("Letter")
    val cv = uiText("CV")
    val recipe = uiText("Recipe card")
    val meeting = uiText("Meeting notes")
    val invite = uiText("Invitation")
    val templates = listOf(
        letter to "# $letter\n\n${uiText("Dear …,")}\n\n${uiText("Write your message here.")}\n\n${uiText("Sincerely,")}",
        cv to "# $cv\n\n## ${uiText("Contact details")}\n\n## ${uiText("Experience")}\n\n## ${uiText("Education")}\n\n## ${uiText("Skills")}",
        recipe to "# $recipe\n\n## ${uiText("Ingredients")}\n- …\n\n## ${uiText("Steps")}\n1. …",
        meeting to "# $meeting\n\n## ${uiText("Attendees")}\n\n## ${uiText("Decisions")}\n\n## ${uiText("Next steps")}\n- [ ] …",
        invite to "# $invite\n\n## ${uiText("What")}\n\n## ${uiText("When")}\n\n## ${uiText("Where")}\n\n## RSVP",
    )
    Zone6ButtonSheet(uiText("Insert a template"), { onChoose(null) }) {
        templates.forEach { (label, text) -> TextButton(onClick = { onChoose(text) }) { Text(label) } }
    }
}
