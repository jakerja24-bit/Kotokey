package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Next-word suggestions after a Japanese conversion, like Gboard's: what usually follows the word
 * you just picked (私 → は, 食べ → ます…). Starts from grammar defaults and learns the pairs you
 * actually type. Pairs are stored only on the phone and never from private fields.
 */
final class JapanesePredictor {
    private static final String PREFS = "ja_next_v1";
    private static final int KEEP = 8;

    private static final String[] AFTER_NOUN = {"は", "を", "が", "に", "の", "で", "も", "です"};
    private static final String[] AFTER_PARTICLE_TOPIC = {"何", "とても", "今日", "明日", "私"};
    private static final String[] AFTER_MASU = {"。", "か", "よ", "ね"};
    private static final String[] AFTER_DESU = {"。", "か", "ね", "よ"};
    private static final String[] AFTER_PAST = {"。", "よ", "ね", "けど", "から"};
    private static final String[] AFTER_PLAIN_VERB = {"。", "よ", "ね", "と思う", "つもり", "から"};
    private static final String[] AFTER_ADJ = {"です", "。", "ね", "よ", "と思う"};
    private static final String[] AFTER_TE = {"いる", "います", "ください", "も", "から"};
    private static final String[] AFTER_TAI = {"です", "。", "な", "けど"};
    private static final String[] AFTER_PUNCT = {"今日", "私", "ありがとう", "でも", "それ"};

    /** Up to {@code limit} words to offer after {@code prev}, learned pairs first. */
    static List<String> predict(Context c, KanaKanjiConverter.Segment prev, String prevSurface, int limit) {
        List<String> out = new ArrayList<>();
        if (prevSurface == null || prevSurface.isEmpty()) return out;
        for (String w : learned(c, prevSurface)) add(out, w, limit);
        for (String w : defaults(prev, prevSurface)) add(out, w, limit);
        return out;
    }

    static String[] defaults(KanaKanjiConverter.Segment prev, String s) {
        if (s.endsWith("。") || s.endsWith("！") || s.endsWith("？") || s.endsWith("、")) return AFTER_PUNCT;
        if (s.endsWith("ます")) return AFTER_MASU;
        if (s.endsWith("ました") || s.endsWith("でした")) return AFTER_PAST;
        if (s.endsWith("です")) return AFTER_DESU;
        if (s.endsWith("たい")) return AFTER_TAI;
        if (s.endsWith("て") || s.endsWith("で") && prev != null && prev.entry != null && !prev.entry.hasPos("prt")) return AFTER_TE;
        if (s.endsWith("た") || s.endsWith("だ")) return AFTER_PAST;
        JapaneseDictionary.Entry e = prev == null ? null : prev.entry;
        if (e != null) {
            if (e.hasPos("prt")) return s.equals("は") || s.equals("も") ? AFTER_PARTICLE_TOPIC : new String[0];
            if (e.hasPos("adj-i") && "plain".equals(prev.label)) return AFTER_ADJ;
            for (String cls : e.classes()) {
                if (cls.startsWith("v") && "plain".equals(prev.label)) return AFTER_PLAIN_VERB;
                if (cls.startsWith("adj")) return AFTER_ADJ;
            }
            if (e.classes().isEmpty()) return AFTER_NOUN;
        }
        return Kana.hasKanji(s) || Kana.isJapanese(s) && !Kana.allHiragana(s) ? AFTER_NOUN : new String[0];
    }

    /** Remember that {@code next} followed {@code prev}. */
    static void learn(Context c, String prev, String next) {
        if (!TypingPrivacy.mayLearn()) return;
        if (prev == null || next == null || prev.isEmpty() || next.isEmpty() || prev.length() > 24 || next.length() > 24) return;
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Map<String, Integer> counts = parse(p.getString(prev, ""));
        counts.put(next, counts.getOrDefault(next, 0) + 1);
        List<Map.Entry<String, Integer>> sorted = new ArrayList<>(counts.entrySet());
        sorted.sort((a, b) -> b.getValue() - a.getValue());
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(KEEP, sorted.size()); i++) {
            if (b.length() > 0) b.append('\t');
            b.append(sorted.get(i).getKey()).append('\t').append(sorted.get(i).getValue());
        }
        p.edit().putString(prev, b.toString()).apply();
    }

    /** Learn the word pairs inside one conversion (私|は|学生|です). */
    static void learnSegments(Context c, List<KanaKanjiConverter.Segment> segments, String before) {
        if (!TypingPrivacy.mayLearn()) return;
        if (segments == null) return;
        String prev = before;
        for (KanaKanjiConverter.Segment s : segments) {
            if (prev != null) learn(c, prev, s.surface);
            prev = s.surface;
        }
    }

    static List<String> learned(Context c, String prev) {
        List<String> out = new ArrayList<>();
        Map<String, Integer> counts = parse(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(prev, ""));
        // A pair seen once may be a slip; offer it only after the second time.
        for (Map.Entry<String, Integer> e : counts.entrySet()) if (e.getValue() >= 2) out.add(e.getKey());
        return out;
    }

    static void clear(Context c) { c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply(); }

    private static Map<String, Integer> parse(String stored) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (stored == null || stored.isEmpty()) return out;
        String[] parts = stored.split("\t");
        for (int i = 0; i + 1 < parts.length; i += 2) {
            try { out.put(parts[i], Integer.parseInt(parts[i + 1])); } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    private static void add(List<String> out, String w, int limit) {
        if (out.size() < limit && !out.contains(w)) out.add(w);
    }

    private JapanesePredictor() {}
}
