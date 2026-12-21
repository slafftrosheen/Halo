# B2 offline artifacts

Obtained from the upstream HTTPS release endpoints below. No build, interpreter, guest script or test was executed during acquisition. No application network fallback or user-selected module path exists.

| Packaged input | Upstream identity | SHA-256 |
|---|---|---|
| `wamr.tar.gz` (source only; not an APK asset) | [WAMR-2.4.6](https://github.com/wasm-micro-runtime/wasm-micro-runtime/releases/tag/WAMR-2.4.6), GitHub commits API resolved tag to [`0fa421193212b3fb45c7f59ec53662cc2851fcc7`](https://codeload.github.com/wasm-micro-runtime/wasm-micro-runtime/tar.gz/0fa421193212b3fb45c7f59ec53662cc2851fcc7) | `b88e781ec4b27fc568de0f758a87dd1be13e8b275efaa32bcf9d5046493dc9e7` (measured archive hash, not a publisher signature) |
| `app/src/main/assets/b2/python-3.12.0.wasm` | VMware archived language runtimes [standalone CPython 3.12.0 command](https://github.com/vmware-archive/webassembly-language-runtimes/releases/tag/python%2F3.12.0%2B20231211-040d5a6), matched upstream `python-3.12.0.wasm.sha256sum` | `e5dc5a398b07b54ea8fdb503bf68fb583d533f10ec3f930963e02b9505f7a763` |
| `app/src/main/assets/b2/qjs-wasi.wasm` | [QuickJS-ng v0.18.0](https://github.com/quickjs-ng/quickjs/releases/tag/v0.18.0), `qjs-wasi.wasm` (not reactor), matched GitHub release API asset digest | `2c218412cb8b17e46ee91bea7556ec38f5b9b6bd6312fddd3ceeed14aa71eaaa` |

Static inspection of both binaries found `_start` plus function imports from `wasi_snapshot_preview1` only. Upstream WAMR's `product-mini/platforms/android/CMakeLists.txt` documents its Android interpreter target. Halo links core interpreter sources directly rather than enabling the upstream CLI, libc shims or WASI platform integration. The source archive is checked at CMake configure time; both command digests are checked inside the isolated process before passing the same bytes to JNI. Transport/checksum verification is not a signature, vulnerability audit or Android acceptance. Review the archived CPython distribution for security updates and bundled-library notices before distribution.
