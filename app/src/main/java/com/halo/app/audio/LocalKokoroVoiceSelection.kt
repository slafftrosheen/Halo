package com.halo.app.audio

import com.halo.sdk.runtime.Storage

/** The existing local voice preference transaction shared by UI and semantic configuration. */
object LocalKokoroVoiceSelection {
    // Both multilingual releases use 510 style vectors of 256 floats per speaker.
    // Imported packs may have no Halo manifest, so inspect the actual speaker table.
    fun voiceCount(multilingual: Boolean, speakerBytes: Long): Int = when {
        !multilingual -> 11
        speakerBytes == 54L * 510 * 256 * 4 -> 54
        speakerBytes == 103L * 510 * 256 * 4 -> 103
        else -> 0
    }

    fun select(storage: Storage, version: String, count: Int, id: Int) {
        require(version.isNotBlank() && version.length <= 200 && count in setOf(11, 54, 103) && id in 0 until count)
        storage.putBatch(strings = mapOf("kokoro_voice" to id.toString(), "kokoro_voice.$version" to id.toString()))
        check(storage.getString("kokoro_voice") == id.toString() && storage.getString("kokoro_voice.$version") == id.toString()) { "Local voice preference was not saved" }
    }
}
