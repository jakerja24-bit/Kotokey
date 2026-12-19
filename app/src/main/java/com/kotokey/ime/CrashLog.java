package com.kotokey.ime;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Keeps the last crashes, and a short log of other problems (model errors, slow keys, freezes),
 * in small files on the phone so you can copy them into a bug report. Nothing is uploaded and
 * nothing you type is written: you choose what to share from Settings → About.
 */
final class CrashLog {
    private static final String FILE = "crash_log.txt";
    private static final int MAX_BYTES = 48 * 1024;
    private static final String EVENTS = "events_log.txt";
    private static final int MAX_EVENT_BYTES = 24 * 1024;
    private static volatile boolean installed;

    static synchronized void install(Context context) {
        if (installed) return;
        installed = true;
        final Context app = context.getApplicationContext();
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            try { record(app, thread.getName(), error); } catch (Throwable ignored) {}
            if (previous != null) previous.uncaughtException(thread, error);
        });
    }

    /** Also used for errors KotoKey catches but that you may want to report. */
    static void record(Context app, String where, Throwable error) {
        StringWriter trace = new StringWriter();
        error.printStackTrace(new PrintWriter(trace));
        String entry = "=== " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                + " · " + version(app) + " · " + where + "\n" + trace + "\n";
        File f = new File(app.getFilesDir(), FILE);
        String old = read(app);
        String all = old + entry;
        if (all.length() > MAX_BYTES) all = all.substring(all.length() - MAX_BYTES);
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(all.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
    }

    /**
     * A problem that isn't a crash: "natural", "error: out of memory". Never pass typed text.
     * Safe from any thread; repeats of the same message within a minute are counted, not written.
     */
    static void event(Context context, String what, String message) {
        if (context == null) return;
        Context app = context.getApplicationContext() != null ? context.getApplicationContext() : context;
        String line = what + ": " + message;
        synchronized (CrashLog.class) {
            long now = System.currentTimeMillis();
            if (line.equals(lastEvent) && now - lastEventTime < 60_000) { repeats++; return; }
            String extra = repeats > 0 ? "  (previous line repeated " + repeats + "×)\n" : "";
            lastEvent = line;
            lastEventTime = now;
            repeats = 0;
            String entry = extra + new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(new Date(now))
                    + " " + line.replace('\n', ' ') + "\n";
            String all = readFile(app, EVENTS) + entry;
            if (all.length() > MAX_EVENT_BYTES) {
                all = all.substring(all.length() - MAX_EVENT_BYTES);
                all = all.substring(all.indexOf('\n') + 1);
            }
            try (FileOutputStream out = new FileOutputStream(new File(app.getFilesDir(), EVENTS))) {
                out.write(all.getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
        }
    }

    private static String lastEvent = "";
    private static long lastEventTime;
    private static int repeats;

    /** A current fact for the report, such as how long the last natural translation took. */
    static void setStatus(Context c, String name, String value) {
        if (c == null) return;
        c.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).edit().putString(name, value).apply();
    }

    static String events(Context c) { return readFile(c, EVENTS); }

    static int eventCount(Context c) {
        String log = events(c);
        int n = 0;
        for (String line : log.split("\n")) if (!line.isEmpty() && !line.startsWith("  ")) n++;
        return n;
    }

    static String read(Context c) { return readFile(c, FILE); }

    private static String readFile(Context c, String name) {
        File f = new File(c.getFilesDir(), name);
        if (!f.exists()) return "";
        try { return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); }
        catch (Exception e) { return ""; }
    }

    static int count(Context c) {
        String log = read(c);
        int n = 0;
        for (int i = log.indexOf("=== "); i >= 0; i = log.indexOf("\n=== ", i + 1)) n++;
        return n;
    }

    static void clear(Context c) {
        new File(c.getFilesDir(), FILE).delete();
        new File(c.getFilesDir(), EVENTS).delete();
    }

    static String version(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            long code = Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
            return p.versionName + " (" + code + ")";
        } catch (Exception e) {
            return "unknown";
        }
    }

    static long versionCode(Context c) {
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
        } catch (Exception e) {
            return 0;
        }
    }

    /** What to paste into a bug report: app, phone, models, recent problems and crashes. No typed text. */
    static String report(Context c) {
        StringBuilder b = new StringBuilder();
        b.append("KotoKey ").append(version(c)).append('\n')
                .append("Phone: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                .append("CPU: ").append(Build.SUPPORTED_ABIS.length > 0 ? Build.SUPPORTED_ABIS[0] : "?")
                .append(" · RAM: ").append(memory(c)).append('\n')
                .append("Free storage: ").append(new File(c.getFilesDir().getAbsolutePath()).getUsableSpace() / 1_000_000).append(" MB\n")
                .append("Smart mode: ").append(Smart.describe(Smart.status())).append('\n')
                .append("Natural model: ").append(NaturalModel.supported() ? NaturalModel.describe(c) : "not supported on this phone").append('\n')
                .append(statuses(c))
                .append("Last Smart mode error: ").append(Smart.lastError(c).isEmpty() ? "none" : Smart.lastError(c)).append('\n')
                .append("Language: ").append(Locale.getDefault().toLanguageTag()).append("\n\n");
        String events = events(c);
        if (events.isEmpty()) b.append("No problems recorded.\n\n");
        else {
            if (events.length() > 8000) events = "…" + events.substring(events.length() - 8000);
            b.append("Recent problems:\n").append(events).append('\n');
        }
        String log = read(c);
        if (log.isEmpty()) b.append("No crashes recorded.\n");
        else {
            if (log.length() > 12000) log = "…" + log.substring(log.length() - 12000);
            b.append("Recent crashes:\n").append(log);
        }
        return b.toString();
    }

    private static String statuses(Context c) {
        StringBuilder b = new StringBuilder();
        java.util.Map<String, ?> all = new java.util.TreeMap<>(c.getSharedPreferences("diagnostics", Context.MODE_PRIVATE).getAll());
        for (java.util.Map.Entry<String, ?> e : all.entrySet()) b.append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        return b.toString();
    }

    private static String memory(Context c) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return String.format(Locale.US, "%.1f GB, %.1f GB free%s", mi.totalMem / 1e9, mi.availMem / 1e9,
                    mi.lowMemory ? " (low)" : "");
        } catch (Exception e) {
            return "?";
        }
    }

    private CrashLog() {}
}
