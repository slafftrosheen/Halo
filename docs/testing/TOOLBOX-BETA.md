# Halo tool workflows

This batch extends the working tree based on `9892a8b7a138ba916c2559cc42f5db843d756996`. The app uses its existing tool registry. UI searches, drafts, selections, pinned order and previews are local controls. A result appearing in a list never constitutes a completed operation.

## Checks for the next physical phone run

Use sample records. For each change, note the selected source ID, revision, post-action revision and readback after reopening. Do not copy private text, URLs, audio or credentials into the test report.

| Surface | Native workflow and recovery | Related operation or boundary |
|---|---|---|
| File tools | Find a document by title beyond the first 100 entries. Sort and switch types. Review an unavailable file and cancel import. Change a source during preview and check the stale action is rejected. | Workspace file tools and Notebook owners. Compare `halo_get_file_metadata`, `halo_note_get` and `halo_text_get` for the same selected records. Android supplies the picker and URI grants. |
| Sheets | Search by address, formula and displayed value. Select a filtered row after explicitly clearing its filter. Edit and save, then change the source elsewhere and check recovery. | The existing CSV editor saves against the selected revision. Compare `halo_sheets_analyze` before and after a save. Navigation and analysis do not save edits. |
| Photo Coach | Review a local transcription, correct a question, restore the original and try a failed handoff. Confirm no automatic retry. Check worksheet progress survives canceling a reset. | The intake owner controls camera and selected photo access. Keep child admission rules and explicit remote approval. Use `halo_study_current` and `halo_study_session_action` for accepted lesson state. |
| Checkout | Use a synthetic HTTPS URL. Try a query string, a long address, a fractional JPY quote and a valid decimal EUR quote. Edit or cancel review. Do not transact. | `halo_review_merchant_checkout` submits a review only. Preserve single consumption, adult revision, device unlock and explicit confirmation. No payment or receipt can be inferred from a browser handoff. |
| Wind Down | Select a preset and a custom duration. Start and stop sound. Confirm leaving the page stops playback, restores brightness and leaves quiet mode unchanged. | The host owns the sound and window. `halo_organizer_query` covers the agenda. A quiet focus session uses the separate Focus owner and requires its own access. |
| Search and pins | With no speech model, type first and open voice setup on demand. Check search, clear and show in toolbar without dispatch. Replace a pin, undo, then apply and reopen. | The current entry owns actions. Only actual registered controls may be invoked. Pin drafts use existing page settings and revision checks. |

## Baseline

A fresh Android 15 x86_64 emulator at 360 × 760 dp installed the prior debug APK. The base APK read back with SHA-256 `4F8919BB07827586C9BD2E9EBB6E443CC40E2F332AB727998D13F9E1FED99B8B`. The launcher opened. The Tools search reached Focus, and applying an eight-minute draft showed 08:00. Search and action sheets both initially displayed setup text before results on this device.

## Android 15 and regression results, 11 December 2026

The final debug build is `1.0-beta.1` (version code 3). The Gradle APK, `releases/halo-beta-phone.apk` and the installed base APK on the API 35 emulator all had SHA-256 `E061544AF9EB882ABEEDE4EB96808832BDE92DFD21593887277AE7C123050F34`. APK Signature Scheme v2 verified with the previous debug certificate. Both emulator upgrades used ADB replacement installs and retained app data.

- All 320 checks in 49 selected suites passed with zero skips. They include document owner tests for heading insertion, source revision checks, restoring read and edit positions and export at double font size.
- The runtime audit counted 51 enabled skills and 388 tools with no orphans, unresolved references, duplicates or permission mismatches. The 87 new string keys and their formatting arguments matched in the English, Latvian, Polish and Russian files.
- The first upgrade exposed search results immediately. Tapping the speech setup control showed and hid setup without requesting microphone capture. Sheets found B2 by address in a new sample table named BetaTrip. After saving 42, a cold restart and a Files lookup, row 2 column 2 still contained 42. Filtering to PDF showed the empty state and clearing filters restored the table. Searching for 42 in Sheets found B2.
- Replacing Studio with Sheets on the shelf first stayed in draft. Undo restored Studio. A second replacement followed by Apply persisted. The final upgrade retained both the pinned tool and B2.
- The first upgrade failed to start Wind Down sound. The final APK made Wind Down discoverable by searching for “wind” and fixed the initial static audio write. The five-minute timer reached 04:55, Android reported a started media track for Halo, Stop reset to 05:00 and Back ended a subsequent playback. No entries appeared in the emulator crash buffer. Host audio was disabled, so sound quality and physical speaker output were not assessed.
- The local gallery at `app/build/reports/halo-tools/index.html` combines five emulator views from these checks with 19 synthetic Compose previews. The emulator was shut down after testing. No physical phone appeared over USB or wireless ADB. Physical camera capture, microphone input, merchant authentication and real provider calls were not exercised.

## Physical phone check, 11 December 2026

The Xiaomi 2406APNFAG running API 37 subsequently connected over USB. A replacement install preserved app data. The SHA-256 of the installed base APK matched the Android 15 build above (`E061544A…050F34`). Launch through the existing Night Mint alias returned success in 1,029 ms. The accessibility tree showed the Tools shelf, workspaces and pin controls. The app process had no entries in the crash buffer at that check. The foreground changed during the session. No sample documents were written on this phone.

## Files and Sheets handoff

The local Files index and Sheets library intersect the active workspace with single-block CSV note IDs. The index never reads the cell contents. File names and MIME types can identify external CSV sources, which still require an explicit copy. Editable sheets use their current note revision and the full workspace version when opening. An archived or stale source must be reopened before use.

| Workflow | Canonical operation and expected readback |
|---|---|
| Choose Inventory, cancel, then create a named sheet | Only Create calls `WorkspaceTextDocuments.create` through the same owner as `halo_text_create` with CSV headers and one empty row. Read the resulting note ID and revision using `halo_text_get`. |
| Append a row and a column | `halo_text_edit` uses `add_row` or `insert_column` with the current revision and zero-based column index. Inspect the returned revision and verify the preceding cells survive. Reject stale and over-capacity changes. |
| Undo, redo and reopen from Files | `halo_text_edit` uses `undo` or `redo` with the latest revision. History is session-scoped. Reopen the saved document after restart to verify content. Never retry an uncertain edit. |

These are existing WorkspaceFileTools operations under the same registry descriptors, storage permissions and assistant policy. Filters, template previews, selection and scrolling are local UI state. A route activation does not imply a save. Actual spoken and provider-backed acceptance of these workflows remains NOT_RUN.

### Verification of the Files and Sheets batch, 11 December 2026

The debug APK and release copy matched SHA-256 `1CACD43D67094304339D1D94E4BA07F03D6896EFCE4A4822A6440617FFDB4235`. APK Signature Scheme v2 verified with the same debug certificate. Windows restarted after packaging. The resumed Gradle invocation reused that package and passed all 341 tests across 51 selected suites with no skips. The audit counted 51 enabled skills, 388 tools and zero orphan, unresolved, duplicate or permission mismatch findings. All 52 keys and formatting arguments in the file workspace resource file matched across the four locales.

- **Physical phone.** An in-place install and installed base APK checksum succeeded on API 37. The Night Mint launcher returned success with a 646 ms warm start. The foreground moved away from Halo. No fatal crash entries appeared for the running Halo process during the checks. The following edits ran only on the emulator.
- **Android 15 emulator at 360 × 760 dp.** The installed checksum matched. The Spreadsheets filter found BetaTrip and opened it directly with 42 still in B2. Back restored the filtered library. Creating BetaStock from Inventory produced Item, Quantity and Price. Adding one row and one column reached D3. Undo removed column D while retaining C3, and Redo restored D. Saving Shelf in D1 survived a forced stop and cold launch. The original columns and D3 were still present. Opening the sheet through its details also returned to the same details page on Back. No fatal entries appeared for the running process.
- **Remaining UI issue.** After redoing the last column on the narrow emulator, D1 became selected but the grid stayed at the earlier horizontal offset. Edit D1 remained available in the navigation strip. Swipe horizontally to see the cell. Add a regression for restoring a column outside the viewport in the next UI batch.
- **Local evidence.** The gallery now includes eight emulator captures and 19 Compose previews. The emulator was shut down. Physical editing, speech and live provider acceptance remain unverified for this batch.

## Assistant verification

Keep each typed and spoken test on the same permitted source. Compare the final recognized operation, policy outcome, owner receipt and persisted result. A UI check or a registration audit does not verify speech recognition, cloud access or a write. Never replay a checkout handoff or an uncertain write to collect evidence.

| Workflow | Local typed | Local speech | Power typed | Power speech | Physical readback |
|---|---|---|---|---|---|
| Find a CSV, inspect and check the edited data | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Correct a worksheet and resume the selected lesson | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| Review tomorrow’s agenda and check Focus status | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
