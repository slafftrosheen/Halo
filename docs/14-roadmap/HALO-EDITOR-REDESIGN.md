# Halo editor redesign

This is the delivery plan. It covers the 299 unique instrument IDs in the 17 bundled catalogs, plus file, code and media handoffs. A catalog entry can be a future design. Only show entries with an action bound for this surface and allowed for this session.

## Design direction

Adopt the drawing-first layout of Esquisse. Use a dark neutral desk, a warm light paper option, rounded floating controls with one selection color and real previews in the user's pigments. Keep Halo's accent, system contrast, handedness and text scale. Speak labels in the selected language. Avoid ornamental shadows on tools. Artwork color and document background are independent of editor chrome.

Esquisse's [floating bars](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/ui/SketchFloatingBars.kt), [two panel heights](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/ui/StudioBottomSheet.kt), [edge docking](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/ui/DockablePanel.kt), [stationery and studio palettes](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/ui/EsquisseTheme.kt) and [export plans](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/atelier/NotebookExportRecipe.kt) guide the interaction. Use the existing Compose, ink, selection and rendering owners. Preserve Halo's file versions and recovery. No third-party engine or branded assets are required.

Mobitool's [tool registry](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/ToolRegistry.kt) keeps old names searchable after consolidation. Its [photo sessions](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/media/PhotoEditorTool.kt), [PDF editor](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/documents/editor/PdfEditorTool.kt), [waveform controls](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/media/AudioEditorTool.kt) and [clip inspector](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/media/VideoEditorTool.kt) inform previews, selection, cancel and commit. Retain the Android file picker, private boundaries and review path.

## Current friction and first release

1. **Find a tool.** HaloInstrumentBar has a small paged strip, a long sheet mixing layout preferences, teaching and tools, and a separate search. Keep quick actions, put task groups first and move teaching and arrangement behind an explicit control. Use a single searchable list per editor with direct activation. Retain the existing shortcut, confirmation, hard stop and tutorial handlers.
2. **Work on the page.** Studio currently splits its drawing session from preview, with brush controls inside a scrollable alert. Give ink a full-window workspace, immediate brush previews, one-tap close and visible recovery. Keep persistence and selection tokens alive during panel changes. On a phone use bottom controls and a compact contextual strip. On wide screens allow a left or right inspector and retain the desk center during expansion. Use a focused working view to hide chrome temporarily. Restore controls with an obvious button or Back.
3. **Leave with a usable file.** Replace separate raster and project choices with a single revision-bound review. Show actual dimensions, preview, output type, consequences and a reason for each unavailable choice. An unavailable preview must not silently export a stale document. Keep the output receipt and Insert into Canvas. Opening a menu or choosing a format does not write.
4. **Fold small tasks into their owners.** Put palette and gradient review in Studio. Keep boards, layout, reference pinning, multi-image composition and presentation in Canvas. Keep clean-up, reading, rehearsal, text cards and excerpts beside Notes. Share proven components through entry points. Preserve route aliases, pins, deep links, undo and the source on every handoff.

## Interaction rules

- Provide 48 dp controls and text labels. At 320 dp, 200% text or landscape, scroll the tools separately from artwork. Keep close, commit and current selection reachable. At tablet widths prefer a fixed-width inspector. Make gesture-only shortcuts optional. Support mouse, physical keyboard and TalkBack.
- Pen draws, eraser erases, two fingers navigate. Do not steal a stroke when a layer update arrives. Keep the originating document and revision during modal work. Selection, marker range, layer, page, cell and clip are different states.
- Show a draft until Apply. Back cancels the topmost preview, then closes the panel, then leaves the project. Already persisted ink keeps its existing save semantics. Mark missing sources, locks, stale revisions and provider loss at the point of action.
- Reuse the same domain operations from touch, typed chat and final speech. Parameter changes can preview. Confirm destructive or external effects through their current owners. Do not persist request content in tool recents. A generated card cannot open the picker or trigger playback on its own.

## Release sequence and acceptance

| Wave | Deliverable | Exit condition |
| --- | --- | --- |
| 1 | Studio desk, drawing controls, project output review, shared task chooser | A user can resume a sketch, change tools, undo, inspect a layer and make a supported copy without searching settings. A stale revision can never be exported as current. |
| 2 | Canvas and Notes selection inspectors | An image, paragraph or frame keeps its selection across tool changes. A Studio output can be placed on a board. A note excerpt can become a rehearsal or text card without replacing the note. |
| 3 | Documents, photos, Sheets and Scan | Reorder and mark pages, inspect the flattened copy, confirm dimensions and open the output. A receipt can become editable rows. Preserve originals, formula protections and redaction review. |
| 4 | Record, media and code | Start with range handles and local previews. Add independent trim, captions and export. Verify output duration and file identity. Editing an attachment does not silently run code. Keep project diff, build and Git steps explicit. |
| 5 | Remaining workspaces, adaptive layouts and discoverability | Pins migrate by stable ID. Tool search reaches every allowed bound action. Test wide and narrow layouts, left-handed use, localized text, keyboard and accessibility. Confirm no privileged action leaks through search. |
| Later | Layer groups, clipping, perspective, onion skinning, OpenRaster and PSD compatibility | Prototype file round trips, renderer fidelity and memory cost before advertising support. Keep the present 32-layer and 65,536-point limits until the engine is profiled. |

For export, PNG keeps alpha and JPEG flattens it. Halo packages cannot currently embed linked sources. The PDF owner rejects linked sources and transformed recipes. SVG and DXF are limited to supported vector content. Review must follow StudioProjectExport.allows and the renderer. Avoid automatically rasterizing an editable project. After writing, identify the resulting file and revision. Offer retry only when a repeat write is safe.

Keep one focused compile after a coherent change. Use a small interaction pass at release boundaries. Verify the signed package separately before an install. Record phone, emulator, stylus and actual speech evidence independently.

## First code delivery

| Surface | Shipped in source | Boundary |
| --- | --- | --- |
| Tools | A searchable sheet with task filters, availability, direct actions, descriptions and up to three saved pins per workspace. Toolbar & guides opens the existing layout and learning controls. | Only bound actions are listed. Child sessions keep their restricted view. Fixed pane bars keep their order. A pin stores an ID, never a document or selection. |
| Studio | Focus, charcoal desk, project palette, bottom toolbar, undo, zoom, current layer and a docked layer list on wide layouts. | The dock follows handedness in the main shell at 740 dp and above with room for the artboard. Focus hides the extra controls. The paper and the workspace remain independent. |
| Drawing | Full-window Studio ink and notebook sketches, current-color brush samples, family search, recent picks, size, flow, reset and sheet thumbnails. | The layer session persists ink. Notebook sketches retain Save and Cancel. A swatch illustrates tip and pressure at a larger size. It does not change ink already drawn. |
| Output | Six formats in one inspector, source revision check, document preview, raster size, PDF page size and compatibility reasons. | The preview is a rendering of the document. It does not parse the encoded output or simulate compression or CAD linework. Failed previews block commit. |
| Notes and Canvas | Tools opens reading, rehearsal, data cleanup, text cards or choice picking on the selected paragraph range or text and sticky cards. | With no text selection Notes uses the note body. Canvas uses only eligible selected cards. Editing the source still belongs to the original editor. |
| Sheets | Tools opens a CSV review of the selected rectangle in range mode, otherwise the sheet. | Raw cells remain unchanged. Review uses the existing excerpt cap and disables export of partial results. |

### Next editor work

1. **Canvas.** Keep a frame selected while the user changes alignment or layout. Put board navigation and presentation outside the object inspector. Add a before and after preview for multi-image arrangements and one undo for a placement. Restore the board viewport after leaving a sketch.
2. **Notes.** Move formatting and review to contextual controls for a caret, range or block. Add an explicit replacement preview for cleaned text. Confirm the original block ID, offsets and revision when applying. Retain the source range if a conflict opens. Keep reading controls visible with the keyboard hidden.
3. **Photos, Scan and PDF.** Keep source thumbnails beside the document. One page inspector owns crop, straighten and OCR. Keep page order distinct from selected pages. Show a flattened preview before a redacted export and check that original text and attachments are absent in the result. Preserve the A2 capture source on an interrupted transfer.
4. **Record and video.** Share a range selector with timestamps, play selection, reset and duration. Save a separate copy. Keep the original open when a codec is unavailable. Follow a selected caption into Notes without dropping timestamps.
5. **Projects and Files.** Keep a repository tree beside the active file on wide screens. On small screens return from the tree to the same cursor. Route diff, logs, manifests and dependency errors into a review panel. Preview modifications separately from build, commit and push. Keep compiler execution on the Android toolchain.
6. **Planner, Study, Maps and remaining workspaces.** Preserve date, course, route and timer state during tool changes. Render unavailable actions with the missing prerequisite. Keep notification scheduling, external map launches, vault access and any remote processing with the existing approval owners.

## Complete instrument placement

IDs below retain the original workspace prefix. The list merges halo_instruments.json, halo_instruments_11.json and toolshell/instruments-12.json with the same suffix normalization as HaloInstrumentCatalogue. A tool with no bound implementation remains a gap. Files, projects and chat also expose actions outside this catalog.

### Studio

- **Draw**  `brush`, `pencil`, `eraser`, `smudge_blend`, `fill`, `symmetry`
- **Color**  `eyedropper`, `colour_wheel_triangle`, `quick_palette`, `fix_the_light_halo`, `levels_layer`, `hsl`, `gradient_map`, `lut_import`, `curves_layer`
- **Select**  `move`, `rectangle_ellipse_select`, `lasso`, `magic_wand`, `select_subject`, `select_sky`, `colour_range`, `refine_edge`
- **Compose**  `shapes`, `text`, `transform`, `crop`, `layers_panel`, `reference_image`, `history`
- **Retouch**  `patch`, `liquify_gentle`, `frequency_soften`

### Notes

- **Write**  `draw`, `paragraph_styles`, `font_size`, `bold_italic_underline`, `highlight`, `lists`, `align_spacing`, `dictate`, `styles_panel`, `focus_mode`
- **Insert**  `insert_picture`, `table`, `link`, `footnotes`, `equations`
- **Page**  `header_footer_page_numbers`, `page_setup`, `outline`, `templates`, `table_of_contents`, `columns`, `headers_footers`
- **Review**  `comments`, `track_changes`, `spelling_easier_words`, `find_replace`, `read_aloud`, `suggest_mode`, `version_compare`, `read_aloud_chapters`
- **Export**  `export`, `epub_export`

### Sheets

- **Data**  `cell_select_range`, `fill_down_series`, `number_format`, `colour_rules`, `freeze_rows_columns`, `remove_duplicates`, `sheet_tabs`, `conditional_colours`, `split_text`, `named_ranges`, `freeze_panes`
- **Calculate**  `formula_bar`, `ask_in_words`, `add_up_button`, `explain_this_sheet`, `ask_the_table`, `show_formula`, `who_owes_whom`
- **Review**  `sort`, `filter`, `check_entries`, `data_checks`
- **Charts**  `charts`, `pivot_table`, `sparklines`
- **Export**  `import_export`

### Canvas

- **Navigate**  `select`, `hand_pan`, `minimap`
- **Insert**  `sticky_note`, `shape`, `text`, `connector`, `pen_highlighter`, `picture_file`
- **Arrange**  `frame`, `align_distribute`, `group_lock`, `properties_panel`, `layers_panel`, `artboards`, `stacks`, `constraints`
- **Draw**  `shape_builder`, `brush_on_path`, `text_on_path`, `make_vector`, `dimension`, `typed_input`
- **Present**  `present`, `comments`, `print_sets`

### Scan

- **Capture**  `capture`, `import_photo`, `edges`, `rotate_reorder`, `filter`, `flatten_curves`
- **Read**  `read_it_to_me`, `found_text`, `translate`
- **Review**  `fill_a_form`, `sign`, `magnifier`, `fill_forms`, `redact`
- **Export**  `save_pdf`, `compress`, `pdf_a`

### Record

- **Listen**  `record_pause`, `play_scrub`, `speed`, `speed_0_5_3`
- **Mark**  `marker`, `chapters`, `speakers`, `speaker_names`
- **Transcript**  `transcript`, `find_in_transcript`, `in_short`, `quotes`, `word_search`
- **Edit**  `trim`, `send_to_planner`, `export`

### Planner

- **Navigate**  `views`, `today_back_next`, `mini_month`, `search`, `3_day_view`, `year_view`
- **Plan**  `new_event`, `add_by_talking`, `drag_to_move_resize`, `tasks`, `tomorrow`, `repeat_rules`, `subtasks`
- **Time**  `leave_by_time`, `calendars`, `travel_time`, `time_zones`
- **Export**  `import_export`

### Study

- **Learn**  `course_outline`, `lesson_view`, `hint`, `hear_it`, `listen_mode`, `source_cards`, `coach_ladder_view`
- **Practice**  `flashcards`, `quiz`, `say_it`, `spaced_review`, `practice_sets`, `exam_plan`, `oral_rehearsal`
- **Create**  `make_cards`, `dynamic_cards`, `import_export`

### Memory

- **Organize**  `page`, `link`, `tag`, `backlinks`, `link_map`, `timeline`, `search`, `pin_fact`
- **Review**  `ask_before_using`, `source_of_a_fact`, `forget_by_topic`
- **Export**  `export`, `export_memory`

### Album

- **Find**  `library_sidebar`, `search_by_memory`, `grid_zoom`, `select`, `smart_search`, `duplicates`, `places_map`, `people`
- **Edit**  `adjust`, `crop`, `compare`, `revert`, `make_a_story`, `edit_in_studio`
- **Share**  `info`, `share`, `shared_sets`

### Vault

- **Access**  `unlock`, `auto_lock_timer`, `hide_from_search`, `private_camera`, `key_backup_check`
- **Files**  `scan_a_paper`, `import_file`, `folders`, `list_grid`, `preview_details`, `search`, `reminder`
- **Share**  `share_a_copy`

### Maps

- **Find**  `search`, `photos_here`, `save_place`, `saved_lists`
- **Route**  `leave_by`, `route`, `turn`, `share_arrival`, `glasses_steps`, `bike_routes`, `step_free_routes`
- **Map**  `layers`, `offline`, `measure`, `offline_areas`

### Coach

- **Learn**  `capture`, `knowns`, `steps`, `smaller`, `check`, `answer_box`, `show_answer`, `similar`
- **Practice**  `to_card`, `summary`, `record_compare`, `pitch_line`, `tempo`, `plan`, `gentle_feedback`

### Calc

- **Calculate**  `keys`, `words`, `units`, `scientific`, `money_exact`, `programmer`, `date_maths`
- **Review**  `tape`, `graph`, `explain`, `graphing`, `show_steps`, `history_tape`

### Measure

- **Measure**  `ruler`, `level`, `angle`, `height`, `screen_ruler`
- **Plan**  `room`, `keep`, `room_to_plan`, `check_marks`

### Translate

- **Translate**  `talk`, `camera`, `type`, `conversation`, `document_layout`
- **Learn**  `offline`, `phrasebook`, `offline_packs`, `picture_cards_kids`, `vocabulary_cards`

### Focus

- **Plan**  `timer`, `blocks`, `goal`, `breaks`
- **Focus**  `quiet`, `done`, `quiet_mode`, `ambient_sound`, `done_log`

## Smaller utilities

| Starting point | Primary home | Preserved access |
| --- | --- | --- |
| Color, gradients, contrast, light, image proof | Studio | Album, Scan, Measure, image previews |
| Crop, join, compare, image stacks and page layouts | Canvas | Files and Studio |
| Cleanup, search and replace, comparisons, cards, practice | Notes | Chat, selected files and Scan |
| PDF review, form fields, OCR and sensitive regions | Scan and document viewer | Canvas annotations, file preview and chat |
| Tone and timing, captions, audio selections | Record | Notes rehearsal and media preview |
| CSV, JSON, split, loan and period tables | Sheets | Chat and Calculator |
| Planner dates, logs and item histories | Planner | Sheets and typed requests |
| Build logs, package metadata, checksums and diff | Projects and Files | Code and archive cards |
| Sensitive material and permissions | Vault and Settings | Existing explicit grants only |
