# Brilliant Labs Frame — status, single photo and reviewed display

Source implementation added 2026-11-11 for #66. **Physical qualification NOT_RUN.** The adapter reads identity, firmware and battery. A separate user request reads one orientation sample on links with sufficient payload capacity. On a sufficiently large negotiated link, a separate confirmed shutter can retrieve one JPEG for temporary local review. Preview results can be sent to the display one page at a time after a separate confirmation. Microphone, IMU/tap streams, script deployment and Brilliant Labs Halo remain outside this adapter.

## Evidence and provenance

Original Kotlin implementation from the manufacturer's protocol documentation; no vendor SDK source is copied or packaged.

- [Frame Bluetooth specification](https://github.com/brilliantlabsAR/docs/blob/236f9b25acd623529985fe48acf23759537accd1/frame/frame-sdk-bluetooth-specs.md), blob `203f48f179f92413a2dfb8d6a2b5c4dfd932de2d`: bonding, service/TX/RX UUIDs, Lua evaluation and print notifications, MTU limit, binary marker and control bytes.
- [Frame Lua API](https://github.com/brilliantlabsAR/docs/blob/236f9b25acd623529985fe48acf23759537accd1/frame/frame-sdk-lua.md), blob `ea536c250548205bed83570f3d156f83b2fbf6ce`: `frame.HARDWARE_VERSION`, `frame.FIRMWARE_VERSION`, `frame.battery_level()` (documented 1–100).
- [Brilliant SDK inventory](https://github.com/brilliantlabsAR/brilliant_sdk/blob/9d17e96ce1b0f1d33d270315a3816d2e8cd0523b/README.md): both Frame and Brilliant Labs Halo use the `frame.*` family. Shared API/UUIDs are insufficient model evidence. The SDK is an architectural reference only; no Python/Flutter/WebBluetooth package becomes an Android runtime dependency.

| Boundary | Implemented behavior |
|---|---|
| Selection | Choose **Brilliant Labs Frame** explicitly for a scanned endpoint. No advertising-name, shared-UUID or generic `Frame` string inference. |
| Transport | Separate one-use Android BLE link, exact UUIDs, serialized ATT writes, confirmed RX CCCD, observed MTU before Lua TX. Never fragments a Lua expression into separate evaluations. |
| Bond | Background reconnect requires an existing Android bond before opening GATT. Explicit pairing may open Android's own pairing flow; Halo cannot approve it. |
| Handshake | Three nonce-correlated reads: hardware must equal `Frame`, bounded firmware, valid battery. Every stage must succeed before READY/save. |
| Status | Cached exact saved-session snapshot, or explicit battery / hardware-and-firmware refresh. Unknown charging remains unknown. |
| Access | Status owner shared by selected-device UI and typed assistant tools; current foreground/unlock/grown-up access and remote disclosure rechecks. |
| Failure | Timeout, cancellation, malformed reply, EOF or link loss retires the link. Late responses cannot satisfy a new operation. |
| Orientation | The [Frame IMU reference](https://docs.brilliant.xyz/frame/frame-sdk-lua/) describes the pitch, roll and heading table. A fixed expression samples it once, returning three bounded numbers. No sensor callback or sampling configuration changes. |
| Capability | BATTERY / DEVICE_INFO plus ORIENTATION if its entire expression fits in the observed MTU. The separate photo flow never publishes a generic unattended camera or display capability. |

## User journey

1. Add glasses; select the exact nearby endpoint and **Brilliant Labs Frame** family.
2. Accept Android pairing if requested. The device must be idle and able to evaluate Lua expressions. A running `main.lua` may prevent responses.
3. Halo reads model, firmware and battery before reporting READY. A `Halo` hardware response is rejected even if UUIDs match.
4. Saved device controls offer **Measure tilt** on supported links, battery and information refresh, connect/disconnect and the existing auto-connect preference. The separate **Frame photo** control requires sufficient payload capacity. Storage, time-sync and recording controls are absent.
5. Assistant: list saved devices, select its exact `deviceId`, call `halo_native_device_status`, then `halo_native_device_refresh` with that status's `sourceVersion` and `operation` = `battery`, `information` or `orientation`. The last option requires the ORIENTATION capability. Only the explicit orientation refresh returns sampled angles. The on-screen guide illustrates the last roll measurement and must not be used for navigation.

A refresh version is consumed under the driver workflow lock before writing, including uncertain failures. A new response/reconnect invalidates old versions. No automatic replay of refresh tools. Existing saved-device reconnect remains the common bounded reconnect coordinator; it does not install scripts or reset a busy device.

Halo sends **no** break (`0x03`), reset (`0x04`), `frame.update`, file write, callback registration or persistent Lua setup. It does not interrupt an existing application to obtain READY. The user must decide when their Frame is available. Status is protocol evidence, not hardware certification.

## One-shot camera protocol

The [manufacturer camera API](https://docs.brilliant.xyz/frame/frame-sdk-lua/#camera) describes square JPEG capture, auto exposure, readiness polling and incremental reads. The [Bluetooth protocol](https://docs.brilliant.xyz/frame/frame-sdk-bluetooth-specs/) defines the binary response marker and payload limit. FramePhoto and BrilliantFrameDriver implement the following transaction.

1. With the verified Frame selected and ready, tap **Frame photo** and confirm one exposure. A link needs capacity for at least 180 payload bytes. Halo consumes the reviewed source version under the workflow lock. Each write rechecks the active connection and foreground authorization.
2. Run ten exposure updates at least 100 ms apart. In the confirmation dialog, select 512 × 512 (default) or 720 × 720, and a sensor offset of −140, 0 (default) or +140. Request one JPEG at HIGH quality with those fixed options. Transfer time may increase at 720. Poll readiness at most 30 times, then request one bounded binary chunk per exchange until an empty payload. The driver tags each reply with a new random nonce and accepts only the current reply. No shutter replay, file write, callback, reset or long-running script.
3. Enforce a 60-second transaction deadline, 512 KiB receive bound, 4,096 read limit, JPEG boundaries and an Android decode matching both dimensions requested. The preview and review use decoded pixels. A failure during an uncertain transaction retires the link. A shutter already dispatched may finish.
4. Use **Inspect frame** for a 2× center crop. The local recognizer and review use the displayed sample. Codes mode displays text locally and never offers to send its result to the display. Closing discards the preview. Continuing to temporary review encodes one JPEG, with no automatic Library save, upload or claim about the original file. End the review before another request.

A busy Frame program or a camera already in power-save mode may prevent capture. Halo does not interrupt that program or force a camera power setting. Physical image quality, timing, power and firmware support remain unverified.

## Reviewed display page

The [manufacturer display API](https://docs.brilliant.xyz/frame/frame-sdk-lua/#display) documents drawing text at a fixed point and switching between two display buffers. Halo offers **Show on Frame** only for a local result in a Frame photo preview. Inspect the page and press **Send page**. No other page is sent. The confirmation warns about replacing the current display, missing glyphs and a disconnect leaving text visible.

- FrameReadout splits a reading of up to 500 characters into short pages. Each page is at most 16 UTF-8 bytes. Input is limited to basic printable characters and selected Latin and Cyrillic ranges. Font coverage and widths depend on the device.
- The driver consumes the approved version, checks model, link capacity and access, and uses the existing serialized connection. Text is encoded entirely as decimal byte escapes. No caller sends source code. The acknowledgment for each fixed operation has a fresh nonce.
- After an acknowledged draw, Halo waits up to four seconds and requests an empty buffer on the original connection. The same cleanup is attempted if the user leaves during the readout. A dropped connection can prevent cleanup. There is no replay. Acknowledgment only confirms execution of the two commands. Halo cannot verify what was visible or restore a previous app’s display.

## Local acceptance still needed

| Case | Expected observation | Result |
|---|---|---|
| Reviewed text | Verify one chosen page in isolation, legibility, four-second hold, blanking, link loss and exit. Confirm no writes from a stale or cancelled prompt. | NOT_RUN |
| Frame photo | Check both resolutions at all three offsets including image orientation, exposure, shutter count, transfer time and review on a ready idle pair | NOT_RUN |
| Interrupt warmup, transfer or review | Verify no second shutter or reconnect replay, check discard and confirm only reviewed content reaches Library | NOT_RUN |
| Idle, unbonded Frame selected explicitly | Android pairing; exact GATT/MTU; three replies; READY; saved identity | NOT_RUN |
| Measure tilt | One nonce-correlated result. Compare displayed angles against a known orientation. A small MTU must still allow basic status. | NOT_RUN |
| User declines pairing / removes bond | No READY; no unapproved background rebond | NOT_RUN |
| Existing script occupies REPL | Bounded timeout; program intact; no break/reset/file traffic | NOT_RUN |
| Brilliant Labs Halo selected as Frame | Reject hardware identity; no subsequent commands after mismatch | NOT_RUN |
| Low MTU / missing CCCD / missing TX/RX | Fail before status handshake; useful retry guidance | NOT_RUN |
| Fresh battery/info, wrong/stale device token | Selected response only; stale request sends no command | NOT_RUN |
| Bluetooth off, unplug/power loss, cancellation, reconnect | Old link retired; new sourceVersion; no late-reply reuse | NOT_RUN |
| Background, lock, Kids, remote disclosure revoked | Status tool rejected; pending follow-up read does not dispatch | NOT_RUN |
| Process death | Existing saved identity retained; no command or content replay | NOT_RUN |

Record actual Frame firmware and Android host/API, sanitized transport metadata, APK/source commit and result per case. Do not infer qualification from the fake-link checks. Continuous display use, script ownership, audio and IMU streams remain open. No raw Lua interface is exposed.
