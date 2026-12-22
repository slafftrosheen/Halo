package com.halo.cognition.language

/** Editor selection only. No source, stdin or execution permission. */
data class NativeCodeStarterIntent(val language: StarterLanguage, val project: Boolean = false,
    val library: Boolean = false) : NativeControlIntent

data class NativeProjectReviewIntent(val view: String) : NativeControlIntent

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
            else -> phrases[command]
        }
    }
}
