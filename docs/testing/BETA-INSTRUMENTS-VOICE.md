# Instrument and speech verification

The workspace is based on `9892a8b7a138ba916c2559cc42f5db843d756996`. This round uses only automated checks and an Android 15 emulator. No personal phone, stored account, microphone recording or private chat is part of the test.

## Functional checks

| Workflow | Owner and checks |
|---|---|
| Restore a selected column | In a narrow sheet select D1, undo adding the column and redo it. The restored cell should be visible without horizontal input. Repeat for an appended row. A different selection or an ordinary edit must not force a scroll. The grid preserves existing filters. `WorkspaceTextDocuments` guards `halo_text_edit` against stale revisions. |
| Find and use an instrument | Page the quick controls or swipe, then use Find an action and Show in toolbar. Only tapping the actual action should dispatch it. A selected pane must be reachable at large text sizes. Page position is presentation state. |
| Convert and continue | Convert a metre to feet, select another equivalent and transfer the operand to the calculator. Compare the number with `HaloCalcEngine.convert` and `halo_calc_convert`. Comparisons are local and exclude currency. Switch panes and return. Change a plotted expression and verify the stale graph disappears. Test invalid bounds and reset the range. |
| Choose a voice | Load the catalog, search by name or ID, cancel and confirm the saved selection is unchanged. For long lists, combine entries with matching model IDs across `halo_openrouter_speech_status` pages until `nextOffset` is null. Restart on a source version change. `OpenRouterSpeechControl` requires Power mode and a current revision and source version for an approved change. Saving does not play audio. |
| Diagnose provider failures | System Check distinguishes configuration, authentication and an actual answer. Compare an expired credential, DNS failure, TLS failure and timeout. Check that the panel only shows mapped errors and HTTP status. Keep paid generation consent, the host dispatch policy and all existing profile, foreground and adult checks. Never replay a write after an uncertain result. |

The tool contracts stay on the registry's supported version 1. Voice search, grid positioning, graph draft recovery and instrument pages are local presentation controls. Provider generation and voice previews use their existing explicit test owners. The diagnostic UI ties playback state and Stop to its own test transaction.

## Provider evidence

Automated, unauthenticated HTTPS checks from the development machine returned 200 for the public OpenRouter model list (464 entries), 200 for speech (49) and 200 for transcription (39). The key check and empty chat and transcription requests returned 401. The empty speech request returned 400. No prompt, user audio or credential was sent. The responses establish transport reachability only.

The public speech catalog contained models with 239 and 502 voices. The old 200-voice limit caused the entire catalog to fail. The adapter now bounds individual listings independently while keeping the response byte cap. Its unit suite replayed the saved public response through MockWebServer with a fixture key. All 49 models loaded, with 502 voices on the largest listing. The tests also cover stale configurations, missing authorization, cancellation, malformed audio, missing selection and large-page readback. The 289 tests across the SDK, AI engine, OpenRouter, ElevenLabs and Sherpa modules passed.

## Installed candidate

The debug-signed phone APK at `releases/halo-beta-phone.apk` matched the package installed on the API 35 emulator. Its SHA-256 was `b48aa97dbf3eed78e450d15a4fb8a19ba909f9f55112f54cb3303cc09abbd295`.

All 470 selected app tests passed across 76 suites, including document scroll restoration, tool workspaces, model selection, speech and cloud error handling. Together with the five supporting modules, 759 targeted checks passed with zero skips.

| Emulator check | Observed result |
|---|---|
| Restore an offscreen column on a 360 dp display | Undo removed column E. Redo brought the full 192-pixel-wide E1 cell into view. |
| Restore a row below the viewport | Appended rows to A8, scrolled back to the top, confirmed A8 was outside the viewport, then tapped Undo and Redo. A8 reappeared at its full 96-pixel height without another swipe. |
| Browse sheet tools | Moving to the next toolbar page exposed more actions and preserved the selection. |
| Decode speech audio | The isolated MP3 decoder test passed. An earlier concurrent run timed out during Android process startup. |
| Transcribe offline | The on-device Whisper Tiny provider recognized both “calculator” and “time” in the locally synthesized fixture. |

The screenshot gallery under `app/build/reports/halo-tools/` includes sheet restoration, instrument navigation and calculator flows.

The Hugging Face revision metadata matched the pinned file size and SHA-256 for all 16 LiteRT catalog artifacts checked. The publisher listed Gemma 3 270M, Gemma 3 1B and both Gemma 3n variants as gated. An anonymous 32-byte download request returned HTTP 401 for both Gemma 3n variants. Both public Gemma 4 variants returned HTTP 206 with the requested bytes and the expected total length. These probes cover catalog identity and download access. Model loading requires a separate runtime check.

The additional model verification run passed 41 checks with zero skips, bringing the batch to 800 app and provider checks. Halo's LiteRT downloader fetched the full public SmolLM2 135M artifact and checked its byte count and hash. The speech installer fetched all three Whisper Tiny files from the Hub, verified their hashes and reused the installation on a second run with network access disabled by policy. The remaining checks covered catalog integrity, credentials, redirects, interrupted transfers and resuming downloads.

To repeat the two live transfers from the project root on Windows, set `HALO_TEST_PUBLIC_DOWNLOAD=1` for the Gradle process. The tests download about 247 MB in total and use temporary directories.

```powershell
$env:HALO_TEST_PUBLIC_DOWNLOAD = '1'
.\gradlew.bat :providers:litert:testDebugUnitTest --tests '*LiteRtPublicDownloadSmokeTest' --rerun :providers:sherpa-stt:testDebugUnitTest --tests '*WhisperPublicDownloadSmokeTest' --rerun
```

## Offline speech fixture

Use an API 35 x86_64 AVD with Halo's debug APK. Put the three Whisper Tiny files at the revision pinned in `SherpaSpeechModelCatalog.kt` in a separate fixture directory. Build the matching `:app:assembleDebugAndroidTest` package and run the following from the repository root with Windows PowerShell and an English system voice.

```powershell
.\scripts\verification\test_emulator_speech.ps1 -Serial emulator-5572 -FixtureDirectory .local-android/voice-fixture
```

The script verifies the emulator and SHA-256 digests, synthesizes an English phrase locally and stages 16 kHz mono PCM in app cache. The test verifies the model again and calls Halo's Sherpa provider. Recognition must contain both requested keywords. It does not configure a voice, exercise the microphone, dispatch a command, or prove audible output.

Live authenticated generation, billed transcription, cloud synthesis, microphone input, human listening and end-to-end voice assistant acceptance are **NOT_RUN**.
