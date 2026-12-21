// Pinned interpreters take nonempty source. The compiler branch receives only WASI bytes.
// Source and stdin are always opaque buffers and never interpolated into this script.
(async () => {
    'use strict';
    const consume = name => android.consumeNamedDataAsArrayBuffer(name);
    const [image, source, stdin, random] = await Promise.all(
        ['image', 'source', 'stdin', 'random'].map(async name => new Uint8Array(await consume(name)))
    );
    const compiled = source.length === 0;
    const python = !compiled && image.length === 26267204;
    let moduleBytes;
    if (compiled) {
        // Accept one ordinary wasm32 memory. Cap the initial and maximum
        // sizes before instantiation, including Go's growable memory.
        let cursor = 8;
        function read() {
            let value = 0;
            for (let shift = 0; shift <= 28; shift += 7) {
                if (cursor >= image.length) throw Error('truncated');
                const b = image[cursor++];
                value += (b & 127) * 2 ** shift;
                if (b < 128) return value;
            }
            throw Error('length');
        }
        while (cursor < image.length) {
            const start = cursor;
            const section = image[cursor++];
            const size = read();
            const end = cursor + size;
            if (end > image.length) throw Error('section');
            if (section !== 5) { cursor = end; continue; }
            if (read() !== 1) throw Error('memory count');
            const flags = read();
            const min = read(), max = flags === 1 ? Math.min(read(), 1536) : 1536;
            if (flags > 1 || min > max || cursor !== end) throw Error('memory');
            const leb = n => n < 128 ? [n] : [(n & 127) | 128, n >> 7];
            const data = [1, 1, ...leb(min), ...leb(max)];
            const replacement = [5, data.length, ...data];
            moduleBytes = new Uint8Array(start + replacement.length + image.length - end);
            moduleBytes.set(image.subarray(0, start));
            moduleBytes.set(replacement, start);
            moduleBytes.set(image.subarray(end), start + replacement.length);
            break;
        }
        if (!moduleBytes) throw Error('memory missing');
    } else {
        // The pinned, digest-checked binaries each declare a single unbounded memory.
        // Replace its maximum before instantiation. Reject any other section layout.
        const at = python ? 14125 : 3389;
        const initial = python ? [160, 1] : [35];
        const expected = [5, initial.length + 2, 1, 0, ...initial];
        if (!expected.every((byte, i) => image[at - 2 + i] === byte)) throw Error('memory layout');
        const end = at + 2 + initial.length;
        moduleBytes = new Uint8Array(image.length + 2);
        moduleBytes.set(image.subarray(0, end));
        moduleBytes[at - 1] += 2;
        moduleBytes[at + 1] = 1;
        moduleBytes.set([128, 12], end); // 1536 pages = 96 MiB
        moduleBytes.set(image.subarray(end), end + 2);
    }
    const module = await WebAssembly.compile(moduleBytes);
    const ascii = s => Uint8Array.from(s, c => c.charCodeAt(0));
    const args = compiled ? [ascii('main')] : (python ? ['python', '-I', '-S', '-c'] : ['qjs', '-e']).map(ascii).concat([source]);
    const output = new Uint8Array(16384);
    let used = 0, pos = 0, entropy = 0, memory;
    const stop = {}, overflow = {};
    let exit = 1;
    const bytes = (p, n) => new Uint8Array(memory.buffer, p >>> 0, n >>> 0);
    const view = () => new DataView(memory.buffer);
    const put = (p, n) => view().setUint32(p >>> 0, n, true);
    function transfer(writing, fd, vectors, count, result) {
        if (writing ? fd !== 1 && fd !== 2 : fd !== 0) return 8;
        if ((count >>> 0) > 1024) return 28;
        let done = 0;
        const data = view();
        for (let i = 0; i < count; ++i) {
            const v = (vectors >>> 0) + 8 * i;
            const p = data.getUint32(v, true);
            const size = data.getUint32(v + 4, true);
            if (writing) {
                if (size > output.length - used) throw overflow;
                output.set(bytes(p, size), used);
                done += size;
                used += size;
            } else {
                const n = Math.min(size, stdin.length - pos);
                bytes(p, n).set(stdin.subarray(pos, pos + n));
                pos += n;
                done += n;
                if (n < size) break;
            }
        }
        put(result, done);
        return 0;
    }
    const wasi = Object.create(null);
    for (const fn of WebAssembly.Module.imports(module)) {
        if (fn.module !== 'wasi_snapshot_preview1' || fn.kind !== 'function') throw Error('import');
        wasi[fn.name] = () => 76; // NOTCAPABLE: paths, sockets, polling and all other calls
    }
    Object.assign(wasi, {
        args_sizes_get(n, size) {
            put(n, args.length);
            put(size, args.reduce((sum, arg) => sum + arg.length + 1, 0));
            return 0;
        },
        args_get(table, p) {
            for (const arg of args) {
                put(table, p);
                bytes(p, arg.length).set(arg);
                bytes(p + arg.length, 1)[0] = 0;
                table += 4;
                p += arg.length + 1;
            }
            return 0;
        },
        environ_sizes_get(n, size) { put(n, 0); put(size, 0); return 0; },
        environ_get() { return 0; },
        fd_prestat_get() { return 8; },
        fd_prestat_dir_name() { return 8; },
        fd_fdstat_get(fd, p) {
            if ((fd >>> 0) > 2) return 8;
            const b = bytes(p, 24).fill(0);
            b[0] = 2;
            b[8] = fd === 0 ? 2 : 64;
            return 0;
        },
        fd_filestat_get(fd, p) {
            if ((fd >>> 0) > 2) return 8;
            const b = bytes(p, 64).fill(0);
            b[16] = 2;
            b[24] = 1;
            return 0;
        },
        fd_write: (...args) => transfer(true, ...args),
        fd_read: (...args) => transfer(false, ...args),
        clock_res_get(id, p) { view().setBigUint64(p, 1000000n, true); return 0; },
        clock_time_get(id, precision, p) {
            if (id !== 0 && id !== 1) return 28;
            view().setBigUint64(p, BigInt(Date.now()) * 1000000n, true);
            return 0;
        },
        random_get(p, n) {
            if ((n >>> 0) > random.length - entropy) return 28;
            bytes(p, n).set(random.subarray(entropy, entropy + n));
            entropy += n;
            return 0;
        },
        proc_exit(code) { exit = code; throw stop; }
    });
    const instance = await WebAssembly.instantiate(module, {wasi_snapshot_preview1: wasi});
    memory = instance.exports.memory;
    let status = 0;
    try { instance.exports._start(); }
    catch (e) { status = e === overflow ? 2 : e === stop && exit === 0 ? 0 : 1; }
    // A compact bounded ASCII frame also handles partial UTF-8 at the byte limit.
    let result = String(status);
    for (const b of output.subarray(0, used)) result += b.toString(16).padStart(2, '0');
    return result;
})()
