package com.halo.app.nativeactions

import android.content.res.Configuration
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph
import com.halo.cognition.language.NativePhotoStatus
import java.util.Locale

internal val NativePhotoStatus.stringRes: Int
    get() = when (this) {
        NativePhotoStatus.WAITING -> R.string.halo_photo_waiting
        NativePhotoStatus.SAVED -> R.string.halo_photo_saved
        NativePhotoStatus.NOT_SAVED -> R.string.halo_photo_not_saved
        NativePhotoStatus.UNKNOWN -> R.string.halo_photo_result_unavailable
    }

internal fun localizeNativePhotoReply(text: String): String {
    val status = NativePhotoStatus.entries.firstOrNull { it.reply == text } ?: return text
    val graph = ManualDependencyGraph
    val context = graph.applicationContext
    val config = Configuration(context.resources.configuration).apply {
        setLocale(Locale.forLanguageTag(graph.appLanguagePreferences.language.value.tag))
    }
    return context.createConfigurationContext(config).getString(status.stringRes)
}
