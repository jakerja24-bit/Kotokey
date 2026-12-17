package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;

/** On-device word frequency, bigram prediction and correction rejection history. */
final class AdaptiveLearning {
    private static final String STORE = "adaptive_learning_v1";
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(STORE, Context.MODE_PRIVATE); }
    private static String norm(String s) { return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z']", ""); }
    static void observe(Context c, String previous, String word) {
        String w = norm(word), p = norm(previous);
        if (w.length() < 2 || w.length() > 32) return;
        SharedPreferences s = prefs(c);
        SharedPreferences.Editor e = s.edit();
        e.putInt("w:" + w, Math.min(100000, s.getInt("w:" + w, 0) + 1));
        if (!p.isEmpty()) {
            String k = "b:" + p + ":" + w;
            e.putInt(k, Math.min(100000, s.getInt(k, 0) + 1));
        }
        e.apply();
    }
    static void reject(Context c, String original, String replacement) {
        String a = norm(original), b = norm(replacement);
        if (a.isEmpty() || b.isEmpty()) return;
        prefs(c).edit().putBoolean("r:" + a + ":" + b, true).apply();
        WordSuggestions.learn(c, original);
    }
    static boolean rejected(Context c, String original, String replacement) {
        return prefs(c).getBoolean("r:" + norm(original) + ":" + norm(replacement), false);
    }
    static List<String> predict(Context c, String previous, String prefix, int limit) {
        String prev = norm(previous), pre = norm(prefix);
        List<Map.Entry<String, Integer>> candidates = new ArrayList<>();
        for (Map.Entry<String, ?> entry : prefs(c).getAll().entrySet()) {
            String k = entry.getKey();
            if (!(entry.getValue() instanceof Integer)) continue;
            String word = null;
            int score = (Integer) entry.getValue();
            if (!prev.isEmpty() && k.startsWith("b:" + prev + ":")) {
                word = k.substring(("b:" + prev + ":").length()); score *= 8;
            } else if (k.startsWith("w:")) word = k.substring(2);
            if (word != null && word.startsWith(pre) && !word.equals(pre))
                candidates.add(new AbstractMap.SimpleEntry<>(word, score));
        }
        Map<String, Integer> best = new HashMap<>();
        for (Map.Entry<String,Integer> e : candidates)
            best.put(e.getKey(), Math.max(best.getOrDefault(e.getKey(), 0), e.getValue()));
        List<String> out = new ArrayList<>(best.keySet());
        out.sort((a,b) -> Integer.compare(best.get(b), best.get(a)));
        return out.subList(0, Math.min(limit, out.size()));
    }
    /** Personal frequency of a word, and how often it followed {@code previous}. */
    static Map<String, Double> glideBoosts(Context c, String previous) {
        String prev = norm(previous);
        Map<String, Double> boosts = new HashMap<>();
        for (Map.Entry<String, ?> entry : prefs(c).getAll().entrySet()) {
            if (!(entry.getValue() instanceof Integer)) continue;
            String k = entry.getKey();
            int count = (Integer) entry.getValue();
            String word = null; double boost = 0;
            if (k.startsWith("w:")) { word = k.substring(2); boost = 0.45 * Math.log(1 + count); }
            else if (!prev.isEmpty() && k.startsWith("b:" + prev + ":")) {
                word = k.substring(("b:" + prev + ":").length()); boost = 0.9 * Math.log(1 + count);
            }
            if (word != null) boosts.put(word, boosts.getOrDefault(word, 0.0) + boost);
        }
        return boosts;
    }

    /** Stop predicting a word the user removed from the suggestion strip. */
    static void forget(Context c, String word) {
        String w = norm(word);
        if (w.isEmpty()) return;
        SharedPreferences s = prefs(c);
        SharedPreferences.Editor e = s.edit();
        for (String k : s.getAll().keySet())
            if (k.equals("w:" + w) || (k.startsWith("b:") && k.endsWith(":" + w))) e.remove(k);
        e.apply();
    }

    static void clear(Context c) { prefs(c).edit().clear().apply(); }
    private AdaptiveLearning() {}
}
