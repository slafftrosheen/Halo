// Windows build probe for the four reviewed, repository-owned fixtures only.
// No API, file arguments, or chat access. Neither compilers nor Node WASI are a
// security boundary for untrusted input.
const path = require('node:path');
const fs = require('node:fs');
const {spawnSync} = require('node:child_process');
const assert = require('node:assert/strict');
const root = path.resolve(__dirname, '../../.local-android/wasi-tools');
const sdk = path.join(root, 'wasi-sdk-35.0-x86_64-windows');
const rust = path.join(root, 'rustc-1.100.1-x86_64-pc-windows-gnu/rustc');
const std = path.join(root, 'rust-std-1.100.1-wasm32-wasip1/rust-std-wasm32-wasip1');
const go = path.join(root, 'go');
const cwd = path.join(root, 'probe');
fs.mkdirSync(cwd, {recursive: true});
function call(bin, args, extra = {}) {
    const result = spawnSync(bin, args, {cwd, timeout: 180000, windowsHide: true,
        maxBuffer: 65536, encoding: 'utf8', ...extra});
    if (result.error) throw result.error;
    assert.equal(result.status, 0, result.stderr);
    return result.stdout;
}
const fixtures = {
    c: ['clang', '-std=c17'],
    cpp: ['clang++', '-std=c++20'],
    rs: null,
    go: null,
};
for (const [ext, cpp] of Object.entries(fixtures)) {
    const src = 'chart.' + ext;
    const out = src + '.wasm';
    fs.copyFileSync(path.join(__dirname, 'compiler-fixtures', src), path.join(cwd, src));
    if (cpp) {
        call(path.join(sdk, 'bin', cpp[0] + '.exe'), ['--target=wasm32-wasip1', cpp[1], src, '-o', out]);
    } else if (ext === 'rs') {
        call(path.join(rust, 'bin/rustc.exe'), ['--edition=2021', '--target=wasm32-wasip1',
            '--sysroot', std, '-C', 'linker=' + path.join(rust, 'lib/rustlib/x86_64-pc-windows-gnu/bin/rust-lld.exe'),
            src, '-o', out]);
    } else {
        call(path.join(go, 'bin/go.exe'), ['build', '-p=2', '-trimpath', '-o', out, src],
            {env: {...process.env, GOROOT: go, GOOS: 'wasip1', GOARCH: 'wasm', GOENV: 'off',
                GOCACHE: path.join(root,'go-cache'), GOTOOLCHAIN: 'local', GOPROXY: 'off', CGO_ENABLED: '0'}});
    }
    const result = call(process.execPath, ['-e',
        "const {WASI}=require('node:wasi');const w=new WASI({version:'preview1',args:['chart'],env:{},preopens:{}});" +
        "const m=new WebAssembly.Module(require('node:fs').readFileSync(process.argv[1]));" +
        "process.exitCode=w.start(new WebAssembly.Instance(m,w.getImportObject()))", out],
        {input:'4\n',timeout:10000});
    assert.equal(result.trim(), 'Day,Sales,Costs\n1,4,1\n2,8,2\n3,12,3');
    console.log('PASS', src);
}
