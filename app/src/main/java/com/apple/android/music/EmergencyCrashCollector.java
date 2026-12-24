package com.apple.android.music;

import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Process;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** Crash collection is always enabled. All files stay inside the application's sandbox. */
public final class EmergencyCrashCollector {
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();
    private static final AtomicBoolean CAPTURING = new AtomicBoolean();
    private static final int MAX = 240_000;
    private EmergencyCrashCollector() {}

    public static void install(Context context) {
        if (!INSTALLED.compareAndSet(false, true)) return;
        final Context app = context;
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try {
                if (CAPTURING.compareAndSet(false, true)) {
                    try { capture(app, thread, error); }
                    catch (Throwable failure) {
                        try {
                            long now = System.currentTimeMillis();
                            StringBuilder small = new StringBuilder();
                            small.append(now).append("\nNLmusic ").append(BuildConfig.VERSION_NAME)
                                .append("\nProcess PID=").append(Process.myPid()).append('\n');
                            trace(small, error, new IdentityHashMap<>(), 0, "");
                            write(new File(app.getFilesDir(), "last_uncaught_crash_minimal.txt"), small.toString());
                        } catch (Throwable ignored) {}
                    }
                }
            } finally {
                if (previous != null) previous.uncaughtException(thread, error);
                else { Process.killProcess(Process.myPid()); System.exit(10); }
            }
        });
    }

    private static String redact(String value) {
        if (value == null) return "";
        return value.replaceAll("(?i)(?:https?://|content://|file://)\\S+", "[URL hidden]")
            .replaceAll("(?i)(cookie|authorization|token|password|secret|sessionid|signature|api[_-]?key)\\s*[:=]\\s*[^\\r\\n]+", "$1=[hidden]")
            .replaceAll("(?i)bearer\\s+\\S+", "Bearer [hidden]")
            .replaceAll("[A-Za-z0-9_+\\-/=]{48,}", "[long value hidden]");
    }

    private static void trace(StringBuilder b, Throwable e, IdentityHashMap<Throwable,Boolean> visited, int depth, String prefix) {
        if (e == null || depth > 24 || b.length() > MAX / 2 || visited.size() >= 64 || visited.put(e, true) != null) return;
        b.append(prefix).append(e.getClass().getName()).append('\n');
        // Arbitrary exception messages may include user data. Keep structural JVM diagnostics only.
        if (e instanceof IllegalArgumentException) {
            b.append("  argument-kind: ").append(Build65Policy.argumentKind(e.getMessage())).append('\n');
        }
        if (e instanceof LinkageError || e instanceof ClassCastException || e instanceof IndexOutOfBoundsException ||
            e instanceof OutOfMemoryError) {
            String msg = e.getMessage();
            if (msg != null) b.append("  detail: ").append(redact(msg.substring(0, Math.min(msg.length(), 16000)))).append('\n');
        }
        for (StackTraceElement frame : e.getStackTrace()) {
            if (b.length() >= MAX / 2) break;
            b.append("  at ").append(frame).append('\n');
        }
        for (Throwable suppressed : e.getSuppressed()) trace(b, suppressed, visited, depth + 1, "Suppressed: ");
        trace(b, e.getCause(), visited, depth + 1, "Caused by: ");
    }

    private static void appendTail(StringBuilder b, File file) {
        if (!file.isFile()) return;
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            int size = (int)Math.min(input.length(), 24000);
            byte[] bytes = new byte[size];
            input.seek(input.length() - size);
            input.readFully(bytes);
            b.append('\n').append(file.getName()).append(" (tail):\n")
                .append(redact(new String(bytes, StandardCharsets.UTF_8))).append('\n');
        } catch (Exception ignored) {}
    }

    private static void capture(Context app, Thread thread, Throwable error) throws IOException {
        long now = System.currentTimeMillis();
        String process = Application.getProcessName();
        StringBuilder b = new StringBuilder(32768);
        Runtime runtime = Runtime.getRuntime();
        b.append(now).append("\nNLmusic ").append(BuildConfig.VERSION_NAME).append(" (").append(BuildConfig.VERSION_CODE).append(")\n")
         .append("Captured: ").append(java.time.Instant.ofEpochMilli(now)).append('\n')
         .append("Package: ").append(app.getPackageName()).append('\n')
         .append("Process: ").append(process).append(" (pid=").append(Process.myPid()).append(")\n")
         .append("Android: ").append(Build.VERSION.RELEASE).append(" API ").append(Build.VERSION.SDK_INT).append('\n')
         .append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" / ").append(Build.DEVICE).append('\n')
         .append("ABIs: ").append(String.join(", ", Build.SUPPORTED_ABIS)).append('\n')
         .append("Heap: free=").append(runtime.freeMemory()).append(" total=").append(runtime.totalMemory()).append(" max=").append(runtime.maxMemory()).append('\n')
         .append("Uptime ms: ").append(android.os.SystemClock.elapsedRealtime()).append('\n')
         .append("Crashing thread: ").append(thread.getName()).append(" #").append(thread.getId()).append('\n');
        trace(b, error, new IdentityHashMap<>(), 0, "");
        try {
            b.append("\nAll Java thread stacks (best effort):\n");
            for (Map.Entry<Thread,StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
                if (b.length() >= 175000) break;
                Thread t = entry.getKey();
                b.append("Thread #").append(t.getId()).append(' ').append(t.getState()).append('\n');
                for (StackTraceElement frame : entry.getValue()) {
                    if (b.length() >= 175000) break;
                    b.append("  at ").append(frame).append('\n');
                }
            }
        } catch (Throwable ignored) {}
        File dir = app.getFilesDir();
        appendTail(b, new File(dir, "crash_phases_" + Process.myPid() + ".txt"));
        boolean passport = process.endsWith(":passport_verification");
        appendTail(b, new File(dir, "runtime_log_" + (passport ? "passport" : "main") + ".txt"));
        b.append("\nPrivacy: credentials, raw network payloads and arbitrary exception messages excluded.\n");
        write(new File(dir, passport ? "last_uncaught_crash_passport.txt" : "last_uncaught_crash.txt"),
            b.substring(0, Math.min(b.length(), MAX)));
    }

    private static void write(File file, String text) throws IOException {
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream out = atomic.startWrite();
        try {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            atomic.finishWrite(out);
        } catch (IOException | RuntimeException e) { atomic.failWrite(out); throw e; }
    }
}
