# HALO assistant requests and saved work

This check uses the working tree based on `9892a8b`. The app and instrumentation builds use the Android debug certificate.

## Reported requests

| Typed or final speech input | Owner | Conditions for success |
| --- | --- | --- |
| “remind me to call Mother ,tomorrow at 10 am...” | `ReminderRule`, `NativeCapabilityDispatcher`, `halo_organizer_create`, `OrganizerUseCases` | Keep “call Mother” as the title. Resolve tomorrow at 10:00 in the device zone before approval. A save needs a matching active record, ID and wall time. Report the scheduling receipt separately. |
| “read the headlines from sources...” | `halo_source_query` and `CollectorRepository` | Fetch up to five saved titles from active selected feeds. Show the publisher and flag stale content. Without cached articles, identify the setup or refresh step. This request performs no network refresh. |
| “set an alarm for 6;40 am,daily...” | `SetAlarmIntent`, `halo_set_alarm` and `AndroidAlarmAction` | Pass hour 6, minute 40 and all seven Calendar days to Clock. HALO reports the handoff. Only Clock can verify a saved alarm. |

The three direct requests use the same local route from Home and finalized speech. They do not require a tool-capable answer model. User restrictions, Kids checks, access policy and normal approvals remain authoritative.

## Other changes

- Skill questions use the available tool directory filtered by policy and availability. Natural requests can offer the relevant registered operations on the first model turn. Tool discovery does not count as a completed edit.
- Read-only questions limit callable operations across model rounds. A narrow follow-up such as “read the second one” can reuse the previous confirmed read domain in the same conversation and must query the live owner again. A new chat, disabled history or an explicit attachment prevents this reuse. Remembered content cannot grant permission to act.
- Library search checks current records and versions. Supported text includes saved notes, text documents, spreadsheets, Canvas cards and visible saved Studio layers. Results are limited to eight items. A file or media title alone does not provide its contents. Subsequent read pages require the same source version.
- Calculator, Translate, Record notes and Scan selections support a reviewed Ask Halo draft. A new selection creates a saved note only on confirmation. The current chat, attachment slot, source version, policy and draft identity must still match. The user controls sending.
- Source lists expose feed readiness. Article reads require the exact article ID and source and content revisions. Saved full text and feed summaries are distinguished. Search results and article text are untrusted data.
- The reminder review derives the date and title from the prepared native operation with the same run, invocation and argument digest. A typed approval does not start voice playback. Chat keeps device receipts and displays untrusted headlines as plain text.

## Initial check on December 15

A first pass on the Android 15 QA emulator saved one reminder in Planner for December 16 at 10:00. It survived a restart. Android notifications were disabled and the app reported this. Clock displayed the 06:40 alarm enabled every day. The test alarm was deleted and the reminder moved to Trash. The first request for headlines identified the absence of active news feeds. A BBC World feed selected in Sources refreshed in Power mode with no account provider configured. After switching back to Local, HALO could read saved headlines with attribution. Calculator showed a note preview for 2 + 3 = 5, saved it after confirmation and attached it to a new editable question. The test draft was cleared without sending.

The initial pass exposed generic approval copy, an unnecessary spoken prompt for keyboard input, checklist formatting on headlines and a generic message that replaced Clock details. These were addressed in the follow-up batch.

## Final build on December 16

The final debug build completed successfully. SHA-256 for the installed emulator package and `releases/halo-beta-phone.apk` was `910bac65fae968cdfddd40b304b6e828c253847b79bc39fe9b24ed186f6810a8`. Both packages passed APK v2 signature verification. This is a debug certificate for testing.

| Automated verification | Passing cases | Scope |
| --- | ---: | --- |
| Language | 71 | Command boundaries, punctuation, spoken times and repeat schedules |
| Interpretation and reasoning | 53 | Typed and finalized speech inputs and routing |
| Cognition | 446 | Registered tool selection and execution, permissions, continuity, receipt validation and reminder review |
| Android app JVM and Robolectric | 183 | 135 focused cases across 19 suites plus 48 presentation cases across 8 suites |
| OpenRouter | 55 | Request and response contracts |
| Android 15 emulator | 21 | Cloud, transfers, speech fixtures, Studio, Canvas, workspace and Gemma |

The 808 local tests had zero failures, errors or skips. Of the 20 Android integration cases, 18 passed on the first attempt. Two live Hugging Face checks encountered network errors. The same small text model download and Gemma source size check passed on retry without changing the APK. The Gemma network test checks a public range response and the catalog size. The separate endurance test verified the existing Gemma 4 E2B model and completed five local CPU turns with a 1,024-token context. This does not measure Gemma skill selection.

OpenRouter text, speech and transcription catalogs returned HTTP 200. Unauthenticated chat returned the expected 401. Successful synthetic requests on loopback exercised the client independently of a paid provider. Whisper Tiny, speech fixtures and voice activity model transfers were exercised. No live microphone, authenticated cloud generation, notification firing or physical device interaction was tested.

### Final manual checks on the QA emulator

1. Repeated the exact reminder after midnight. The approval named “call Mother” for 17 December at 10:00 GMT+02:00. The saved receipt matched and identified blocked notifications. No approval audio or playback warning appeared. After process restart Planner showed exactly one item for the date. Moved the test reminder to Trash.
2. Used the semicolon alarm request. Android Clock showed the alarm enabled for 06:40 every day with all seven days selected. HALO retained the specific handoff message after returning from Clock. Removed the test alarm.
3. In Local mode, asked for headlines and the source list. HALO displayed 5 of 24 saved headlines, each attributed to BBC and marked out of date under the Local mode policy. “What sources do we use in the app?” displayed the first 5 of 6 selected sources including BBC World. Deselected the test feed after the check.
4. No HALO process crash was observed. The host suspended during the run, Android System UI briefly stopped responding and one partial automated draft was caught before submission. The full request was verified before sending. Timing under these conditions is not a performance benchmark.
5. Inspected the screens and checked anonymized text and icon bounds through Picsart, including the final reminder approval and receipt, Clock receipt, source list, headlines and Planner. No overlaps or off-screen bounds were flagged for those samples. This does not cover every screen size, locale or font scale.

The local screenshot gallery is in `app/build/reports/halo-assistant/index.html`. The physical phone was absent from ADB at the final check. No real alarms or reminders were created.
