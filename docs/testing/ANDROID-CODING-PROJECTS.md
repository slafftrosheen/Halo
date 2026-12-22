# Android coding projects

This extends [Coding and Appearance](CODING-AND-APPEARANCE.md). The debug build uses Halo's existing on-device sandbox. No compiler or provider gets access to the project directory.

## Start a project

Open **Coding → Projects** in a chat. Choose Python, JavaScript, C, C++, Rust or Go, select **New project**, inspect the file tabs and name the local copy. Saved projects appear in the Projects tab. A new copy with the same name is a separate folder. Select **Files** to filter by path, open a file or add a new file in an existing folder. Save edits before switching files or leaving Halo. Revert discards unsaved edits. Backgrounding closes the secure editor and discards unsaved text.

Select the entry file and choose **Review build**. Inspect the complete input across the tabs and enter optional stdin. **Run once** binds the exact entry, file names and bytes, session, working version, language and input. Results remain local and transient. Revising requires another confirmation. Editing the files requires returning to the editor and preparing a fresh review.

| Language | Local build model |
|---|---|
| Python | Python 3 guest with flat modules, for example `from helper import total` |
| JavaScript | QuickJS guest with a local CommonJS loader, for example `require('./helper')` |
| C or C++ | Separate translation units and headers, linked with the corresponding WASI libraries |
| Rust | Selected file is crate root. Use sibling modules such as `mod helper;` |
| Go | Explicit Go file set in one package with module fetching and CGO disabled |

The four compiled languages require [Halo Compiler v3](../../tools/android-compiler/README.md) with the matching Android signature and ABI. Builds use the selected entry and its same-language siblings with simple ASCII identifiers (letter then up to 62 letters, digits or underscores). C and C++ also include `.h` and `.hpp`. Supported source extensions are `.py`, `.js`, `.c`, `.cpp`, `.rs` and `.go`. Up to 16 files, 32 KiB per file, 128 KiB combined or 32 KiB after interpreter packaging. Other supported text files can be edited. The runner does not run Gradle, Cargo, npm, make, repository hooks or package installers.

## Offline dependencies

In **Projects** choose a language and **Start with a pinned library**. Edit the helper under `vendor/sales/`, save it and return to the entry file. A build must reject a changed pin. Review the library sources, open **Libraries** and confirm **Pin library versions** before preparing a fresh build. The selected source set and its byte limits include all libraries.

To use another library, add source under `vendor/name/` with **Files → Add** or clone a project with that layout. Names start with a lowercase ASCII letter and contain up to 31 lowercase letters, digits or underscores. The root `halo.deps` manifest records a SHA-256 digest and path per source. Only explicitly pinned files of the build language join the build. Pinning collects all compatible vendor files and requires confirmation. Treat the manifest as a record of what you reviewed. Check the original source before trusting a project.

| Consumer | Example dependency path | Use in main |
|---|---|---|
| Python | `vendor/sales/__init__.py` | `from sales import total` |
| JavaScript | `vendor/sales/index.js` | `const total = require('sales')` |
| C or C++ | `vendor/sales/sales.h` and `sales.c` or `sales.cpp` beside it | `#include "sales/sales.h"` |
| Rust | `vendor/sales/lib.rs` | `sales::total(day)` |
| Go | `vendor/sales/sales.go` declaring package sales | `import "halo.local/sales"` |

These builds support vendored source dependencies. The companion builds local Rust rlibs, Go packages and C or C++ units. There is no package registry resolution, arbitrary build script, network dependency fetch, Git LFS download or general-purpose IDE shell.

## GitHub

Open **Coding → GitHub** in Power mode with connected services enabled. Paste a GitHub HTTPS repository URL or enter an owner/repository pair. Public repositories need no account. Select a listed branch or enter its name. An empty field uses the default. **Clone to device** fetches a depth-one checkout with local and tracking refs, a Git object database, an index and a credential-free origin. Limits are 12 MiB for the Git response, 4 MiB per object, 32 MiB for expanded data and 6,000 objects or tree entries. Symlinks and submodules fail before publication. LFS pointer files remain pointers.

For private access, use **Sign in with GitHub**. Authorize only the selected repositories. Grant Contents read for cloning or write for publishing. Repository and organization policies still apply.

- With a trusted [GitHub App using device flow](https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app/generating-a-user-access-token-for-a-github-app#using-the-device-flow-to-generate-a-user-access-token), enter the public client ID and request a code. Open the GitHub device page, enter the code there, check the app identity and permissions, then return to finish sign-in. Only the public client ID persists.
- Alternatively use **Use a fine-grained token**. Enter the selected-repository token only in the masked field on your device. Never enter an app secret or paste a credential into chat.
- Verify your displayed account. Use **Browse repositories** or enter the private repository name. Sign out or leave Coding to drop the in-memory session. The token option expires locally after one hour. Device sessions expire with the token or after eight hours at most. Signing out leaves local files in app-private storage outside backup and workspace indexing. Revoke the grant separately on GitHub if needed.

## Branches and sync

- **Changes** shows the branch, tip, changed file tabs and a text comparison. Enter a message and confirm the complete list to commit all changes locally. A first commit initializes a local main branch. Select **Set GitHub origin** to associate an existing repository. Legacy detached checkouts start on a local fallback branch.
- **Create branch** starts at the current commit. Select a local branch to switch after committing outstanding edits. Clone another remote branch by name in GitHub. Branch names are limited to safe ASCII Git ref components.
- **Pull fast-forward** requires a clean working tree at its tracked revision. GitHub must report the local tip as merge base. A staged replacement keeps other branches and rolls back an interrupted swap. Divergent histories require manual reconciliation in a separate checkout.
- **Push to GitHub** requires a clean tree and a signed-in account. Confirm the repository, branch and commit. This sends all unpublished changes on the branch. Review credentials and files first. The client checks the remote revision, limits outgoing history to 100 local commits and sends one conditional ref update. A moved remote blocks the update. There is no force push, deletion or automatic merge. The app verifies the returned status and reads the ref back. If a response is uncertain, check GitHub before retrying.
- No repository contents or GitHub credentials are automatically shared in chat. Git credentials, project changes, pinning and publishing remain local user decisions.

## Assistant contract and acceptance

- `halo_code_starter` with ToolOperability v1, `host.saved_chats`, PRESENT, owner `ScriptReviewOwner`. A closed language argument plus optional `mode` of `script` (default) or `project` or `library`. The output is a bounded text receipt. Confirmation prepares a transient example with no durable ID. No source, repository, credential, stdin or execution grant is accepted. Sensitive, always confirmed and never replayable.
- Typed and speech-final examples include “Create a Rust project”, “Создай проект Python”, “Izveido Go projektu” and “Utwórz projekt C++”. The native dispatcher maps the same request to the same tool. The current foreground adult chat, unlock, pause, active mode revision and single active review are rechecked locally.
- **Draft a project request** prepares an editable prompt. The user chooses whether to send it. Committed answers with two or more named Markdown fences from one language and a main file can be inspected and opened as a new project. For Python, put three backticks followed immediately by `python main.py` or `python helper.py` on each opening line. Duplicate names, incomplete fences, mixed languages and directory traversal are rejected. Opening checks the current chat, turn, commit, provider and answer before preparing a local copy.
- Persistent code files, GitHub authentication and cloning remain user-controlled. A model cannot enumerate private projects, change saved files, contact GitHub using the session, or authorize a build. Saved-chat script tools cannot address project reviews. Cloning stages a fresh copy. File saves compare the opened bytes before an atomic replacement. Reopen after an uncertain write. No automatic retry of a write or run occurs after process death.

- “Show Git status” and “Review project dependencies” use `halo_project_review` v1, PRESENT, `host.saved_chats`, owned by ScriptReviewOwner. Only `changes` or `libraries` is accepted. A confirmed call inspects the latest saved project locally and prepares its review with no source in the receipt. No arbitrary paths, persistent grant, credentials or automatic replay. Local Git writes recheck the selected branch, tip, tracking ref and file snapshot.
- “Create a Rust project with dependencies” selects `halo_code_starter` mode `library`. Chat accepts Markdown code fences with `vendor/name/file` library paths. Fenced unified diffs have per-file changes, before and after views. Displaying a diff does not apply it.

## Git and dependency evidence on 22 December 2026

Code revision `833ca7d`. These checks are separate from the earlier phone installation below.

| Target | Observed result |
|---|---|
| Focused Gradle build | Debug app, Android test APK and 127 JVM tests passed with no skips. This includes 89 app, 17 speech rules, 15 runtime and 6 language tests. The registered-feature audit reported no contract problems. |
| Android API 35 x86_64 emulator | All 23 tests passed, zero ignored. Public GitHub clone, README edit and reopen, branch switching, stale edits, local commits, push packet and staged fast-forward. Each of six library projects rejected an edited dependency, accepted a fresh review and returned the changed CSV row `4,24,6` and an interactive chart. The patch card switched between the old and new lines at 320 dp. |
| Android UI on emulator | Created a Python library project from Coding. Verified the pinned helper in Libraries. Reviewed all three files and confirmed the initial commit. The resulting working tree was clean. Opened the two GitHub sign-in choices without entering credentials. |
| Public GitHub on desktop JVM | Listed three branches in octocat/Hello-World, cloned master by name and pulled a disposable checkout from `553c207` to `7fd1a60`. Git reported a clean checkout and `git fsck --full` passed. |
| Disposable local Git receiver | A stock `git receive-pack --stateless-rpc` accepted a new branch and a follow-up commit from Halo. Replaying the original branch creation was rejected. Verified latest contents with `git show`. No test push to GitHub. |
| Simulated GitHub responses on desktop JVM | Tested pending authorization, slow-down, expiry, revoked local access, a synthetic private repository listing, successful push receipt and stale remote rejection. An offline HTTP fixture supplied all responses. No user account, token or private repository was used. |
| Installer rehearsal | The x86_64 emulator variant verified the three installed package hashes, passed all three scoped checks and relaunched MainActivity. |
| Physical Xiaomi | Visible at the start, then absent from Windows USB and ADB before installation. No installation or hardware test of this revision was verified. |
| Not run | Real GitHub sign-in, private repository access, live authenticated push, microphone recognition, glasses and cloud inference. |

Use the focused Gradle command below. To exercise the complete emulator suite, add the new device class to the public test run.

```powershell
adb -s emulator-5574 shell am instrument -w -r -e publicGitHub true -e class 'com.halo.app.wasm.ConsoleChartDeviceTest,com.halo.app.wasm.AstraDeviceTest,com.halo.app.wasm.ProjectCheckoutDeviceTest,com.halo.app.wasm.ProjectGitDeviceTest' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
```

For the scoped phone check, run only `ProjectCheckoutDeviceTest` and `ProjectGitDeviceTest`. The three tests operate in disposable cache folders and use one unauthenticated public repository. Instrumentation temporarily stops the app. No app data reset is required.

| Local debug package | SHA-256 |
|---|---|
| Halo | `2B530E8D229EC961A23D6ED6903032A84D95F9562146C8696331586CA0423D2C` |
| Halo Compiler v3 arm64 | `2BB0F9DCAE5FDE60C9FFDBA83FCBA08D8F8CE77923720F897EE6BA41D518F38C` |
| Halo Compiler v3 x86_64 | `8760648737D48ED9883A9CE513A285811FC4CE4CBE611686AC20CB552FEB5BA5` |
| Android tests | `391CC5F5311AD57F82EFBF611A36697FDDE943A0C4C866BE6208A287E91CFD2E` |

## Earlier multi-file evidence on 22 December 2026

Source revisions `d61f250` and `81c0c96`. The app and companion are local debug builds.

| Target | Observed result |
|---|---|
| JVM | 124 focused tests passed with no skips. Language 6, runtime 15, speech interpretation 17 and app 86. The app suite includes an empty registered-feature operability report. The initial unsupported contract version was corrected and the affected checks rerun. |
| Desktop Git | Public shallow clones of octocat/Hello-World, octocat/Spoon-Knife, githubtraining/hellogitworld and pallets/click passed `git fsck --full` with clean status. The Hello-World README was also edited, reopened and restored in a disposable local clone. |
| Xiaomi 2406APNFAG | Installed both APKs in place. Verified their installed hashes and launched MainActivity successfully. No private chat, sign-in or code was exercised on the phone. |
| Android API 35 x86_64 emulator | All 20 instrumentation tests passed without skips. The public GitHub test cloned octocat/Hello-World, changed README and reopened it. The editor test checked the dirty-file build gate. All six project starters ran after editing a separate helper file, produced the changed CSV row `4,20,6` and yielded a chart. Repeat use of the same approval failed. This was rerun after fixing private path handling and a C example which previously ignored its helper. |
| Not run | Live microphone, COLMI glasses, remote provider, user GitHub authorization, private repository access and arm64 project execution. |

The final phone APK has SHA-256 `C87B616E886B336BAF41026C68DBF91E6F24CE0260BF13AE1AF05A5CD3A1FCAE`. The arm64 compiler has SHA-256 `25114188A904138EA01361C78DA6C12E641B45B1C8951B9E499C5B9DFB8DFB2C`.

### Focused checks

Use the Android SDK, JDK 21, the matching compiler and an isolated test emulator. The optional public test contacts GitHub without credentials. The local run used an additional init script to restrict app test discovery to the same classes and a 10 GiB JVM.

```powershell
./gradlew.bat --continue --max-workers=1 :libraries:halo-cognition-language:test --tests "*NativeDestinationTest" :runtime:cognition:test --tests "*NativeCapabilityDispatcherTest" --tests "*ToolOperabilityReviewTest" :engines:interpretation:test --tests "*PhoneCommandsRuleTest" :app:testDebugUnitTest --tests "*CodeProjectTest" --tests "*CommandAdmissionTest" --tests "*ScriptReviewToolsTest" --tests "*HomeToolsSheetTest" --tests "*ChatStartersTest" --tests "*HomeRequestRoutingTest" --tests "*HomeToolCatalogTest" --tests "*HostFirstSkillAuditTest" --tests "*HostToolDescriptorDispatchTest" --tests "*HostToolsContextTest" --tests "*VoiceInputCommandQueueTest" --tests "*ShellSpeechLifecycleTest" :app:assembleDebug :app:assembleDebugAndroidTest
adb -s emulator-5574 shell am instrument -w -r -e publicGitHub true -e class 'com.halo.app.wasm.ConsoleChartDeviceTest,com.halo.app.wasm.AstraDeviceTest,com.halo.app.wasm.ProjectCheckoutDeviceTest' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
```
