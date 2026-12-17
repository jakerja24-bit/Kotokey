package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Looks for a newer KotoKey build on the project's GitHub Releases page (public, no account).
 * Release tags are "build-<versionCode>", so comparing numbers is enough.
 */
final class UpdateCheck {
    static final String RELEASES = "https://github.com/jakerja24-bit/Kotokey/releases/latest";
    static final String DOWNLOAD = "https://github.com/jakerja24-bit/Kotokey/releases/latest/download/KotoKey.apk";
    private static final String API = "https://api.github.com/repos/jakerja24-bit/Kotokey/releases/latest";
    private static final String PREFS = "update_check";

    interface Result { void onResult(boolean newer, String name, String url, String error); }

    static boolean autoEnabled(Context c) { return prefs(c).getBoolean("auto", true); }
    static void setAuto(Context c, boolean on) { prefs(c).edit().putBoolean("auto", on).apply(); }

    /** At most once a day, and only when switched on. */
    static void checkIfDue(Context c, Result result) {
        SharedPreferences p = prefs(c);
        long now = System.currentTimeMillis();
        if (!autoEnabled(c) || now - p.getLong("last", 0) < 20L * 3600 * 1000) {
            String name = p.getString("newer_name", "");
            if (!name.isEmpty() && p.getLong("newer_code", 0) > CrashLog.versionCode(c))
                result.onResult(true, name, p.getString("newer_url", DOWNLOAD), null);
            return;
        }
        check(c, result);
    }

    static void check(Context context, Result result) {
        Context app = context.getApplicationContext();
        Handler main = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            try {
                HttpURLConnection http = (HttpURLConnection) new URL(API).openConnection();
                http.setConnectTimeout(8000);
                http.setReadTimeout(8000);
                http.setRequestProperty("Accept", "application/vnd.github+json");
                http.setRequestProperty("User-Agent", "KotoKey-update-check");
                int code = http.getResponseCode();
                if (code == 404) { main.post(() -> result.onResult(false, "", RELEASES, "No releases published yet")); return; }
                if (code != 200) { main.post(() -> result.onResult(false, "", RELEASES, "GitHub answered " + code)); return; }
                JSONObject json = new JSONObject(read(http.getInputStream()));
                String tag = json.optString("tag_name", "");
                String name = json.optString("name", tag);
                long build = parseBuild(tag);
                String url = DOWNLOAD;
                JSONArray assets = json.optJSONArray("assets");
                if (assets != null) for (int i = 0; i < assets.length(); i++) {
                    String u = assets.getJSONObject(i).optString("browser_download_url", "");
                    if (u.endsWith(".apk")) { url = u; break; }
                }
                boolean newer = build > CrashLog.versionCode(app);
                prefs(app).edit().putLong("last", System.currentTimeMillis())
                        .putString("newer_name", newer ? name : "").putLong("newer_code", newer ? build : 0)
                        .putString("newer_url", url).apply();
                final String link = url;
                main.post(() -> result.onResult(newer, name, link, null));
            } catch (Exception e) {
                main.post(() -> result.onResult(false, "", RELEASES, "Couldn't reach GitHub"));
            }
        }, "kotokey-update").start();
    }

    static long parseBuild(String tag) {
        int dash = tag.lastIndexOf('-');
        try { return Long.parseLong(tag.substring(dash + 1)); } catch (Exception e) { return 0; }
    }

    private static String read(InputStream in) throws Exception {
        try (InputStream s = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = s.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private UpdateCheck() {}
}
