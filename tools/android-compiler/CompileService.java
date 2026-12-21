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
            if (code != FIRST_CALL_TRANSACTION) return super.onTransact(code, parcel, reply, flags);
            PackageManager pm = getPackageManager();
            int caller = Binder.getCallingUid();
            if (!HALO.equals(pm.getNameForUid(caller)) ||
                pm.checkSignatures(caller, android.os.Process.myUid()) != PackageManager.SIGNATURE_MATCH)
                throw new SecurityException();
            parcel.enforceInterface("com.halo.compiler.wasi.v1");
            int language = parcel.readInt();
            byte[] source = parcel.createByteArray();
            ParcelFileDescriptor output = ParcelFileDescriptor.CREATOR.createFromParcel(parcel);
            if (language < 3 || language > 6 || source == null || source.length == 0 || source.length > 32768 ||
                !busy.compareAndSet(false, true)) {
                try { output.close(); } catch (IOException ignored) {}
                return true;
            }
            new Thread(() -> {
                try (DataOutputStream out = new DataOutputStream(new ParcelFileDescriptor.AutoCloseOutputStream(output))) {
                    byte[] module;
                    try {
                        module = compile(language, source);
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

    byte[] compile(int language, byte[] source) throws Exception {
        deadline = SystemClock.elapsedRealtime() + 108000;
        work = new File(getCacheDir(), "compile");
        discard(work);
        if (!work.mkdir()) throw new IOException("Compiler storage unavailable");
        try {
            prepare();
            String file = "main." + new String[]{"c", "cpp", "rs", "go"}[language - 3];
            java.nio.file.Files.write(new File(work, file).toPath(), source);
            String sys = sdk + "/share/wasi-sysroot";
            String lib = sys + "/lib/wasm32-wasip1/";
            String clang = sdk + "/lib/clang/21";
            String builtins = clang + "/lib/wasm32-unknown-wasip1/libclang_rt.builtins.a";
            if (language == 3 || language == 4) {
                boolean cpp = language == 4;
                run("clang", "--driver-mode=gcc", "--target=wasm32-wasip1", "-fintegrated-cc1", "-fno-exceptions",
                    "-std=" + (cpp ? "c++17" : "c17"), "-nostdinc", "-isystem", sys + (cpp ? "/include/c++/v1" : "/include/wasm32-wasip1"),
                    "-isystem", sys + "/include/wasm32-wasip1",
                    "-isystem", clang + "/include", "-isystem", sys + "/include",
                    "-c", file, "-o", "main.o");
                run("lld", "-flavor", "wasm", "--threads=1", "-o", "main.wasm", lib + "crt1-command.o",
                    "main.o", "-L" + lib + "noeh", "-L" + lib, "-lc++", "-lc++abi", "-lc", builtins);
            } else if (language == 5) {
                run("rustc", "--edition=2021", "--target=wasm32-wasip1", "--sysroot", sdk.getPath(),
                    "-Clinker=" + sdk + "/wasm-ld", "-Cdebuginfo=0", file, "-o", "main.wasm");
            } else {
                run("go", "build", "-p=2", "-trimpath", "-ldflags=-s -w", "-o", "main.wasm", file);
            }
            check();
            File result = new File(work, "main.wasm");
            if (result.length() < 8 || result.length() > 8388608) throw new IOException("Invalid or oversized WASI module");
            return java.nio.file.Files.readAllBytes(result.toPath());
        } finally { discard(work); }
    }
}
