package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/**
 * Recently copied text for the keyboard's clipboard panel. Pinned items stay until unpinned;
 * unpinned ones are kept for a day (most recent 30). Stored only on this phone.
 */
final class ClipboardHistory {
    static final class Item {
        final String text;
        final boolean pinned;
        final long time;
        Item(String text, boolean pinned, long time) { this.text = text; this.pinned = pinned; this.time = time; }
    }

    private static final String PREFS = "clipboard_history_v1";
    private static final int MAX_UNPINNED = 30;
    private static final long KEEP_MS = 24L * 60 * 60 * 1000;
    private static final int MAX_LENGTH = 5000;
    private static final String SEP = "\u001e";
    private static final String FIELD = "\u001f";

    static List<Item> items(Context c) {
        String raw = prefs(c).getString("items", "");
        List<Item> out = new ArrayList<>();
        if (raw.isEmpty()) return out;
        long now = System.currentTimeMillis();
        for (String rec : raw.split(SEP)) {
            String[] f = rec.split(FIELD, 3);
            if (f.length < 3) continue;
            long t;
            try { t = Long.parseLong(f[1]); } catch (NumberFormatException e) { continue; }
            boolean pinned = f[0].equals("1");
            if (!pinned && now - t > KEEP_MS) continue;
            out.add(new Item(f[2], pinned, t));
        }
        return out;
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private static void save(Context c, List<Item> items) {
        StringBuilder b = new StringBuilder();
        int unpinned = 0;
        for (Item i : items) {
            if (!i.pinned && ++unpinned > MAX_UNPINNED) continue;
            if (b.length() > 0) b.append(SEP);
            b.append(i.pinned ? "1" : "0").append(FIELD).append(i.time).append(FIELD).append(i.text);
        }
        prefs(c).edit().putString("items", b.toString()).apply();
    }

    static void add(Context c, String text) {
        if (!TypingPrivacy.mayLearn()) return;
        if (text == null) return;
        text = text.replace(SEP, " ").replace(FIELD, " ");
        if (text.trim().isEmpty()) return;
        if (text.length() > MAX_LENGTH) text = text.substring(0, MAX_LENGTH);
        List<Item> items = items(c);
        boolean pinned = false;
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).text.equals(text)) { pinned = items.get(i).pinned; items.remove(i); }
        }
        items.add(0, new Item(text, pinned, System.currentTimeMillis()));
        save(c, items);
    }

    static void togglePin(Context c, String text) {
        List<Item> items = items(c);
        for (int i = 0; i < items.size(); i++) {
            Item it = items.get(i);
            if (it.text.equals(text)) items.set(i, new Item(it.text, !it.pinned, it.time));
        }
        save(c, items);
    }

    static void remove(Context c, String text) {
        List<Item> items = items(c);
        items.removeIf(i -> i.text.equals(text));
        save(c, items);
    }

    /** Clear everything except pinned items. */
    static void clearUnpinned(Context c) {
        List<Item> items = items(c);
        items.removeIf(i -> !i.pinned);
        save(c, items);
    }

    static void clearAll(Context c) { prefs(c).edit().clear().apply(); }

    private ClipboardHistory() {}
}
