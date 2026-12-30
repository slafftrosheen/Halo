package com.halo.app.ui.toolkit

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.icons.HaloIcon

internal const val SCAN_PAGE_LIMIT = 8
internal fun scanHasRoom(pageCount: Int) = pageCount in 0 until SCAN_PAGE_LIMIT

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanImportActions(enabled: Boolean, onPhoto: () -> Unit, onPdf: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onPhoto, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.ic_halo_type_image, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.capture_open_photo))
        }
        OutlinedButton(onClick = onPdf, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            HaloIcon(R.drawable.ic_halo_type_pdf, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.capture_open_pdf))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScanPageNavigator(count: Int, selected: Int?, enabled: Boolean,
    onSelect: (Int) -> Unit, onAdd: () -> Unit, onOrganize: () -> Unit) {
    var menu by remember(count, selected, enabled) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (selected != null && count > 1) IconButton(enabled = enabled && selected > 0,
                onClick = { onSelect(selected - 1) }) {
                HaloIcon(R.drawable.halo_control_chevron_right, stringResource(R.string.scan_control_previous),
                    Modifier.rotate(180f))
            }
            Box(Modifier.weight(1f)) {
                FilledTonalButton(onClick = { menu = true }, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), contentPadding = PaddingValues(8.dp)) {
                    Text(if (selected == null) stringResource(R.string.capture_view_pages, count)
                        else stringResource(R.string.capture_page_count, selected + 1, count),
                        modifier = Modifier.weight(1f, fill = false))
                    Spacer(Modifier.width(6.dp))
                    HaloIcon(R.drawable.halo_ic_chevron_down, null, Modifier.size(20.dp))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    repeat(count) { index ->
                        val active = selected == index
                        DropdownMenuItem(text = { Text(stringResource(R.string.capture_page, index + 1)) },
                            modifier = Modifier.semantics { this.selected = active },
                            trailingIcon = { if (active) HaloIcon(R.drawable.halo_ic_check, null, Modifier.size(20.dp)) },
                            onClick = { menu = false; if (!active) onSelect(index) })
                    }
                }
            }
            if (selected != null && count > 1) IconButton(enabled = enabled && selected < count - 1,
                onClick = { onSelect(selected + 1) }) {
                HaloIcon(R.drawable.halo_control_chevron_right, stringResource(R.string.scan_control_next))
            }
        }
        if (selected != null) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            if (scanHasRoom(count)) TextButton(onClick = onAdd, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                HaloIcon(R.drawable.halo_ic_add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.capture_add_page))
            }
            TextButton(onClick = onOrganize, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
                HaloIcon(R.drawable.halo_ic_sort, null, Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.capture_organize_pages))
            }
        }
        if (!scanHasRoom(count)) Text(stringResource(R.string.scan_control_full, SCAN_PAGE_LIMIT),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal const val TRANSCRIPT_WINDOW = 8

internal fun transcriptMatches(lines: List<HaloRecordCaption>, translations: Map<Int, String>,
    query: String, speaker: String?): List<HaloRecordCaption> {
    val term = query.trim()
    return lines.filter { line ->
        (speaker == null || line.speaker?.toString() == speaker) &&
            (term.isEmpty() || line.text.contains(term, ignoreCase = true) ||
                translations[line.startMs]?.contains(term, ignoreCase = true) == true)
    }
}

/** A null offset follows the live edge. Reviewing a stopped recording starts with the first line. */
internal fun transcriptWindow(count: Int, offset: Int?, live: Boolean): IntRange {
    if (count <= 0) return IntRange.EMPTY
    val lastStart = (count - 1) / TRANSCRIPT_WINDOW * TRANSCRIPT_WINDOW
    val start = (offset ?: if (live) lastStart else 0).coerceIn(0, lastStart)
    return start until minOf(start + TRANSCRIPT_WINDOW, count)
}

internal fun transcriptHighlight(text: String, query: String, mark: SpanStyle): AnnotatedString {
    val needle = query.trim()
    if (needle.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        var index = text.indexOf(needle, ignoreCase = true)
        while (index >= 0) {
            val after = index + needle.length
            addStyle(mark, index, after)
            index = text.indexOf(needle, after, ignoreCase = true)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RecordTranscript(
    captions: List<HaloRecordCaption>, translations: Map<Int, String>, recording: Boolean, easy: Boolean,
    searching: Boolean, speaker: String?, canSeek: Boolean, onSearch: (Boolean) -> Unit,
    onSpeaker: () -> Unit, clearSpeaker: () -> Unit, onPlay: (Int) -> Unit,
    currentStartMs: Int? = null, onPause: (() -> Unit)? = null,
    onQuote: ((HaloRecordCaption) -> Unit)? = null,
) {
    // Keep searches in the same foreground lifetime as the transcript itself.
    var query by remember(searching) { mutableStateOf("") }
    val first = captions.firstOrNull()?.startMs
    var offset by remember(query, speaker, recording, first) { mutableStateOf<Int?>(null) }
    var following by remember(query, speaker, recording, first) { mutableStateOf(false) }
    val source = remember(captions, speaker) {
        if (speaker == null) captions else captions.filter { it.speaker?.toString() == speaker }
    }
    // Observe late on-device translations without rescanning all captions for every playhead tick.
    val matches by remember(source, translations, query) {
        derivedStateOf { if (query.isBlank()) source else transcriptMatches(source, translations, query, null) }
    }
    val range = transcriptWindow(matches.size, offset, recording)
    val prefix = uiText("Speaker")
    val colors = MaterialTheme.colorScheme
    val mark = SpanStyle(background = colors.tertiaryContainer, color = colors.onTertiaryContainer)
    val current = if (currentStartMs == null) -1 else matches.indexOfFirst { it.startMs == currentStartMs }
    LaunchedEffect(following, current) {
        if (following && current >= 0) offset = current / TRANSCRIPT_WINDOW * TRANSCRIPT_WINDOW
    }
    fun browse(start: Int?) {
        following = false
        offset = start
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(uiText(if (recording) "Live words" else "Transcript"),
            Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        if (captions.isEmpty()) return@Column
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = searching, onClick = { onSearch(!searching) }, modifier = Modifier.heightIn(min = 48.dp),
                leadingIcon = { HaloIcon(HaloGlyph.SEARCH, null, Modifier.size(18.dp)) },
                label = { Text(stringResource(R.string.capture_find)) })
            if (onPause != null) TextButton(onClick = onPause, modifier = Modifier.heightIn(min = 48.dp)) {
                HaloIcon(HaloGlyph.PAUSE, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(uiText("Pause"))
            }
            if (!recording && matches.size > TRANSCRIPT_WINDOW && (canSeek || following)) {
                FilterChip(selected = following, onClick = { following = !following },
                    modifier = Modifier.heightIn(min = 48.dp),
                    leadingIcon = if (following) ({ HaloIcon(R.drawable.halo_ic_check, null, Modifier.size(18.dp)) }) else null,
                    label = { Text(stringResource(R.string.record_page_auto)) })
            }
            if (current >= 0 && current !in range) {
                TextButton(onClick = { offset = current / TRANSCRIPT_WINDOW * TRANSCRIPT_WINDOW },
                    modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.rec_review_here))
                }
            }
            if (recording && offset != null && range.last < matches.lastIndex) {
                TextButton(onClick = { browse(null) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.rec_review_latest))
                }
            }
            if (speaker != null || captions.any { it.speaker != null }) {
                FilterChip(selected = speaker != null, onClick = onSpeaker, modifier = Modifier.heightIn(min = 48.dp),
                    label = { Text(if (speaker == null) uiText("All speakers") else source.firstOrNull()?.speakerLabel(prefix) ?: "$prefix $speaker") })
            }
            if (speaker != null || query.isNotBlank()) TextButton(
                onClick = { query = ""; clearSpeaker() }, modifier = Modifier.heightIn(min = 48.dp)
            ) { Text(stringResource(R.string.capture_clear_filters)) }
        }
        if (searching) HaloTextField(query, { query = it }, VoiceFieldKind.SEARCH,
            Modifier.fillMaxWidth(), maxChars = 150, singleLine = true, clearable = true,
            label = { Text(stringResource(R.string.capture_search_transcript)) })
        if (range.isEmpty()) {
            Text(stringResource(R.string.capture_no_matches), style = MaterialTheme.typography.bodyMedium)
            return@Column
        }
        if (matches.size <= TRANSCRIPT_WINDOW && (query.isNotBlank() || speaker != null)) {
            Text(stringResource(R.string.capture_range, 1, matches.size, matches.size),
                style = MaterialTheme.typography.labelLarge)
        }
        if (matches.size > TRANSCRIPT_WINDOW) {
            key(query, speaker, first, recording) {
                RecordTranscriptPages(matches, range, recording, ::browse)
            }
        }
        if (canSeek) Text(stringResource(R.string.capture_play_hint), style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant)
        range.forEach { index ->
            val line = matches[index]
            val here = index == current
            val context = remember(source, line, query.isNotBlank()) {
                if (query.isBlank()) null else recordLineContext(source, line)
            }
            var expanded by remember(line, query, speaker, recording) { mutableStateOf(false) }
            Surface(shape = MaterialTheme.shapes.medium,
                color = if (here) colors.secondaryContainer else colors.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (expanded) context?.before?.let {
                        RecordContextLine(it, translations[it.startMs], easy, prefix)
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = { onPlay(line.startMs) }, enabled = canSeek,
                            modifier = Modifier.heightIn(min = 48.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                            if (canSeek) HaloIcon(HaloGlyph.PLAY, null, Modifier.size(18.dp))
                            Text(recordClock(line.elapsedSeconds), fontFamily = FontFamily.Monospace)
                        }
                        if (here) Text(stringResource(R.string.rec_review_position),
                            modifier = Modifier.align(Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium)
                        if (onQuote != null) TextButton({ onQuote(line) }, enabled = canSeek) {
                            Text(stringResource(R.string.editor_quote))
                        }
                        if (line.speaker != null) Text(line.speakerLabel(prefix).orEmpty(),
                            modifier = Modifier.align(Alignment.CenterVertically),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                    }
                    val style = if (easy) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium
                    Text(transcriptHighlight(line.text, query, mark), style = style)
                    translations[line.startMs]?.let {
                        Text(transcriptHighlight(it, query, mark), style = style, color = colors.primary)
                    }
                    if (expanded) context?.after?.let {
                        RecordContextLine(it, translations[it.startMs], easy, prefix)
                    }
                    if (context != null) TextButton(onClick = { expanded = !expanded },
                        modifier = Modifier.heightIn(min = 48.dp)) {
                        HaloIcon(R.drawable.halo_ic_chevron_down, null, Modifier.size(18.dp).rotate(if (expanded) 180f else 0f))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (expanded) R.string.record_context_hide else R.string.record_context_show))
                    }
                }
            }
        }
    }
}
