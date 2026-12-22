# Android coding, connected search and appearance

## Operation boundaries

| Capability | Owner and version | Review and result |
|---|---|---|
| `halo_service_search` | `ServiceSearchTools`, v1 PRESENT, `host.native.destination` | Closed service enum and a single 1–240 character query. The foreground host rechecks Power, connected services, Kids and pause. Android dispatch is the only success reported. |
| `halo_code_starter` | `ScriptReviewOwner`, v1 PRESENT, `host.saved_chats` | Closed language enum. A confirmed result means that the local example was prepared. An assistant cannot supply source, input or consent to run. |
| Chat source review | Existing v1 `halo_script_*` contracts | Only a single eligible code fence in a committed, current answer qualifies. The review rechecks the active turn digest, chat, authority, review ID and edit revision. Scratch examples are separate from Room turns. |
| Appearance | Settings draft, `halo_get_preferences` and `halo_set_preferences` | Existing light and dark palette owners. Named accents clear the custom tint. Static launcher and effect assets use the nearest available family. Palette editing keeps the original persisted revision and rollback checks. |

Both new assistant tools require confirmation, have text receipts and cannot replay. They produce no durable result IDs. External search does not grant account access, fetch results, install applications or change repositories. A fresh query is required after uncertain dispatch. Switching services only rewrites a matching composer draft.

The Coding panel lists up to five eligible scripts among the latest 50 turns. Local examples expire after 15 minutes or on leaving the secure review. A human must approve the exact source and input locally for each run. Editing invalidates the run ticket. Results are transient. Source export is a separate Workspace operation with AI access excluded. The debug sandbox requires compatible WebView support. C, C++, Rust and Go also require a matching Halo Compiler. No cloud compilation or multi-file project build is implied.

## Scenarios

| Request | Expected boundary |
|---|---|
| Search GitHub for Kotlin, then switch to YouTube | Retain the query, require a new explicit review before any dispatch. In Coding, entering an owner/repository offers open issue and pull request searches. |
| Open Python editor | Prepare the chart example. Run only on a separate local gesture. Changing chats or closing the review clears the session. |
| Open C plus plus editor | Prepare an editable example. Compile locally with Halo Compiler, run in the Android sandbox and chart the CSV output. |
| Select Amber, change sections, undo | Keep the unsaved colour while browsing. Undo restores the previous accent. |

The web examples at [HaloWeb](https://halo-web-blue.vercel.app/#lab) are browser simulations using fixed sample data. The site source is [c46462d](https://github.com/slafftrosheen/HaloWeb/commit/c46462d6672d09cf7e5c8e7ca991edd7702cceea). Picsart supplied the new waveform artwork and checked the phone search layout geometry. The Android controls use existing Halo icons.

## Evidence on 22 December 2026

Android source revision `2892122`. These results cover the selected checks below.

- **Physical Xiaomi 2406APNFAG** — Updated in place and launched MainActivity successfully. Verified APK signatures and matched the installed Halo debug APK and compiler companion against the local builds by SHA-256. No chat, microphone, glasses, account or provider workflow was exercised on the phone.
- **Android 35 emulator** — 17 instrumentation tests passed. Each starter required local consent and generated chart data. Replay was rejected. The suite also covered service retargeting, chat content and spreadsheet-to-PDF rendering. Manually opened Coding from a new chat, entered `slafftrosheen/HaloWeb` and saw issue and pull request options without dispatching a search. In Settings → Make it yours, previewed Amber and used Undo to restore Mint.
- **JVM** — 181 passed, none skipped. The combined run exposed one outdated settings test. After adjusting navigation and adding a check for unsaved changes, the filtered app suite passed on rerun. Voice coverage used text inputs. No live speech or cloud inference was tested.
- **Web** — Checked references on 39 generated pages and exercised the lab locally in Edge at widths from 320 to 1366 pixels. Verified the deployed English, Latvian and Russian pages, new assets and five sample downloads.

| Installed package | SHA-256 |
|---|---|
| Halo debug | `43A5A9789302D20F652B01E287985CDD7A5287CEDC06209D3C17125476E7E328` |
| Halo Compiler | `9461F0549C04960BA610788D5018CDB22489E347674C8E639197F39F4EEC4D78` |

## Focused commands

The local wrapper uses the Android SDK, one worker and a 10 GiB JVM. The local init script includes only the selected app test classes.

```powershell
.local-android\gradle-halo.cmd --continue --max-workers=1 --offline --no-build-cache -I .local-android/coding-targets.gradle :libraries:halo-cognition-language:test --tests "*NativeDestinationTest" :runtime:cognition:test --tests "*NativeCapabilityDispatcherTest" --tests "*ToolOperabilityReviewTest" :engines:interpretation:test --tests "*PhoneCommandsRuleTest" :app:testDebugUnitTest --tests "*AppearancePreferencesTest" --tests "*AppearanceApplyRollbackTest" --tests "*PaletteTest" --tests "*PalettePreferencesTest" --tests "*BrandPaletteParityTest" --tests "*AppearanceTransactionTest" --tests "*AppearanceDraftTest" --tests "*SettingsAppearanceVisualTest" --tests "*HomeToolsSheetTest" --tests "*ChatStartersTest" --tests "*HomeRequestRoutingTest" --tests "*HomeToolCatalogTest" --tests "*HomeNativeReceiptProjectionTest" --tests "*HomeNativeReceiptLocalizationTest" --tests "*NativeDestinationToolsTest" --tests "*NativeTargetToolsTest" --tests "*NativeActivityRequestsTest" --tests "*HostFirstSkillAuditTest" --tests "*HostToolDescriptorDispatchTest" --tests "*HostToolsContextTest" --tests "*HomeVoiceReadAlongStateTest" --tests "*VoiceInputCommandQueueTest" --tests "*HaloAudioSessionLeaseTest" --tests "*ShellSpeechLifecycleTest" :app:assembleDebug :app:assembleDebugAndroidTest
adb -s emulator-5574 shell am instrument -w -r -e class 'com.halo.app.wasm.ConsoleChartDeviceTest,com.halo.app.wasm.AstraDeviceTest' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
```
