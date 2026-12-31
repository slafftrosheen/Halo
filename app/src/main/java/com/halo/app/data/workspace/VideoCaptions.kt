package com.halo.app.data.workspace

import com.halo.app.cross.Cue
import com.halo.app.cross.cueClock
import com.halo.app.cross.readTimedCues

internal enum class VideoCaptionFormat(val extension: String, val mime: String) {
    SRT("srt", "application/x-subrip"), WEBVTT("vtt", "text/vtt")
}

internal const val CAPTION_LIMIT = 160_000
internal const val CAPTION_BYTES = 640_000
internal const val CAPTION_FIELD = 1_500
internal const val MAX_CAPTION_SHIFT = 120_000

internal fun captionTime(text: String): Long? {
    val clock = text.trim().replace(',', '.')
    if (clock.isNotEmpty() && clock.all(Char::isDigit)) return clock.toLongOrNull()?.takeIf { it <= VIDEO_DURATION_LIMIT }
    if (!Regex("""(?:[0-9]{1,2}:)?[0-9]{1,2}:[0-9]{2}(?:\.[0-9]{1,3})?""").matches(clock)) return null
    val slots = clock.substringBefore('.').split(':').map(String::toInt)
    if (slots.takeLast(2).any { it !in 0..59 }) return null
    val ms = slots.fold(0L) { total, part -> total * 60L + part } * 1000 +
        clock.substringAfter('.', "").padEnd(3, '0').toLong()
    return ms.takeIf { it <= VIDEO_DURATION_LIMIT }
}

internal fun Cue.forTrack(durationMs: Int): Cue {
    require(startMs >= 0L && endMs > startMs && endMs <= durationMs.toLong())
    require(words.length in 1..CAPTION_FIELD && words.isNotBlank() && "-->" !in words && '\r' !in words &&
        words.lines().all { it.isNotBlank() } && words.none { it.isISOControl() && it !in "\n\t" })
    WorkspaceTextEncoding.validate(words)
    return this
}

/** Cues always use time on the original video. A projection clips and rebases them once, just
 * before writing. Partly audible speech is excluded unless the reader explicitly includes it. */
internal data class VideoCaptions(val durationMs: Int, val cues: List<Cue>) {
    init {
        require(durationMs in 1..VIDEO_DURATION_LIMIT && cues.size <= 999)
        require(cues.zipWithNext().all { (a, b) -> a.startMs <= b.startMs })
        require(cues.sumOf { it.words.length + 40 } <= CAPTION_LIMIT)
        cues.forEach { it.forTrack(durationMs) }
    }

    fun active(atMs: Int) = cues.filter { atMs >= it.startMs && atMs < it.endMs }

    fun put(index: Int?, cue: Cue): VideoCaptions {
        require(index == null || index in cues.indices)
        val rows = cues.toMutableList()
        val entry = cue.copy(words = cue.words.replace("\r\n", "\n").trim())
        if (index == null) rows.add(entry) else rows[index] = entry
        return copy(cues = rows.sortedBy { it.startMs })
    }

    fun split(index: Int, at: Long, offset: Int): VideoCaptions {
        val cue = cues[index]
        require(at > cue.startMs && at < cue.endMs && offset in 1 until cue.words.length &&
            !cue.words[offset].isLowSurrogate())
        val result = cues.toMutableList()
        result[index] = cue.copy(endMs = at, words = cue.words.take(offset).trim())
        result.add(index + 1, cue.copy(startMs = at, words = cue.words.drop(offset).trim()))
        return copy(cues = result.sortedBy { it.startMs })
    }

    fun join(index: Int): VideoCaptions {
        val a = cues[index]
        val b = cues[index + 1]
        return copy(cues = cues.toMutableList().apply {
            removeAt(index + 1)
            this[index] = Cue(a.startMs, maxOf(a.endMs, b.endMs), a.words + "\n" + b.words)
        })
    }

    fun remove(index: Int) = copy(cues = cues.toMutableList().apply { removeAt(index) })

    fun shift(deltaMs: Int): VideoCaptions {
        require(deltaMs in -MAX_CAPTION_SHIFT..MAX_CAPTION_SHIFT)
        return copy(cues = cues.map { it.copy(startMs = it.startMs + deltaMs, endMs = it.endMs + deltaMs) })
    }

    fun project(start: Int, end: Int, includeBoundary: Boolean, format: VideoCaptionFormat): VideoCaptionCopy {
        require(start >= 0 && end <= durationMs && end > start)
        val candidates = cues.filter { it.startMs < end && it.endMs > start }
        val crossing = candidates.count { it.startMs < start || it.endMs > end }
        val kept = candidates.mapNotNull { item ->
            if (!includeBoundary && (item.startMs < start || item.endMs > end)) null
            else item.copy(startMs = maxOf(item.startMs - start, 0L), endMs = minOf(item.endMs, end.toLong()) - start)
        }
        return VideoCaptionCopy(format, start, end, includeBoundary, crossing, cues.size - candidates.size, kept)
    }

    companion object {
        fun read(durationMs: Int, value: String): VideoCaptions {
            WorkspaceTextEncoding.validate(value)
            val cues = readTimedCues(value, CAPTION_LIMIT).map { it.copy(words = it.words.trim()) }
            return VideoCaptions(durationMs, cues.sortedBy { it.startMs })
        }
    }
}

internal data class VideoCaptionCopy(
    val format: VideoCaptionFormat, val start: Int, val end: Int, val includeBoundary: Boolean,
    val crossing: Int, val outside: Int, val cues: List<Cue>,
) {
    fun encode(): String {
        require(cues.isNotEmpty())
        val web = format == VideoCaptionFormat.WEBVTT
        fun time(ms: Long) = cueClock(ms).let { if (web) it else it.replace('.', ',') }
        val text = buildString {
            if (web) append("WEBVTT\n\n")
            for ((i, cue) in cues.withIndex()) {
                cue.forTrack(end - start)
                if (!web) append(i + 1).append('\n')
                append(time(cue.startMs)).append(" --> ").append(time(cue.endMs)).append('\n')
                val value = if (web) cue.words.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;") else cue.words
                append(value).append("\n\n")
            }
        }
        require(text.length <= CAPTION_LIMIT)
        check(readTimedCues(text, CAPTION_LIMIT) == cues)
        return text
    }
}
