package com.halo.app.wasm

import com.halo.runtime.cognition.conversation.ConversationTurn

/** Only complete, explicitly named blocks from one committed answer form a project. */
internal fun projectAnswer(turn: ConversationTurn): CodeProject? {
    if (turn.metadata["commitId"].isNullOrBlank() ||
        turn.metadata["providerId"].let { it.isNullOrBlank() || it == "native" } ||
        turn.assistantText.length > 65536) return null
    val files = linkedMapOf<String, String>()
    var language: CommandLanguage? = null
    var path: String? = null
    val body = StringBuilder()
    for (line in turn.assistantText.lineSequence()) {
        if ("```" in line || "~~~" in line) {
            if (path == null) {
                if (!line.startsWith("```") || files.size >= 16) return null
                val parts = line.drop(3).split(' ')
                val raw = parts.last()
                val name = raw.removePrefix("vendor/")
                if (parts.size != 2 || name in files) return null
                val lang = CommandLanguage.fromFence(parts.first()) ?: return null
                if (language != null && language != lang) return null
                if (raw != name) {
                    if (!CodeProject.libraryFile(lang, name)) return null
                } else if (!CodeProject.accepts(lang, name)) return null
                language = lang
                path = name
                body.clear()
            } else {
                if (line != "```") return null
                files[path] = body.toString()
                path = null
            }
        } else if (path != null) body.appendLine(line)
    }
    val lang = language ?: return null
    if (files.size < 2 || path != null) return null
    return runCatching { CodeProject(lang, "main." + lang.extension, files) }.getOrNull()
}
