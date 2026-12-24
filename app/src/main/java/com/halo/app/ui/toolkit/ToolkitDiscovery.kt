package com.halo.app.ui.toolkit

import java.text.Normalizer
import java.util.Locale

private val toolTasks = mapOf(
    "studio" to ("Draw, edit images, and work with vector shapes" to "svg dxf brush logo layers illustration"),
    "canvases" to ("Arrange ideas on a visual board" to "whiteboard mind map diagram brainstorm"),
    "sheets" to ("Build tables, charts, and totals" to "spreadsheet csv rows columns sum average formula cell budget expenses receipts ledger spending purchases бухгалтерия расходы izdevumi wydatki tabula vidējais tabela średnia таблица среднее"),
    "file_tools" to ("Write, edit, and organize notes" to "text document markdown pdf files cloud folder transfer zip compare"),
    "scan" to ("Scan documents and extract text from photos" to "ocr qr barcode barcodes code codes ean upc kod kods svītrkods штрихкод код сканер skaner kreskowy receipts paper image text searchable pdf copy digitize skenēt skanēt skanuj сканировать"),
    "record" to ("Record audio and transcribe it" to "voice recorder memo microphone meeting subtitles transcript edit captions range ierakstīt sapulci nagraj spotkanie записать встречу"),
    "album" to ("Browse and organize photos" to "pictures images gallery slideshow make story reorder arrange photo video stāsts pokaz historia история слайд"),
    "planner" to ("Schedule events, tasks, and reminders" to "calendar appointment todo check in habits habit belongings items tracker привычки вещи ieradumi lietas nawyki rzeczy deadline create make set add remind me atgādinājums przypomnienie напоминание"),
    "study" to ("Start a lesson or review flashcards" to "practice quiz revision learn homework"),
    "notebook/memory" to ("Browse saved facts and connections" to "remember knowledge links"),
    "maps" to ("Find places and plan directions" to "location directions route navigation distance stop coordinates miles km pietura attālums przystanek odległość остановка расстояние"),
    "study?photoCoach=true" to ("Work through homework from a photo" to "worksheet exercise camera homework math"),
    "calc" to ("Calculate numbers and percentages" to
        "calculator arithmetic convert conversion units volume speed currency square feet litres liters " +
        "energy pressure storage bytes kwh kj kcal bar psi mb mib gb gib tb tib " +
        "vienības konvertēt enerģija spiediens atmiņa jednostki przelicz energia ciśnienie pamięć " +
        "калькулятор перевести единицы энергия давление память"),
    "measure" to ("Measure dimensions with the camera" to "ruler length distance height width room floor area perimeter wall outline platība istaba sienas powierzchnia obwód pokój площадь комната периметр"),
    "translate" to ("Translate text, speech, and camera captures" to "language interpreter conversation quick phrases phrasebook offline travel frāzes tulkot zwroty rozmówki фразы разговорник"),
    "focus" to ("Set a focus timer" to "pomodoro countdown study work break session preset pārtraukums przerwa перерыв"),
    "winddown" to ("Wind down with a sleep timer" to
        "bedtime relax sleep sounds night rest miegs nakts skaņas aizmigt sen zasypianie dźwięki ночь сон уснуть звуки сна"),
    "merchant_checkout" to ("Review a checkout request" to "purchase merchant"),
)

internal fun toolkitTaskDescription(tool: ToolkitTool): String = toolTasks[tool.route]?.first.orEmpty()

internal fun searchToolkit(
    tools: List<ToolkitTool>,
    query: String,
    names: Map<ToolkitTool, String>,
    descriptions: Map<ToolkitTool, String>,
): List<ToolkitTool> {
    val phrase = normalizeToolQuery(query)
    if (phrase.isBlank()) return if (query.isBlank()) tools else emptyList()
    val originalWords = phrase.split(' ')
    val words = originalWords.filterNot { it in toolQueryStopWords }.ifEmpty { originalWords }
    val task = words.joinToString(" ")
    return tools.mapNotNull { tool ->
        val name = normalizeToolQuery(names.getValue(tool)).removePrefix("halo ")
        val route = normalizeToolQuery(tool.route)
        val (english, aliases) = toolTasks[tool.route] ?: ("" to "")
        val descriptionsIndex = normalizeToolQuery("$english ${descriptions[tool].orEmpty()}")
        val spoken = com.halo.cognition.language.NativeHaloScreenDestination.entries.firstOrNull {
            it.wireId == tool.route || tool.route == "planner" && it.wireId == "screen/organizer"
        }?.phrases?.joinToString(" ").orEmpty()
        val tokens = listOf(name, route, descriptionsIndex, normalizeToolQuery("$aliases $spoken")).flatMap { it.split(' ') }.filter(String::isNotEmpty)
        val rank = when {
            name == task || route == task -> 0
            name.startsWith(task) -> 1
            " $descriptionsIndex ".contains(" $task ") -> 2
            words.all { word -> tokens.any { it.startsWith(word) } } -> 3
            else -> return@mapNotNull null
        }
        tool to rank
    }.sortedBy { it.second }.map { it.first }
}

// Offer a spelling hint only when normal matching has failed. Keep it separate
// from routing so that a near match never silently opens a different tool.
internal fun similarToolNames(
    available: List<ToolkitTool>, query: String, names: Map<ToolkitTool, String>,
): List<ToolkitTool> {
    val term = normalizeToolQuery(query).removePrefix("halo ")
    if (term.length !in 4..80) return emptyList()
    return available.filter { tool ->
        val name = normalizeToolQuery(names.getValue(tool)).removePrefix("halo ")
        val first = term.commonPrefixWith(name).length
        when (term.length - name.length) {
            1 -> term.removeRange(first, first + 1) == name
            -1 -> name.removeRange(first, first + 1) == term
            0 -> first < term.length && (
                term.substring(first + 1) == name.substring(first + 1) ||
                    (first + 1 < term.length && term[first] == name[first + 1] && name[first] == term[first + 1] &&
                        term.substring(first + 2) == name.substring(first + 2)))
            else -> false
        }
    }.take(3)
}

private val toolQueryStopWords = setOf("a", "an", "the", "to", "for", "how", "do", "i", "can", "my", "with", "halo")
private val marks = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}]+")

internal fun normalizeToolQuery(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace('ł', 'l').replace(marks, "").replace(separators, " ").trim()
