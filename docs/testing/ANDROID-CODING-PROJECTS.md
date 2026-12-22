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

The four compiled languages require [Halo Compiler v2](../../tools/android-compiler/README.md) with the matching Android signature and ABI. Builds use the selected entry and its same-language siblings with simple ASCII identifiers (letter then up to 62 letters, digits or underscores). C and C++ also include `.h` and `.hpp`. Supported source extensions are `.py`, `.js`, `.c`, `.cpp`, `.rs` and `.go`. Up to 16 files, 32 KiB per file, 128 KiB combined or 32 KiB after interpreter packaging. Other supported text files can be edited. The runner does not run Gradle, Cargo, npm, make, repository hooks or package installers.

## GitHub

Open **Coding → GitHub**. Enable Power and connected services. Paste a GitHub HTTPS repository URL or enter an owner/repository pair. Public repositories need no account. **Clone to device** fetches a depth-one detached checkout of the default head with a Git object database, index and credential-free origin. Limits are 12 MiB for the Git response, 4 MiB per object, 32 MiB for expanded data and 6,000 objects or tree entries. Unsupported trees including symlinks and submodules fail before publication. LFS pointer files remain pointers. Local edits do not push changes back to GitHub. Halo does not expose a shell or branch and commit management.

For private access, use a GitHub App registered by a trusted administrator. Enable device flow, grant read access to repository contents and install the app only on the repositories you intend to use. See [GitHub device authorization](https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app/generating-a-user-access-token-for-a-github-app#using-the-device-flow-to-generate-a-user-access-token).

1. Choose **Sign in with GitHub** and enter only the public client ID. Never enter a token or secret.
2. Request a code. Open the GitHub device page, enter the code there, check the app identity and permissions and authorize.
3. Return to the tab and select **Finish sign-in**. Check the displayed account before cloning.
4. Sign out locally or leave the GitHub tab to drop the in-memory session. Only the public client ID persists. Revocation of the GitHub grant is managed on GitHub.

Clones and examples are stored in app-private storage outside backup and workspace indexing. Signing out leaves local files in place. Separate, explicit service searches still open via Android handoff. No repository contents or GitHub credentials are automatically shared in chat.

## Assistant contract and acceptance

- `halo_code_starter` with ToolOperability v1, `host.saved_chats`, PRESENT, owner `ScriptReviewOwner`. A closed language argument plus optional `mode` of `script` (default) or `project`. The output is a bounded text receipt. Confirmation prepares a transient example with no durable ID. No source, repository, credential, stdin or execution grant is accepted. Sensitive, always confirmed and never replayable.
- Typed and speech-final examples include “Create a Rust project”, “Создай проект Python”, “Izveido Go projektu” and “Utwórz projekt C++”. The native dispatcher maps the same request to the same tool. The current foreground adult chat, unlock, pause, active mode revision and single active review are rechecked locally.
- **Draft a project request** prepares an editable prompt. The user chooses whether to send it. Committed answers with two or more named Markdown fences from one language and a main file can be inspected and opened as a new project. For Python, put three backticks followed immediately by `python main.py` or `python helper.py` on each opening line. Duplicate names, incomplete fences, mixed languages and directory traversal are rejected. Opening checks the current chat, turn, commit, provider and answer before preparing a local copy.
- Persistent code files, GitHub authentication and cloning remain user-controlled. A model cannot enumerate private projects, change saved files, contact GitHub using the session, or authorize a build. Saved-chat script tools cannot address project reviews. Cloning stages a fresh copy. File saves compare the opened bytes before an atomic replacement. Reopen after an uncertain write. No automatic retry of a write or run occurs after process death.

## Evidence on 22 December 2026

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
