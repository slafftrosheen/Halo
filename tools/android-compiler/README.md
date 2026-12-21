# Halo Compiler for Android

This optional Android companion builds single-file console programs locally. Install the matching debug-signed APK alongside Halo, then open a saved code answer in **Review script** and choose **Run once**. There is no separate launcher. The first compilation extracts the standard libraries and needs additional storage. Allow about 1 GB of free space for installation and scratch files. The app can be removed separately.

## Assemble locally on Windows

Use Node, Python 3.13, Windows tar and curl, JDK 21 in JAVA_HOME and the project-local Android SDK with platform 36 and build tools 37.0.0. Build Halo debug first so that the local Android debug key exists. Run from the repository root.

```powershell
node tools/android-compiler/fetch.cjs
python tools/android-compiler/pack.py
python tools/android-compiler/build.py
```

The build produces `releases/halo-compiler-arm64-v8a.apk` and `releases/halo-compiler-x86_64.apk`. Both sides check Android signing identity. If the main build uses a different keystore, build the companion with that same key. No keys or prebuilt APKs belong in source control.

## Inputs and boundaries

- [Termux packages](https://github.com/termux/termux-packages) supply the native compiler binaries, shared libraries and standard libraries. The [package index](https://packages.termux.dev/apt/termux-main/) provided the paths and SHA-256 values in `packages.json`. Both the downloader and packer verify those digests. This is a fixed snapshot and relies on the provenance of the index. If a package disappears, review all replacement versions and licenses together. The scripts do not run Debian maintainer scripts.
- The package manager extracts the ABI-specific native tools. The private SDK contains headers and library data. Each request uses a single scratch directory and fixed command arguments. No shell, flags from chat, project archives, dependency downloads, startup scripts or guest execution are exposed. A compile error returns a bounded plain-text diagnostic.
- The companion has a separate Android UID, no requested permissions and disabled backup. It accepts a fixed Binder contract only from the same-signed Halo package. It receives the reviewed source and language number. Stdin stays with Halo. The returned module is capped at 8 MiB and executed only in Halo’s isolated WebAssembly worker. Compiler processes can read their own UID’s files. Avoid sensitive source. An abrupt termination can leave scratch files until the next build. Stopping a review drops the result and requests compiler termination. Child processes may take time to exit.
- This is a local beta assembly. Review binary redistribution, corresponding sources, package notices and licenses before any public binary distribution. The local packaging step includes available regular documentation files. It does not collect every linked third-party license or source package.
- Run the four compile cases in `ConsoleChartDeviceTest` with the companion installed. The tests skip if it is missing. Confirm each runs and returns the expected CSV before claiming support for an ABI.
