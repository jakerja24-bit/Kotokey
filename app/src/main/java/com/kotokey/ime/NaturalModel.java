package com.kotokey.ime;

import android.app.DownloadManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The optional "natural translation" model: a small open language model that runs fully offline
 * through LiteRT-LM (see {@link LocalLlm}). It is a one-time download from Hugging Face, kept in
 * KotoKey's own storage, and used automatically for English ↔ Japanese once installed.
 *
 * <p>When it is not installed, or it fails, the keyboard keeps the ML Kit translation with the
 * rule-based clean-up, so nothing gets worse.
 */
public final class NaturalModel {
    // Apache-2.0, no sign-in needed. Picked from the evaluation in docs/TRANSLATION_ENGINE.md.
    static final String NAME = "Qwen2.5 1.5B Instruct (LiteRT)";
    static final String FILE = "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm";
    static final String URL = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct/resolve/"
            + "19edb84c69a0212f29a6ef17ba0d6f278b6a1614/" + FILE + "?download=true";
    static final long SIZE = 1_597_931_520L;
    static final int MIN_RAM_GB = 6;

    private static final String PREFS = "natural_model";

    private NaturalModel() {}

    static File file(Context c) {
        File dir = c.getExternalFilesDir("models");
        if (dir == null) dir = new File(c.getFilesDir(), "models");
        return new File(dir, FILE);
    }

    static boolean installed(Context c) {
        File f = file(c);
        return f.isFile() && f.length() == SIZE;
    }

    static boolean enabled(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("enabled", true);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("enabled", on).apply();
    }

    /** The LiteRT-LM runtime needs Android 12+ and a 64-bit phone. */
    static boolean supported() {
        if (android.os.Build.VERSION.SDK_INT < 31) return false;
        String abi = android.os.Build.SUPPORTED_ABIS.length > 0 ? android.os.Build.SUPPORTED_ABIS[0] : "";
        return abi.equals("arm64-v8a") || abi.equals("x86_64");
    }

    static boolean ready(Context c) { return supported() && enabled(c) && installed(c); }

    /** Total RAM in GB, rounded; phones under {@link #MIN_RAM_GB} get a warning before download. */
    static int ramGb(Context c) {
        android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        if (am == null) return 0;
        am.getMemoryInfo(mi);
        return (int) Math.round(mi.totalMem / 1e9);
    }

    // ----- Download ---------------------------------------------------------------------------

    static void download(Context c) {
        File f = file(c);
        File parent = f.getParentFile();
        if (parent != null) parent.mkdirs();
        if (f.exists() && f.length() != SIZE) f.delete();
        DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request r = new DownloadManager.Request(Uri.parse(URL))
                .setTitle("KotoKey natural translation model")
                .setDescription(NAME + " · " + (SIZE / 1_000_000) + " MB")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationUri(Uri.fromFile(f))
                .setAllowedOverMetered(true);
        long id = dm.enqueue(r);
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong("download", id).apply();
    }

    /** [bytesSoFar, total, status] of the running download, or null when there is none. */
    static long[] progress(Context c) {
        long id = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong("download", -1);
        if (id < 0) return null;
        DownloadManager dm = (DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE);
        try (Cursor cur = dm.query(new DownloadManager.Query().setFilterById(id))) {
            if (cur == null || !cur.moveToFirst()) return null;
            long done = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
            long total = cur.getLong(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
            int status = cur.getInt(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            return new long[] {done, total > 0 ? total : SIZE, status};
        }
    }

    static void cancel(Context c) {
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long id = p.getLong("download", -1);
        if (id >= 0) ((DownloadManager) c.getSystemService(Context.DOWNLOAD_SERVICE)).remove(id);
        p.edit().remove("download").apply();
    }

    static void delete(Context c) {
        cancel(c);
        file(c).delete();
    }

    static String describe(Context c) {
        if (installed(c)) return enabled(c) ? "Installed · on" : "Installed · off";
        long[] p = progress(c);
        if (p != null && p[2] != DownloadManager.STATUS_SUCCESSFUL && p[2] != DownloadManager.STATUS_FAILED)
            return "Downloading " + (p[0] * 100 / Math.max(1, p[1])) + "%";
        if (p != null && p[2] == DownloadManager.STATUS_FAILED) return "Download failed · tap to retry";
        return "Not installed · " + (SIZE / 1_000_000) + " MB";
    }

    // ----- Talking to the model process -------------------------------------------------------

    interface Result { void done(String text, String error, String info); }

    /** Keyboard-side connection to {@link LlmService}. Callbacks arrive on the main thread. */
    static final class Client {
        private final Context context;
        private Messenger service;
        private boolean binding;
        private long nextId = 1;
        private final Map<Long, Result> waiting = new LinkedHashMap<>();
        private Runnable whenConnected;

        private final Messenger replies = new Messenger(new Handler(Looper.getMainLooper(), msg -> {
            if (msg.what != LlmService.MSG_RESULT) return false;
            Bundle b = msg.getData();
            long id = b.getLong("id");
            // Requests replaced by a newer one never get an answer; forget them.
            Result r = waiting.remove(id);
            waiting.keySet().removeIf(k -> k < id);
            if (r != null) {
                String info = b.getString("backend", "") + " · " + (b.getLong("ms") / 100) / 10.0 + " s";
                r.done(b.getString("text"), b.getString("error"), info);
            }
            return true;
        }));

        private final ServiceConnection connection = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder binder) {
                service = new Messenger(binder);
                binding = false;
                Runnable r = whenConnected; whenConnected = null;
                if (r != null) r.run();
            }
            @Override public void onServiceDisconnected(ComponentName name) {
                service = null;
                for (Result r : waiting.values()) r.done(null, "The model stopped (probably not enough memory)", "");
                waiting.clear();
            }
        };

        Client(Context context) { this.context = context.getApplicationContext(); }

        /** Ask for a translation. Older unanswered requests are dropped in favour of this one. */
        void generate(String prompt, Result result) {
            if (service == null) {
                whenConnected = () -> generate(prompt, result);
                if (!binding) {
                    binding = context.bindService(new Intent(context, LlmService.class), connection, Context.BIND_AUTO_CREATE);
                    if (!binding) { whenConnected = null; result.done(null, "Could not start the model", ""); }
                }
                return;
            }
            long id = nextId++;
            waiting.put(id, result);
            Message m = Message.obtain(null, LlmService.MSG_GENERATE);
            Bundle b = new Bundle();
            b.putLong("id", id);
            b.putString("prompt", prompt);
            b.putString("path", file(context).getAbsolutePath());
            m.setData(b);
            m.replyTo = replies;
            try { service.send(m); } catch (RemoteException e) { waiting.remove(id); result.done(null, "The model stopped", ""); }
        }

        void close() {
            if (service != null || binding) {
                try { context.unbindService(connection); } catch (IllegalArgumentException ignored) {}
            }
            service = null; binding = false; waiting.clear(); whenConnected = null;
        }
    }
}
