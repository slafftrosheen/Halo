# Daily tools beta review

The changes on top of `9892a8b7a138ba916c2559cc42f5db843d756996` use the existing Android owners and registered operations. Search terms, expanded rows, draft filters, ordering and camera marks are local interface state. Opening the action finder, showing a control or previewing a choice must never execute that action. A binding can be present and disabled. Check its current state again before dispatch and preserve confirmation for sensitive operations.

## Local results, 11 December 2026

The debug APK for `1.0-beta.1` (version code 3) passed APK Signature Scheme v2 verification. The build output and `releases/halo-beta-phone.apk` matched.

- APK SHA-256 `4F8919BB07827586C9BD2E9EBB6E443CC40E2F332AB727998D13F9E1FED99B8B`
- Debug certificate SHA-256 `85007992b4794b5c9ccd7a9b4654eace26166758025880ccc239b8d94bedd730`
- All 281 tests in the 41 selected suites passed with zero skips. The registration audit found 51 enabled skills and 388 tools with no orphans, unresolved references, duplicates or permission mismatches.
- The four new resource files have 109 matching keys and format arguments in English, Latvian, Polish and Russian. This checks structure only.
- The local gallery at `app/build/reports/halo-tools/index.html` includes 14 previews rendered from sample data. The Planner and Maps search tests use a fixed Robolectric window to exercise the real dialog callbacks. Check default dialog sizing with the phone keyboard open.

ADB listed no connected device at verification time. Installation, live capture, voice interaction and provider calls remain unverified for this APK.

## Device checks

Use synthetic files, contacts, locations and notes. Capture actual source IDs and revisions in the local test record. Record only non-sensitive results. Verify the resulting object after reopening Halo. Check the observed outcome before retrying an interrupted write.

| Tool | Native interaction | Related existing operations |
|---|---|---|
| Scan | Import a photo and a PDF. Try a broken photo and a ninth page. Verify the existing pages and selection survive. | `halo_scan_paper_status`, `halo_scan_read_paper` |
| Recorder | Pause, add a marker, resume, and search a transcript longer than 42 lines. Check translated and speaker-filtered jumps against the recording. | `halo_record_status`, `halo_record_stop` |
| Album | Choose photos across search filters. Check playback order, the five-photo limit and behavior after a source disappears. Review sharing separately. | `halo_album_find` |
| Maps | Search saved names, choose two distinct points, reverse the order and clear the selection. Check that external navigation still requires an explicit action. | `halo_maps_saved_places`, `halo_maps_distance` |
| Measure | Mark the reference and object, undo a mark, repeat and save. Check that a fifth tap leaves completed measurements intact. Verify replacement confirmation for room outlines. | `halo_measure_estimate`, `halo_measure_outline` |
| Translate | Check a missing language pack offline, download over Wi-Fi, swap directions and copy a result. Verify both speaker drafts in conversation mode. | `halo_translate_text` |
| Focus | Apply custom work and break minutes, start a session, finish with a note, then reopen Today. Check quiet mode with Android access granted and revoked. | `halo_focus_start`, `halo_focus_status`, `halo_focus_complete`, `halo_focus_end` |
| Planner | Cancel a search, clear the active filter and open event, reminder and task drafts. Verify no record is created until saved. | `halo_organizer_query`, `halo_organizer_create`, `halo_organizer_get` |
| Study | Filter lessons by material or due cards, then verify Resume and Review open the intended lesson. | `halo_study_sessions`, `halo_study_current`, `halo_study_card_review` |
| Memory | Change the query and scope while loading. Check that old results cannot be exported. Cancel a draft and reset the filters. | `halo_search_memory`, `halo_read_memory` |

The operations column lists related bindings. It does not imply voice control of every interface gesture. File pickers, permissions, microphone capture, camera marks, clipboard writes and the Android share sheet require separate host checks. Use existing closed argument schemas, selected source and version guards, and the original Kids, Private and Power settings. Treat imported content as data. Do not retry an uncertain create, save or share solely to obtain a receipt.

## End-to-end evidence

For each workflow, compare the typed operation to the final recognized speech and inspect the permission decision and actual receipt. Use the same synthetic source for the local and permitted Power routes. A preview or a test callback cannot establish a completed device action.

| Workflow | Local typed | Local speech | Power typed | Power speech | Device readback |
|---|---|---|---|---|---|
| Read a scanned page, translate it and keep a phrase | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Choose a saved destination, check distance and prepare a reminder | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Resume a lesson, focus on it and finish with a note | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
