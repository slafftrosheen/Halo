# Halo editor redesign

This is the delivery plan. It covers the 307 unique instrument IDs in the 17 bundled catalogs, plus file, code and media handoffs. A catalog entry can be a future design. Only show entries with an action bound for this surface and allowed for this session.

## Design direction

Adopt the drawing-first layout of Esquisse. Use a dark neutral desk, a warm light paper option, rounded floating controls with one selection color and real previews in the user's pigments. Keep Halo's accent, system contrast, handedness and text scale. Speak labels in the selected language. Avoid ornamental shadows on tools. Artwork color and document background are independent of editor chrome.

Esquisse's [floating bars](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/ui/SketchFloatingBars.kt), [two panel heights](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/ui/StudioBottomSheet.kt), [edge docking](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/ui/DockablePanel.kt), [stationery and studio palettes](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/ui/EsquisseTheme.kt) and [export plans](https://github.com/Pilmil-Studio/esquisse/blob/b96ddac1431168648b8f4bc43e65bece0b31884f/app/src/main/kotlin/fr/pilmil/esquisse/atelier/NotebookExportRecipe.kt) guide the interaction. Use the existing Compose, ink, selection and rendering owners. Preserve Halo's file versions and recovery. No third-party engine or branded assets are required.

Mobitool's [tool registry](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/ToolRegistry.kt) keeps old names searchable after consolidation. Its [photo sessions](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/media/PhotoEditorTool.kt), [PDF editor](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/documents/editor/PdfEditorTool.kt), [waveform controls](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/media/AudioEditorTool.kt) and [clip inspector](https://github.com/vasmarfas/Mobitool/blob/27ce5e64760017777dfbe217e9ea9bb0460cafc3/shared/src/commonMain/kotlin/com/vasmarfas/card/tools/media/VideoEditorTool.kt) inform previews, selection, cancel and commit. Retain the Android file picker, private boundaries and review path.

## Original design brief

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
| 6 | Layer groups, clipping, perspective, animation and bounded layered exchange | Read generated files back before publication. Compare the pixels and layer relationships after reopening on Android. Profile large assets and check third-party editors before claiming broad compatibility. |

[Studio file choices and handoffs](../10-features/EDITOR-CREATIVE-WORKFLOWS.md) follow the current renderer. PNG keeps alpha, JPEG flattens it. A portable Halo file requires separate approval to embed original image planes. Choose editable PDF for supported content or an explicitly image-only PDF. SVG and DXF are limited to supported vector content. Keep the exact project and output identities on the receipt. An uncertain write requires a fresh read before another attempt.

Group compilation and packaging after a coherent change. Verify the signed package before installation. Use physical devices for editor tests. Record phone interactions, pen input, real speech recognition, connected hardware and permitted provider responses separately. If a device is absent, mark the corresponding checks as pending.

## First code delivery

| Surface | Shipped in source | Boundary |
| --- | --- | --- |
| Tools | A searchable sheet with task filters, availability, direct actions, descriptions and up to three saved pins per workspace. Toolbar & guides opens the existing layout and learning controls. | Only bound actions are listed. Child sessions keep their restricted view. Fixed pane bars keep their order. A pin stores an ID, never a document or selection. |
| Studio | Focus, charcoal desk, project palette, bottom toolbar, undo, zoom, current layer and a docked layer list on wide layouts. | The dock follows handedness in the main shell at 740 dp and above with room for the artboard. Focus hides the extra controls. The paper and the workspace remain independent. |
| Drawing | Full-window Studio ink and notebook sketches, current-color brush samples, family search, recent picks, size, flow, reset and sheet thumbnails. | The layer session persists ink. Notebook sketches retain Save and Cancel. A swatch illustrates tip and pressure at a larger size. It does not change ink already drawn. |
| Output | Six formats in one inspector, source revision check, document preview, raster size, PDF page size and compatibility reasons. | The preview is a rendering of the document. It does not parse the encoded output or simulate compression or CAD linework. Failed previews block commit. |
| Notes and Canvas | Tools opens reading, rehearsal, data cleanup, text cards or choice picking on the selected paragraph range or text and sticky cards. | With no text selection Notes uses the note body. Canvas uses only eligible selected cards. Editing the source still belongs to the original editor. |
| Sheets | Tools opens a CSV review of the selected rectangle in range mode, otherwise the sheet. | Raw cells remain unchanged. Review uses the existing excerpt cap and disables export of partial results. |

## Editor implementation · December 2026

These are source milestones. The [verification record](../testing/HALO-EDITOR-WORKSPACES.md) separates local checks from device, spoken and provider acceptance. The catalogue below describes placement. Several entries share an inspector for related work, for example headers and page numbering. Presence in a catalogue says nothing about device support.

### Canvas

- Pick cards with the rectangle, board list or layer search. Use the Inspector to adjust a single card, pin a side panel, or choose alignment, spacing, stacks and frame contents. A smaller board opens the same controls in a sheet. The board center follows a change of dock width. The mode switch measures both translated labels. Remaining actions move into More when space runs out. Undo and Redo keep distinct places. Zoom, Fit, hand pan and presentation remain outside object editing.
- Each arrangement shows both layouts at one scale. Explicit groups keep their membership throughout a drag. A delayed batch checks positions, locks, linked sources and group edges together. Conflicting positions are reviewed, and moved cards retain independently changed text. Inline text offers both versions and a separate card. Undo and redo retain up to 16 local steps with a memory budget. Whole-board restoration checks the exact stored content.
- In Layers, select a card without losing the list, jump to it or review the stack from front to back. Move selected siblings by one step or as far as the nearest lock. The preview keeps the relative order of selected cards, holds groups and frames behind ordinary cards and offers Reset. Press Ctrl+[ or Ctrl+] for one step. Add Shift for the back or front. Only an active text editor is temporarily raised. Layer changes use the same undo path as board edits.
- Follow a line to the connected card, or open the linked source. Review both endpoints before disconnecting. Confirm the same link, endpoint versions and inherited locks within the write transaction. Undo restores the link and its label.
- A sketch, moved card or text edit can outlive a change to its source. Preserve the unsaved work in the review, show the current version and allow an independent copy where supported. Recheck the stored item before writing.
- Use numeric geometry with frame resizing constraints, basic shape combinations, line styles, trace simplification, lettering on a path or a dimension. The result is a separate editable shape. Tracing starts with a sketch. It does not infer a vector drawing from a photo.
- Print up to eight independent frames. Inspect the pages, captions and linked sources before saving. Text and ink, supported artwork and linked thumbnails use the print renderer. A linked poster uses the exact Studio project revision and its verified sources. A print set is a flattened copy.

### Notes

- Keep the caret and range while opening formatting, cleanup, comments, inserts or review. Toolbar and keyboard entry use one task chooser. Opening a search keyboard hides only the quick actions. The search sheet stays mounted. Search can be limited to a captured range, match case and whole words, and exclude individual replacements. Check the original revision, block identity and offsets before applying. Protected links and pending deletions retain their boundaries.
- Compare the current note with earlier edits, a marked checkpoint or another saved note. Consecutive typing shares one Undo step. Up to 100 steps and one checkpoint are available within the editor session. Changed paragraphs can be restored individually when their identities still match. Reordering, additions, deleted blocks, title and page layout are part of a full restore. A separate note is read-only throughout comparison. Recovery drafts remain private to their own editor.
- Review scanned text by page, correct the recognized copy and choose whether to include a source link. Review long results in sections. Do not truncate them to fit a single paragraph. The insertion remembers where the user started and rejects a replaced selection. The same check applies when returning from drawing or choosing a file.
- Copy a reviewed passage to a new or saved Canvas with its source link, rehearse it or open Study. Read mode keeps chapter navigation, sentence controls and speaking speed within reach. Playback needs a user action.
- Conflicts compare saved and local content. For structured notes, choose a base layout and decide each changed block before saving the combined result. Undo restores the stored version. A raw source draft or a literal file keeps the original whole-version choices. A newer write restarts review.
- Footnotes are editable Markdown, equations use editable symbols and the contents list is a snapshot. EPUB exports reflowable reading text with chapter navigation and local footnote links. Comments, attachments, drawings and printed page furniture stay with the note.

### Assisted editing in Notes and Canvas

Review the exact text before sending it. Choose a permitted local target or allow configured remote use if every source allows it. One request stays with one target. A policy or provider change invalidates the response. The editor never enables tool calls on the draft request. In Canvas the assistant receives numbered cards and relationships within the reviewed set. Source links are kept out of the prompt.

Check the credited model and compare the draft with the original. Regenerate or discard, keep the result separately or apply an eligible replacement. A changed target, lock or new edit invalidates replacement. A separate note contains plain text without resolving model-written object links. Writing and replacing require a decision in the editor.

### Other editors

| Workspace | Implementation and limits |
| --- | --- |
| Studio | Preview curves, levels, HSL and a gradient map on the source layer. Refine selections, sample a patch, push a region or soften a frequency band. A local 3D cube is bounded by size and format. The original drawing and output controls remain available. |
| Album | Use the same framing, straightening, comparison and undo tools from Album, Canvas or Files. Export a separate PNG or JPEG. Find byte-identical images, work in ordered photo sets and review JPEG copies individually before sharing. |
| Scan, PDF and Files | Review originals separately from page corrections. Adjust crop, tilt, curvature and filter for the selected page before reading. Reorder and rotate a bounded PDF selection, place, resize, undo and redo masks with touch or numeric controls on the rendered images, then reopen the encoded image-only result for inspection. Select archival output explicitly. |
| Sheets | Switch recent tables, return to a selection only on the same revision, bookmark ranges, show formulas, split a column and check entries. Pivot summaries, mini-trends and equal-share calculations use selected visible data. The original CSV remains the source. |
| Record and video | Mark a millisecond range, nudge edges, listen or watch, then save a separate copy. Review speaker names and take timestamped passages into Notes. Video export requires a local pin and a supported Android codec. |
| Projects | Switch between open buffers with retained cursors. Inspect a source tree, declarations, line numbers, replacements, unsaved diffs, manifests and repository history. Review a multi-file save before any separate build or Git action. Toolchain readiness still applies. |
| Planner and Focus | Navigate three days or a year, inspect repeat dates, zones, travel time and subtasks. A focus goal follows the session. Finish with an optional reflection. Audio is local and opt-in. |
| Study, Coach and Translate | Practice a selected card deck or missed questions without touching scheduled intervals. Examine an adult lesson plan before scheduling. Rehearse a spoken explanation and review local timing. Translate structured lines, save a note or build vocabulary cards. |
| Memory and Vault | Inspect fact sources, pin, export and review exact pages before forgetting them. Hide a paper from Vault search or capture it in memory. The unlock timer can be shortened mid-session. |
| Maps, Measure and Calc | Save ordered stops, review distances and choose an external accessibility route explicitly. Mark angles, spacing or height, then place a measured plan in Canvas. Compare two plots, split money amounts, count dates or inspect integer representations. |
| Tools | Search in English, Russian, Latvian and Polish, filter by task or readiness, and replace a selected pin. Ctrl+K focuses search. Ctrl+/ opens help. Human confirmation and local access policies still apply after discovery. |

### Creative editor extension · implementation

- **Studio** now has a layer group and clipping inspector, four-corner perspective, a frame timeline with held exposures, adjacent onion skins and direct drawing on successive frames. Crops, selections and perspective keep their own coordinates. Change the frame only after ink writes complete. Keep pending ink available if a write fails.
- **File exchange** has one output review for ten choices, including editable Halo packages, PSD, OpenRaster, APNG and an explicitly flattened PDF. Hidden layers and embedded sources have separate acknowledgements. Reopen supported archives as a separate project from Studio or Files. Place saved artwork on an existing board at its observed version or create a board with the reference in one transaction. See the [format limits](../10-features/EDITOR-CREATIVE-WORKFLOWS.md#choose-a-studio-file).
- **Canvas** has an ordered frame organizer, page copies with internal links, editable arrows and labels, keyboard and timed presentation, and a reviewed PDF set. Board, slide and print use the selected source page and its ink. Connections and their labels are separate print choices. A link to a Studio poster follows that project. A reference to an exported file retains the saved version.
- **Notes and Sheets** share a bounded table model. Paste escaped Markdown, CSV or TSV. Review sorting, alignment, structural changes and the exact literal values before a handoff. Rearrange heading sections with their children and see the resulting outline. Tables remain editable on return from Sheets. PDF and EPUB use table-aware output.
- **Video** has an independent caption track. Inspect source and cut timing, edit or shift cues and export a separate SRT or WebVTT file. No implied burn-in or embedded-track replacement.
- **Assistant** discovery, existing edit actions and new page/print/range actions use the same domain owners. Receipts page through dense data using independent cursors and a pinned revision. Review gates on the foreground device still apply. The [acceptance matrix](../testing/HALO-EDITOR-WORKSPACES.md#creative-editor-acceptance) separates implementation from observed hardware behavior.

### Remaining acceptance

1. Exercise pen pressure, two-finger gestures, large text, screen reader navigation, device rotation and camera/codec behavior with real hardware. Record user-tested editing and restart scenarios separately from automated checks.
2. Keep the compiler companion, provider permissions and family controls visible when a dependency is missing. Measure memory on long documents and image-heavy boards before raising limits.
3. Compare exchange samples in independent readers, including Unicode groups, clipping, alpha edges and frame timing. Check malformed, unsupported and interrupted files. Keep the 32-layer and 65,536-point limits until memory profiling supports a change.

## Complete instrument placement

IDs below retain the original workspace prefix. The list merges halo_instruments.json, halo_instruments_11.json and toolshell/instruments-12.json with the same suffix normalization as HaloInstrumentCatalogue. A tool with no bound implementation remains a gap. Files, projects and chat also expose actions outside this catalog.

### Studio

- **Draw**  `brush`, `pencil`, `eraser`, `smudge_blend`, `fill`, `symmetry`
- **Color**  `eyedropper`, `colour_wheel_triangle`, `quick_palette`, `fix_the_light_halo`, `levels_layer`, `hsl`, `gradient_map`, `lut_import`, `curves_layer`
- **Select**  `move`, `rectangle_ellipse_select`, `lasso`, `magic_wand`, `select_subject`, `select_sky`, `colour_range`, `refine_edge`
- **Compose**  `shapes`, `text`, `transform`, `crop`, `layers_panel`, `reference_image`, `history`, `layer_group`, `clipping_mask`, `perspective`
- **Animation and output**  `frame_animation`, `export_copy`
- **Retouch**  `patch`, `liquify_gentle`, `frequency_soften`

### Notes

- **Write**  `draw`, `paragraph_styles`, `font_size`, `bold_italic_underline`, `highlight`, `lists`, `align_spacing`, `dictate`, `styles_panel`, `focus_mode`
- **Insert**  `insert_picture`, `table`, `link`, `footnotes`, `equations`
- **Page**  `header_footer_page_numbers`, `page_setup`, `outline`, `templates`, `table_of_contents`, `columns`, `headers_footers`, `organize_sections`
- **Review**  `comments`, `track_changes`, `spelling_easier_words`, `find_replace`, `read_aloud`, `suggest_mode`, `version_compare`, `read_aloud_chapters`
- **Export**  `export`, `epub_export`

### Sheets

- **Data**  `cell_select_range`, `fill_down_series`, `number_format`, `colour_rules`, `freeze_rows_columns`, `remove_duplicates`, `sheet_tabs`, `conditional_colours`, `split_text`, `named_ranges`, `freeze_panes`
- **Calculate**  `formula_bar`, `ask_in_words`, `add_up_button`, `explain_this_sheet`, `ask_the_table`, `show_formula`, `who_owes_whom`
- **Review**  `sort`, `filter`, `check_entries`, `data_checks`
- **Charts**  `charts`, `pivot_table`, `sparklines`
- **Export**  `import_export`, `range_to_note`

### Canvas

- **Navigate**  `select`, `hand_pan`, `minimap`
- **Insert**  `sticky_note`, `shape`, `text`, `connector`, `pen_highlighter`, `picture_file`
- **Arrange**  `frame`, `align_distribute`, `group_lock`, `properties_panel`, `layers_panel`, `artboards`, `stacks`, `constraints`, `copy_page`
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
