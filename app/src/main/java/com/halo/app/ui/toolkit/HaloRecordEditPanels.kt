package com.halo.app.ui.toolkit

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.language.uiText
import kotlinx.coroutines.CancellationException

@Composable
internal fun HaloRecordTrimPanel(audio: HaloRecordAudio, initial: HaloRecordWindow, allowed: () -> Boolean,
    onClose: () -> Unit, suggested: HaloRecordWindow? = null, onApply: (HaloRecordWindow) -> Unit) {
    var selection by remember(audio, initial, suggested) { mutableStateOf(suggested ?: initial) }
    var peaks by remember(audio) { mutableStateOf<List<Float>?>(null) }
    var failed by remember(audio) { mutableStateOf(false) }
    var playbackFailed by remember(audio) { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val clip = remember(audio) { HaloRecordDraft(audio.file, audio.durationMs / 1000) }
    val preview = rememberHaloRecordTransport(owner.lifecycle, clip, audio, selection,
        allowed = { allowed() && audio.isCurrent() }, onFailure = { playbackFailed = true })
    DisposableEffect(owner, preview) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) preview.release()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(audio) {
        try { peaks = readHaloRecordWaveform(audio) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    com.halo.app.ui.instruments.EditorReview(stringResource(R.string.halo_record_trim_title), onClose,
        confirm = stringResource(R.string.halo_record_trim_apply), enabled = !failed && peaks != null && !editing,
        onApply = {
            preview.release()
            if (allowed() && audio.isCurrent()) onApply(selection) else failed = true
        }) {
        if (suggested != null) {
            Text(stringResource(R.string.editor_clip_suggestion, clipClock(initial.startMs), clipClock(initial.endMs)),
                style = MaterialTheme.typography.bodyMedium)
            if (selection != initial && !editing) TextButton(onClick = {
                preview.release()
                selection = initial
            }) { Text(stringResource(R.string.editor_clip_return)) }
        } else Text(stringResource(R.string.halo_record_trim_description), style = MaterialTheme.typography.bodyMedium)
        if (failed) Text(stringResource(R.string.halo_record_trim_unavailable), color = MaterialTheme.colorScheme.error)
        if (playbackFailed) Text(stringResource(R.string.editor_clip_unavailable), color = MaterialTheme.colorScheme.error)
        peaks?.let { values ->
            val selected = MaterialTheme.colorScheme.primary
            val outside = MaterialTheme.colorScheme.outlineVariant
            val playing = preview.playing || preview.preparing
            Canvas(Modifier.fillMaxWidth().height(78.dp).padding(horizontal = 8.dp)) {
                val barWidth = size.width / values.size
                values.forEachIndexed { index, peak ->
                    val x = (index + .5f) * barWidth
                    val instant = (index + .5f) * audio.durationMs / values.size
                    val length = (size.height * peak / 2f).coerceAtLeast(1.dp.toPx())
                    drawLine(if (instant >= selection.startMs && instant <= selection.endMs) selected else outside,
                        Offset(x, center.y - length), Offset(x, center.y + length), strokeWidth = barWidth * .68f)
                }
                if (playing) {
                    val x = size.width * preview.position / audio.durationMs
                    drawLine(selected, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
                }
            }
            MediaRangeControls(selection, audio.durationMs, !failed, playing, preview.position,
                onChange = { selection = it }, onPlay = { playbackFailed = false; preview.select(it, true) },
                onStop = { if (playing) preview.release() }, onEditing = { editing = it })
        }
    }
}

@Composable
internal fun HaloRecordExportMenu(hasWords: Boolean, onChoose: (HaloRecordExportFormat) -> Unit, onClose: () -> Unit) {
    AlertDialog(onDismissRequest = onClose, title = { Text(stringResource(R.string.halo_record_export)) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HaloRecordExportFormat.entries.forEach { format ->
                OutlinedButton(onClick = { onChoose(format) }, enabled = format == HaloRecordExportFormat.AUDIO || hasWords,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(format.label()) }
            }
            if (!hasWords) Text(stringResource(R.string.halo_record_export_no_words), style = MaterialTheme.typography.bodySmall)
        }
    }, confirmButton = {}, dismissButton = { TextButton(onClose) { Text(uiText("Cancel")) } })
}

@Composable
internal fun HaloRecordExportDialog(review: HaloRecordExportReview, onSave: () -> Unit, onClose: () -> Unit) {
    val lines = remember(review.payload) { review.payload?.lines().orEmpty() }
    AlertDialog(onDismissRequest = onClose, title = { Text(review.format.label()) }, text = {
        val payload = review.payload
        if (payload == null) Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.halo_record_export_audio_copy))
            Text(stringResource(R.string.halo_record_trim_duration, haloRecordControlClock(review.window.durationMs)))
        } else LazyColumn(Modifier.heightIn(max = 370.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            item { Text(stringResource(R.string.halo_record_export_review_words), Modifier.padding(bottom = 8.dp)) }
            items(lines) { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }
    }, confirmButton = { TextButton(onSave) { Text(uiText("Save a copy")) } },
        dismissButton = { TextButton(onClose) { Text(uiText("Cancel")) } })
}

@Composable
internal fun HaloRecordChaptersPanel(chapters: List<HaloRecordChapter>, renamed: List<String>,
    onSeek: (Int) -> Unit, onRename: (HaloRecordChapter, String) -> Unit, onClose: () -> Unit) {
    var editing by remember { mutableStateOf<HaloRecordChapter?>(null) }
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(stringResource(R.string.halo_record_chapters)) }, text = {
        LazyColumn(Modifier.heightIn(max = 370.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item { Text(stringResource(R.string.halo_record_chapters_hint)) }
            items(chapters.size, key = { chapters[it].startMs }) { index ->
                val chapter = chapters[index]
                val label = renamed.firstOrNull { it.substringBefore(':').toIntOrNull() == chapter.startMs }
                    ?.substringAfter(':') ?: stringResource(R.string.halo_record_chapter_number, index + 1)
                val range = "${haloRecordControlClock(chapter.startMs)} – ${haloRecordControlClock(chapter.endMs)}"
                if (editing == chapter) {
                    OutlinedTextField(name, { name = it.take(80) }, label = { Text(uiText("Name")) }, singleLine = true)
                    TextButton(enabled = name.isNotBlank(), onClick = { onRename(chapter, name.trim()); editing = null },
                        modifier = Modifier.heightIn(min = 48.dp)) { Text(uiText("Save")) }
                } else {
                    OutlinedButton(onClick = { onSeek(chapter.startMs) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Column { Text(label); Text(range, style = MaterialTheme.typography.labelMedium) }
                    }
                    TextButton(onClick = { name = label; editing = chapter }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.halo_record_chapter_rename))
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClose) { Text(uiText("Done")) } })
}

@Composable
private fun HaloRecordExportFormat.label() = when (this) {
    HaloRecordExportFormat.AUDIO -> stringResource(R.string.halo_record_export_wave)
    HaloRecordExportFormat.TRANSCRIPT -> stringResource(R.string.halo_record_export_txt)
    HaloRecordExportFormat.SUBTITLES -> stringResource(R.string.halo_record_export_srt)
    HaloRecordExportFormat.WEBVTT -> uiText("WebVTT subtitles")
    HaloRecordExportFormat.TIMELINE -> uiText("CSV timeline")
}
