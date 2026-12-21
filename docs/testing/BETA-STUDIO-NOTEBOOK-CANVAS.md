# Studio, Notebook and Canvas beta verification

The Android 15 x86-64 emulator received the debug-signed APK from the combined workspace build. The built APK, the copy in `releases/halo-beta-phone.apk` and the installed base package have SHA-256 `1938ba82538c818acb7ab315663ae7e037600feedb6f0bee2f77dd960c7b2800`. APK Signature Scheme v2 verified.

| Area | Verified behavior |
|---|---|
| Studio | Switching from Blank to Postcard updated the project preview from 1024 × 1024 with zero layers to 1536 × 1024 with two layers. Tests cover layer editing, draft retention, validation, Easy mode history and exporting a PNG. The Russian layer dialog and workspace handoff passed at 200% font scale. |
| Notebook | Typed a synthetic note, opened Find from the instrument toolbar, searched for “train” and advanced from match 1 to match 2 with the query intact. Automated tests also cover Unicode replacement offsets, tracked deletions and failed library searches. |
| Canvas | Created a board, added and edited a text card, opened it from List and used Show on board to return to the same card. Tests also cover long text, incoming and outgoing links, selection and large text. |
| Cloud | The emulator reached the live OpenRouter speech catalog over HTTPS and received 49 entries. A keyless chat request returned HTTP 401. A real Halo chat adapter pointed at a loopback fixture sent the selected model and test credential, parsed the answer and classified a rejected key. No personal account or billed generation was used. |
| Local Gemma | Halo verified the 2,588,147,712-byte Gemma 4 E2B artifact, revision `6e5c4f1e395deb959c494953478fa5cec4b8008f`. The updated architecture check admitted the packaged x86-64 engine. The CPU control prompt matched the expected answer using a 1024-token context. Its first token took 883 ms after engine and conversation setup. Halo's independent provider verification also generated text on CPU. This is a single emulator run. |

The selected regression run passed all 137 checks across the app, OpenRouter and LiteRT modules. Nine Android instrumentation tests passed on the installed candidate, including the Gemma check. The cloud fixture used its own preference file and the large-text tests provided Russian resources explicitly. These harness corrections required rebuilding the test APK only.

Emulator screenshots are under `app/build/reports/halo-workspaces/`. The Gemma artifact and native diagnostics are in the ignored local test directory. Authenticated live cloud generation, GPU performance and physical-device behavior remain unverified in this batch.
