package com.halo.cognition.language

/** An explicit personal fact is distinct from a scheduled reminder, a note or an inferred preference. */
object PersonalRecallLanguage {
    /** Keep only a precisely named result from the immediately preceding verified calculation. */
    fun resultDestination(text: String): HaloRequest? {
        if (text.length !in 8..90 || text.any(Char::isISOControl)) return null
        return when (ConversationSemantics.commandText(text).lowercase()) {
            "remember this result", "remember that result", "save this result to memory",
            "remember this calculation", "запомни этот результат", "atceries šo rezultātu",
            "zapamiętaj ten wynik" -> HaloRequest.REMEMBER
            "save this result to notebook", "save this result as a note", "save this calculation as a note",
            "сохрани этот результат в блокнот", "saglabā šo rezultātu piezīmēs",
            "zapisz ten wynik w notatniku" -> HaloRequest.NEW_NOTE
            else -> null
        }
    }

    private val save = Regex("""(?:please |can you |could you )?(?:remember that |remember this fact: *|save (?:this )?to (?:my )?memory: *|запомни,? что |atceries,? ka |zapamiętaj,? że )(.{2,320})""", RegexOption.IGNORE_CASE)
    private val compound = Regex("""\b(?:then|and (?:send|post|call|read|delete|share|open|set|save|create|remind|remember|forget|email))\b|[;\r\n]""", RegexOption.IGNORE_CASE)
    private val personal = Regex("""(?:what (?:do you remember|did i tell you(?: to remember)?) about |do you remember anything about |(?:find|search|check|show|list)(?: me)? (?:my |your )?(?:saved |personal )?memories (?:of|about|for|containing) |(?:find|look up|search for) (.{1,120}) in (?:my |your )?(?:saved |personal )?memor(?:y|ies)|что ты помнишь о |ko tu atceries par |co pamiętasz o )(.{0,120})""")
    private val across = Regex("""(?:(?:find|look up|search for) (.{1,120}) (?:across|in|through) (?:all )?(?:my |the )?(?:halo |saved )?(?:tools|instruments|apps|library|workspace|saved work)|(?:search|check|look through) (?:across )?(?:all )?(?:my |the )?(?:halo )?(?:tools|instruments|apps|saved work|workspace|library) for (.{1,120})|(?:what (?:did i save|have i saved|did i keep) (?:about|for|on)|where did i save|find saved work about|meklē visos rīkos|szukaj we wszystkich narzędziach|найди во всех инструментах) (.{1,120}))""")

    fun fact(text: String): String? {
        if (resultDestination(text) != null) return null
        if (text.length !in 8..372 || text.any { it.isISOControl() || it in '\u2028'..'\u202E' || it in '\u2066'..'\u2069' } ||
            text.trimEnd().endsWith('?') || compound.containsMatchIn(text) || ConversationSemantics.answerFromModel(text)) return null
        return save.matchEntire(text.trim())?.groupValues?.get(1)?.trim()?.takeIf { it.length >= 2 }
    }

    private val recall = Regex("""(?:(?:search|check|look through) (?:my |your )?(?:saved )?memory for |what (?:have i told you|did i tell you|have you saved in memory) about |do i have any (?:saved )?memories (?:of|about) |recall (?:my )?(?:saved )?memories (?:about|of) )(.{1,100})""")

    internal fun read(command: String): HaloLocalRead? {
        if (compound.containsMatchIn(command)) return null
        if (command in setOf("show my memories", "list my memories", "list my saved memories", "show my saved memories",
                "show my recent memories", "show my personal memories")) return HaloLocalRead(HaloRequest.MEMORIES)
        recall.matchEntire(command)?.let { return HaloLocalRead(HaloRequest.MEMORIES, topic = it.groupValues[1].trim()) }
        personal.matchEntire(command)?.let { match ->
            val (_, before, after) = match.groupValues
            if (before.isNotEmpty() && after.isNotEmpty()) return null
            val topic = (before + after).trim()
            if (topic.isNotEmpty()) return HaloLocalRead(HaloRequest.MEMORIES, topic = topic)
        }
        val fields = across.matchEntire(command)?.groupValues ?: return null
        val topic = fields.drop(1).firstOrNull { it.isNotBlank() }?.trim() ?: return null
        return HaloLocalRead(HaloRequest.LIBRARY, topic = topic)
    }
}
