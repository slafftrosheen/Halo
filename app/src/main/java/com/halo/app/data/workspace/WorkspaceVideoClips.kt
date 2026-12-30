package com.halo.app.data.workspace

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

internal const val VIDEO_INPUT_LIMIT = 256L * 1024 * 1024
internal const val VIDEO_OUTPUT_LIMIT = 64L * 1024 * 1024
internal const val VIDEO_DURATION_LIMIT = 7_200_000
internal const val VIDEO_MINIMUM = 500
internal val videoTypes = setOf("video/mp4", "video/quicktime", "video/x-matroska", "video/webm", "video/3gpp")

internal data class VideoDetails(val durationMs: Int, val width: Int, val height: Int, val audio: Boolean)
internal data class VideoCut(val startMs: Int, val endMs: Int, val mute: Boolean) {
    val durationMs get() = endMs - startMs
    fun validate(input: VideoDetails) {
        require(startMs >= 0 && endMs in 1..input.durationMs && durationMs >= VIDEO_MINIMUM)
        require(!mute || input.audio)
        require(mute || durationMs != input.durationMs)
    }
    fun verify(input: VideoDetails, output: VideoDetails) {
        validate(input)
        require(output.audio == (input.audio && !mute))
        // Permit frame rounding and an AAC packet, never an approximate whole-second seek.
        require(abs(output.durationMs - durationMs) <= minOf(125, durationMs / 8))
    }
}
internal data class VideoCutResult(val file: WorkspaceFile, val details: VideoDetails)

/** Local-only media. Reading metadata never imports a source, starts a player or dispatches a provider. */
internal class WorkspaceVideoClips(private val context: Context, private val files: WorkspaceFileRepository,
    private val versions: WorkspaceFileVersions, val authority: () -> (() -> Unit)) {
    private val encoding = Mutex()

    private suspend fun local(source: WorkspaceFileVersion): WorkspaceFile = versions.current(source).also {
        require(it.mimeType in videoTypes && it.ownership == ContentOwnership.HALO_OWNED && it.sha256 != null &&
            it.uri.scheme == "content" && (it.sizeBytes ?: 0L) in 1L..VIDEO_INPUT_LIMIT)
    }

    suspend fun info(source: WorkspaceFileVersion): VideoDetails = withContext(Dispatchers.IO) {
        val verify = authority()
        verify()
        val file = local(source)
        videoDetails { setDataSource(context, file.uri) }.also { local(source); verify() }
    }

    suspend fun trim(source: WorkspaceFileVersion, cut: VideoCut, verifyAccess: () -> Unit = authority()): VideoCutResult =
        encoding.withLock {
            verifyAccess()
            val original = local(source)
            val input = info(source)
            cut.validate(input)
            check(versions.pin(source, VIDEO_INPUT_LIMIT).sha256 == original.sha256)
            verifyAccess()
            val output = File(context.cacheDir, "halo-clip-${UUID.randomUUID()}.mp4")
            try {
                check(withTimeoutOrNull(900_000L) { encode(original.uri, input.audio, cut, output, verifyAccess); true } == true)
                val details = withContext(Dispatchers.IO) {
                    check(output.isFile && output.length() in 12L..VIDEO_OUTPUT_LIMIT)
                    videoDetails { setDataSource(output.absolutePath) }.also { cut.verify(input, it) }
                }
                currentCoroutineContext().ensureActive()
                verifyAccess()
                check(versions.pin(source, VIDEO_INPUT_LIMIT).sha256 == original.sha256)
                val bytes = withContext(Dispatchers.IO) { output.readBytes() }
                val metadata = JSONObject().put("operation", "video-trim").put("sourceVersion", source.version)
                    .put("startMs", cut.startMs).put("endMs", cut.endMs).put("mute", cut.mute)
                    .put("outputDurationMs", details.durationMs).toString()
                val name = original.displayName.substringBeforeLast('.').take(80).ifBlank { "Halo" } + "-clip.mp4"
                verifyAccess()
                val result = files.createManagedFile(name, "video/mp4", bytes, source.objectId, source.version, metadata,
                    validateSource = { verifyAccess(); check(local(source).sha256 == original.sha256) })
                VideoCutResult(result, details)
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { output.delete() }
            }
        }

    private fun videoDetails(setSource: MediaMetadataRetriever.() -> Unit): VideoDetails {
        val reader = MediaMetadataRetriever()
        try {
            reader.setSource()
            fun number(key: Int) = requireNotNull(reader.extractMetadata(key)?.toIntOrNull())
            val duration = number(MediaMetadataRetriever.METADATA_KEY_DURATION)
            val width = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            val height = number(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            require(width in 1..8192 && height in 1..8192 && duration in 1..VIDEO_DURATION_LIMIT)
            val rotated = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() in setOf(90, 270)
            val audio = reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            return if (rotated) VideoDetails(duration, height, width, audio) else VideoDetails(duration, width, height, audio)
        } finally { reader.release() }
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private suspend fun encode(uri: Uri, audio: Boolean, cut: VideoCut, output: File, checkAccess: () -> Unit) =
        withContext(Dispatchers.Main.immediate) {
            val item = MediaItem.Builder().setUri(uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(cut.startMs.toLong()).setEndPositionMs(cut.endMs.toLong()).build()).build()
            val clip = EditedMediaItem.Builder(item).setRemoveAudio(cut.mute).build()
            val tracks = if (audio && !cut.mute) setOf(C.TRACK_TYPE_VIDEO, C.TRACK_TYPE_AUDIO) else setOf(C.TRACK_TYPE_VIDEO)
            val composition = Composition.Builder(EditedMediaItemSequence.Builder(tracks).addItem(clip).build()).build()
            var transformer: Transformer? = null
            var finished = false
            val watchdog = launch(Dispatchers.IO) {
                while (isActive) {
                    delay(450)
                    checkAccess()
                    check(output.length() <= VIDEO_OUTPUT_LIMIT)
                }
            }
            try {
                // Leave edit-list pre-roll and experimental trim optimisations off.
                val result = suspendCancellableCoroutine<ExportResult> { continuation ->
                    val exporter = Transformer.Builder(context.applicationContext)
                        .setVideoMimeType(MimeTypes.VIDEO_H264).setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                finished = true
                                if (continuation.isActive) continuation.resume(exportResult)
                            }
                            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                                finished = true
                                if (continuation.isActive) continuation.resumeWithException(exportException)
                            }
                        }).build()
                    transformer = exporter
                    exporter.start(composition, output.absolutePath)
                }
                check(result.videoFrameCount > 0)
            } finally {
                watchdog.cancel()
                if (!finished) transformer?.cancel()
            }
        }
}
