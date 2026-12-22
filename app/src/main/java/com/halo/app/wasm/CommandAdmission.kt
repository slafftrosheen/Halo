package com.halo.app.wasm

import java.util.UUID

internal enum class CommandLanguage(
    val title: String, val extension: String, val wire: Int,
    val asset: String = "", val bytes: Int = 0, val sha256: String = "",
) {
    PYTHON("Python", "py", 1, "python-3.12.0.wasm", 26267204, "e5dc5a398b07b54ea8fdb503bf68fb583d533f10ec3f930963e02b9505f7a763"),
    JAVASCRIPT("JavaScript", "js", 2, "qjs-wasi.wasm", 1571399, "2c218412cb8b17e46ee91bea7556ec38f5b9b6bd6312fddd3ceeed14aa71eaaa"),
    C("C", "c", 3),
    CPP("C++", "cpp", 4),
    RUST("Rust", "rs", 5),
    GO("Go", "go", 6);

    val bundled: Boolean get() = asset.isNotEmpty()

    companion object {
        fun fromFence(label: String): CommandLanguage? = when (label.lowercase()) {
            "python", "py", "python3" -> PYTHON
            "javascript", "js" -> JAVASCRIPT
            "c" -> C
            "c++", "cpp", "cxx" -> CPP
            "rust", "rs" -> RUST
            "go", "golang" -> GO
            else -> null
        }
    }
}

// Immutable strings: no trimming, normalization, lossy UTF-8, mutable maps or file handles.
internal class CommandDraft(val session: String, val revision: String, val language: CommandLanguage,
                            val source: String, val stdin: String, val project: CodeProject? = null) {
    fun valid() = session.length in 1..256 && revision.length in 1..256 && session.isNotBlank() && revision.isNotBlank() &&
        (project == null || project.language == language && project.files[project.entry] == source) &&
        source.isNotEmpty() && validUtf8(source, 32768) && '\u0000' !in source && validUtf8(stdin, 16384)
    private fun validUtf8(s: String, limit: Int): Boolean = s.length <= limit && try {
        s.encodeToByteArray(throwOnInvalidSequence = true).size <= limit
    } catch (_: java.nio.charset.CharacterCodingException) { false }
    fun matches(other: CommandDraft) = session == other.session && revision == other.revision &&
        language == other.language && source == other.source && stdin == other.stdin &&
        project?.entry == other.project?.entry && project?.files == other.project?.files
}

/** Local authority only. A new review supersedes the last one; nothing is saved or restored. */
internal class CommandAdmission(private val elapsedMillis: () -> Long) {
    private class Review(val id: UUID, val draft: CommandDraft, val at: Long)
    private var pending: Review? = null

    /** Called by the trusted review owner only after explicit confirmation of this exact snapshot. */
    @Synchronized fun confirmed(draft: CommandDraft): UUID? {
        pending = null
        if (!draft.valid()) return null
        return UUID.randomUUID().also { pending = Review(it, draft, elapsedMillis()) }
    }
    @Synchronized fun revoke() { pending = null }
    @Synchronized fun consume(id: UUID, current: CommandDraft): CommandDraft? {
        val review = pending ?: return null
        if (review.id != id) return null
        pending = null
        return review.draft.takeIf { elapsedMillis() - review.at in 0L until 60_000L && it.matches(current) }
    }
}
