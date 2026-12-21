# Halo tool workspaces

This review covers local changes on top of `9892a8b7a138ba916c2559cc42f5db843d756996`. The presentation changes use the existing v1 operation contracts. The app did not add a provider, a permission or a new tool executor.

## What to check

| Surface | Desktop interaction | Owner and operation to verify on a device |
|---|---|---|
| Tools | Pin a tool, undo the change, then use All tools. Check that unavailable destinations stay out of the list. | `HaloToolkit` filters supplied routes. `Zone6PageSetting` checks the saved layout before applying an edit. Opening a destination does not execute its actions. |
| Studio | Find a recent project by part of its name, change sort order, select a layer and change zoom. Check undo and redo with a locked layer present. | `StudioToolExecutor` exposes `halo_studio_list`, `halo_studio_get` and `halo_studio_edit`. Read the exact project and revision before editing. The search covers the recent list, up to 100 Studio projects. |
| Notebook | Jump to a heading, show unfinished tasks and mark one done. Check that reading mode prevents changes. | `WorkspaceNoteActions` exposes `halo_note_get` and `halo_note_edit_block`. Use the observed note version and block ID. Test pending deletion and stale versions separately. Copying a section is an explicit clipboard action. |
| Canvas | Find a card, change category, clear a filter and retry a failed lookup. Switch board and list views. | `WorkspaceCanvasActions` exposes `halo_canvas_get` and versioned edits. Ignore missing cards and changed references. A search or a viewport change must not mutate board contents or replace an explicit multi-selection. |
| Sheets | Create a table, find a saved table, then import a copy of a CSV. | `WorkspaceFileEditingActions` exposes `halo_text_create`, `halo_text_import`, `halo_text_get` and `halo_sheets_analyze`. Verify the original file ID and version. Android document selection stays with the user. Title search covers the loaded library. |
| Calculator | Find a result using a negative sign or a decimal. Review matching lines and cancel. Check that child mode offers no export. | `halo_calc_evaluate` uses the calculation engine. The on-screen tape is local. Saving the reviewed lines uses the existing adult-only note handoff, which checks family state and pause status. |

## Acceptance evidence

The combined debug build on 11 December 2026 passed 148 tests in 23 classes, with no skips. The workspace operability report was empty. The bundled-skill audit counted 51 enabled skills and 388 tools with no orphan, unresolved, duplicate or permission-mismatched bindings. The initial Canvas retry test failed. The final run verified that explicit retry bypasses the typing delay and displays the matching card on the second attempt.

The six Compose previews under `app/build/reports/halo-tools/` use synthetic data at 360 dp. They cover the light and dark directory views, the Studio control strip, the note checklist, the Canvas finder and filtered calculator history. APK Signature Scheme v2 verified for the debug APK with SHA-256 `7b633f8713496887696540e78693e03d5fc95aae0b2d7307dcfdb89bccbd16d5`. No phone was connected for installation or hardware testing.

The desktop gate includes `WorkspaceOperabilityTest`, `WorkspaceNoteActionsTest`, `WorkspaceCanvasActionsTest`, `HostFirstSkillAuditTest` and the Compose interaction suites. The fixtures check registered descriptors and exercise local operations with synthetic data. They do not establish end-to-end voice, cloud or hardware acceptance. Layout controls, filters and viewport gestures remain local presentation state.

For each workflow below, ask for clarification when names are ambiguous. Check the actual final speech transcript and the selected local or permitted Power route. Record only synthetic object IDs, revisions and receipts. Reopen the result after restart. For failed or uncertain writes, inspect current state before any new action. Keep Kids, Private, Power and confirmation policies in force.

| Workflow | Local typed | Local spoken | Power typed | Power spoken | Device readback |
|---|---|---|---|---|---|
| Select a Studio layer, change its appearance, undo and reopen | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Complete a notebook task and find the linked note on a canvas | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Import a CSV copy, check a total and save selected calculations to a note | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
