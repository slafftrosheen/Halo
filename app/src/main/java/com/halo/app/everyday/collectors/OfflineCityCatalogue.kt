package com.halo.app.everyday.collectors

import java.io.InputStream
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class OfflineCity(val id: String, val name: String, val countryCode: String, val latitude: Double,
    val longitude: Double, val zoneId: String, val population: Long) {
    fun weatherPlace() = WeatherPlace(name, latitude, longitude, zoneId)
    fun time(at: Instant) = at.atZone(ZoneId.of(zoneId))
}

/** Bundled GeoNames data. Searching, choosing a city and reading world time require no network or location permission. */
class OfflineCityCatalogue(private val openAsset: () -> InputStream) {
    private data class Entry(val city: OfflineCity, val nameKey: String, val searchKey: String)
    private val lock = Mutex()
    @Volatile private var entries: List<Entry>? = null
    suspend fun search(query: String, countryCode: String? = null, limit: Int = 30): List<OfflineCity> = withContext(Dispatchers.Default) {
        require(query.length <= 120 && limit in 1..100)
        require(countryCode == null || countryCode.matches(Regex("[A-Z]{2}")))
        val entries = load()
        val words = tokens(query)
        val suffix = query.trimEnd().takeLastWhile(Char::isLetter)
        val explicitCountry = countryCode ?: suffix.takeIf { code ->
            code.matches(Regex("[A-Z]{2}")) && entries.any { it.city.countryCode == code }
        }
        val cityWords = if (explicitCountry != null && words.lastOrNull() == explicitCountry.lowercase(Locale.ROOT)) {
            words.dropLast(1)
        } else words
        val joined = cityWords.joinToString(" ")
        val candidates = entries.filterIndexed { index, entry ->
            if (index % 128 == 0) ensureActive()
            (explicitCountry == null || entry.city.countryCode == explicitCountry) && cityWords.all { it in entry.searchKey }
        }
        candidates.sortedWith(compareBy<Entry> { when {
            cityWords.isEmpty() -> 2
            it.nameKey == joined -> 0
            it.nameKey.startsWith(joined) -> 1
            else -> 2
        } }.thenByDescending { it.city.population }.thenBy { it.city.name }.thenBy { it.city.id }).take(limit).map { it.city }
    }
    suspend fun get(id: String): OfflineCity? = load().firstOrNull { it.city.id == id }?.city

    /** Approximate city for explicitly selected photo metadata. No device-location access. */
    suspend fun nearest(latitude: Double, longitude: Double, limitKm: Double = 30.0): OfflineCity? =
        withContext(Dispatchers.Default) {
            require(latitude.isFinite() && latitude in -90.0..90.0 && longitude.isFinite() && longitude in -180.0..180.0)
            require(limitKm in 1.0..50.0)
            val latitudeRadians = Math.toRadians(latitude)
            val boundary = kotlin.math.sin(limitKm / (2.0 * 6371.0))
            var bestDistance = boundary * boundary
            var best: OfflineCity? = null
            load().forEachIndexed { index, entry ->
                if (index % 128 == 0) ensureActive()
                val city = entry.city
                val nextLatitude = Math.toRadians(city.latitude)
                val north = kotlin.math.sin((nextLatitude - latitudeRadians) / 2)
                val east = kotlin.math.sin(Math.toRadians(city.longitude - longitude) / 2)
                val distance = north * north + kotlin.math.cos(latitudeRadians) * kotlin.math.cos(nextLatitude) * east * east
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = city
                }
            }
            best
        }
    private suspend fun load(): List<Entry> = entries ?: lock.withLock {
        entries ?: withContext(Dispatchers.IO) {
            val loaded = mutableListOf<Entry>()
            var characters = 0L
            GZIPInputStream(openAsset()).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEachIndexed { index, line ->
                    ensureActive(); require(index < 50_000 && line.length <= 5000)
                    characters += line.length; require(characters <= 16 * 1024 * 1024)
                    val columns = line.split('\t'); require(columns.size == 9)
                    val zone = columns[6]
                    // Older Android time-zone databases can lack a newly introduced zone; do not guess its offset.
                    if (runCatching { ZoneId.of(zone) }.isFailure) return@forEachIndexed
                    val city = OfflineCity(columns[0], columns[1], columns[3], columns[4].toDouble(), columns[5].toDouble(), zone, columns[7].toLong())
                    city.weatherPlace()
                    require(city.id.matches(Regex("[0-9]{1,12}")) && city.population >= 0 && city.countryCode.matches(Regex("[A-Z]{2}")))
                    loaded += Entry(city, tokens(city.name).joinToString(" "),
                        tokens("${city.name} ${columns[2]} ${city.countryCode} ${columns[8]}").joinToString(" "))
                }
            }
            loaded.toList().also { entries = it }
        }
    }
    companion object {
        const val ATTRIBUTION = "GeoNames · CC BY 4.0"
        const val ATTRIBUTION_URL = "https://www.geonames.org/"
        private val marks = Regex("\\p{M}+")
        private val separators = Regex("[^\\p{L}\\p{N}]+")
        private fun normalize(value: String) = marks.replace(Normalizer.normalize(value, Normalizer.Form.NFKD), "").lowercase(Locale.ROOT)
        private fun tokens(value: String) = normalize(value).split(separators).filter(String::isNotEmpty)
    }
}
