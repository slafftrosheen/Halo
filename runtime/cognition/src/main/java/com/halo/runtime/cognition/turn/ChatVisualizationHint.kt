package com.halo.runtime.cognition.turn

private val chartRequest = Regex(
    """(?iu)(?<![\p{L}\p{N}_])(charts?|graphs?|plots?|interactive calculator|interactive card|visuali[sz]\p{L}*|график\p{L}*|диаграмм\p{L}*|визуализ\p{L}*|grafik\p{L}*|diagramm\p{L}*|vizualiz\p{L}*|wykres\p{L}*|wizualiz\p{L}*)(?![\p{L}\p{N}_])"""
)

private val programIntent = Regex("""(?iu)\b(code|script|write|program|example|compile|implement|function|snippet|напиши|программ\p{L}*|код|пример|uzraksti|kod\p{L}*|napisz|program\p{L}*)\b""")
private val compiledLanguage = Regex("""(?<![\p{L}\p{N}_])(?i:c\+\+|cpp|rust|golang|C|go)(?![\p{L}\p{N}_+])""")
private val scriptRequest = Regex("""(?iu)\b(python|javascript|quickjs|питон|пайтон)\b""")

private val quizRequest = Regex("""(?iu)(?<![\p{L}\p{N}_])(quiz|quick check|викторин\p{L}*|pārbaudi mani|viktorīn\p{L}*|sprawdź mnie)(?![\p{L}\p{N}_])""")
private val listRequest = Regex("""(?iu)(?<![\p{L}\p{N}_])(checklist|чек[- ]?лист|kontrolsarakst\p{L}*|lista kontrolna)(?![\p{L}\p{N}_])""")
private val flipRequest = Regex("""(?iu)(?<![\p{L}\p{N}_])(flash ?cards?|fiszki|fiszka|mācību kartīt\p{L}*|учебную карточку)(?![\p{L}\p{N}_])""")

/** Shared reply format, independent of provider, credentials and native tool support. */
internal fun chatVisualizationHint(request: String): String? {
    val text = request.take(4096)
    if (programIntent.containsMatchIn(text)) {
        val label = when (compiledLanguage.find(text)?.value?.lowercase()) {
            "rust" -> "rust"
            "cpp", "c++" -> "cpp"
            "go", "golang" -> "go"
            "c" -> "c"
            else -> null
        }
        if (label != null && !scriptRequest.containsMatchIn(text)) return "If asked for $label code, supply one complete " +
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
