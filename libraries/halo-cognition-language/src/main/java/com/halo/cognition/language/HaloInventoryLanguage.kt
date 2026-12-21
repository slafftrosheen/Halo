package com.halo.cognition.language

/** Only explicit inventory reads. The owner resolves display names and checks access. */
object HaloInventoryLanguage {
    private const val LIST = "(?:show(?: me)?|list|read(?: me)?|check|review) (?:all )?(?:my |the |our |halo['’]s )?"
    private const val WHERE = "(?: in (?:halo|the app)| on (?:my |this )?(?:phone|device))?"
    private const val LOCAL = "(?:(?:local|installed|downloaded|offline|on-device) ){0,2}"
    private const val VOICES = "$LOCAL(?:kokoro |tts |output |text[- ]to[- ]speech )?voices"
    private const val MODELS = "$LOCAL(?:speech(?: recognition)?|recognition|listening|stt) models"
    private const val PROVIDERS = "(?:ai |answer )?providers"
    private const val ROUTINES = "(?:saved )?(?:routines|automations)"
    private const val PAGES = "(?:saved (?:today )?pages|today pages|pages in halo)"
    private const val PLACES = "(?:saved (?:maps? )?|maps? )(?:places|locations)(?: in maps)?"
    private const val STUDY = "(?:(?:saved |active )?study (?:sessions|goals|lessons)|saved lessons)"

    private fun inventory(noun: String, question: String, localized: String) = Regex(
        "(?:$LIST$noun|what are my $noun|do i have any $noun|(?:what|which) $noun (?:do i have|have i got|$question))$WHERE|$localized"
    )

    private val installed = "are installed|have i (?:downloaded|installed)|do i have installed|are available locally"
    private val reads = mapOf(
        HaloRequest.OUTPUT_VOICES to inventory(VOICES, installed,
            "покажи (?:мои |установленные )?голоса|какие голоса установлены|parādi (?:manas |instalētās )?balsis|pokaż (?:moje |zainstalowane )?głosy"),
        HaloRequest.VOICES to inventory(MODELS, installed,
            "покажи модели распознавания речи|parādi runas atpazīšanas modeļus|pokaż modele rozpoznawania mowy"),
        HaloRequest.PROVIDERS to inventory(PROVIDERS, "are available|does halo have",
            "покажи (?:моих )?провайдеров ии|parādi mi pakalpojumu sniedzējus|pokaż dostawców ai"),
        HaloRequest.ROUTINES to inventory(ROUTINES, "have i saved|are saved|have i set up",
            "покажи (?:мои )?(?:сценарии|автоматизации)|parādi (?:manas )?rutīnas|pokaż (?:moje )?rutyny"),
        HaloRequest.PAGES to inventory(PAGES, "have i saved|are saved",
            "покажи сохран[её]нные страницы в halo|parādi saglabātās halo lapas|pokaż zapisane strony halo"),
        HaloRequest.MAPS to inventory(PLACES, "have i saved|are saved",
            "покажи сохран[её]нные места|parādi saglabātās vietas|pokaż zapisane miejsca"),
        HaloRequest.STUDY_SESSIONS to inventory(STUDY, "are active|have i saved|are saved",
            "покажи учебные занятия|parādi mācību sesijas|pokaż sesje nauki"),
    )
    private val catalogue = Regex("""$LIST(?:ai |answer )?provider catalog(?:ue)?$WHERE""")
    private val pages = Regex("""(?:what|which) pages (?:have i saved|are saved) in (?:halo|today)""")

    private const val FIND = "(?:find|look up|search(?: for)?|show(?: me)?|list|check|do i have) (?:my |the |an? |any )?"
    private const val TOPIC = """([\p{L}\p{N}][\p{L}\p{M}\p{N}'’ .+&_-]{0,79})"""
    private val namePattern = Regex(TOPIC)
    private val unsafe = Regex("""\b(?:and|then|or|except|only|not|don['’]t|delete|enable|disable|install|download|remove|send|run|start|play|open|edit|create|credentials?|password|secret|token|key|и|затем|un|pēc tam|i potem)\b| (?:in|from) my """)
    private val modifiers = setOf("my", "the", "all", "saved", "current", "active", "enabled", "disabled",
        "selected", "configured", "online", "offline", "installed", "downloaded", "cloud", "ready", "local", "recent")
    private const val LABEL = "called|named|titled|matching|containing|about|for"
    private fun search(noun: String, singular: String, localized: String, label: String = LABEL) = Regex(
        """(?:$FIND$noun (?:$label) |$localized )$TOPIC""" +
            """|(?:find|search for|look up) $TOPIC in (?:my |the )?$noun|$FIND$TOPIC $singular"""
    )
    private val placeInMaps = Regex("""$FIND(?:saved )?(?:places?|locations?) (?:$LABEL) $TOPIC in maps""")
    private val placeByName = Regex("""(?:find|look up|search for) $TOPIC in my (?:places|locations)""")
    private val unsupportedStudy = Regex("""\b(?:archived|finished|completed|inactive|cards?|transcripts?|attempts?|lesson content|lesson text)\b""")
    private val unsupportedPlace = Regex("""\b(?:directions|navigate|coordinates|near me|nearby|current location)\b""")
    private val searches = mapOf(
        HaloRequest.MAPS to search("(?:(?:saved (?:maps? )?|maps? )(?:places?|locations?)(?: in maps)?|(?:places?|locations?) in maps)",
            "(?:saved |maps? )(?:place|location)", "(?:найди сохран[её]нное место|atrodi saglabāto vietu|znajdź zapisane miejsce)"),
        HaloRequest.STUDY_SESSIONS to search("(?:(?:saved |active )?study (?:sessions?|goals?|lessons?)|saved lessons?)",
            "study (?:session|lesson)", "(?:найди учебное занятие|atrodi mācību sesiju|znajdź sesję nauki)",
            "$LABEL|on|with (?:the |a )?goal(?: of| containing| matching)?"),
        HaloRequest.ROUTINES to search("(?:saved )?(?:routines?|automations?)", "(?:routine|automation)",
            "(?:найди сценарий|atrodi rutīnu|znajdź rutynę)"),
        HaloRequest.PAGES to search("(?:saved (?:today )?|today )pages?", "(?:saved |today )page",
            "(?:найди сохран[её]нную страницу|atrodi saglabāto lapu|znajdź zapisaną stronę)"),
        HaloRequest.PROVIDERS to search("(?:ai |answer )?providers?", "(?:ai |answer )?provider",
            "(?:найди провайдера ии|atrodi mi pakalpojumu sniedzēju|znajdź dostawcę ai)"),
        HaloRequest.VOICES to search("$MODELS?", "(?:speech(?: recognition)?|listening|stt) model",
            "(?:найди модель распознавания речи|atrodi runas atpazīšanas modeli|znajdź model rozpoznawania mowy)"),
    )
    private val numbers = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")
    private val voice = Regex("""(?:$FIND|is )(?:local )?(?:kokoro )?voice (?:number )?([0-9]{1,3}|[a-z]+)(?: available| installed)?""")
    private val states = mapOf(
        HaloRequest.ROUTINES to Regex("""is (?:my |the )?$TOPIC (?:routine|automation) (?:enabled|disabled)"""),
        HaloRequest.PROVIDERS to Regex("""is (?:my |the )?$TOPIC (?:ai |answer )?provider (?:configured|selected)"""),
        HaloRequest.VOICES to Regex("""is (?:my |the )?$TOPIC (?:speech(?: recognition)?|listening|stt) model installed"""),
    )
    private val selectedVoice = Regex("""(?:what|which) kokoro voice (?:is selected|have i selected|did i choose)""")

    /** Quoted picker prompts and unquoted voice queries use the same name filters. */
    internal fun named(kind: HaloRequest, name: String): HaloLocalRead? {
        val topic = name.trim().lowercase()
        if (topic.length !in 1..80 || !namePattern.matches(topic) || topic in modifiers || unsafe.containsMatchIn(topic)) return null
        if (kind == HaloRequest.STUDY_SESSIONS && unsupportedStudy.containsMatchIn(topic)) return null
        if (kind == HaloRequest.MAPS && unsupportedPlace.containsMatchIn(topic)) return null
        if ((kind == HaloRequest.MAPS || kind == HaloRequest.STUDY_SESSIONS) && "map notes" in topic) return null
        return HaloLocalRead(kind, topic = topic)
    }

    fun read(s: String): HaloLocalRead? {
        if (s.length !in 3..180 || s.any(Char::isISOControl)) return null
        lookup(s)?.let { return HaloLocalRead(it) }
        if (selectedVoice.matches(s)) return HaloLocalRead(HaloRequest.OUTPUT_VOICES)
        voice.matchEntire(s)?.groupValues?.get(1)?.let {
            val id = it.toIntOrNull() ?: numbers.indexOf(it)
            if (id in 0..102) return HaloLocalRead(HaloRequest.OUTPUT_VOICES, topic = id.toString())
        }
        placeInMaps.matchEntire(s)?.let { return named(HaloRequest.MAPS, it.groupValues[1]) }
        placeByName.matchEntire(s)?.let { return named(HaloRequest.MAPS, it.groupValues[1]) }
        for ((kind, pattern) in states) {
            pattern.matchEntire(s)?.let { return named(kind, it.groupValues[1]) }
        }
        for ((kind, pattern) in searches) {
            val match = pattern.matchEntire(s) ?: continue
            return named(kind, match.groupValues.drop(1).first(String::isNotEmpty))
        }
        return null
    }

    fun lookup(s: String): HaloRequest? = when {
        s.length !in 3..160 -> null
        catalogue.matches(s) -> HaloRequest.PROVIDERS
        pages.matches(s) -> HaloRequest.PAGES
        else -> reads.entries.firstOrNull { it.value.matches(s) }?.key
    }
}
