# Android, Maps and Gmail in chat

This extends [voice and interactive chat checks](VOICE-CHART-VERIFICATION.md). Local Android debug build.

## How to use it

- Start a chat and choose **Apps**. Pick **Directions**, choose walking, driving, transit or cycling and enter a place. A map card can also prepare directions using the selected pin coordinates. **Edit in chat** fills the composer. The sender reviews the request before dispatch. Try saying “Walking directions to Riga.”
- Choose **Gmail** to search by text, unread mail, attachments or starred messages. Example commands include “Show unread Gmail” and “Search Gmail for train tickets online.” A Gmail query is part of the chat draft and sent request. Mail previews stay in the secure viewer. The connected service requires Power mode, Google configuration and consent.
- Choose one document, several files or a photo. Send and approve to enter the Android picker. A live card tracks the exact import. “Check import status” reads the latest picker in this conversation. Closing the picker without a selection permits another draft. It never automatically repeats an action.

## Operation ownership and limits

Typed and final microphone requests use the shared language rules, CognitiveSession and NativeCapabilityDispatcher. The Android host owns the activity, picker callback and secure viewer. Registered ToolOperability v1 descriptors use host.native.destination. Production registration is checked by HostFirstSkillAuditTest.

| Operation | Reviewed input | Result and recovery |
|---|---|---|
| halo_native_map | NativeMapTools, directions, destination and closed travel mode | PRESENT. Power, connected services, foreground and user confirmation. A Maps dispatch cannot attest navigation or arrival. No replay. |
| halo_google_mail | GoogleMailTools and NativeGoogleMailActivity, one bounded query or message ID | PRESENT. Sensitive, foreground, Power, connected services, Android Google consent and manual review. Up to five previews. Authorization and mail contents stay out of tool results. No replay. |
| halo_native_destination | NativeDestinationTools, one fixed destination | PRESENT. Requires confirmation, no replay. Only a matching Android callback confirms an import. Partial or lost completion requires checking Inbox. |
| halo_native_result | NativeActivityRequests, latestImport alone or exact requestId | QUERY. Picker status is limited to the owning chat. The inline card also checks the interaction, prepared invocation, successful dispatched receipt and committed turn. No file names or content in the status. |

Picker receipts are bounded and process-local. A lost or expired receipt reports unknown. A newer request never resolves to an older successful import. For an unknown outcome, check Workspace before requesting another import. Existing confirmation, family, private mode, access policy, cancellation and timeout owners remain in force. No BLE or provider authentication changes.

## Results on 2026-12-22

Source `43575797defbe1f03e3836680a7fbbaecb961a12` passed the combined Gradle run. The 130 JVM tests included 5 language, 15 runtime, 15 interpretation and 95 app tests. No failures or skips. Both APKs built. All 15 instrumentation tests returned success on the API 35 x86_64 emulator with the matching compiler companion.

| Workflow | Local typed or touch | Simulated final transcript | Actual STT | Live Power or external service |
|---|---|---|---|---|
| Directions | PASS, manual transit editor, pin and draft tests | PASS, Polish walking directions | NOT_RUN | NOT_RUN |
| Gmail | PASS, unread filter draft | PASS, unread and search intent routing | NOT_RUN | NOT_RUN |
| Import status | PASS, actual Android picker, cancellation, typed check, retry, successful import and Workspace Inbox | PASS, rule and dispatcher | NOT_RUN | NOT_RUN |
| Multiple files | PASS, command and native intent only | Parser coverage only | NOT_RUN | NOT_RUN |

The emulator walkthrough used a synthetic text file. The cancelled card and the newer saved card remained distinct. **Prepare another request** filled the composer and a separate confirmation opened DocumentsUI. **Open Workspace** showed the selected file in Inbox. An earlier session's unavailable receipt stayed unknown after restart.

Instrumentation also covered inline maps, slides, HTML and file page changes, narrow voice controls, inspected chart values, PDF reopen and Android C, C++, Rust and Go compilation. The Gmail and Maps checks exercised drafts only. No account login, cloud generation, navigation or private mailbox read was performed.

Verified the app and test APK signatures and package names. The main APK, local phone installer payload and emulator package matched SHA-256 `51402DD7EA8E2A7D57B2C6C42BA752BFA3853142E7AE7AE6A0D8ECD188E39DF1`. The bundled Python and QuickJS assets and notices were present. Updated the two local installer hash pins. The physical phone was absent from USB and ADB discovery. Phone installation, live microphone and COLMI A2 testing remain open.

## Checks

Picsart layout checks found no collisions in schematic service editors at widths of 320 and 360 units. This is a geometry check. No private content or new artwork was needed.

The local SDK wrapper runs offline with one worker, a 10 GiB heap and matching app test class filters.

```powershell
.local-android\gradle-halo.cmd --continue --max-workers=1 --offline --no-build-cache :libraries:halo-cognition-language:test --tests "*NativeDestinationTest" :runtime:cognition:test --tests "*NativeCapabilityDispatcherTest" --tests "*ToolOperabilityReviewTest" :engines:interpretation:test --tests "*PhoneCommandsRuleTest" :app:testDebugUnitTest --tests "*ChatStartersTest" --tests "*HomeRequestRoutingTest" --tests "*HomeToolCatalogTest" --tests "*HomeNativeReceiptProjectionTest" --tests "*HomeNativeReceiptLocalizationTest" --tests "*NativeDestinationToolsTest" --tests "*NativeTargetToolsTest" --tests "*NativeActivityRequestsTest" --tests "*HostFirstSkillAuditTest" --tests "*HostToolDescriptorDispatchTest" --tests "*HostToolsContextTest" --tests "*HomeVoiceReadAlongStateTest" --tests "*VoiceInputCommandQueueTest" --tests "*HaloAudioSessionLeaseTest" --tests "*ShellSpeechLifecycleTest" :app:assembleDebug :app:assembleDebugAndroidTest
adb -s emulator-5574 shell am instrument -w -r -e class 'com.halo.app.wasm.ConsoleChartDeviceTest,com.halo.app.wasm.AstraDeviceTest' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
```
