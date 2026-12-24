# Live preview and background transfer

## Trying it in Halo

Open **Devices**, select the saved glasses and wait for a ready connection. On a camera-capable EyeVue or TuneBuds pair, choose **Live video**. Review the network change before starting. On HeyCyan, **Bluetooth photo preview** takes up to ten separate pictures, at least three seconds apart. The glasses may keep photos. Ask permission before photographing anyone.

For [Brilliant Labs Frame](../../hardware/BRILLIANT_FRAME_STATUS_ADAPTER.md), select **Frame photo**, choose 512 or 720 pixels and a sensor offset, then confirm one exposure. Keep still while Halo adjusts exposure. The preview shows transfer progress. No Wi-Fi is needed.

On TuneBuds, start with the device default. Low, balanced and high send different quality presets. Actual resolution and latency depend on firmware.

Once an image appears, **On-device AI** offers **Text** for printed Latin text and **Scene** for a possible image label. Choose **Translate** to read text with a source and target language. Recognized phrases use the offline phrasebook first. Otherwise, Halo translates up to six lines with installed models. If a pack is missing, the original text stays visible. Install the pack in Translate and try again. Latin text works best. All modes start off. Video is sampled every 2.5 seconds after the last analysis finishes. Photos are processed once each. Local recognition can be wrong. Camera text is displayed as data and cannot run a command. Select text to copy it. After a result appears, **Stop and review analyzed frame** uses that sample even if the glasses move. Without a result, review takes the current frame. The temporary review receives one JPEG. Use that review for a question or save. This step does not automatically send a frame to a provider. The review image is a preview, with no claim to original resolution.

Choose **Codes** for [local QR and barcode reading](../../engineering/ONEBOX-APP-MAP.md). On a video source with inspection, the first match holds the image while the stream stays active. Stop preview to end the camera session. On a still, Halo tries once per image. Confirm sensitive content before reading it. No result opens a link, joins Wi-Fi, goes to the Frame display or invokes the assistant. The same reader works on a phone scan and supported chat images and PDF pages.

Select **Collect text** for a moving camera or a sequence of stills. Tap the line count to review and copy up to 40 distinct lines in reading order. Matching ignores case and repeated whitespace. Each line is limited to 180 characters. Use **Find in text** to locate a line or **Show QR** for a short collection. The collection is temporary. Clear it to stop collecting or close the preview to discard it. Review still uses just the analyzed image. In a Frame photo, **Show on Frame** previews a [short display page](../../hardware/BRILLIANT_FRAME_STATUS_ADAPTER.md#reviewed-display-page) from the current result. Send only the page you choose.

On EyeVue and TuneBuds video or a Frame photo, choose **Inspect frame** to hold the last analyzed image or the current sample. Tap **Center 2×** to crop the central half of each dimension. Run text, scene or translation on that crop or send just the crop to review. **Back to preview** returns to the full view. The camera keeps streaming during video inspection. **Stop preview** closes the view. Leaving Halo, loss of the pair, a lock or a policy change ends the session. A request already delivered to the hardware may still finish. If the link drops, check the camera on the glasses before trying again. The preview has no audio, cloud analysis, recording or public broadcast. The Android preview dialog uses a secure window.

For an original, open **Browse files**. Choose the Wi-Fi Direct peer for HeyCyan or EyeVue Direct. Approve the glasses network for EyeVue T or SK, or the temporary phone hotspot for TuneBuds. Wait for the list, select up to 16 files and check the names. The EyeVue and TuneBuds browser closes after two minutes of inactivity. A confirmed transfer keeps the session alive. The background switch starts off for each batch. Enable **Continue in background**, allow notifications, then confirm the import. Keep Halo open through peer selection and the start of copying. Switch apps while the phone remains unlocked. Cancel in Halo or from the notification. Open Library to check completed items. **Review failed files** offers just the failed subset after a partial import.

For a single eligible photo, choose **Review selected original** to open a temporary capture. EyeVue and TuneBuds use the active file window, recheck the selected listing and require the downloaded JPEG to match its transfer digest and byte count. HeyCyan uses its existing original-photo coordinator. The separate Library import button still handles batches.

### Auto-sync

After **Browse files** connects to the selected peer, tap **Auto-sync** while the connection is still ready. Choose 5, 15 or 30 minutes and select photos, videos or audio. Choose a file limit of 1, 4, 8 or 16. For just the next stable photo, choose 1 and leave existing files off. Choose a maximum size of 10, 50 or 256 MiB per file. Known oversize files are skipped before download and do not use an attempt. A file with an unknown size may start downloading. If its reported or received size exceeds the limit, import fails and uses an attempt. A countdown appears in Halo and the transfer notification. New photos are the default. **Include existing files** opts in to matching files from the original listing, regardless of the search filter. Confirm **Start sync**. If a HeyCyan pair reports no pending files, Halo skips Wi-Fi. Take a photo and browse again to establish a transfer session.

Optionally stop after **four quiet checks**. Halo waits for the first attempted transfer before counting idle polls. A newly appearing or changing eligible file resets the counter, as does another attempted transfer. Four quiet polls take roughly one minute on a responsive connection. Only matching file types count. The time limit, attempts, access checks and cancellation still apply. The session does not reconnect or start on boot.

After the transfer, the selected device shows a summary of new Library files, existing copies, trash matches, known oversize skips and failures. Halo keeps the last auto-sync totals for up to eight devices in memory. A connection can close without losing this summary. Process exit clears the summaries. They contain no filenames or media.

The existing link is checked every 15 seconds between transfers. A new item must appear unchanged twice. A reused ID from the baseline is excluded from new-only mode. Unrecognized types are skipped. The grant covers 16 attempts at most, in manifest order, with up to 256 MiB per file. Already imported files can count toward the limit. The current session never retries a failed or uncertain item. A recent unplugged battery report of 15% or lower stops automatic copying. **Pause** and **Resume** are available on screen and in the notification. A transfer already underway can finish. At the pause boundary Halo waits, then requests a fresh list on the same connection before downloading again. Pausing never extends the timer. **Stop sync** cancels the session. A firmware that closes its HTTP server after download or disables the shutter in transfer mode can end or restrict this workflow.

- The service supports a single confirmed batch or a time-limited auto-sync session for up to 30 minutes. Lock, pause, Kids restrictions, permission loss, connection replacement or loss of the pair invalidate the grant. Completed saves remain. A cancelled operation can require a new selection.
- The [connected-device foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device) receives only a random job ID. No file paths or passwords are passed through its intents. An in-memory grant checks the exact grant object, initial manifest version, batch tokens or approved types, and owner. Halo rechecks the remote list before downloading. Selection metadata cannot detect a file replaced with identical metadata. The Library import checks downloaded bytes.
- The service cannot authorize ordinary foreground tools, initiate unattended scans or resume after process death. There is no automatic Gallery publication, source deletion, upload, polling outside the session or automatic reconnect. Gallery export remains a separate decision.

## Hardware implementations

| Path | Evidence and constraints |
|---|---|
| EyeVue | [Transport findings](vendor/EYEVUE_LIVESTREAM_FINDINGS.md) and [CyanBridge live controller](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/eyevue/EyevueLiveConnection.kt). Request live mode with 0x67 and await 0x25. T and SK use the returned AP name and Android network selection on Android 10+. Other projects use an explicitly chosen Wi-Fi Direct peer. SK and Direct require a successful HTTP 3001 start response. T uses the H.264 path directly. Request 0x44 cleanup on the original connection. |
| TuneBuds | [Startup](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/tunebuds/TuneBudsRtspStartup.kt) and [frame definitions](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/tunebuds/TuneBudsProtocol.kt). Reserve an [Android local-only hotspot](https://developer.android.com/develop/connectivity/wifi/localonlyhotspot), close camera with E2, share temporary credentials over E6 and request the chosen profile over E8. The E8 URL may precede the acknowledgement. E7 file URLs are separate. A rejection takes precedence over an early URL. Request E2 before releasing the hotspot. Devices that hide the hotspot interface or share an existing one may be unable to preview. |
| HeyCyan / COLMI A2 | Uses the existing verified thumbnail capture and media inventory paths. No inferred RTSP, firmware or diagnostic commands were added. A real A2 capture or authoritative vendor documentation is required before enabling additional wire operations. |
| Other families | No inferred driver from a paired audio endpoint. See the [parity table](CYANBRIDGE-SAMPLE-PARITY.md) for excluded families and capabilities. |

### Original files

- [EyeVue reference](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/eyevue/EyevueMediaSync.kt) uses separate file and live requests. T reads JSON from `app/getfilelist`. SK and Direct read XML from `?custom=1&cmd=3015` and resolve bare filenames under `DCIM/100HUNTI`.
- [TuneBuds file startup](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/tunebuds/TuneBudsFileStartup.kt) and [manifest reference](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/tunebuds/TuneBudsMediaSync.kt) inform the E6/E7 handshake and `media.config` reader. The original port is preserved. The fallback is 8080. Lines, JSON lists and files objects are accepted.
- The file client accepts only the chosen private address and port, with no redirects or proxy. A 1 MiB list limit, 5,000-entry cap, size checks and SHA-256 digest precede Library import. Halo removes temporary files after the operation. HTTP can be unencrypted. Use only a trusted pair and check the network prompt. The digest identifies content and cannot authenticate the glasses.

### Preview transport

Playback uses [Android Media3 RTSP](https://developer.android.com/media/media3/exoplayer/rtsp) with interleaved RTP over TCP. H.264 needs SPS/PPS in the session description. Only a private numeric IPv4 endpoint on the selected link can open a socket. No default-network fallback, host lookup, cross-endpoint redirect, VLC relay or UDP fallback. The UI shows live status only after the first rendered frame. Missing or stalled video times out.

## Verification boundaries

Camera activation, temporary credentials, Android network selection and continued copying are deliberate foreground decisions. No new assistant command or automatic policy grant was added. Existing tool, review and discovery routes retain their original scope. Voice, Power, cloud, physical network switching, firmware behavior, hardware cleanup and battery impact require separate tests.

On each real pair, verify camera availability, recording conflict handling, first frame, motion, stop, link loss, lock, backgrounding and reconnect. Verify the camera actually stops and the phone returns to its former Wi-Fi. On A2, compare the selected manifest with Library, cancel midway, check partial results, repeat with a locked phone and confirm that no other files appear. Run Android 17 local network permission checks separately from the API 35 emulator.

## OneBox previews, camera settings and quiet stop on 2026-12-24

[App-wide feature map and limits](../../engineering/ONEBOX-APP-MAP.md) · [Operation verification template](../../testing/AI-CONTROLLABLE-TOOL-VERIFICATION-TEMPLATE.md)

Source `2a7fe03b43eb624f662d7284d9225c8fcd0ee14f`. V2 debug signature, expected package and installed SHA-256 verified on HaloConsole35, API 35, emulator-5574.

- App SHA-256 `06319943DDF3A7D68E5A5BA43CFA1E3E17138E9F8885A7012C6F31BD2978D731`
- Test SHA-256 `C85AA5B7D6F7A94D3F4D5F816C5C8AF18D6833F353CAB8187D54905D10FB1E7A`
- 437 focused JVM tests passed across app (310), driver (69), cognition (30), interpretation (17) and language (11, Gradle up-to-date). The first run exposed invalid Kotlin bytecode for a labeled return inside a Compose key block. Moving the blank check outside that block resolved the test and D8 failures in the app rerun.
- Final emulator suite passed 19/19 with synthetic live camera, calendar and gallery inputs. The first run had one incorrect test expectation because “go” occurs inside “logo.png”. The corrected filter “.go” matched only main.go. Test package rebuilt, app hash unchanged. The six classes were PlannerDeviceTest, GlassesGalleryDeviceTest, GlassesControlsDeviceTest, GlassesSyncDeviceTest, GlassesVideoDeviceTest and NativeFileDeviceTest. The temporary calendar was removed after testing. Cold start succeeded, the loopback video player released, and no active sync service or app crash was observed afterward.
- The Xiaomi received the earlier build with SHA-256 `1D3A30A7BE418F68730D59C348CC6520557A21ADD27D349473FA37CDF8D0BCE0` by in-place update with installed hash readback. The phone was absent from ADB during the final retry. The new build is emulator-verified only.

| Workflow and owner | Software evidence | Still open |
|---|---|---|
| Inspect a code in a frame or attachment. GlassesCameraLens, GlassesCodes and LocalPreviewTools | Local Unicode QR round trip, synthetic camera lens reading, hidden Wi-Fi content until explicit reveal, then hide. Blank, oversize and control handling in unit tests. | Live optics, inverted and linear barcodes, physical phone scan, actual chat PDF and image source handoff. |
| Inspect text and an archive. ArchivePreview, HaloMarkdownText, ChatVisualizationHint, HaloToolkit | ZIP bounds and unsafe paths, literal search, filtering, text selection and QR rendering fixture. QR guidance in four languages, tool aliases and recency ordering tested on the JVM. | Full assistant-generated chat response and spoken request, Android file picker, session restoration, localized and large-text device review. |
| Review one camera image. BrilliantFrameDriver and NativeFileWindow | Fake link checked the 720 and −140 command. Compose fixture selected 720 and +140. Synthetic JPEG decode and wrong-size rejection, original digest and length validation. | Actual firmware, shutter position, latency, physical review through save and Library readback. No other hardware family was qualified. |
| End sync on idle. DeviceMediaManager and GlassesSyncService | Simulated listings cover initial waiting, changing size, new-photo reset, unrelated file types and four quiet checks. Emulator checked the reviewed option, notification actions and service cleanup. | Physical device sleep, Wi-Fi behavior, battery use, time to completion and real receipt verification. |

Picsart checked two 320-wide geometry plans. English emulator screenshots were inspected for Frame settings and the code result, ZIP search with QR output, and the scrolled auto-sync dialog. The controls remained reachable. Full theme, device size, accessibility and language coverage remains open.

### Operation and policy boundaries

No new callable ToolRegistry action, permission, radio discovery path or remote endpoint was introduced. Routing and host operability regressions ran with the targeted tests. QR formatting guidance uses the shared chat path. Searching text already displayed, revealing a code, changing a local filter and inspecting an image are UI gestures with no persistent action receipt. They do not prove assistant operation parity. Camera capture, the file window and automatic transfer stay behind human approval. A source change, expired grant or permission loss invalidates access. A reviewed grant cannot be replayed. Prior saves can survive cancellation. Closing a preview discards transient results. Real typed assistant workflows, microphone and STT-final recognition, permitted remote Power routes, durable physical saves and live hardware remain NOT_RUN for these additions.

## Camera text, Frame display and auto-sync summaries on 2026-12-23

Source commit `299dba3ec133de65fd9b290f0f1957ac4c273e44`. One targeted Gradle invocation passed with 415 JVM results across five modules including up-to-date tasks. Both debug signatures and installed APK digests matched on HaloConsole35, Android 15 (API 35), x86_64. Fifteen Android tests passed using the same six classes and isolated emulator fixtures. No full haloVerify.

| Package | SHA-256 |
|---|---|
| Halo | `1D3A30A7BE418F68730D59C348CC6520557A21ADD27D349473FA37CDF8D0BCE0` |
| Tests | `92DA97AF809200F94B0AE7E38A82BE2524520D259D523B891923AB4C77523291` |

| Workflow | Verified in software | Physical or external checks |
|---|---|---|
| Collect text | CameraLens read HELLO and WORLD from separate generated images. The emulator test opened the combined selection and cleared it. JVM checks cover repeated lines, normalization and the 40-line limit. | Optical performance with moving glasses, real scenes and extended captures is NOT_RUN. |
| Show a reviewed page | The Android test verified no dispatch before consent and just WORLD after confirmation using a fake display target. A separate simulated link verified page bounds, byte escaping, stale requests, one display operation and one clear. | No actual Frame display, font, timing, interruption or clearing qualification. |
| Size limit and summary | The JVM fixture skipped an oversized photo without consuming the one allowed slot and checked receipt ownership and counts. Android selected 50 MiB, tested the compact receipt with a callback and checked service-produced totals in a separate background fixture. | Physical file size reporting, large transfers, unknown-size interruption and actual duplicate and trash database behavior on a pair are NOT_RUN. |

Picsart checked planned geometry at width 320. Inspected English emulator captures of collection, the receipt and size selection. The camera controls scroll while Stop preview stays visible. On narrow screens the review button can require scrolling. Confirmed cold launch, Assistant → Devices, player release and foreground service cleanup. No glasses were paired.

**Authority.** The active preview owns the temporary line selection. An explicit user gesture authorizes a single short display page on the exact selected Frame. The size limit narrows the reviewed background grant and the summary is a projection of that grant’s terminal receipt. No assistant tool can mint those grants, execute camera text or send a display page. The registered status and file operations retain their version, approval and privacy checks. No discovery, firmware or HeyCyan wire changes. Real chat with a pair, spoken recognition, Power and external provider acceptance are NOT_RUN.

The previous application package `A06D2D28349FA4DB6D7846BBC92B305D25954DB7CBCB182592DBB2BFCB07EEB5` was separately installed in place on the Xiaomi and verified by ADB readback. This is installation evidence only.

## Frame photo, inspection and sync controls on 2026-12-23

Source commit `dafab1a74dc9f8380885baace45f2e468c3d3e31`. One combined targeted Gradle invocation passed with 412 JVM results across five modules including up-to-date tasks. No full haloVerify. Both Android debug signatures and installed APK digests matched on HaloConsole35, Android 15 (API 35), x86_64.

| Package | SHA-256 |
|---|---|
| Halo | `A06D2D28349FA4DB6D7846BBC92B305D25954DB7CBCB182592DBB2BFCB07EEB5` |
| Tests | `F7F65C80A702607E3DEA2244F5A07D6F9FC4C2DFCF8FCA2156DC4EB89FBEF288` |

Thirteen Android tests passed using the six classes and isolated emulator fixtures described below. Halo launched from its launcher activity. After an emulator restart the installed app hash still matched and Devices opened from Assistant. No saved pair was present. Picsart checked the planned 320-wide geometry. Inspected English screenshots of the rendered file limit and crop controls.

| Workflow | Owner and checks | Physical acceptance |
|---|---|---|
| Confirm one Frame photo | BrilliantFrameDriver and FramePhoto on a simulated link. Tests cover stale and denied requests, fragmented status, unrelated binary traffic, one shutter, correlated reads, malformed data, insufficient MTU and withdrawal before shutter. | NOT_RUN. The Android test starts with generated JPEG bytes. No physical commands, actual firmware, exposure, timing or radio transfer tested. |
| Inspect, crop and read | GlassesVideoDeviceTest decoded a synthetic 512 × 512 JPEG, rejected a different size, inspected the center, recognized HALO locally and passed the very same 256 × 256 bitmap to the review callback. Translation and loopback H.264 playback also passed. Player release was observed. | NOT_RUN. No moving physical camera, actual Library save, provider response or larger-font and localized screen review. |
| Limit and pause auto-sync | DeviceMediaManager JVM checks cover one failed attempt at a one-file limit, pause after the current file, changed manifest on resume and grant limits. GlassesSyncDeviceTest selected one file and five minutes in the dialog. A separate service fixture used a real Android notification to pause and resume with the activity in the background. Service cleanup was checked. | NOT_RUN. The transfer and save were simulated. Test expiry, lock, hardware disconnect and the shutter during a transfer on each pair. |

**Authority and receipts.** The existing registered native status and file operations remain available within their existing policy and version checks. The new shutter, in-memory inspection and pause/resume of a previously approved service session are direct user controls. Camera consent and a live session grant cannot be supplied by a model. A notification action targets one current job and cannot recreate it or expand its scope. The manager reports PAUSED only at a file boundary. Progress, partial saves and failures remain manager receipts. No new discovery behavior or HeyCyan wire operation. Typed chat on a paired device, actual speech and Power or remote-provider acceptance are NOT_RUN.

## Native albums, timed sync and translation acceptance on 2026-12-23

Source commit `cc8023e72ae95dce1c89f5d57ef98b302316efe3`. Both Android debug signatures and installed APK digests matched on HaloConsole35, Android 15 (API 35), x86_64.

| Package | SHA-256 |
|---|---|
| Halo | `7032CD0538DD4CDFCEB06C3FB2CA578E485114715AE3AF5425764DBA49E0FEAE` |
| Tests | `45131CF571DFAFCFC645CF906878D6F5D2949BA4777D096725E533C6FAF566DA` |

One targeted Gradle invocation passed, with 407 JVM test results across five modules including up-to-date tasks. Twelve Android tests passed across PlannerDeviceTest, GlassesGalleryDeviceTest, GlassesControlsDeviceTest, GlassesSyncDeviceTest, GlassesVideoDeviceTest and NativeFileDeviceTest. Synthetic calendar, gallery and live fixtures were enabled on the emulator. No full haloVerify.

| Area | Verified | Limits |
|---|---|---|
| NativeMediaCatalog and NativeFileTransport | JVM coverage for EyeVue JSON and XML, TuneBuds lines and JSON, unsafe paths, oversized and nested lists, conflicting metadata, private endpoints and simulated startup. Android loopback HTTP listed, revalidated and downloaded a file, checked its digest, refused a redirect on the second file, returned a partial receipt and removed staging files. | The Android test substituted the socket destination and importer. Real remote content, a native Library write, pairing, AP and hotspot selection, idle disconnect and radio teardown are NOT_RUN. |
| DeviceMediaManager and GlassesSyncService | Duration validation, five-minute selection, type review, Android foreground notification, cancellation, completion and stable photo filtering after the activity left the foreground. No service left running at inspection. | Synthetic transport, save and access predicates. Real elapsed expiry, power management, battery and lock checks on each family are NOT_RUN. |
| CameraLens | Generated text, scene mode, offline phrase translation of Hello! to Здравствуйте!, analyzed bitmap identity and synthetic H.264 RTSP playback with player release. | No real scene accuracy measurement, installed neural translation pack, cloud call, physical camera or live firmware. |
| UI | Picsart geometry checks at width 320, rendered English translation and sync review, cold start and Devices → Add device → Find glasses through the Bluetooth permission explanation. | Physical pairing, larger fonts and localized screen review remain open. |

The selected-device screen owns opening NativeFileWindow and granting the session. DeviceMediaTools selects the active manager by exact device ID. Existing ToolOperability v1 status, refresh, import with current version and tokens, and cancellation by operation ID stay under `halo.devices.files`. The registered contract tests passed. A tool call cannot open a native Wi-Fi window, choose a peer, grant background access, run a live camera or submit recognized text. No raw discovery or A2 wire changes. Real chat routing with a native pair, spoken input, Power and provider acceptance are NOT_RUN.

## Auto-sync and local camera AI acceptance on 2026-12-23

Source commit `c3b36569c65bc33d22cc6c142a46de40f08ea304`. The app and instrumentation APKs were signed with the Android debug certificate. Installed hashes matched on HaloConsole35, emulator-5574, Android 15 (API 35), x86_64.

| Package | SHA-256 |
|---|---|
| Halo | `87AA3AAF9EDAC3FD11B077A2911DF1299A2D214BB13D7B9DC896770E795E8DAF` |
| Tests | `37268FC72498F5F8CA2B09D0795901F600A6A961C58BAB7AA6969DB18481F986` |

The combined targeted Gradle gate passed with 400 JVM results, including up-to-date tasks. Ten Android instrumentation tests passed. No full haloVerify. Emulator launch, the pinned **Find glasses** button and the Bluetooth permission explanation were checked from the real launcher. Picsart checked the narrow layout geometry. The auto-sync and lens controls were inspected in emulator screenshots.

| Workflow | Evidence | Limits |
|---|---|---|
| Auto-sync | GlassesBatchTest checked stability across listings, type scope, reused IDs, revocation, exact grant identity and count limit. GlassesSyncDeviceTest checked the default photo-only selection and disabled empty selection, sent Android Home, waited for the activity to leave RESUMED, supplied an old file, new photo and audio, then observed exactly one photo receipt. Single-batch completion and notification cancellation passed as well. | Actual service and notification, synthetic transport, clock between listings, access predicates and save. No real Wi-Fi, camera, lock, hardware file changes or Library writes in that fixture. |
| Live camera | GlassesVideoDeviceTest recognized the text HALO 2026 using bundled OCR, exercised the scene mode without a model error and encoded the selected test frame into a review JPEG. The loopback RTSP/TCP player rendered the expected pixels and released. | The fixture used a generated still and a local H.264 stream. No scene-label accuracy, physical stream, review-provider response, AI answer or user media tested. |
| TuneBuds / Brilliant Frame | GlassesStreamTest verified E8 profile payloads and a nonce-correlated orientation read on simulated links. Malformed samples and stale versions were rejected. | Physical pairing, stream quality, sensor sign conventions and actual calibration remain NOT_RUN. |

### Assistant and safety review for this extension

- NativeDeviceStatusActions owns the selected UI and assistant session. ToolOperability v1 QUERY under `halo.devices.native.status` retains `halo_native_device_status` and `halo_native_device_refresh`. The registered contract review passed in NativeDeviceStatusToolsTest. An explicit request such as “Measure the tilt of my Frame” needs the exact device and a current source version. Refresh operation `orientation` returns the three angle fields only for that sample. Other operations return null angles. The driver consumes the version under its workflow lock. No arbitrary command, automatic replay or connection takeover is allowed.
- DeviceMediaManager owns both paths. DeviceMediaToolsTest passed the registered file contract review. Existing status and exact-operation cancellation remain available to authorized tools. The protected grant for future files requires the visible type and existing-file review on a selected Wi-Fi link. A normal file import cannot request a watch. It remains scoped to its exact tokens.
- Camera activation, network credentials, choosing an image to review and on-frame recognition require direct user action in a visible preview. No assistant tool can start a camera loop or submit a frame from this UI. Existing contextual review, Kids, privacy and approval controls remain in effect. Real typed conversation routing, spoken recognition, Power, cloud and physical device qualification for the new features are NOT_RUN.
- The Xiaomi was subsequently updated in place to the application hash above. ADB package readback matched. This verifies installation only.

## Earlier software acceptance on 2026-12-23

Source commit `71ad5192f216f91397919851a49f9fe36d305606`. Android debug APK SHA-256 `40799560DCBFEA19CFF6A0347B543E58E8872EFFD7C8EDCE21EB2E379A5FA3D0`. Instrumentation APK SHA-256 `3844F0390634A32E8B9CCDD6FE508478CF03FE4D046C5A72953CC3CD9718AF36`. Verified debug signatures and both installed APK hashes on HaloConsole35, emulator-5574, Android API 35 x86_64.

| Feature and owner | Checks passed | Still unverified |
|---|---|---|
| Video · NativeWearableDriver, NativeLiveTransport and GlassesPlayer | GlassesStreamTest used simulated byte links for both EyeVue modes, early E8 and unrelated E7 notifications, refusal, cancellation and cleanup. Endpoint checks cover host, subnet, port, escaped path and redirect restrictions. GlassesVideoDeviceTest served synthetic 160×96 H.264 over loopback RTSP/TCP. The actual player rendered the expected teal pixels and released after Stop. | No radio, physical firmware, hotspot routing, real camera or vendor stream. The loopback server uses a test socket factory. Only the production player and content composable ran in this test. |
| Photo sequence · HeyCyanCaptureCoordinator | The app compiled with the existing thumbnail transport. Driver replay, thumbnail delivery and control tests passed. | The ten-photo sequence, capture cadence, on-glasses storage and effects of interruption need a pair. |
| Selected copy · DeviceMediaManager and GlassesSyncService | GlassesBatchTest checked immutable grant identity, foreground denial, replay, manifest changes, partial receipt and revocation. GlassesSyncDeviceTest exercised the off-by-default switch, a real Android service and notification action, cancellation, successful completion and service grant cleanup. | The transport, foreground predicate change and save were simulated. No actual background Wi-Fi transfer, physical lock, vendor battery manager or real Library write in the service test. |
| Device entry and layout | Cold launch, Devices → Add device → Glasses → Find it, and nearby permission explanation with no pair. Inspected preview and narrow switch screenshots. Picsart checked the planned 320-wide layout geometry. | The pairing guide requires scrolling to Find it. Other screen sizes, locales and physical pairing still need visual checks. |

The focused Gradle set passed with 387 JVM test results across five modules, including up-to-date tasks. Eight Android instrumentation tests passed across PlannerDeviceTest, GlassesGalleryDeviceTest, GlassesControlsDeviceTest, GlassesSyncDeviceTest and GlassesVideoDeviceTest. The last two require the `syntheticLive=true` instrumentation argument, an SDK emulator and notification permission. No full haloVerify was run.

### Operation and policy review

- Existing `halo_device_files_status`, `halo_device_files_refresh`, `halo_device_files_import` and `halo_device_files_cancel` remain ToolOperability v1 under `halo.devices.files`. The registered feature review in DeviceMediaToolsTest passed. Import still needs the selected device, current source version, exact file tokens and foreground permission. Cancellation targets the current operation. Review of an original does not save it to Library.
- A service grant cannot be supplied in assistant arguments. Only the reviewed screen action creates the in-memory grant. A new review is required for retries. Success is based on the manager receipt, never service startup. The user must choose the peer, consent to the hotspot and camera where applicable and select whether copying can continue away from Halo.
- Camera and background activation remain protected hardware exceptions with no new ToolRegistry descriptor, remote operation, automatic dispatch or replay. Voice recognition, Power and provider acceptance are NOT_RUN. The raw discovery code did not change. The previous source review still applies. Physical discovery, GATT metadata, MTU, subscriptions, packet capture and disconnect persistence are NOT_RUN on this build.
