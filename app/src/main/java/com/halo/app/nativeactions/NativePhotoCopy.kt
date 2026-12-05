package com.halo.app.nativeactions

import android.content.res.Configuration
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph
import com.halo.cognition.language.NativePhotoStatus
import com.halo.cognition.language.NativeRepeatReplyFeedback
import com.halo.cognition.language.NativeStopSpeechIntent
import com.halo.cognition.language.NativeTodayWidgetIntent
import java.util.Locale

internal val NativePhotoStatus.stringRes: Int
    get() = when (this) {
        NativePhotoStatus.WAITING -> R.string.halo_photo_waiting
        NativePhotoStatus.SAVED -> R.string.halo_photo_saved
        NativePhotoStatus.NOT_SAVED -> R.string.halo_photo_not_saved
        NativePhotoStatus.UNKNOWN -> R.string.halo_photo_result_unavailable
    }

internal fun localizeNativeReply(text: String): String {
    val resource = when (text) {
        NativeRepeatReplyFeedback.QUEUED.reply -> R.string.halo_repeat_reply_queued
        NativeRepeatReplyFeedback.UNAVAILABLE.reply -> R.string.halo_repeat_reply_unavailable
        NativeStopSpeechIntent.STOP_REQUESTED -> R.string.halo_speech_stop_requested
        NativeTodayWidgetIntent.REVIEW_REQUESTED -> R.string.today_widget_review_requested
        else -> NativePhotoStatus.entries.firstOrNull { it.reply == text }?.stringRes ?: return text
    }
    val graph = ManualDependencyGraph
    val context = graph.applicationContext
    val config = Configuration(context.resources.configuration).apply {
        setLocale(Locale.forLanguageTag(graph.appLanguagePreferences.language.value.tag))
    }
    return context.createConfigurationContext(config).getString(resource)
}
