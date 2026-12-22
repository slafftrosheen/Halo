package com.halo.compiler;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.*;
import android.system.Os;
import java.io.*;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Separate UID. No app permissions. Only compiles to WASI, never executes generated code. */
public final class CompileService extends Service {
    private static final String HALO = "com.aistudio.braintool.xkqzps";
    private static final AtomicBoolean busy = new AtomicBoolean();
    private volatile boolean closed;
    private volatile java.lang.Process child;

    private final Binder binder = new Binder() {
        @Override protected boolean onTransact(int code, Parcel parcel, Parcel reply, int flags) throws RemoteException {
            boolean project = code == FIRST_CALL_TRANSACTION + 1;
            if (!project && code != FIRST_CALL_TRANSACTION) return super.onTransact(code, parcel, reply, flags);
            PackageManager pm = getPackageManager();
            int caller = Binder.getCallingUid();
            if (!HALO.equals(pm.getNameForUid(caller)) ||
                pm.checkSignatures(caller, android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH)
                throw new SecurityException();
            parcel.enforceInterface(project ? "com.halo.compiler.wasi.v2" : "com.halo.compiler.wasi.v1");
            int language = parcel.readInt();
            byte[] source = parcel.createByteArray();
            ParcelFileDescriptor output = ParcelFileDescriptor.CREATOR.createFromParcel(parcel);
            if (language < 3 || language > 6 || source == null || source.length == 0 || source.length > (project ? 135168 : 32768) ||
                !busy.compareAndSet(false, true)) {
                try { output.close(); } catch (IOException ignored) {}
                return true;
            }
            new Thread(() -> {
                try (DataOutputStream out = new DataOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(output))) {
                    byte[] module;
                    try {
                        module = compile(language, source, project);
                    } catch (Exception problem) {
                        byte[] message = (problem.getMessage() == null ? "Compiler unavailable" : problem.getMessage()).getBytes(UTF_8);
                        int n = Math.min(message.length, 16384);
                        out.writeInt(-n);
                        out.write(message, 0, n);
                        return;
                    }
                    out.writeInt(module.length);
                    out.write(module);
                } catch (IOException disconnected) {
                    // Results are one-shot and never persisted for replay.
                } finally {
                    Arrays.fill(source, (byte)0);
                    busy.set(false);
                }
            }, "halo-compiler").start();
            return true;
        }
    };

    @Override public IBinder onBind(Intent intent) { closed = false; return binder; }
    @Override public boolean onUnbind(Intent intent) {
        closed = true;
        java.lang.Process running = child;
        if (running != null) running.destroyForcibly();
        return false;
    }

    private File sdk, bin, work;
    private long deadline;

    private void check() throws IOException {
        if (closed || SystemClock.elapsedRealtime() >= deadline) throw new IOException("Build stopped or timed out");
    }

    private void link(String target, File path) throws Exception {
        path.getParentFile().mkdirs();
        if (java.nio.file.Files.isSymbolicLink(path.toPath())) {
            if (Os.readlink(path.toString()).equals(target)) return;
            java.nio.file.Files.delete(path.toPath());
        }
        Os.symlink(target, path.toString());
    }

    private void prepare() throws Exception {
        sdk = new File(getFilesDir(), "wasi-v1");
        bin = new File(getApplicationInfo().nativeLibraryDir);
        File stamp = new File(sdk, "ready");
        if (!stamp.exists()) {
            try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(getAssets().open("payload.zip")))) {
                ZipEntry entry;
                byte[] buffer = new byte[32768];
                while ((entry = zip.getNextEntry()) != null) {
                    check();
                    String name = entry.getName();
                    if (name.startsWith("/") || name.contains("../")) throw new IOException("Invalid SDK entry");
                    File file = new File(sdk, name);
                    file.getParentFile().mkdirs();
                    try (OutputStream output = new BufferedOutputStream(new FileOutputStream(file))) {
                        for (int n; (n = zip.read(buffer)) != -1;) output.write(buffer, 0, n);
                    }
                }
            }
            stamp.createNewFile();
        }
        File[] aliases = new File(sdk, "aliases").listFiles();
        if (aliases != null) for (File alias : aliases) {
            String name = new String(java.nio.file.Files.readAllBytes(alias.toPath()), UTF_8);
            link(bin + "/" + name, new File(sdk, "libs/" + alias.getName()));
        }
        link(bin + "/libtool_lld.so", new File(sdk, "wasm-ld"));
        String arch = bin.toString().contains("arm64") ? "arm64" : "amd64";
        for (String tool : new String[]{"asm", "compile", "link"})
            link(bin + "/libtool_go_" + tool + ".so", new File(sdk, "lib/go/pkg/tool/android_" + arch + "/" + tool));
    }

    private void run(String name, String... args) throws Exception {
        check();
        File log = new File(work, "diagnostics");
        ProcessBuilder builder = new ProcessBuilder().directory(work).redirectErrorStream(true).redirectOutput(log);
        builder.command().add(bin + "/libtool_" + name + ".so");
        builder.command().addAll(Arrays.asList(args));
        java.util.Map<String, String> env = builder.environment();
        env.clear();
        env.put("LD_LIBRARY_PATH", bin + ":" + sdk + "/libs");
        env.put("PATH", sdk.getPath());
        env.put("TMPDIR", work.getPath());
        env.put("HOME", work.getPath());
        env.put("GOROOT", sdk + "/lib/go");
        env.put("GOOS", "wasip1");
        env.put("GOARCH", "wasm");
        env.put("GOENV", "off");
        env.put("GOWORK", "off");
        env.put("GO111MODULE", "off");
        env.put("GOPATH", work.getPath());
        env.put("CGO_ENABLED", "0");
        env.put("GOTOOLCHAIN", "local");
        env.put("GOPROXY", "off");
        env.put("GOCACHE", work + "/cache");
        env.put("GOMAXPROCS", "2");
        java.lang.Process process = builder.start();
        child = process;
        try {
            process.getOutputStream().close();
            while (!process.waitFor(100, TimeUnit.MILLISECONDS)) {
                check();
                if (log.length() > 262144) throw new IOException("Too many diagnostics");
            }
            if (process.exitValue() != 0) {
                byte[] data = new byte[16384];
                try (InputStream input = new FileInputStream(log)) {
                    int size = input.read(data);
                    throw new IOException(size > 0 ? new String(data, 0, size, UTF_8) : name + " failed (" + process.exitValue() + ")");
                }
            }
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            child = null;
        }
    }

    private static void discard(File file) {
        if (file.isDirectory() && !java.nio.file.Files.isSymbolicLink(file.toPath())) {
            File[] files = file.listFiles();
            if (files != null) for (File f : files) discard(f);
        }
        file.delete();
    }

    // The dependency graph contains crate identifiers only. No path, option or command is accepted.
    private void compileLibrary(String crate, java.util.Set<String> available,
                                java.util.Set<String> visiting, java.util.Set<String> built) throws Exception {
        if (built.contains(crate)) return;
        if (!available.contains(crate) || !visiting.add(crate)) throw new IOException("Missing or circular Rust dependency");
        java.util.List<String> args = new java.util.ArrayList<>(Arrays.asList(
            "--edition=2021", "--target=wasm32-wasip1", "--sysroot", sdk.getPath(),
            "--crate-type=rlib", "--crate-name", crate, "-Cdebuginfo=0", "-Ldependency=."));
        File links = new File(work, crate + "/crate.deps");
        if (links.isFile()) {
            java.util.List<String> deps = java.nio.file.Files.readAllLines(links.toPath(), UTF_8);
            if (deps.size() > 15) throw new IOException("Too many crate dependencies");
            for (String dep : deps) {
                if (!dep.matches("[a-z][a-z0-9_]{0,30}")) throw new IOException("Invalid crate name");
                compileLibrary(dep, available, visiting, built);
                args.add("--extern");
                args.add(dep + "=lib" + dep + ".rlib");
            }
        }
        args.addAll(Arrays.asList(crate + "/lib.rs", "-o", "lib" + crate + ".rlib"));
        run("rustc", args.toArray(new String[0]));
        visiting.remove(crate);
        built.add(crate);
    }

    // Bounded set of regular files. No command line, build scripts or linker options from the caller.
    private String[] writeProject(int language, byte[] payload) throws Exception {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
        int count = in.readInt();
        if (count < 1 || count > 16) throw new IOException("Invalid project size");
        String ext = new String[]{"c", "cpp", "rs", "go"}[language - 3];
        java.util.List<String> units = new java.util.ArrayList<>();
        int total = 0;
        for (int i = 0; i < count; i++) {
            String name = in.readUTF();
            int size = in.readInt();
            boolean library = name.indexOf('/') >= 0;
            boolean edges = language == 5 && name.matches("[a-z][a-z0-9_]{0,30}/crate\\.deps");
            boolean nestedRust = language == 5 && name.matches("[a-z][a-z0-9_]{0,30}/([a-zA-Z_][a-zA-Z0-9_]{0,40}/){0,3}[a-zA-Z_][a-zA-Z0-9_]{0,62}\\.rs");
            if ((library && i == 0) || !edges && !nestedRust && !name.matches("([a-z][a-z0-9_]{0,30}/)?[a-zA-Z][a-zA-Z0-9_]{0,62}\\.(c|cpp|h|hpp|go|rs)") ||
                size < 0 || size > 32768 || (total += size) > 131072) throw new IOException("Invalid project file");
            if (name.endsWith("." + ext)) {
                if (language != 6 || !library) units.add(name);
            }
            else if (!edges && (i == 0 || language > 4 || !(name.endsWith(".h") || name.endsWith(".hpp"))))
                throw new IOException("Unexpected file type");
            byte[] data = new byte[size];
            in.readFully(data);
            File target = new File(work, library && language == 6 ? "src/halo.local/" + name : name);
            target.getParentFile().mkdirs();
            java.nio.file.Files.write(target.toPath(), data, java.nio.file.StandardOpenOption.CREATE_NEW);
        }
        if (in.available() != 0) throw new IOException("Unexpected project data");
        return units.toArray(new String[0]);
    }

    byte[] compile(int language, byte[] source, boolean project) throws Exception {
        deadline = SystemClock.elapsedRealtime() + 108000;
        work = new File(getCacheDir(), "compile");
        discard(work);
        if (!work.mkdir()) throw new IOException("Compiler storage unavailable");
        try {
            prepare();
            String file = "main." + new String[]{"c", "cpp", "rs", "go"}[language - 3];
            String[] units;
            if (project) {
                units = writeProject(language, source);
                file = units[0];
            } else {
                java.nio.file.Files.write(new File(work, file).toPath(), source);
                units = new String[]{file};
            }
            String sys = sdk + "/share/wasi-sysroot";
            String lib = sys + "/lib/wasm32-wasip1/";
            String clang = sdk + "/lib/clang/21";
            String builtins = clang + "/lib/wasm32-unknown-wasip1/libclang_rt.builtins.a";
            if (language == 3 || language == 4) {
                boolean cpp = language == 4;
                java.util.List<String> linkArgs = new java.util.ArrayList<>(Arrays.asList(
                    "-flavor", "wasm", "--threads=1", "-o", "main.wasm", lib + "crt1-command.o"));
                for (int i = 0; i < units.length; i++) {
                    String object = "unit" + i + ".o";
                    run("clang", "--driver-mode=gcc", "-I.", "--target=wasm32-wasip1", "-fintegrated-cc1", "-fno-exceptions",
                    "-std=" + (cpp ? "c++17" : "c17"), "-nostdinc", "-isystem", sys + (cpp ? "/include/c++/v1" : "/include/wasm32-wasip1"),
                    "-isystem", sys + "/include/wasm32-wasip1",
                    "-isystem", clang + "/include", "-isystem", sys + "/include",
                    "-c", units[i], "-o", object);
                    linkArgs.add(object);
                }
                linkArgs.addAll(Arrays.asList("-L" + lib + "noeh", "-L" + lib, "-lc++", "-lc++abi", "-lc", builtins));
                run("lld", linkArgs.toArray(new String[0]));
            } else if (language == 5) {
                java.util.List<String> args = new java.util.ArrayList<>(Arrays.asList(
                    "--edition=2021", "--target=wasm32-wasip1", "--sysroot", sdk.getPath(),
                    "-Clinker=" + sdk + "/wasm-ld", "-Cdebuginfo=0"));
                java.util.Set<String> available = new java.util.LinkedHashSet<>();
                java.util.Set<String> built = new java.util.HashSet<>();
                for (String unit : units) if (unit.matches("[a-z][a-z0-9_]{0,30}/lib\\.rs"))
                    available.add(unit.substring(0, unit.indexOf('/')));
                args.add("-Ldependency=.");
                for (String crate : available) {
                    compileLibrary(crate, available, new java.util.HashSet<>(), built);
                    args.add("--extern");
                    args.add(crate + "=lib" + crate + ".rlib");
                }
                args.addAll(Arrays.asList(file, "-o", "main.wasm"));
                run("rustc", args.toArray(new String[0]));
            } else {
                java.util.List<String> args = new java.util.ArrayList<>(Arrays.asList(
                    "build", "-p=2", "-trimpath", "-ldflags=-s -w", "-o", "main.wasm"));
                args.addAll(Arrays.asList(units));
                run("go", args.toArray(new String[0]));
            }
            check();
            File result = new File(work, "main.wasm");
            if (result.length() < 8 || result.length() > 8388608) throw new IOException("Invalid or oversized WASI module");
            return java.nio.file.Files.readAllBytes(result.toPath());
        } finally { discard(work); }
    }
}
