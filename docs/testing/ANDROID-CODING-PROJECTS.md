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

The four compiled languages require [Halo Compiler v4](../../tools/android-compiler/README.md) with the matching Android signature and ABI. Builds use the selected entry and its same-language siblings with simple ASCII identifiers (letter then up to 62 letters, digits or underscores). C and C++ also include `.h` and `.hpp`. Supported source extensions are `.py`, `.js`, `.c`, `.cpp`, `.rs` and `.go`. Up to 16 files, 32 KiB per file, 128 KiB combined or 32 KiB after interpreter packaging. Other supported text files can be edited. The runner does not run Gradle, Cargo, npm, make, repository hooks or package installers.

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

The companion builds local Rust rlibs, Go packages and C or C++ units. JavaScript package names can also contain hyphens and can be up to 63 characters. Python supports nested modules inside a package. Rust library graphs and nested Rust files require compiler v4. Compiler v3 remains compatible with simple flat builds.

## Download public libraries

Open **Coding → Projects**, open a saved project and choose **Libraries**. Enter a package or use **Review project dependencies** for supported declarations in the project root. Halo can also open this panel from a saved manifest. Check the project and package list before selecting **Download and verify**. Power and connected services must be enabled. Halo sends names and versions to the public registries, including any npm dependencies. It sends no project contents or GitHub credentials.

| Registry | Example manual entry | Example manifest | Example use |
|---|---|---|---|
| npm | `is-odd@3.0.1` | `package.json` with `{"dependencies":{"is-odd":"3.0.1"}}` | `console.log(require('is-odd')(7))` |
| PyPI | `peppercorn==0.6` | `requirements.txt` with `peppercorn==0.6` | `from peppercorn import parse` |
| Cargo | `maplit@1.0.2` | `Cargo.toml` with `[dependencies]` and then `maplit = "=1.0.2"` on its own line | `let m = maplit::hashmap!{"key" => 1};` |

A compatible version and digest in `halo.packages` take precedence, including for indirect dependencies. If there is no recorded version, omitting a manual version requests the latest supported stable release identifier. The selected release can still be incompatible. Inspect the resolved versions, file tabs and license notices, then select **Add to project**. Halo verifies archive digests against registry metadata, which does not establish that the package is trustworthy. It never runs installation hooks. It stages the imports and validates the reviewed working tree again before swapping it in. Existing conflicting files, edited source pins and different versions are refused. Review changes in **Changes** before committing. The archive receipt is in `halo.packages`, included notices in `licenses/`, source in `vendor/` and current source hashes in `halo.deps`. Editing and re-pinning source changes the build input. The original archive receipt is historical. Builds use local source and require separate approval.

- The resolver downloads up to ten packages with a maximum of 2 MiB per response, 8 MiB total transfer and 4 MiB expanded per archive. The same sandbox file and source limits still apply.
- npm supports unscoped and scoped CommonJS entries and recursively resolves simple dependencies with exact, caret or tilde three-part versions. A literal relative `require` can load sibling files, directory indexes, `.cjs` and JSON data. Try `@babel/helper-validator-identifier@7.25.9` and `require('@babel/helper-validator-identifier').isIdentifierName('halo')`. Dynamic path discovery, ESM-only packages, peers, optional dependencies and Node-specific APIs are outside this subset.
- PyPI accepts names, pins and numeric ranges such as `peppercorn>=0.5,<1`. Required distributions follow the same resolver. A pure Python 3 wheel needs a module or package matching the normalized distribution name. Nested packages with `__init__.py` and relative imports work. Extra-only dependencies are skipped. General environment markers, native extensions and arbitrary PEP 440 expressions are unsupported.
- Cargo accepts simple version strings and inline version tables under `[dependencies]`. For example, `instant = { version = "=0.1.13" }` brings in `cfg-if`. Reviewed `vendor/instant/crate.deps` names its dependencies. The companion builds their rlibs first and links each direct dependency with rustc. Nested modules are supported. Build scripts, procedural macros, nonempty default features, renamed or target-dependent required crates and explicit feature selection are unsupported.
- The resolver uses one compatible version per name. It rejects conflicts without searching for another graph. Library source limits remain unchanged. The typed and speech-final command “Check installed packages” compares files with `halo.deps` locally. The panel groups missing, changed and unpinned files ahead of matches. Downloading the same package again can replace a missing file if the original hash matches. Changed sources are never silently overwritten.
- Unsupported entries may fail during review or compilation. Registry clients never launch a shell, follow redirects, or accept project-specified registry URLs.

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

Committed responses can contain a shell fence with one plain `npm install`, `pip install` or `cargo add` per line, including several package names after a command. Named fences such as `json package.json`, `text requirements.txt` and `toml Cargo.toml` also produce review cards. Choose individual packages using the checkboxes. An empty selection disables review. Only the supported declarations are parsed. The local card rechecks the saved answer, opens the most recently saved project and displays a download plan. No commands from chat are executed.

- `halo_code_starter` with ToolOperability v1, `host.saved_chats`, PRESENT, owner `ScriptReviewOwner`. A closed language argument plus optional `mode` of `script` (default) or `project` or `library`. The output is a bounded text receipt. Confirmation prepares a transient example with no durable ID. No source, repository, credential, stdin or execution grant is accepted. Sensitive, always confirmed and never replayable.
- Typed and speech-final examples include “Create a Rust project”, “Создай проект Python”, “Izveido Go projektu” and “Utwórz projekt C++”. The native dispatcher maps the same request to the same tool. The current foreground adult chat, unlock, pause, active mode revision and single active review are rechecked locally.
- **Draft a project request** prepares an editable prompt. The user chooses whether to send it. Committed answers with two or more named Markdown fences from one language and a main file can be inspected and opened as a new project. For Python, put three backticks followed immediately by `python main.py` or `python helper.py` on each opening line. Duplicate names, incomplete fences, mixed languages and directory traversal are rejected. Opening checks the current chat, turn, commit, provider and answer before preparing a local copy.
- Persistent code files, GitHub authentication and cloning remain user-controlled. A model cannot enumerate private projects, change saved files, contact GitHub using the session, or authorize a build. Saved-chat script tools cannot address project reviews. Cloning stages a fresh copy. File saves compare the opened bytes before an atomic replacement. Reopen after an uncertain write. No automatic retry of a write or run occurs after process death.

- “Show Git status” and “Review project dependencies” use `halo_project_review` v1, PRESENT, `host.saved_chats`, owned by ScriptReviewOwner. The views are `changes`, `libraries`, `source pins` and `downloads`. Verification returns counts for matching, changed, missing and unpinned files. Source bytes and paths remain local. “Download project dependencies” prepares a local manifest plan. “Add Cargo maplit”, “Install PyPI peppercorn” and “npm install is-odd@3.0.1” provide a single validated request. Russian, Latvian and Polish also support the manifest command. The download view returns a preparation receipt only. The user approves network access, source installation and execution separately. Speech can spell a dash or a dotted numeric version, for example “Install N P M is dash odd version three dot zero dot one”. A confirmed call inspects the latest saved project locally and prepares its review with no source in the receipt. No arbitrary paths, persistent grant, credentials or automatic replay. Local Git writes recheck the selected branch, tip, tracking ref and file snapshot.
- “Create a Rust project with dependencies” selects `halo_code_starter` mode `library`. Chat accepts Markdown code fences with `vendor/name/file` library paths. Fenced unified diffs have per-file changes, before and after views. Displaying a diff does not apply it.

## Expanded dependency verification on 22 December 2026

Source revision `b3fb287`. The builds and test runner are local debug artifacts.

| Layer | Result |
|---|---|
| Source and JVM | PASS. The combined build ran 133 tests without failures or skips. This includes 95 app, 17 speech rules, 15 runtime and 6 language checks. After correcting approval and count wording observed on Android, the focused rebuild passed all 42 affected checks, including registration and native dispatch. |
| Desktop public registries | PASS. Fetched `@babel/helper-validator-identifier@7.25.9`, `peppercorn@0.6` from a numeric range, `instant@0.1.13` and its dependency `cfg-if@1.0.5`. Verified 14 source pins, rejected replay and reopened 26 files. The PyPI transitive version-selection test used synthetic metadata and wheels. |
| Synthetic design checks | Picsart geometry lint reported no overlap or out-of-bounds controls in the 320 and 360 dp package checklist and diff mockups. Native Material controls use the existing theme. |
| Android API 35 x86_64 | PASS. All 26 tests passed with no skips on both the initial build and the final wording revision. Verified installed APK hashes. Scoped CommonJS, JSON, nested Python and linked Rust returned `scoped-pass`, `json-pass`, `nested-pass` and `rust-link-7`. The 320 dp Compose tests exercised package selection, the empty-selection gate, before and after views and next-change navigation. The public GitHub clone and isolated local Git checks passed. |
| Local typed request | PASS. Typed “Check installed packages” on the emulator. Verified the corrected approval detail “Review source pins” visually, then approved it. Android UI nodes showed `Matching files · 1 / 1` for the synthetic Python Lab project. Closing the editor returned one match and zero changed, missing or unpinned files to chat. |
| Physical phone | BLOCKED. Windows USB, ADB and advertised wireless debugging services did not show the Xiaomi on retries. The arm64 APK was verified locally. Installation and execution on a physical phone remain unverified. |
| Other routes | NOT_RUN. Live microphone, COLMI glasses, private GitHub, cloud-model calls and Power-enabled interactive downloads. Public network tests exercised the registry client and the isolated project owner directly. |

| Local package | SHA-256 |
|---|---|
| Halo | `02CAE408C13ECE602A22F142B59AC99DA83AE7598DE74C40D55CA7F8E74C2B9C` |
| Compiler v4 arm64 | `16376BDBC4FEAF79DC324956A66A88862C15D07F8928BF592280D1D50A589643` |
| Compiler v4 x86_64 | `26D2797E8FF8F973477E3E92FA2ABC7179ACACF09AF0367D7B76752EEB7D4991` |
| Android tests | `B5338174D26C43E70B166D5597D4CD73F94DE6D90FC573FBAF6FEF8540BFB5A0` |

## Earlier registry evidence on 22 December 2026

Source revision `db4c37e`. Debug builds only. The following results cover this revision separately from earlier Git and offline library checks.

| Check | Result and scope |
|---|---|
| Source and JVM | PASS. One focused Gradle invocation built both APKs and ran 130 tests with no failures or skips. App 92, speech rules 17, runtime 15 and language 6. Includes the operability review, exact package grammar, malformed archives, tampering, stale plans, permission loss and preservation of local pins. |
| Public registries on desktop JVM | PASS. Resolved the three sample manifests above, including the transitive `is-number@6.0.0`. Verified all four archive hashes, reopened the local project and rejected stale installation replay. |
| Android API 35 x86_64 emulator | PASS. Verified installed app, compiler and test package hashes. All 24 tests passed with no skips. The isolated test fetched the four packages over HTTPS, installed them, loaded the local build inputs and observed `npm-pass`, `pypi-pass` and `cargo-pass` from the Android guests. Public GitHub clone, isolated Git operations, all six library builds, chart and document checks also passed. |
| Typed local interaction | PASS. Typed “Add Cargo maplit” in Chat and approved local review. Verified the target project and package via Android UI nodes. With Power off, Download and verify displayed the connected services requirement. Cancelled, selected PyPI, entered peppercorn and reviewed the matching plan. No files changed by these gestures. |
| Visual checks | Picsart geometry lint on synthetic 320 and 360 dp layouts reported no overlaps or off-canvas controls. The APK approval sheet was inspected visually. The secure editor was checked via accessibility bounds. No new raster assets. |
| Xiaomi | BLOCKED. Absent from Windows USB, ADB and advertised wireless debugging services during retries. No physical installation or arm64 execution verified for this revision. |
| Other routes | NOT_RUN. Live microphone, glasses, Power-enabled UI acceptance, private GitHub access and model-provider acceptance. Public network instrumentation directly exercised the package owner on isolated data. |

Local APK SHA-256 values are `20A1882BAC8D5CA3DD07F2AEEA7E5EF0AA990E2AF89CE3BC172F003128FC0935` for Halo and `6A7BE7CC01862F48771A2A0094DB87905BB9EC6BA07E27369E088FB9EDCDE371` for Android tests. Compiler v3 hashes are unchanged.

## Earlier Git and dependency evidence on 22 December 2026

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
adb -s emulator-5574 shell am instrument -w -r -e publicGitHub true -e publicPackages true -e class 'com.halo.app.wasm.ConsoleChartDeviceTest,com.halo.app.wasm.AstraDeviceTest,com.halo.app.wasm.ProjectCheckoutDeviceTest,com.halo.app.wasm.ProjectGitDeviceTest' com.aistudio.braintool.xkqzps.test/androidx.test.runner.AndroidJUnitRunner
```

For the scoped phone check, run only `ProjectCheckoutDeviceTest` and `ProjectGitDeviceTest`. With both opt-in arguments above, the five tests use disposable cache folders, one unauthenticated public repository and public registry samples. The registry check executes the examples inside the Android guests. Instrumentation temporarily stops the app. No app data reset is required.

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
