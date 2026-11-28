# Changelog

## 1.0-beta.1 — local testing

- Home, Search, Talk, Devices and Settings are the five main tabs. Hold Talk or swipe up from it to open Places. Mini halo is available in the adult Places menu.
- Chat handles structured text, tool-only replies and provider refusals. Empty streams report a failure.
- The assistant can discover 67 previously unassigned actions across instruments, Library, focus sessions, provider setup and companion devices. Saved-article receipts contain the new note ID and version.
- The tool shelf opens pinned instruments directly. Calculator adds area, volume and speed conversions and can send calculation history to Notes, Canvas or Study.
- Calculator and Measure each use one labeled instrument row, leaving more room for the keypad and room drawing.
- Study shows tutor feedback alongside the saved learner answer. Review timing reflects the scheduled interval in English, Russian, Latvian and Polish.
- Routine trials have an explicit one-time action. A failed run keeps the last successful result available and shows the user-facing failure explanation.
- Measure reports total wall length and floor area for simple closed rooms. Saved workspace drawings include the measurements.
- HeyCyan controls show the reported photo, video and recording counts. Device files can be searched by name before copying a selection to Library.
- The assistant can search a listed device catalog by filename and media type, report the number of matches, and page through the same catalog revision. Phone diagnostics report Bluetooth discovery readiness, and Devices links to Android Bluetooth settings when the radio is off.
- Studio keeps reference-image preparation active until the image-model choices are ready.
- Wear OS reconnects when a nearby phone becomes available. A fresh phone update keeps the current interaction visible, preserves a pending response and respects the interaction’s expiry time.

## Documentation reconciliation — 2026-09-18

Implementation claims now follow the current checkout and actual wiring. Entry points for
architecture, providers, storage, security, UI, protocol status and release readiness were
corrected. Plans/research are separately labeled. See the documentation audit for scope.

## Prior RC1 narrative — 2026-08-14

A previous entry described runtime/device/provider/UI work as an RC1 release.
The build configuration at the time declared 1.0-RC1; this is not proof of a released or accepted
artifact. Claims of full native protocol coverage, zero secret logging and TestFlight
distribution have been withdrawn as current facts. The original narrative remains in Git history.
