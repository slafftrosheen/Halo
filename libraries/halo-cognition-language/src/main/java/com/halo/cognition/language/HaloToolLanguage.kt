package com.halo.cognition.language

/** Typed filters only. The runtime binds every identity, permission and revision. */
data class HaloLocalRead(val kind: HaloRequest, val origin: String? = null, val topic: String = "",
    val day: String? = null, val recordKind: String? = null, val publisher: String = "",
    val units: Pair<String, String>? = null, val wallMetres: List<Double> = emptyList(),
    val related: Boolean = false, val sameTopic: SavedSearchArea? = null,
    val conversion: ConversionReference? = null, val calculation: CalculationStep? = null,
    val sameScope: Boolean = false) {
    val needsPrevious: Boolean get() = sameTopic != null || conversion != null || calculation != null || sameScope
}

enum class SavedReadNavigation { NEXT, PREVIOUS, LIST, MORE_RESULTS, NEXT_ITEM, PREVIOUS_ITEM }

object HaloToolLanguage {
    private const val LIST = "(?:show(?: me)?|list|read(?: me)?|check|find|search|look up)"
    private const val OWN = "(?:(?:my|our|the|all|halo|saved|recent|latest|active|current|last) ){0,4}"
    private val spaces = Regex("""\s+""")
    private val tools = mapOf("calc" to "CALCULATOR", "calculator" to "CALCULATOR", "translate" to "TRANSLATE",
        "scan" to "SCAN","record" to "RECORD","measure" to "MEASURE","maps" to "MAPS","sheets" to "SHEETS",
        "studio" to "STUDIO","canvas" to "CANVAS","notebook" to "NOTE","workspace" to null,"library" to null,"halo" to null)
    private val items = mapOf("notes" to "NOTE", "calculations" to "CALCULATOR","calculator results" to "CALCULATOR",
        "translations" to "TRANSLATE","scans" to "SCAN","scanned pages" to "SCAN","recording notes" to "RECORD",
        "recordings" to "RECORD","transcripts" to "RECORD","measurements" to "MEASURE","map notes" to "MAPS",
        "spreadsheets" to "SHEETS","sheets" to "SHEETS","studio projects" to "STUDIO","studio designs" to "STUDIO",
        "canvas boards" to "CANVAS","canvases" to "CANVAS","saved work" to null,"saved items" to null,
        "library" to null,"notebook" to null,"workspace" to null)
    private val saved = Regex("""(?:(?:what (?:did i|have i) (?:save|saved|keep|kept|write|written|create|created)|show me what i (?:saved|kept|wrote|created)) (?:in|with|from)|$LIST $OWN(?:saved items|results|notes|work) (?:in|from)) (?:my |the )?(?:halo )?(${tools.keys.joinToString("|")})""")
    private val listItems = Regex("""$LIST (?:in |through )?$OWN(${items.keys.joinToString("|")})(?: (?:about|for|on|containing|called|named|titled|matching|related to) (.{1,140}))?""")
    private val topicFirst = Regex("""(?:find|look up|search for) (.{1,140}) (?:in|from) (?:my |the )?(?:saved )?(${items.keys.joinToString("|")})""")
    private val calendar = Regex("""(?:$LIST $OWN|what(?:'s|’s| is) (?:on |in )?(?:my |the )?(?:halo )?|what (?:do i have|have i got) (?:on |in )?(?:my )?)(?:(today|tomorrow)(?:'s|’s)? )?(reminders|tasks|events|timers|agenda|schedule|calendar|planner|plans)(?: (?:for )?(today|tomorrow))?""")
    private val simpleDay = Regex("""(?:what (?:do i have|have i got)(?: (?:planned|scheduled))?|what(?:'s|’s| is) (?:planned|scheduled)(?: for me)?|show me my day) (?:for )?(today|tomorrow)""")
    private val kinds = mapOf("reminders" to "REMINDER","tasks" to "TASK","events" to "EVENT","timers" to "TIMER")
    private val simple = mapOf(
        Regex("""$LIST $OWN(?:places|locations)(?: in maps)?|what places (?:did i save|have i saved)(?: in maps)?""") to HaloRequest.MAPS,
        Regex("""$LIST $OWN(?:world clocks|saved clocks)|what time is it in my saved cities""") to HaloRequest.CLOCKS,
        Regex("""$LIST $OWN(?:study sessions|study lessons|saved lessons)""") to HaloRequest.STUDY_SESSIONS,
        Regex("""(?:check|show)(?: me)? (?:my |the )?focus (?:timer|status|session)|am i (?:in a focus session|focusing)|how (?:much time|long) is left (?:on|in) (?:my |the )?focus (?:timer|session)""") to HaloRequest.FOCUS,
        Regex("""am i recording|is (?:halo |my )?recording (?:active|running)|check (?:my )?recording status""") to HaloRequest.RECORD,
        Regex("""(?:what (?:skills|tools|actions|instruments) (?:can you (?:use|run)|do you have|are available)|what can you do(?: here| in halo| in this app)?|$LIST $OWN(?:tools|skills|instruments|capabilities|actions))""") to HaloRequest.SKILLS,
    )
    private val arithmetic = Regex("""(?:calculate|compute|evaluate|work out|what is|what's|what’s|посчитай|aprēķini|oblicz) ([-+0-9., ()×÷*/^%]{1,120})""")
    // A named selector refers to a position on the displayed page. Never filter
    // and renumber a mixed list to make a named position appear to match.
    private val savedLabels = mapOf(
        "calculation" to "CALCULATOR", "translation" to "TRANSLATE", "scan" to "SCAN",
        "recording" to "RECORD", "transcript" to "RECORD", "measurement" to "MEASURE",
        "map note" to "MAPS", "spreadsheet" to "SHEETS", "sheet" to "SHEETS",
        "studio project" to "STUDIO", "canvas board" to "CANVAS", "board" to "CANVAS"
    )
    fun savedOrigin(label: String): String? = savedLabels[label]
    private val selectors = "item|result|note|article|headline|story|memory|" + savedLabels.keys.joinToString("|")
    private val ordinal = Regex("""(?:read|show)(?: me)? (?:the )?(first|second|third|fourth|fifth|1st|2nd|3rd|4th|5th|[1-5]) (one|$selectors)(?: in full)?""")
    private val numbered = Regex("""(?:read|show)(?: me)? (?:the )?($selectors)(?: number)? ([1-5])""")
    private val positions = listOf("first","second","third","fourth","fifth")
    private val itemNumber = Regex("""(?:прочитай пункт |прочитай результат |izlasi vienumu |przeczytaj pozycję )([1-5])""")
    private val resume = Regex("""(?:keep reading|read on|continue reading(?: (?:it|the (?:note|article|story)))?|read (?:me )?(?:the )?(?:next (?:part|page|section)|rest(?: of (?:it|the (?:article|note|story)))?)|show (?:me )?(?:the )?next page|продолжай читать|читай дальше|turpini lasīt|czytaj dalej)""")
    private val agendaQuestion = Regex("""(?:(?:what|which) (reminders|tasks|events|timers) do i have|do i have any (reminders|tasks|events|timers)|any (reminders|tasks|events|timers))(?: (?:for )?(today|tomorrow))?""")
    private val savedQuestion = Regex("""(?:(?:what|which) (${items.keys.joinToString("|")}) (?:do i have|have i saved)|what(?:'s|’s| is) in (?:my |the )?(?:saved )?(${items.keys.joinToString("|")}))(?: (?:about|for|on|called|containing) (.{1,140}))?""")

    private val navigation = mapOf(
        resume to SavedReadNavigation.NEXT,
        Regex("""(?:(?:read|show)(?: me)? (?:the )?next (?:one|item|result)|next result|izlasi nākamo rezultātu|прочитай следующий результат|przeczytaj następny wynik)""") to SavedReadNavigation.NEXT_ITEM,
        Regex("""(?:(?:read|show)(?: me)? (?:the )?previous (?:one|item|result)|previous result|izlasi iepriekšējo rezultātu|прочитай предыдущий результат|przeczytaj poprzedni wynik)""") to SavedReadNavigation.PREVIOUS_ITEM,
        Regex("""(?:(?:read|show)(?: me)? (?:the )?previous (?:page|part|section)|go back one page|previous page|izlasi iepriekšējo lapu|прочитай предыдущую страницу|przeczytaj poprzednią stronę)""") to SavedReadNavigation.PREVIOUS,
        Regex("""(?:(?:go )?back to (?:the )?(?:list|results|headlines|search results)|show (?:me )?(?:the )?(?:list|results) again|atpakaļ pie rezultātiem|назад к результатам|wróć do wyników)""") to SavedReadNavigation.LIST,
        Regex("""(?:(?:read|show|give)(?: me)? (?:more|(?:the )?next(?: five| 5)?) (?:results|headlines|saved items|sources)|more results|parādi vairāk rezultātu|покажи ещ[ёе] результаты|pokaż więcej wyników)""") to SavedReadNavigation.MORE_RESULTS,
    )

    fun navigation(text: String): SavedReadNavigation? {
        if (text.length !in 4..90 || text.any(Char::isISOControl) || ConversationSemantics.answerFromModel(text)) return null
        val command = ConversationSemantics.commandText(text).lowercase().replace(spaces, " ")
        return navigation.entries.firstOrNull { it.key.matches(command) }?.value
    }

    fun continuesReading(text: String): Boolean = navigation(text) == SavedReadNavigation.NEXT

    fun reference(text: String): Pair<Int, String>? {
        if (text.length !in 4..90 || text.any(Char::isISOControl) || ConversationSemantics.answerFromModel(text)) return null
        val s = ConversationSemantics.commandText(text).lowercase().replace(spaces, " ")
        itemNumber.matchEntire(s)?.groupValues?.let { return it[1].toInt() - 1 to "item" }
        numbered.matchEntire(s)?.groupValues?.let { return it[2].toInt() - 1 to it[1] }
        val fields = ordinal.matchEntire(s)?.groupValues ?: return null
        return (fields[1][0].digitToIntOrNull()?.minus(1) ?: positions.indexOf(fields[1])) to fields[2]
    }

    fun localRead(text: String): HaloLocalRead? {
        if (text.length !in 2..384 || text.any(Char::isISOControl) || ConversationSemantics.answerFromModel(text)) return null
        HaloRequests.simpleSourceRequest(text)?.let { return HaloLocalRead(it) }
        return parse(ConversationSemantics.commandText(text).lowercase().replace(spaces, " "))
    }

    private val scopedWork = Regex("""(?:what (?:did i save|have i saved) (?:in|with)|$LIST $OWN(?:saved items|results|notes|work) (?:in|from)) (?:my |the )?(?:halo )?(${tools.keys.joinToString("|")}) (?:about|for|on|containing|called|matching|related to) (.{1,140})""")
    private val headlines = Regex("""(?:$LIST|give(?: me)?) $OWN(?:news |saved )?(?:headlines|news articles|stories)(?: (?:from|in) (.{1,100}?))?(?: (?:about|on|matching) (.{1,120}))?""")
    private val searchHeadlines = Regex("""(?:find|search for|look up) (.{1,120}) in (?:my |the )?(?:saved )?(?:headlines|news articles|stories)""")
    private val multiAction = Regex("""\b(?:then|and (?:send|save|share|open|set|forward|delete|post|create|email|call|read|summari[sz]e))\b|[;\n]""")

    private val savedFilter = Regex("""(?:(?:do i have|have i saved|did i save) (?:any )?(?:saved )?(${items.keys.joinToString("|")}) (?:about|for|on|called|containing)|(?:find|search|check|look through) (?:my |the )?(?:saved )?(${items.keys.joinToString("|")}) for) (.{1,100})""")

    private fun sourceFilter(s: String): HaloLocalRead? {
        if (multiAction.containsMatchIn(s)) return null
        searchHeadlines.matchEntire(s)?.let { return HaloLocalRead(HaloRequest.ARTICLES, topic = it.groupValues[1]) }
        val (_, source, topic) = headlines.matchEntire(s)?.groupValues ?: return null
        val name = source.removePrefix("my ").removePrefix("the ").removePrefix("selected ").removePrefix("saved ")
            .takeUnless { it in setOf("sources", "feeds", "halo sources", "our sources") }.orEmpty()
        if (name.isBlank() && topic.isBlank()) return null
        return HaloLocalRead(HaloRequest.ARTICLES, topic = topic, publisher = name)
    }

    /** A continuation never supplies a value until a previous native receipt has been checked. */
    fun continuation(text: String): HaloLocalRead? {
        if (text.length !in 2..180 || text.any(Char::isISOControl) || ConversationSemantics.answerFromModel(text)) return null
        return parseContinuation(ConversationSemantics.commandText(text).lowercase().replace(spaces, " "))
    }

    private fun parseContinuation(s: String): HaloLocalRead? =
        SavedSearchContinuation.parse(s) ?: HaloInstrumentLanguage.continuation(s) ?: CalculationStep.parse(s)

    private fun parse(s: String): HaloLocalRead? {
        val book = when (s) {
            "show habits", "show my habits", "list my habits", "покажи привычки", "pokaż nawyki", "parādi ieradumus" -> "HABIT"
            "show belongings", "show my belongings", "list my items", "покажи вещи", "pokaż rzeczy", "parādi lietas" -> "ITEM"
            "show my spending limits", "show my budget", "show my expenses", "show expenses", "list my expenses", "покажи расходы", "pokaż wydatki", "parādi izdevumus" -> "EXPENSE"
            else -> null
        }
        if (book != null) return HaloLocalRead(HaloRequest.BOOK,recordKind = book)
        parseContinuation(s)?.let { return it }
        localStatus(s)?.let { return it }
        SavedSearchArea.parse(s)?.let { return it }
        SavedSearchArea.related(s)?.let { return it }
        PersonalRecallLanguage.read(s)?.let { return it }
        HaloInventoryLanguage.read(s)?.let { return it }
        HaloInstrumentLanguage.lookup(s)?.let { return it }
        sourceFilter(s)?.let { return it }
        if (!multiAction.containsMatchIn(s)) savedFilter.matchEntire(s)?.groupValues?.let {
            val origin = items[it[1] + it[2]]
            return HaloLocalRead(HaloRequest.LIBRARY, origin, it[3].trim())
        }
        if (!multiAction.containsMatchIn(s)) scopedWork.matchEntire(s)?.groupValues?.let {
            return HaloLocalRead(HaloRequest.LIBRARY, tools[it[1]], it[2].trim())
        }
        agendaQuestion.matchEntire(s)?.groupValues?.let {
            val kind = kinds[it[1] + it[2] + it[3]] ?: return null
            val day = it[4].uppercase().takeIf(String::isNotEmpty)
            if (kind == "TIMER" && day != null) return null
            return HaloLocalRead(HaloRequest.PLANNER, day = day, recordKind = kind)
        }
        savedQuestion.matchEntire(s)?.groupValues?.let {
            return HaloLocalRead(HaloRequest.LIBRARY, items[it[1] + it[2]], it[3].trim())
        }
        simple.entries.firstOrNull { it.key.matches(s) }?.let { return HaloLocalRead(it.value) }
        saved.matchEntire(s)?.let { return HaloLocalRead(HaloRequest.LIBRARY, tools[it.groupValues[1]]) }
        listItems.matchEntire(s)?.groupValues?.let {
            val origin = items[it[1]]
            val domain = when (origin) {
                "STUDIO" -> HaloRequest.STUDIO
                "CANVAS" -> HaloRequest.CANVAS
                else -> HaloRequest.LIBRARY
            }
            return HaloLocalRead(domain, origin, it[2].trim())
        }
        topicFirst.matchEntire(s)?.groupValues?.let { return HaloLocalRead(HaloRequest.LIBRARY, items[it[2]], it[1].trim()) }
        calendar.matchEntire(s)?.groupValues?.let {
            if (it[1].isNotEmpty() && it[3].isNotEmpty()) return null
            val kind = kinds[it[2]]
            val day = (it[1] + it[3]).uppercase().ifEmpty { if (kind == null) "TODAY" else null }
            if (kind == "TIMER" && day != null) return null
            return HaloLocalRead(HaloRequest.PLANNER, day = day, recordKind = kind)
        }
        simpleDay.matchEntire(s)?.let { return HaloLocalRead(HaloRequest.PLANNER, day = it.groupValues[1].uppercase()) }
        arithmetic.matchEntire(s)?.groupValues?.get(1)?.takeIf { it.any(Char::isDigit) && it.any { c -> c in "+-×÷*/^%" } }?.let {
            return HaloLocalRead(HaloRequest.CALCULATE, topic = it.replace(',', '.').replace('×','*').replace('÷','/'))
        }
        return null
    }

    private val agendaItems = mapOf(
        "plānus" to "", "plan" to "", "планы" to "",
        "atgādinājumus" to "REMINDER", "przypomnienia" to "REMINDER", "напоминания" to "REMINDER",
        "uzdevumus" to "TASK", "zadania" to "TASK", "задачи" to "TASK",
        "pasākumus" to "EVENT", "wydarzenia" to "EVENT", "события" to "EVENT",
    )
    private val timedAgenda = Regex(
        """(?:parādi (?:man )?(?:(manus|šodienas|rītdienas) )?(plānus|atgādinājumus|uzdevumus|pasākumus)|pokaż (?:mi )?(?:moje )?(plan|przypomnienia|zadania|wydarzenia)(?: na (dziś|dzisiaj|jutro))?|покажи (?:мне )?(?:мои )?(планы|напоминания|задачи|события)(?: на (сегодня|завтра))?)"""
    )
    private fun localStatus(command: String): HaloLocalRead? {
        when (command) {
            "parādi pasaules pulksteņus", "pokaż zegary światowe", "покажи мировое время" ->
                return HaloLocalRead(HaloRequest.CLOCKS)
            "pārbaudi fokusa taimeri", "sprawdź minutnik skupienia", "проверь таймер фокусировки" ->
                return HaloLocalRead(HaloRequest.FOCUS)
            "vai notiek ieraksts", "czy nagrywam", "идёт запись", "идет запись" ->
                return HaloLocalRead(HaloRequest.RECORD)
        }
        val fields = timedAgenda.matchEntire(command)?.groupValues ?: return null
        val kind = agendaItems.getValue(fields[2] + fields[3] + fields[5]).ifEmpty { null }
        val day = when (fields[1] + fields[4] + fields[6]) {
            "rītdienas", "jutro", "завтра" -> "TOMORROW"
            "", "manus" -> if (kind == null) "TODAY" else null
            else -> "TODAY"
        }
        return HaloLocalRead(HaloRequest.PLANNER, day = day, recordKind = kind)
    }

    private val requests = buildList<Pair<Regex,HaloRequest>> {
        fun bind(kind: HaloRequest, pattern: String) { add(Regex(pattern) to kind) }
        bind(HaloRequest.PAGES, "$LIST $OWN(?:today pages|saved pages|pages in halo)")
        bind(HaloRequest.WIDGETS, "$LIST $OWN(?:launcher |home screen )?widgets")
        bind(HaloRequest.DEVICES, "$LIST $OWN(?:paired|connected|saved) devices")
        bind(HaloRequest.PROVIDERS, "$LIST $OWN(?:ai |cloud |answer )?providers|which (?:ai )?providers are (?:available|ready|configured)")
        bind(HaloRequest.VOICES, "$LIST $OWN(?:local |downloaded |installed )?(?:voices|speech models|voice models)")
        bind(HaloRequest.CHATS, "$LIST $OWN(?:saved chats|past chats|conversations|previous conversations)(?: (?:about|for|containing) .+)?")
        bind(HaloRequest.PROCEDURES, "$LIST $OWN(?:workflows|procedures)")
        bind(HaloRequest.GEOMETRY, "(?:(?:space|place) [0-9]+ (?:evenly spaced )?marks .+|(?:calculate|estimate|measure) (?:the )?height (?:from|using|with) .+|(?:calculate|find|measure) (?:the )?angle between (?:vectors|lines|segments|points) .+)")
        bind(HaloRequest.GEOMETRY, "(?:расставь [0-9]+ меток|оцени высоту по|измерь угол между отрезками|oszacuj wysokość z|aprēķini augstumu pēc) .+")
        bind(HaloRequest.NEW_CANVAS, "(?:draw|make|create) (?:a |the )?(?:room|floor) plan (?:in|on) (?:a new )?canvas(?: .+)?|(?:нарисуй|создай) план комнаты на холсте(?: .+)?|izveido telpas plānu uz tāfeles(?: .+)?|narysuj plan pokoju na tablicy(?: .+)?")


        bind(HaloRequest.CALC_BITS, "(?:(?:convert|show) .+ (?:to|in) (?:binary|hex|hexadecimal|octal|decimal)|(?:calculate |compute )?(?:8|16|32|64)[ -]bit .+ (?:xor|and|or|shift|minus|plus) .+)")
        bind(HaloRequest.CALC_BITS, "(?:переведи|представь) .+ в (?:двоичн|шестнадцатеричн|восьмеричн).+|pārvērt .+ (?:binārajā|heksadecimālajā).+|zamień .+ na (?:binarny|szesnastkowy).{0,80}")
        bind(HaloRequest.CALC_DATES, "(?:(?:add|subtract) [0-9]{1,7} (?:weekdays|calendar days|days) (?:to|from) .+|(?:count|how many) (?:weekdays|calendar days) (?:between|from) .+)")
        bind(HaloRequest.CALC_DATES, "(?:добавь|вычти) [0-9]+ (?:рабочих |календарных )?(?:дней|дня) .+|(?:сколько будних дней|ile dni roboczych|cik darbdienu) .+")
        bind(HaloRequest.CALC_MONEY, "(?:(?:show|calculate|extract) (?:the )?(?:included tax|tax included|included vat|vat included) .+|(?:split|divide) .+ (?:to the cent|exactly|with exact cents))")
        bind(HaloRequest.CALC_MONEY, "(?:выдели ндс|посчитай включённый налог|aprēķini iekļauto pvn|oblicz wliczony vat) .+")
        bind(HaloRequest.PDF_PAGE_COPY, "(?:copy|save|reorder|rotate) (?:the )?pages? .+ (?:from|of|in) (?:my |the )?pdf .+")
        bind(HaloRequest.PDF_PAGE_COPY, "(?:сохрани|скопируй|поверни|переставь) страниц[уы] .+ (?:из|в) pdf .+")
        bind(HaloRequest.PDF_PAGE_COPY, "(?:saglabā|kopē|pagriez) .+ lap(?:as|u) no pdf .+|(?:zapisz|skopiuj|obróć) stron[ęy] .+ z pdf .+")
        bind(HaloRequest.VIDEO_INFO, "(?:show|check|read) (?:me )?(?:the )?(?:duration|size|audio track|details) (?:of|for) (?:my |the )?(?:local )?video .+")
        bind(HaloRequest.VIDEO_INFO, "(?:покажи|проверь) (?:длительность|размер|звук) видео .+|(?:parādi|pārbaudi) video .+ ilgumu|(?:pokaż|sprawdź) długość filmu .+")
        bind(HaloRequest.VIDEO_CUT, "(?:trim|clip|mute) (?:the |my )?(?:local )?video .+|remove (?:the )?(?:sound|audio) from (?:my |the )?video .+")
        bind(HaloRequest.VIDEO_CUT, "(?:обрежь видео|убери звук из видео|apgriez video|noņem skaņu video|przytnij film|wycisz film) .+")
        bind(HaloRequest.SHEET_EDIT, "(?:split (?:column|text in) .+|(?:name|save|remove) (?:the )?(?:named )?range .+) (?:in|on|from) (?:my |the )?(?:sheet|spreadsheet) .+")
        bind(HaloRequest.SHEET_EDIT, "(?:раздели столбец|назови диапазон) .+ в таблице .+|(?:podziel kolumnę|nazwij zakres) .+ w arkuszu .+|(?:sadali kolonnu|nosauc diapazonu) .+ tabulā .+")
        bind(HaloRequest.SHEET_ANALYSIS, "(?:(?:show|calculate|make) (?:a |the )?(?:pivot table|trend|grouped totals|sparkline)(?: .+)?|(?:show |calculate )?who owes whom) (?:in|from|for) (?:the |my )?(?:sheet|spreadsheet) .+")
        bind(HaloRequest.SHEET_ANALYSIS, "(?:покажи|посчитай) (?:итоги по группам|динамику|сводную таблицу|кто кому должен) (?:в|по) таблице .+|pokaż (?:trend|tabelę przestawną) w arkuszu .+|parādi (?:tendenci|kopsavilkumu) tabulā .+")
        bind(HaloRequest.SHEET_ANALYSIS, "(?:analy[sz]e|summari[sz]e|check the totals (?:in|of)) (?:the |my |this )?(?:saved )?(?:sheet|spreadsheet)(?: .+)?")
        bind(HaloRequest.SHEET_ANALYSIS, "(?:chart|plot) (?:cells? )?[a-z]{1,2}[1-9][0-9]{0,2}(?: (?:and|through|to) [a-z]{1,2}[1-9][0-9]{0,2})? (?:of|in|from) .{1,120}")
        bind(HaloRequest.GRAPH, "(?:graph|plot|draw the graph of) (?:y ?= ?)?[-+*/^()0-9. x]+")
        bind(HaloRequest.DISTANCE, "(?:calculate |measure |show me |what is the )?distance (?:from|between) .{1,160} (?:to|and) .{1,160}")
        bind(HaloRequest.PHRASES, "(?:list|show) (?:me )?(?:travel |quick )?phrases (?:in|from|for) .+ (?:to|and|in) .+|(?:покажи фразы|pokaż zwroty|parādi frāzes) .+")
        bind(HaloRequest.VOCABULARY, "(?:save|create|make|keep) (?:my |the |a |these )?(?:vocabulary|translation|language) (?:flashcards|cards|deck)(?: .+)?")
        bind(HaloRequest.VOCABULARY, "(?:создай карточки слов|сохрани карточки перевода|izveido vārdu kartītes|utwórz fiszki językowe)(?: .+)?")
        bind(HaloRequest.TRANSLATE, "translate .{1,500} (?:to|into|from) .{1,80}")
        bind(HaloRequest.ARTICLE_DETAIL, "(?:read|show) (?:the |my )?(?:saved )?(?:article|story|headline) (?:about|called|titled) .+")
        bind(HaloRequest.NOTE_EXPORT, "(?:export|save) (?:the |my )?note .+ (?:as|to) (?:an? )?epub")
        bind(HaloRequest.NOTE_EXPORT, "(?:экспортируй|сохрани) заметку .+ в epub|eksportē piezīmi .+ kā epub|eksportuj notatkę .+ (?:do|jako) epub")
        bind(HaloRequest.NOTE_EDIT, "compare (?:the |my )?notes? .+ (?:and|with|to|vs) (?:note )?.+")
        bind(HaloRequest.NOTE_EDIT, "сравни заметк[уи] .+ (?:и|с|со) .+|salīdzini piezīm(?:i|es) .+ (?:un|ar) .+|porównaj notatk[ęi] .+ (?:z|i|ze) .+")
        bind(HaloRequest.NOTE_EDIT, "(?:(?:find and )?replace|change) .+ (?:with|to) .+ in (?:the |my )?note .+")
        bind(HaloRequest.NOTE_EDIT, "замени .+ на .+ в заметке .+|aizstāj .+ ar .+ piezīmē .+|zamień .+ na .+ w notatce .+")
        bind(HaloRequest.NOTE_EDIT, "(?:send|copy|put) .+ (?:from|of) (?:my |the )?note .+ (?:on|to|into) (?:a |my |the )?(?:new )?canvas(?: .+)?")
        bind(HaloRequest.NOTE_EDIT, "(?:скопируй|перенеси) .+ из заметки .+ на (?:новый )?холст(?: .+)?|skopiuj .+ z notatki .+ na (?:nową )?tablicę(?: .+)?|kopē .+ no piezīmes .+ uz (?:jaunu )?tāfeli(?: .+)?")
        bind(HaloRequest.NOTE_EDIT, "(?:clean (?:up )?|remove duplicate lines (?:in |from )?|join lines in |insert (?:a footnote|an equation|a table of contents) .{0,120}(?:in|into) )(?:my |the )?note .+")
        bind(HaloRequest.NOTE_EDIT, "(?:убери лишние пробелы|удали повторяющиеся строки|добавь сноску) .{0,120}в заметке .+|usuń zbędne spacje w notatce .+|noņem liekās atstarpes piezīmē .+")
        bind(HaloRequest.NOTE_EDIT, "(?:(?:rename|edit|update|archive|restore|append to) (?:the |my )?(?:notebook )?note .+|(?:append|add) .+ to (?:the |my )?note .+)")
        bind(HaloRequest.STUDIO_EDIT, "(?:link|insert|add|open|reopen|export) (?:a |the |my |this )?(?:poster |canvas )?design frame(?: .{1,180})?")
        bind(HaloRequest.STUDIO_EDIT, "(?:preview|export|edit|save|restore|undo changes to) (?:the |my )?(?:canvas poster|studio illustration)(?: .+)?|(?:add|insert|move|change|update) .+ (?:in|to|on|into) (?:the |my )?(?:canvas poster|studio illustration)(?: .+)?")
        bind(HaloRequest.CANVAS_EDIT, "(?:bring|send|move|raise|lower) .+ (?:to (?:the )?(?:front|back)|(?:forwards?|backwards?)(?: (?:by )?one layer)?|(?:up|down) (?:by )?one layer) (?:in|on) (?:the |my |this )?canvas(?: board)?(?: .+)?")
    bind(HaloRequest.CANVAS_EDIT, "(?:перемести|подними|опусти|отправь|выведи) .+ (?:на (?:передний|задний) план|на (?:один )?слой (?:вверх|вниз|впер[её]д|назад)) на (?:холсте|доске)(?: .+)?")
    bind(HaloRequest.CANVAS_EDIT, "(?:przenieś|przesuń|wyślij) .+ (?:na (?:wierzch|spód|pierwszy plan|tył)|o jedną warstwę (?:w górę|w dół)) na (?:płótnie|tablicy)(?: .+)?")
    bind(HaloRequest.CANVAS_EDIT, "(?:pārvieto|virzi|pabīdi) .+ (?:priekšplānā|aizmugurē|par vienu slāni (?:uz priekšu|atpakaļ|augstāk|zemāk)) uz tāfeles(?: .+)?")
    bind(HaloRequest.CANVAS_EDIT, "(?:align|distribute|space|arrange|resize|trace|vectori[zs]e|combine|label|measure|draw) .+ (?:in|on|inside) (?:the |my |this )?canvas(?: board)?(?: .+)?")
        bind(HaloRequest.CANVAS_EDIT, "(?:выровняй|распредели|размести|объедини|векторизуй|подпиши) .+ (?:на холсте|на доске|в canvas)(?: .+)?|(?:wyrównaj|rozmieść|połącz|wektoryzuj|podpisz) .+ na (?:płótnie|tablicy)(?: .+)?|(?:izlīdzini|izvieto|apvieno|vektorizē|iezīmē) .+ uz tāfeles(?: .+)?")
        bind(HaloRequest.CANVAS_EDIT, "(?:add|put|insert|move|rename|edit|connect) .+ (?:to|in|on|into) (?:the |my )?canvas(?: board)?(?: .+)?|rename (?:the |my )?canvas(?: board)? .+")
        bind(HaloRequest.STUDIO_EDIT, "(?:add|insert|edit|move|change|update|save) .+ (?:in|to|on|into) (?:the |my )?studio (?:design|project) .+|(?:edit|save) (?:the |my )?studio (?:design|project) .+")
        bind(HaloRequest.STUDY_START, "(?:make|create|start) (?:a |some )?(?:study session|study cards|flashcards|lesson) (?:from|using|for) (?:my |the )?(?:note|document|scan|file|saved) .+")
        bind(HaloRequest.SAVE_ARTICLE, "(?:save|keep|add) (?:the |this |that |my )?(?:first |second |third |fourth |fifth )?(?:article|headline|story)(?: .+)? (?:in|to|as) (?:a |my |the )?(?:notebook|note|notes)")
        bind(HaloRequest.SAVE_PLACE, "(?:save|keep|add) (?:a |the |my )?(?:new )?(?:place|location) .+ (?:to|in) (?:my |halo )?maps")
        bind(HaloRequest.SAVE_CLOCK, "(?:save|add|create) (?:a |the )?world clock (?:for|in) .+|add .+ to (?:my )?world clocks")
        bind(HaloRequest.NEW_TASK, "(?:create|add|make|schedule) (?:a |an |one )?(?:new )?(?:task|event|appointment|meeting) .+")
        bind(HaloRequest.PLAN_CHANGE, "(?:complete|finish|reopen|move|reschedule|rename|cancel|update) (?:my |the )?(?:task|event|appointment|reminder|meeting) .+|mark (?:my |the )?task .+ (?:as )?(?:done|complete)")
        bind(HaloRequest.ROUTINE_CHANGE, "(?:run|start|enable|disable|turn on|turn off) (?:the |my )?routine .+|(?:run|enable|disable) (?:the |my )?.+ routine")
        bind(HaloRequest.MOD_MEMORY, "(?:forget|update|correct) (?:the |my )?(?:saved )?(?:fact|memory|preference) .+")
    }
    internal fun match(s: String): HaloRequest? = parse(s)?.kind ?: EditorRequests.match(s)
        ?: requests.firstOrNull { it.first.matches(s) }?.second
}
