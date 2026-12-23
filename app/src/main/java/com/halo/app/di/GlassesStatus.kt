package com.halo.app.di

import com.halo.drivers.heycyan.protocol.*
import org.json.JSONObject

/** No device identifiers, names, firmware strings, addresses or filenames cross the tool boundary. */
internal fun HeyCyanDeviceState.statusSnapshot(now: Long): String? {
    fun fresh(time: Long?) = time != null && now - time in 0L..300_000L
    if (connection != HeyCyanConnectionState.READY || transportIdentity == null) return null
    val charge = battery?.takeIf { fresh(it.timestampMs) && it.level in 0..100 } ?: return null
    val result = JSONObject().put("battery", charge.level).put("charging", charge.charging)
        .put("storageWarning", healthState == DeviceHealthState.WARNING_MEMORY_INSUFFICIENT)
    mediaCounts?.takeIf { fresh(inventoryAtMillis) }?.let {
        result.put("photos", it.photos).put("videos", it.videos).put("recordings", it.audio)
    }
    volumeState?.takeIf { fresh(it.timestampMs) }?.let {
        result.put("music", it.musicCurrent).put("calls", it.callCurrent).put("system", it.systemCurrent)
    }
    return result.toString()
}
