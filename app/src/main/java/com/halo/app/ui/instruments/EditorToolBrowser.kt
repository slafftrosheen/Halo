package com.halo.app.ui.instruments

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.halo.app.R
import com.halo.app.ui.components.HaloTextField
import com.halo.app.ui.components.VoiceFieldKind
import com.halo.app.ui.icons.HaloIcon

// Stable action IDs are shared with help, keyboard and voice. Grouping confers no capability.
private val sections = buildMap<String, String> {
    fun group(owner: String, section: String, actions: String) {
        for (id in actions.split(' ')) put("$owner.$id", section)
    }
    group("studio", "Draw", "brush pencil eraser smudge_blend fill symmetry")
    group("studio", "Color", "eyedropper colour_wheel_triangle quick_palette fix_the_light_halo levels_layer hsl gradient_map lut_import curves_layer")
    group("studio", "Select", "move rectangle_ellipse_select lasso magic_wand select_subject select_sky colour_range refine_edge")
    group("studio", "Compose", "shapes text transform crop layers_panel reference_image history")
    group("studio", "Retouch", "patch liquify_gentle frequency_soften")
    group("notes", "Write", "draw paragraph_styles font_size bold_italic_underline highlight lists align_spacing dictate styles_panel focus_mode")
    group("notes", "Insert", "insert_picture table link footnotes equations")
    group("notes", "Page", "header_footer_page_numbers page_setup outline templates table_of_contents columns headers_footers")
    group("notes", "Review", "comments track_changes spelling_easier_words find_replace read_aloud suggest_mode version_compare read_aloud_chapters")
    group("notes", "Export", "export epub_export")
    group("sheets", "Data", "cell_select_range fill_down_series number_format colour_rules freeze_rows_columns remove_duplicates sheet_tabs conditional_colours split_text named_ranges freeze_panes")
    group("sheets", "Calculate", "formula_bar ask_in_words add_up_button explain_this_sheet ask_the_table show_formula who_owes_whom")
    group("sheets", "Review", "sort filter check_entries data_checks")
    group("sheets", "Charts", "charts pivot_table sparklines")
    group("sheets", "Export", "import_export")
    group("canvas", "Navigate", "select hand_pan minimap")
    group("canvas", "Insert", "sticky_note shape text connector pen_highlighter picture_file")
    group("canvas", "Arrange", "frame align_distribute group_lock properties_panel layers_panel artboards stacks constraints")
    group("canvas", "Draw", "shape_builder brush_on_path text_on_path make_vector dimension typed_input")
    group("canvas", "Present", "present comments print_sets")
    group("scan", "Capture", "capture import_photo edges rotate_reorder filter flatten_curves")
    group("scan", "Read", "read_it_to_me found_text translate")
    group("scan", "Review", "fill_a_form sign magnifier fill_forms redact")
    group("scan", "Export", "save_pdf compress pdf_a")
    group("record", "Listen", "record_pause play_scrub speed speed_0_5_3")
    group("record", "Mark", "marker chapters speakers speaker_names")
    group("record", "Transcript", "transcript find_in_transcript in_short quotes word_search")
    group("record", "Edit", "trim send_to_planner export")
    group("planner", "Navigate", "views today_back_next mini_month search 3_day_view year_view")
    group("planner", "Plan", "new_event add_by_talking drag_to_move_resize tasks tomorrow repeat_rules subtasks")
    group("planner", "Time", "leave_by_time calendars travel_time time_zones")
    group("planner", "Export", "import_export")
    group("study", "Learn", "course_outline lesson_view hint hear_it listen_mode source_cards coach_ladder_view")
    group("study", "Practice", "flashcards quiz say_it spaced_review practice_sets exam_plan oral_rehearsal")
    group("study", "Create", "make_cards dynamic_cards import_export")
    group("memory", "Organize", "page link tag backlinks link_map timeline search pin_fact")
    group("memory", "Review", "ask_before_using source_of_a_fact forget_by_topic")
    group("memory", "Export", "export export_memory")
    group("album", "Find", "library_sidebar search_by_memory grid_zoom select smart_search duplicates places_map people")
    group("album", "Edit", "adjust crop compare revert make_a_story edit_in_studio")
    group("album", "Share", "info share shared_sets")
    group("vault", "Access", "unlock auto_lock_timer hide_from_search private_camera key_backup_check")
    group("vault", "Files", "scan_a_paper import_file folders list_grid preview_details search reminder")
    group("vault", "Share", "share_a_copy")
    group("maps", "Find", "search photos_here save_place saved_lists")
    group("maps", "Route", "leave_by route turn share_arrival glasses_steps bike_routes step_free_routes")
    group("maps", "Map", "layers offline measure offline_areas")
    group("coach", "Learn", "capture knowns steps smaller check answer_box show_answer similar")
    group("coach", "Practice", "to_card summary record_compare pitch_line tempo plan gentle_feedback")
    group("calc", "Calculate", "keys words units scientific money_exact programmer date_maths")
    group("calc", "Review", "tape graph explain graphing show_steps history_tape")
    group("measure", "Measure", "ruler level angle height screen_ruler")
    group("measure", "Plan", "room keep room_to_plan check_marks")
    group("translate", "Translate", "talk camera type conversation document_layout")
    group("translate", "Learn", "offline phrasebook offline_packs picture_cards_kids vocabulary_cards")
    group("focus", "Plan", "timer blocks goal breaks")
    group("focus", "Focus", "quiet done quiet_mode ambient_sound done_log")
}

private val translations = mapOf(
    "Selected text" to listOf("Выделенный текст", "Atlasītais teksts", "Zaznaczony tekst"),
    "Selected cells" to listOf("Выбранные ячейки", "Atlasītās šūnas", "Zaznaczone komórki"),
    "Whole sheet" to listOf("Весь лист", "Visa lapa", "Cały arkusz"),
    "Whole note" to listOf("Вся заметка", "Visa piezīme", "Cała notatka"),
    "Draw" to listOf("Рисование", "Zīmēt", "Rysuj"),
    "Color" to listOf("Цвет", "Krāsa", "Kolor"),
    "Select" to listOf("Выделение", "Atlasīt", "Zaznacz"),
    "Compose" to listOf("Композиция", "Kompozīcija", "Kompozycja"),
    "Retouch" to listOf("Ретушь", "Retuša", "Retusz"),
    "Write" to listOf("Текст", "Rakstīt", "Pisz"),
    "Insert" to listOf("Вставка", "Ievietot", "Wstaw"),
    "Page" to listOf("Страница", "Lapa", "Strona"),
    "Review" to listOf("Проверка", "Pārskatīt", "Recenzja"),
    "Export" to listOf("Экспорт", "Eksportēt", "Eksport"),
    "Data" to listOf("Данные", "Dati", "Dane"),
    "Calculate" to listOf("Расчёты", "Aprēķini", "Obliczenia"),
    "Charts" to listOf("Графики", "Diagrammas", "Wykresy"),
    "Navigate" to listOf("Навигация", "Navigācija", "Nawigacja"),
    "Arrange" to listOf("Порядок", "Sakārtot", "Układ"),
    "Present" to listOf("Показ", "Prezentēt", "Prezentuj"),
    "Capture" to listOf("Съёмка", "Uzņemt", "Przechwyć"),
    "Read" to listOf("Чтение", "Lasīt", "Czytaj"),
    "Listen" to listOf("Слушать", "Klausīties", "Słuchaj"),
    "Mark" to listOf("Метки", "Atzīmes", "Oznacz"),
    "Transcript" to listOf("Расшифровка", "Atšifrējums", "Transkrypcja"),
    "Edit" to listOf("Правка", "Rediģēt", "Edytuj"),
    "Plan" to listOf("План", "Plāns", "Plan"),
    "Time" to listOf("Время", "Laiks", "Czas"),
    "Learn" to listOf("Учёба", "Mācīties", "Nauka"),
    "Practice" to listOf("Практика", "Prakse", "Ćwiczenia"),
    "Create" to listOf("Создать", "Izveidot", "Utwórz"),
    "Organize" to listOf("Порядок", "Organizēt", "Organizuj"),
    "Find" to listOf("Найти", "Meklēt", "Znajdź"),
    "Share" to listOf("Поделиться", "Kopīgot", "Udostępnij"),
    "Access" to listOf("Доступ", "Piekļuve", "Dostęp"),
    "Files" to listOf("Файлы", "Faili", "Pliki"),
    "Route" to listOf("Маршрут", "Maršruts", "Trasa"),
    "Map" to listOf("Карта", "Karte", "Mapa"),
    "Measure" to listOf("Измерения", "Mērīt", "Zmierz"),
    "Translate" to listOf("Перевод", "Tulkot", "Tłumacz"),
    "Focus" to listOf("Фокус", "Fokuss", "Skupienie"),
    "All" to listOf("Все", "Visi", "Wszystkie"),
    "Pin to toolbar" to listOf("Закрепить на панели", "Piespraust joslai", "Przypnij do paska"),
    "Unpin" to listOf("Открепить", "Atspraust", "Odepnij"),
    "Toolbar & guides" to listOf("Панель и подсказки", "Josla un padomi", "Pasek i wskazówki"),
    "No matching tools" to listOf("Инструменты не найдены", "Nav atbilstošu rīku", "Brak pasujących narzędzi"),
    "Unavailable" to listOf("Недоступно", "Nav pieejams", "Niedostępne"),
    "Show tools" to listOf("Показать инструменты", "Rādīt rīkus", "Pokaż narzędzia"),
    "Use for drawing" to listOf("Взять для рисования", "Izmantot zīmēšanai", "Użyj do rysowania"),
    "Project colors" to listOf("Цвета проекта", "Projekta krāsas", "Kolory projektu"),
    "Paper" to listOf("Бумага", "Papīrs", "Papier"),
    "Image" to listOf("Изображение", "Attēls", "Obraz"),
    "Editable copy" to listOf("Редактируемая копия", "Rediģējama kopija", "Edytowalna kopia"),
    "White background instead of transparency" to listOf("Белый фон вместо прозрачности", "Caurspīdīguma vietā balts fons", "Białe tło zamiast przezroczystości"),
    "Flattened image" to listOf("Сведённое изображение", "Saplacināts attēls", "Spłaszczony obraz"),
    "Remove linked images first" to listOf("Сначала уберите связанные изображения", "Vispirms noņemiet saistītos attēlus", "Najpierw usuń połączone obrazy"),
    "Only supported vector shapes can be exported" to listOf("Можно экспортировать только поддерживаемые векторные фигуры", "Var eksportēt tikai atbalstītas vektoru formas", "Można eksportować tylko obsługiwane kształty wektorowe"),
    "Reset crop, rotation and mirror first" to listOf("Сначала сбросьте обрезку, поворот и отражение", "Vispirms atiestatiet apgriešanu, pagriešanu un spoguļošanu", "Najpierw wyzeruj kadrowanie, obrót i odbicie"),
    "Reset brush" to listOf("Сбросить кисть", "Atiestatīt otu", "Resetuj pędzel"),
    "Layer" to listOf("Слой", "Slānis", "Warstwa"),
    "Close" to listOf("Закрыть", "Aizvērt", "Zamknij"),
)

internal fun editorText(key: String, language: String) =
    translations[key]?.getOrNull(when (language) { "ru" -> 0; "lv" -> 1; "pl" -> 2; else -> -1 }) ?: key

@Composable
internal fun editorLabel(key: String) = editorText(key, LocalConfiguration.current.locales[0].language)

@Composable
internal fun EditorToolBrowser(
    tools: List<InstrumentSpec>,
    actions: Map<String, HaloInstrumentAction>,
    pins: List<String>,
    togglePin: ((String) -> Unit)?,
    selectionOnly: Boolean,
    csv: Boolean,
    openText: ((Int) -> Unit)?,
    choose: (InstrumentSpec) -> Unit,
    configure: () -> Unit,
    close: () -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var section by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf(false) }
    val language = LocalConfiguration.current.locales[0].language
    val ru = language == "ru"
    fun label(key: String) = editorText(key, language)
    fun category(spec: InstrumentSpec) = sections[spec.id] ?: spec.group
    val groups = tools.map(::category).distinct()
    val active = section?.takeIf { it in groups }
    val term = search.trim()
    val results = tools.filter { spec ->
        val action = actions[spec.id] ?: return@filter false
        val group = category(spec)
        (active == null || group == active) && (!ready || action.enabled && !action.working) &&
            (term.isEmpty() || spec.matches(term) || label(group).contains(term, ignoreCase = true))
    }.sortedBy { if (it.id in pins) -1 else groups.indexOf(category(it)) }
    val list = rememberLazyListState()
    LaunchedEffect(term, active, ready) { list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxWidth().fillMaxHeight(.88f), state = list,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.halo11_home_tools), Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = configure, modifier = Modifier.weight(1.5f, fill = false)) {
                    Text(label("Toolbar & guides"))
                }
                IconButton(onClick = close) { HaloIcon(R.drawable.halo_ic_close, label("Close")) }
            }
            HaloTextField(search, { search = it }, VoiceFieldKind.SEARCH, Modifier.fillMaxWidth(),
                clearable = true, label = { Text(stringResource(R.string.dailytool_find)) }, maxChars = 100)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(active == null, { section = null }, label = { Text(label("All")) })
                groups.forEach { group ->
                    FilterChip(active == group, { section = group.takeUnless { it == active } },
                        label = { Text(label(group)) })
                }
                FilterChip(ready, { ready = !ready }, label = { Text(stringResource(R.string.finder_ready_only)) })
            }
            if (openText != null && active == null && term.isBlank()) {
                Text(label(when {
                    csv && selectionOnly -> "Selected cells"
                    csv -> "Whole sheet"
                    selectionOnly -> "Selected text"
                    else -> "Whole note"
                }), style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Read along", "Practice", "Text and data", "Text card", "Pick one").forEachIndexed { index, name ->
                        if (!csv || index == 2) AssistChip(onClick = { openText(index) },
                            label = { Text(com.halo.app.language.uiText(name)) })
                    }
                }
            }
            if (results.isEmpty()) Text(label("No matching tools"), Modifier.padding(vertical = 16.dp))
        }
        items(results, key = { it.id }) { spec ->
            val state = actions.getValue(spec.id)
            val name = if (ru) spec.russianName else spec.name
            val usable = state.enabled && !state.working
            val pinned = spec.id in pins
            val colors = MaterialTheme.colorScheme
            Surface(shape = MaterialTheme.shapes.large,
                color = if (state.selected) colors.secondaryContainer else colors.surfaceContainerHigh) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(onClick = { choose(spec) }, enabled = usable, color = androidx.compose.ui.graphics.Color.Transparent,
                        modifier = Modifier.weight(1f).semantics { selected = state.selected }) {
                        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (state.working) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            else HaloIcon(spec.icon, null, Modifier.size(24.dp), if (usable) colors.primary else colors.outline)
                            Column {
                                Text(name, style = MaterialTheme.typography.titleSmall)
                                Text(if (ru) spec.russianDescription else spec.description, style = MaterialTheme.typography.bodySmall)
                                Text(listOfNotNull(label(category(spec)), spec.shortcut?.takeIf { it.isNotBlank() },
                                    if (!state.enabled) label("Unavailable") else null).joinToString("  ·  "),
                                    style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                    if (togglePin != null) IconToggleButton(checked = pinned, onCheckedChange = { togglePin(spec.id) },
                        enabled = pinned || pins.size < 3) {
                        HaloIcon(R.drawable.halo_ic_pin_layout, label(if (pinned) "Unpin" else "Pin to toolbar") + " · " + name,
                            Modifier.size(21.dp), if (pinned) colors.primary else LocalContentColor.current.copy(alpha = .55f))
                    }
                }
            }
        }
    }
}
