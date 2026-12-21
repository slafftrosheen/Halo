# Chat starters, Android actions, voice controls and chart review

Scope extends [the original capture and chart checks](ORIGINAL-SCAN-VERIFICATION.md). Local Android debug only. Live acceptance remains open.

## Ownership and operation contract

- Typed requests and final transcripts reach CognitiveSession and NativeCapabilityDispatcher. Only a direct user or microphone request at confidence 0.8 or higher can bind a chart follow-up. Commands embedded in a workflow never authorize it.
- `halo_sheets_chart`, ToolOperability v1, workspace.read QUERY, owner WorkspaceSheetReports. Registration and discovery use the existing file tools, the workspace skill and the production registry review. Closed arguments keep the exact CSV note ID, revision, column and 1–40 strictly increasing absolute rows. Optional focusRow is a zero-based absolute numeric row in those cells. The bounded JSON result echoes it along with the recomputed selection and decimal points. Existing previews without focusRow keep the original contract.
- “Highest point”, “previous point” and “read this value” work against a committed chart preview. Voice, tap, drag and accessible actions use the same plotted rows. Only the matching chat, turn and selection can supply a live position. Ties use the first matching point. A boundary or absent review requires clarification. A delta compares with the previous numeric point and names that cell. The UI leaves gaps at missing values.
- The host validates the reviewed plan, policy, family revision, source and numeric point again. It checks matching invocation, receipt and committed turn before rendering a focused reply. A failed, stale, excluded or ambiguous source cannot supply a new point. Restore access or reopen the sheet, select the cells and ask again. Opening the focused cell requests navigation only after verifying the current sheet revision. The gesture conveys no write authority.
- Chart inspection is read-only. Save, report status and export retain separate schemas, receipt checks, confirmation and replay policy. They reject focusRow. No new mutation, deletion or auto-retry. After interruption check Library or the original receipt. Ephemeral gestures are not replayed after process death. Committed previews can recover the verified focus from their receipts.
- The host owns session gestures and Android microphone permission. Stop, pause, finish and interrupt operate on the foreground session. A live recognizer or external capture retains its own end-of-input boundary. Replay requires the current spoken answer and its verified output route. A superseding stop or chat switch invalidates pending work. Existing direct-authority playback tools, cancellation, timeout, Kids, Private, Power and approval gates apply. No new microphone service, transport or Bluetooth command.

## Chat and Android handoff

- On device reuses the registered calculator, conversion, planner, library, places and room measurement actions. Only examples recognized by their original local operation can fill the composer. Editing one causes admission to be evaluated again. Ask AI appears when answers are configured.
- Apps offers eight editable drafts in English, Latvian, Polish and Russian. Document and photo picking, document scanning, browser, music, gallery, Google Tasks and sound recording use fixed destination IDs. The draft must resolve to the same deterministic destination in the shared command parser. Tapping a starter never sends a turn or launches an activity.
- The production registry exposes `halo_native_destination` (PRESENT, ALWAYS confirm, NEVER_REPLAY) and `halo_native_result` (QUERY) through `host.native.destination`. NativeDestinationTools and NativeActivityRequests own dispatch and receipts. Dispatch means Android received a request. A completed import requires evidence. Check the original requestId and returned objectId when applicable. Missing handlers, revoked permission, expired requests and cancelled activities require review before a new request.
- Apps & services filters existing Android actions by package, label and action. It filters connected trusted server tools by server and tool name and checks uniqueness across enabled tools before offering a draft. The search field is local UI state. It grants no permissions and performs no network search. Tool settings, refresh, confirmation, Kids restrictions and provider policy retain their original owners.

## Evidence

| Workflow | Local typed shell | Actual STT | Permitted Power typed | Power STT | Component evidence |
|---|---|---|---|---|---|
| Pause, interrupt and replay | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | JVM state and replay tests, API 35 narrow voice UI |
| Highest point → next point | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | Parser, binding, revision and receipt tests |
| Tap or drag → source cell → report | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | API 35 chart interaction and report reopen, JVM cell mapping |
| Local percentage | PASS, API 35 | NOT_RUN | NOT_RUN | NOT_RUN | Selected an editable starter, sent it, observed 15% × 80 = 12 with answer setup incomplete |
| Document picker review | PASS, API 35 | NOT_RUN | NOT_RUN | NOT_RUN | Declined the first request. Approved a new request on the repaired build and cancelled in Android without selecting a file |
| Apps & services | PASS, empty catalog | NOT_RUN | NOT_RUN | NOT_RUN | Opened from Apps and returned with Back. Search matching tested on the JVM |

Picsart checked schematic layouts for both chat starter panes, voice and charts at widths of 320 and 360 units. No collisions were found. Existing Compose icons, typography and color roles are reused. The layout check covers geometry only. No private captures, credentials or subscription traffic were used.

The initial focused gate on source `2f9583b` passed 19 runtime and 77 app tests with no skips and built both debug APKs. The additional chat request arrived during that gate. The second command covers the new work and repeats the shared registration audit.

Source `1e7b73b` passed 4 language and 44 app tests with no skips. All 20 instrumentation tests passed on the API 35 emulator. Coverage included the narrow voice panel, chart touch and accessibility actions, a sample image to sheet and PDF, slides, map pins, inline previews, Python, JavaScript and the Android compiler companion for C, C++, Rust and Go.

The installed app walkthrough exposed an opaque Android approval title and two Stop buttons with the keyboard up. The repair binds the confirmation to the reviewed destination and describes the Inbox copy for file selection. The composer yields Stop only when the shell already presents Stop. Finish and Interrupt keep a separate cancel action.

Final app source `31eae31` passed the 9 targeted repair tests with no skips and rebuilt both APKs. The fresh chat instrumentation test passed again. In the installed app, a document request showed one Stop control with the keyboard open. The approval named the document picker and stated that selected files go to Inbox. Approving opened Android DocumentsUI. Back returned to the chat. The receipt still reports unconfirmed completion after cancellation. No file was selected and a successful import was not tested.

On 2026-12-22 both debug APK package identities and signing certificates were verified. The installed base APK on HaloConsole35, the build output and the local phone installer payload matched SHA-256 `ED931F8CE2B46586A2E11B608722194D4175F318BFECE80675E2405E7D00206C`. The bundled Python and QuickJS assets and notices were present. The emulator companion matched the local x86_64 compiler APK. Local installer pins were refreshed. No APK is included in the repository.

The physical phone was offline. COLMI A2 transport, live microphone recognition and playback, real connected services and cloud responses were not exercised. Gemini authentication is unchanged.

## Reproduction

The local SDK wrapper runs offline with a single worker, a 10 GiB Gradle heap and a matching test class include list.

```powershell
.local-android\gradle-halo.cmd --continue --max-workers=1 --offline --no-build-cache :runtime:cognition:test --tests "*NativeCapabilityDispatcherTest" --tests "*SheetReviewCommandTest" --tests "*ToolOperabilityReviewTest" :app:testDebugUnitTest --tests "*AstraFlowTest" --tests "*WorkspaceSheetReportsTest" --tests "*HomeSheetReportEvidenceTest" --tests "*SheetSelectionTest" --tests "*ShellSpeechLifecycleTest" --tests "*VoiceInputCommandQueueTest" --tests "*HaloAudioSessionLeaseTest" --tests "*CompletedAnswerReplayTest" --tests "*NativeSpeechAdmissionTest" --tests "*ChatPlotTest" --tests "*HostFirstSkillAuditTest" --tests "*ShellPageActionsTest" --tests "*VoiceChartInteractionTest" --tests "*HomeVoiceReadAlongStateTest" --tests "*VoiceProviderControlsTest" :app:assembleDebug :app:assembleDebugAndroidTest
.local-android\gradle-halo.cmd --continue --max-workers=1 --offline --no-build-cache :libraries:halo-cognition-language:test --tests "*NativeDestinationTest" :app:testDebugUnitTest --tests "*ChatStartersTest" --tests "*HomeRequestRoutingTest" --tests "*HomeLocalActionsTest" --tests "*NativeDestinationToolsTest" --tests "*HostFirstSkillAuditTest" --tests "*HomeToolCatalogTest" --tests "*HomeNativeReceiptLocalizationTest" :app:assembleDebug :app:assembleDebugAndroidTest
.local-android\gradle-halo.cmd --continue --max-workers=1 --offline --no-build-cache :app:testDebugUnitTest --tests "*HomeComposerPriorityTest" --tests "*ShellOrbConsolidationTest" --tests "*HostFirstSkillAuditTest" :app:assembleDebug :app:assembleDebugAndroidTest
adb -s emulator-5574 shell am instrument -w -e class 'com.halo.app.wasm.OriginalScanDeviceTest,com.halo.app.wasm.AstraDeviceTest,com.halo.app.wasm.AstraPdfDeviceTest,com.halo.app.wasm.OfflineCommandDeviceTest,com.halo.app.wasm.ConsoleChartDeviceTest' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
adb -s emulator-5574 shell am instrument -w -r -e class 'com.halo.app.wasm.ConsoleChartDeviceTest#freshChatPreparesEditableOfflineAndAndroidRequests' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
```
