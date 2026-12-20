package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds the loaded Japanese dictionaries for the keyboard and the learning screens.
 * The bundled core loads in the background the first time it's needed (well under a second);
 * conversion falls back to kana until it's ready.
 */
final class JapaneseEngine {
    private static volatile JapaneseDictionary dictionary;
    private static volatile KanjiDictionary kanji;
    private static volatile boolean loading;
    private static final Object LOCK = new Object();

    private static final String CHOICES = "ja_choices_v1";
    private static final String SEEN = "ja_seen_v1";

    /** Start loading if needed; never blocks. */
    static void warmUp(Context context) {
        if (dictionary != null || loading) return;
        Context app = context.getApplicationContext();
        loading = true;
        new Thread(() -> {
            try { load(app); } finally { loading = false; }
        }, "ja-dictionary").start();
    }

    static JapaneseDictionary dictionaryIfReady() { return dictionary; }
    static KanjiDictionary kanjiIfReady() { return kanji; }

    /** Load now if needed (call off the main thread, or from the learning screens). */
    static JapaneseDictionary dictionary(Context context) {
        if (dictionary == null) load(context.getApplicationContext());
        return dictionary;
    }

    static KanjiDictionary kanji(Context context) {
        if (kanji == null) load(context.getApplicationContext());
        return kanji;
    }

    private static void load(Context app) {
        synchronized (LOCK) {
            if (dictionary != null) return;
            try (InputStream in = app.getAssets().open("ja_core.tsv")) {
                JapaneseDictionary d = JapaneseDictionary.load(in, "core");
                d.setChoices(readChoices(app));
                for (JapaneseDictionary.Source s : DictionaryPacks.sources(app)) d.addSource(s);
                kanji = loadKanji(app);
                dictionary = d;
            } catch (Exception e) {
                // Leave dictionary null: the keyboard keeps working with plain kana input.
            }
        }
    }

    private static KanjiDictionary loadKanji(Context app) {
        File full = DictionaryPacks.kanjiFile(app);
        try (InputStream in = full.exists() ? new FileInputStream(full) : app.getAssets().open("kanji_core.tsv")) {
            return KanjiDictionary.load(in);
        } catch (Exception e) {
            return new KanjiDictionary();
        }
    }

    /** Re-read the installed packs (after an install or removal). */
    static void attachPacks(Context app) {
        JapaneseDictionary d = dictionary;
        if (d != null) {
            d.clearSources();
            for (JapaneseDictionary.Source s : DictionaryPacks.sources(app)) d.addSource(s);
        }
        kanji = loadKanji(app);
    }

    // ----- Your conversion choices ------------------------------------------------------------

    private static Map<String, Integer> readChoices(Context c) {
        Map<String, Integer> out = new HashMap<>();
        for (Map.Entry<String, ?> e : c.getSharedPreferences(CHOICES, Context.MODE_PRIVATE).getAll().entrySet())
            if (e.getValue() instanceof Integer) out.put(e.getKey(), (Integer) e.getValue());
        return out;
    }

    /** Remember a chosen conversion so it comes first next time. */
    static void learnChoice(Context c, String reading, String surface) {
        if (!TypingPrivacy.mayLearn()) return;
        JapaneseDictionary d = dictionary;
        if (d == null || reading.isEmpty() || surface.isEmpty() || reading.equals(surface)) return;
        d.learn(reading, surface);
        SharedPreferences p = c.getSharedPreferences(CHOICES, Context.MODE_PRIVATE);
        String key = reading + "\t" + surface;
        p.edit().putInt(key, p.getInt(key, 0) + 1).apply();
    }

    static void clearChoices(Context c) {
        c.getSharedPreferences(CHOICES, Context.MODE_PRIVATE).edit().clear().apply();
        JapaneseDictionary d = dictionary;
        if (d != null) d.setChoices(new HashMap<>());
    }

    // ----- Words you've used (learning from your conversations) ------------------------------

    static final class SeenWord {
        final String surface, reading, gloss;
        final int count;
        /** Epoch day it was last typed (0 for words saved before v0.9). */
        final long lastDay;
        SeenWord(String surface, String reading, String gloss, int count, long lastDay) {
            this.surface = surface; this.reading = reading; this.gloss = gloss; this.count = count; this.lastDay = lastDay;
        }
    }

    /** Record a Japanese word you typed (only dictionary words, never private fields). */
    static void recordUse(Context c, String surface, String reading, String gloss) {
        if (!TypingPrivacy.mayLearn()) return;
        if (surface.isEmpty() || reading.isEmpty() || gloss == null || gloss.isEmpty()) return;
        SharedPreferences p = c.getSharedPreferences(SEEN, Context.MODE_PRIVATE);
        String old = p.getString(surface, null);
        int count = 1;
        if (old != null) {
            String[] parts = old.split("\t", 3);
            try { count = Integer.parseInt(parts[0]) + 1; } catch (NumberFormatException ignored) {}
        }
        // Gloss last: older entries had three fields, so the day goes in front of it.
        p.edit().putString(surface, count + "\t" + reading + "\t@" + StudyStore.today() + "\t" + gloss).apply();
    }

    static List<SeenWord> seenWords(Context c) {
        List<SeenWord> out = new ArrayList<>();
        for (Map.Entry<String, ?> e : c.getSharedPreferences(SEEN, Context.MODE_PRIVATE).getAll().entrySet()) {
            String[] parts = String.valueOf(e.getValue()).split("\t", 3);
            if (parts.length < 3) continue;
            int n;
            try { n = Integer.parseInt(parts[0]); } catch (NumberFormatException ex) { continue; }
            String gloss = parts[2];
            long day = 0;
            if (gloss.startsWith("@")) {
                int tab = gloss.indexOf('\t');
                if (tab > 0) {
                    try { day = Long.parseLong(gloss.substring(1, tab)); } catch (NumberFormatException ignored) {}
                    gloss = gloss.substring(tab + 1);
                }
            }
            out.add(new SeenWord(e.getKey(), parts[1], gloss, n, day));
        }
        out.sort((a, b) -> b.count - a.count);
        return out;
    }

    /** Words you typed in the last {@code days} days, most recent first. */
    static List<SeenWord> recentWords(Context c, int days) {
        long since = StudyStore.today() - days + 1;
        List<SeenWord> out = new ArrayList<>();
        for (SeenWord w : seenWords(c)) if (w.lastDay >= since) out.add(w);
        out.sort((a, b) -> a.lastDay != b.lastDay ? Long.compare(b.lastDay, a.lastDay) : b.count - a.count);
        return out;
    }

    static void forgetSeen(Context c, String surface) {
        c.getSharedPreferences(SEEN, Context.MODE_PRIVATE).edit().remove(surface).apply();
    }

    static void clearSeen(Context c) {
        c.getSharedPreferences(SEEN, Context.MODE_PRIVATE).edit().clear().apply();
    }

    private JapaneseEngine() {}
}
