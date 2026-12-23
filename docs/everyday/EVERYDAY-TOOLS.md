# Everyday tools

## Using Halo Planner

Open Planner and choose Event, Task, Reminder, Alarm, Timer or Find time. Tap the microphone to dictate a new item, then check its date, time and repeat pattern. A timer starts when you save it. More options opens the detailed editor for time zones, recurrence limits, notes and links.

**Alerts & calendar** shows notification access and exact timing. The two notification categories let you adjust alarms and timers separately from reminders. Android schedules delivery for Halo. Alarms already saved in the phone’s Clock app keep their own schedules. If you have the same alarm in both apps, choose which one to keep. Halo never cancels a Clock alarm.

**Use phone calendar availability** adds a read-only view of busy periods from visible phone calendars. Planner refreshes the selected day on return and every minute while visible. Find time checks the latest availability each time it runs. The assistant receives candidate slots and a phoneBusyChecked flag for this operation. The existing Today view can show event titles when Android calendar access is granted. Switching off availability stops Planner’s queries. To revoke access for the entire app, use Android settings.

**Find time** lets you choose today, tomorrow, the next three days or the next seven days. Pick a duration and search the full day (08:00–21:00), morning (08:00–12:00), afternoon (12:00–17:00) or evening (17:00–21:00). A single day can show up to three choices. Longer searches spread suggestions across different days.

Tap a time to review a one-time event. In chat, select an option, enter a title, then send the draft for review. Keep the time suggestions as the latest reply in that chat. Halo checks for a 15-minute gap around the event again before saving. If you change calendar access or the slot is taken, refresh the suggestions.

Halo checks phone availability immediately before the local save. Another calendar app can still change its own data independently. Phone events stay in their original calendars with their original notifications. Halo never writes to the calendar provider. Calendar file import and export remain manual.

### Examples for chat and voice

| Say or type | What to expect |
| --- | --- |
| Set an alarm for 7 am on weekdays | Review the next eligible date and repeat days. |
| Schedule Design review tomorrow at 14:00 for 30 minutes | Check the start and end before saving. |
| Add task Buy milk | Review a task without a due date. |
| Complete task Buy milk | Match a single non-repeating task by title. |
| Find 30 free minutes tomorrow morning | See which calendars were checked and up to three numbered times. |
| Book option two for Team review | Review the second time from the latest search in this chat. |
| Pause timer called Tea | Match the current version of one named Halo timer. |
| Snooze alarm for 5 minutes | Match one ringing Halo alarm. |

The assistant uses the organizer tools in `halo.everyday`. Reads and edits follow workspace permissions. A saved record, a scheduled alert and a delivered notification are separate outcomes. If approval expires or the target has changed, open Planner to check the current item before trying again.

## Implementation background

Status: implemented and integrated; final verification is tracked in IMPLEMENTATION-LEDGER.md. Source implementation does not establish phone or participant acceptance. The current GitHub issue was reread on 2 November 2026 and is unchanged from ISSUE-63-SOURCE.md (updated 2026-11-01T17:12:43Z).

`EverydayToolContracts` publishes strict nested schemas; `EverydayToolExecutor` adapts them to the existing Runtime `ToolExecutor`. `HostTools` registers that executor in the phone composition root. `HaloToolDescriptors` supplies capabilities, replay and approval policy. The built-in `halo.everyday` skill supplies discovery. This adds no agent, parser of conversational text, alternate database or independent network client.

The tools query/create/edit organizer records, recurrence exceptions and delivery receipts; read/search/edit/reorder world clocks; inspect/save/manage/preview/refresh sources; build/read/stop/configure daily briefs; navigate exact canonical instruments; and query/configure/request launcher widgets. Screen's existing preview/apply tool gains typed per-card configuration at an exact layout revision and index. Native widget writes require the exact installed ID and configuration version. Android remains responsible for accepting a placement request.

Queries return bounded records and exact versions. Organizer search returns titles and date metadata, while get reads one identified record. Source lists omit bodies; source get reads an identified selected/enabled/unmuted source, optionally one identified article. Brief reads revalidate current source selection and child grants. Stored feed text and labels are untrusted facts, never tool instructions. Direct executor calls validate the same strict schemas used for discovery.

Writes use the canonical repository CAS and the current foreground/family/mode authority. Uncertain writes are never replayable; callers must query current state. Local edits do not grant notification/exact-alarm access or assert delivery. The delivery receipt is the authority for Android scheduling precision. Read-aloud returns a playback request, not an audible/completed claim; navigation and widget placement likewise distinguish dispatch from acceptance.

Source saving never fetches. Refresh and URL preview use `CollectorCoordinator`/`CollectorPreview`, their persistent quotas, and the shared revocable `RemoteDispatchPolicy`. A Local-mode refresh keeps the cache and reports the actual `LOCAL_ONLY` attempt. A brief build reads local snapshots and has no model or fetch dependency. Kids can read explicitly shared records/approved selected external sources and build/read a filtered brief; adult mutations and adult clock configuration are unavailable.

Everyday tool identities are classified in `PersonalConfigurationToolAccess`, so tool discovery/results inherit the existing Workspace disclosure boundary and result provenance. Selected weather/clock context is location data; briefs and internal source facts can include activity/device categories. Neither global Power nor an ordinary tool approval expands a disabled context category. The provider receives only the invoked tool's bounded result; the new adapters do not append the full database to prompts.

Portable archive/restore, optional first-run setup, Library references, Activity/Timeline links and EN/RU/LV/PL labels are integrated. See EVERYDAY-INTEGRATION.md and LOCAL-POWER-MATRIX.md for actual owners, recovery and disclosure. Final evidence and APK installation are tracked in the ledger. Participant and real-phone acceptance remain separate.
