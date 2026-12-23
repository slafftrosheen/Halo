# Live preview and background transfer

## Trying it in Halo

Open **Devices**, select the saved glasses and wait for a ready connection. On a camera-capable EyeVue or TuneBuds pair, choose **Live video**. Review the network change before starting. On HeyCyan, **Bluetooth photo preview** takes up to ten separate pictures, at least three seconds apart. The glasses may keep photos. Ask permission before photographing anyone.

**Stop preview** closes the view. Leaving Halo, loss of the pair, a lock or a policy change ends the session. A request already delivered to the hardware may still finish. If the link drops, check the camera on the glasses before trying again. The preview has no audio, cloud analysis, recording or public broadcast. The Android preview dialog uses a secure window.

For an original, open **Browse files** with the HeyCyan pair, choose the Wi-Fi Direct peer, select up to 16 files and check the names. The background switch starts off for each batch. Enable **Continue in background**, allow notifications, then confirm the import. Keep Halo open through peer selection and the start of copying. Switch apps while the phone remains unlocked. Cancel in Halo or from the notification. Open Library to check completed items. **Review failed files** offers just the failed subset after a partial import.

- A service can continue a single confirmed batch for up to 30 minutes. Lock, pause, Kids restrictions, permission loss, connection replacement or loss of the pair invalidate the grant. Completed saves remain. A cancelled operation can require a new selection.
- The [connected-device foreground service](https://developer.android.com/develop/background-work/services/fgs/service-types#connected-device) receives only a random job ID. No file paths or passwords are passed through its intents. An in-memory grant checks the exact batch object, manifest version, tokens and owner. Halo rechecks the remote list before downloading. Selection metadata cannot detect a file replaced with identical metadata. The Library import checks downloaded bytes.
- The service cannot authorize ordinary foreground tools, initiate unattended scans or resume after process death. There is no automatic Gallery publication, source deletion, upload, periodic import or automatic reconnect. Gallery export remains a separate decision.

## Hardware implementations

| Path | Evidence and constraints |
|---|---|
| EyeVue | [Transport findings](vendor/EYEVUE_LIVESTREAM_FINDINGS.md) and [CyanBridge live controller](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/eyevue/EyevueLiveConnection.kt). Request live mode with 0x67 and await 0x25. T and SK use the returned AP name and Android network selection on Android 10+. Other projects use an explicitly chosen Wi-Fi Direct peer. SK and Direct require a successful HTTP 3001 start response. T uses the H.264 path directly. Request 0x44 cleanup on the original connection. |
| TuneBuds | [Startup](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/tunebuds/TuneBudsRtspStartup.kt) and [frame definitions](https://github.com/FerSaiyan/Alternative-HeyCyan-App-and-SDK/blob/89b745cf987a29fe38a4ec37e40816254ee7b50f/android/CyanBridge/app/src/main/java/com/fersaiyan/cyanbridge/devices/tunebuds/TuneBudsProtocol.kt). Reserve an [Android local-only hotspot](https://developer.android.com/develop/connectivity/wifi/localonlyhotspot), close camera with E2, share temporary credentials over E6 and request default quality over E8. The E8 URL may precede the acknowledgement. E7 file URLs are separate. A rejection takes precedence over an early URL. Request E2 before releasing the hotspot. Devices that hide the hotspot interface or share an existing one may be unable to preview. |
| HeyCyan / COLMI A2 | Uses the existing verified thumbnail capture and media inventory paths. No inferred RTSP, firmware or diagnostic commands were added. A real A2 capture or authoritative vendor documentation is required before enabling additional wire operations. |
| Other families | No inferred driver from a paired audio endpoint. See the [parity table](CYANBRIDGE-SAMPLE-PARITY.md) for excluded families and capabilities. |

Playback uses [Android Media3 RTSP](https://developer.android.com/media/media3/exoplayer/rtsp) with interleaved RTP over TCP. H.264 needs SPS/PPS in the session description. Only a private numeric IPv4 endpoint on the selected link can open a socket. No default-network fallback, host lookup, cross-endpoint redirect, VLC relay or UDP fallback. The UI shows live status only after the first rendered frame. Missing or stalled video times out.

## Verification boundaries

Camera activation, temporary credentials, Android network selection and continued copying are deliberate foreground decisions. No new assistant command or automatic policy grant was added. Existing tool, review and discovery routes retain their original scope. Voice, Power, cloud, physical network switching, firmware behavior, hardware cleanup and battery impact require separate tests.

On each real pair, verify camera availability, recording conflict handling, first frame, motion, stop, link loss, lock, backgrounding and reconnect. Verify the camera actually stops and the phone returns to its former Wi-Fi. On A2, compare the selected manifest with Library, cancel midway, check partial results, repeat with a locked phone and confirm that no other files appear. Run Android 17 local network permission checks separately from the API 35 emulator.

## Software acceptance on 2026-12-23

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
