package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;

/**
 * On-device word frequency, bigram prediction and correction rejection history.
 * Kept in memory (loaded once) so suggestions don't re-read storage on every key press;
 * stored in the same SharedPreferences keys as earlier versions, so learning carries over.
 */
final class AdaptiveLearning {
    private static final String STORE = "adaptive_learning_v1";
    private static final Map<String, Integer> UNIGRAMS = new HashMap<>();
    private static final Map<String, Map<String, Integer>> BIGRAMS = new HashMap<>();
    private static final Set<String> REJECTED = new HashSet<>();
    private static boolean loaded;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(STORE, Context.MODE_PRIVATE); }
    private static String norm(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z']", ""); }

    private static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        for (Map.Entry<String, ?> entry : prefs(c).getAll().entrySet()) {
            String k = entry.getKey();
            Object v = entry.getValue();
            if (k.startsWith("w:") && v instanceof Integer) UNIGRAMS.put(k.substring(2), (Integer) v);
            else if (k.startsWith("b:") && v instanceof Integer) {
                int split = k.indexOf(':', 2);
                if (split < 0) continue;
                BIGRAMS.computeIfAbsent(k.substring(2, split), x -> new HashMap<>()).put(k.substring(split + 1), (Integer) v);
            } else if (k.startsWith("r:") && Boolean.TRUE.equals(v)) REJECTED.add(k.substring(2));
        }
    }

    static synchronized void observe(Context c, String previous, String word) {
        if (!TypingPrivacy.mayLearn()) return;
        load(c);
        String w = norm(word), p = norm(previous);
        if (w.length() < 1 || w.length() > 32) return;
        SharedPreferences.Editor e = prefs(c).edit();
        int count = Math.min(100000, UNIGRAMS.getOrDefault(w, 0) + 1);
        UNIGRAMS.put(w, count);
        e.putInt("w:" + w, count);
        if (!p.isEmpty()) {
            Map<String, Integer> next = BIGRAMS.computeIfAbsent(p, x -> new HashMap<>());
            int b = Math.min(100000, next.getOrDefault(w, 0) + 1);
            next.put(w, b);
            e.putInt("b:" + p + ":" + w, b);
        }
        e.apply();
    }

    static synchronized void reject(Context c, String original, String replacement) {
        load(c);
        String a = norm(original), b = norm(replacement);
        if (a.isEmpty() || b.isEmpty()) return;
        REJECTED.add(a + ":" + b);
        prefs(c).edit().putBoolean("r:" + a + ":" + b, true).apply();
        WordSuggestions.learn(c, original);
    }

    static synchronized boolean rejected(Context c, String original, String replacement) {
        load(c);
        return REJECTED.contains(norm(original) + ":" + norm(replacement));
    }

    /** How many times this word has been typed and kept. */
    static synchronized int count(Context c, String word) {
        load(c);
        return UNIGRAMS.getOrDefault(norm(word), 0);
    }

    /** Score bonus for autocorrect/glide: how often you use the word, and after this previous word. */
    static synchronized double boost(Context c, String previous, String word) {
        load(c);
        String w = norm(word), p = norm(previous);
        double boost = 0;
        Integer uni = UNIGRAMS.get(w);
        if (uni != null) boost += 0.45 * Math.log(1 + uni);
        if (!p.isEmpty()) {
            Map<String, Integer> next = BIGRAMS.get(p);
            Integer bi = next == null ? null : next.get(w);
            if (bi != null) boost += 0.9 * Math.log(1 + bi);
        }
        return boost;
    }

    static Autocorrect.History history(Context c) {
        return (previous, word) -> boost(c, previous, word);
    }

    static synchronized List<String> predict(Context c, String previous, String prefix, int limit) {
        load(c);
        String prev = norm(previous), pre = norm(prefix);
        Map<String, Integer> best = new HashMap<>();
        Map<String, Integer> next = prev.isEmpty() ? null : BIGRAMS.get(prev);
        if (next != null) for (Map.Entry<String, Integer> e : next.entrySet())
            if (e.getKey().startsWith(pre) && !e.getKey().equals(pre)) best.merge(e.getKey(), e.getValue() * 8, Math::max);
        if (best.size() < limit) for (Map.Entry<String, Integer> e : UNIGRAMS.entrySet())
            if (e.getKey().length() > 1 && e.getKey().startsWith(pre) && !e.getKey().equals(pre))
                best.merge(e.getKey(), e.getValue(), Math::max);
        List<String> out = new ArrayList<>(best.keySet());
        out.sort((a, b) -> Integer.compare(best.get(b), best.get(a)));
        return out.subList(0, Math.min(limit, out.size()));
    }

    /** Stop predicting a word the user removed from the suggestion strip. */
    static synchronized void forget(Context c, String word) {
        load(c);
        String w = norm(word);
        if (w.isEmpty()) return;
        UNIGRAMS.remove(w);
        for (Map<String, Integer> next : BIGRAMS.values()) next.remove(w);
        SharedPreferences s = prefs(c);
        SharedPreferences.Editor e = s.edit();
        for (String k : s.getAll().keySet())
            if (k.equals("w:" + w) || (k.startsWith("b:") && k.endsWith(":" + w))) e.remove(k);
        e.apply();
    }

    static synchronized void clear(Context c) {
        UNIGRAMS.clear(); BIGRAMS.clear(); REJECTED.clear();
        prefs(c).edit().clear().apply();
    }
    private AdaptiveLearning() {}
}
