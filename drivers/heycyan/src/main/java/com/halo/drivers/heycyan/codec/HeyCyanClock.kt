package com.halo.drivers.heycyan.codec

import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** SDK guide p7, LargeDataHandler.syncTime and SyncTime.getSubData, Android SDK 2025-07-23. */
internal fun clockPayload(now: Instant, zone: ZoneId, locale: Locale): ByteArray? {
    val local = now.plusSeconds(1).atZone(zone)
    val offset = local.offset.totalSeconds
    // The vendor encoding cannot represent quarter-hour offsets.
    if (offset % 1800 != 0 || local.year !in 2000..2099) return null
    val languages = listOf("zh_CN", "en", "zh_TW", "el", "fr", "de", "it", "es", "nl", "pt", "ru", "tr",
        "ja", "ko", "pl", "ro", "ar", "th", "vi", "id", "hi", "cs", "sk", "hu", "he", "hr", "sl")
    val code = when (locale.language) {
        "zh" -> if (locale.country == "HK") "zh_TW" else "zh_" + locale.country
        "in" -> "id"
        "iw" -> "he"
        else -> locale.language
    }
    val language = languages.indexOf(code).takeIf { it >= 0 } ?: 1
    fun bcd(value: Int) = ((value / 10) * 16 + value % 10).toByte()
    return byteArrayOf(bcd(local.year % 100), bcd(local.monthValue), bcd(local.dayOfMonth),
        bcd(local.hour), bcd(local.minute), bcd(local.second), language.toByte(),
        (Math.floorMod(offset / 1800, 48) + 1).toByte(), 1)
}
