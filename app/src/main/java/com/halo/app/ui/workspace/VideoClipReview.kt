package com.halo.app.ui.workspace

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.halo.app.R
import com.halo.app.data.workspace.*
import com.halo.app.language.uiText
import com.halo.app.ui.instruments.EditorReview
import com.halo.app.ui.instruments.EditorStrip
import com.halo.app.ui.toolkit.HaloRecordWindow
import com.halo.app.ui.toolkit.MediaRangeControls
import com.halo.app.ui.toolkit.clipClock
import kotlinx.coroutines.*

internal class FileVideoSession(val file: WorkspaceFile, authority: () -> (() -> Unit)) {
    val guard = runCatching { authority().also { it() } }.getOrNull()
    val revoked = mutableStateOf(guard == null)
    val started = mutableStateOf(false)
    val first = mutableIntStateOf(0)
    val last = mutableIntStateOf(Int.MAX_VALUE)
    val mute = mutableStateOf(false)
    var captions by mutableStateOf<CaptionDesk?>(null)
    var showingCaptions by mutableStateOf(false)
    val saved = mutableStateOf<Pair<VideoCut, VideoCutResult>?>(null)
}

@Composable
internal fun VideoClipReview(session: FileVideoSession, state: WorkspaceFileToolsState, model: WorkspaceFileToolsViewModel,
    onPrepared: (WorkspaceFile) -> Unit, onClose: () -> Unit, onOpen: (WorkspaceFile) -> Unit) {
    val video = model.tools.media.video
    val file = session.file
    val guard = session.guard
    val source = remember { WorkspaceFileVersion(file.objectId.value, requireNotNull(file.version)) }
    val local = file.ownership == ContentOwnership.HALO_OWNED && file.sha256 != null
    val stale = file.objectId != state.file?.objectId || file.version != state.file?.version ||
        state.file?.availability !in setOf(WorkspaceFileAvailability.AVAILABLE, WorkspaceFileAvailability.OWNED_LOCAL)
    var revoked by session.revoked
    var attempt by remember { mutableIntStateOf(0) }
    var started by session.started
    LaunchedEffect(guard) {
        if (guard != null) while (isActive) {
            if (runCatching { guard() }.isFailure) { revoked = true; break }
            delay(450)
        }
    }
    val title = stringResource(R.string.editor_video_trim)
    if (guard == null || revoked || runCatching { guard.invoke() }.isFailure || stale && !state.busy) {
        EditorReview(title, onClose, busy = state.busy) {
            Text(stringResource(R.string.editor_video_changed), color = MaterialTheme.colorScheme.error)
            if (state.busy) TextButton(model::cancelOperation) { Text(uiText("Cancel")) }
        }
        return
    }
    if (!local) {
        EditorReview(title, onClose, stringResource(R.string.editor_video_prepare),
            enabled = file.sizeBytes == null || file.sizeBytes <= VIDEO_INPUT_LIMIT, busy = state.busy, onApply = {
                started = true
                model.prepareVideo(file, guard, onPrepared)
            }) {
            Text(file.displayName, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.editor_video_prep_hint))
            if (state.busy) TextButton(model::cancelOperation) { Text(uiText("Cancel")) }
            if ((started && state.error) || (file.sizeBytes ?: 0L) > VIDEO_INPUT_LIMIT)
                Text(stringResource(R.string.editor_video_unavailable), color = MaterialTheme.colorScheme.error)
        }
        return
    }
    val metadata = key(source, attempt) {
        produceState<Result<VideoDetails>?>(null) {
            value = try { Result.success(video.info(source)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (e: Exception) { Result.failure(e) }
        }.value
    }
    val details = metadata?.getOrNull()
    if (details == null || details.durationMs < VIDEO_MINIMUM) {
        EditorReview(title, onClose) {
            Text(file.displayName)
            if (metadata == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else {
                Text(stringResource(R.string.editor_video_unavailable), color = MaterialTheme.colorScheme.error)
                OutlinedButton({ attempt++ }) { Text(uiText("Try again")) }
                TextButton({ onOpen(file) }) { Text(stringResource(R.string.file52_open_original)) }
            }
        }
        return
    }
    val duration = details.durationMs
    var first by session.first
    var last by session.last
    val range = HaloRecordWindow(first, minOf(last, duration))
    var mute by session.mute
    val cut = VideoCut(first, range.endMs, mute)
    var saved by session.saved
    val receipt = saved?.takeIf { it.first == cut }?.second
    var editing by remember { mutableStateOf(false) }
    val playback = remember(file) { LocalVideoPreview(file) }
    val enabled = !state.busy && !stale
    val desk = session.captions
    if (desk != null && session.showingCaptions) {
        VideoCaptionReview(session, desk, state, model, details, range, receipt, playback, enabled, guard, onOpen)
        return
    }
    fun closeReview() {
        playback.stop()
        if (desk?.unsaved == true) {
            desk.opening = null
            desk.leaving = true
        } else onClose()
    }
    if (desk?.leaving == true) {
        EditorReview(stringResource(R.string.desk_leave_track), { desk.leaving = false },
            stringResource(R.string.desk_discard_track), onApply = { desk.opening?.let(onOpen) ?: onClose() }) {
            Text(stringResource(R.string.desk_leave_hint))
        }
        return
    }
    EditorReview(title, ::closeReview,
        confirm = if (receipt == null) stringResource(R.string.editor_video_save) else uiText("Open copy"),
        enabled = enabled && !editing && (range.durationMs < duration || mute), busy = state.busy, onApply = {
            playback.stop()
            if (receipt != null && desk?.unsaved == true) {
                desk.opening = receipt.file
                desk.leaving = true
            } else if (receipt != null) onOpen(receipt.file) else {
                started = true
                model.trimVideo(file, cut, guard) { saved = cut to it; desk?.saved = null }
            }
        }) {
        Text(file.displayName + " · ${details.width} × ${details.height} · ${clipClock(duration)}",
            style = MaterialTheme.typography.labelLarge)
        if (state.busy) OutlinedButton(model::cancelOperation, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.editor_video_cancel))
        } else if (started && state.error) {
            Text(stringResource(R.string.editor_video_failed), color = MaterialTheme.colorScheme.error)
        }
        if (receipt != null) Text(stringResource(R.string.editor_video_saved, clipClock(receipt.details.durationMs)),
            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        LocalVideoPlayer(file, details, playback, mute, enabled, guard)
        if (playback.failed) Text(stringResource(R.string.editor_clip_unavailable), color = MaterialTheme.colorScheme.error)
        VideoFrames(file, range, enabled && !editing, guard) { at -> playback.play(at, range.endMs) }
        MediaRangeControls(range, duration, enabled, playback.requested, playback.position,
            onChange = { first = it.startMs; last = it.endMs; started = false; desk?.saved = null; desk?.boundary = false },
            onPlay = { playback.play(it, range.endMs) }, onStop = playback::stop,
            minimum = VIDEO_MINIMUM, canPlay = playback.ready, onEditing = { editing = it })
        if (details.audio) FilterChip(mute, { mute = !mute; started = false; desk?.saved = null }, enabled = enabled,
            label = { Text(stringResource(R.string.editor_video_mute)) })
        else Text(stringResource(R.string.editor_video_silent))
        OutlinedButton({
            playback.stop()
            if (desk == null) session.captions = CaptionDesk(details.durationMs)
            session.showingCaptions = true
            started = false
        }, Modifier.fillMaxWidth(), enabled = enabled && !editing && range.durationMs >= VIDEO_MINIMUM) {
            Text(stringResource(R.string.desk_captions))
        }
        if (desk?.unsaved == true) Text(stringResource(R.string.desk_track_draft), color = MaterialTheme.colorScheme.primary)
        Text(stringResource(R.string.editor_video_hint), style = MaterialTheme.typography.bodySmall)
    }
}

@Stable
internal class LocalVideoPreview(private val file: WorkspaceFile) {
    var player by mutableStateOf<ExoPlayer?>(null)
    var requested by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var position by mutableIntStateOf(0)
    var offset by mutableIntStateOf(0)
    var end by mutableIntStateOf(0)
    val ready get() = player != null && !failed
    fun play(start: Int, stop: Int) {
        val engine = player ?: return
        if (failed || stop <= start) return
        position = start
        end = stop
        requested = true
        offset = start
        try {
            val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start.toLong()).setEndPositionMs(stop.toLong()).build()
            engine.setMediaItem(MediaItem.Builder().setUri(file.uri).setClippingConfiguration(clip).build())
            engine.prepare()
            engine.play()
        } catch (_: Exception) { requested = false; failed = true }
    }
    fun stop() { player?.pause(); requested = false }
    fun seek(at: Int) {
        position = at
        val engine = player ?: return
        try {
            stop()
            engine.setMediaItem(MediaItem.fromUri(file.uri), at.toLong())
            engine.prepare()
        } catch (_: Exception) { requested = false; failed = true }
    }
}

@Composable
internal fun LocalVideoPlayer(file: WorkspaceFile, details: VideoDetails, playback: LocalVideoPreview,
    mute: Boolean, enabled: Boolean, guard: () -> Unit, captionText: String? = null) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val texture = remember(context) { TextureView(context) }
    val ratio = details.width.toFloat() / details.height
    Box(Modifier.fillMaxWidth().heightIn(max = 212.dp).background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(factory = { texture }, modifier = Modifier.aspectRatio(ratio, matchHeightConstraintsFirst = true))
        if (!captionText.isNullOrBlank()) {
            Text(captionText, Modifier.align(Alignment.BottomCenter).padding(6.dp)
                .background(Color.Black.copy(alpha = 0.84f), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 4.dp),
                color = Color.White, style = MaterialTheme.typography.bodyMedium, maxLines = 3,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
    DisposableEffect(file, owner, enabled, texture) {
        var local: ExoPlayer? = null
        if (enabled) try {
            guard()
            val player = ExoPlayer.Builder(context.applicationContext).build()
            local = player
            playback.failed = false
            playback.player = player
            player.setVideoTextureView(texture)
            player.volume = if (mute) 0f else 1f
            player.addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    if (playback.player === player) {
                        playback.failed = true
                        playback.requested = false
                    }
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playback.player === player && playbackState == Player.STATE_ENDED) playback.requested = false
                }
            })
            player.setMediaItem(MediaItem.fromUri(file.uri), playback.position.toLong())
            player.prepare()
        } catch (_: Exception) { playback.failed = true }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) playback.stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            playback.requested = false
            playback.player = null
            local?.clearVideoTextureView(texture)
            local?.release()
        }
    }
    LaunchedEffect(mute, playback.player) { playback.player?.volume = if (mute) 0f else 1f }
    LaunchedEffect(playback.requested, playback.offset, playback.end) {
        while (playback.requested) {
            val player = playback.player ?: break
            playback.position = (playback.offset + player.currentPosition.toInt()).coerceIn(playback.offset, playback.end)
            if (playback.position >= playback.end || runCatching { guard() }.isFailure) playback.stop()
            delay(65)
        }
    }
}

@Composable
private fun VideoFrames(file: WorkspaceFile, range: HaloRecordWindow, enabled: Boolean, guard: () -> Unit, play: (Int) -> Unit) {
    if (Build.VERSION.SDK_INT < 27) return
    val context = LocalContext.current
    val frames = key(file, range, enabled) {
        produceState<List<Pair<Int, Bitmap>>>(emptyList()) {
            if (!enabled) return@produceState
            delay(240)
            value = withContext(Dispatchers.IO) {
                val reader = MediaMetadataRetriever()
                try {
                    guard()
                    reader.setDataSource(context, file.uri)
                    (0 until 5).mapNotNull { index ->
                        ensureActive()
                        guard()
                        val at = range.startMs + (range.durationMs - 1) * index / 5
                        reader.getScaledFrameAtTime(at * 1000L, MediaMetadataRetriever.OPTION_CLOSEST, 216, 144)?.let { at to it }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { emptyList() }
                finally { reader.release() }
            }
        }.value
    }
    if (frames.isNotEmpty()) EditorStrip {
        for ((at, bitmap) in frames) {
            val time = clipClock(at)
            Column(Modifier.clickable(enabled, onClickLabel = stringResource(R.string.editor_video_thumbs, time)) { play(at) }) {
                Image(bitmap.asImageBitmap(), null, Modifier.size(100.dp, 66.dp), contentScale = ContentScale.Crop)
                Text(time, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
