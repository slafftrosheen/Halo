package com.halo.runtime.cognition.turn

private val chartRequest = Regex(
    """(?iu)(?<![\p{L}\p{N}_])(charts?|graphs?|plots?|interactive calculator|interactive card|visuali[sz]\p{L}*|график\p{L}*|диаграмм\p{L}*|визуализ\p{L}*|grafik\p{L}*|diagramm\p{L}*|vizualiz\p{L}*|wykres\p{L}*|wizualiz\p{L}*)(?![\p{L}\p{N}_])"""
)

private val programIntent = Regex("""(?iu)\b(code|script|write|program|example|compile|implement|function|snippet|напиши|программ\p{L}*|код|пример|uzraksti|kod\p{L}*|napisz|program\p{L}*)\b""")
private val compiledLanguage = Regex("""(?<![\p{L}\p{N}_])(?i:c\+\+|cpp|rust|golang|C|go)(?![\p{L}\p{N}_+])""")
private val scriptRequest = Regex("""(?iu)\b(python|javascript|quickjs|питон|пайтон)\b""")

private val explicitCode = Regex("""(?iu)\b(code|script|compile|program|function|golang|cpp|код|программ\p{L}*|kod\p{L}*)\b|(?i:\bin (go|c|rust)\b)""")
private val htmlRequest = Regex("""(?iu)\b(html|svg)\b""")
private val deckRequest = Regex("""(?iu)\b(slides?|slide deck|presentation|powerpoint|слайд\p{L}*|презентаци\p{L}*|prezentācij\p{L}*|slaid\p{L}*|slajd\p{L}*|prezentacj\p{L}*)\b""")
private val mapRequest = Regex("""(?iu)\b(maps?|карта|карте|карту|kartē|karti|karte|mapa|mapie|mapę)\b""")

private val quizRequest = Regex("""(?iu)(?<![\p{L}\p{N}_])(quiz|quick check|викторин\p{L}*|pārbaudi mani|viktorīn\p{L}*|sprawdź mnie)(?![\p{L}\p{N}_])""")
private val listRequest = Regex("""(?iu)(?<![\p{L}\p{N}_])(checklist|чек[- ]?лист|kontrolsarakst\p{L}*|lista kontrolna)(?![\p{L}\p{N}_])""")
private val flipRequest = Regex("""(?iu)(?<![\p{L}\p{N}_])(flash ?cards?|fiszki|fiszka|mācību kartīt\p{L}*|учебную карточку)(?![\p{L}\p{N}_])""")

/** Shared reply format, independent of provider, credentials and native tool support. */
internal fun chatVisualizationHint(request: String): String? {
    val text = request.take(4096)
    if (Regex("""(?iu)\b(qr[ -]?(code|код|kods?)?|kod qr)\b""").containsMatchIn(text) &&
        Regex("""(?iu)\b(make|show|generate|create|turn|сделай|создай|покажи|izveido|parādi|utwórz|pokaż)\b""").containsMatchIn(text) &&
        !Regex("""(?iu)\b(library|script|scanner|python|java|kotlin|javascript|rust|function|program|decode)\b""").containsMatchIn(text))
        return "For a requested QR preview, put only the exact requested plaintext or URL (up to 900 UTF-8 bytes) in a closed halo-qr Markdown fence. " +
            "Do not invent a URL or include credentials. Ask if the content is missing. The user can reveal a local QR in chat."
    if (!scriptRequest.containsMatchIn(text) && !explicitCode.containsMatchIn(text)) {
        if (htmlRequest.containsMatchIn(text) && programIntent.containsMatchIn(text))
            return "Use a closed html or svg Markdown fence for the requested static preview. " +
                "Use inline CSS only. Scripts, navigation, external resources and network access are disabled."
        if (Regex("""(?iu)\b(colou?r palette|gradient palette|палитр\p{L}* цветов|krāsu palet\p{L}*|palet\p{L}* kolorów)\b""").containsMatchIn(text))
            return "Use a closed halo-palette Markdown fence with 2 to 12 distinct #RRGGBB colors, one per line. Put the background first and text second for interactive contrast and gradients."
        if (Regex("""(?iu)\b(interactive csv|csv table|таблиц\p{L}* csv|csv tabul\p{L}*|tabel\p{L}* csv)\b""").containsMatchIn(text))
            return "For interactive data, put a rectangular table with a header in a closed csv Markdown fence. Use commas, quote embedded delimiters and escape double quotes by doubling. No formulas. Up to 64 columns, 1000 rows and 16000 characters."
        if (Regex("""(?iu)\b(piano key|piano keyboard|клавиша пианино|klavieru taustiņš|klawisz pianina)\b""").containsMatchIn(text))
            return "For one piano key use a closed halo-piano fence with a single note C2 to B6. Use # for sharps. The keyboard starts muted. Never include a sequence."
        if (Regex("""(?iu)\b(screen colou?r|screen check|цвет экрана|ekrāna krāsa|kolor ekranu)\b""").containsMatchIn(text))
            return "For one requested display color use a closed halo-screen fence with six hexadecimal RGB digits, no hash. User opens the swatch by touch. Do not claim hardware diagnosis."
        if (Regex("""(?iu)\b(periodic table|chemical element|таблица менделеева|periodiskā tabula|układ okresowy)\b""").containsMatchIn(text))
            return "Use a closed halo-element fence with one line containing a single element symbol or atomic number. Ask which element if missing."
        if (Regex("""(?iu)\b(dice odds|dice probability|вероятность суммы|kauliņu varbūtība|szanse na sumę)\b""").containsMatchIn(text))
            return "Use a closed halo-dice fence with one line dice count|sides per die|target sum. Use 1-8 dice and 2-20 sides. Ask for missing numbers."
        if (Regex("""(?iu)\b(reading time|speaking time|время чтения|lasīšanas laiks|czas czytania)\b""").containsMatchIn(text))
            return "Use a closed halo-pace fence with one line words|words per minute when both are given. No playback."
        if (Regex("""(?iu)\b(anniversary|milestone countdown|годовщина|gadadiena|rocznica)\b""").containsMatchIn(text))
            return "Use a closed halo-milestone fence with one line event date|as of date in YYYY-MM-DD format. Ask for missing dates."
        if (Regex("""(?iu)\b(loan calculator|mortgage calculator|loan estimate|loan comparison|кредитный калькулятор|kredīta kalkulators|kalkulator kredytu)\b""").containsMatchIn(text))
            return "Use a closed halo-loan fence with one line principal|ISO currency|annual percent|months|extra per month. Fixed rate, monthly, no fees. Ask for missing values. Use 0 for omitted extra. Use digits and decimal dots, no labels or percent sign."
        if (Regex("""(?iu)\b(split (?:the |a )?bill|bill splitter|раздели сч[её]т|sadali rēķinu|podziel rachunek)\b""").containsMatchIn(text))
            return "Use a closed halo-split fence with one line amount|ISO currency|people|tip percent. Ask for missing values, 0 for omitted tip. Use only digits and decimal dots for numbers. No payment is made."
        if (Regex("""(?iu)\b(date calculator|weekdays between|days between|сколько дней между|dienas starp|ile dni między)\b""").containsMatchIn(text))
            return "For two explicit dates use a closed halo-dates fence with one line YYYY-MM-DD|YYYY-MM-DD|false, or true to include the end date. Do not invent dates."
        if (deckRequest.containsMatchIn(text)) return "For a requested slide deck, use one closed Markdown fence labelled halo-slides. " +
            "Start each slide with # Title then up to 8 short lines using - for bullets. Separate slides with --- alone on a line. " +
            "Use at most 24 slides in the user's language. This renders in chat only."
        if (mapRequest.containsMatchIn(text)) return "For a requested geographic overview use one closed Markdown fence labelled halo-map. " +
            "Write 1 to 16 lines of decimal latitude|longitude|name like 56.95|24.11|Riga. No header. " +
            "Use known coordinates only, ask if unsure. This offline map cannot navigate or read device location."
    }
    if (programIntent.containsMatchIn(text)) {
        val label = when (compiledLanguage.find(text)?.value?.lowercase()) {
            "rust" -> "rust"
            "cpp", "c++" -> "cpp"
            "go", "golang" -> "go"
            "c" -> "c"
            else -> null
        }
        val ambiguous = label in setOf("go", "c") && !explicitCode.containsMatchIn(text) &&
            !Regex("""\b(Go|C)\b""").containsMatchIn(text)
        if (!ambiguous && label != null && !scriptRequest.containsMatchIn(text)) return "If asked for $label code, supply one complete " +
            "single-file example in one closed Markdown fence labelled $label. Use standard input and output. " +
            "Keep build instructions outside the fence. Never claim that the code was compiled or run."
    }
    if (scriptRequest.containsMatchIn(text)) return "For a requested runnable script supply one closed fenced block " +
        "labelled python or javascript, with no other fences. Use Python print or JavaScript console.log. " +
        "The user reviews it before running locally. No network, packages, DOM or host files. Never claim execution. " +
        "For a requested chart, print only CSV, with a header like Day,Sales,Costs and 2–22 rows of a label and 1–3 numbers."
    if (!chartRequest.containsMatchIn(text)) return when {
        quizRequest.containsMatchIn(text) -> "If asked to generate a quiz in chat, finish with ## Quick check: question, then 2–6 lines like - [ ] option. Mark exactly one - [x] answer — reason. Use the user’s language for the content."
        listRequest.containsMatchIn(text) -> "For a checklist requested in chat, use ## Checklist and up to 12 separate - [ ] item lines. This display does not create tasks or prove completion."
        flipRequest.containsMatchIn(text) -> "For requested flashcards use up to 3 ## Flip sections. Each has exactly two plain text lines, the front and then the back. This displays cards in chat only."
        else -> null
    }
    return "When a chart is requested, use a closed Markdown pipe table with a header, " +
        "separator and 2–22 rows of one label and 1–3 numeric columns (units in headers). Do not invent data. " +
        "For an interactive function plot instead use one fenced halo-plot block, for example:\n" +
        "```halo-plot\nfunction plot(x, a) { return a * Math.sin(x); }\n```\n" +
        "Use x and optionally a, b (sliders -5 to 5, initially 1). Only numbers, + - * /, parentheses, " +
        "Math.PI and functions sin/cos/abs/sqrt/log/exp/pow/min/max prefixed with Math. No other code. " +
        "For a calculator with named controls, place comments before the function, one per line:\n" +
        "// x 0 24 Months\n// a 0 500 100 Monthly deposit\n// b 0 1000 0 Starting balance\n// y Total\n" +
        "function plot(x, a, b) { return a * x + b; }\n" +
        "x takes min max label. a and b take min max initial label. Use only declared sliders. " +
        "Describe assumptions in the user's language outside the fence. This is a local preview only."
}
