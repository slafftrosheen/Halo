package com.halo.cognition.language

data class NativeServiceSearchIntent(val service: SearchService, val query: String) : NativeControlIntent

/** A query is always data, never a URL, package name or a nested command. */
enum class SearchService(val wire: String, val label: String, private val ru: String,
    private val lv: String, private val pl: String) {
    YOUTUBE("youtube", "YouTube", "найди на YouTube", "meklē YouTube", "wyszukaj w YouTube"),
    PLAY("play", "Google Play", "найди в Google Play", "meklē Google Play", "wyszukaj w Google Play"),
    WIKIPEDIA("wikipedia", "Wikipedia", "найди в Википедии", "meklē Vikipēdijā", "wyszukaj w Wikipedii"),
    GITHUB("github", "GitHub", "найди на GitHub", "meklē GitHub", "wyszukaj w GitHub");

    fun prefix(language: String) = when (language) {
        "ru" -> ru
        "lv" -> lv
        "pl" -> pl
        else -> "search $label for"
    }

    private val aliases by lazy {
        listOf(prefix("en"), ru, lv, pl, "search on $label for", "search $label") + when (this) {
            YOUTUBE -> listOf("найди на ютубе", "найди в ютубе", "search you tube for")
            PLAY -> listOf("найди в гугл плей", "search play store for")
            WIKIPEDIA -> listOf("поищи в википедии")
            GITHUB -> listOf("найди на гитхабе", "search git hub for")
        }
    }

    fun draft(value: String, language: String): String? {
        if (!valid(value)) return null
        val query = value.trim()
        val command = prefix(language) + " " + query
        return command.takeIf {
            NativeCommandParser.match(it).deterministicIntent == NativeServiceSearchIntent(this, query)
        }
    }

    companion object {
        const val TOOL = "halo_service_search"
        fun valid(value: String) = value.length in 1..240 && value.isNotBlank() &&
            value.none { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' ||
                it == '\u2028' || it == '\u2029' || it == '\u200e' || it == '\u200f' }

        private fun resolve(service: SearchService, command: String, query: String): NativeControlIntent =
            if (valid(query) && command.none(Char::isISOControl)) NativeServiceSearchIntent(service, query)
            else NativeClarificationIntent("Enter a search term of up to 240 characters.")

        internal fun parse(command: String): NativeControlIntent? {
            for (service in entries) {
                val prefix = service.aliases.firstOrNull {
                    command.equals(it, true) || command.startsWith("$it ", true)
                } ?: continue
                return resolve(service, command, command.drop(prefix.length).trim())
            }
            // Spoken word order also works with the destination at the end.
            if (command.startsWith("find ", true) && !command.startsWith("find my ", true)) {
                for (service in entries) {
                    val suffix = " on " + service.label
                    if (!command.endsWith(suffix, true)) continue
                    return resolve(service, command, command.dropLast(suffix.length).drop(5).trim())
                }
            }
            return null
        }
    }
}
