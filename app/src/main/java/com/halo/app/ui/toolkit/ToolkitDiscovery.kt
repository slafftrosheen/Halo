package com.halo.app.ui.toolkit

import java.text.Normalizer
import java.util.Locale

private val toolTasks = mapOf(
    "studio" to ("Draw, edit images, and work with vector shapes" to "svg dxf brush logo layers illustration"),
    "canvases" to ("Arrange ideas on a visual board" to "whiteboard mind map diagram brainstorm"),
    "sheets" to ("Build tables, charts, and totals" to "spreadsheet csv rows columns sum"),
    "file_tools" to ("Write, edit, and organize notes" to "text document markdown pdf files"),
    "scan" to ("Scan documents and extract text from photos" to "ocr receipts paper image text searchable pdf"),
    "record" to ("Record audio and transcribe it" to "voice recorder memo microphone meeting subtitles transcript"),
    "album" to ("Browse and organize photos" to "pictures images gallery"),
    "planner" to ("Schedule events, tasks, and reminders" to "calendar appointment todo deadline"),
    "study" to ("Start a lesson or review flashcards" to "practice quiz revision learn homework"),
    "notebook/memory" to ("Browse saved facts and connections" to "remember knowledge links"),
    "maps" to ("Find places and plan directions" to "location directions route navigation"),
    "study?photoCoach=true" to ("Work through homework from a photo" to "worksheet exercise camera homework math"),
    "calc" to ("Calculate numbers and percentages" to "calculator arithmetic convert conversion units volume speed currency square feet litres liters vienības konvertēt jednostki przelicz калькулятор перевести единицы"),
    "measure" to ("Measure dimensions with the camera" to "ruler length distance height width room floor area perimeter wall outline platība istaba sienas powierzchnia obwód pokój площадь комната периметр"),
    "translate" to ("Translate text, speech, and camera captures" to "language interpreter conversation"),
    "focus" to ("Set a focus timer" to "pomodoro countdown study break"),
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
        val tokens = listOf(name, route, descriptionsIndex, normalizeToolQuery(aliases)).flatMap { it.split(' ') }.filter(String::isNotEmpty)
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

private val toolQueryStopWords = setOf("a", "an", "the", "to", "for", "how", "do", "i", "can", "my", "with", "halo")
private val marks = Regex("\\p{M}+")
private val separators = Regex("[^\\p{L}\\p{N}]+")

private fun normalizeToolQuery(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(marks, "").replace(separators, " ").trim()
