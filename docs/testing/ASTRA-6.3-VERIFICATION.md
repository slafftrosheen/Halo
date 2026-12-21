# Astra 6.3 · verification · 2026-12-21

Source `bbf07ffef4c361ab1973b2fabd31dc60cee86eed` · local debug only. No release qualification.

## Registered operations

`HostFirstSkillAuditTest` exercised the production registry with the interface62 bindings including all five IDs below. `registry.operabilityReport(featureBindings)` returned `[]`. ToolOperability v1 covers TEXT and VOICE_FINAL. Typed input and final transcripts share CognitiveSession. Registration alone does not establish approval or successful execution.

| Descriptor | Owner | Capability and operation | Contract |
|---|---|---|---|
| halo_sheets_analyze | WorkspaceFileTools | workspace.read QUERY | Exact CSV noteId and revision, column, header, calculation. Optional displayed and 1–40 rows. JSON includes skipped addresses, reasons and truncation flags. |
| halo_sheets_chart | WorkspaceSheetReports | workspace.read QUERY | One column, 1–40 strictly increasing absolute rows, optional BAR/LINE and labels up to 80 chars. JSON returns source and decimal points. |
| halo_sheets_save_report | WorkspaceSheetReports | workspace.write CREATE | Verified reviewTurnId, chart kind and exact source. JSON receipt includes reportId, reportRevision, created and recomputed source. |
| halo_sheets_report_status | WorkspaceSheetReports | workspace.read QUERY | Read original receipt after uncertain save. SAVED with ID and revision, NO_RECEIPT or UNAVAILABLE. |
| halo_battery_status | DeviceInsightTools | host.battery.read QUERY | Host-issued glassesSample tied to live connection, expires in five minutes. Text up to 1024 characters. No guessing or discovery. |

Closed argument checks and SheetReportContract schemas apply. “Построй график B2:B4” and “Сумма выделения” require a current sheet snapshot. Re-select one source after an ambiguous or stale request. “Сделай линейным”, “Назови Расходы” and “Сохрани в отчёт” use committed review evidence. An unsaved UI edit is local. Report refresh requires a manual confirmation and unchanged generated blocks. Row correction in Scan is a human review step. No separate assistant operation for refresh or OCR review. Existing halo_text_export requires a revision, explicit PDF comment choice and valid pages. No new delete operation.

The host checks workspace access, conversation policy, tool exposure and family state. Existing runtime approval, timeout, cancellation, Private/Power, lock and Android permission gates still apply. Reconnect for stale glasses data. Restore access or reopen a current source if unavailable. Camera dispatch does not attest delivery. On interruption inspect the receipt or library before any new action. No automatic retries of uncertain saves or exports.

## Acceptance

| Workflow | On-device typed | Real STT | Permitted Power typed | Power STT | Evidence |
|---|---|---|---|---|---|
| B2:B4 → line chart → report | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | Android component PASS. Synthetic request, 12/24/18, sum 54, Compose chart, report by returned ID after closing and reopening Room. |
| Refresh 54 → 63 and PDF | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | JVM PASS for comparison and manual text preservation. Android PASS for PDF bytes, provenance, page selection, stale export rejection and old file after refresh. |
| A2 battery and original photo → Scan | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | JVM expiry/reconnect and manual row parsing only. No live transfer or OCR. |

Android tests inject synthetic input into selected components. They do not operate the full shell by voice. Device tests use temporary IDs and check readback against the IDs returned by the domain owner. No personal data, recordings or credentials were used.

## Focused checks

- Picsart PASS for anonymized 360 dp mockups only. Layout lint and three pixel checks covered controls. Existing Halo glyphs reused. Device UI checks are listed separately.
- JVM PASS across the combined run and focused corrections. 21 language, 17 cognition and 101 app cases. Fixed repeat routing, nullable chart kind, blank search and Compose dex failure. Robolectric closed PdfDocument on the first page. Kept validation cases on JVM and ran the full write and readback assertions on Android. No full haloVerify.
- Android PASS for 16 instrumentation cases on emulator-5574 API 35 x86_64. App SHA-256 `3637DC3FDBB382D0947AE1209EB2E45112FE0413647F0B7BFB312476014BBE17`, tests `F36E1EAFCFDF8EF062CF38C6BDADE788B86734A7D89F8DC2891B627F65B7A0A9`. Includes local Python, JavaScript, C, C++, Rust, Go and inline cards.
- The first visual check exposed repeated labels and an empty chat with IME open. Rebuilt only the app for these UI fixes. Final signed debug APK SHA-256 `7502163104E22A830ADE513AAFD14DEE2B59A9CC221C39D52E2E4902B600B753` matched both the local installer copy and installed base.apk. Final UI PASS for 360 dp English Assistant, suggestions with keyboard, Work → Tools, 130% font on Tools and Voice → dismiss recording permission → same tool shelf. Assistant collapses to a labeled accessibility icon at 130%. Inspected local screenshots and UI Automator. Full suites were not repeated on this UI revision.
- Live speech, physical phone, COLMI A2 button, microphone, output, camera, Wi-Fi and permitted Power NOT_RUN. No live provider requests. Direct A2 original → Scan handoff and full voice/UI parity remain open.

```powershell
# Task selections from the Gradle logs. Local init script restricted test discovery to the same app classes.
$gradle = '.\.local-android\gradle-halo.cmd'
$flags = @('--continue', '-Dorg.gradle.jvmargs=-Xmx10240m -XX:+UseStringDeduplication -Dfile.encoding=UTF-8 -XX:ActiveProcessorCount=6', '--max-workers=1', '--console=plain', '--offline', '--no-build-cache', '--init-script', '.local-android/astra-targets.gradle')
& $gradle @flags :libraries:halo-cognition-language:test --tests '*NativeCommandParserTest' --tests '*HaloScreenNavigationTest' --tests '*ReminderCommandTest' --tests '*ReminderTemporalValidationTest' :runtime:cognition:test --tests '*NativeCapabilityDispatcherTest' --tests '*SheetReviewCommandTest' --tests '*ToolOperabilityReviewTest' :app:testDebugUnitTest --tests '*AstraFlowTest' --tests '*WorkspaceSheetReportsTest' --tests '*HomeSheetReportEvidenceTest' --tests '*SheetSelectionTest' --tests '*PlannerV13Test' --tests '*HomeFeedFollowingTest' --tests '*ShellSpeechLifecycleTest' --tests '*VoiceInputCommandQueueTest' --tests '*HaloAudioSessionLeaseTest' --tests '*HeyCyanAudioPairingCoordinatorTest' --tests '*HeyCyanThumbnailDeliveryTest' --tests '*NativeSpeechAdmissionTest' --tests '*ChatPlotTest' --tests '*ChatTableDisclosureTest' --tests '*HostFirstSkillAuditTest' --tests '*ShellPageActionsTest' --tests '*ShellOrbCatalogTest' :app:assembleDebug :app:assembleDebugAndroidTest
& $gradle @flags :runtime:cognition:test --tests '*NativeCapabilityDispatcherTest.playbackControlsUseDirectAuthorityAndBoundChatForTypedAndFinalizedVoiceCommands' :app:testDebugUnitTest --tests '*AstraFlowTest' --tests '*WorkspaceSheetReportsTest' --tests '*HomeSheetReportEvidenceTest' --tests '*SheetSelectionTest' --tests '*PlannerV13Test' --tests '*HomeFeedFollowingTest' --tests '*ShellSpeechLifecycleTest' --tests '*VoiceInputCommandQueueTest' --tests '*HaloAudioSessionLeaseTest' --tests '*HeyCyanAudioPairingCoordinatorTest' --tests '*HeyCyanThumbnailDeliveryTest' --tests '*NativeSpeechAdmissionTest' --tests '*ChatPlotTest' --tests '*ChatTableDisclosureTest' --tests '*HostFirstSkillAuditTest' --tests '*ShellPageActionsTest' --tests '*ShellOrbCatalogTest' :app:assembleDebug :app:assembleDebugAndroidTest
& $gradle @flags :app:testDebugUnitTest --tests '*WorkspaceSheetReportsTest.pdfExportRequiresExactRevisionCommentsDecisionAndExistingPages' --tests '*HomeFeedFollowingTest.savedSearchNeedsOneTopicAndOnlyPreparesAnEditableDraft' :app:assembleDebug :app:assembleDebugAndroidTest
& $gradle @flags :app:assembleDebug
adb -s emulator-5574 shell am instrument -w -e class 'com.halo.app.wasm.AstraDeviceTest,com.halo.app.wasm.AstraPdfDeviceTest,com.halo.app.wasm.OfflineCommandDeviceTest,com.halo.app.wasm.ConsoleChartDeviceTest' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
```
