package com.halo.cognition.language

/** Closed semantic destinations. Android action/component strings never cross this boundary. */
enum class NativeDestination(val wireId: String, aliases: List<String>, private val drafts: Map<String, String> = emptyMap()) {
    CAMERA("camera", listOf("open camera", "open photo camera", "atver kameru", "открой камеру")),
    VIDEO_CAMERA("video_camera", listOf("open video camera", "atver video kameru", "открой видеокамеру")),
    GALLERY("gallery", emptyList(), mapOf(
        "en" to "open gallery", "lv" to "atver galeriju", "ru" to "открой галерею", "pl" to "otwórz galerię")),
    BROWSER("browser", emptyList(), mapOf(
        "en" to "open browser", "lv" to "atver pārlūku", "ru" to "открой браузер", "pl" to "otwórz przeglądarkę")),
    MUSIC("music", emptyList(), mapOf(
        "en" to "open music app", "lv" to "atver mūzikas lietotni", "ru" to "открой музыкальное приложение", "pl" to "otwórz aplikację muzyczną")),
    REMINDERS("reminders", listOf("open reminder app", "atver atgādinājumu lietotni", "открой приложение напоминаний"), mapOf(
        "en" to "open google tasks", "lv" to "atver google tasks", "ru" to "открой google tasks", "pl" to "otwórz google tasks")),
    CALL_LOG("call_log", listOf("open call log", "show call history", "atver zvanu žurnālu", "parādi zvanu vēsturi", "открой журнал звонков", "покажи историю звонков")),
    CONTACT_PICKER("contact_picker", listOf("pick a contact", "choose a contact", "izvēlies kontaktu", "выбери контакт")),
    DOCUMENT_PICKER("document_picker", listOf("import a document"), mapOf(
        "en" to "pick a document", "lv" to "izvēlies dokumentu", "ru" to "выбери документ", "pl" to "wybierz dokument")),
    DOCUMENTS_PICKER("documents_picker", emptyList(), mapOf(
        "en" to "pick multiple documents", "lv" to "izvēlies vairākus dokumentus",
        "ru" to "выбери несколько документов", "pl" to "wybierz kilka dokumentów")),
    CONTENT_PICKER("content_picker", listOf("import a file", "importē failu", "импортируй файл")),
    FOLDER_PICKER("folder_picker", listOf("pick a folder", "choose a folder", "izvēlies mapi", "выбери папку")),
    PHOTO_PICKER("photo_picker", listOf("choose a photo"), mapOf(
        "en" to "pick a photo", "lv" to "izvēlies foto", "ru" to "выбери фото", "pl" to "wybierz zdjęcie")),
    PHOTO_CAPTURE("photo_capture", listOf("take a photo", "uzņem foto", "сделай фото", "сделай снимок", "zrób zdjęcie")),
    VIDEO_CAPTURE("video_capture", listOf("record a video", "ieraksti video", "запиши видео")),
    SOUND_RECORDING("sound_recording", listOf("record audio"), mapOf(
        "en" to "open sound recorder", "lv" to "ieraksti audio", "ru" to "запиши аудио", "pl" to "otwórz dyktafon")),
    BLUETOOTH_ENABLE("bluetooth_enable", listOf("enable bluetooth", "ieslēdz bluetooth", "включи bluetooth")),
    BLUETOOTH_DISABLE("bluetooth_disable", listOf("disable bluetooth", "turn off bluetooth", "izslēdz bluetooth", "выключи bluetooth")),
    DND_ON("dnd_on", listOf("enable do not disturb", "enable halo do not disturb", "ieslēdz netraucēšanas režīmu", "включи режим не беспокоить")),
    DND_OFF("dnd_off", listOf("disable halo do not disturb", "disable do not disturb", "izslēdz halo netraucēšanas režīmu", "izslēdz netraucēšanas režīmu", "выключи режим не беспокоить halo", "выключи режим не беспокоить")),
    HAPTIC("haptic", listOf("vibrate once", "vibrē vienreiz", "вибрируй один раз")),
    DOCUMENT_SCAN("document_scan", emptyList(), mapOf(
        "en" to "scan a document to pdf", "lv" to "skenē dokumentu pdf formātā", "ru" to "сканируй документ в pdf", "pl" to "zeskanuj dokument do pdf")),
    WIFI_ADD_NETWORK("wifi_add_network", listOf("add a wifi network", "pievieno wifi tīklu", "добавь сеть wifi"));

    val phrases: List<String> = drafts.values + aliases
    fun draftPhrase(language: String): String? = drafts[language] ?: drafts["en"]

    companion object {
        fun fromWire(value: String): NativeDestination? = entries.firstOrNull { it.wireId == value }
        fun parse(command: String): NativeDestination? = entries.firstOrNull { command in it.phrases }
    }
}

data class NativeDestinationIntent(val destination: NativeDestination) : NativeControlIntent

/** Read the latest phone camera result belonging to the current conversation. */
data object NativePhotoResultIntent : NativeControlIntent

enum class NativePhotoStatus(val reply: String) {
    WAITING("Finish taking the photo in Android’s camera."),
    SAVED("Photo saved to Inbox."),
    NOT_SAVED("The camera session ended without a saved photo."),
    UNKNOWN("The photo result is unavailable in this chat."),
}
