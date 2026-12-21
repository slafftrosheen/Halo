# Halo original capture, sheet review and PDF · 2026-12-21

Source `013b025d3d485c32139917f1b7f1d6c5bf625356`. This adds evidence to [Astra 6.3](ASTRA-6.3-VERIFICATION.md). Live acceptance remains open.

## Operations and boundaries

* The production registry audit in `HostFirstSkillAuditTest` includes the capture operations alongside the sheet operations. ToolOperability v1 uses the existing CognitiveSession TEXT and VOICE_FINAL paths.
* `ContextualCaptureController` owns `halo.capture.review`. Read `halo_capture_review_status` (QUERY, empty arguments, ACKNOWLEDGED) before acting. “Save this original and open it in Scan” uses `halo_capture_review_save` (CREATE) with the exact captureId and assetId and optional boolean openInScan. The latter must run locally when true and requires an ORIGINAL. Discard (EDIT, `halo_capture_review_discard`) still only releases the pending review. Closed JSON results contain bounded IDs, dimensions, quality, availability and status. CONFIRMED with objectId and SAVED_SCAN_REQUESTED proves the local save and navigation request only.
* A user selects and transfers the original through the existing device file flow. Reconnect and reselect if the source is missing or ambiguous. A thumbnail cannot stand in for an original. Transport, device deletion and discovery are unchanged. Existing Android permissions, approval, role, lock, pause, Kids, workspace, conversation and Private/Power restrictions apply. Resume with a current review after restoring access. Runtime cancellation, timeout and uncertain-write handling remain in force. Check Library or the report receipt before any new action. No automatic replay.
* Scan verifies the active note, owned image attachment, policy and SHA-256 before local OCR. Recognition uses the bundled Latin recognizer. The user reviews untrusted numbers, corrects rows, chooses the header and value column, then confirms creation. `WorkspaceTextDocuments.createReviewedScan` rejects formula input, checks the source again and records the local sheet, original identity, selection, initial revision and unique request in a transaction. The confirmation gesture has no remote bypass. A failed or interrupted import should be reconciled in Library.
* `halo_sheets_analyze` and `halo_sheets_chart` (workspace.read QUERY) bind the current sheet, revision, column and at most 40 selected rows. Try “plot B two through B four” or “построй график с би два по би четыре”. Re-select stale or ambiguous ranges. The inline inspector changes presentation only. The latest visible style can follow the same chat, turn and exact selection. `WorkspaceSheetReports` recomputes data for `halo_sheets_save_report` (workspace.write CREATE) and supports `halo_sheets_report_status` (workspace.read QUERY). Use the returned reportId and reportRevision. `halo_text_export` requires the exact note revision, comment choice and valid pages. An intact generated chart can render as vectors. Edited chart text remains literal.

## Evidence

| Scenario | Typed local | Actual STT | Typed Power | Power STT | Component results |
|---|---|---|---|---|---|
| Save original and review rows | NOT_RUN | NOT_RUN | Local only for Scan | Local only for Scan | PASS. Injected a synthetic JPEG at wearable delivery. Saved the exact bytes, read them back by ID, ran ML Kit and checked four rows. Rejected thumbnail, stale ID, wrong hash, duplicate request and revoked access. |
| Plot B2:B4 and inspect values | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | PASS. 12, 24 and 18 total 54. Compose next action and plot tap selected B3 and B4. Report readback by ID after reopening Room. |
| Save report and export PDF | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | PASS. Exported page 1 using the returned reportId and reportRevision with comments off. PdfRenderer found the plotted bars. Separate tests covered stale exports and preservation of old files. |

Focused checks passed with 17 runtime and 78 app JVM tests, zero skips. The audit returned `registry.operabilityReport(featureBindings) == []`. Android instrumentation passed 18 tests on HaloConsole35, emulator-5574, API 35. A separate cold launch and typed time request returned an on-device answer. Work → Tools → HaloScan opened without granting camera access.

The new debug APK and test APK passed signing and package checks. The emulator's installed Halo SHA-256 matched `62556CAA6124D561AD45EF090653531A0473FF7F5AB337F00B10BFF959ADA818`. The emulator compiler matched `CF1ECD4B25F91C430762EFFE4C83CFF86C3FE8EA8346657DBCF3133156F4FDB8`.

The physical ARM64 phone on API 37 received the earlier Halo `7502163104E22A830ADE513AAFD14DEE2B59A9CC221C39D52E2E4902B600B753` and compiler `9461F0549C04960BA610788D5018CDB22489E347674C8E639197F39F4EEC4D78` via in-place installation with SHA-256 readback. USB disconnected before the new build was ready.

Tests use ephemeral fixture IDs and synthetic inputs. They do not operate the whole shell, an actual A2 radio, a microphone, or a live provider. No private media, phone serials or credentials are recorded. Picsart layout lint found no overlapping regions in the 320, 360 and 412 unit Scan and voice strip wireframes. This geometry check does not measure rendered Android text.

## Reproduction

The focused Gradle command used the local SDK wrapper offline with one worker, no build cache and an app test class include list matching the filters. After fixing a missing coroutine import in Sheets, the Android tasks were retried separately.

```powershell
.local-android\gradle-halo.cmd --continue --max-workers=1 --offline --no-build-cache :runtime:cognition:test --tests "*NativeCapabilityDispatcherTest" --tests "*SheetReviewCommandTest" --tests "*ToolOperabilityReviewTest" :app:testDebugUnitTest --tests "*AstraFlowTest" --tests "*WorkspaceSheetReportsTest" --tests "*HomeSheetReportEvidenceTest" --tests "*SheetSelectionTest" --tests "*ShellSpeechLifecycleTest" --tests "*VoiceInputCommandQueueTest" --tests "*HaloAudioSessionLeaseTest" --tests "*HeyCyanThumbnailDeliveryTest" --tests "*NativeSpeechAdmissionTest" --tests "*ChatPlotTest" --tests "*HostFirstSkillAuditTest" --tests "*ShellPageActionsTest" --tests "*DeviceMediaToolsTest" --tests "*ScanPageFlowTest" --tests "*ScanPaperTextTest" :app:assembleDebug :app:assembleDebugAndroidTest
adb -s emulator-5574 shell am instrument -w -e class 'com.halo.app.wasm.OriginalScanDeviceTest,com.halo.app.wasm.AstraDeviceTest,com.halo.app.wasm.AstraPdfDeviceTest,com.halo.app.wasm.OfflineCommandDeviceTest,com.halo.app.wasm.ConsoleChartDeviceTest' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
```
