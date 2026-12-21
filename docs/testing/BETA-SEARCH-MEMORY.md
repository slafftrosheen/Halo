# HALO beta · Search and Memory

## Try a saved search

1. In a new chat, choose **Search saved content**. In an existing chat, look in **Chat options**.
2. Choose a collection and enter one topic. **Add to draft** lets you edit the request before sending. The picker offers Saved work, Notes, Memory, Headlines, Scans, Recordings, Sheets, Translations, Calculations, Measurements, Map notes, Canvas and Studio. The four UI languages share the same routing table.
3. For a known Notebook note, try “Find Skylark across all tools” followed by “Read item 1”. A follow-up should reopen the matching saved object. Edits and changed permissions can invalidate a result.
4. For a personal fact, try “Remember that my demo project is called Sunflower”. Verify the exact text before approving. Start a new chat and ask “What do you remember about Sunflower?” Correct or forget the fact in Memory, then repeat the question.

Saved work searches committed items from the Library. It excludes unsaved editor state. Memory and Headlines have separate access checks. Saved headlines come from the user's configured sources and local article cache. A result list does not imply a live network refresh.

## How to verify

- Run the language tests and interpretation tests for typed and final speech transcripts. These cover the different inputs to the same registered tools. They do not measure microphone capture.
- Use the installed registry check in `HaloRecallContractTest`. Read operations must be queries. Both explicit saves must retain non-replayable write contracts. Memory must require approval. Verify no Memory success message appears on a pending, rejected or unknown outcome.
- Use `MemoryRepositoryTest` to check corrections, forgetting, current versus historical facts and cloud restrictions. Only current, scoped, revalidated records may supply compact replies. A normal Library request must not silently add private memories.
- Use `WorkspaceSavedContentTest` and `WorkspaceSearchEngineTest` for current versions, blocked content, selected passages and source filtering. Large, linked, selected, attachment-bearing and structured records still use their individual owner checks.
- Use `MeasureRecallDeviceTest.batchedNotebookSearchMatchesIndividuallyReopenedResults` on an isolated emulator. It creates 72 synthetic notes in a temporary in-memory Room database, then checks four matching IDs and versions in order. Compare three warmed runs of opening every candidate individually against three runs of the actual compact search tool. The benchmark logs medians under `HALO_SEARCH_TEST`. It does not impose a device-dependent timing threshold.
- Try “Is the Gemini provider configured?”, “Is the Whisper Tiny speech model installed?”, “Split 64 among 4 people”, “What is 12.5 percent off 80?” and “How many minutes are in 1.5 hours?” Verify the named inventory or calculation tool handles each request, including an honest empty result when the requested item is absent.

## Performance boundaries

Small Library queries skip the global index when the selected owner supplies the full candidate list. For larger sets, up to 100 recent IDs are combined with up to 64 index hits. Plain notes are compared in windows of 24. A matching item is reopened before display. Search can therefore cost more for complex documents or a large collection. A search result is never a durable copy of the saved text.

Chat, Activity and approval surfaces can share a history transaction that began after their invalidation. The newest 256 rows may reuse decoded values only when the persisted row and step payloads still match. The last observer releases the snapshot. Checks for one run and mutations still read the database directly.

## December 16, 2026 verification

The bundled debug APK is 665,024,544 bytes. Android Build Tools verified a v2 signature with the Android Debug certificate. The output APK, the copy at `releases/halo-beta-phone.apk` and the installed emulator base APK matched SHA-256 `f0ee66e19cd882c1b63ad380e17d883bfa3413bf5459f77b1de2cc9666c9c34e`. This is a local QA build.

| Selected JVM and Robolectric groups | Passed |
| --- | ---: |
| Language | 86 |
| Interpretation | 46 |
| Reasoning | 8 |
| Cognition | 454 |
| Android app, 55 selected suites | 370 |
| OpenRouter | 55 |
| **Total** | **1,019** |

The combined Gradle invocation completed in 33 minutes 55 seconds with no failed, errored or skipped tests in these results. The first instrumentation run exposed a test declaration error. Kotlin inferred the return type of the benchmark from the final logging call. JUnit required Unit and rejected the entire two-test class. The correction affects only the test APK.

### Voice, cloud and local inference

- Whisper Tiny decoded a synthetic audio fixture containing the words “calculator” and “time”. The suite also exercised speech decoding, consent, stale capture handling and simulated service responses. No physical microphone was used.
- Public OpenRouter text, speech and transcription catalogs returned HTTP 200 on the emulator. Keyless chat returned the expected HTTP 401. Loopback cases exercise a successful chat, rejected key, throttling, speech and transcription. An authenticated cloud completion with a user's key was not tested.
- Download checks cover SmolLM2 135M Instruct, Whisper Tiny and voice activity files including an interrupted transfer. Public Gemma 4 E2B and E4B URLs returned HTTP 206 with the expected catalog size for the first 4,096 bytes. Those are range checks.
- The separate Gemma 4 E2B CPU test used the previously downloaded 2,588,147,712-byte model with a pinned digest and a 1,024-token context. All five resident turns passed. Their measured durations were 4,660, 1,250, 1,533, 1,442 and 1,550 ms on this emulator. The engine closed cleanly. E4B was not run.

### On the Android 15 emulator

All 23 instrumentation tests passed together on the rerun after rebuilding only the test APK. The application hash remained unchanged. This included the installed tool contracts, workspace and Studio continuity, Canvas receipts and cards, Measure recall, the search comparison, OpenRouter, audio decoding and model transfers. Gemma endurance passed separately, for 24 device tests in total.

| Warm median over three runs | Time | Results |
| --- | ---: | --- |
| Individually reopen all 72 notes and verify matches | 1,171 ms | Four |
| Batched search, including owner checks for matches | 95 ms | Same IDs, revisions and order |

The 12.3× speedup is specific to this plain-note comparison on the Android 15 x86_64 emulator. It measures the search owner, excluding typing, model inference and screen drawing.

### Interactive checks

- Chose Notes, typed Skylark and verified the editable draft. Sent it, found “Amber lights at dusk” and reopened **Refine search** with Notes retained. Searching across tools found the same note. “Read item 1” reopened it with a return action.
- Saved the synthetic Sunflower fact only after the review dialog showed the precise text. The tool reported a pending action before approval and confirmed it afterward. The first restart included a long interruption and one admission timeout. The draft survived. A retry read the correct saved fact. After a second force-stop and a new chat, Memory returned it on the first attempt. The original timeout was not reproduced and its cause remains unverified.
- A Gemini name lookup reported setup needed on the test profile. The permanent model inventory correctly distinguished the absence of an installed Whisper Tiny model from the temporary recognition fixture.
- Conversion returned 90 minutes for 1.5 hours. Splitting 64 four ways gave 16. A 12.5% discount on 80 gave 70. A rectangular room of 4.5 by 3 metres returned 13.5 m² and a perimeter of 15 metres.

- The routine and Today page searches reported no matching entries and suggested how to broaden the lookup. The voice configuration tool reported the missing local Kokoro pack. The configured news source returned five of 24 cached stories on the first page with visible stale labels.
- In the Library, Skylark returned four items and the Notes filter narrowed this to one. In **Find related notes**, typing Skylark filtered the available sources without checking any of them. The emulator had no verified semantic search model installed. Index creation and semantic matching were not tested.

### Local evidence and installation

The local gallery is at `app/build/reports/halo-recall/index.html`. It links 25 emulator screenshots to this build. The adjacent `source.sha256` records 69 touched source and resource files. The layout check in `layout.csv` covers 3,590 pairs of visible text and icon bounds across the 25 screens. Picsart received anonymized rectangles only. It reported no overlaps or off-canvas rectangles. This is a geometric check on one screen size, not a full accessibility audit.

The Xiaomi 14T received the previous verified debug package at the start of the session. Its installed SHA-256 matched `514bac9418cf3cdbcfb5faa38f8b5fe7d2e6dc99510f287de2cfa0226623fda3`. It disconnected before the new package was ready. The new APK was installed and tested on the emulator. No physical phone UI or microphones were used for testing.
