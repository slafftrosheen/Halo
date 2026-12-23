package com.halo.app.wearables

import android.os.SystemClock
import android.view.TextureView
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import kotlinx.coroutines.*
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import javax.net.SocketFactory

/** Only a rendered frame establishes live video. Disable audio before track selection. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal suspend fun playGlassesVideo(view: TextureView, uri: String, sockets: SocketFactory,
    aspect: (Float) -> Unit, rendered: () -> Unit): Unit = withContext(Dispatchers.Main.immediate) {
    val player = ExoPlayer.Builder(view.context.applicationContext).build()
    val ended = CompletableDeferred<Unit>()
    val lastFrame = AtomicLong(0L)
    val started = SystemClock.elapsedRealtime()
    var live = false
    try {
        player.volume = 0f
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
        player.setVideoTextureView(view)
        player.setVideoFrameMetadataListener { _, _, _, _ -> lastFrame.set(SystemClock.elapsedRealtime()) }
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width > 0 && size.height > 0) aspect(size.width * size.pixelWidthHeightRatio / size.height)
            }
            override fun onRenderedFirstFrame() {
                if (!live) {
                    live = true
                    lastFrame.set(SystemClock.elapsedRealtime())
                    rendered()
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) ended.completeExceptionally(IOException("Stream ended"))
            }
            override fun onPlayerError(error: PlaybackException) {
                ended.completeExceptionally(IOException("Camera video unavailable"))
            }
        })
        val source = RtspMediaSource.Factory().setForceUseRtpTcp(true).setSocketFactory(sockets)
            .setTimeoutMs(8000).createMediaSource(MediaItem.fromUri(uri))
        player.setMediaSource(source)
        player.prepare()
        player.play()
        while (true) {
            if (ended.isCompleted) ended.await()
            val now = SystemClock.elapsedRealtime()
            if ((!live && now - started > 20_000L) || (live && now - lastFrame.get() > 8_000L))
                throw IOException("No recent camera frame")
            delay(300)
        }
    } finally {
        player.clearVideoTextureView(view)
        player.release()
    }
}
