package com.halo.app.data.workspace

internal object PreviewFormats {
    private val extensions = ("txt srt vtt md markdown mkd mdown py pyi c cpp cc cxx h hpp hxx rs go kt kts js jsx mjs cjs " +
        "ts tsx java json jsonl ndjson csv tsv css scss less html htm xhtml svg xml yaml yml toml sql sh bash zsh " +
        "log rb swift cs php lua dart scala r groovy gradle properties ini cfg conf diff patch vue svelte tex " +
        "rst ps1 asm proto graphql gql bat dockerfile gitignore editorconfig packages deps mod readme license makefile notice changelog authors").split(' ').toSet()
    fun text(name: String, mime: String = "") = mime.startsWith("text/", true) ||
        mime.substringBefore(';').lowercase() in setOf("application/x-subrip", "application/json", "application/xml", "application/javascript") ||
        name.substringAfterLast('/').substringAfterLast('.').lowercase() in extensions
}
