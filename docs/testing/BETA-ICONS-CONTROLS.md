# Halo controls review, 15 December 2026

The local working tree is based on `9892a8b`. The app, release-folder copy and emulator package matched SHA-256 `242d1b0f7fc18c05da637535ddef5cb7d8faac86033443a15f46fe848e6bda45`. APK Signature Scheme v2 verified with the Android debug certificate.

## What changed

Compose controls now share the Halo line artwork and the existing Line, Tile, Spot and higher contrast preferences. The catalog resolves icons for 299 instruments, including 110 actions whose definitions supply no icon. They remain subject to the same binding, availability, confirmation and selection checks. A catalog icon alone does not establish that an operation is available.

| Surface | Ownership and checks |
|---|---|
| Tools | `home_tools` exposes the existing search and shelf editor only on the adult Tools destination. The existing screen discovery and opening contracts are `halo_list_screens` and `halo_open_screen`. The test opened Studio from search and checked the visible project list. Pin order, draft changes and Undo remain in the page setting owner. |
| Studio | Bring to front and Send to back use `StudioCommand.Move` with the selected layer and current stack bounds. The corresponding typed operation is `halo_studio_edit` with `move_layer`. The UI tests cover layer order and enabled states. The emulator menu disabled upward movement for the top layer. |
| Notebook | The editor confirms bulk replacement against the current query, replacement and content. This remains separate from the existing approved whole-note operation `halo_note_replace_content`. The unit tests check matching and replacement behavior. |
| Canvas | The media inspector retains the panned area during zoom and clamps at fit. This is a viewport gesture. It does not write a new source image. The emulator opened the sample board and the tests covered media inspection and draft continuity. |
| Sheets | Keyboard Go selected visible B2 without editing its contents. A hidden target requires an explicit filter change. Tests cover filter scope, selection state and available controls. |

No new assistant operation, registration, permission or schema version was added. The existing operability review tests passed. They check review logic. A fresh audit of every live registry binding and end-to-end spoken tool authorization were outside these checks.

## Evidence

The combined Gradle run built both APKs and passed 613 selected local tests, including 503 app tests. Android 15 x86-64 passed 17 instrumentation tests and one resident-model test. Five CPU turns completed with the installed Gemma 4 E2B model. There were no Halo process entries in the emulator crash buffer during the review.

Live OpenRouter text, speech and transcription catalogs returned 200. Keyless chat returned 401. Successful chat and streaming used loopback fixtures. The model tests checked a resumed SmolLM2 transfer, Whisper Tiny, speech detection files and 4 KiB range responses with expected sizes for Gemma 4 E2B and E4B. The recognition fixture used prerecorded audio.

Local artifacts are in `app/build/reports/halo-icons/`. Open `index.html` for the 15 emulator captures and `icons.html` for the searchable vector preview. Picsart checked anonymized label rectangles on these screens. All 3,466 pair comparisons returned zero collision findings. These checks do not cover every screen, locale or icon state.

Live authenticated generation, gated downloads, microphone input and physical-device behavior remain unverified.
