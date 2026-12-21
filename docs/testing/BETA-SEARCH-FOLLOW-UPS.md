# HALO beta · Follow-up searches and measurements

## What to try

| Start with | Follow up with | What to check |
| --- | --- | --- |
| Find conversion in my scans | Search the same topic in Memory | Only the filter “conversion” goes to the Memory search. No scan content is copied. |
| Find travel in my notes | Search for that in my saved places | Maps searches saved place names. Map notes are a separate search in the Library. |
| Find cycling in my Study goals | Find that in my headlines too | HALO checks saved articles from selected sources. This does not refresh the feeds. |
| Find related notes about kittens | Search the same topic in Notes | Search the literal text even if a semantic model is missing. |
| Convert 8 km to metres | Convert that to centimetres | The conversion uses the original 8 km, with no intermediate rounding. |
| Measure a room 6.5 by 4 metres | Convert the area to square feet | Only the area is converted. Use the separate perimeter action for a length. |
| Measure a room 6.5 by 4 metres | Save this result to Notebook | Verify the short title and both quantities before approving the new note. |

## Guardrails and ownership

**Search elsewhere** opens an 18-choice destination picker. Selecting one prepares a prompt. **Add to draft** leaves it editable in Chat. **Refine search** starts a fresh query. The destinations cover saved work, Notes, Related notes, Memory, Headlines, saved places, Study goals, Routines, Today pages, Scans, Recordings, Sheets, Translations, Calculations, Measurements, Map notes, Canvas and Studio.

The model-free route accepts a typed or final speech command through the same language and interpretation functions. The current conversation must permit history and tool use. The runtime verifies the immediately preceding native turn, its interaction, invocation, successful tool receipt and displayed answer. Only a flag and scope are added to the presentation metadata. The previous tool's topic is revalidated by the destination. A source's publisher filter, selected row, article text, summary, remembered fact or model answer cannot supply that topic. No additional source or model access is granted. Retargeting rechecks the source and destination policies. Long or unsupported names require a new search.

The registered read operations are `halo_search_notebook`, `halo_search_memory`, `halo_source_query`, `halo_maps_saved_places`, `halo_study_sessions`, `halo_routines_list`, `halo_page_list`, `halo_measure_outline` and `halo_calc_convert`. They retain their existing tool descriptors, read scopes and schemas. Only explicit writes via the existing `halo_create_note` and `halo_remember` paths request approval. The room title uses the wall inputs and the body retains the two computed values. Existing records are left in place.

Memory browsing offers tags belonging to visible pages and lets people remove filters one at a time. Suggestion approval waits for a check of the current text. Changing a draft invalidates its old conflict check. Simple cards retain stale and unverified warnings.

## Verification method

Run the selected language, interpretation, reasoning, cognition, Android app and OpenRouter tests together. On the isolated Android 15 emulator, opt in to `haloSpeechFixture=tiny`, `publicCloudCheck=true`, `publicModelTransfers=true` and the separate `publicSemanticCheck=true` test. Test the public catalogs and unauthenticated rejection separately from loopback requests. Keep speech recognition, action mapping, approval and durable readback distinct. Use only synthetic examples.

## December 17, 2026 · Build and test results

The first Gradle pass exposed a JVM method-size limit in one expanded coroutine test. Splitting the instrument and search cases into separate suspend functions retained all assertions. The combined rerun completed successfully.

| Group | Suites | Tests |
| --- | ---: | ---: |
| Language | 17 | 93 |
| Interpretation | 6 | 47 |
| Reasoning | 2 | 8 |
| Cognition | 101 | 457 |
| Android app selection | 61 | 410 |
| OpenRouter | 4 | 55 |
| **Total** | **191** | **1,070** |

All selected reports showed zero failures, errors or skips. Coverage includes 18 ordinary and 18 same-topic prompts in each of four languages, typed and speech-final interpretation, immutable receipt checks, cross-chat and changed-answer refusals, named lookups, area versus length conversion, Memory conflict handling and large-text controls.

The 665,086,920-byte debug APK and release-folder copy matched SHA-256 `c31964fee277468a836a0eeab6caff1e65ca1de913b107cb50bbbb64b1a0aa63`. Android v2 signing verified. The batch manifest at `app/build/reports/halo-followup/source.sha256` records 42 modified or added inputs and has SHA-256 `47ed02ba86519ca68fdd9d00ae05401c503f99ea58a0c7f03f97ea6ee32dde8f`. The workspace also contains earlier uncommitted changes.

### First emulator pass

The first installed APK matched the hash above. It passed 24 of 25 standard checks, local Gemma 4 E2B endurance and the isolated EmbeddingGemma test. The additional Whisper sample exposed a real search error. The decoder repeated a complete sentence twice and appended the beginning of a third. The routing selected Notes but included the echo in the query. A narrow repair now checks for an exact, repeated spoken sentence with an optional matching prefix. It only shortens the term of an already-recognized read of the same kind. It leaves typed requests, ordinary repeated words, changed sentences, dictation and writes untouched. The emulator test keeps the same PCM file and strict query assertion.

All seven cloud cases passed, including interrupted streamed tool responses, partial audio samples, subsequent clean requests, credential rejection, throttling and the consent boundary. The live text, speech and transcription catalogs each returned HTTP 200. Chat without a key returned HTTP 401. On a synthetic index of three selected English notes, EmbeddingGemma ranked the intended source first for all six prompts covering pet care, baking, astronomy and three non-English pet-care questions. This is a small functional fixture.

The visible empty-scan → Memory lookup retrieved the saved 8 km conversion from the previous day. The first 360 dp-wide rendering wrapped a single trailing letter in “Measurements”. The chooser now allows more label space and uses one column sooner on narrow screens.

### Corrected build

The combined rerun reports **1,072 passing tests in 192 suites**, with no failures, errors or skips. Cognition now has 459 tests in 102 suites including the new speech echo regressions. All other group counts remain as above.

The 665,086,920-byte debug APK, release-folder copy and Android 15 emulator installation (`emulator-5572`, HaloBeta35, `com.aistudio.braintool.xkqzps`) match SHA-256 `e0756d150b89917656d5651e96838431f423e4fa934b065a3ee6556117dab5f1`. The app and instrumentation APKs passed v2 signature verification. The final [input manifest](../../app/build/reports/halo-followup/source.sha256) covers 43 batch files, SHA-256 `8088b33ea64a32ae226c26d5d958376fe5677fcbf07cf4c23f599b99e6033f92`.

All 27 emulator tests passed on the corrected build. The standard group of 25 included the installed registry review, Workspace and Canvas checks, five transfer cases and seven cloud cases. The other two tests exercised Gemma and EmbeddingGemma.

- The unchanged Whisper Tiny recording produced the same registered Notebook request as the typed phrase “Show me my notes about music.” The test asserted the exact Notes filter, query `music`, limit, compact mode and capture identity through speech recognition, the perception bridge, interpretation and dispatcher request preparation. It did not execute a voice-triggered search or access the phone microphone.
- The live OpenRouter text, speech and transcription catalogs returned 200 and a keyless chat returned 401. Successful chat and streamed speech, recovery, consent and error handling used a loopback provider. A live authenticated response remains untested.
- Local Gemma 4 E2B completed five CPU turns in 5,499, 1,539, 1,596, 1,454 and 1,532 ms. The 164,626,432-byte public EmbeddingGemma 2 270M artifact verified and produced 768-dimensional vectors in a disposable profile. The expected note ranked first on all six searches. English baking and astronomy took 924 and 982 ms. Latvian, Polish and Russian pet-care questions took 1,021, 1,147 and 1,005 ms. Access denial, exclusion, consent withdrawal, changed content and index removal passed. Temporary model and test data were removed.
- The separate 72-note plain-text benchmark returned the same four hits in the same order. Median time across three warm runs was 71 ms for batched reads and 1,281 ms for individual reads. This is a comparison of retrieval strategies on the same APK.

### Verification in Chat

A clean app process and new chat were used for the search transfer, then another clean process and chat for note readback. The identifiers in this table are native interaction receipts for the emulator. No personal data was used.

| Workflow | On-device typed check | Evidence |
| --- | --- | --- |
| Scans → Memory | A search for “conversion” found no scans. The chooser, preview and editable draft for Memory led to yesterday's saved 8 km = 8000 m conversion. | `halo_search_memory` confirmed `8567e598-5deb-46c2-9619-761075e74200`. |
| Measure → Notebook | The pending review showed “Room measurement · 6.5 × 4 m” with a 26 m² area and 21 m perimeter in the body. After approval and restart, searching Notes for 6.5 returned all three details. | `halo_create_note` waited for input then confirmed `51cdac59-09d5-48c9-9f16-5ce1779c532f`. Readback confirmed `031a0e90-38ea-4a4b-9182-57ece3314337`. |
| Change units | Follow-up conversion produced 800000 cm from 8 km. The area chip turned the room's 26 m² into about 279.86 ft². | `halo_calc_convert` confirmed `4e27b52d-0d5b-49a2-a3a1-cb5b7f0af7ea` and `1f22d6c3-c5f8-4fdf-9c11-03653715972e`. |
| Change search destination | A synthetic “Bluejay” goal lookup continued through saved places, Routines, Today pages and Headlines. Each new read showed the filtered empty state. | Verified separate receipts for Study, Maps, Routines, pages and sources, ending with `halo_source_query` interaction `d8325d61-7f60-4f87-9509-fb91986e9b91`. |

For these workflows, physical phone UI, spoken end-to-end execution and authenticated remote-provider execution remain NOT_RUN. The isolated voice fixture verifies command mapping for a Notes search only.

### Final UI and device checks

The same “Bluejay” search continued from Headlines to Studio and Canvas, with separate confirmed Notebook reads `0906d55a-fd4a-4c6f-98ab-945c89b5bf5e` and `ede96ae1-3704-436c-aadd-8dfd80e6358b`. Neither scope contained a matching record. With the temporary semantic profile removed, asking about related notes on kittens showed search-model setup guidance. Repeating the topic in ordinary Notes completed a literal search.

In Memory, the People filter narrowed two saved test items down to no matches. Closing the filters kept the active choice visible. Clearing it restored the list. Opening the saved conversion showed its approval, scope and usage. No saved record was changed by this check.

The [emulator gallery](../../app/build/reports/halo-followup/index.html) contains 27 captures from the corrected APK. The [layout check](../../app/build/reports/halo-followup/layout.csv) used anonymous label rectangles in Picsart. It flagged no overlaps or off-canvas labels across 4,810 pairs at 360 dp width. This check covers visible text geometry only. Long replies can require scrolling to reach follow-up actions. All 43 build input hashes were rechecked after capture.

The Xiaomi 14T received the previously verified debug build at the start of the session. Its installed SHA-256 matched `3454a07cf9fbedc3f52a6a7284883ca626437149673f454c74241045373d19ea`. The phone disconnected before this batch was ready and was absent on the final ADB check. The corrected APK is available at [releases/halo-beta-phone.apk](../../releases/halo-beta-phone.apk). Only the isolated emulator ran UI and instrumentation checks.
