# HALO beta workflows, 15 December 2026

The working tree is based on `9892a8b`. The app and instrumentation APKs passed v2 signature verification using the Android debug certificate. The app APK, `releases/halo-beta-phone.apk`, Android 15 emulator installation and phone installation matched SHA-256 `509e307fe8d7ace59e78c6885effd82ff9357e4a0853054c5b1761afb96e52fe`. Only the update and package verification ran on the phone.

## What changed and how to check it

| Tool | Walkthrough | Evidence |
| --- | --- | --- |
| Calculator | Enter 6 × 7. Check the preview, press equals, then apply square root to the previous answer. Clear, undo and redo. | All 20 primary keys fit at 360 dp wide. The preview and committed answer both showed 42. The editor supports selection, grouping, paired functions and 40 steps of undo. Only equals commits to history. |
| Measure | Draw three sides of a rectangle measuring 4 m, 3 m and 4 m. Accept the suggested closing wall. Change wall two to 5 m, reset it and check undo and redo. | The 3 m suggestion produced 12 m² of floor space and 14 m around the walls. The edit opened a 2 m gap. Reset restored 3 m and undo and redo moved between three and four walls. The wall list and drawing share numbers. |
| Sheets | Import the sample below. Find formula errors. Open C3, clear and restore the old formula, then enter `=B3*2`. Select the option to edit C4 after saving. Search for `C4:B2`. | The preview showed 120, saving advanced to C4 and the error disappeared. The normalized B2 through C4 selection contained six visible numbers totaling 314. The summary identified B2 and C3 as the extremes. |
| Record | Open Record without starting capture. In the transcript tests, choose a page by time, follow playback, then change pages manually. Search within the selected speaker and trim. | The idle screen was checked on the emulator. Synthetic captions exercised page preview, speaker isolation, trim boundaries and manual paging turning off follow mode. Playback speed controls and the long transcript flow still need an audible walkthrough. |

```csv
Trip,Price,Total
Train,26,=B2*2
Food,60,=B3/0
Cab,28,=B4
```

The new controls have English, Latvian, Polish and Russian strings. The [local gallery](../../app/build/reports/halo-workflows/index.html) contains 12 native captures from the 720 × 1520 emulator. Picsart checked 2,657 pairs of anonymized label and icon rectangles with no reported collisions or off-screen rectangles. Those checks cannot detect repeated actions. The compact Record screen shows Start recording in both the recorder and the customizable shortcut bar.

## Voice, cloud and downloads

- Cloud speech checks validate the sharing choice, consent revision and setup before sending audio. Disabled sharing and a stale capture produced zero uploads in the test server logs. A fresh synthetic request returned Latvian text. Loopback covered 401, 402, 404, 408 and 429 responses, PCM playback data with mixed-case headers and an unavailable synthesis model.
- OpenRouter returned HTTP 200 for its public catalogs with 470 text, 50 speech and 40 transcription entries. The keyless chat check returned the expected 401. Successful chat, streaming and voice requests ran against a local test server. Signed-in provider acceptance remains unverified.
- Whisper Tiny and Silero VAD passed download integrity checks. Whisper decoded a prerecorded sample. Silero also resumed a partial transfer with HTTP 206. SmolLM2 resumed from 65,536 bytes and passed the final digest check.
- Gemma 4 E2B and E4B public sources returned the first 4 KiB and expected total lengths. An existing verified Gemma 4 E2B completed five CPU turns on the emulator in 4,115, 528, 565, 517 and 667 ms. Fresh full Gemma transfers and gated model authorization remain unverified.

## Assistant operations and acceptance

The ToolOperability v1 registrations remain in place. The editor gestures and previews use existing owners. No new assistant permission or background recording capability was added.

| Workflow | Registered owner and operation | Evidence and limits |
| --- | --- | --- |
| Calculate a localized expression | `HaloCalcEngine` via `halo_calc_evaluate` under `workspace.read` | `CalcEditorTest` exercised localized arithmetic through the registered owner. Preview is transient. |
| Check an outline or estimate | `HaloMeasurement` via `halo_measure_outline` and `halo_measure_estimate` under `workspace.read` | The geometry and editor tests cover gap, invalid lengths and cancellation. An estimate does not assert a saved Library item. |
| Read and correct a cell | `WorkspaceFileTools` via `halo_text_get`, `halo_text_edit` and `halo_sheets_analyze` under `workspace.read` or `workspace.write` | Edits target the selected document and revision. The UI can summarize a visible rectangular range. Assistant column analysis remains limited to literal numbers in one column. |
| Check or stop a foreground recording | `HaloRecordSessions` via `halo_record_status` and `halo_record_stop` under `host.record.foreground` | Status excludes transcript content. Stop requires the matching token and revision. A stop request does not prove a save. Transcript browsing stays inside the local viewer. |

The registered-feature review passed. End-to-end spoken requests, live microphone and loudspeaker checks, signed-in Power requests and process restart readback for these walkthroughs were **not run**. Recorded audio, synthetic captions and direct owner tests provide separate evidence.

## Build and regression results

One combined build packaged the app and Android tests. Three initial UI test failures were resolved in the test harness by checking disabled field semantics and opening Sheets through its toolbar. The app unit suite passed on rerun with no app rebuild. D8 warned about Kotlin metadata in an inlined grouping class in `LocalIntentClassifierPhoneTest` while packaging the test APK. The APK installed and instrumentation completed.

| Local suite group | Passed |
| --- | ---: |
| App | 570 |
| OpenRouter | 55 |
| LiteRT | 33 |
| AI error presentation | 15 |
| Sherpa speech | 5 |
| Tool operability | 2 |
| Total | 680 |

The 107 selected suites reported zero errors, failures or skips. Gradle reused unchanged module results. Android 15 API 35 on `HaloBeta35` passed 20 integration tests and one resident-model test, including Studio, workspace continuity, Canvas, speech, model transfers and cloud handling. The emulator crash buffer contained no HALO process crashes after the walkthroughs.
