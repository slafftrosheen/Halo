package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon
import kotlin.math.roundToInt

@Composable
internal fun RecordChoice(label: String, selected: Boolean, detail: String? = null, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) colors.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .selectable(selected, role = Role.RadioButton, onClick = choose).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium)
            }
            if (selected) HaloIcon(R.drawable.halo_ic_check, null, Modifier.size(22.dp))
        }
    }
}

@Composable
internal fun RecordSpeakerSelection(captions: List<HaloRecordCaption>, speaker: String?, onSelect: (String?) -> Unit) {
    val counts = remember(captions) { captions.mapNotNull { it.speaker }.groupingBy { it }.eachCount().toSortedMap() }
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).selectableGroup(),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RecordChoice(uiText("All speakers"), speaker == null,
            stringResource(R.string.record_line_count, captions.size)) { onSelect(null) }
        val prefix = uiText("Speaker")
        for ((key, count) in counts) {
            RecordChoice(captions.first { it.speaker == key }.speakerLabel(prefix).orEmpty(), speaker == key.toString(),
                stringResource(R.string.record_line_count, count)) { onSelect(key.toString()) }
        }
    }
}

internal data class RecordLineContext(val before: HaloRecordCaption?, val after: HaloRecordCaption?)

/** Callers provide only lines inside the active trim and speaker selection. */
internal fun recordLineContext(source: List<HaloRecordCaption>, match: HaloRecordCaption): RecordLineContext? {
    val index = source.indexOf(match)
    if (index < 0 || source.size < 2) return null
    return RecordLineContext(source.getOrNull(index - 1), source.getOrNull(index + 1))
}

@Composable
internal fun RecordContextLine(line: HaloRecordCaption, translated: String?, easy: Boolean, prefix: String) {
    val colors = MaterialTheme.colorScheme
    val style = if (easy) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium
    Surface(shape = MaterialTheme.shapes.small, color = colors.surface, contentColor = colors.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(listOfNotNull(recordTime(line.startMs), line.speakerLabel(prefix)).joinToString(" · "),
                style = MaterialTheme.typography.labelMedium)
            Text(line.text, style = style)
            if (translated != null) Text(translated, style = style, color = colors.primary)
        }
    }
}

/** The last live page follows incoming captions. Reviewing a stopped recording stays on the chosen page. */
internal fun recordPageOffset(page: Int, count: Int, live: Boolean): Int? {
    if (count <= 0) return null
    val last = (count - 1) / TRANSCRIPT_WINDOW
    val bounded = page.coerceIn(0, last)
    return if (live && bounded == last) null else bounded * TRANSCRIPT_WINDOW
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordTranscriptPages(
    matches: List<HaloRecordCaption>, range: IntRange, recording: Boolean, onBrowse: (Int?) -> Unit,
) {
    var choosing by remember { mutableStateOf<Int?>(null) }
    val current = range.first / TRANSCRIPT_WINDOW
    val title = stringResource(R.string.record_page_choose)
    fun open(page: Int) {
        choosing = null
        onBrowse(recordPageOffset(page, matches.size, recording))
    }
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        TextButton(onClick = { open(current - 1) }, enabled = range.first > 0,
            modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.capture_earlier)) }
        OutlinedButton(onClick = { choosing = current }, contentPadding = PaddingValues(horizontal = 10.dp),
            modifier = Modifier.heightIn(min = 48.dp).semantics { stateDescription = title }) {
            Text(stringResource(R.string.capture_range, range.first + 1, range.last + 1, matches.size))
            Spacer(Modifier.width(6.dp))
            HaloIcon(R.drawable.halo_ic_chevron_down, null, Modifier.size(18.dp))
        }
        TextButton(onClick = { open(current + 1) }, enabled = range.last < matches.lastIndex,
            modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.capture_later)) }
    }
    choosing?.let { initial ->
        val last = matches.lastIndex / TRANSCRIPT_WINDOW
        var proposed by remember { mutableIntStateOf(initial) }
        val page = proposed.coerceIn(0, last)
        AlertDialog(onDismissRequest = { choosing = null }, title = { Text(title) }, text = {
            RecordPagePreview(matches, page, onChange = { proposed = it })
        }, confirmButton = {
            TextButton(onClick = { open(page) }) { Text(stringResource(R.string.record_page_see)) }
        }, dismissButton = {
            TextButton(onClick = { choosing = null }) { Text(stringResource(android.R.string.cancel)) }
        })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordPagePreview(matches: List<HaloRecordCaption>, page: Int, onChange: (Int) -> Unit) {
    if (matches.size <= TRANSCRIPT_WINDOW) return
    val last = matches.lastIndex / TRANSCRIPT_WINDOW
    val range = transcriptWindow(matches.size, page * TRANSCRIPT_WINDOW, live = false)
    val label = stringResource(R.string.record_page_of, page + 1, last + 1)
    val action = stringResource(R.string.record_page_choose)
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium)
        Text(recordTime(matches[range.first].startMs) + " – " + recordTime(matches[range.last].endMs),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Text(matches[range.first].text, maxLines = 2, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onChange(page - 1) }, enabled = page > 0) {
                HaloIcon(HaloGlyph.PREVIOUS, stringResource(R.string.record_page_previous))
            }
            Slider(value = page.toFloat(), onValueChange = { onChange(it.roundToInt()) },
                valueRange = 0f..last.toFloat(), steps = last - 1, modifier = Modifier.weight(1f).semantics {
                    contentDescription = action
                    stateDescription = label
                })
            IconButton(onClick = { onChange(page + 1) }, enabled = page < last) {
                HaloIcon(HaloGlyph.NEXT, stringResource(R.string.record_page_next))
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { onChange(0) }, enabled = page > 0,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.record_page_first)) }
            TextButton(onClick = { onChange(last) }, enabled = page < last,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.record_page_last)) }
        }
        Text(stringResource(R.string.record_page_stays), style = MaterialTheme.typography.bodySmall)
    }
}
