package com.halo.cognition.language

/** Shared, round-trippable prompts. The topic always comes from a person, never from retrieved text. */
enum class SavedSearchArea(
    val origin: String?, private val en: String, private val lv: String, private val pl: String, private val ru: String,
    val request: HaloRequest = HaloRequest.LIBRARY,
) {
    ALL(null, "Saved work", "Saglabātie darbi", "Zapisane prace", "Сохранённые работы"),
    NOTES("NOTE", "Notes", "Piezīmes", "Notatki", "Заметки"),
    RELATED(null, "Related notes", "Saistītās piezīmes", "Powiązane notatki", "Похожие заметки"),
    MEMORY(null, "Memory", "Atmiņa", "Pamięć", "Память", HaloRequest.MEMORIES),
    NEWS(null, "Headlines", "Virsraksti", "Nagłówki", "Заголовки", HaloRequest.ARTICLES),
    PLACES(null, "Saved places", "Saglabātās vietas", "Zapisane miejsca", "Сохранённые места", HaloRequest.MAPS),
    STUDY(null, "Study goals", "Mācību mērķi", "Cele nauki", "Учебные цели", HaloRequest.STUDY_SESSIONS),
    ROUTINES(null, "Routines", "Rutīnas", "Rutyny", "Сценарии", HaloRequest.ROUTINES),
    PAGES(null, "Today pages", "Sadaļas Šodien lapas", "Strony Dzisiaj", "Страницы Сегодня", HaloRequest.PAGES),
    SCANS("SCAN", "Scans", "Skenējumi", "Skany", "Сканы"),
    RECORD("RECORD", "Recordings", "Ieraksti", "Nagrania", "Записи"),
    SHEETS("SHEETS", "Sheets", "Tabulas", "Arkusze", "Таблицы"),
    TRANSLATE("TRANSLATE", "Translations", "Tulkojumi", "Tłumaczenia", "Переводы"),
    CALCULATOR("CALCULATOR", "Calculations", "Aprēķini", "Obliczenia", "Вычисления"),
    MEASURE("MEASURE", "Measurements", "Mērījumi", "Pomiary", "Измерения"),
    MAPS("MAPS", "Map notes", "Kartes piezīmes", "Notatki na mapie", "Заметки на карте"),
    CANVAS("CANVAS", "Canvas", "Audekls", "Płótno", "Холст"),
    STUDIO("STUDIO", "Studio", "Studija", "Studio", "Студия");

    fun label(language: String) = when (language) { "lv" -> lv; "pl" -> pl; "ru" -> ru; else -> en }

    private fun suffix(language: String) = when (language) {
        "lv" -> "” sadaļā $lv"
        "pl" -> "” w sekcji $pl"
        "ru" -> "» в разделе $ru"
        else -> "” in $en"
    }

    fun draft(text: String, language: String): String? {
        val topic = text.trim().replace(spaces, " ")
        if (read(topic) == null) return null
        return prefix(language) + topic + suffix(language)
    }

    /** Explicitly list one owner's saved entries. Semantic retrieval always needs a topic. */
    fun browseDraft(language: String): String? {
        if (this == RELATED) return null
        return when (language) {
            "lv" -> "Parādi ierakstus sadaļā $lv"
            "pl" -> "Pokaż wpisy w sekcji $pl"
            "ru" -> "Покажи записи в разделе $ru"
            else -> "Show entries in $en"
        }
    }

    val searchesByName: Boolean
        get() = this == PLACES || this == STUDY || this == ROUTINES || this == PAGES

    private fun read(topic: String): HaloLocalRead? {
        if (!valid(topic)) return null
        return if (searchesByName) HaloInventoryLanguage.named(request, topic)
        else HaloLocalRead(request, origin, topic, related = this == RELATED)
    }

    companion object {
        const val TOPIC_LIMIT = 100
        private val spaces = Regex(" +")
        private val compound = Regex("""\b(?:then|and (?:send|open|call|save|share|delete|set|read|create|email))\b""",
            RegexOption.IGNORE_CASE)

        private fun valid(topic: String) = topic.length in 1..TOPIC_LIMIT && topic.isNotBlank() &&
            topic.none { it.isISOControl() || it in "«»“”;\"" || it in '\u2028'..'\u202E' || it in '\u2066'..'\u2069' } &&
            !compound.containsMatchIn(topic) && !ConversationSemantics.answerFromModel(topic)

        private val relatedTopic = Regex("""(?:(?:find|show|search for)(?: me)? (?:my )?(?:related notes (?:about|for|on)|(?:notes|saved work) (?:related|similar) to)|(?:search (?:my )?notes by meaning for|search (?:my )?notes semantically for)|meklē saistītās piezīmes par|znajdź powiązane notatki o|найди похожие заметки о) (.{1,100})""")

        internal fun related(command: String): HaloLocalRead? {
            val topic = relatedTopic.matchEntire(command)?.groupValues?.get(1)?.trim()?.takeIf(::valid) ?: return null
            return HaloLocalRead(HaloRequest.LIBRARY, topic = topic, related = true)
        }

        private fun prefix(language: String) = when (language) {
            "lv" -> "Meklē “"
            "pl" -> "Znajdź “"
            "ru" -> "Найди «"
            else -> "Find “"
        }

        private val browseCommands by lazy {
            buildMap {
                for (area in SavedSearchArea.entries) for (language in listOf("en", "lv", "pl", "ru"))
                    area.browseDraft(language)?.let { put(it.lowercase(), area) }
            }
        }

        internal fun parse(text: String): HaloLocalRead? {
            browseCommands[text]?.let { return HaloLocalRead(it.request, it.origin) }
            val language = when {
                text.startsWith("find “") -> "en"
                text.startsWith("meklē “") -> "lv"
                text.startsWith("znajdź “") -> "pl"
                text.startsWith("найди «") -> "ru"
                else -> return null
            }
            val area = entries.firstOrNull { text.endsWith(it.suffix(language), ignoreCase = true) } ?: return null
            val start = prefix(language).length
            val end = text.length - area.suffix(language).length
            if (end <= start) return null
            return area.read(text.substring(start, end).trim())
        }
    }
}
