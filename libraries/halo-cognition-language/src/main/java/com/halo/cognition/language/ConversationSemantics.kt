package com.halo.cognition.language

/** Conservative anchored language cues. Mentioning an app or action is not an instruction. */
object ConversationSemantics {
    // Match boundaries consistently around Cyrillic and accented words on Android and the JVM.
    private const val WORD_CHARACTER = "[\\p{L}\\p{M}\\p{N}\\p{Pc}]"
    private const val WORD_BOUNDARY = "(?:(?<!$WORD_CHARACTER)(?=$WORD_CHARACTER)|(?<=$WORD_CHARACTER)(?!$WORD_CHARACTER))"
    private fun cue(pattern: String): Regex = Regex(pattern.replace("\\b", WORD_BOUNDARY), RegexOption.IGNORE_CASE)

    private val requestPrefix = cue(
        "^(?:(?:can|could|would|will) you(?:,?\\s+please,?)?\\s+|(?:please|пожалуйста|lūdzu|proszę)(?:,\\s*|\\s+))",
    )
    fun commandText(text: String): String = text.trim().replaceFirst(requestPrefix, "").trimEnd('.', '!', '?').trim()
    private val modelOnly = cue("\\b(?:don['’]?t|do not) (?:search|use tools)\\b|answer from your model")
    private val explanation = cue("^(?:how|why|what|who|when|where|explain|describe|tell me (?:about|how)|write|translate|summari[sz]e|give me|help me brainstorm)\\b")
    private val explicitTool = cue(
        "^(?:(?:use|call|run)\\s+(?:the\\s+)?|(?:используй|вызови|izmanto|użyj)\\s+)" +
            "(?:(halo_[a-z0-9_]{1,123})\\b|halo\\s+(?:[a-z0-9-]+\\s+){0,6}tools?\\b)",
    )
    private val workspace = cue("^(?:find|search|use|read|look up) my (?:notes?|notebook|documents?|files?|memories)\\b")
    private val liveWeb = cue(
        "^(?:(?:search|check|browse) (?:the )?(?:web|internet)\\b|(?:search|look up|check|find)(?:\\s+[^\\r\\n?]{1,160})?\\s+online\\b|" +
            "(?:поищи|найди|проверь)\\s+(?:в интернете|онлайн)\\b|" +
            "(?:meklē|atrodi|pārbaudi)\\s+(?:internetā|tīmeklī)\\b|" +
            "(?:wyszukaj|znajdź|sprawdź)\\s+(?:w internecie|w sieci|online)\\b)")
    private val sourceLookup = cue(
        "^(?:(?:find|search|use|read|check|list|review|summari[sz]e|compare|analy[sz]e|show(?:\\s+me)?)\\s+" +
            "(?:(?:in|through)\\s+)?(?:all\\s+)?(?:my|saved|selected|followed)\\s+" +
            "(?:(?:saved|selected|followed|news)\\s+){0,2}(?:sources|feeds|articles)\\b|" +
            "(?:find|search for|look for)\\s+[^\\r\\n]{1,160}\\s+(?:in|within)\\s+my\\s+(?:saved\\s+|selected\\s+)?(?:sources|feeds|articles)\\b|" +
            "(?:what(?:['’]s| is) new in|what (?:do|did))\\s+my\\s+(?:(?:saved|selected|news)\\s+){0,2}(?:sources|feeds)\\b|" +
            "(?!(?:how (?:do|can|should) i|explain how to)\\b)(?:what|which|how|tell me|give me|find|read|look up|explain|summari[sz]e|teach me|make a lesson)\\b[^\\r\\n]{0,180}?" +
            "\\b(?:from|in|using|based on|according to) (?:my (?:saved |selected |followed )?(?:sources|feeds|articles)|(?:my |the )?halo sources|(?:the )?sources (?:tab|page|workspace))\\b|" +
            "(?:прочитай|найди|поищи|обобщи|суммируй|сравни|покажи)\\s+(?:мои|в моих|сохранённые|сохраненные|выбранные)\\s+(?:источники|источниках|статьи)\\b|" +
            "(?:izlasi|meklē|apkopo|salīdzini)\\s+(?:manus|manos|saglabātos|atlasītos)\\s+(?:avotus|avotos|rakstus)\\b|" +
            "(?:przeczytaj|przeszukaj|podsumuj|porównaj)\\s+(?:moje|zapisane|wybrane)\\s+(?:źródła|artykuły)\\b)",
    )
    // Explicit requests for saved personal context need owner reads before a summary.
    // These cues only select the tool route; they never grant access or supply action slots.
    private val dayContext = cue(
        "^(?:summari[sz]e|sum\\s+up|recap|review|tell\\s+me\\s+about|what\\s+happened)\\s+" +
            "(?:(?:my|the|this|last|past|passed|previous)\\s+){0,3}(?:day|today|yesterday|24\\s+hours)\\b|" +
            "^(?:подведи\\s+итоги|суммируй|обобщи|расскажи)\\s+" +
            "(?:(?:моего|мой|прошедшего|прошлый|вчерашнего|сегодняшнего|за)\\s+){0,3}(?:день|дня|сегодня|вчера|сутки)\\b|" +
            "^(?:apkopo|rezumē|pārskati)\\s+(?:(?:manu|manas|pagājušo|aizvadīto|vakardienas|šodienas)\\s+){0,2}(?:dienu|dienas|šodienu|vakardienu)\\b|" +
            "^(?:podsumuj|przejrzyj)\\s+(?:(?:mój|moj|miniony|wczorajszy|dzisiejszy|ostatni)\\s+){0,2}(?:dzień|dzien|wczoraj|dzisiaj)\\b",
    )
    private val savedContext = cue(
        "^(?:read|review|summari[sz]e|compare|analy[sz]e)\\s+(?:all\\s+)?(?:my|saved|selected|these)\\s+(?:saved\\s+)?" +
            "(?:sources|articles|feeds|notifications|notes|documents|files|memories)\\b|" +
            "^(?:прочитай|обобщи|суммируй|сравни)\\s+(?:мои|сохранённые|сохраненные|выбранные)\\s+(?:источники|статьи|уведомления|заметки|документы)\\b|" +
            "^(?:izlasi|apkopo|salīdzini)\\s+(?:manus|manas|saglabātos|atlasītos)\\s+(?:avotus|rakstus|paziņojumus|piezīmes|dokumentus)\\b|" +
            "^(?:przeczytaj|podsumuj|porównaj)\\s+(?:moje|zapisane|wybrane)\\s+(?:źródła|artykuły|powiadomienia|notatki|dokumenty)\\b",
    )
    private val todayContext = cue(
        "^(?:what(?:['’]s| is) (?:on (?:my (?:calendar|agenda)|(?:the )?today page)|next on my (?:calendar|agenda)|my next (?:event|appointment|meeting))|" +
            "(?:read|tell me|give me|show me) (?:the |my )?hourly news(?: report)?|" +
            "(?:read|list|show) (?:my |the )?(?:selected|saved) (?:news )?(?:sources|feeds)|" +
            "что (?:у меня в календаре|у меня запланировано|на странице сегодня)|прочитай (?:почасовой обзор|мои источники))\\b",
    )
    private val personalSettingsAction = cue(
        "^(?:(?:set|change) (?:my |the |today(?:['’]s)? )?weather city (?:to|for)\\s+|" +
            "remember (?:that |this preference)|forget (?:that |the (?:fact|memory|preference) )|" +
            "запомни(?:,? что| это)|забудь(?:,? что| это)|установи город для погоды)\\b",
    )
    fun groundedRead(text: String): GroundedHaloRead? =
        if (answerFromModel(text) || text.length > 240) null
        else commandText(text).let { command -> GroundedHaloRead.entries.firstOrNull { it.requests.matches(command) } }

    private fun needsSavedContext(text: String): Boolean = commandText(text).let {
        sourceLookup.containsMatchIn(it) || dayContext.containsMatchIn(it) || savedContext.containsMatchIn(it) ||
            todayContext.containsMatchIn(it) || groundedRead(it) != null
    }
    // Explicit domain writes still route through the normal tool authorizer when
    // the optional local intent classifier is absent. These cues supply no slots.
    private val workspaceWrite = cue(
        "^(?:create|add|edit|update|change|rename|delete|remove|export|save|attach|duplicate|move|connect|start)\\s+" +
            // A singular count is action evidence only, never executable quantity/slots.
            "(?:(?:(?:exactly|only)\\s+)?(?:one|1)\\s+(?:(?:new|local|empty|selected|existing|text|canvas|study)\\s+){0,2}" +
            "(?:note|document|file|card|board|canvas|study\\s+session)\\b|" +
            // "Only the selected text card" is four bounded modifiers, not a resolved selection.
            "(?:(?:a|an|the|my|this|that|new|local|empty|selected|existing|text|canvas|study|only)\\s+){0,4}" +
            "(?:notes?|documents?|files?|cards?|boards?|canvas|study\\s+session)\\b)|" +
            "^(?:создай|добавь|измени|обнови|переименуй|удали|экспортируй|сохрани|прикрепи|перемести)\\s+" +
            "(?:(?:новую|новый|новое|выбранную|выбранный|выбранные|эту|этот|мою|мой|пустую|пустой)\\s+){0,2}" +
            "(?:заметк[ауи]|документ(?:ы|а)?|файл(?:ы|а)?|карточк[ауи]|холст|доск[ау])\\b|" +
            "^(?:izveido|pievieno|rediģē|maini|pārdēvē|dzēs|eksportē|saglabā|pārvieto)\\s+" +
            "(?:(?:jaunu|atlasīto|izvēlēto|šo|manu)\\s+){0,2}(?:piezīmi|piezīmes|dokumentu|failu|karti|kartīti|tāfeli)\\b|" +
            "^(?:utwórz|dodaj|edytuj|zmień|usuń|eksportuj|zapisz|dołącz|przenieś)\\s+" +
            "(?:(?:nową|nowy|wybraną|wybrany|tę|ten|moją|mój)\\s+){0,2}(?:notatkę|notatki|dokument|plik|kartę|tablicę)\\b",
    )
    private val writeSavedNote = cue(
        "^(?:write|jot down)\\s+(?:an? |my |the )?(?:new )?note\\b" +
            "(?!\\s+(?:to\\b|of\\s+(?:thanks|apology|condolence)\\b))",
    )
    private val ownedAction = cue(
        "^(?:(?:archive|restore|trash)\\s+(?:my |the |this |that )?(?:note|saved chat|document|library item)s?\\b|" +
            "(?:create|open|edit|save|export|render)\\s+(?:a |an |my |the |this |new ){0,3}(?:halo )?studio (?:project|design)\\b|" +
            "(?:pin|unpin|configure)\\s+(?:a |my |the |this |today |weather ){0,3}widgets?\\b|" +
            "(?:start|end|finish)\\s+(?:a |my |the )?focus (?:session|timer)\\b|" +
            "(?:refresh|reconnect|disconnect)\\s+(?:my |the )?(?:heycyan |smart )?glasses\\b|" +
            "(?:import|download)\\s+(?:(?:my|the|new|selected)\\s+){0,2}(?:photos|videos|files)\\s+from\\s+(?:my |the )?(?:heycyan |smart )?glasses\\b)",
    )
    private val scriptReview = cue("^(?:(?:edit|copy|export) (?:the |this )?script source|review (?:the |this )?script|check (?:the )?script status|cancel (?:the |this )?script review)(?: (?:in|from) (?:this|that|the selected) (?:chat |answer )?turn)?[.!?]?$")
    fun requestedScriptOperation(text: String): String? {
        if (answerFromModel(text)) return null
        val command = commandText(text)
        if (!scriptReview.matches(command)) return explicitToolName(text)?.takeIf { it in setOf("halo_script_review", "halo_script_status", "halo_script_cancel", "halo_script_copy", "halo_script_edit", "halo_script_export") }
        return when {
            command.startsWith("edit", true) -> "halo_script_edit"
            command.startsWith("copy", true) -> "halo_script_copy"
            command.startsWith("export", true) -> "halo_script_export"
            command.startsWith("review", true) -> "halo_script_review"
            command.startsWith("cancel", true) -> "halo_script_cancel"
            else -> "halo_script_status"
        }
    }
    private val answerCardSelection = cue("^(?:(?:check off|uncheck) .{1,160} (?:in|on) (?:the |my |this )?chat checklist|choose .{1,160} (?:in|on) (?:the |my |this )?chat quiz)$")
    private val savedChatRename = cue(
        "^(?:rename\\s+(?:my |the |this |that )?saved (?:chat|conversation)|" +
            "переименуй\\s+(?:(?:мой|этот)\\s+)?сохран[её]нн(?:ый чат|ую беседу)|" +
            "pārdēvē\\s+(?:manu |šo )?saglabāto sarunu|" +
            "zmień nazwę\\s+(?:mojej |tej )?zapisanej rozmowy)\\b",
    )
    fun explicitToolName(text: String): String? {
        if (answerFromModel(text)) return null
        return explicitTool.find(commandText(text))?.groups?.get(1)?.value?.lowercase()
    }

    private val screen = cue("^(?:read this screen and|press|tap|click|scroll|swipe)\\b")
    /** Composite requests with unresolved app goals must not degrade into a single app name. */
    private val appWorkflow = cue(
        "^(?:open|launch|start)\\s+.+?\\s+(?:and\\s+then|then|and)\\s+(?:find|search|look\\s+for|tap|click|press|type|enter|scroll|select|choose|read|show)\\b|" +
            "^(?:find|search|look\\s+for)\\s+.+?\\s+(?:in|inside|within)\\s+.+\\b|" +
            "^search\\s+(?:in|inside)\\s+.+?\\s+for\\s+.+$",
    )
    private val device = cue("^(?:turn (?:on|off) (?:the )?(?:flashlight|torch)|send .+ (?:a )?message)\\b")
    private val flexibleDevice = cue("^(?:set|change|adjust|increase|decrease|lower|raise) (?:my |the )?(?:phone |screen |media )?(?:volume|brightness|ringer)\\b|^(?:turn|switch) (?:on|off) (?:my |the )?(?:wifi|wi-fi|bluetooth)\\b|^reply to (?:the |my )?(?:notification|message)\\b|^dismiss (?:the |all |my )?notifications?\\b|^copy .+ to (?:the )?clipboard\\b")
    // The local intent LLM can be unavailable while a different conversational
    // model is resident. These narrowly anchored multilingual hints preserve
    // common device/app requests without treating explanatory questions as acts.
    private val multilingualExplanation = cue(
        "^(?:как|почему|зачем|что\\s+такое|объясни|расскажи|kā|kāpēc|kas\\s+ir|paskaidro|jak|dlaczego|co\\s+to|wyjaśnij)\\b",
    )
    private val multilingualScreen = cue(
        "^(?:нажми|прокрути|введи|выбери|tap|nospied|ritini|ievadi|izvēlies|kliknij|naciśnij|przewiń|wpisz|wybierz)\\s+\\S+",
    )
    private val multilingualComposite = cue(
        "^(?:открой|запусти|atver|palaid|otwórz|uruchom)\\s+.+?\\s+" +
            "(?:и|затем|un|tad|i|następnie)\\s+" +
            "(?:найди|поищи|нажми|введи|atrodi|meklē|nospied|ievadi|znajdź|wyszukaj|kliknij|wpisz)\\b",
    )
    private val multilingualWorkspace = cue(
        "^(?:найди|поищи|покажи)\\s+(?:мои|мою|в\\s+моих)\\s+(?:заметки|заметку|записи|документы)|" +
            "^(?:atrodi|meklē)\\s+(?:manas|manus|manā)\\s+(?:piezīmes|dokumentus|piezīmēs)|" +
            "^(?:znajdź|wyszukaj)\\s+(?:moje|moich|mój)\\s+(?:notatki|dokumenty|pliki)\\b",
    )
    private val multilingualDevice = cue(
        "^(?:(?:включи|выключи)\\s+(?:фонарик|фонарь|bluetooth|блютуз)|" +
            "(?:поставь|установи)\\s+(?:таймер|будильник)|" +
            "отправь\\s+сообщение|atver\\s+\\S+|otwórz\\s+\\S+|" +
            "(?:ieslēdz|izslēdz)\\s+(?:lukturīti|bluetooth)|" +
            "(?:uzstādi|iestati)\\s+(?:taimeri|modinātāju)|" +
            "nosūti\\s+ziņu|(?:włącz|wyłącz)\\s+(?:latarkę|bluetooth)|" +
            "ustaw\\s+(?:minutnik|budzik)|wyślij\\s+wiadomość)\\b",
    )
    private val searchEngineExplanation = cue("^search engines?\\b")
    fun answerFromModel(text: String): Boolean = modelOnly.containsMatchIn(text.replace('\u2019', '\''))
    fun isExplanation(text: String): Boolean = HaloRequests.match(text) == null && !needsSavedContext(text) &&
        !writeSavedNote.containsMatchIn(commandText(text)) && (explanation.containsMatchIn(text.trim()) ||
        multilingualExplanation.containsMatchIn(text.trim()) ||
        searchEngineExplanation.containsMatchIn(text.trim()))
    fun actionReason(text: String): ToolActionReason? {
        if (answerFromModel(text)) return null
        HaloRequests.match(text)?.let { return it.reason }
        if (isExplanation(text)) return null
        val command = commandText(text)
        return when {
            explicitTool.containsMatchIn(command) -> ToolActionReason.EXPLICIT_TOOL_REQUEST
            sourceLookup.containsMatchIn(command) -> ToolActionReason.SOURCE_LOOKUP
            liveWeb.containsMatchIn(command) -> ToolActionReason.WEB_LOOKUP
            needsSavedContext(command) -> ToolActionReason.WORKSPACE_LOOKUP
            workspaceWrite.containsMatchIn(command) || personalSettingsAction.containsMatchIn(command) ||
                writeSavedNote.containsMatchIn(command) || ownedAction.containsMatchIn(command) ||
                savedChatRename.containsMatchIn(command) || answerCardSelection.matches(command) || scriptReview.matches(command) -> ToolActionReason.ACTION_INTENT
            appWorkflow.containsMatchIn(command) -> ToolActionReason.SCREEN_OPERATION
            workspace.containsMatchIn(command) -> ToolActionReason.WORKSPACE_LOOKUP
            screen.containsMatchIn(command) -> ToolActionReason.SCREEN_OPERATION
            multilingualComposite.containsMatchIn(command) ||
                multilingualScreen.containsMatchIn(command) -> ToolActionReason.SCREEN_OPERATION
            multilingualWorkspace.containsMatchIn(command) -> ToolActionReason.WORKSPACE_LOOKUP
            device.containsMatchIn(command) -> ToolActionReason.ACTION_INTENT
            multilingualDevice.containsMatchIn(command) -> ToolActionReason.ACTION_INTENT
            flexibleDevice.containsMatchIn(command) -> ToolActionReason.ACTION_INTENT
            else -> null
        }
    }
}
