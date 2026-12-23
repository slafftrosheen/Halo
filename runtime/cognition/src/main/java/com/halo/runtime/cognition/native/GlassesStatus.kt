package com.halo.runtime.cognition.native

import com.halo.runtime.cognition.agent.ToolArgumentCanonicalizer

internal fun glassesStatusText(details: String?): String {
    val unavailable = "Connect your glasses and refresh device information in Devices."
    val data = details?.let { runCatching { ToolArgumentCanonicalizer.parseToArgumentsMap(it) }.getOrNull() }
        ?: return unavailable
    fun number(key: String, max: Int) = data[key].toString().toIntOrNull()?.takeIf { it in 0..max }
    val battery = number("battery", 100) ?: return unavailable
    val charging = data["charging"] as? Boolean ?: return unavailable
    val storage = data["storageWarning"] as? Boolean ?: return unavailable
    val counts = listOf("photos", "videos", "recordings").mapNotNull { number(it, 65535) }
    val levels = listOf("music", "calls", "system").mapNotNull { number(it, 255) }
    return buildList {
        add("Glasses · $battery%" + if (charging) " · Charging" else "")
        if (storage) add("Storage low. Copy your files before recording.")
        if (!charging && battery <= 15) add("Charge before Wi-Fi transfer.")
        if (counts.size == 3) add("Pending · ${counts[0]} photos · ${counts[1]} videos · ${counts[2]} recordings")
        else add("Refresh media counts in Devices.")
        if (levels.size == 3) add("Volume · Music ${levels[0]} · Calls ${levels[1]} · System ${levels[2]}")
        else add("Volume has not been reported recently.")
    }.joinToString("\n")
}
