# CyanBridge and the Android glasses sample

This is a feature comparison for Halo on Android. A working screen or a successful simulated exchange does not qualify a device. No physical pair was available for this pass.

## Sources and scope

- [CyanBridge Android app at 89b745c](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/tree/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge) informs the feature list. Key references include the settings controller, recording controls, device information reader, button questions, controls guide, media sync, low-battery warning and per-family adapters.
- [GlassesSDKSample MainActivity at f76a8bf](https://github.com/ebowwa/HeyCyanSmartGlassesSDK/blob/f76a8bf40928d96387d1cc28984e7a29a9cd7ad1/android/GlassesSDKSample/app/src/main/java/com/sdk/glassessdksample/MainActivity.kt) supplies the fifteen sample controls below. The sample and CyanBridge are separate applications.
- Wire definitions come from the [vendor evidence](../../../research/evidence/vendor), including the Android guide, SDK dated 2025-07-23, QCSDKCmdCreator.h and QCVolumeInfoModel.h. See [LargeDataHandler](../../../drivers/heycyan/forensic/jadx/com/oudmon/ble/base/communication/LargeDataHandler.java), SyncTime.getSubData, DeviceInfoResponse, VolumeControlResponse, GlassesAiVoiceRsp, GlassesWearRsp, GlassesTouchSupportRsp and GlassModelControlResponse. Previously captured A2 packets underpin recording and inventory replay tests. No third-party app binaries or credentials were added.
- The production session and the developer raw capture workflow remain separate. Discovery never sends the new settings queries. Unsupported or malformed replies cannot enable a setting.

## Android sample checklist

| Sample control | Halo path | Scope |
|---|---|---|
| Scan | Devices → Add device | Select a supported accessory explicitly. A name alone does not establish protocol support. |
| Connect | Saved glasses → Connect | Wait for the selected session to be ready. |
| Disconnect | Disconnect or Forget | Ordinary disconnect keeps pairing. Forget is separate and reviewed. No promise of a vendor account unbind. |
| Add listener | Connected session | Halo subscribes as part of the driver lifecycle. Reports include battery, storage warnings, voice, image and volume events. The sample's debug listener is not a user toggle. |
| Set time | Device information → Sync glasses clock | Explicit confirmation sends local time, supported time zone and SDK language. This reports transport success only. Check a new photo timestamp. |
| Version | Refresh device info → Device information | Bluetooth and Wi-Fi firmware and hardware fields when present. Reject inconsistent length fields. |
| Camera | Capture → Take photo | A shutter request does not prove a file was stored. Check media counts or browse originals. |
| Video | Capture → Start / Stop video | Manual or timed. Check the acknowledgement and the saved file separately. |
| Record | Capture → Start / Stop audio | Same timer and session rules. Independent of Halo's phone recorder. |
| Thumbnail | Capture → Quick preview | Review the small Bluetooth image before use. Choose an original over Wi-Fi for document work. |
| BT | Sound → Connect audio | Classic Bluetooth pairing and selection remain separate from control BLE. Connection does not prove audibility. |
| Battery | Refresh device info | Charging, percentage and age. Low charge warns before transfer at 15% or below when recent and unplugged. |
| Volume | Device information | Three channels with the device's limits, levels and active mode. A volume update never changes Android phone volume. |
| Media count | Refresh media counts | Unsynced photos, videos and recordings. This is not a list of every file on storage. |
| Data download | Browse files → filter → select → import → Copy to Gallery | Choose the Wi-Fi peer and review the exact batch. Up to 16 selected files per operation. Gallery export of a compatible saved image or video is opt-in on Android 10+. No automatic public copy or source deletion. |

## Additional controls and limits

- **Read glasses settings** requests the hardware feature report, voice wake, supported wear detection and volume. A setting appears only with a usable reply. The device's translation capability flag is informational. Phone translation works independently. A change targets one setting, needs confirmation, requires the original connection and a fresh sample, and checks for a subsequent matching report. Read again after an unconfirmed change. A wake change can activate the glasses microphone. It leaves phone wake preferences alone. Wear detection configuration is separate from the current worn state.
- **Recording length** offers manual, 15 or 30 seconds, and 1, 3 or 5 minutes. Halo schedules one stop request after an acknowledged start. Keep Halo open and the same pair connected. A disconnect, another recording, an app exit or a missed acknowledgement can prevent the stop. Check the glasses and stop manually if necessary. The glasses may stop earlier. Device duration fields are displayed when reported. This does not write firmware duration or angle settings.
- **Glasses status** works as a typed or final spoken request through the device information tool. It uses the paired sample, rejects stale readings and returns only recent levels, pending counts and warnings. It does not start a scan or expose identifiers. For missing data use the two refresh actions in Devices.
- **Phone tools** links to live captions and meeting notes, two-way translation, Scan, magnifier, album and Planner. Record uses the phone input path. Photos can continue from Library into Scan. These links do not route a third-party camera or microphone automatically.
- **Copy to Gallery** rechecks the current workspace version, adult access, foreground, lock and private-library claims. The export validates media type and SHA-256 before making a pending MediaStore item visible. Gallery apps and backup providers can access a published copy. Audio and unsupported files stay in Library.

## Camera preview, local AI and background import

See [Live preview and background transfer](LIVE-AND-SYNC.md) for supported transports, user steps, test boundaries and device acceptance checks. These are explicit, local camera and file actions. A chat request, an advertisement or a voice wake event cannot start them.

### Local inspection and transfer controls

The [camera and transfer guide](LIVE-AND-SYNC.md) covers local code detection on still and live samples, reviewing a single eligible original, and stopping automatic copy after a quiet interval. Frame uses the documented selection of camera parameters with a single exposure. No additional HeyCyan command or firmware capability is inferred. See the [app-wide comparison](../../engineering/ONEBOX-APP-MAP.md) for reuse in Scan and chat.

## Remaining differences from CyanBridge

| Area | Existing Halo path and remaining work |
|---|---|
| COLMI A2 / HeyCyan | Control BLE, Classic audio, single and repeated photo preview, original transfer, accessory mappings and review exist. Selected imports and session-based auto-sync use a foreground notification. Continuous RTSP lacks A2 evidence. Firmware duration and angle writes need authoritative Android payload evidence. Unattended discovery after a disconnect, hotspot fallback, custom link tuning, firmware OTA and vendor account operations have not been qualified or ported. |
| EyeVue, TuneBuds and Brilliant Frame | Halo has separate native adapters and device-specific supported actions. Phone tools are accessible independently. EyeVue and TuneBuds now feed an Android video player on supported networks. Both need real stream qualification. Live previews offer text collection, translation and scene recognition. TuneBuds adds selectable quality. EyeVue T, SK and Direct and TuneBuds have separate file transports that share the selection, background import and auto-sync UI with HeyCyan. Physical transfers need qualification. Brilliant Frame offers status, an optional orientation sample and a separately confirmed single-photo preview on qualifying connections. The user can also review and send a short result page to the Frame display. Frame file transfer and firmware updates remain outside this coverage. |
| MyVu, MoYoung W620, Meta Ray-Ban, Mentra Live, MemoMind and display devices | Family labels are not complete drivers. MyVu Star Air, Even G1/G2, NIMO and Xingyi AR99 support cannot be inferred from Android audio pairing. Obtain supported SDK access or protocol documentation per model, implement the transport and test with that model. |
| Assistant and automation | Halo already has provider selection, accessory actions, routines, local tools and capture review. CyanBridge plugin hosting, Tasker bridge, vendor live assistant sessions, a background photo diary, walking assistance and every hands-free or always-on mode are not reproduced. Phone tool links cover only the named tasks. |
| Data and services | Halo Library, notes and existing integrations do not imply compatibility with a separate app's knowledge sync, encrypted vault, model downloads, paid services or provider accounts. |

## Acceptance for the earlier controls and planner pass

1. Run the focused HeyCyan codec, capture replay, controller and host tests. Synthetic settings frames validate implementation against the SDK and cannot qualify firmware.
2. On a disposable emulator use GlassesControlsDeviceTest, GlassesGalleryDeviceTest and PlannerDeviceTest with the synthetic fixtures. Confirm cancellation, disconnected state, one approved change and failed publication cleanup. These tests have no live BLE peer.
3. On a consenting test pair, record firmware and SDK versions, confirm BLE and Classic route independently, read both refresh actions, compare with observed levels, change one setting and restore it. Check a new photo timestamp and each timed stop on the device. Exercise a dropped connection without retrying a write. Inspect originals and verify no unselected files were imported.
4. Verify the captured image through review, Scan, Sheets and PDF. Check microphone routing, actual spoken output and physical buttons separately. Repeat with each vendor model before claiming support.

## Assistant and device verification

Reviewed against the [interactive tool verification template](../../testing/AI-CONTROLLABLE-TOOL-VERIFICATION-TEMPLATE.md). Source is 507696c plus c28c8a8 for the descriptor contracts and registration tests. APK SHA-256 `887A6A9F3C3C8501A9B0DCEE0D8934D4DF75F357A810ED7A4CA991CCF52FF0DA`. Instrumentation SHA-256 `9A042DDC1BC42AE4B35D444A71D6404903C027BDE2A9FFFCD759512E43E92361`. Both packages use the Android debug certificate. Installed package hashes matched on the disposable API 35 emulator. The manual chat booking ran before the descriptor update. Both the persisted event and disconnected glasses response were checked again on the final APK.

| Workflow | On-device route on Android emulator | Durable result | Spoken and Power routes |
|---|---|---|---|
| Find 30 free minutes tomorrow morning | Typed query returned three numbered choices, scope and zone. The calendar provider fixture separately exercised busy reads. | Read-only. The latest matching native read receipt supplies the choices. | NOT_RUN |
| Book option two | Opened the second chip, entered a title, sent the draft, checked both times and approved. | One active Halo event, version 1. The 08:45–09:15 interval persisted after cold restart and disappeared from the next search. | NOT_RUN |
| Glasses status | Typed request while disconnected prompted connection and refresh. Tests exercised bounded session samples, stale and extra arguments and missing readings. | Read-only. No pairing or device identifiers returned. Live readings NOT_RUN. | NOT_RUN |

- Planner uses ToolOperability v1 through `halo_organizer_query` (workspace.read, QUERY) and `halo_organizer_create` (workspace.write, EDIT) with JSON results. Search is bounded to 15–240 minutes and 1–7 days, at most three options. Only a matching receipt in the same conversation binds a follow-up. Creation rechecks the phone-calendar scope, collisions and the 15-minute margin. The canonical Room owner guards the local write inside its transaction. The Android calendar belongs to a separate provider and can change after the busy read. No Android calendar write is part of booking. A missing or ambiguous suggestion requires another search.
- DeviceInsightTools uses ToolOperability v1 for `halo_device_info` (host.device.inspect) and `halo_battery_status` (host.battery.read), QUERY, a 4096-character text envelope and a host-issued glassesSample. With no sample argument the tool describes the phone. The glasses intent sends a bounded sample or an unavailable marker. Invalid and stale samples are rejected. Private device details stay out of the glasses result. A confirmed read has no authority to perform an action.
- Registry reviews for planner-free-times and glasses-status returned no problems. Both contracts declare TEXT and VOICE_FINAL. Review, workspace access, Kids, Private and Power policies stay with the existing owners. No external credentials, provider calls, microphone recordings or physical BLE tests were used for acceptance.
- Hardware actions require manual selection. Recording and detection can activate a microphone. Volume changes the real output. Clock writes affect timestamps. Gallery publication exposes content outside Halo. These direct controls are outside the assistant read contract. No automatic replay after disconnection or process death. Verify uncertain changes on the device before retrying.
- Focused validation covered 375 JVM tests and six Android instrumentation tests. Visual inspection included a low battery, recording presets, adjustable settings and the chat review. Gallery testing used a synthetic PNG, its checksum and a revoked test authorization. It did not use private user files or exercise a live transfer. The simulated command responder exercises the controller and UI without a radio.
- Discovery source review covered the default unfiltered scanner, explicit address selection, service/characteristic/descriptor inventory, MTU tracing, queued CCCD writes, raw RX/TX tracing, disconnect and failure capture paths. The runtime reader starts only for RUNTIME. No Discovery transport code changed. Physical verification of these paths is NOT_RUN.
