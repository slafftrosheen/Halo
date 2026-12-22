package com.halo.cognition.language

/** Shared spellings for editable UI drafts, typed requests and final transcripts. */
enum class ChatServiceCommand(val mode: String?, private val en: String, private val ru: String,
    private val lv: String, private val pl: String) {
    WALK("walking", "walking directions to", "пеший маршрут до", "iešanas norādes uz", "trasa piesza do"),
    DRIVE("driving", "driving directions to", "маршрут на машине до", "braukšanas norādes uz", "trasa samochodem do"),
    TRANSIT("transit", "transit directions to", "маршрут общественным транспортом до", "sabiedriskā transporta norādes uz", "trasa komunikacją miejską do"),
    BIKE("bicycling", "cycling directions to", "велосипедный маршрут до", "velobraukšanas norādes uz", "trasa rowerem do"),
    GMAIL(null, "search gmail for", "найди в gmail", "meklē gmail", "szukaj w gmail");

    fun prefix(language: String) = when (language) {
        "ru" -> ru
        "lv" -> lv
        "pl" -> pl
        else -> en
    }

    private val aliases = listOf(en, ru, lv, pl).map { "$it " }
    fun argument(raw: String): String? {
        val prefix = aliases.firstOrNull { raw.startsWith(it, ignoreCase = true) } ?: return null
        return raw.substring(prefix.length).trim()
    }

    fun draft(value: String, language: String): String? {
        val input = value.trim()
        if (input.isEmpty() || input.length > 300 || value.any(Char::isISOControl)) return null
        val command = prefix(language) + " " + input
        val expected = if (mode == null) NativeGoogleMailIntent(query = input) else NativeMapDirectionsIntent(input, mode)
        return command.takeIf { NativeCommandParser.match(it).deterministicIntent == expected }
    }
}

data object NativeImportResultIntent : NativeControlIntent

val NativeDestination.inboxPicker: Boolean get() = when (this) {
    NativeDestination.PHOTO_PICKER, NativeDestination.DOCUMENT_PICKER,
    NativeDestination.DOCUMENTS_PICKER, NativeDestination.CONTENT_PICKER -> true
    else -> false
}

enum class NativeImportStatus(val reply: String) {
    WAITING("Finish choosing a file in Android."),
    SAVED("Import complete. Check your Inbox."),
    CANCELLED("Selection cancelled. No file was imported."),
    FAILED("Import failed. Check your Inbox before trying again."),
    UNKNOWN("The import result is unavailable in this chat.")
}
