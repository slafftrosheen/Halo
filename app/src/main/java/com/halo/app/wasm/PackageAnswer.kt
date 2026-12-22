package com.halo.app.wasm

import com.halo.runtime.cognition.conversation.ConversationTurn

/** Parse data only. No shell, flags, arbitrary commands, mixed prose or partial fences. */
internal fun packageAnswer(turn: ConversationTurn): List<PackageSpec>? {
    if (turn.metadata["commitId"].isNullOrBlank() ||
        turn.metadata["providerId"].let { it.isNullOrBlank() || it == "native" } ||
        turn.assistantText.length > 65536) return null
    return runCatching {
        val result = mutableListOf<PackageSpec>()
        var header: String? = null
        val body = mutableListOf<String>()
        for (line in turn.assistantText.lines()) {
            if (line.startsWith("```")) {
                if (header == null) {
                    header = line.drop(3)
                    body.clear()
                } else {
                    require(line == "```")
                    when (header) {
                        "bash", "sh", "shell", "console", "" -> {
                            val commands = body.filter { it.isNotBlank() }.map { PackageSpec.commandPackages(it) }
                            if (commands.any { it != null }) result.addAll(commands.flatMap { requireNotNull(it) })
                        }
                        "json package.json" -> result += PackageSpec.manifest(Registry.NPM, body.joinToString("\n"))
                        "toml Cargo.toml" -> result += PackageSpec.manifest(Registry.CARGO, body.joinToString("\n"))
                        "txt requirements.txt", "text requirements.txt" ->
                            result += PackageSpec.manifest(Registry.PYPI, body.joinToString("\n"))
                    }
                    header = null
                }
            } else if (header != null) body.add(line)
        }
        require(header == null && result.size in 1..10 && result.distinctBy { it.id }.size == result.size)
        result.toList()
    }.getOrNull()
}
