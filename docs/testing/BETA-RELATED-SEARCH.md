# HALO beta · Related notes and saved results

## Cases to try

| In Chat | Expected owner and behavior |
| --- | --- |
| Find related notes about kittens | Notebook searches the approved local text index by meaning. If setup is incomplete, the reply identifies what is missing. |
| Find Skylark in my notes | Notebook checks saved titles and text. This path requires no embedding model. |
| Find Park in my saved places | Maps filters place titles, excluding coordinates and private map notes. |
| Find fractions in my Study goals | Study searches active session goals. This does not open lesson content. |
| Convert 8 km to metres, then send “Remember this result” as a separate message | Review the verified conversion before saving to Memory. Check it in a new chat with “What do you remember about conversion?” |
| Find the area and perimeter of a 4.5 by 3 metre room, then send “Save this result to Notebook” | Review the note title and the two quantities. An approval is required before creation. |

The result actions in Chat fill a draft. The user can edit or cancel it. Only an immediately preceding confirmed calculation, conversion or rectangular room result from the same chat qualifies. HALO rechecks the recorded invocation, reply, active conversation, original tool access and destination policy. Changed answers, provider prose, arbitrary articles and stale chat references cannot supply a write. Approval, scope and non-replayable write behavior remain with the existing Memory and Notebook tools.

In Calculator and Convert, the Library review provides a searchable title, a preview and an option to exclude the new note from AI. The in-place save uses the existing Calculator origin. The conversation action creates an ordinary Notebook note. These two paths intentionally have different sources.

## Semantic search boundaries

**Search saved content → Related notes** requests passages from the local index. Set up that index under **Library → More → Find related notes**. Choose a verified local model and approve sources. Using them in a local assistant reply requires separate consent. Changing the selection resets that consent. A Chat search does not enable indexing, authorize a source or download a model.

The assistant path uses `halo_search_notebook` with `related=true`, `compact=true` and one topic. It requires an active local tool run and returns setup state or up to three distinct text passages. No page offsets or ordinary item IDs are accepted for this mode. Existing title and literal searches remain available independently. EmbeddingGemma 2 270M is the text option. The 740M model has separate media support requirements.

Each index phase checks permissions once per distinct workspace, source and revision. A fresh check follows native embedding. The assistant reopens each eligible source and checks the excerpt against the current content, then verifies that its binding and permissions are unchanged. Disabling access, selecting only a passage or excluding the source must prevent further whole-source recall. Maps and Study title searches disclose when they only cover the most recent 1,000 records.

## Test procedure

- Run language, interpretation, reasoning, cognition, OpenRouter and selected Android app tests in the same Gradle invocation. Verify exact typed and speech-final intents, approval, role gates, invalid metadata, selection changes and source refresh.
- Run the installed contract tests and the Android 15 emulator suites. Use the synthetic audio fixture for recognition and the public catalog plus loopback cases for cloud transport.
- For `EmulatorSemanticSearchTest`, supply `publicSemanticCheck=true` on the emulator. This opts into one public catalog download in an isolated profile. No saved user model choice, chat profile or source selection is changed. The fixture checks the artifact digest, indexes three synthetic notes, leaves a fourth note unselected, then tests similarity, local Chat consent, remote denial, exclusion, edit invalidation and index removal.

## December 16, 2026 · First combined pass

The combined Gradle selection passed after correcting a test that counted only the post-embedding permission check. The implementation performs both preflight and publication checks. The regression test now expects two checks when indexing a five-chunk source and two fresh checks during a query that changes permissions.

| Test group | Passing tests |
| --- | ---: |
| Language | 88 |
| Interpretation | 46 |
| Reasoning | 8 |
| Cognition | 457 |
| Android app, 57 selected suites | 388 |
| OpenRouter | 55 |
| **Total** | **1,042** |

There were no failures, errors or skips in this selection. The v2 debug signature verified. The app APK, release-folder copy and installed Android 15 emulator base APK matched SHA-256 `aa76ffb12be483219d5dece9c89ea58ac757dc536292312387ba68491bef398d` (665,054,612 bytes). The following checks used this app build.

- 23 instrumentation tests passed together. In the warmed 72-note comparison, individual reads took 876 ms and batched reads 73 ms at the median of three runs. All four IDs, versions and their order matched. This comparison covers plain notes.
- Whisper Tiny decoded a synthetic recording with the expected calculator and time keywords. Audio decoding and voice service boundary cases passed. No live microphone or physical voice interaction was tested.
- The public OpenRouter catalogs for text, speech and transcription returned HTTP 200. Chat without a key returned the expected HTTP 401. Loopback requests tested success, key rejection, throttling and audio consent. No authenticated cloud completion was sent to an external provider.
- The transport checks included public downloads, file verification and resume for small language and speech artifacts, and HTTP range checks for both Gemma 4 models. A separate local Gemma 4 E2B CPU test passed five turns on the emulator. Observed durations were 5,620, 1,775, 1,811, 1,825 and 1,939 ms.
- The first semantic fixture used an unbound coordinator with no live memory reading. Its next version waited for a foreground lifecycle event that headless tests do not receive. The corrected test uses HALO's Android workload probe after storage startup. The admission policy and application APK are unchanged.

- In the corrected fixture, the 164,626,432-byte 270M model verified and produced 768-dimensional vectors. A question about caring for a young cat ranked the kitten note first among three chunks. The score margin was 0.201. The fourth note remained unselected. The checks for local assistant access, remote denial, source withdrawal and edit invalidation all passed.

## Issues found during interactive verification

1. Chat's result buttons created the correct drafts, but the composer disabled Send without an answer provider. The composer now checks the same explicit result destinations used by semantic routing. Regression tests exercise both buttons, the translated requests and all 56 localized search drafts. A pending review still blocks submission.
2. On the 360 dp-wide emulator, the lower edge of the Calculator result initially fell under the instrument bar. Convert now clears input focus and requests scroll space for the result or error once on submission. A 204 dp high pane test checks both actions. A restored pane or change of equivalent units does not initiate a submission. The English Library button now reads “Save to Library”.

## December 16, 2026 · Corrected build

The host restarted during app tests. The retry reused the compiled outputs and completed the Gradle invocation. The selected results cover 1,044 tests in 186 suites with no skips, errors or failures. The 57 Android app suites now contain 390 tests. The other group counts above are unchanged.

The release-folder copy, the build output and the installed base APK for `com.aistudio.braintool.xkqzps` on `emulator-5572` (HaloBeta35, Android 15) matched SHA-256 `3454a07cf9fbedc3f52a6a7284883ca626437149673f454c74241045373d19ea` (665,054,612 bytes). Both APKs installed on the emulator verified with the Android v2 debug signature. The input manifest at `app/build/reports/halo-related/source.sha256` records 62 changed source, test and resource files in this batch, with manifest SHA-256 `9e336919f3c1c472001c4406f0498b559a39d346cd07f05c756bc29a66af2ef4`. The workspace also includes earlier uncommitted changes.

All 25 Android 15 tests passed on the installed build. The standard group included 23 tests. Local Gemma and on-device semantic search ran separately.

- On 72 plain notes, individual reads took 1,054 ms and batched reads 67 ms at the median of three warm runs. The resulting four items and their ordering matched. This measures the plain-note retrieval path, not embedding latency.
- The public catalogs returned HTTP 200 for text, speech and transcription. A keyless chat request returned 401. The five cloud tests include loopback coverage. No personal provider key was used. The five model-transfer tests passed.
- Whisper Tiny decoded the synthetic speech fixture and identified the calculator and time keywords. The audio decoder check also passed. Local Gemma 4 E2B completed five CPU turns in 5,861, 1,768, 1,744, 1,914 and 1,784 ms.
- The isolated 270M semantic test passed again, including SHA verification, 768-dimensional vectors, a top pet-care match with margin 0.201, and all four filtering and invalidation checks. Its temporary files were removed after the test. The normal emulator profile was left without a selected search model.

### App restart and UI checks

The synthetic Android 15 profile used the local action path with no configured answer model. An app restart here means stopping the app process, reopening it and choosing a fresh chat. No live microphone, physical phone UI or authenticated Power route was exercised. The IDs below are interaction receipts, distinct from stored object IDs.

| Workflow | Typed local route | State after restart | Spoken request / authenticated Power |
| --- | --- | --- | --- |
| Convert 8 km to metres, then Remember | `halo_calc_convert` displayed 8 km = 8000 m. The Memory review showed that same fact. `halo_remember` transitioned from WAITING_FOR_INPUT to CONFIRMED on interaction `f96c46ee-6bf7-4a59-8a0c-bc7b20bf07c7`. | `halo_search_memory` returned the matching fact. | NOT_RUN / NOT_RUN |
| Measure a 4.5 by 3 metre room, then Save note | `halo_measure_outline` returned area 13.5 m² and perimeter 15 m. `halo_create_note` waited for approval and confirmed interaction `0348739a-e0d2-40e4-a44f-adda4e272542`. | `halo_search_notebook` found both quantities when asked to find 13.5 in Notes. | NOT_RUN / NOT_RUN |
| Exclude a Calculator result from AI | Converted 12.5 m to 1250 cm in the Calculator UI. Review hid the AI and Canvas/Study actions once exclusion was selected. The receipt confirmed exclusion. “Open in Notes” displayed the original conversion. | A Chat search for 1250 returned no matching notes. | NOT_RUN / NOT_RUN |

Maps and Study returned honest empty states for the synthetic name and goal queries. Scans offered a new search. Chat explained the missing semantic model and the Library setup screen described the two options. The signed build was inspected at 720 × 1520. The corrected Convert screen displayed both actions above the toolbar. One presentation issue remains. The generated room note repeats the measurement values in the title and body, which makes the preview verbose.

The [local gallery](../../app/build/reports/halo-related/index.html) contains 23 screenshots from this APK. Picsart's layout checks received anonymous text and icon rectangles, without screenshots, messages or content. They reported no overlaps or off-canvas rectangles across 2,737 pairs in [the layout summary](../../app/build/reports/halo-related/layout.csv). This checks the captured label bounds only. It does not cover every interactive hit area or screen size.

### Phone installation

At the first check the Xiaomi 14T was connected. The previously verified APK was installed in place, preserving app data, and its installed SHA-256 matched `f0ee66e19cd882c1b63ad380e17d883bfa3413bf5459f77b1de2cc9666c9c34e`. The phone disconnected before this batch was ready and was absent at the final ADB check. The corrected build above was installed and tested on the emulator only.
