package com.halo.cognition.language

/** Shared by typed commands and final speech. The command must name the editor or the source.
 * Routing never resolves an ordinal, supplies an edit parameter or grants permission. */
internal object EditorRequests {
    private const val ARTICLE = "(?:(?:the|my|a|an|this|these|all|selected|first|second|last) ){0,3}"
    private const val VIDEO = "(?:for|in|of|to|on|from) ${ARTICLE}(?:local )?(?:video|clip|movie)(?: .{1,160})?"
    private const val TRACK = "(?:srt|vtt|webvtt|captions?|subtitles?|subtitle track|caption track)"
    private const val NOTE = "(?:in|of|for|to|into|from) ${ARTICLE}(?:saved )?(?:note|notes|notebook)(?: .{1,160})?"
    private const val STUDIO = "(?:in|on|to|from|into) ${ARTICLE}(?:halo )?studio(?: .{1,160})?"
    private const val CANVAS = "(?:in|on|of|from) ${ARTICLE}(?:halo )?canvas(?: .{1,160})?"

    private val commands = buildList<Pair<Regex, HaloRequest>> {
        fun route(kind: HaloRequest, vararg rules: String) {
            for (pattern in rules) add(Regex(pattern) to kind)
        }
        route(HaloRequest.SHEET_NOTE,
            "(?:copy|save|send|export|turn|put) $ARTICLE(?:range|cells|rows|table|selection)(?: .{1,100})? (?:from|in|of) $ARTICLE(?:sheet|sheets|spreadsheet|csv)(?: .{1,100})? (?:as|to|into|in) $ARTICLE(?:new )?(?:note|notes|notebook)(?: .{1,100})?",
            "(?:copy|save|send|export) $ARTICLE(?:sheet|spreadsheet|sheets|csv) (?:range|cells|rows|selection)(?: .{1,100})? (?:to|into|as) $ARTICLE(?:new )?(?:note|notes|notebook)(?: .{1,100})?",
            "(?:скопируй|перенеси|отправь|сохрани) (?:выделенные |выбранные )?(?:диапазон|ячейки|строки)(?: .{1,90})? из (?:таблицы|sheets|листа)(?: .{1,90})? в (?:новую )?заметк[уи](?: .{1,100})?",
            "(?:kopē|saglabā|nosūti) (?:atlasītās )?(?:šūnas|diapazonu|rindas)(?: .{1,90})? no (?:tabulas|izklājlapas|sheets)(?: .{1,90})? (?:uz |kā )?(?:jaunu |jaunā )?piezīm[ēi](?: .{1,100})?",
            "(?:skopiuj|wyślij|zapisz) (?:wybrane |zaznaczone )?(?:komórki|wiersze|zakres)(?: .{1,90})? z (?:arkusza|sheets)(?: .{1,90})? do (?:nowej )?notatki(?: .{1,100})?")
        route(HaloRequest.NOTE_TABLE_COPY,
            "(?:export|copy|send|save|convert) ${ARTICLE}(?:markdown )?table(?: .{1,80})? $NOTE (?:as|to|into) ${ARTICLE}(?:new )?(?:csv|sheets?|spreadsheet)(?: file)?",
            "(?:export|copy|save) ${ARTICLE}note .{1,100} table (?:as|to|into) (?:csv|sheets)",
            "(?:скопируй|перенеси|экспортируй|сохрани) таблицу из заметки .{1,120} (?:в|как) (?:csv|sheets|таблиц[ыу]|новую таблицу)",
            "(?:kopē|eksportē|saglabā) tabulu no piezīmes .{1,120} (?:uz|kā) (?:csv|sheets|izklājlapu)",
            "(?:skopiuj|wyeksportuj|zapisz) tabelę z notatki .{1,120} (?:do|jako) (?:csv|sheets|arkusz|arkusza)")
        route(HaloRequest.NOTE_STRUCTURE,
            "(?:move|indent|outdent|promote|demote|nest|duplicate|copy|reorder|insert|paste|transpose|sort|align|edit|add|remove|delete|change|update|set) ${ARTICLE}(?:heading|chapter|sections?|tables?(?! of contents)|row|columns?|cells?|markdown table|csv table|tsv table)(?: .{1,180})? $NOTE",
            "(?:удали|перемести|подними|опусти|дублируй|скопируй|добавь|вставь|измени|отсортируй|транспонируй) (?:раздел|главу|заголовок|таблицу|строку|столбец|ячейку)(?: .{1,120})? в заметк[уе](?: .{1,120})?",
            "(?:pārvieto|kopē|dublē|pievieno|ievieto|sakārto|transponē|maini|dzēs) (?:sadaļu|virsrakstu|tabulu|rindu|kolonnu|šūnu)(?: .{1,120})? piezīmē(?: .{1,120})?",
            "(?:przenieś|przesuń|powiel|dodaj|wstaw|sortuj|posortuj|transponuj|zmień|usuń) (?:sekcję|rozdział|nagłówek|tabelę|wiersz|kolumnę|komórkę)(?: .{1,120})? (?:w notatce|do notatki)(?: .{1,120})?")
        route(HaloRequest.VIDEO_INFO,
            "(?:inspect|review|check|preview|show) $ARTICLE$TRACK(?: .{1,150})? $VIDEO",
            "(?:проверь|покажи) субтитры (?:к|для|в) видео(?: .{1,150})?",
            "(?:pārbaudi|parādi) subtitrus video(?: .{1,150})?",
            "(?:sprawdź|pokaż) napisy (?:do filmu|w filmie)(?: .{1,150})?")
        route(HaloRequest.CAPTION_EDIT,
            "(?:shift|edit|save|export|add|split|join|create|adjust|retime) $ARTICLE$TRACK(?: .{1,150})? $VIDEO",
            "(?:сдвинь|добавь|измени|сохрани|раздели|объедини|экспортируй) субтитры(?: .{1,120})? (?:к|из|для|в) видео(?: .{1,150})?",
            "(?:nobīdi|pievieno|rediģē|saglabā|sadali|apvieno|eksportē) subtitrus(?: .{1,120})? video(?: .{1,150})?",
            "(?:przesuń|dodaj|edytuj|zapisz|podziel|połącz|eksportuj) napisy(?: .{1,120})? (?:do filmu|z filmu|w filmie)(?: .{1,150})?")
        route(HaloRequest.STUDIO_IMPORT,
            "(?:import|open) ${ARTICLE}(?:(?:psd|ora|halo|apng|openraster|photoshop)(?: .{1,100})?|.{1,100}[.](?:psd|ora|halo|apng)) $STUDIO",
            "(?:импортируй|открой) (?:psd|ora|halo|apng|openraster)(?: .{1,100})? (?:в студии|в студию)(?: .{1,120})?",
            "(?:importē|atver) (?:psd|ora|halo|apng|openraster)(?: .{1,100})? studijā(?: .{1,120})?",
            "(?:importuj|otwórz) (?:psd|ora|halo|apng|openraster)(?: .{1,100})? (?:w|do) studio(?: .{1,120})?")
        route(HaloRequest.STUDIO_EDIT,
            "(?:add|duplicate|hold|move|copy|insert) ${ARTICLE}(?:new |empty |blank |selected |current )?frame(?: .{1,100})? $STUDIO",
            "(?:добавь|вставь|дублируй|продли|перемести) (?:новый |пустой |текущий )?кадр(?: .{1,100})? в студии(?: .{1,120})?",
            "(?:pievieno|ievieto|dublē|pagarini) (?:jaunu |tukšu |pašreizējo )?kadru(?: .{1,100})? studijā(?: .{1,120})?",
            "(?:dodaj|wstaw|powiel|wydłuż) (?:nową |pustą |bieżącą )?klatkę(?: .{1,100})? w studio(?: .{1,120})?",
            "(?:group|ungroup|hide|lock|unlock|reorder|clip|unclip|distort|animate|set|stop|start|remove|adjust|apply|reset|enable|disable|export|save|move) .{1,150} $STUDIO",
            "(?:export|save) ${ARTICLE}studio (?:design|project|animation) .{1,150} (?:as|to) (?:apng|psd|openraster|ora|png|pdf|svg|dxf|jpeg|halo)",
            "(?:сгруппируй|разгруппируй|скрой|заблокируй|привяжи|включи|выключи|настрой|измени|экспортируй) .{1,160} (?:в студии|из студии)(?: .{1,120})?",
            "(?:grupē|atgrupē|paslēp|bloķē|ieslēdz|izslēdz|pielāgo|iestati|eksportē) .{1,160} (?:studijā|no studijas)(?: .{1,120})?",
            "(?:grupuj|zgrupuj|rozgrupuj|ukryj|zablokuj|włącz|wyłącz|ustaw|dopasuj|eksportuj) .{1,160} (?:w|ze?) studio(?: .{1,120})?")
        route(HaloRequest.CANVAS_PDF_CARD,
            "(?:show|display|pin|set|use) $ARTICLE(?:pdf )?page .{1,40} (?:on|in|for|as) $ARTICLE(?:halo )?canvas (?:pdf )?(?:card|cover|preview)(?: .{1,120})?",
            "(?:show|display|pin|set) $ARTICLE(?:pdf )?page .{1,40} (?:on|for) $ARTICLE(?:pdf )?card $CANVAS",
            "(?:покажи|закрепи|установи) (?:на карточке )?страницу .{1,60} (?:на карточке |для карточки )?(?:на )?(?:холсте|холста|canvas)(?: .{1,120})?",
            "(?:rādi|parādi|piespraud) (?:pdf )?.{1,30} (?:lappusi|lapu) (?:uz )?(?:tāfeles|canvas) (?:pdf )?kartītē(?: .{1,120})?",
            "(?:pokaż|wyświetl|przypnij) stronę .{1,50} na karcie (?:pdf )?(?:na )?(?:tablicy|płótnie|canvas)(?: .{1,120})?")
        route(HaloRequest.CANVAS_PRINT,
            "(?:prepare|export|preview|make|save|keep|print) ${ARTICLE}(?:reviewed |selected )?canvas (?:pdf|print set|frames?|pages?)(?: .{1,160})?",
            "(?:print|export|save|preview) (?:.{1,120} )?(?:frames?|pages?) $CANVAS (?:to|as|in) (?:a )?pdf",
            "(?:сохрани|подготовь|экспортируй) (?:рамки|страницы|pdf) (?:с |на |из )?(?:холста|холсте|canvas)(?: .{1,120})?",
            "(?:saglabā|sagatavo|eksportē) (?:rāmjus|lapas|pdf) (?:no )?tāfeles(?: .{1,120})?",
            "(?:zapisz|przygotuj|eksportuj) (?:ramki|strony|pdf) (?:z )?(?:tablicy|płótna)(?: .{1,120})?")
        route(HaloRequest.CANVAS_EDIT,
            "(?:duplicate|copy|move|rename|reorder|reverse|relabel|edit|connect) ${ARTICLE}(?:frames?|pages?|links?|arrows?|connections?|connectors?|cards?)(?: .{1,150})? $CANVAS",
            "(?:duplicate|copy|reorder|rename|reverse|relabel) ${ARTICLE}canvas (?:frames?|pages?|arrows?|connections?)(?: .{1,150})?",
            "(?:дублируй|переименуй|скопируй|разверни|перемести) (?:рамку|страницу|связь|стрелку)(?: .{1,120})? на (?:холсте|доске)(?: .{1,120})?",
            "(?:dublē|pārdēvē|kopē|apvērs|pārvieto) (?:rāmi|lapu|saiti|bultiņu)(?: .{1,120})? uz tāfeles(?: .{1,120})?",
            "(?:powiel|zmień nazwę|skopiuj|odwróć|przesuń) (?:ramkę|ramki|stronę|strony|połączenie|strzałkę)(?: .{1,120})? na (?:tablicy|płótnie)(?: .{1,120})?")
    }
    fun match(text: String): HaloRequest? = if (text.length !in 3..480) null
        else commands.firstOrNull { (pattern, _) -> pattern.matches(text) }?.second
}
