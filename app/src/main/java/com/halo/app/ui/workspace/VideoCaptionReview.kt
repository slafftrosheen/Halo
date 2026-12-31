@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package com.halo.app.ui.workspace

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halo.app.R
import com.halo.app.cross.Cue
import com.halo.app.cross.cueClock
import com.halo.app.data.workspace.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.*
import com.halo.app.ui.toolkit.HaloRecordWindow
import kotlinx.coroutines.*

@Composable
internal fun VideoCaptionReview(session: FileVideoSession, desk: CaptionDesk, state: WorkspaceFileToolsState,
    model: WorkspaceFileToolsViewModel, details: VideoDetails, range: HaloRecordWindow, clip: VideoCutResult?,
    playback: LocalVideoPreview, enabled: Boolean, guard: () -> Unit, onOpen: (WorkspaceFile) -> Unit) {
    val input = desk.input
    val track = input.track
    val end = minOf(range.endMs, range.startMs + (clip?.details?.durationMs ?: range.durationMs))
    val area = HaloRecordWindow(range.startMs, end)
    val copy = remember(track, area, desk.format, desk.boundary) {
        track.project(area.startMs, end, desk.boundary, desk.format)
    }
    fun close() {
        playback.stop()
        if (desk.page == CaptionPage.TRACK) session.showingCaptions = false else desk.back()
    }
    key(desk.page) {
        when (desk.page) {
            CaptionPage.TRACK -> EditorReview(stringResource(R.string.desk_captions), ::close,
                stringResource(R.string.desk_review_track), enabled && track.cues.isNotEmpty(), state.busy,
                onApply = { playback.stop(); desk.page = CaptionPage.EXPORT }, dismissLabel = uiText("Back")) {
                CaptionPlayer(session, details, playback, area, track, enabled, guard)
                CaptionTools(desk, playback, area, enabled)
                CaptionList(desk, playback, area, enabled)
            }
            CaptionPage.CUE -> CaptionLineReview(desk, requireNotNull(desk.draft), playback, enabled, ::close) { preview ->
                CaptionPlayer(session, details, playback, HaloRecordWindow(0, track.durationMs), preview, enabled, guard)
            }
            CaptionPage.LOAD -> CaptionImport(desk, model, guard, enabled, ::close)
            CaptionPage.EXPORT -> CaptionExport(desk, state, model, clip, area, copy, enabled, ::close, onOpen) {
                val previous = desk.input
                desk.exportStarted = true
                model.saveVideoCaptions(session, copy, previous.ref, clip, guard) { saved ->
                    desk.saved = saved
                    if (area.startMs == 0 && area.endMs == track.durationMs || copy.outside == 0 && copy.crossing == 0)
                        desk.savedInput = previous
                }
            }
        }
    }
}

@Composable
private fun CaptionPlayer(session: FileVideoSession, details: VideoDetails, playback: LocalVideoPreview,
    window: HaloRecordWindow, track: VideoCaptions, enabled: Boolean, guard: () -> Unit) {
    val at = playback.position.coerceIn(window.startMs, window.endMs)
    var scrub by remember { mutableStateOf<Int?>(null) }
    val time = scrub ?: at
    val subtitle = remember(track, time) { track.active(time).joinToString("\n") { it.words } }
    LaunchedEffect(window) {
        if (playback.position !in window.startMs until window.endMs) playback.seek(window.startMs)
    }
    LocalVideoPlayer(session.file, details, playback, session.mute.value, enabled, guard, subtitle)
    if (playback.failed) Text(stringResource(R.string.editor_clip_unavailable), color = MaterialTheme.colorScheme.error)
    val seek = stringResource(R.string.desk_seek)
    val position = cueClock(time.toLong())
    Slider(time.toFloat(), { playback.stop(); scrub = it.toInt() }, valueRange = window.startMs.toFloat()..window.endMs.toFloat(),
        enabled = enabled, onValueChangeFinished = { scrub?.let(playback::seek); scrub = null },
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = seek; stateDescription = position })
    EditorActions {
        if (playback.requested) FilledTonalButton(playback::stop) { Text(stringResource(R.string.desk_pause)) }
        else FilledTonalButton({ playback.play(if (at < window.endMs) at else window.startMs, window.endMs) },
            enabled = enabled && playback.ready) { Text(stringResource(R.string.desk_play)) }
        TextButton({ playback.seek(window.startMs) }, enabled = enabled) {
            Text(position, style = MaterialTheme.typography.titleSmall)
        }
    }
    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun CaptionTools(desk: CaptionDesk, playback: LocalVideoPreview, window: HaloRecordWindow, enabled: Boolean) {
    val input = desk.input
    val track = input.track
    val title = stringResource(R.string.desk_track_size, track.cues.size)
    val first = cueClock(window.startMs.toLong())
    val last = cueClock(window.endMs.toLong())
    Text(listOfNotNull(input.name, title).joinToString(" · "), style = MaterialTheme.typography.titleMedium)
    Text("$first – $last", color = MaterialTheme.colorScheme.primary)
    EditorActions {
        FilledTonalButton({
            playback.stop()
            val at = playback.position.takeIf { it in window.startMs until window.endMs } ?: window.startMs
            desk.begin(null, Cue(at.toLong(), minOf(at + 2000, window.endMs).toLong(), ""))
        }, enabled = enabled && track.cues.size < 999) { Text(stringResource(R.string.desk_add_line)) }
        OutlinedButton({ playback.stop(); desk.page = CaptionPage.LOAD }, enabled = enabled) {
            Text(stringResource(R.string.desk_load_track))
        }
        if (track.cues.isNotEmpty()) OutlinedButton({ desk.shiftOpen = !desk.shiftOpen }, enabled = enabled) {
            Text(stringResource(R.string.desk_shift_track))
        }
    }
    if (track.cues.isEmpty()) Text(stringResource(R.string.desk_track_hint), style = MaterialTheme.typography.bodySmall)
    if (desk.shiftOpen) {
        OutlinedTextField(desk.shift, { if (it.length <= 7) desk.shift = it },
            Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
            label = { Text(stringResource(R.string.desk_delta)) })
        val shifted = remember(track, desk.shift) {
            desk.shift.toIntOrNull()?.takeIf { it != 0 }?.let { runCatching { track.shift(it) }.getOrNull() }
        }
        if (desk.shift.isNotEmpty() && shifted == null)
            Text(stringResource(R.string.desk_bad_shift), color = MaterialTheme.colorScheme.error)
        EditorActions {
            TextButton({ desk.shift = "-100" }) { Text("−100 ms") }
            TextButton({ desk.shift = "100" }) { Text("+100 ms") }
            FilledTonalButton({ shifted?.let(desk::edit) }, enabled = enabled && shifted != null) {
                Text(stringResource(R.string.desk_review_apply))
            }
        }
    }
    if (desk.canUndo || desk.canRedo) EditorActions {
        TextButton({ desk.history(false) }, enabled = enabled && desk.canUndo) { Text(uiText("Undo")) }
        TextButton({ desk.history(true) }, enabled = enabled && desk.canRedo) { Text(uiText("Redo")) }
    }
}

@Composable
private fun CaptionList(desk: CaptionDesk, playback: LocalVideoPreview, window: HaloRecordWindow, enabled: Boolean) {
    val cues = desk.input.track.cues
    if (cues.isEmpty()) return
    OutlinedTextField(desk.query, { desk.query = it.take(100) }, Modifier.fillMaxWidth(), singleLine = true,
        enabled = enabled, label = { Text(stringResource(R.string.desk_find_lines)) })
    val rows = remember(cues, desk.query) {
        cues.withIndex().filter { it.value.words.contains(desk.query.trim(), ignoreCase = true) }
    }
    if (rows.isEmpty()) Text(stringResource(R.string.desk_no_lines))
    EditorResultPage(rows) { (i, cue) ->
        val active = playback.position >= cue.startMs && playback.position < cue.endMs
        val outside = cue.startMs >= window.endMs || cue.endMs <= window.startMs
        val partial = !outside && (cue.startMs < window.startMs || cue.endMs > window.endMs)
        val marker = when {
            outside -> stringResource(R.string.desk_outside)
            partial -> stringResource(R.string.desk_crossing)
            else -> null
        }
        Surface(onClick = {
            playback.stop()
            playback.seek(cue.startMs.toInt())
            desk.begin(i, cue)
        }, enabled = enabled, modifier = Modifier.fillMaxWidth().semantics { selected = active },
            color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${i + 1}  ·  ${cueClock(cue.startMs)} – ${cueClock(cue.endMs)}",
                    style = MaterialTheme.typography.labelMedium)
                Text(cue.words, maxLines = 4, overflow = TextOverflow.Ellipsis)
                if (marker != null) Text(marker, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

@Composable
private fun CaptionLineReview(desk: CaptionDesk, draft: CaptionLine, playback: LocalVideoPreview, enabled: Boolean,
    close: () -> Unit, player: @Composable (VideoCaptions) -> Unit) {
    val index = draft.index
    val track = desk.input.track
    val line = draft.value()
    val result = remember(track, index, line) { line?.let { runCatching { track.put(index, it) }.getOrNull() } }
    val unchanged = index != null && draft.original == line
    fun finish(next: VideoCaptions) {
        playback.stop()
        desk.edit(next)
    }
    EditorReview(stringResource(if (index == null) R.string.desk_add_line else R.string.desk_edit_line), close,
        stringResource(R.string.desk_review_apply), enabled && result != null && !unchanged,
        onApply = { if (result != null) finish(result) }) {
        player(result ?: track)
        OutlinedTextField(draft.text, { if (it.text.length <= CAPTION_FIELD) draft.text = it },
            Modifier.fillMaxWidth(), enabled = enabled, minLines = 2, maxLines = 8,
            label = { Text(stringResource(R.string.desk_caption_text)) })
        OutlinedTextField(draft.start, { if (it.length <= 16) draft.start = it },
            Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
            label = { Text(stringResource(R.string.editor_clip_in)) })
        OutlinedTextField(draft.end, { if (it.length <= 16) draft.end = it },
            Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
            label = { Text(stringResource(R.string.editor_clip_out)) })
        EditorActions {
            TextButton({ draft.start = cueClock(playback.position.toLong()) }, enabled = enabled) {
                Text(stringResource(R.string.editor_clip_mark_start))
            }
            TextButton({ draft.end = cueClock(playback.position.toLong()) }, enabled = enabled) {
                Text(stringResource(R.string.editor_clip_mark_end))
            }
            OutlinedButton({ draft.nudge(-100, track.durationMs) },
                enabled = enabled && line != null && line.startMs >= 100L) { Text("−100 ms") }
            OutlinedButton({ draft.nudge(100, track.durationMs) },
                enabled = enabled && line != null && line.endMs + 100 <= track.durationMs) { Text("+100 ms") }
            if (line != null && result != null) TextButton(
                { playback.play(line.startMs.toInt(), line.endMs.toInt()) }, enabled = enabled && playback.ready) {
                Text(stringResource(R.string.editor_preview_play))
            }
        }
        if (result == null && (draft.text.text.isNotBlank() || index != null))
            Text(stringResource(R.string.desk_bad_line), color = MaterialTheme.colorScheme.error)
        if (index != null && unchanged) {
            HorizontalDivider()
            Text(stringResource(R.string.desk_divide_hint), style = MaterialTheme.typography.bodySmall)
            val split = draft.text.selection
            val at = playback.position.toLong()
            val valid = split.collapsed && split.start in 1 until draft.original.words.length &&
                at > draft.original.startMs && at < draft.original.endMs
            val divided = remember(track, index, split, at, playback.requested) {
                if (!valid || playback.requested) null else runCatching { track.split(index, at, split.start) }.getOrNull()
            }
            val combined = remember(track, index) {
                if (index == track.cues.lastIndex) null else runCatching { track.join(index) }.getOrNull()
            }
            EditorActions {
                OutlinedButton({ divided?.let(::finish) }, enabled = enabled && divided != null && !playback.requested) {
                    Text(stringResource(R.string.desk_divide))
                }
                if (combined != null) OutlinedButton({ finish(combined) }, enabled = enabled) {
                    Text(stringResource(R.string.desk_join_next))
                }
                if (!draft.deleting) TextButton({ draft.deleting = true }, enabled = enabled) {
                    Text(stringResource(R.string.desk_remove_line), color = MaterialTheme.colorScheme.error)
                }
            }
            if (draft.deleting) EditorActions {
                TextButton({ draft.deleting = false }) { Text(uiText("Cancel")) }
                Button({ finish(track.remove(index)) }, enabled = enabled,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)) {
                    Text(stringResource(R.string.desk_remove_confirm))
                }
            }
        }
    }
}

@Composable
private fun CaptionImport(desk: CaptionDesk, model: WorkspaceFileToolsViewModel, guard: () -> Unit,
    enabled: Boolean, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var reading by remember { mutableStateOf<Job?>(null) }
    val duration = desk.input.track.durationMs
    val video = model.tools.media.video
    val files by model.files.collectAsStateWithLifecycle()
    val objects by model.objects.collectAsStateWithLifecycle()
    val available = remember(files, objects) {
        val active = objects.mapTo(hashSetOf()) { it.id.value }
        files.filter { it.objectId.value in active && it.ownership == ContentOwnership.HALO_OWNED &&
            it.version != null && it.displayName.substringAfterLast('.').lowercase() in setOf("vtt", "srt") &&
            it.availability in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL) }
    }
    fun read(name: String?, source: WorkspaceFileVersion?, load: suspend () -> VideoCaptions) {
        if (reading != null || !enabled) return
        desk.readFailed = false
        desk.pending = null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                guard()
                val track = load()
                guard()
                ensureActive()
                desk.pending = CaptionInput(track, source, name)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { desk.readFailed = true }
            finally { reading = null }
        }
        reading = job
        job.start()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) read(null, null) { video.readCaptions(uri, duration, guard) }
    }
    val pending = desk.pending
    val active = enabled && reading == null
    EditorReview(stringResource(R.string.desk_load_track), close,
        if (pending == null) null else stringResource(R.string.desk_use_track), active, reading != null,
        onApply = { if (pending != null) desk.replace(pending) }) {
        if (reading != null) TextButton({ reading?.cancel() }) { Text(uiText("Cancel")) }
        Text(stringResource(R.string.desk_load_hint), style = MaterialTheme.typography.bodySmall)
        if (desk.readFailed) Text(stringResource(R.string.desk_bad_track), color = MaterialTheme.colorScheme.error)
        if (pending == null) {
            OutlinedButton({
                try { picker.launch(arrayOf("application/x-subrip", "text/*", "application/octet-stream", "application/srt")) }
                catch (_: Exception) { desk.readFailed = true }
            }, Modifier.fillMaxWidth(), enabled = active) { Text(stringResource(R.string.desk_browse_track)) }
            OutlinedTextField(desk.pasted, {
                if (it.length <= CAPTION_LIMIT) {
                    desk.pasted = it
                    desk.readFailed = false
                } else desk.readFailed = true
            }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.desk_paste_track)) },
                enabled = active, minLines = 3, maxLines = 6)
            FilledTonalButton({
                val text = desk.pasted
                read(null, null) { withContext(Dispatchers.Default) { VideoCaptions.read(duration, text) } }
            }, enabled = active && desk.pasted.isNotBlank()) { Text(stringResource(R.string.desk_check_track)) }
            EditorResultPage(available) { file ->
                TextButton({
                    val source = WorkspaceFileVersion(file.objectId.value, requireNotNull(file.version))
                    read(file.displayName, source) { video.readCaptions(source, duration, guard) }
                }, enabled = active) { Text(file.displayName, maxLines = 3, overflow = TextOverflow.Ellipsis) }
            }
        } else {
            if (pending.name != null) Text(pending.name, style = MaterialTheme.typography.labelLarge)
            TextButton({ desk.pending = null }) { Text(stringResource(R.string.desk_change_file)) }
            if (desk.input.track.cues.isNotEmpty())
                Text(stringResource(R.string.desk_replace_track), color = MaterialTheme.colorScheme.primary)
            CaptionRows(pending.track.cues)
        }
    }
}

@Composable
private fun CaptionRows(rows: List<Cue>) {
    Text(stringResource(R.string.desk_track_size, rows.size), style = MaterialTheme.typography.titleMedium)
    EditorResultPage(rows) { cue ->
        HorizontalDivider()
        Text("${cueClock(cue.startMs)} – ${cueClock(cue.endMs)}", style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary)
        Text(cue.words)
    }
}

@Composable
private fun CaptionExport(desk: CaptionDesk, state: WorkspaceFileToolsState, model: WorkspaceFileToolsViewModel,
    clip: VideoCutResult?, area: HaloRecordWindow, copy: VideoCaptionCopy, enabled: Boolean,
    close: () -> Unit, onOpen: (WorkspaceFile) -> Unit, save: () -> Unit) {
    val saved = desk.saved
    val ready = remember(copy) { runCatching { copy.encode() }.isSuccess }
    EditorReview(stringResource(R.string.desk_review_track), close,
        if (saved != null) null else stringResource(R.string.desk_save_track), enabled && (saved != null || ready),
        state.busy, onApply = { if (saved != null) close() else save() },
        dismissLabel = uiText("Back")) {
        if (state.busy) TextButton(model::cancelOperation) { Text(uiText("Cancel")) }
        if (desk.exportStarted && (state.error || state.cancelled))
            Text(stringResource(R.string.desk_track_failed), color = MaterialTheme.colorScheme.error)
        if (saved != null) {
            Text(saved.displayName, style = MaterialTheme.typography.titleLarge)
            if (desk.unsaved) Text(stringResource(R.string.desk_partial_draft), color = MaterialTheme.colorScheme.primary)
            WorkspaceExportButton(saved)
            WorkspaceContinueButton(saved.objectId.value, saved.version)
            if (!desk.unsaved) OutlinedButton({ onOpen(saved) }) { Text(uiText("Open copy")) }
            TextButton({ desk.saved = null; desk.exportStarted = false }) { Text(stringResource(R.string.desk_another_format)) }
        } else {
            if (clip != null) Text(clip.file.displayName, style = MaterialTheme.typography.titleMedium)
            Text("${cueClock(area.startMs.toLong())} – ${cueClock(area.endMs.toLong())}")
            Text(stringResource(R.string.desk_sidecar_hint), style = MaterialTheme.typography.bodySmall)
            EditorActions {
                VideoCaptionFormat.entries.forEach { format ->
                    FilterChip(desk.format == format, { desk.format = format }, enabled = enabled,
                        label = { Text(if (format == VideoCaptionFormat.WEBVTT) "WebVTT" else "SRT") })
                }
            }
            Text(stringResource(R.string.desk_track_skips, copy.outside, copy.crossing))
            if (copy.crossing > 0) FilterChip(desk.boundary, { desk.boundary = !desk.boundary }, enabled = enabled,
                label = { Text(stringResource(R.string.desk_include_crossing)) })
            if (!ready) Text(stringResource(if (copy.cues.isEmpty()) R.string.desk_empty_track else R.string.desk_bad_track),
                color = MaterialTheme.colorScheme.error)
            CaptionRows(copy.cues)
        }
    }
}
