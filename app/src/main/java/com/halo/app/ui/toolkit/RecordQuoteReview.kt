package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorResultPage
import com.halo.app.ui.instruments.EditorStrip

/** Captions are foreground draft data. Never put a long transcript in a saved-state bundle. */
internal class RecordTranscriptDraft : androidx.lifecycle.ViewModel() {
    val lines = mutableStateOf(emptyList<HaloRecordCaption>())
    override fun onCleared() { lines.value = emptyList() }
}

internal fun renameRecordSpeakers(lines: List<HaloRecordCaption>, names: Map<Char, String>): List<HaloRecordCaption> {
    require(lines.mapNotNull { it.speaker }.toSet() == names.keys)
    val clean = names.mapValues { (_, name) -> name.trim() }
    val distinct = mutableSetOf<String>()
    for ((id, name) in clean) {
        require(name.length <= 48 && name.none { it.isISOControl() || it == '\uFEFF' || it in '\u202A'..'\u202E' })
        require(name.firstOrNull() !in setOf('=', '+', '-', '@', '＝', '＋', '－', '＠') && "-->" !in name)
        require(distinct.add(name.ifBlank { id.toString() }.lowercase()))
    }
    return lines.map { line -> line.copy(speakerName = line.speaker?.let { clean.getValue(it).takeIf(String::isNotBlank) }) }
}

@Composable
internal fun RecordSpeakerNames(lines: List<HaloRecordCaption>, prefix: String, onClose: () -> Unit,
    onSave: (List<HaloRecordCaption>) -> Unit) {
    val original = remember { lines }
    val names = remember { mutableStateMapOf<Char, String>().apply {
        original.forEach { line -> line.speaker?.let { this[it] = line.speakerName.orEmpty() } }
    } }
    val values = names.toMap()
    val result = remember(values, lines) { if (original != lines) null else runCatching { renameRecordSpeakers(lines, values) }.getOrNull() }
    EditorReview(stringResource(R.string.editor_speakers), onClose, uiText("Apply"),
        enabled = result != null && result != lines, onApply = { if (result != null) onSave(result) }) {
        Text(stringResource(R.string.editor_speakers_help), style = MaterialTheme.typography.bodyMedium)
        if (result == null) Text(stringResource(if (original != lines) R.string.editor_review_again else R.string.editor_speakers_error),
            color = MaterialTheme.colorScheme.error)
        for ((key, name) in values.toSortedMap()) {
            OutlinedTextField(name, { names[key] = it.take(48).trimEnd { char -> char.isHighSurrogate() } },
                singleLine = true, label = { Text("$prefix $key") }, modifier = Modifier.fillMaxWidth())
        }
    }
}

internal fun recordQuoteText(original: List<HaloRecordCaption>, chosen: Set<Int>, prefix: String): String {
    require(chosen.size in 1..24)
    return chosen.sorted().joinToString("\n\n") { index ->
        val item = original[index]
        require(item.startMs >= 0 && item.endMs > item.startMs && item.text.isNotBlank())
        val voice = item.speakerLabel(prefix)?.let { " · $it" }.orEmpty()
        "[${clipClock(item.startMs)} – ${clipClock(item.endMs)}]$voice\n${item.text}"
    }
}

@Composable
internal fun RecordQuoteReview(
    captions: List<HaloRecordCaption>, initial: HaloRecordCaption?, prefix: String,
    busy: Boolean, onClose: () -> Unit, onSave: (String, String) -> Unit,
) {
    val source = remember { captions }
    val start = initial?.let { source.indexOf(it) } ?: -1
    var selected by remember { mutableStateOf(if (start < 0) emptySet() else setOf(start)) }
    var preview by remember { mutableStateOf(start >= 0) }
    var search by remember { mutableStateOf("") }
    val defaultTitle = stringResource(R.string.editor_quote_title)
    var title by remember { mutableStateOf(defaultTitle) }
    val matches = remember(source, search) {
        source.indices.filter { i ->
            source[i].text.contains(search.trim(), true) || source[i].speakerLabel(prefix)?.contains(search.trim(), true) == true
        }
    }
    val body = remember(captions, selected, prefix) { if (captions != source) null else
        runCatching { recordQuoteText(source, selected, prefix) }.getOrNull() }
    EditorReview(stringResource(R.string.editor_quote), onClose,
        confirm = if (preview) stringResource(R.string.editor_quote_open) else uiText("Preview"),
        enabled = body != null && (!preview || title.isNotBlank()), busy = busy,
        onApply = { if (body != null) { if (preview) onSave(title.trim(), body) else preview = true } }) {
        Text(stringResource(R.string.editor_quote_multi, selected.size), style = MaterialTheme.typography.titleSmall)
        if (source != captions || body == null && selected.isNotEmpty())
            Text(stringResource(R.string.editor_quote_invalid), color = MaterialTheme.colorScheme.error)
        if (preview) {
            Text(stringResource(R.string.editor_quote_help), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(title, { title = it.take(80).trimEnd { c -> c.isHighSurrogate() } }, Modifier.fillMaxWidth(),
                enabled = !busy, singleLine = true, label = { Text(uiText("Title")) })
            TextButton({ preview = false }, enabled = !busy) { Text(stringResource(R.string.editor_quote_pick)) }
            Text(body.orEmpty(), style = MaterialTheme.typography.bodyLarge)
        } else {
            OutlinedTextField(search, { search = it.take(100) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text(uiText("Find in transcript")) })
            if (selected.isNotEmpty()) EditorStrip {
                for (id in selected.sorted()) InputChip(true, { selected = selected - id },
                    label = { Text(clipClock(source[id].startMs) + "  ×") })
            }
            if (matches.isEmpty()) Text(uiText("No matches"))
            EditorResultPage(matches) { index ->
                val item = source[index]
                val isSelected = index in selected
                Surface(selected = isSelected, onClick = {
                    selected = if (isSelected) selected - index else selected + index
                }, modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                    color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                    enabled = isSelected || selected.size < 24) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(listOfNotNull(clipClock(item.startMs), item.speakerLabel(prefix)).joinToString(" · "),
                            style = MaterialTheme.typography.labelLarge, fontFamily = FontFamily.Monospace)
                        Text(item.text)
                    }
                }
            }
        }
    }
}
