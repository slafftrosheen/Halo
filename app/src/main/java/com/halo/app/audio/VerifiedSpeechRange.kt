package com.halo.app.audio

internal fun verifiedSpeechRange(text: String, start: Int, end: Int): IntRange? =
    if (start in 0 until end && end <= text.length &&
        text.isSpeechCharacterBoundary(start) && text.isSpeechCharacterBoundary(end)) start until end else null

internal fun String.isSpeechCharacterBoundary(index: Int): Boolean =
    index == 0 || index == length || !(this[index - 1].isHighSurrogate() && this[index].isLowSurrogate())
