package com.halo.app.audio

import com.halo.sdk.provider.PcmSpeech
import com.halo.sdk.provider.SpeechPcmRange
import com.halo.sdk.provider.SpeechRequest
import com.halo.sdk.provider.speechRangeSourceDigest

/** Segments can only report offsets when their source text covers the whole playback request. */
internal fun PcmSpeech.rangesForPlayback(request: SpeechRequest, segmented: Boolean): List<SpeechPcmRange> {
    if (ranges.isEmpty() || request.onPlaybackRange == null ||
        (segmented && rangeSourceDigest != speechRangeSourceDigest(request.text))) return emptyList()
    return ranges.filter { it.start >= 0 && it.end > it.start && it.end <= request.text.length && it.frame >= 0 }
}
