# HALO beta · Following saved work across tools

## Try it in chat

1. Ask “What did I save in Calculator?” After a list appears, select a number. Check the draft, then send it. A saved item needs to be labeled with its origin to appear in a tool-specific search. For older notes, try “Show my saved work”.
2. Ask “Read the headlines from sources”. HALO uses the last available headlines and marks stale material. Choose a number or say “Read the first one”. A headline may have only a feed summary.
3. If the reply has more saved text, choose “Keep reading”. Review the draft, then send. This also works for long saved notes. Ask for the list again if you change chats, switch topics or edit the original.
4. Ask “What skills can you use?” The first lines should show examples. Scroll through the answer at your own pace. The latest button returns to the current answer when you have moved away.
5. Try “What reminders do I have today?” or “Do I have any tasks tomorrow?” Planner checks HALO records in the device time zone.

## Instruments

- In Calculator, enter **2 × 3**, then press **=** twice. The second press multiplies 6 by 3. Undo returns to 6. Repeating an operation requires supported binary arithmetic. Select entries in history to total them or review just those entries before saving.
- In Measure, select a numbered ruler endpoint to correct it, then use undo or redo. Check the reading and name before saving. Including a photo is optional and starts off. Camera and point selection require a person.
- In Sources, open a saved article to adjust text size, move by page and compare cleaned and original text when available. Formatting keeps the underlying text intact. Older joined bylines use a limited set of English publisher markers.

## How a follow-up is resolved

The local interpreter handles single typed requests and final speech transcripts. A suggestion fills the draft. Changing an existing message requires review. Only submitting a message starts a request. Explicit attachments stay with the context-aware answer path.

A verified native list contributes up to five selectable positions. The next request must match the displayed answer, conversation, run and recorded tool outcome. Reading an article pins the feed, article and content revision. Reading a Workspace item pins its ID and source version. Further pages must match the current offset and the original excerpt length in UTF-16 units. Cleaning the displayed article cannot change that length calculation. Missing, mismatched and unavailable records do not authorize a new selection.

These are reads of accessible saved work and the latest verified conversation turn. No background copy of private tools or cross-chat index is created. Conversation sharing, workspace access, skill, mode and Kids restrictions still apply. The selected owner checks access again. The chat affordances add no write, delete, export, replay or approval path.

## Operation ownership

| Feature | ToolOperability v1 queries | Owner and effect |
|---|---|---|
| Saved work and follow-ups | `halo_search_notebook`, `halo_get_workspace_object` | Workspace search and revision-aware object reads. Tool-specific lookups depend on saved origin tags. |
| Saved headlines and reading | `halo_source_query`, `halo_source_get` | Sources supplies a bounded cached list and article pages. No implicit feed refresh. |
| Planner | `halo_organizer_query`, `halo_clock_query` | Existing scoped local queries. Clock handoffs and reminder writes are unchanged. |
| Calculator and Measure | `halo_calc_evaluate`, `halo_measure_estimate`, `halo_measure_outline` | Local instrument owners handle math. History selection, ruler placement and photo opt-in stay in the editor. Reviewed saves use existing Workspace operations. |
| Other tools | `halo_focus_status`, `halo_record_status`, `halo_study_sessions`, `halo_maps_saved_places`, `halo_discover_tools` | Current status, saved sessions and places, and enabled groups. No audio access. |

The existing run owner governs timeouts, cancellation, terminal outcomes and recovery. No interrupted writes are retried by a reading action. The reader accepts a single confirmed native tool result. It treats saved text as data. A stale selection needs a new request. Draft, playback, layout and text-size changes do not constitute a completed tool call.

## Verification · December 16, 2026

Working tree based on `9892a8b`. This build includes uncommitted changes. HALO 1.0-beta.1 (3) used Android debug signing. Signature Scheme v2 verified on both APKs. The app build, release copy and emulator installation all matched SHA-256 `28351f8470c57d85db97fa223450c4232ffc949c6d6e64ae71daeb1d900cdd70`.

| Check | Result |
|---|---|
| Combined Gradle run | 915 passed, 0 skipped. Language 73, interpretation 46, reasoning 8, cognition 446, OpenRouter 55, app 287 in 43 selected suites. Includes negative receipt, access, revision, ruler input, pagination, repeat and Compose gesture tests. |
| Android 15, API 35, HaloBeta35, emulator-5572 | 21 passed. Installed registry report empty across 14 read-only query descriptors. Workspace, Studio, Canvas, speech and network tests included. |
| Model transfers | SmolLM2 partial download resumed and verified. Whisper Tiny and Silero VAD files verified, including interrupted VAD recovery. The Gemma source size check was separate from the already downloaded model used for inference. |
| Gemma 4 E2B | Additional endurance test passed. Verified 2,588,147,712-byte local file, CPU, 1,024-token context, 5 GB AVD. Five turns in one resident engine took 6.201, 1.936, 1.888, 1.959 and 1.921 seconds. This test exercises inference separately from tool routing. |
| Voice | Whisper Tiny recognized “calculator” and “time” in the recorded fixture. MP3 decoding passed. Live microphone, real dictation, alarm audio and speaker acceptance remain untested. |
| Cloud | Live OpenRouter text, speech and transcription catalogs returned 200. The keyless request returned the expected 401. Chat, rejected key, throttling and audio behavior used loopback. Authenticated generation and remote tool execution were not run. |
| Toolbar review | An independent reviewer identified a deliberately undersized 30 dp control in a temporary toolbar copy. This checked source sizing on one toolbar only. The copy was discarded. |

### Functional checks

| Workflow | Typed or tapped on the emulator | Durable result |
|---|---|---|
| Skills and chat | Asked for available skills. The heading reported 43 groups. Examples appeared above the abbreviated list. Scrolling showed the end of the answer and a return control. | Read-only. No action approval. |
| Calculator and saved work | A scoped search returned a saved calculation from an earlier session. The first button filled the draft without executing. Confirmed `halo_get_workspace_object` returned 5 + 7 = 12 after Send. | Confirmed prior saved result. For new calculations the history preview was canceled. |
| Headlines and follow-up | The confirmed query returned five of 24 cached BBC headlines. The first selection and Keep reading each issued a new confirmed `halo_source_get` for the same title. The second excerpt started with different text. Both actions waited for Send. | Read the prior saved copy without refreshing. No new note or feed created. |
| Article reader | Reads opened the same story. Confirmed byline cleanup, original view, large text, Next page and Previous page. Larger text persisted across navigation. | Reader formatting left the original available. |
| Calculator history | Pressing = twice on 2 × 3 yielded 6 then 18. Undo restored 6. Selecting those two records showed 24. Save selected offered exactly those records and Use sum returned 24 to the editor. | Both results were present in history after Undo. |
| Measure and Studio | Used a generated two-bar image. A 10 cm reference yielded 15 cm with the final point deliberately short. Moving point 4 gave 20 cm. Undo and redo restored 15 and 20 cm. Checked the default and opt-in previews, then deselected the photo. | Saved to Library. Opening the saved version in Studio showed only the 20 cm result. This checks software geometry and saving, not physical accuracy. |
| Studio lookup | After restarting HALO, a scoped search found the ruler project. The confirmed detail returned the title and no saved text. | Project listed after restart. An image-only object does not expose pixel text. |
| Measure text and chat | Used Ask HALO → Save and draft with a 20 cm reading. Detached the note without sending the question and started a new chat. “What did I save in Measure?” returned the tagged note. Choosing the first item and sending read back 20.00 cm. | Confirmed saved note and detail in a different chat. The search did not rely on an attached image or prior chat context. |
| Planner | “What reminders do I have today?” used the local organizer and showed the emulator date and zone with no matching active reminders. | Read-only. No reminder or alarm created in this batch. |

The screenshot gallery is in `app/build/reports/halo-reading/index.html`. Picsart validated the anonymized visible text and icon bounds of 41 screens, with no overlaps or off-canvas findings among 6,765 pairs. This geometry check does not assess readability, hidden content or all screen sizes. The installed device was an emulator with synthetic data. The temporary two-bar fixture was removed. The test notes and project remain on the QA emulator for recall tests.

### Remaining checks

- The physical phone was absent from ADB and Windows device discovery. Phone installation and physical camera calibration were not run.
- Live spoken requests, authenticated provider generation and permitted Power-mode workflows are NOT_RUN for each interactive workflow above. The scripted local input, recorded speech fixture and separate Gemma run do not establish end-to-end voice or provider acceptance.
- Reading an image-only project shows metadata. To keep searchable measurement text, use Ask HALO → Save and draft. A general model answer to the draft requires provider setup.
- A cached publisher can say “minutes ago” inside the article. Use the retrieval timestamp and HALO freshness notice. The reader preserves the publisher’s original wording.
- The APK is for debug testing. No production signing, distribution or release approval was performed.
