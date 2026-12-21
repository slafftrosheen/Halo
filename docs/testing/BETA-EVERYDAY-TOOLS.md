# HALO everyday tools, 15 December 2026

The local working tree is based on `9892a8b`. The app and test APKs passed APK Signature Scheme v2 verification using the Android debug certificate. The app APK, release-folder copy, emulator installation and phone installation matched SHA-256 `083e6621fd92d538252fd51a4fe22b4eac27e6abbc2cf2be70b207e25e684934`. Only installation and hash verification ran on the phone.

## What changed

- Scan offers previous and next page controls, thumbnail selection, both rotation directions and 32 undo steps. Starting another PDF import in a different mode prompts the user to review existing pages.
- Translate searches language names and codes, matches quick phrases across both languages and asks before replacing an existing draft. Clear supports restoring the last text during editing.
- Focus and Wind Down show a projected finish time and adjustable durations. Wind Down supports silent starts, mute and restore without extending the timer.
- Both voice settings screens share one microphone test flow. Missing models lead to setup. A result shows the accepted transcript or recovery advice. Leaving the test clears its result and cancels capture. Speech Lab retains the detailed diagnostics.
- Provider setup separates unsaved changes from checks of saved credentials. It rejects blank initial keys and malformed OpenRouter drafts, permits discarding edits, and exposes manual connection and answer rechecks. Remote answer tests still require consent.
- New control strings cover English, Latvian, Polish and Russian.

## Verification

One combined debug build completed in 31 minutes 25 seconds. The selected local suites reported 644 passed across 101 suites with zero skipped. Gradle reused unchanged module results.

| Test group | Passed |
| --- | ---: |
| App | 534 |
| OpenRouter | 55 |
| LiteRT | 33 |
| AI error presentation | 15 |
| Sherpa speech | 5 |
| Tool operability | 2 |

Android 15 emulator instrumentation passed 17 integration tests and one resident-model test. The tests included Studio, workspace continuity, Canvas, speech decoding, request handling and model transfers. Gemma 4 E2B completed five CPU turns with the existing verified model. Turn times in milliseconds were 4405, 544, 458, 506 and 477.

The emulator downloaded and verified Whisper Tiny and Silero VAD, resumed SmolLM2 from 65,536 bytes and checked the final digest. The Gemma 4 E2B and E4B public sources returned the expected first 4 KiB and advertised lengths. Full fresh Gemma transfers and gated model authorization remain unverified.

OpenRouter public catalogs returned HTTP 200 with 470 text, 50 speech and 40 transcription entries. The keyless request returned HTTP 401 as expected. Ordinary replies, streaming, throttling and rejected credentials were exercised on loopback. Live authenticated provider responses remain unverified. Voice recognition used a recorded sample, with no live microphone or audible playback test.

## Walkthrough

1. Import a three-page PDF. Move page two earlier, rotate left, remove, undo, redo and cancel. Check all three pages return in order. Apply a rotation and move, switch to Read and try importing another PDF. Check that returning to the scan preserves the three pages.
2. Select Latvian using `lv`. Type a draft, search Quick phrases for `paldies thank` and edit the match. Cancel and check the draft. Confirm the second time, clear and restore, then translate. The built-in result is `Paldies!`.
3. Increase Focus from 25 to 26 minutes and decrease the break from five to four. Apply, start and end. Start a silent five-minute Wind Down timer, restore the previous volume, choose Rain and check the finish time stays fixed.
4. With no listening model selected, open both mic test entry points and check that setup is offered. In the provider directory, verify Save securely stays disabled for an empty or malformed OpenRouter draft. Discard the draft.

The emulator walkthrough passed with no Halo entries in the crash buffer. The local review at `app/build/reports/halo-everyday/index.html` includes 17 screenshots. Picsart checked 2,019 pairs of anonymized label and icon bounds across those screens and reported no overlaps or off-canvas bounds. This covers the sampled layouts only.
