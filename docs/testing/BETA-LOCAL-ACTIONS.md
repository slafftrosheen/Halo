# HALO beta · Local actions and follow-ups

## Try it in Chat

- Tap **Actions** near the Chat heading. Search the examples for a tool or task. Choose one and edit the draft before sending it. The catalog has 40 prompts in each of English, Latvian, Polish and Russian.
- Tap the **search** icon. Pick a tool, then leave the field blank to browse its list or enter a topic. For **Related notes**, describe the concept and enable the local index and assistant access in Library first.
- Try **Calculate 12 × 8**. Choose **Calculate further** to apply a percentage, add, subtract, multiply or divide. The next step uses the full recorded decimal. The words in the answer never supply the operands.
- In **Memory**, open a confirmed fact to review adding it to chat context. Check the sharing disclosure before confirming. Remove it from context to keep the fact saved without keeping the selection. The card's link and tag controls target the current page.

| First message | Next messages | Expected behavior |
| --- | --- | --- |
| Calculate 12 × 8 | Add 15 percent to that → Split that among 4 people | 96 → 110.4 → 27.6. A unit conversion or room measurement cannot stand in for a calculation. |
| Search my memory for conversion | Read the first memory → And in my scans? | Search Scan saves for the original topic. Never copy words from the memory. |
| Show entries in Scans | Search there for ferries instead → And in my notes? | Stay in Scans for the second request and switch to Notes for the third. |
| Show my agenda today | Show my reminders tomorrow | Run two distinct date filters. Neither command creates a reminder. |

## Contracts and boundaries

This batch builds on the existing working tree at `9892a8b7a138`. The chat shortcuts and follow-ups reuse registered operations and their existing ToolOperability versions. No new grant, automatic write, or repeat submission is introduced.

| Surface | Registered owners | Checks |
| --- | --- | --- |
| Chat actions | `halo_organizer_query`, `halo_clock_query`, `halo_focus_status`, `halo_record_status`, `halo_calc_evaluate`, `halo_calc_convert`, `halo_measure_outline`, `halo_search_notebook`, `halo_maps_saved_places`, `halo_study_sessions`, `halo_routines_list`, `halo_page_list`, `halo_search_memory`, `halo_source_query`, `halo_get_voice_configuration`, `halo_speech_inventory`, `halo_provider_catalog` | Read registry metadata once per lookup. Recheck the selected operation, dependencies, permissions and skill before filling the composer. The session checks access again when sent. |
| Calculation | `halo_calc_evaluate` | Verify conversation, turn, invocation, successful receipt and displayed result. Accept a bounded numeric operand. Reject zero divisors and never treat a follow-up as a standalone expression. Existing `halo_create_note` and `halo_remember` approvals govern saving. |
| Search after opening a result | `halo_read_memory`, `halo_get_workspace_object`, `halo_source_get` and the selected search owner | An uninterrupted chain must match the pinned IDs and revisions on the displayed list. Recheck the original and destination policies. Do not copy article text, offsets, hidden fields, or secret terms. A publisher restriction cannot silently widen to all feeds on a new topic. |
| Memory selection and organization | `halo_add_to_working_set`, `halo_remove_from_working_set`, `halo_memory_page_tag`, `halo_memory_page_link`, `halo_memory_page_connections` | WorkspaceUseCases owns selection. Recheck the current record, evidence, scope, revision, family policy and disclosure at confirmation. Roll back stale changes. Removing context leaves the stored fact intact. |
| Search by meaning | `halo_search_notebook` with the related flag | Require a compatible local model, selected sources and separate assistant consent. Verify source versions before and after embedding. Keep the highest ranked passage per source in Chat. Library still supports several passages from one source. |

Typed and speech-final interpretations use the same session. Free-form model answers and untrusted saved content cannot authorize these new continuations. Existing Private, Kids, Power, cancellation, confirmation and replay rules apply. A missing verified turn requires a new calculation or search. Draft actions have no background replay.

## Voice and cloud

Whisper Tiny alone changes from 300 to 1,000 tail frames. With the pinned desktop decoder and three synthetic English voices, 60 place commands and 96 other clips produced the following results. Exact matches compare normalized words. Repetition means adjacent repeated spans of at least three words.

| Tail frames | Exact words | Clips with repetition |
| --- | --- | --- |
| 300 | 65 / 156 | 80 / 156 |
| 1,000 | 143 / 156 | 0 / 156 |

The audio set is synthetic. Some clean clips take longer with the new setting. One clip still sounds like “safe places” to the model. That transcript must not open saved places. A separate “List my saved places” clip checks the valid routing path.

OpenRouter now rejects duplicate tool identifiers, changes of identity within a stream and tool calls cut off by a length or content limit. An incomplete list cannot finish successfully just because its JSON happens to parse. The provider does not retry the action.

## Evidence from 17 December 2026

- One APK assembly produced both debug APKs. The combined Gradle invocation failed at app unit-test compilation because the new Memory fixture passed a string instead of a workspace ID. Correcting only that JVM fixture and running the focused app test task succeeded. The original signed APKs are unchanged.
- 167 selected checks across 18 suites passed, with no failures, errors or skips. This includes the typed and speech-final rule checks, native dispatcher, semantic index, localization, catalog, Memory selection, speech model and OpenRouter tests. The full repository suite was outside this batch.
- 10 Android 15 emulator instrumentation checks passed. `HaloRecallContractTest` found no operability issues for its registered read owners and note binding. The separate Memory selection and organizational writes were covered by source review and JVM tests, without a new installed write-binding audit.
- OpenRouter public text, speech and transcription catalogs returned 200 with 472, 51 and 40 entries. Keyless chat returned 401. Positive responses, retry handling, interrupted streams and speech payloads were tested against loopback. Authenticated provider generation was not exercised.
- The actual Android Whisper Tiny provider passed the synthetic PCM checks for calculations, note search, saved places and rejection of the unsafe transcript and loop. No human microphone capture was used.
- EmbeddingGemma2 text 270M was verified by checksum. Its 768-dimensional local index ranked the expected source first for six queries across English, Latvian, Polish and Russian. Five timed queries took 1,191 to 1,256 ms on this emulator. Unselected sources stayed hidden, remote access was denied and consent withdrawal and an edited source invalidated retrieval.
- Picsart received anonymized label rectangles for 13 emulator screens. It reported no layout collisions or off-screen rectangles in 1,728 comparisons. Screenshots were also reviewed visually. This sample does not cover every screen size, theme or accessibility setting.

| Workflow | Emulator evidence | Human speech / authenticated Power | Persistence |
| --- | --- | --- | --- |
| Actions → Calculations → Calculate further | Draft visible in the screenshot captured about 2.1 s after the tap. Both submitted requests returned confirmed Calculator receipts. 15% of 80 gave 12, then adding 15% gave 13.8. | Not run | Read only |
| Search Memory → Read the first memory | The saved conversion from a prior session reappeared. Reading it paused for approval, then showed the expected fact and search controls. | Not run | Earlier emulator data read back after APK update |
| And in my scans? → Search there for ferries instead | Both saved-work searches returned confirmed receipts with no matches. Refine search reopened in Scans. The argument regression also checks term reuse without copying the fact. | Not run | Read only |

The v2-signed debug APK in `releases/halo-beta-phone.apk` is 665,184,748 bytes. The Android emulator and connected Xiaomi 14T both reported the installed base APK SHA-256 `EA8C6C6785E7AB21859A221F50DFBCAD2C5F41751EA2BC9931486451E30930B1`. The phone was used only to update the app in place and verify installation. The debug certificate is for testing.

Local evidence is in `app/build/reports/halo-local-actions-21/`. Open `index.html` for screenshots. The source manifest after the test correction has SHA-256 `6F37490A037838C301447C9F814CE5C6D8CCD4D86C7923154684C6BFAD41F017`. The two manifests differ only in the JVM fixture.
