# B2 offline script review — source only, qualification open

**Execution is disabled.** `CommandQualification.enabled` is a release-source switch, not a preference, remote flag, tool argument or test bypass. Home, OfflineCommandHost (before binding) and OfflineCommandService (before guest setup) check it. `work.python` is not an available executor. No commit or APK identity is claimed for this working tree.

## Feature and canonical owners

Home’s answer action and the saved-chat skill use `ScriptReviewOwner`. Room resolves the exact persisted turn of the active writer; `TurnScript` accepts one unambiguous complete labelled Python/JavaScript fence in a committed provider answer. It preserves the literal source (including CRLF and the final newline); the digest binds chat, turn, commit, provider and entire answer. No inference from streamed prose, newest answer, tool arguments or a rendered/truncated card. Multiple fences require a different, unambiguous answer.

`ScriptReviewTools` → ManualDependencyGraph ToolRegistry and HaloToolDescriptors → host.saved_chats v1. `halo_script_status` (QUERY), `halo_script_review` (CREATE volatile review), `halo_script_cancel` (EDIT/close). Same CognitiveSession tool route for typed and STT-final; no STT listener or external AppFunction. The interactive root request must explicitly ask for the corresponding operation; review/cancel may first query status. Clarify unclear turn selection. Merely generating code does not authorize any operation. Existing foreground/unlock, family, pause, Private/Power, Workspace/conversation disclosure and exact durable approval gates apply. No Android permission added. Automation not enabled. Registered-feature assertion authored; report NOT_RUN.

## Typed contract and local consent

- Closed arguments: exact `conversationId` + `turnId`; review also requires observed `sourceVersion`; cancel requires both `sourceVersion` and `reviewId`. Bounded metadata-only JSON v1: identities, revision, state, qualification and optional review ID. A confirmed review is not proof the dialog was shown, the user consented, or the guest ran. Closing a review does not establish an interrupted command's outcome.
- Only the local Home dialog displays exact source and accepts literal stdin. Its run button is disabled in this source configuration. An enabled run would require a separate gesture on that revision/input; no assistant confirm/run operation. No guest output in tool results, chat, restored state or model context. No implicit tool invocation by a fence or by guest output.
- Snapshot and approval are process-local and short-lived. Replacement, cancellation, a changed turn or policy, pause/leaving the dialog, duplicate consent and process death do not authorize replay. Lost worker acknowledgement means unknown, not success. Status after process recreation cannot recover run output or infer completion. All descriptors ALWAYS / NEVER_REPLAY. Re-read after uncertainty.

## Source operations (working tree; supersedes the review-only scope above)

`halo_script_edit`, `halo_script_copy`, `halo_script_export` extend the same registered saved-chat owner. Each requires an explicit matching root request, exact approval, active chat/turn, sourceVersion, reviewId and working editVersion. Status returns the edit token, not the text. Edit accepts bounded literal replacement text, rotates the token on change and does not edit the conversation. UI changes must be applied before copy/export/run. Copy replaces the Android clipboard (sensitive clip, subject to OS clipboard access); export publishes one local UTF-8 text/plain `.py` or `.js` file, protected from AI access, with digest, turn and working revision provenance. No export of stdin, stdout or stderr. Never replay an uncertain clipboard write or file publication. No durable script editor, automatic execution, external sharing or claim of successful guest execution.

Pending workflows: edit an exact working revision and reject stale copy; explicitly copy and inspect literal newlines; export and inspect saved bytes, provenance and policy after restart. `ScriptReviewToolsTest` and the managed-file regression source cover guarded operations. Registry report, desktop, typed/spoken native, permitted Power, clipboard/device and restart evidence: NOT_RUN. No source qualification switch changed.

## Worker qualification (blocked)

API 29+, fresh isolated service instance, explicit owner UID, no host files/network/shell/environment imports. Source ≤32 KiB UTF-8; input ≤16 KiB; combined stdout/stderr ≤16 KiB. Fixed digest-checked APK modules only. Pool 128 MiB, guest linear memory ≤96 MiB, interpreter stack 256 KiB. These guest quotas are not Android process limits. Worker wall deadline 8 seconds; host wait 12 seconds including bind.

Before module allocation the isolated worker requests and reads back kernel hard limits: `RLIMIT_AS` ≤768 MiB virtual address space, `RLIMIT_CPU` ≤4 cumulative process CPU seconds and `RLIMIT_NPROC` 0 for new tasks. Existing lower limits are not raised. Already oversized ART/zygote mappings, unsupported limits, unreadable process size or failed setup preclude guest entry. Virtual address space is not measured RSS; real Android processes may not fit this budget. A kernel kill can yield LOST rather than a deadline receipt. No permissive fallback.

## Workflows and evidence

| Acceptance workflow (examples only) | Desktop | Typed on device | Actual STT-final | Permitted Power typed/spoken | Restart/readback |
|---|---|---|---|---|---|
| “Review this script” → resolve exact turn/status → approved review → compare source and local input; run disabled | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| “Check script status” → bounded metadata only; deny wrong chat, revoked disclosure or stale revision | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |
| “Cancel the script review” → close exact review ID; stale/duplicate cancel rejected, no replay after process death | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN | NOT_RUN |

`CommandAdmissionTest`, `ScriptReviewToolsTest` and `OfflineCommandDeviceTest` are regression sources, not results. Before any enabling change: review advisory/redistribution status of archived CPython and pinned WAMR/QuickJS (`third_party/halo-wasm/README.md`); inspect merged manifest, ABIs and actual packaged assets; verify isolated identity, denial of storage/network, kernel limit support/readback, memory/CPU/wall termination and cancellation on supported Android devices. Qualify both real interpreters or replace unsuitable pins. Registry, source compilation, UI, device, spoken recognition and approved remote-provider acceptance remain unverified. No builds, tests, sync, previews or deployments performed.
