# HALO beta · Reading saved results and Memory

## Try on the test build

| Start | Follow-up | Expected behavior |
| --- | --- | --- |
| Search my memory for conversion | Read the first memory | Check the current version and scope before showing the saved text. |
| Show my saved work | Read item 1 → Read the next result → Read the previous result | Move between items from the same displayed page. “Keep reading” stays within one item. |
| What did I save in Measure? | Read the first measurement | The first displayed row must be a Measure save. A mismatched type asks for clarification. |
| Search my notes for room | Read item 1 → Back to results | Return to a fresh search with the original filter. |
| In Chat, hold Talk → scroll down in Places → Chat actions → Tools → Local actions | Pick a calculation, conversion or room measurement | Put the example in the draft. It runs only when sent. |
| Library → enter a query → Find related notes | Open Library text search | Keep the words in the Library field without enabling embeddings or sharing automatically. |

## Ownership and access

The working tree is based on `9892a8b7a138` and includes earlier changes. This batch uses the existing versioned ToolOperability contracts. The on-device registry review is `HaloRecallContractTest`.

- The new detail path is a read-only `workspace.read` query. `halo_search_memory` returns up to five current snippets. `halo_read_memory` accepts the selected id, a SHA-256 version and compact mode. The Memory executor and BoundedMemoryContextSource recheck activity, expiry, scope, source permission, sensitivity, version and cloud policy. Compact output is bounded to 3,600 JSON characters, with up to 1,000 characters of text and an explicit truncation flag. Episodes cannot supply this result. The ordinary exact-id path remains available to existing callers.
- `halo_search_notebook` → `halo_get_workspace_object` and `halo_source_query` → `halo_source_get` retain the Library and article version guards. To switch results, the native dispatcher checks the current chat, run, interaction, call, receipt and displayed answer for each turn back to the list. An intervening answer, unmatched item or missing receipt breaks the chain. The search owner resolves the original filter again for “Back to results”. Numbered selectors never execute instructions embedded in saved material.
- Chat's local examples use the existing registry-backed Calculator, Measure, Notebook, Maps, Study, Routines, Today pages, Memory, Sources, voice, recognition and provider operations. Selecting an example is a draft action. A fresh availability check precedes insertion. English, Latvian, Polish and Russian strings use the language router shared by typed and speech-final requests.
- Related notes use the approved local index through `WorkspaceSemanticService`. Assistant access requires separate consent. The Library can filter and preview selected sources and expand matching passages. Approval remains limited to 64 sources. The text-search fallback carries only the query.
- Existing host permissions, Skills, conversation policies, Kids, Private and Power settings remain authoritative. There are no new write operations, replay rules or automatic cloud calls in these flows. An interrupted or unverified read requires a fresh selection or search.
- OpenRouter speech and transcription requests distinguish stop/configuration changes, consent rejection and network failures, including disconnects after the response starts and call timeouts.

## December 17, 2026 · Verification

At the start of this batch the Xiaomi 14T was connected. The previously verified APK installed successfully as an update. Its installed SHA-256 was `e0756d150b89917656d5651e96838431f423e4fa934b065a3ee6556117dab5f1`. UI and instrumentation checks use the isolated Android 15 emulator only.

### First APK and desktop regressions

The first run produced both APKs. Of 1,136 selected tests one new expectation reversed the order of the 85th note and the board after it. The picker preserves the relative Library order. Only `NotebookLocalSearchSourcesTest` changed in the rerun. The resulting application APK hash stayed identical.

| Module | Suites | Passed |
| --- | ---: | ---: |
| Language | 17 | 95 |
| Interpretation | 6 | 47 |
| Reasoning | 2 | 8 |
| Cognition | 102 | 459 |
| Android app selection | 67 | 470 |
| OpenRouter | 4 | 57 |
| **Total** | **198** | **1,136** |

The combined gate passed with zero errors, failures or skips. The OpenRouter set includes a call deadline and partial-body interruption for speech and transcription. The cognition tests include version mismatch, crossing conversations, missing history, intervening edits, inappropriate item types, reading direction and return to the original search. The Memory repository tests exercise corrected and forgotten facts, revoked source permission, denied cloud access and inactive project scope.

The first [53-file input manifest](../../app/build/reports/halo-results/first-apk/source.sha256) has SHA-256 `c255f2208548997b9a59578958e64772386af544ddee5f398b88dea1c40eac1c`. Both app and test APKs passed Android v2 signing checks. The debug APK was 665,134,856 bytes. After the Xiaomi reconnected, the update installed successfully. The installed base APK, release-folder copy and emulator build all matched SHA-256 `0d0e586dfa2acdde554ad6837f24a1c65bf42b8982b4c70a6940e76545571f8c`. No physical phone UI or microphone tests were performed.

### First emulator pass and corrections

The emulator passed the registry review, seven cloud checks, five transfer checks, five local Gemma turns and all six semantic ranking questions. The first regular set had one speech failure out of 25. Whisper Tiny decoded a synthetic “Show me my saved places” as repeated words. The Android gate correctly emitted `REPETITIVE_HALLUCINATION` and the test expected a successful mapping. On Windows, Sherpa 1.13.8 with the same model reproduced the repetition and substituted “safe” for “saved”. This remains a recognition limitation. The updated test retains the same audio, verifies rejection with the original capture ID and then requires a new “List my saved places” recording to reach the exact Maps operation with no arguments beyond compact mode. No repetition thresholds changed. Rejected speech now has shorter recovery guidance and a bounded preview. Editing still loads the full transcript for manual review.

On this APK, Memory request `141c1251-d870-4c66-b5f4-acaf264b2bbb` waited for explicit confirmation, then returned the exact saved conversion. The review dialog repeated “Read” twice. It now explains the requested entry and privacy implications. A three-step navigation check went from a 26 m² room to a 13.5 m² room and back. The older note repeated both measurements in the title. Display now shortens only the exact duplicate in a single-page result note. No saved data was rewritten.

### Corrected APK and emulator checks

The [59-file manifest](../../app/build/reports/halo-results/source.sha256) for the final batch has SHA-256 `84f68484d6e69e3898d47c051bd66d522ce8ca93e5538a0617cecc394138263f`. The [debug APK](../../releases/halo-beta-phone.apk) is 665,138,420 bytes. It and the test APK passed Android v2 signature checks. The build, release copy, Xiaomi 14T installation and HaloBeta35 emulator installation all matched SHA-256 `196e46bd3bd929d69caf656a397a9018638c6d182e111077e33d27aedd71f94a`.

**1,139 tests in 198 suites passed**, with zero failures, errors or skips. Cognition now has 460 tests and the Android app selection has 472. The other group counts remain the same. **27 emulator checks passed** on Android 15 (25 regular checks plus two opt-in model checks). The final run verified the following.

- The installed tool registry passed its read-only, operability and reviewed-write checks. Workspace, Studio, Canvas and Measure tests passed. A 72-note search returned the same four hits in the same order. Median retrieval across three warm runs was 95 ms for batched reads and 1,225 ms for individual reads. The comparison uses the two strategies on one build.
- The seven cloud tests covered public catalogs, keyless rejection, consent, request handling, interrupted streaming, partial audio and recovery. Live OpenRouter text, speech and transcription catalogs returned 200 with 472, 51 and 40 entries. Chat without a key returned 401. Successful completions and audio used a loopback server. A live authenticated response remains unverified.
- Public model checks covered a small text model, Whisper Tiny, voice activity files and a resumed download. The public Gemma source size matched the catalog. An existing local Gemma 4 E2B model completed five CPU turns in 5,982, 1,812, 1,335, 1,760 and 1,543 ms.
- The real Whisper Tiny decoder processed synthetic 16 kHz PCM. Notes about music reached `halo_search_notebook` with the exact filter `music`. The looping Maps audio was rejected. The separate retry “List my saved places” reached `halo_maps_saved_places`. The fixture compared typed and recognized calls through the interpretation engine and checked their registered arguments. It intentionally did not execute those calls or use the microphone.
- EmbeddingGemma 2 270M was downloaded and verified in a disposable profile. The 164,626,432-byte artifact produced 768-dimensional vectors. The intended source ranked first for all six questions against three selected English notes, including pet-care questions in Latvian, Polish and Russian. Those three took 959, 1,112 and 1,012 ms. The exclusion test verified both direct search and assistant results after editing one note and excluding another. Unselected sources, remote access, consent withdrawal and removal were checked. This small test does not measure general retrieval accuracy.

### Final UI and readback

The [25-screen gallery](../../app/build/reports/halo-results/index.html) shows the emulator steps. The [layout check](../../app/build/reports/halo-results/layout.csv) sent anonymous visible label rectangles to Picsart. At 360 dp width no overlaps or off-canvas labels were flagged across 3,686 checked pairs. This only tests the captured text geometry. All 59 input checksums still matched after the UI pass. The Xiaomi installation was independently verified again at the end of the session.

| Workflow | Typed on emulator | Spoken on emulator | Typed Power | Spoken Power | Readback |
| --- | --- | --- | --- | --- | --- |
| Memory search → approval → exact read → return | PASS | NOT_RUN | NOT_RUN | NOT_RUN | The previous day's 8 km = 8000 m conversion appeared as a fact with global scope. Read `9873cc47-e0d3-4a58-83a1-d74e1a965897` required explicit approval. The fresh search `b8a5517c-f14b-4042-975f-dd372f0d18a2` returned the matching entry. |
| Saved work → first → next → previous → item 2 → return | PASS | NOT_RUN | NOT_RUN | NOT_RUN | A 26 m² room, then 13.5 m² without the duplicate title, then 26 m², then 13.5 m². Separate confirmed reads `b7e6b567-caf1-4ed4-b516-99235526592c`, `626cb03f-1ca7-4a4b-aceb-cf7924f2b2bf`, `d7c3d688-4f43-4425-8d07-9acf15fc31f2` and `17514b01-e3a2-4757-8b9a-df495f31d6ef`. The search owner returned the list again. |
| Tools search → editable example → conversion | PASS | NOT_RUN | NOT_RUN | NOT_RUN | Searching “minutes” exposed the two-hour example. The draft was edited to three hours and produced 180 min in `c7a23d92-30d4-40e0-819c-d6be3aebc73a` with Remember and Save note available. No write requested. |
| Library → related search setup → text search | PASS | NOT_RUN | NOT_RUN | NOT_RUN | “Skylark” and all six results remained in Library. No model selection or consent changes. |

The default phone layout places the assistant catalog behind the Talk menu. The main Tools tab opens the instrument gallery. The fresh availability check introduced a noticeable delay on this memory-constrained emulator before adding a draft. The installed-model source filters and expanded passages have automated coverage but were not visually exercised with an installed model. The isolated semantic check removed its temporary model and database. These checks do not establish end-to-end voice or authenticated Power acceptance.
