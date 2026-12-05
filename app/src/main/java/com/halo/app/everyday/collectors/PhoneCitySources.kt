package com.halo.app.everyday.collectors

import com.halo.app.everyday.EverydayWriteAuthority

/** Re-target opted-in sources using one coarse city lookup and the saved source revisions. */
internal suspend fun updatePhoneCitySources(
    repository: CollectorRepository,
    resolveCity: suspend () -> OfflineCity?,
    checkAuthority: () -> Unit,
) = EverydayWriteAuthority.run(checkAuthority) {
    val sources = repository.states().map { it.source }.filter {
        it.followPhoneLocation && it.enabled && it.selected
    }
    if (sources.isEmpty()) return@run
    EverydayWriteAuthority.requireCurrent()
    val city = resolveCity() ?: return@run
    EverydayWriteAuthority.requireCurrent()
    for (source in sources) {
        if (source.place == city.weatherPlace()) continue
        try {
            repository.save(source.withCity(city), source.version)
        } catch (_: CollectorConflict) {
            // A user edit, removal, or another refresh took precedence for this source.
        }
    }
}
