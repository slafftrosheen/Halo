package com.halo.cognition.language

/** Editor selection only. No source, stdin or execution permission. */
data class NativeCodeStarterIntent(val language: StarterLanguage, val project: Boolean = false,
    val library: Boolean = false) : NativeControlIntent

data class NativeProjectReviewIntent(val view: String, val request: String? = null) : NativeControlIntent

enum class StarterLanguage(val wire: String, val title: String, vararg val spoken: String) {
    PYTHON("py", "Python", "питон", "пайтон"),
    JAVASCRIPT("js", "JavaScript", "java script", "джаваскрипт"),
    C("c", "C", "си"),
    CPP("cpp", "C++", "c plus plus", "си плюс плюс"),
    RUST("rs", "Rust", "раст"),
    GO("go", "Go", "golang", "го");

    fun draft(locale: String) = when (locale) {
        "ru" -> "Открой редактор $title"
        "lv" -> "Atver $title redaktoru"
        "pl" -> "Otwórz edytor $title"
        else -> "Open $title editor"
    }

    companion object {
        private val phrases by lazy {
            buildMap {
                for (language in StarterLanguage.entries) for (word in language.spoken.toList() + language.title) {
                    for (form in listOf("open $word editor", "start a $word script", "start $word script",
                        "открой редактор $word", "atver $word redaktoru", "otwórz edytor $word"))
                        put(form.lowercase(), NativeCodeStarterIntent(language))
                    for (form in listOf("new $word project", "create $word project", "create a $word project",
                        "start a $word project", "создай проект $word", "новый проект $word",
                        "izveido $word projektu", "utwórz projekt $word"))
                        put(form.lowercase(), NativeCodeStarterIntent(language, project = true))
                    for (form in listOf("create a $word project with dependencies", "new $word library project",
                        "создай проект $word с зависимостями", "izveido $word projektu ar atkarībām",
                        "utwórz projekt $word z zależnościami"))
                        put(form.lowercase(), NativeCodeStarterIntent(language, project = true, library = true))
                }
            }
        }
        internal fun parse(command: String): NativeControlIntent? = when (command) {
            "review project changes", "show git status", "review git changes", "покажи изменения проекта",
            "покажи статус гит", "rādi projekta izmaiņas", "pokaż zmiany projektu" -> NativeProjectReviewIntent("changes")
            "review project dependencies", "show project libraries", "покажи зависимости проекта",
            "rādi projekta atkarības", "pokaż zależności projektu" -> NativeProjectReviewIntent("libraries")
            "verify project dependencies", "check installed packages", "check my libraries",
            "проверь зависимости проекта", "pārbaudi projekta atkarības", "sprawdź zależności projektu" ->
                NativeProjectReviewIntent("source pins")
            "download project dependencies", "install project dependencies", "fetch project libraries",
            "скачай зависимости проекта", "установи зависимости проекта", "lejupielādē projekta atkarības",
            "pobierz zależności projektu" -> NativeProjectReviewIntent("downloads")
            else -> phrases[command] ?: packageRequest(command)
        }

        private fun packageRequest(command: String): NativeProjectReviewIntent? {
            val prefix = listOf("add ", "install ", "download ", "добавь ", "установи ", "pievieno ", "dodaj ")
                .firstOrNull { command.startsWith(it) }
            val raw = (if (prefix == null) command else command.removePrefix(prefix))
                .replace(Regex("^n p m "), "npm ").replace(Regex("^py pi "), "pypi ")
            val registry = when (raw.substringBefore(' ')) {
                "npm" -> "npm install"
                "pypi", "pip" -> "pip install"
                "cargo" -> "cargo add"
                else -> return null
            }
            if (prefix == null && !raw.startsWith("$registry ")) return null
            val request = (if (prefix == null) raw.removePrefix("$registry ") else raw.substringAfter(' '))
                .removePrefix("package ").replace(" dash ", "-").replace(" underscore ", "_")
                .replace(Regex(" (?:version|версия|версии|versija|wersja) "), "@").replace("==", "@")
            val split = request.lastIndexOf('@')
            val name = if (split > 0) request.take(split) else request
            if (name.length > 72 || !name.matches(Regex("""(@[a-z][a-z0-9_-]{0,62}/)?[a-z][a-z0-9_-]{0,62}"""))) return null
            if (name.startsWith('@') && registry != "npm install") return null
            val version = if (split > 0) {
                val numbers = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine")
                val parts = request.substring(split + 1).replace(" dot ", ".").split('.')
                if (parts.size !in 1..4 || registry != "pip install" && parts.size != 3) return null
                val normalized = parts.map { part ->
                    if (part.matches(Regex("[0-9]{1,8}"))) part
                    else numbers.indexOf(part).takeIf { it >= 0 }?.toString() ?: return null
                }
                "@" + normalized.joinToString(".")
            } else ""
            val commandLine = "$registry $name$version"
            return if (commandLine.length <= 100) NativeProjectReviewIntent("downloads", commandLine) else null
        }
    }
}
