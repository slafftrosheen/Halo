package com.halo.app.nativeactions

import android.content.res.Configuration
import com.halo.app.R
import com.halo.app.di.ManualDependencyGraph
import com.halo.cognition.language.NativePhotoStatus
import com.halo.cognition.language.NativeImportStatus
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

internal val NativeImportStatus.stringRes: Int get() = when (this) {
    NativeImportStatus.SAVED -> R.string.import_done
    NativeImportStatus.CANCELLED -> R.string.import_cancelled
    NativeImportStatus.WAITING -> R.string.import_waiting
    NativeImportStatus.FAILED -> R.string.import_failed
    NativeImportStatus.UNKNOWN -> R.string.import_unknown
}

private val pointReply = Regex("""([A-Z]{1,2}[1-9]\d{0,4}) · (-?\d{1,52}(?:\.\d{1,12})?)(?:   Δ ([+-]?\d{1,54}(?:\.\d{1,12})?) \(([A-Z]{1,2}[1-9]\d{0,4})\))?""")

internal fun localizeNativeReply(text: String): String {
    val point = pointReply.matchEntire(text)?.groupValues
    val resource = when (text) {
        "Directions requested. Check Maps to confirm the route." -> R.string.service_maps_sent
        "Search requested. Check the app or browser for results." -> R.string.service_search_sent
        "Gmail review requested. Only the secure viewer shows mail." -> R.string.service_gmail_sent
        "File selection requested. Say check import status when you return." -> R.string.service_picker_sent
        "No matching point. Check the current chart or ask for the first point." -> R.string.chart_boundary
        NativeRepeatReplyFeedback.QUEUED.reply -> R.string.halo_repeat_reply_queued
        NativeRepeatReplyFeedback.UNAVAILABLE.reply -> R.string.halo_repeat_reply_unavailable
        NativeStopSpeechIntent.STOP_REQUESTED -> R.string.halo_speech_stop_requested
        NativeTodayWidgetIntent.REVIEW_REQUESTED -> R.string.today_widget_review_requested
        else -> if (point != null) R.string.chart_value else NativePhotoStatus.entries.firstOrNull { it.reply == text }?.stringRes
            ?: NativeImportStatus.entries.firstOrNull { it.reply == text }?.stringRes ?: return text
    }
    val graph = ManualDependencyGraph
    val context = graph.applicationContext
    val config = Configuration(context.resources.configuration).apply {
        setLocale(Locale.forLanguageTag(graph.appLanguagePreferences.language.value.tag))
    }
    val strings = context.createConfigurationContext(config)
    if (point == null) return strings.getString(resource)
    val decimal = java.text.DecimalFormatSymbols.getInstance(config.locales[0]).decimalSeparator
    val value = strings.getString(resource, point[1], point[2].replace('.', decimal))
    val delta = point[3].toBigDecimalOrNull() ?: return value
    val change = when (delta.signum()) {
        -1 -> R.string.chart_lower
        1 -> R.string.chart_higher
        else -> return value + " " + strings.getString(R.string.chart_equal, point[4])
    }
    return value + " " + strings.getString(change, delta.abs().toPlainString().replace('.', decimal), point[4])
}
