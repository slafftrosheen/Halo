package com.halo.app.wasm

/** A local comparison against the project's source lock. It does not certify trust or registry provenance. */
internal class PinReview(val expected: Map<String, String>, val current: Map<String, String>) {
    val paths = (expected.keys + current.keys).sorted()
    val missing = expected.keys - current.keys
    val extra = current.keys - expected.keys
    val changed = current.keys.intersect(expected.keys).filter { current[it] != expected[it] }
    val matching = paths.size - missing.size - extra.size - changed.size
    fun receipt() = if (paths.isEmpty()) "No local library sources or pins found."
        else "Source pins checked locally. $matching matched, ${changed.size} changed, ${missing.size} missing, ${extra.size} unpinned. No files changed."

    companion object {
        fun parse(text: String): Map<String, String> {
            val result = linkedMapOf<String, String>()
            for (row in text.lineSequence().filter { it.isNotBlank() }) {
                val path = row.substringAfter("  vendor/", "")
                require(CommandLanguage.entries.any { CodeProject.libraryFile(it, path) })
                val hash = row.substringBefore("  ")
                require(hash.matches(Regex("[a-f0-9]{64}")) && result.put(path, hash) == null)
            }
            require(result.size <= 15)
            return result
        }
    }
}

internal fun ProjectStore.verifyPins(folder: ProjectStore.Folder): PinReview = synchronized(this) {
    val previous = if (java.io.File(folder.directory, "halo.deps").exists()) open(folder, "halo.deps").text else ""
    val hasSources = files(folder).any { path ->
        path.startsWith("vendor/") && CommandLanguage.entries.any { CodeProject.libraryFile(it, path.removePrefix("vendor/")) }
    }
    PinReview(PinReview.parse(previous), if (hasSources) PinReview.parse(previewPins(folder).after) else emptyMap())
}
