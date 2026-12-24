package com.halo.cognition.language

/** Parameter-free Halo navigation only. Object IDs and protected setup flows are resolved by their owners. */
enum class NativeHaloScreenDestination(val wireId: String, vararg val phrases: String) {
    HOME("home", "open halo", "open halo home", "open halo home screen", "открой главную halo", "atver halo sākumu", "otwórz stronę główną halo"),
    TODAY("home/today", "open today", "open halo today", "show today page", "открой страницу сегодня", "atver šodienas lapu", "otwórz stronę dzisiaj"),
    SOURCES("screen/sources", "open sources", "open my sources", "open halo sources", "открой источники", "atver avotus", "otwórz źródła"),
    READS("home/reads", "open reads", "open halo reads", "открой чтение halo", "atver halo rakstus", "otwórz artykuły halo"),
    TOOLS("home/tools", "open tools", "open halo tools", "открой инструменты halo", "atver halo rīkus", "otwórz narzędzia halo"),
    WORKSPACE("notebook", "open workspace", "open my workspace", "open halo workspace", "open notebook", "open my notebook", "open halo notebook", "show my notebook", "open library", "open halo library", "открой рабочее пространство", "открой библиотеку halo", "atver darbvietu", "atver halo bibliotēku", "otwórz obszar roboczy", "otwórz bibliotekę halo"),
    STUDY("study", "open study", "open halo study", "open study page", "открой обучение", "atver mācības", "otwórz naukę"),
    STUDIO("studio", "open studio", "open halo studio", "открой студию", "atver studiju", "otwórz studio"),
    SCAN_TOOL("scan", "open halo scan", "open qr scanner", "открой сканер halo", "atver halo skeneri", "otwórz skaner halo"),
    RECORD_TOOL("record", "open halo record", "open transcript editor", "открой диктофон halo", "atver halo diktofonu", "otwórz dyktafon halo"),
    SHEET_TOOL("sheets", "open halo sheets", "открой таблицы halo", "atver halo tabulas", "otwórz arkusze halo"),
    MEASURE_TOOL("measure", "open halo measure", "открой измерения halo", "atver halo mērījumus", "otwórz pomiary halo"),
    CALCULATOR("calc", "open calculator", "open halo calculator", "открой калькулятор", "atver kalkulatoru", "otwórz kalkulator"),
    FILE_TOOLS("file_tools", "open file tools", "open halo file tools", "открой инструменты файлов", "atver failu rīkus", "otwórz narzędzia plików"),
    DEVICES("devices", "open halo devices", "open devices in halo", "открой устройства halo", "atver halo ierīces", "otwórz urządzenia halo"),
    SETTINGS("settings", "open halo settings", "open halo preferences", "открой настройки halo", "atver halo iestatījumus", "otwórz ustawienia halo"),
    ACTIVITY("activity", "open halo activity", "open my halo activity", "открой активность halo", "atver halo aktivitāti", "otwórz aktywność halo"),
    SKILLS("skills", "open halo skills", "open skills in halo", "открой навыки halo", "atver halo prasmes", "otwórz umiejętności halo"),
    SYSTEM_CHECK("system_check", "open halo system check", "открой проверку системы halo", "atver halo sistēmas pārbaudi", "otwórz kontrolę systemu halo"),
    CONVERSATIONS("notebook/conversations", "open halo conversations", "open saved chats", "show saved chats", "открой беседы halo", "открой сохранённые чаты", "atver halo sarunas", "atver saglabātās sarunas", "otwórz rozmowy halo", "otwórz zapisane rozmowy"),
    ORGANIZER("screen/organizer", "open planner", "open my planner", "open halo planner", "open calendar", "open my calendar",
        "open halo calendar", "открой планировщик", "открой календарь", "atver plānotāju", "atver kalendāru", "otwórz planer", "otwórz kalendarz",
        "open organizer", "open halo organizer", "открой органайзер", "atver organizatoru", "otwórz organizer"),
    WORLD_CLOCKS("screen/clocks", "open world clocks", "открой мировые часы", "atver pasaules pulksteņus", "otwórz zegary światowe"),
    SAVED_WIDGETS("home/pages", "open saved widgets", "manage saved widgets", "открой сохранённые виджеты",
        "atver saglabātos logrīkus", "otwórz zapisane widżety"),
    MEMORY("notebook/memory", "open halo memory", "открой память halo", "atver halo atmiņu", "otwórz pamięć halo"),
    MEMORY_SETTINGS("memory_learning", "open memory settings", "open halo memory settings", "открой настройки памяти halo"),
    NOTIFICATIONS("notifications", "open halo notifications", "открой уведомления halo", "atver halo paziņojumus", "otwórz powiadomienia halo"),
    INTELLIGENCE("ai_settings", "open halo intelligence", "открой интеллект halo", "atver halo intelektu", "otwórz inteligencję halo"),
    VOICE("voice_settings", "open halo voice settings", "открой голосовые настройки halo", "atver halo balss iestatījumus", "otwórz ustawienia głosu halo"),
    PERMISSIONS("permissions", "open halo permissions", "открой разрешения halo", "atver halo atļaujas", "otwórz uprawnienia halo"),
    INTEGRATIONS("integrations", "open halo integrations", "открой интеграции halo", "atver halo integrācijas", "otwórz integracje halo"),
    AUTOMATION("automation", "open halo automation", "открой автоматизацию halo", "atver halo automatizāciju", "otwórz automatyzację halo"),
    STORAGE("storage_backup", "open halo storage and backup", "открой хранилище и резервные копии halo", "atver halo krātuvi un dublēšanu", "otwórz pamięć i kopie zapasowe halo"),
    SPEECH_INPUT("settings/voice/input", "open halo speech input", "открой распознавание речи halo", "atver halo runas ievadi", "otwórz rozpoznawanie mowy halo"),
    SPEECH_OUTPUT("settings/voice/output", "open halo speech output", "открой синтез речи halo", "atver halo runas izvadi", "otwórz syntezę mowy halo"),
    PROVIDERS("settings/intelligence/providers", "open halo providers", "открой провайдеры halo", "atver halo pakalpojumu sniedzējus", "otwórz dostawców halo"),
    MODELS("model_browser", "open halo models", "открой модели halo", "atver halo modeļus", "otwórz modele halo");

    companion object {
        private val spokenHalo = Regex("\\bhalu\\b")
        fun fromWire(value: String): NativeHaloScreenDestination? = entries.firstOrNull { it.wireId == value }
        fun parse(command: String): NativeHaloScreenDestination? {
            // The speech recognizer can spell the app name "Halu". Require the rest of the exact page command.
            val canonical = command.replace(spokenHalo, "halo")
            return entries.firstOrNull { canonical in it.phrases }
        }
    }
}
