// Host acceptance for the same packaged adapter and commands used on Android.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const crypto = require('node:crypto');
const root = path.resolve(__dirname, '../../app/src/main/assets/b2');
const adapter = new vm.Script(fs.readFileSync(path.join(root, 'command.js'), 'utf8'));
async function check(python, source, stdin, status, expected) {
    const file = python ? 'python-3.12.0.wasm' : 'qjs-wasi.wasm';
    const data = {image: fs.readFileSync(path.join(root, file)), source: Buffer.from(source),
        stdin: Buffer.from(stdin), random: crypto.randomBytes(16384)};
    const frame = await adapter.runInNewContext({
        android: {consumeNamedDataAsArrayBuffer: key => Promise.resolve(data[key])}
    });
    const output = Buffer.from(frame.slice(1), 'hex').toString();
    assert.equal(+frame[0], status, output.slice(0, 500));
    assert.ok(frame.length <= 32769);
    if (expected !== null) assert.equal(output.trim(), expected);
    console.log('PASS', file, source.split('\n')[0].slice(0, 42));
}
(async () => {
    await check(false, 'const f = n => n * n; console.log([1,2,3].map(f).join(","))', '', 0, '1,4,9');
    await check(true, 'print(input()[::-1])', 'Héllo\n', 0, 'olléH');
    await check(true, 'import math\nprint(sum(math.factorial(i) for i in range(5)))', '', 0, '34');
    await check(true, 'try:\n open("/etc/hosts")\nexcept OSError:\n print("denied")', '', 0, 'denied');
    await check(true, 'try:\n bytearray(150*1024*1024)\nexcept MemoryError:\n print("bounded")', '', 0, 'bounded');
    await check(true, 'print(1/0)', '', 1, null);
    await check(false, 'console.log(typeof android,typeof fetch,typeof process)', '', 0, 'undefined undefined undefined');
    await check(false, 'console.log("x".repeat(20000))', '', 2, null);
    await check(false, 'throw Error("oops")', '', 1, null);
})().catch(err => { console.error(err); process.exitCode = 1; });
