package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Backup and restore to a file you choose (Drive, Downloads…): flashcards, study stats, learned
 * words and conversions, your personal dictionary and settings. Downloads (translation models,
 * dictionary packs) and clipboard history are left out: they are re-downloaded or private.
 */
final class Backup {
    static final int FORMAT = 1;
    /** Preference files that are not copied. */
    private static final Set<String> SKIP = new HashSet<>(Arrays.asList(
            TranslationModels.PREFS, "dictionary_packs", "update_check", "clipboard_history_v1"));
    private static final List<String> FILES = Arrays.asList("study_cards.tsv");

    static String suggestedName() {
        return "kotokey-backup-" + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".json";
    }

    static void export(Context c, OutputStream out) throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "KotoKey");
        root.put("format", FORMAT);
        root.put("version", CrashLog.version(c));
        JSONObject prefs = new JSONObject();
        for (String name : prefNames(c)) {
            JSONObject values = new JSONObject();
            for (Map.Entry<String, ?> e : c.getSharedPreferences(name, Context.MODE_PRIVATE).getAll().entrySet()) {
                Object v = e.getValue();
                JSONArray typed = new JSONArray();
                if (v instanceof Boolean) typed.put("b").put(v);
                else if (v instanceof Integer) typed.put("i").put(v);
                else if (v instanceof Long) typed.put("l").put(v);
                else if (v instanceof Float) typed.put("f").put(String.valueOf(v));
                else if (v instanceof String) typed.put("s").put(v);
                else if (v instanceof Set) {
                    JSONArray items = new JSONArray();
                    for (Object o : (Set<?>) v) items.put(String.valueOf(o));
                    typed.put("set").put(items);
                } else continue;
                values.put(e.getKey(), typed);
            }
            prefs.put(name, values);
        }
        root.put("prefs", prefs);
        JSONObject files = new JSONObject();
        for (String f : FILES) {
            File file = new File(c.getFilesDir(), f);
            if (file.exists()) files.put(f, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        }
        root.put("files", files);
        out.write(root.toString(1).getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /** Replace this phone's data with the backup. Returns a short summary. */
    static String restore(Context c, InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[16384];
        for (int n; (n = in.read(chunk)) > 0; ) {
            buf.write(chunk, 0, n);
            if (buf.size() > 40 * 1024 * 1024) throw new IllegalArgumentException("File is too large to be a KotoKey backup");
        }
        JSONObject root = new JSONObject(buf.toString(StandardCharsets.UTF_8.name()));
        if (!"KotoKey".equals(root.optString("app"))) throw new IllegalArgumentException("Not a KotoKey backup file");
        if (root.optInt("format") > FORMAT) throw new IllegalArgumentException("This backup is from a newer KotoKey; update first");
        int prefCount = 0;
        JSONObject prefs = root.optJSONObject("prefs");
        if (prefs != null) {
            Iterator<String> names = prefs.keys();
            while (names.hasNext()) {
                String name = names.next();
                if (SKIP.contains(name) || !name.matches("[A-Za-z0-9_.-]+")) continue;
                JSONObject values = prefs.getJSONObject(name);
                SharedPreferences.Editor e = c.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear();
                Iterator<String> keys = values.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    JSONArray typed = values.optJSONArray(key);
                    if (typed == null || typed.length() < 2) continue;
                    switch (typed.getString(0)) {
                        case "b": e.putBoolean(key, typed.getBoolean(1)); break;
                        case "i": e.putInt(key, typed.getInt(1)); break;
                        case "l": e.putLong(key, typed.getLong(1)); break;
                        case "f": e.putFloat(key, Float.parseFloat(typed.getString(1))); break;
                        case "s": e.putString(key, typed.getString(1)); break;
                        case "set": {
                            JSONArray items = typed.getJSONArray(1);
                            Set<String> set = new HashSet<>();
                            for (int i = 0; i < items.length(); i++) set.add(items.getString(i));
                            e.putStringSet(key, set);
                            break;
                        }
                        default: continue;
                    }
                    prefCount++;
                }
                e.commit();
            }
        }
        JSONObject files = root.optJSONObject("files");
        int cards = 0;
        if (files != null) for (String f : FILES) {
            if (!files.has(f)) continue;
            String text = files.getString(f);
            try (FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), f))) {
                out.write(text.getBytes(StandardCharsets.UTF_8));
            }
            if (f.equals("study_cards.tsv")) for (String line : text.split("\n")) if (!line.trim().isEmpty()) cards++;
        }
        StudyStore.reload(c);
        return "Restored " + cards + " flashcards and " + prefCount + " settings and learned words.";
    }

    private static List<String> prefNames(Context c) {
        List<String> out = new java.util.ArrayList<>();
        File dir = new File(c.getApplicationInfo().dataDir, "shared_prefs");
        File[] files = dir.listFiles();
        if (files == null) return out;
        for (File f : files) {
            String n = f.getName();
            if (!n.endsWith(".xml")) continue;
            n = n.substring(0, n.length() - 4);
            if (!SKIP.contains(n)) out.add(n);
        }
        java.util.Collections.sort(out);
        return out;
    }

    private Backup() {}
}
