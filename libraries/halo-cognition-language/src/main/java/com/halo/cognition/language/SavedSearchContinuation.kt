package com.halo.cognition.language

/** A prompt names a destination, never an excerpt or a saved object's identity. */
fun SavedSearchArea.sameTopicDraft(language: String): String = when (language) {
    "lv" -> "Meklē to pašu tēmu sadaļā ${label(language)}"
    "pl" -> "Znajdź ten sam temat w sekcji ${label(language)}"
    "ru" -> "Найди ту же тему в разделе ${label(language)}"
    else -> "Search the same topic in ${label(language)}"
}

internal object SavedSearchContinuation {
    private val drafts = buildMap {
        for (area in SavedSearchArea.entries) for (language in listOf("en", "lv", "pl", "ru"))
            put(area.sameTopicDraft(language).lowercase(), area)
    }
    private val followUp = Regex(
        """(?:also )?(?:find|look (?:for|up)|search for|check) (?:that|it|the same (?:thing|topic)|that topic) (?:in|across) (?:my |the )?([a-z ]{3,32}?)(?: too| as well)?"""
    )
    private val anotherArea = Regex(
        """(?:and in|what about in|how about in|search the same topic in|try (?:that )?in) (?:my |the )?(?:saved )?([a-z ]{3,32}?)(?: too| as well)?"""
    )
    private val anotherTopic = Regex(
        """(?:search (?:there|in the same (?:tool|place|section)) for|look there for|meklē tur|szukaj tam|поищи там|найди там) (.{1,100}?)(?: instead)?"""
    )
    private val destinations = buildMap {
        for (area in SavedSearchArea.entries) put(area.label("en").lowercase(), area)
        put("notebook", SavedSearchArea.NOTES)
        put("library", SavedSearchArea.ALL)
        put("saved items", SavedSearchArea.ALL)
        put("memories", SavedSearchArea.MEMORY)
        put("places", SavedSearchArea.PLACES)
        put("study sessions", SavedSearchArea.STUDY)
        put("saved headlines", SavedSearchArea.NEWS)
        put("canvas boards", SavedSearchArea.CANVAS)
        put("studio projects", SavedSearchArea.STUDIO)
        put("spreadsheets", SavedSearchArea.SHEETS)
        put("transcripts", SavedSearchArea.RECORD)
        put("recording notes", SavedSearchArea.RECORD)
        put("calculator results", SavedSearchArea.CALCULATOR)
        put("news", SavedSearchArea.NEWS)
        put("boards", SavedSearchArea.CANVAS)
        put("work", SavedSearchArea.ALL)
        put("items", SavedSearchArea.ALL)
    }

    fun parse(command: String): HaloLocalRead? {
        anotherTopic.matchEntire(command)?.groupValues?.get(1)?.let { topic ->
            if (SavedSearchArea.ALL.draft(topic, "en") == null) return null
            return HaloLocalRead(HaloRequest.LIBRARY, topic = topic, sameScope = true)
        }
        val area = drafts[command] ?: (followUp.matchEntire(command) ?: anotherArea.matchEntire(command))
            ?.let { destinations[it.groupValues[1]] } ?: return null
        return HaloLocalRead(area.request, area.origin, related = area == SavedSearchArea.RELATED, sameTopic = area)
    }
}
