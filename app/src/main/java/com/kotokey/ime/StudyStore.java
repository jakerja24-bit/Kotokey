package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** Your flashcards, review history and level, stored on this phone. */
final class StudyStore {
    private static final String FILE = "study_cards.tsv";
    private static final String STATS = "study_stats_v1";
    private static StudyStore instance;

    private final Context app;
    private final Map<String, Srs.Card> cards = new LinkedHashMap<>();

    static synchronized StudyStore get(Context c) {
        if (instance == null) instance = new StudyStore(c.getApplicationContext());
        return instance;
    }

    /** Read the deck again from disk (after restoring a backup). */
    static synchronized void reload(Context c) { instance = null; get(c); }

    private StudyStore(Context app) {
        this.app = app;
        File f = new File(app.getFilesDir(), FILE);
        if (!f.exists()) return;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                Srs.Card c = Srs.Card.parse(line);
                if (c != null) cards.put(c.key(), c);
            }
        } catch (Exception ignored) {
            // A damaged file starts an empty deck rather than crashing the keyboard.
        }
    }

    static long today() {
        return TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() + java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()));
    }

    synchronized void save() {
        File f = new File(app.getFilesDir(), FILE);
        File tmp = new File(app.getFilesDir(), FILE + ".tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            for (Srs.Card c : cards.values()) w.write(c.serialize() + "\n");
        } catch (Exception e) {
            return;
        }
        tmp.renameTo(f);
    }

    synchronized boolean has(String kind, String front) { return cards.containsKey(kind + ":" + front); }

    /** True when the free plan's card limit is reached (Premium: never). Existing cards always stay. */
    synchronized boolean full() { return !Premium.mayAddCards(app, cards.size()); }

    /** Add a card (no-op if you already have it, or the free plan is full). Returns true if it was new. */
    synchronized boolean add(Srs.Card c) {
        if (cards.containsKey(c.key()) || full()) return false;
        cards.put(c.key(), c);
        save();
        return true;
    }

    synchronized void remove(String key) {
        cards.remove(key);
        save();
    }

    synchronized List<Srs.Card> all() { return new ArrayList<>(cards.values()); }

    synchronized List<Srs.Card> due() {
        long today = today();
        List<Srs.Card> out = new ArrayList<>();
        for (Srs.Card c : cards.values()) if (c.due <= today) out.add(c);
        // Reviews before brand-new cards, oldest due first.
        out.sort((a, b) -> a.isNew() != b.isNew() ? (a.isNew() ? 1 : -1) : Long.compare(a.due, b.due));
        return out;
    }

    synchronized void answer(Srs.Card c, int grade) {
        Srs.review(c, grade, today());
        save();
        recordAnswer(grade != Srs.AGAIN);
    }

    // ----- Stats -------------------------------------------------------------------------------

    private SharedPreferences stats() { return app.getSharedPreferences(STATS, Context.MODE_PRIVATE); }

    void recordAnswer(boolean correct) {
        long d = today();
        SharedPreferences s = stats();
        s.edit().putInt("r:" + d, s.getInt("r:" + d, 0) + 1)
                .putInt("c:" + d, s.getInt("c:" + d, 0) + (correct ? 1 : 0)).apply();
    }

    /** Quiz answers feed the adaptive level (last 20 answers). */
    void recordQuiz(boolean correct) {
        recordAnswer(correct);
        SharedPreferences s = stats();
        String h = s.getString("quiz", "") + (correct ? "1" : "0");
        if (h.length() > 20) h = h.substring(h.length() - 20);
        int answered = h.length(), right = 0;
        for (int i = 0; i < h.length(); i++) if (h.charAt(i) == '1') right++;
        int level = level();
        int next = Srs.adaptLevel(level, answered, right);
        SharedPreferences.Editor e = s.edit().putString("quiz", h);
        if (next != level) e.putInt("level", next).putString("quiz", "");
        e.apply();
    }

    int level() { return stats().getInt("level", 5); }
    void setLevel(int level) { stats().edit().putInt("level", level).putString("quiz", "").apply(); }
    int newPerDay() { return stats().getInt("new_per_day", 10); }
    void setNewPerDay(int n) { stats().edit().putInt("new_per_day", n).apply(); }

    int reviewsOn(long day) { return stats().getInt("r:" + day, 0); }
    int correctOn(long day) { return stats().getInt("c:" + day, 0); }

    int streak() {
        long d = today();
        if (reviewsOn(d) == 0) d--;
        int n = 0;
        while (reviewsOn(d) > 0) { n++; d--; }
        return n;
    }

    /** Accuracy over the last 30 days, or -1 with no answers. */
    int accuracy30() {
        long d = today();
        int r = 0, c = 0;
        for (int i = 0; i < 30; i++) { r += reviewsOn(d - i); c += correctOn(d - i); }
        return r == 0 ? -1 : Math.round(c * 100f / r);
    }

    int totalReviews() {
        int n = 0;
        for (Map.Entry<String, ?> e : stats().getAll().entrySet())
            if (e.getKey().startsWith("r:") && e.getValue() instanceof Integer) n += (Integer) e.getValue();
        return n;
    }

    synchronized int count(String kind, int level, boolean matureOnly) {
        int n = 0;
        for (Srs.Card c : cards.values()) {
            if (kind != null && !c.kind.equals(kind)) continue;
            if (level != 0 && c.level != level) continue;
            if (matureOnly && !c.mature()) continue;
            n++;
        }
        return n;
    }

    // ----- Decks -------------------------------------------------------------------------------

    /** Estimated vocabulary for a level: common words whose kanji are all at that level or easier. */
    static List<Srs.Card> vocabularyDeck(Context c, int level) {
        JapaneseDictionary d = JapaneseEngine.dictionary(c);
        KanjiDictionary k = JapaneseEngine.kanji(c);
        List<JapaneseDictionary.Entry> picked = new ArrayList<>();
        if (d == null || k == null) return new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        d.forEachCore(e -> {
            if (!Kana.hasKanji(e.surface) || e.gloss.isEmpty() || e.cost > 650) return;
            if (e.hasFlag("arch") || e.hasFlag("obs") || e.hasFlag("vulg") || e.hasFlag("derog") || e.hasFlag("rare")) return;
            if (k.wordLevel(e.surface) != level) return;
            if (!seen.add(e.surface)) return;
            picked.add(e);
        });
        picked.sort((a, b) -> Integer.compare(a.cost, b.cost));
        List<Srs.Card> out = new ArrayList<>();
        long today = today();
        for (JapaneseDictionary.Entry e : picked)
            out.add(new Srs.Card("word", e.surface, e.reading, JapaneseExplainer.shortGloss(e.gloss), level, "jlpt", today));
        return out;
    }

    static List<Srs.Card> kanjiDeck(Context c, int level) {
        KanjiDictionary k = JapaneseEngine.kanji(c);
        List<Srs.Card> out = new ArrayList<>();
        if (k == null) return out;
        long today = today();
        for (KanjiDictionary.Kanji kj : k.level(level)) {
            String reading = (kj.on + (kj.on.isEmpty() || kj.kun.isEmpty() ? "" : " · ") + kj.kun);
            out.add(new Srs.Card("kanji", String.valueOf(kj.literal), reading, kj.meanings, level, "jlpt", today));
        }
        return out;
    }

    static final String HIRAGANA = "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをん"
            + "がぎぐげござじずぜぞだぢづでどばびぶべぼぱぴぷぺぽ";

    static List<Srs.Card> kanaDeck(boolean katakana) {
        List<Srs.Card> out = new ArrayList<>();
        long today = today();
        for (int i = 0; i < HIRAGANA.length(); i++) {
            String h = String.valueOf(HIRAGANA.charAt(i));
            String shown = katakana ? Kana.toKatakana(h) : h;
            out.add(new Srs.Card("kana", shown, h, Kana.toRomaji(h), 5, "kana", today));
        }
        return out;
    }

    /** Add up to {@code n} cards from a deck that you don't have yet; returns how many were added. */
    synchronized int introduce(List<Srs.Card> deck, int n) {
        n = Math.min(n, Premium.cardRoom(app, cards.size()));
        int added = 0;
        for (Srs.Card c : deck) {
            if (added >= n) break;
            if (cards.containsKey(c.key())) continue;
            cards.put(c.key(), c);
            added++;
        }
        if (added > 0) save();
        return added;
    }

    synchronized int introducedToday() {
        long today = today();
        int n = 0;
        for (Srs.Card c : cards.values()) if (c.added == today && !"saved".equals(c.source) && !"typed".equals(c.source)) n++;
        return n;
    }

    static <T> List<T> shuffled(List<T> in) {
        List<T> out = new ArrayList<>(in);
        Collections.shuffle(out);
        return out;
    }
}
