package com.halo.cognition.language

/** Routes only. Names, document identifiers, arguments and consent always come from the normal owners. */
enum class HaloRequest(val reason: ToolActionReason = ToolActionReason.WORKSPACE_LOOKUP) {
    SKILLS, SOURCES(ToolActionReason.SOURCE_LOOKUP), ARTICLES(ToolActionReason.SOURCE_LOOKUP),
    LIBRARY, MEMORIES, STUDIO, CANVAS, STUDY_SESSIONS, MAPS, CLOCKS, ROUTINES, SCAN, RECORD, KNOWLEDGE,
    RECORD_WINDOW, RECORD_TRIM(ToolActionReason.ACTION_INTENT),
    SCENARIO, CUE_PREVIEW, TEXT_PASS, CSV_PREVIEW, JSON_PREVIEW, COLOR_PAIR,
    SCAN_PRIVACY, EXCERPT_REVIEW, EXCERPT_COMPARE, PICK_LINE, PROJECT_COMPARE, PROJECT_REVIEW, VIDEO_INFO,
    PDF_PAGE_COPY(ToolActionReason.ACTION_INTENT), VIDEO_CUT(ToolActionReason.ACTION_INTENT), SHEET_EDIT(ToolActionReason.ACTION_INTENT), NOTE_EXPORT(ToolActionReason.ACTION_INTENT), BOOK, BOOK_EDIT(ToolActionReason.ACTION_INTENT), PROJECT_LOOKUP, DAILY, BRIEF, CALCULATE, CALC_MONEY, CALC_DATES, CALC_BITS, CONVERT, OUTLINE, GEOMETRY,
    PLANNER, FOCUS, FOCUS_LOG, PAGES, DEVICES, PROVIDERS, VOICES, OUTPUT_VOICES, CHATS, PROCEDURES, WIDGETS, TRANSLATE, PHRASES, VOCABULARY(ToolActionReason.ACTION_INTENT),
    NOTE_EDIT(ToolActionReason.ACTION_INTENT), CANVAS_EDIT(ToolActionReason.ACTION_INTENT),
    STUDIO_EDIT(ToolActionReason.ACTION_INTENT), STUDY_START(ToolActionReason.ACTION_INTENT),
    MAP_ACCESS(ToolActionReason.ACTION_INTENT), SAVE_ARTICLE(ToolActionReason.ACTION_INTENT), SAVE_PLACE(ToolActionReason.ACTION_INTENT),
    SAVE_CLOCK(ToolActionReason.ACTION_INTENT), ROUTINE_CHANGE(ToolActionReason.ACTION_INTENT),
    PLAN_CHANGE(ToolActionReason.ACTION_INTENT), NEW_TASK(ToolActionReason.ACTION_INTENT),
    MOD_MEMORY(ToolActionReason.ACTION_INTENT), SHEET_ANALYSIS, GRAPH, DISTANCE, ARTICLE_DETAIL,
    NEW_NOTE(ToolActionReason.ACTION_INTENT), REMEMBER(ToolActionReason.ACTION_INTENT),
    NEW_REMINDER(ToolActionReason.ACTION_INTENT), NEW_CANVAS(ToolActionReason.ACTION_INTENT),
    NEW_STUDIO(ToolActionReason.ACTION_INTENT), START_FOCUS(ToolActionReason.ACTION_INTENT),
    END_FOCUS(ToolActionReason.ACTION_INTENT), SKILL_TASK(ToolActionReason.ACTION_INTENT),
    CANVAS_PRINT(ToolActionReason.ACTION_INTENT), CANVAS_PDF_CARD(ToolActionReason.ACTION_INTENT),
    NOTE_STRUCTURE(ToolActionReason.ACTION_INTENT), NOTE_TABLE_COPY(ToolActionReason.ACTION_INTENT), SHEET_NOTE(ToolActionReason.ACTION_INTENT),
    CAPTION_EDIT(ToolActionReason.ACTION_INTENT), STUDIO_IMPORT(ToolActionReason.ACTION_INTENT),
}

/** Full matches keep explanatory prose, examples and negated commands out of the action route. */
object HaloRequests {
    // No filters, web refresh, summaries or edits. All other source requests use the scoped model loop.
    private val headlines = Regex(
        """(?:read|list|show|give)(?: me)? (?:the |my )?(?:latest |saved |top |news )?(?:headlines|news headlines)(?: (?:from|in) (?:my |the |our )?(?:saved |selected |halo )?(?:sources|feeds))?(?: aloud)?""")
    private val subscriptions = Regex(
        """(?:what|which) (?:news )?(?:sources|feeds) (?:do (?:we|you|i) (?:use|have|follow)|are (?:we|you) using|does halo use)(?: in (?:the |this )?app)?|(?:show|list|read)(?: me)? (?:my |our )(?:selected |saved |news )?(?:sources|feeds)""")

    fun simpleSourceRequest(text: String): HaloRequest? {
        if (text.length !in 3..180 || ConversationSemantics.answerFromModel(text)) return null
        if (ScenarioRequest.parse(text) != null) return HaloRequest.SCENARIO
        val command = ConversationSemantics.commandText(text).lowercase().replace(spaces, " ")
        return when {
            headlines.matches(command) -> HaloRequest.ARTICLES
            subscriptions.matches(command) -> HaloRequest.SOURCES
            else -> null
        }
    }

    private const val LIST = "(?:show(?: me)?|list|check|read|find|search|summari[sz]e|review|what are|what(?:['’]s| is) in)"
    private const val OWN = "(?:(?:all|the|my|our|your|halo['’]s|halo|saved|recent|latest|last|selected|current|active|available|installed|enabled|followed|news) ){0,5}"
    private const val WHERE = "(?: (?:in|on|from|inside|with|for) (?:the |my )?(?:halo|halo app|app|library|notebook|workspace|sources))?"
    private const val TOPIC = "(?: (?:about|for|on|containing|called|named|titled|matching|related to|from) .{1,160})?"
    private const val NOTES = "(?:notes?|notebook|library|workspace|documents?|scans?|files?|sheets?|spreadsheets?|recordings?|translations?|saved items|saved results)"
    private const val SOURCES = "(?:sources|feeds|subscriptions|publishers)"
    private val spaces = Regex("""\s+""")
    private val skillPrefix = Regex("""^(?:use|run|try) (?:the |your |my |halo )?(?:([\p{L} -]{1,34}) )?(?:skill|tool)(?: to| for|:)? (.+)$""")
    private val rules = buildList<Pair<Regex, HaloRequest>> {
        fun bind(kind: HaloRequest, vararg patterns: String) {
            for (pattern in patterns) add(Regex(pattern) to kind)
        }
        bind(HaloRequest.CUE_PREVIEW,
            "(?:check|search|inspect|review|explore) (?:these |the )?(?:subtitles|webvtt|srt|vtt)(?: .+)?",
            "(?:проверь субтитры|pārbaudi subtitrus|sprawdź napisy)(?: .+)?")
        bind(HaloRequest.TEXT_PASS,
            "(?:count (?:the )?words in|estimate (?:the )?reading time for|remove duplicate lines from|sort (?:these |the )?lines in|extract (?:the )?links from|mask sensitive lines in|clean (?:the )?spacing in|make a checklist from) .+",
            "(?:посчитай слова в|удали повторяющиеся строки из|извлеки ссылки из|скрой личные данные в тексте) .+",
            "(?:saskaiti vārdus|izvelc saites no|noņem dublikātus no) .+",
            "(?:policz słowa w|usuń duplikaty z|wyodrębnij linki z) .+")
        bind(HaloRequest.CSV_PREVIEW,
            "(?:inspect|summari[sz]e|analyse|analyze|sort|filter|total) (?:this |the )?csv(?: .+)?",
            "(?:проверь|проанализируй|отсортируй|analizē|pārbaudi|sprawdź|przeanalizuj) csv(?: .+)?")
        bind(HaloRequest.JSON_PREVIEW,
            "(?:inspect|explore|validate|list fields in|find fields in|check) (?:this |the )?json(?: .+)?",
            "(?:проверь|покажи поля|pārbaudi|sprawdź) json(?: .+)?")
        bind(HaloRequest.COLOR_PAIR,
            "(?:check|compare|calculate|measure) (?:the )?(?:colou?r )?contrast (?:of |between |for )?.+",
            "(?:проверь контраст|pārbaudi kontrastu|sprawdź kontrast) .+")
        bind(HaloRequest.SCAN_PRIVACY,
            "(?:find|look for|locate) (?:private|sensitive|personal) (?:information|details|data|lines) (?:on|in) (?:my |the |this |the current )?(?:scan|document|paper|scanned pages)",
            "(?:check|review) (?:this |my |the )?(?:scan|paper|document) for (?:private|sensitive|personal) (?:information|data|details)",
            "найди личные данные (?:на скане|в документе)", "atrodi personas datus dokumentā", "znajdź dane osobowe w dokumencie")
        bind(HaloRequest.EXCERPT_REVIEW, "(?:review|check) (?:this |my |the )?(?:receipt|transcript|excerpt|scan)(?: .+)?",
            "(?:проверь|покажи) (?:чек|расшифровку)(?: .+)?", "sprawdź paragon(?: .+)?", "pārbaudi čeku(?: .+)?")
        bind(HaloRequest.EXCERPT_COMPARE, "compare (?:these |the )?(?:excerpts|two texts|snippets) .+")
        bind(HaloRequest.PICK_LINE, "(?:pick|choose) (?:one|a line) from .+", "выбери одно из .+", "izvēlies vienu no .+", "wybierz jedno z .+")
        bind(HaloRequest.BOOK, "(?:show|compare) (?:my )?(?:six month |monthly )?(?:spending|expense) trend(?: in [a-z]{3})?")
        bind(HaloRequest.BOOK_EDIT,
            "(?:remove|clear) (?:my |the )?(?:monthly )?(?:spending limit|expense limit|budget) .+",
            "(?:change|set|update) (?:a |my |the )?(?:monthly )?(?:spending limit|expense limit|budget) .+",
            "(?:rename|correct|edit|update) (?:my |the )?(?:habit|belonging|item|expense|purchase) .+",
            "(?:измени|исправь|переименуй|установи) (?:привычку|покупку|расход|вещь|лимит расходов|бюджет) .+",
            "(?:ustaw|zmień) (?:budżet|limit wydatków|wydatek|nawyk) .+",
            "(?:iestati|maini) (?:budžetu|izdevumu limitu|ieradumu|pirkumu) .+",
            "(?:add|create|start) (?:a |an |my )?(?:daily )?(?:habit|belonging|expense) .+",
            "(?:check in|check off|undo check in) (?:for )?(?:my )?habit .+",
            "(?:record|log) (?:an? )?(?:expense|purchase) .+",
            "(?:move|store) (?:my )?(?:belonging|item) .+ (?:to|in) .+",
            "(?:добавь|запиши|отметь) (?:привычку|расход|покупку|вещь) .+",
            "(?:dodaj|zapisz) (?:nawyk|wydatek|zakup) .+",
            "(?:pievieno|atzīmē) (?:ieradumu|izdevumu|pirkumu) .+")
        bind(HaloRequest.MAP_ACCESS,
            "(?:plan|show|review|prepare|find) (?:me )?(?:a |the )?(?:step[- ]free|wheelchair|wheelchair accessible) route(?: .+)?",
            "(?:покажи|подготовь|построй) маршрут (?:без ступеней|для коляски)(?: .+)?",
            "(?:parādi|izveido) maršrutu (?:bez pakāpieniem|ratiņkrēslam)(?: .+)?",
            "(?:pokaż|zaplanuj) trasę (?:bez schodów|dla wózka)(?: .+)?")
        bind(HaloRequest.STUDIO_EDIT,
            "(?:edit|adjust|change|apply|refine|select|retouch|use) (?:the |a |my )?(?:sky|mask|edge|colour range|color range|levels|curves|hsl|gradient map|patch|liquify|lut|frequency soften)(?: .+)? in (?:halo )?studio(?: .+)?",
            "(?:измени|выдели|настрой|примени) (?:небо|маску|уровни|кривые|карту градиента|цветовой диапазон|lut) в студии(?: .+)?",
            "(?:atlasi|pielāgo) (?:debesis|līknes|līmeņus|krāsu diapazonu) studijā(?: .+)?",
            "(?:zaznacz|zmień) (?:niebo|poziomy|krzywe|zakres kolorów) w studio(?: .+)?")
        bind(HaloRequest.PROJECT_LOOKUP,"(?:find|search for) .+ in (?:the |my )?(?:open |current )?(?:coding |code )?project")
        bind(HaloRequest.PROJECT_REVIEW,
            "(?:check|show|review|inspect) (?:me )?(?:the |my )?(?:open |current |local )?(?:coding |code )?(?:project|repository|repo) (?:status|changes|dependencies|source pins|diagnostics|issues|problems|unsaved files|drafts)",
            "how many (?:changed|unsaved) files (?:are there )?in (?:the |my )?(?:open |current )?(?:code |coding )?project",
            "(?:проверь|покажи) (?:статус|состояние|изменения|зависимости|ошибки|черновики) (?:открытого |текущего )?проекта",
            "(?:pārbaudi|parādi) (?:atvērtā )?projekta (?:statusu|izmaiņas|atkarības|melnrakstus)",
            "(?:sprawdź|pokaż) (?:stan|zmiany|zależności|szkice) (?:otwartego )?projektu")
        bind(HaloRequest.PROJECT_COMPARE, "compare .+ (?:with|and) .+ in (?:the |my )?(?:open |current )?project")
        bind(HaloRequest.SKILLS,
            "$LIST $OWN(?:skills|tools|instruments|abilities|capabilities|actions)$WHERE",
            "(?:what|which) (?:skills|tools|actions|features|instruments) (?:do (?:you|i|we) have|can (?:i|you|we) (?:use|run)|are (?:enabled|available|installed|active))$WHERE",
            "what can you do(?: here| for me| in (?:this app|halo)| with (?:your |my )?(?:tools|skills|notes|notebook|sources|canvas|studio|library))?",
            "(?:какие (?:у тебя есть|у тебя|есть у тебя) (?:навыки|инструменты)|что ты умеешь|покажи (?:свои )?(?:навыки|инструменты))",
            "ko tu proti|parādi (?:savus )?rīkus|kādi rīki ir pieejami",
            "co potrafisz|pokaż (?:swoje )?narzędzia|jakie masz umiejętności")
        bind(HaloRequest.SOURCES,
            "$LIST $OWN$SOURCES$WHERE", "(?:tell me |show me )?(?:what|which) $OWN$SOURCES (?:do (?:i|you|we) (?:have|use|follow|subscribe to)|does (?:halo|this app|the app) (?:have|use)|are (?:we|you|we currently) using|are (?:there|available|active|enabled|selected|configured)|am i (?:following|subscribed to)|(?:we|i|you) use)$WHERE",
            "what(?:['’]s| is) in (?:my |the |our )?(?:halo )?sources(?: tab| page)?",
            "(?:show|list|check|read)(?: me)? (?:the )?sources (?:we|you|i) use$WHERE",
            "(?:какие|покажи) (?:у нас |у меня |мои |наши )?(?:есть )?источники(?: (?:мы используем|в приложении|в halo|новостей))?",
            "kādus avotus (?:mēs )?izmantojam|parādi (?:manus )?avotus|kādi ir mani avoti",
            "jakie (?:mam|mamy) źródła|pokaż (?:moje )?źródła|z jakich źródeł korzystamy")
        bind(HaloRequest.ARTICLES,
            "$LIST $OWN(?:articles|headlines|stories|news|feed updates)(?: (?:in|from) $OWN$SOURCES)?$TOPIC",
            "(?:what(?:['’]s| is) new|any (?:news|updates)|give me (?:the )?latest(?: news)?)(?: in| on| from) $OWN$SOURCES(?: today)?",
            "what have (?:i|we) saved (?:in|from) (?:my )?sources",
            "(?:покажи|прочитай) (?:последние новости|мои статьи)(?: из моих источников)?",
            "parādi jaunākās ziņas no maniem avotiem|pokaż najnowsze wiadomości z moich źródeł")
        bind(HaloRequest.LIBRARY,
            "$LIST (?:in |through )?(?:my |our |the |halo )$OWN$NOTES$TOPIC",
            "(?:what|which) $OWN$NOTES (?:have i (?:saved|created)|do i have|are in my (?:library|notebook))$TOPIC",
            "(?:what (?:did i|have i)|show me what i) (?:save|saved|write|written|scan|record|translate) (?:in|to|with) (?:my |the )?(?:halo|notebook|library|sheets|record|translate|scan|calculator|measure|workspace)$TOPIC",
            "(?:find|look up|search for|tell me about|what (?:does|do|did)) .{1,120} (?:in|from|using) (?:my |the )?(?:halo )?$NOTES",
            "(?:what (?:does|do|did)|what(?:['’]s| is) in) my $OWN$NOTES(?: say| contain| include)?$TOPIC",
            "(?:найди|покажи|прочитай) (?:мои |мою |в моих )?(?:заметки|заметку|документы|записи|заметках)(?: .{1,120})?",
            "(?:parādi|atrodi|meklē) (?:manas |manus |manās )?(?:piezīmes|dokumentus|piezīmēs)(?: .{1,120})?",
            "(?:pokaż|znajdź|wyszukaj) (?:moje |w moich )?(?:notatki|dokumenty|notatkach)(?: .{1,120})?")
        bind(HaloRequest.MEMORIES, "(?:what (?:do you remember|did i (?:tell|ask) you(?: to remember)?)|do you remember anything) about .{1,140}",
            "what do you know about (?:me|my .{1,120})",
            "$LIST (?:my |your |the )?(?:saved )?memories$TOPIC", "what do you remember(?: of me)?",
            "что ты помнишь (?:обо мне|о .{1,100})|ko tu atceries par .{1,100}|co pamiętasz o .{1,100}")
        bind(HaloRequest.STUDIO, "$LIST $OWN(?:studio (?:projects?|designs?)|projects in studio)$TOPIC", "what (?:did i|have i) (?:make|create|save|made|created|saved) in studio")
        bind(HaloRequest.CANVAS, "$LIST $OWN(?:canvases|canvas boards?|boards in canvas)$TOPIC")
        bind(HaloRequest.STUDY_SESSIONS, "$LIST $OWN(?:study sessions|saved lessons|study lessons)$TOPIC")
        bind(HaloRequest.MAPS, "$LIST $OWN(?:places|locations)(?: in maps)?", "what places (?:did i save|have i saved)(?: in maps)?")
        bind(HaloRequest.CLOCKS, "$LIST $OWN(?:world clocks|saved clocks)")
        bind(HaloRequest.ROUTINES, "$LIST $OWN(?:routines|automations)")
        bind(HaloRequest.SCAN, "(?:read|check|extract (?:the )?text from) (?:this|the current|my current) (?:scan|scanned page|paper)")
        bind(HaloRequest.RECORD_WINDOW,
            "(?:show|check|read) (?:me )?(?:the )?(?:duration|trim range|selection) (?:of|in) (?:the |my |this )?(?:open |current )?(?:recording|voice memo|record draft)",
            "(?:покажи|проверь) (?:длительность|выделение) (?:текущей |открытой )?(?:аудиозаписи|записи)",
            "(?:parādi|pārbaudi) (?:atvērtā )?ieraksta (?:ilgumu|atlasi)",
            "(?:pokaż|sprawdź) (?:długość|zaznaczenie) (?:otwartego )?nagrania")
        bind(HaloRequest.RECORD_TRIM,
            "(?:trim|clip|select|preview|review) (?:the |my |this )?(?:open |current )?(?:recording|voice memo|record draft) (?:from|between|to|at) .{1,100}",
            "(?:select|review|preview) (?:the )?(?:first|last) .{1,60} of (?:this |the |my )?(?:recording|voice memo)",
            "(?:обрежь|выдели) (?:эту |текущую )?(?:аудиозапись|запись) (?:с|от|до) .{1,100}",
            "(?:apgriez|atlasi) (?:šo |atvērto )?ierakstu no .{1,100}",
            "(?:przytnij|zaznacz) (?:to |otwarte )?nagranie od .{1,100}")
        bind(HaloRequest.RECORD, "am i recording|is (?:halo |my )?recording (?:active|running)|check (?:my )?recording status")
        bind(HaloRequest.KNOWLEDGE, "$LIST $OWN(?:knowledge packs|offline encyclopedias)")
        bind(HaloRequest.BRIEF, "$LIST $OWN(?:hourly news(?: report)?|daily briefing|saved briefings)")
        bind(HaloRequest.DAILY, "(?:summari[sz]e|review|recap|sum up|tell me about) (?:my |the )?(?:day|today|yesterday|last 24 hours)")
        bind(HaloRequest.CALCULATE, "(?:calculate|compute|evaluate|work out|посчитай|aprēķini|oblicz) [-+0-9., ()×÷*/^%√]+", "what(?:['’]s| is) [0-9.() ]+[-+×÷*/^%][-+0-9., ()×÷*/^%]+")
        bind(HaloRequest.CONVERT, "convert [0-9.,]+ ?[a-z°²³]{1,10} (?:to|into) [a-z°²³]{1,10}")
        bind(HaloRequest.OUTLINE, "(?:measure|calculate|draw|outline) (?:a |my |the )?(?:room|room outline) (?:with|of|measuring) [0-9].{1,120}")
        bind(HaloRequest.NEW_NOTE, "(?:create|add|save|make|write|take|jot down) (?:(?:exactly |only )?(?:one|1) |an? |the |my )?(?:new |local |empty ){0,2}note(?: (?!to |of thanks|of apology|of condolence).+|: .+)?",
            "(?:create|write|add|make) (?:a |one )?(?:new )?notebook entry(?: .+)?",
            "(?:save|put|keep|write|add) (?:this|that|it|your (?:answer|reply)|the (?:answer|result)|this (?:answer|result)) (?:as|in|to|into) (?:a |my |the )?(?:new )?(?:note|notebook|notes)",
            "(?:создай|сохрани|добавь) (?:новую )?заметку(?: .+)?|(?:izveido|saglabā) (?:jaunu )?piezīmi(?: .+)?|(?:utwórz|zapisz) (?:nową )?notatkę(?: .+)?")
        bind(HaloRequest.NEW_STUDIO, "(?:create|make|start) (?:a |one |my )?(?:new )?(?:fixed[- ]size )?(?:canvas poster|studio illustration)(?: .+)?")
        bind(HaloRequest.NEW_CANVAS, "(?:create|make|add) (?:a |one |my )?(?:new )?(?:canvas(?: board)?|board in canvas)(?: .+)?")
        bind(HaloRequest.NEW_STUDIO, "(?:create|make|start) (?:a |one |my )?(?:new )?studio (?:project|design)(?: .+)?")
        bind(HaloRequest.FOCUS_LOG,
            "(?:show|summari[sz]e|read) (?:me )?(?:my |the )?(?:focus history|focus log|finished focus sessions)(?: (?:this week|for the last seven days))?",
            "(?:покажи|прочитай) (?:журнал|историю) фокуса|parādi fokusa vēsturi|pokaż historię skupienia")
        bind(HaloRequest.START_FOCUS, "(?:start|begin) (?:a |my |the )?(?:[0-9]{1,3}[- ]minute )?focus break(?: for [0-9]{1,3} minutes)?",
            "(?:начни|запусти) (?:фокус|перерыв) на [0-9]+ минут(?:ы|у)?(?: для .+)?",
            "sāc (?:fokusu|pārtraukumu) uz [0-9]+ minūtēm|rozpocznij (?:skupienie|przerwę) na [0-9]+ minut(?:y)?")
        bind(HaloRequest.START_FOCUS, "(?:start|begin) (?:a |my |the )?(?:[0-9]{1,3}[- ]minute )?focus (?:timer|session)(?: for .+)?")
        bind(HaloRequest.END_FOCUS, "(?:end|finish|stop) (?:my |the )?focus (?:timer|session)")
        bind(HaloRequest.NEW_REMINDER, "(?:remind me (?:to|about|at|in|on|tomorrow)|(?:set|create|add) (?:a |an |one )?(?:new )?(?:reminder|calendar event|appointment)(?: for)?) .+")
        bind(HaloRequest.REMEMBER, "(?:remember (?:that |this |my |i )|save (?:this|that) (?:to|in) (?:my |your )?memory|запомни[, ]|atceries,? ka |zapamiętaj,? że ).*")
        bind(HaloRequest.SKILL_TASK, "(?:use|run|activate|try) (?:your |my |the |a |halo )?(?:[\\p{L}-]+ ){0,4}(?:skills?|tools?|instruments?)(?: (?:for|to|called|named|with) .+|: .+)?")
    }

    fun match(text: String): HaloRequest? {
        PersonalRecallLanguage.resultDestination(text)?.let { return it }
        if (LiteralNote.parse(text) != null) return HaloRequest.NEW_NOTE
        if (PersonalRecallLanguage.fact(text) != null) return HaloRequest.REMEMBER
        if (text.length !in 3..1024 || ConversationSemantics.answerFromModel(text)) return null
        val command = ConversationSemantics.commandText(text).lowercase().replace(spaces, " ")
        val task = skillPrefix.matchEntire(command)?.groupValues?.get(2)
        return simpleSourceRequest(command) ?: task?.let { HaloToolLanguage.match(it) ?: matchCommand(it) }
            ?: HaloToolLanguage.match(command) ?: matchCommand(command)
    }

    private fun matchCommand(command: String): HaloRequest? =
        rules.firstOrNull { (pattern, _) -> pattern.matches(command) }?.second
}
