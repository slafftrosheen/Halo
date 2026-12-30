package com.halo.app.ui.toolkit

/** Rebuild the exact whitespace and list structure around translated runs. No silent line cap. */
internal class TranslationLayout private constructor(private val chunks: List<Chunk>) {
    private data class Chunk(val text: String, val literal: Boolean)
    val terms: List<String> = chunks.filterNot { it.literal }.map { it.text }.distinct()
    fun render(results: Map<String, String>): String = buildString {
        for ((text, literal) in chunks) {
            if (literal) append(text)
            else {
                val line = results.getValue(text).trim()
                require(line.isNotEmpty() && line.none { it in "\r\n\t" })
                append(line)
            }
        }
        require(length <= 16000)
    }

    companion object {
        private val structure = Regex("""(?:#{1,6}|[-*+•]|[0-9]{1,4}[.)]|>)(?: +(?:\[[ xX]] +)?)""")
        private val separator = Regex("""\r\n|[\t\r\n]""")
        fun parse(source: String): TranslationLayout {
            require(translationInputReady(source))
            val chunks = mutableListOf<Chunk>()
            var fence: String? = null
            fun literal(text: String) { if (text.isNotEmpty()) chunks += Chunk(text, true) }
            fun cell(text: String) {
                val trimmed = text.trim()
                val marker = when {
                    trimmed.startsWith("```") -> "```"
                    trimmed.startsWith("~~~") -> "~~~"
                    else -> null
                }
                if (marker != null) {
                    if (marker == fence) fence = null else if (fence == null) fence = marker
                    literal(text)
                    return
                }
                if (fence != null || trimmed.isEmpty() || trimmed.none(Char::isLetter) ||
                    trimmed.startsWith("https://") && trimmed.none(Char::isWhitespace)) {
                    literal(text)
                    return
                }
                val indent = text.indexOf(trimmed)
                val lead = structure.matchAt(trimmed, 0)?.value.orEmpty()
                literal(text.take(indent) + lead)
                val body = trimmed.drop(lead.length)
                if (body.isNotEmpty()) chunks += Chunk(body, false)
                literal(text.drop(indent + trimmed.length))
            }
            var last = 0
            separator.findAll(source).forEach {
                cell(source.substring(last, it.range.first))
                literal(it.value)
                last = it.range.last + 1
            }
            cell(source.substring(last))
            return TranslationLayout(chunks).also { require(it.terms.size <= 120) }
        }
    }
}

internal suspend fun translateLayout(source: String, from: String, to: String, phrases: List<TranslationTurn>,
                                     verify: () -> Unit): String {
    verify()
    val plan = TranslationLayout.parse(source)
    if (from == to) return source
    val known = plan.terms.mapNotNull { term -> phrases.phraseTranslation(term)?.let { term to it } }.toMap().toMutableMap()
    for (group in plan.terms.filterNot(known::containsKey).chunked(36)) {
        verify()
        val rows = translateScanLines(group.mapIndexed { i, text -> HaloScanLine(text, null, i) }, from, to, download = false)
        check(rows.size == group.size)
        group.forEachIndexed { index, text ->
            val translated = rows[index].text.replace(Regex("""[\t\r\n]+"""), " ").trim()
            check(translated.isNotBlank())
            known[text] = translated
        }
        verify()
    }
    return plan.render(known)
}

internal fun vocabularyPairs(from: String, to: String, turns: List<TranslationTurn>): List<TranslationTurn> =
    turns.mapNotNull { turn ->
        val pair = when (turn.language) {
            from -> TranslationTurn(turn.translated.trim(), turn.original.trim(), to, false)
            to -> TranslationTurn(turn.original.trim(), turn.translated.trim(), to, false)
            else -> null
        }
        pair?.takeIf { it.original.length in 1..600 && it.translated.length in 1..2000 }
    }.distinct().take(24)
