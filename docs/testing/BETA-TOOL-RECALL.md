# HALO beta · Using saved work from chat

## What to try

| Ask HALO | Expected behavior |
|---|---|
| What did I save in Calculator? | Show recent accessible results marked by Calculator. Older untagged results may appear under Notebook. |
| Find groceries in my notes | Search saved note titles and text. Return a short preview with each title. |
| Show my saved work | Search across accessible workspace items. Repeat with a tool name to narrow the results. |
| Read the second one | After a list of saved work or headlines, reopen the exact second item. Ask for the list again if it changed. |
| Show my reminders for tomorrow | Show active HALO occurrences in the phone’s time zone. Show shared items only in the child profile. |
| Show my world clocks | Show the phone time separately from the times for saved cities. |
| Show my Focus timer | Report the active interval and time remaining or explain that Focus is idle. |
| Am I recording? | Check the foreground recorder state without opening audio or a transcript. |
| Calculate 12 * 8 | Use Calculator and return 96. |
| What skills can you use? | List available skill groups for the current mode. |

The local route accepts a single supported request from typed or final speech input. Explicit attachments stay with the context-aware answer path. English covers the phrases in the table. The Calculator also recognizes several short arithmetic prompts in Latvian, Polish and Russian.

## Data and access

- Reviewed Ask Halo drafts add Maps, Measure and Sheets to the existing selection flows. Maps shares the saved label. Measure shares the reviewed reading. Sheets uses the selected revision, including formulas and filtered rows. The user reviews before sending.
- `halo_search_notebook` supports CALCULATOR, TRANSLATE, SCAN, RECORD, MEASURE, MAPS, SHEETS, STUDIO, CANVAS and NOTE. Saved text can include CSV, visible Studio text and Canvas text. File and audio metadata do not provide OCR or a transcript. A bounded recent search can miss older material. Search by topic to reach older indexed items.
- Retrieval uses committed work with current visibility checks. Unsaved drafts and deleted or private items are excluded. Search previews are data. They do not authorize actions or create permanent profile memories.
- A positional follow-up requires the previous displayed native list in the same active chat. HALO matches the run, interaction, call, receipt and rendered list. Workspace reads require the original ID and version. Articles require the feed ID, version, article ID and content revision. Changed or unavailable versions require a new selection. The local answer shows up to five entries and a bounded detail excerpt. A feed summary is labeled separately.
- Planner and Clock compact reads carry scope, zone and local dates. Active recurring lists look ahead one year. Day queries use local midnights. These are HALO records. Android Clock remains responsible for phone alarms.
- Tool use, conversation and workspace sharing, skill availability, access mode, Kids and device locks still apply. The selected owner checks current access again. Native results carry tool provenance for later model and speech disclosure checks. Turning off conversation sharing disables list reuse.

## Model-assisted actions

The first model turn can request the actual schemas for matching notes, Canvas boards, Studio projects, Study material, saved articles, places, city clocks, tasks, calendar events, routines and memory changes. Read plans also cover saved chats, installed voices, providers, procedures, paired devices, pages, widgets, sheet analysis, translation, graphs and distance calculations. A tool-capable model and the corresponding permissions are required. Proposals, approval, execution and verified effects are separate steps. No additional write permissions or replay exceptions were introduced.

## Verification on December 16, 2026

HALO 1.0-beta.1, version code 3, Android debug certificate. Verified APK Signature Scheme v2 and identical SHA-256 for the build, release copy and emulator installation.

`3226e34b3442633f2680e6c16bf26fb2c463bc85f4341ff73f2f674990ab5838`

| Layer | Result |
|---|---|
| Combined Gradle run | 850 tests across 154 suites. Language 73, interpretation 46, reasoning 8, runtime 446, app 222, OpenRouter 55. No failures, errors or skips. The first run exposed a Notebook navigation conflict. The corrected run verifies dedicated page and Clock commands. |
| Registered operations | The Android test `HaloRecallContractTest` checked the installed registry for 12 read-only operations. It checked the versioned contracts, argument schemas, text and final-speech channels, query classification and read-only risk. |
| Android 15 emulator | All 21 instrumentation tests passed, including registry review, Studio, Canvas, workspace continuity, provider and transfer checks, audio fixtures and playback decoding. |
| Local Gemma 4 E2B | Android stopped initialization for low memory on the approximately 2.5 GB emulator. On the same emulator with a 5 GB memory allocation, the CPU backend loaded the verified model and passed all five turns with a 1,024-token context. This is inference evidence only. |
| Network and provider | Live OpenRouter text, speech and transcription catalogs returned HTTP 200. Keyless chat returned the expected 401. Loopback and simulated tests covered chat, throttling, audio consent, tool selection and rejected credentials. Public transfers checked small text, Whisper and voice assets plus the Gemma catalog size. |
| Screen review | Inspected emulator screenshots and used Picsart to check anonymized text and icon bounds on 18 screens. No collisions or off-screen bounds were flagged for those samples. This check covers the visible portion of a scrollable response. |

### End-to-end checks

| Workflow | Typed on emulator | Final speech input in tests | Live microphone and authenticated cloud |
|---|---|---|---|
| Calculator → chat | Saved a 5 + 7 calculation through Ask Halo. Detached the draft, restarted HALO, found the result by tool and read the first item. The confirmed detail returned 12. | Passed with test data, including mismatched versions and wrong-chat refusal | Not run |
| Sources → chat | Five cached BBC headlines carried freshness warnings. The first item's title matched the article returned by the follow-up. No refresh performed. | Passed with test data, including changed article revisions | Not run |
| Reminder → Planner | Approved one sample reminder for December 17 at 10 AM. After process restart both chat and Planner showed the same time and title. Android notifications were disabled. Removed the test item and verified an empty day. | Passed with test data | Not run |
| Alarm → Android Clock | The semicolon time input opened an enabled 06:40 daily alarm. Verified all seven days and removed the test alarm. HALO retained its handoff message. | Passed with test data | Not run |
| Other reads | Confirmed Calculator arithmetic, skill examples, an active Study session, idle Focus and recorder state, empty Maps and saved clock lists, phone time and the next day’s agenda. | Covered at the interpretation or owner level for selected phrases | Not run |

### Remaining limits

The physical phone was absent from ADB and Windows USB discovery. All installations and actions were confined to the emulator. No personal reminders or alarms were created. The local and remote planning tests use simulated providers. Live completion of every model-assisted edit, physical microphone recognition, delivery of notifications and pressure on low-memory phones remain unverified. Long answers initially show their end on the tested screen, so skill examples can require scrolling up. The cached article body also included joined publisher byline and image-credit text.

The local screenshot gallery is in `app/build/reports/halo-skills/index.html`.
