package com.halo.app.ui.shell

import androidx.annotation.StringRes
import com.halo.app.R
import com.halo.app.ui.everyday.EverydayRoutes
import com.halo.app.ui.icons.HaloGlyph
import com.halo.app.ui.toolkit.normalizeToolQuery

internal enum class SettingsSection(@StringRes val title: Int) {
    ANSWERS(R.string.find_group_answers),
    PRIVACY(R.string.find_group_privacy),
    PERSONAL(R.string.find_group_personal),
}

internal data class SearchSetting(
    val route: String,
    val section: SettingsSection,
    val glyph: HaloGlyph,
    @StringRes val title: Int,
    @StringRes val description: Int,
    val keywords: String,
)

// Only public settings destinations. Matching never reads the user's configuration or credentials.
internal val searchableSettings = listOf(
    SearchSetting("settings/intelligence/on-device", SettingsSection.ANSWERS, HaloGlyph.DOWNLOAD,
        R.string.find_local, R.string.find_local_detail,
        "downloads local ai offline on device models resume paused install gemma gemma3 gemma4 3 3n 4 e2b e4b qwen phi deepseek smollm2 embeddinggemma hugging face huggingface sign login token access gated " +
            "lejupielādēt modeļus bezsaistē pobierz modele offline скачать модели локальные загрузки"),
    SearchSetting("ai_settings", SettingsSection.ANSWERS, HaloGlyph.THINK,
        R.string.find_brain, R.string.find_brain_detail,
        "brain ai answers chat test connection failed cloud requests check provider error help smadzenes savienojums kļūda odpowiedzi połączenie błąd мозг подключение ошибка ответы"),
    SearchSetting("settings/intelligence/providers", SettingsSection.ANSWERS, HaloGlyph.CLOUD,
        R.string.halo11_search_connections, R.string.find_providers_detail,
        "cloud ai providers api keys openrouter open router openai gemini chatgpt anthropic ollama authentication failed rejected invalid sign in login credentials " +
            "atslēga mākonis klucz chmura ключ облако авторизация"),
    SearchSetting("settings/intelligence/models", SettingsSection.ANSWERS, HaloGlyph.MODEL,
        R.string.find_choose, R.string.find_choose_detail,
        "choose select change switch chat model default free cloud izvēlēties modeli wybierz model выбрать модель"),
    SearchSetting("settings/voice/input", SettingsSection.ANSWERS, HaloGlyph.LISTEN,
        R.string.halo11_search_speech_input, R.string.find_input_detail,
        "downloads voice models speech input recognition microphone mic listen stt whisper dictation transcribe listening offline " +
            "balss ievade mikrofons runas atpazīšana rozpoznawanie mowy mikrofon распознавание речи микрофон диктовка"),
    SearchSetting("settings/voice/output", SettingsSection.ANSWERS, HaloGlyph.SPEAK,
        R.string.halo11_search_speech_output, R.string.find_output_detail,
        "downloads voices packs models offline speech output text to speech tts read aloud reading kokoro supertonic speak change " +
            "balss balsis lasīt skaļi głos czytanie lektor голос чтение озвучка"),
    SearchSetting("skills", SettingsSection.ANSWERS, HaloGlyph.SKILLS,
        R.string.find_skills, R.string.find_skills_detail,
        "skills assistant abilities actions capabilities tools prasmes umiejętności навыки умения"),
    SearchSetting("settings/intelligence/context", SettingsSection.PRIVACY, HaloGlyph.SECURITY,
        R.string.halo11_search_privacy, R.string.find_privacy_detail,
        "power local privacy mode profiles connected services enable downloads sharing context privātums režīms prywatność tryb режим конфиденциальность"),
    SearchSetting("settings/shared-requests", SettingsSection.PRIVACY, HaloGlyph.ACTIVITY,
        R.string.find_shared, R.string.find_shared_detail,
        "history what left this phone shared data activity cloud requests privacy vēsture historia история запросы"),
    SearchSetting("permissions", SettingsSection.PRIVACY, HaloGlyph.APPROVAL,
        R.string.halo11_search_permissions, R.string.find_permissions_detail,
        "allow permissions access microphone camera location files atļaujas piekļuve uprawnienia dostęp разрешения доступ"),
    SearchSetting("family", SettingsSection.PRIVACY, HaloGlyph.PHONE,
        R.string.halo11_search_family, R.string.find_family_detail,
        "family children kids child parental controls bērni ģimene dzieci rodzina дети семья родительский контроль"),
    SearchSetting("storage_backup", SettingsSection.PRIVACY, HaloGlyph.STORAGE,
        R.string.halo11_search_backup, R.string.find_backup_detail,
        "backup back up restore storage space data files export rezerves kopija krātuve kopia zapasowa pamięć резервная копия хранилище"),
    SearchSetting("guided_setup", SettingsSection.PERSONAL, HaloGlyph.QUESTION,
        R.string.halo11_search_setup, R.string.find_setup_detail,
        "setup start onboarding help guide tutorial iestatīšana konfiguracja настройка помощь"),
    SearchSetting("system_check", SettingsSection.PERSONAL, HaloGlyph.DIAGNOSTICS,
        R.string.find_checkup, R.string.find_checkup_detail,
        "diagnostics checkup check up fix issues troubleshoot broken problem error help pārbaude diagnostyka проверка диагностика"),
    SearchSetting("devices", SettingsSection.PERSONAL, HaloGlyph.DEVICE,
        R.string.halo11_search_devices, R.string.find_devices_detail,
        "devices pair bluetooth connect glasses wearables ierīces brilles urządzenia okulary устройства очки"),
    SearchSetting("notification_settings", SettingsSection.PERSONAL, HaloGlyph.NOTIFICATIONS,
        R.string.halo11_search_notifications, R.string.find_notifications_detail,
        "notifications alerts reminders mute paziņojumi powiadomienia уведомления"),
    SearchSetting("settings/widgets", SettingsSection.PERSONAL, HaloGlyph.HOME,
        R.string.find_widgets, R.string.find_widgets_detail,
        "widgets home screen today logrīki widżety виджеты"),
    SearchSetting(EverydayRoutes.SOURCES, SettingsSection.PERSONAL, HaloGlyph.READ_MODE,
        R.string.find_sources, R.string.find_sources_detail,
        "sources weather city news feeds rss forecast laika ziņas pilsēta pogoda miasto погода город"),
)

private val filler = setOf("how", "do", "i", "can", "my", "a", "the", "to", "for", "in", "halo", "where",
    "is", "are", "or", "find", "open", "settings", "ka", "jak", "как", "где")

internal data class SettingResult(val setting: SearchSetting, val title: String, val detail: String)

internal fun matchingSettings(entries: List<SettingResult>, query: String): List<SettingResult> {
    if (query.isBlank()) return entries
    val phrase = normalizeToolQuery(query)
    if (phrase.isEmpty()) return emptyList()
    val original = phrase.split(' ')
    val words = original.filterNot { it in filler }.ifEmpty { original }
    return entries.mapNotNull { row ->
        val title = normalizeToolQuery(row.title)
        val visible = normalizeToolQuery("$title ${row.detail}").split(' ')
        val terms = visible + normalizeToolQuery(row.setting.keywords).split(' ')
        val rank = when {
            title == phrase -> 0
            title.startsWith(phrase) -> 1
            words.all { word -> visible.any { it.startsWith(word) } } -> 2
            words.all { word -> terms.any { it.startsWith(word) } } -> 3
            else -> return@mapNotNull null
        }
        row to rank
    }.sortedBy { it.second }.map { it.first }
}
