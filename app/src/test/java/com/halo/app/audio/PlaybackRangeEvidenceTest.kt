package com.halo.app.audio

import com.halo.sdk.provider.PcmEncoding
import com.halo.sdk.provider.PcmSpeech
import com.halo.sdk.provider.SpeechPcmRange
import com.halo.sdk.provider.SpeechRequest
import com.halo.sdk.provider.speechRangeSourceDigest
import org.junit.Assert.*
import org.junit.Test

class PlaybackRangeEvidenceTest {
    private val request = SpeechRequest("Hello world", onPlaybackRange = { _, _ -> })
    private val range = SpeechPcmRange(0, 5, 0)
    private val pcm = PcmSpeech(24_000, 1, PcmEncoding.SIGNED_16_LE, listOf(ByteArray(4)), listOf(range),
        speechRangeSourceDigest(request.text))

    @Test fun exactInputTimingSurvivesTheRoutedPcmPipeline() {
        assertEquals(listOf(range), pcm.rangesForPlayback(request, segmented = true))
        assertEquals(emptyList<SpeechPcmRange>(), pcm.rangesForPlayback(request.copy(onPlaybackRange = null), segmented = true))
    }

    @Test fun offsetFromAnUnprovenOrDifferentTextSegmentIsDiscarded() {
        assertTrue(pcm.copy(rangeSourceDigest = null).rangesForPlayback(request, segmented = true).isEmpty())
        assertTrue(pcm.copy(rangeSourceDigest = speechRangeSourceDigest("Other world"))
            .rangesForPlayback(request, segmented = true).isEmpty())
    }

    @Test fun invalidOffsetsAreDiscardedEvenWithProvenSourceText() {
        val packet = pcm.copy(ranges = listOf(range, range.copy(end = 16), range.copy(frame = -1)))
        assertEquals(listOf(range), packet.rangesForPlayback(request, segmented = true))
    }
}
