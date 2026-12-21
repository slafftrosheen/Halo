# HALO beta · Local actions and saved work

## What to try

| Request | What to expect |
|---|---|
| Create a note titled Shopping with text Blue paper | A literal Notebook request using the current approval rules. Review when prompted. A successful save requires matching readback. |
| Find Shopping in my notes | Search accessible saved notes by title and content. Choose a number and check the draft before sending. |
| What did I save in Measure about the kitchen? | Look for a matching measurement within the available saved records. Newly kept measurements include the reviewed reading. The photo is optional. |
| Show headlines from BBC about technology | Search stored headlines and excerpts from selected matching feeds. No implicit refresh. |
| Show more results | Ask the same owner for the next available part of the list. Numbers 1 to 5 apply to the currently displayed page. |
| Keep reading | Continue a saved note or article at the next original text position. |
| Read the previous page | Reopen the prior verified text segment or previous results page. |
| Back to results | Return to the search that supplied the displayed item. Recheck the list after changes. |
| Convert 2 km to meters | Use Calculator. Also try “What is 15 percent of 80?” or “Convert 5 miles to km”. |
| Measure a room 5 by 4 metres | Calculate the area and perimeter of a rectangular room using the specified dimensions. No camera access. |
| List my voices | Check the local Kokoro choices and the saved selection. |
| Show my speech models | List installed recognition assets. A voice activity detector cannot transcribe speech. |
| List my answer providers | Read the saved configuration. This does not test a network connection. |
| Show my saved routines | List routines without running them. |
| List my Today pages | List saved pages and section counts. |

Use the same direct commands for typed input or a final speech transcript. Some voice, provider, routine and page questions and the new navigation controls support English, Latvian, Polish and Russian. General natural-language interpretation and most native answers remain English. Selected attachments stay on the context-aware answer path.

## Operation ownership and limits

| Feature | ToolOperability v1 | Boundary |
|---|---|---|
| Notebook | `halo_create_note` CREATE | A literal title and body or explicit note text goes to Notebook. Reversible, user-policy confirmation, never replay. No attempt to fill in missing content from another Chat. A failed verification requires checking Notebook before retrying. |
| Saved work | `halo_search_notebook`, `halo_get_workspace_object` QUERY | Search by topic and origin. Each result references its own ID and source version. Read accessible committed text only. Image-only projects are identified as such. |
| Sources | `halo_source_query`, `halo_source_get` QUERY | Selected sources, active feeds for articles, publisher and keyword filters, cached versions and content revisions. No action is taken from text in a headline or article. |
| Planner and Clock | `halo_organizer_query`, `halo_clock_query` QUERY | Paged, scoped HALO records and saved city clocks. Time and date scope are evaluated on each request. |
| Calculator and Measure | `halo_calc_evaluate`, `halo_calc_convert`, `halo_measure_estimate`, `halo_measure_outline` QUERY | Strict operand matching. Calculator owns rates and calculations. The local grammar excludes currency conversions. Measure owns the outline calculation. Photo selection, point placement and optional image inclusion require a person. |
| Personal settings and routines | `halo_get_voice_configuration`, `halo_speech_inventory`, `halo_provider_catalog`, `halo_routines_list`, `halo_page_list` QUERY | Read-only owner projections. Local inventories are summaries. Larger provider, routine and Today lists show at most five entries. |
| Other registered reads | `halo_maps_saved_places`, `halo_record_status`, `halo_focus_status`, `halo_study_sessions`, `halo_discover_tools` QUERY | Existing tool, mode, profile and disclosure restrictions apply. |

### Continuity and privacy

The prompt buttons fill editable drafts. Follow-ups bind to the last matching native turn in this chat. A prior page is resolved from the last 64 preceding turns within an uninterrupted reading sequence. The reader checks conversation, request identity, tool calls, output, successful completion and the displayed answer. It uses recorded offsets and immutable item revisions. It does not derive destinations from publisher prose or model text. Missing history, a changed item or revoked access can require repeating the search.

A list is queried again under current permissions. Adding or removing entries can move results between pages. Use the displayed numbers on the new page. Access settings, private items, Kids, workspace and conversation disclosure, available tools and approvals continue to apply. Saved searches are bounded and are not an exhaustive index.

Measure commits its reviewed text with the managed JPEG. The reading is checked against the exact object, its owner and SHA-256 version. Chat does not inspect the image. Legacy image-only files are not retroactively converted. Saving an image is distinct from opening it in a new Studio project. Existing owners handle cancellation and recovery. No change to the replay policy for interrupted writes.

## First verification on December 16, 2026

The first build used the working tree on `9892a8b7a138`. The 58 source, resource and regression files in that batch are listed in the local report's `first-pass/source.sha256`. That manifest has SHA-256 `7c696d6b629e716449a97f7dcd93a858983829f9f6f5568cd9ab575b1676c48e`. It identifies this batch within the existing modified checkout.

The debug APK is 665,005,600 bytes. The assembled APK, phone copy and installed base APK on Android 15 (API 35, `HaloBeta35`, `emulator-5572`) matched SHA-256 `abb84f29f5e5c20e749b3f97ca6c61b91d6a27677c17fb866b88018c17d9a201`. Both app and test APKs passed Android v2 signature checks with the Android Debug certificate. This is a local QA build.

### Desktop evidence

952 tests passed in 175 suites with no failures, errors or skips. This includes 79 language tests, 46 interpretation tests, 8 reasoning tests, 451 runtime tests, 55 OpenRouter tests and 313 app tests in 47 selected classes. Gradle reused unchanged suites during the final verification. The first run exposed a clipped area in a short measurement preview. The final run covers the original case, the 160-character boundary and a longer match.

Coverage includes typed and final transcript routing, disabled workspace access, cross-chat and stale history rejection, literal note contents, invalid units, versioned search, paging and large-text controls. A transcript supplied to a test bypasses speech recognition. The checks do not certify every possible phrasing or replace microphone and provider acceptance.

### Installed app and connectivity

All 22 instrumented checks in the main group passed in 100.823 seconds. The installed `registry.operabilityReport(features + note)` returned an empty problem list for the seven feature groups above. The test checks 20 QUERY descriptors and the reversible CREATE operation with NEVER_REPLAY. The Measure database test verified an owned JPEG, a matching SHA-256 version and full reviewed text after reopening Room. It also checked that no hidden note or selection was created and no content URI was returned. Studio, Workspace and Canvas checks passed in the same run.

- Public model downloads passed for SmolLM2 135M, Whisper Tiny and Silero VAD. The text and VAD tests included a resume check. Gemma 4 E2B and E4B returned the requested first 4,096 bytes and advertised the expected total sizes. These were range probes.
- Local Whisper Tiny decoded the supplied test recording with the expected calculator and time keywords. MP3 decoding also passed. No live microphone, personal recording or complete spoken workflow was used.
- OpenRouter's public listings returned HTTP 200 for text, speech and transcription (473, 51 and 40 entries in this run). A keyless chat request received the expected HTTP 401. Loopback tests exercised request formatting and policy enforcement. Authenticated remote completion and live remote transcription remain unverified.

The separate local endurance test passed in 47.495 seconds. The resident Gemma 4 E2B file (2,588,147,712 bytes, SHA-256 `181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c`) ran on the emulator CPU with a 1,024-token context. Turn durations were 5,824, 1,897, 1,802, 1,841 and 1,898 ms. This measures a short resident session on this emulator. No phone performance claim is implied.

### First walkthrough

The Android UI checks used synthetic data on the test emulator. Each action required a matching fresh native result and a visible reply. The draft tests additionally verified that selecting a numbered result or navigation control did not send it automatically.

| Workflow | Typed on emulator | Spoken on device | Typed permitted Power | Spoken permitted Power | Readback |
|---|---|---|---|---|---|
| Create and retrieve a note | PASS | NOT_RUN | NOT_RUN | NOT_RUN | The pending approval and confirmed creation shared the same interaction ID. After a force-stop, a new chat found Bluebird. Selecting item 1 returned the exact text. The initial query exceeded the automation timeout. Its confirmation was verified in the fresh process log before reading it. |
| Draw and save a room | PASS | NOT_RUN | NOT_RUN | NOT_RUN | The reviewed 5 × 4 m room was kept directly to Library. After restart the Measure search returned the saved JPEG and opening item 1 returned 20 m², 18 m and all four walls. The database test separately verified the exact object ID and revision. |
| Browse saved news | PASS | NOT_RUN | NOT_RUN | NOT_RUN | BBC returned five of 24, then 6 through 10. The previous request restored the first page. Item 1, continue, previous and back returned the correct story, passages and original list. A Tesla topic query returned one result. These are stored articles, with a stale time warning. |

Calculator returned 2,000 m for 2 km and 12 for 15% of 80. The room calculation agreed with the drawn sketch. The selected LiteRT provider and empty-state messages for voices, recognizers, pages and routines were verified. The empty speech inventory did not count the temporary Whisper test cache.

The 26-screen first gallery is in `app/build/reports/halo-actions/first-pass/index.html`. Picsart checked 3,406 visible label and icon rectangle pairs without flagging a collision or off-canvas position. Manual render review still found a split toolbar word, a fifth choice wrapping alone and redundant approval labels. Rectangle checks do not assess wording, glyph wrapping, contrast, TalkBack or gesture quality.

## Final candidate after the visual review

The debug APK and the installed base package on `HaloBeta35` both match `releases/halo-beta-phone.apk` (665,008,508 bytes, SHA-256 `514bac9418cf3cdbcfb5faa38f8b5fe7d2e6dc99510f287de2cfa0226623fda3`). Android v2 signing passed for this APK and its instrumentation APK. The updated 66-file manifest in `app/build/reports/halo-actions/source.sha256` has SHA-256 `cccef909213c993cd937454d87c782611aff35ab9b77c3f0593ae0bab26a9d01`. The two walkthroughs used different builds. The results below supersede the counts above.

- **Host checks** passed for 968 tests in 178 suites. The 50 app suites ran 328 tests. The other results were 79 language, 46 interpretation, 8 reasoning, 452 runtime and 55 provider tests. No failures, errors or skips were reported. The checks include malformed and mismatched approval data, the room summary and full reading, regular and large-text chat actions and locale switching.
- **Android checks** passed for all 22 cases in 93.836 seconds. The installed registry reported no problems for the registered feature set. Reopened Measure records, Studio, Canvas, Workspace, speech, model transfers, loopback and public catalog checks passed again. OpenRouter returned 200 for listings and 401 for a keyless chat. This does not establish access to a paid or authenticated endpoint.
- **Local AI** passed its separate five-turn Gemma 4 E2B test in 31.730 seconds including setup and teardown. Individual turns took 5,881, 1,873, 1,962, 1,741 and 2,027 ms under the same test settings.

The new note review projects literal text only for a matching native invocation, run, tool, digest, risk and argument schema. The title and body are rendered as plain text in the review. The generic journal request, message and speech prompt remain unchanged. Other approvals can still repeat their own detail in the risk area.

### Final walkthrough

| Workflow | Typed on emulator | Spoken on device | Typed permitted Power | Spoken permitted Power | Readback |
|---|---|---|---|---|---|
| Save Skylark in Notebook | PASS | NOT_RUN | NOT_RUN | NOT_RUN | Interaction `f51881d5-0760-4fb2-9c42-51775cd1417b` waited for input. Its approval showed the exact test title and body, then the same interaction was confirmed. A new process and new chat found and opened the saved text. |
| Save another room with the same filename | PASS | NOT_RUN | NOT_RUN | NOT_RUN | Measure previewed and saved 6 × 4 m. After a force-stop, the list showed 24 m² and 20 m separately from the prior room's 20 m² and 18 m. Reading the first item returned 6, 4, 6, 4 m. The database test checks object ID and revision. |
| Show more saved BBC results | PASS | NOT_RUN | NOT_RUN | NOT_RUN | All five numbered controls fit one row at 360 dp. Show more filled an editable draft with no new receipt until Send. The next local query displayed results 6 through 10 of 24. |

The tests check the identifiers and versions inside the app. User-visible chat replies do not print raw storage IDs or file URIs. The final gallery in `app/build/reports/halo-actions/index.html` includes 13 new emulator screenshots and links to the earlier walkthrough. The 1,367 visible text and icon rectangle pairs in those 13 screens passed Picsart layout lint. Manual review confirmed the shorter Review label and the note preview. A separate reviewer identified both intentionally undersized control samples in temporary copies (32 dp chat chip, 28 dp Measure action). That calibration checked source sizes only.

The first search after a restart was slow on the emulator. No physical phone performance, live microphone, TalkBack, production signing or authenticated Power acceptance is claimed. Legacy image-only files still lack searchable readings. No existing records were backfilled.
