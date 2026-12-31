# Halo HIL (hardware-in-the-loop) suite

Status: CURRENT. Everything here is **opt-in**. The normal PR gate never waits for a phone, and
no script in this directory runs as part of `./gradlew test`, `check` or `haloVerify`.

## What requires what

| Layer | Command | Requires |
| --- | --- | --- |
| Editors | `tools/hil/Run-LinkedEditors.ps1 -Serial $env:HALO_HIL_SERIAL -CheckEditors` | a physical Android phone with the matching debug and instrumentation APKs |
| Phone, no glasses | `HALO_HIL_LOCAL_AI=true tools/hil/run_local_ai.sh cold\|preload` | one lab phone |
| Phone + glasses | `HALO_HIL_HEYCYAN=true tools/hil/run_heycyan_roundtrip.sh` | one lab phone + connected HeyCyan glasses |

Layer switches (all default to `false`, so CI cannot enable hardware work implicitly):

```text
HALO_HIL_HEYCYAN          HeyCyan transport / voice round trip
HALO_HIL_LOCAL_AI         local on-device inference without glasses
HALO_HIL_WEARABLE_AUDIO   wearable audio routing checks
HALO_HIL_VISION           AI thumbnail / vision freshness checks
HALO_HIL_PRIVATE_DIAGNOSTICS  collect richer artifacts locally (never uploaded)
```

Enabling a layer is always an explicit environment change, on a machine that has the hardware.

## Target selection

The Bash scripts resolve their target through `hil_resolve_serial` using one of these choices.

* `HALO_HIL_SERIAL` names the exact device, or
* exactly one online adb device exists.

When multiple devices are connected, specify a serial explicitly. The PowerShell tools always need an explicit target. The hardware checks reject emulator serials, QEMU flags and known virtual hardware identifiers. An unreadable hardware identifier stops the run. The default application ID is `com.aistudio.braintool.xkqzps`.

### Linked editors on a physical phone

In PowerShell, use the matching Java 21 and Android SDK installation. Build both APKs together when their sources change. The script defaults to the repository's `.local-android/sdk`. Pass `-Sdk` to select another SDK.

```powershell
.\.local-android\gradle-halo.cmd :app:assembleDebug :app:assembleDebugAndroidTest
.\tools\hil\Run-LinkedEditors.ps1 -Serial $env:HALO_HIL_SERIAL -Install -CheckEditors
```

Use `-PackagesOnly -CheckEditors` to check the APK pair without a phone. It checks package identity, the v2 signatures and the matching signing certificate using the installed Android Build Tools. With the saved hashes it also checks the exact release files. This mode returns before accessing ADB and cannot be combined with `-Install`.

With no switches the script only verifies the installed main package against the debug build. `-Install` updates changed packages in place and verifies the installed SHA-256. A signature conflict stops the update. The compiler stays untouched.

`-CheckEditors` also verifies the test package and runs only `LinkedEditorsDeviceTest`. Finish active work first because instrumentation restarts Halo. This case uses a disposable database and a UUID-scoped file directory under the app’s managed files. It exercises the registered editor contracts, comparison permissions, revision checks, layer order, connector locks, undo and database reopen. It also checks native Studio file round trips, PDF page selection, caption timing and Notes ↔ Sheets transfers. The route assertions use supplied strings. Speech recognition, live model calls and interactive touch checks are separate. See the [editor phone record](../../docs/testing/HALO-EDITOR-WORKSPACES.md) for user interface and speech coverage.

For an archived phone build, supply `-SavedAppSha256` with the recorded digest of `releases/halo-beta-phone.apk`. When running `-CheckEditors` on this build, provide `-SavedTestSha256` with the corresponding digest of `.local-android/halo-project-tests.apk` too. This is the complete debug instrumentation package. The script runs only the linked editor case. It verifies the requested pair before installation and works after the Gradle outputs have been cleaned.

## Scripts

```text
preflight.sh              establish identity: serial, commit, Bluetooth state/permissions,
                          bonded glasses, selected provider/model. Run this first.
install.sh                build and install the debug APK on the resolved serial.
run_instrumentation.sh    run instrumentation on the resolved serial, with the infra-only retry.
collect_diagnostics.sh    collect safe diagnostics (and private ones only when opted in).
run_heycyan_roundtrip.sh  voice -> STT -> local AI -> wearable TTS round trip.
run_local_ai.sh           cold vs preload latency, glasses not required.
```

## Diagnostics: safe vs private

`build/hil/diagnostics-safe/` is produced by default and is the only thing that may be attached to
a bug report. It may contain timestamps, state transitions, provider/model ids, BLE operation
names, packet lengths, error codes, latencies and device transport status.

`build/hil/diagnostics-private/` is produced **only** when `HALO_HIL_PRIVATE_DIAGNOSTICS=true` and
may contain raw speech transcripts, captured images, notification text or app file listings. It is
never uploaded automatically and never committed. `build/` is the only place these land.

## Vendor app independence

The official HeyCyan-style app (`com.eyevue.glassapp`, `com.glasssutdio.wear` by default, override
with `HALO_HIL_VENDOR_APP_PACKAGES`) can remain active and make a transfer test look successful
when Halo did not actually own it. Independent-protocol tests force-stop it first and record
whether it was installed. A run where the vendor app was present cannot claim that Halo solely
owned the transfer.

## What software can and cannot assert

Automated evidence: one `interactionId` spanning capture -> STT -> provider -> TTS, wearable
output target, phone fallback disallowed, playback started, no phone speech route observed.

Human confirmation is still required for "audio came from the glasses" and "the phone stayed
silent" until audio loopback instrumentation is trustworthy. The scripts ask for that
confirmation explicitly rather than inferring it.

## Infrastructure retry policy

`tools/ci/run_instrumentation_with_retry.sh` retries **at most once**, and only when the failure
looks like a broken harness (instrumentation process disconnected, ADB transport interruption, install
failure, timeout) *and* there is no product evidence. Failing JUnit results or assertion failures
are never retried.
