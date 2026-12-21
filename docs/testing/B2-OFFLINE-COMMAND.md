# Offline code execution in the Android beta

## Try it

In a chat with a configured provider, ask for a single fenced Python script that prints a table, for example the following code.

```python
print("Day,Sales,Costs")
for day in range(1, 6):
    print(f"{day},{day * 4},{day * 3}")
```

Open **Review script** under the committed answer. Inspect or change the source, apply any edits, enter optional input, and tap **Run once**. Closing the review, leaving the foreground or stopping a run discards its transient state. **Edit again** keeps the applied source and local input while clearing output and rotating the working revision. Each new run needs a fresh tap. Python and JavaScript reviews expire after 60 seconds. Compiled language reviews expire after three minutes to allow for toolchain startup.

Use `print` in Python or `console.log` in JavaScript. For an interactive chart, print only unquoted CSV with a header, one label column and one to three numeric columns. Use 2–22 data rows, distinct text headers, dot decimals and cells up to 48 characters. Invalid CSV and failed commands retain plain output. Tap a metric, switch between bars and a line, or scrub the chart to see values. No output is parsed as HTML, Markdown or a tool call.

## Compiled language support

A single complete fence labelled `c`, `cpp`, `c++`, `rust` or `go` opens the same reviewed editor. Copy and Workspace export preserve the edited source with the corresponding `.c`, `.cpp`, `.rs` or `.go` extension. Install the [Halo Compiler companion](../../tools/android-compiler/README.md) with the matching signature and architecture to enable **Run once** for those languages. Without it, editing and export remain available. Python and JavaScript need only the main APK.

The compiler receives one reviewed UTF-8 source buffer on the Android device. It compiles C17, C++17 without exceptions, Rust 2021 or Go to a WASI preview 1 command. It accepts no project, build script or downloaded dependency. Only compatible standard-library features are available. Compilation and execution have a combined deadline of two minutes. The worker applies the same 96 MiB linear-memory limit and I/O policy to the returned WebAssembly. Missing, mismatched and unavailable compilers do not trigger a cloud or desktop fallback. The model cannot invoke the compiler directly.

The independent Windows x64 probe uses four repository-owned examples. Run `tools/hil/Get-HaloFixtureCompilers.ps1` from the repository root to obtain hash-checked WASI SDK, Rust and Go archives inside the ignored project-local tools folder. Then run `node tools/hil/test-compiler-fixtures.cjs` with Node 24. The probe compiles each example to WASI, supplies the same input and compares its CSV output against the expected values. This is a desktop compatibility check. It accepts no chat data, and the desktop toolchains and Node WASI are unsuitable for untrusted scripts.

## Execution boundary

The debug beta uses [AndroidX JavaScriptEngine](https://developer.android.com/develop/ui/views/layout/webapps/jsengine) and a fresh isolated sandbox for each command on API 29 or later. A supported Android System WebView must provide isolate termination, heap limits, promises, named buffers, WebAssembly and bounded results. Each feature is checked before supplying a script. An unsupported installation returns unavailable. The native WAMR service is still closed by `CommandQualification.enabled = false` and is never used as fallback. The release variant does not enable execution. There is no model-callable execution operation.

- The Gradle asset verifier and runtime both pin the static adapter and the two [interpreter binaries](../../third_party/halo-wasm/README.md). Only the packaged adapter runs as JavaScript in the outer sandbox. It receives the fixed interpreter, source, input and random bytes as separate binary buffers. The source is passed to the guest as an argument. Neither guest receives the Android bridge.
- For Python and JavaScript the adapter checks the pinned memory declaration and adds a 1,536-page maximum before compilation. Guest linear memory is limited to 96 MiB. The requested isolate heap limit is 192 MiB, which is not an Android process limit. A bundled interpreter run waits up to 12 seconds overall and up to 8 seconds for compilation and execution. Timeouts close the isolate and sandbox. The process contains no application-supplied host callbacks. No guest network, Android storage, package installation, shell, environment variables, DOM or Node APIs are provided.
- The command uses CPython with `-I -S -c` or QuickJS with `-e`. Only bundled libraries are available. Maximum encoded sizes are 32 KiB of source, 16 KiB of stdin and 16 KiB of combined stdout and stderr. Results are short-lived in the protected review only. No output goes to a model, chat history, saved state or tool results. The separate source export never publishes stdin or output.
- The upstream CPython 3.12.0 command is from an archived distribution. Keep release execution disabled until the interpreter supply chain, redistribution notices, resource limits and a wider device matrix have been reviewed. The beta is for reviewed scripts. Do not rely on it for confidential data or production isolation.

## Feature and canonical owners

Home’s answer action and the saved-chat skill use `ScriptReviewOwner`. Room resolves the exact persisted turn of the active writer; `TurnScript` accepts one unambiguous complete labelled source fence in a committed provider answer. It preserves the literal source (including CRLF and the final newline); the digest binds chat, turn, commit, provider and entire answer. No inference from streamed prose, newest answer, tool arguments or a rendered/truncated card. Multiple fences require a different, unambiguous answer.

`ScriptReviewTools` → ManualDependencyGraph ToolRegistry and HaloToolDescriptors → host.saved_chats v1. `halo_script_status` (QUERY), `halo_script_review` (CREATE volatile review), `halo_script_cancel` (EDIT/close). Same CognitiveSession tool route for typed and STT-final; no STT listener or external AppFunction. The interactive root request must explicitly ask for the corresponding operation; review/cancel may first query status. Clarify unclear turn selection. Merely generating code does not authorize any operation. Existing foreground/unlock, family, pause, Private/Power, Workspace/conversation disclosure and exact durable approval gates apply. The package visibility query names only the companion. No Android permission added. Automation not enabled. The host-first registry test checks the registered saved-chat actions.

## Typed contract and local consent

- Closed arguments: exact `conversationId` + `turnId`; review also requires observed `sourceVersion`; cancel requires both `sourceVersion` and `reviewId`. Bounded metadata-only JSON v1: identities, revision, state, qualification and optional review ID. A confirmed review is not proof the dialog was shown, the user consented, or the guest ran. Closing a review does not establish an interrupted command's outcome.
- Only the local Home dialog displays exact source and accepts literal stdin. Execution requires a separate gesture for the displayed revision and input. The assistant cannot grant consent. No guest output in tool results, chat, restored state or model context. No implicit tool invocation by a fence or by guest output.
- Snapshot and approval are process-local and short-lived. Replacement, cancellation, a changed turn or policy, pause/leaving the dialog, duplicate consent and process death do not authorize replay. Lost worker acknowledgement means unknown, not success. Status after process recreation cannot recover run output or infer completion. All descriptors ALWAYS / NEVER_REPLAY. Re-read after uncertainty.

## Source operations

`halo_script_edit`, `halo_script_copy`, `halo_script_export` extend the same registered saved-chat owner. Each requires an explicit matching root request, exact approval, active chat/turn, sourceVersion, reviewId and working editVersion. Status returns the edit token, not the text. Edit accepts bounded literal replacement text, rotates the token on change and does not edit the conversation. UI changes must be applied before copy/export/run. Copy replaces the Android clipboard (sensitive clip, subject to OS clipboard access); export publishes one local UTF-8 text/plain file with the reviewed language extension, protected from AI access, with digest, turn and working revision provenance. No export of stdin, stdout or stderr. Never replay an uncertain clipboard write or file publication. No durable script editor, automatic execution, external sharing or claim of successful guest execution.

The desktop tests cover revision checks, source export and guarded operations. Physical clipboard, restart, voice and permitted remote inference checks remain open.

## Legacy WAMR worker (disabled)

API 29+, fresh isolated service instance, explicit owner UID, no host files/network/shell/environment imports. Source ≤32 KiB UTF-8; input ≤16 KiB; combined stdout/stderr ≤16 KiB. Fixed digest-checked APK modules only. Pool 128 MiB, guest linear memory ≤96 MiB, interpreter stack 256 KiB. These guest quotas are not Android process limits. Worker wall deadline 8 seconds; host wait 12 seconds including bind.

Before module allocation the isolated worker requests and reads back kernel hard limits: `RLIMIT_AS` ≤768 MiB virtual address space, `RLIMIT_CPU` ≤4 cumulative process CPU seconds and `RLIMIT_NPROC` 0 for new tasks. Existing lower limits are not raised. Already oversized ART/zygote mappings, unsupported limits, unreadable process size or failed setup preclude guest entry. Virtual address space is not measured RSS; real Android processes may not fit this budget. A kernel kill can yield LOST rather than a deadline receipt. No permissive fallback.

## Workflows and evidence

Use `node tools/hil/test-offline-command.cjs` for desktop checks against the actual interpreter assets. Use `OfflineCommandDeviceTest` and `ConsoleChartDeviceTest` for Android sandbox and chart checks. A successful synthetic execution does not establish spoken recognition, cloud inference or end-to-end execution of a live provider answer.

### 2026-12-21 beta verification

- Source `7eb201b`, debug APK SHA-256 `E3828E4C92D92ED1DD281867883E6D5CEE21731439FAC833DB0722D25FAE349F`. The app and test APK built successfully. All 97 focused Gradle tests and 9 Node adapter checks passed.
- A fresh Android 15 x86_64 emulator with WebView 124 ran both languages. Six applicable command and chart tests passed. The unsupported-device case was skipped by design. The checks included script input, output limits, allocation failure, timeout, cancellation, denied host files and socket creation, fresh consent and chart metric changes.
- The in-place installer was exercised with the emulator as the target. Its post-install digest matched and the local Gemma 4 E2B artifact remained present. The CPU control probe and Halo provider verification passed at 1,024 context tokens. OpenRouter returned HTTP 200 on text, speech and transcription catalogs and HTTP 401 for a keyless empty chat request. No authenticated cloud inference was requested.
- The physical phone received the verified model file before disconnecting. This update and the above workflow tests were performed on the emulator only.
