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
 * Keeps the last crashes in a small file on the phone so you can copy them into a bug report.
 * Nothing is uploaded: you choose what to share from Settings → About.
 */
final class CrashLog {
    private static final String FILE = "crash_log.txt";
    private static final int MAX_BYTES = 48 * 1024;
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

    static String read(Context c) {
        File f = new File(c.getFilesDir(), FILE);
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

    static void clear(Context c) { new File(c.getFilesDir(), FILE).delete(); }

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

    /** What to paste into a bug report: app, phone and recent crashes. No typed text. */
    static String report(Context c) {
        StringBuilder b = new StringBuilder();
        b.append("KotoKey ").append(version(c)).append('\n')
                .append("Phone: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" · Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
                .append("Smart mode: ").append(Smart.describe(Smart.status())).append('\n')
                .append("Last Smart mode error: ").append(Smart.lastError(c).isEmpty() ? "none" : Smart.lastError(c)).append('\n')
                .append("Language: ").append(Locale.getDefault().toLanguageTag()).append("\n\n");
        String log = read(c);
        if (log.isEmpty()) b.append("No crashes recorded.\n");
        else {
            if (log.length() > 12000) log = "…" + log.substring(log.length() - 12000);
            b.append("Recent crashes:\n").append(log);
        }
        return b.toString();
    }

    private CrashLog() {}
}
