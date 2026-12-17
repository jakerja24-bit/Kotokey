package com.kotokey.ime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Hiragana → kanji/katakana conversion with the offline dictionary.
 * A phrase is split into dictionary words (conjugated verbs and adjectives included) by the
 * cheapest path through a word lattice, then offered with single-word matches, predictions and
 * the kana forms. Everything is on the phone; no network.
 */
public final class KanaKanjiConverter {
    /** Cost of starting another word: favours fewer, longer words. */
    static final int WORD_PENALTY = 160;
    /** A kana character left as it is (no dictionary word covers it). */
    static final int UNKNOWN_CHAR = 1400;
    static final int MAX_WORD = 14;
    static final int BEAM = 4;

    public static final class Segment {
        public final String reading, surface, label;
        public final JapaneseDictionary.Entry entry;   // null for kana left as typed
        Segment(String reading, String surface, String label, JapaneseDictionary.Entry entry) {
            this.reading = reading; this.surface = surface; this.label = label; this.entry = entry;
        }
    }

    public static final class Candidate {
        public final String text;
        public final List<Segment> segments;
        public final String kind;   // "convert", "word", "predict", "kana"
        public final JapaneseDictionary.Entry entry;  // the word, for single-word candidates
        public final String reading;
        Candidate(String text, List<Segment> segments, String kind, JapaneseDictionary.Entry entry, String reading) {
            this.text = text; this.segments = segments; this.kind = kind; this.entry = entry; this.reading = reading;
        }
        @Override public String toString() { return text; }
    }

    private static final class Path {
        final int cost; final Path prev; final Segment seg;
        Path(int cost, Path prev, Segment seg) { this.cost = cost; this.prev = prev; this.seg = seg; }
        String text() { StringBuilder b = new StringBuilder(); for (Path p = this; p != null && p.seg != null; p = p.prev) b.insert(0, p.seg.surface); return b.toString(); }
        List<Segment> segments() {
            List<Segment> out = new ArrayList<>();
            for (Path p = this; p != null && p.seg != null; p = p.prev) out.add(0, p.seg);
            return out;
        }
    }

    /** The best splits of {@code kana} into words, best first. */
    public static List<Candidate> segment(JapaneseDictionary dict, String kana, int limit) {
        int n = kana.length();
        List<List<Path>> best = new ArrayList<>(n + 1);
        for (int i = 0; i <= n; i++) best.add(new ArrayList<>());
        best.get(0).add(new Path(0, null, null));
        Map<String, List<JapaneseDictionary.Match>> memo = new HashMap<>();
        for (int i = 0; i < n; i++) {
            List<Path> here = best.get(i);
            if (here.isEmpty()) continue;
            for (int len = 1; len <= MAX_WORD && i + len <= n; len++) {
                String piece = kana.substring(i, i + len);
                List<JapaneseDictionary.Match> matches = memo.get(piece);
                if (matches == null) { matches = dict.analyze(piece); memo.put(piece, matches); }
                int taken = 0;
                for (JapaneseDictionary.Match m : matches) {
                    if (taken++ >= 3) break;
                    Segment seg = new Segment(piece, m.surface, m.label, m.entry);
                    int cost = Math.max(0, m.cost) + WORD_PENALTY + shortWordPenalty(piece, m);
                    for (Path p : here) offer(best.get(i + len), new Path(p.cost + cost, p, seg));
                }
                if (len == 1) {
                    Segment seg = new Segment(piece, piece, "kana", null);
                    for (Path p : here) offer(best.get(i + 1), new Path(p.cost + UNKNOWN_CHAR, p, seg));
                }
            }
        }
        List<Candidate> out = new ArrayList<>();
        int top = best.get(n).isEmpty() ? 0 : best.get(n).get(0).cost;
        for (Path p : best.get(n)) {
            if (out.size() >= limit) break;
            // Alternative splits only when nearly as likely; otherwise they're noise like 他べ他.
            if (!out.isEmpty() && p.cost > top + 320) break;
            out.add(new Candidate(p.text(), p.segments(), "convert", null, kana));
        }
        return out;
    }

    /** One- and two-kana words split phrases badly (店+き for 天気) unless they are grammar words. */
    static int shortWordPenalty(String piece, JapaneseDictionary.Match m) {
        JapaneseDictionary.Entry e = m.entry;
        boolean grammar = e.hasPos("prt") || e.hasPos("aux") || e.hasPos("auxv") || e.hasPos("cop")
                || e.hasPos("conj") || e.hasPos("suf") || e.hasPos("nsuf") || e.hasPos("ctr");
        if (grammar) return 0;
        if (piece.length() == 1) return 500;
        if (piece.length() == 2 && m.surface.equals(piece)) return 250;
        return 0;
    }

    private static void offer(List<Path> slot, Path path) {
        String text = path.text();
        for (int i = 0; i < slot.size(); i++) {
            if (slot.get(i).text().equals(text)) {
                if (slot.get(i).cost <= path.cost) return;
                slot.remove(i);
                break;
            }
        }
        int at = 0;
        while (at < slot.size() && slot.get(at).cost <= path.cost) at++;
        if (at >= BEAM) return;
        slot.add(at, path);
        if (slot.size() > BEAM) slot.remove(slot.size() - 1);
    }

    /** Everything to show in the candidate bar for the kana being composed, best first. */
    public static List<Candidate> candidates(JapaneseDictionary dict, String kana, int limit) {
        Map<String, Candidate> out = new LinkedHashMap<>();
        if (kana.isEmpty()) return new ArrayList<>();
        String katakana = Kana.toKatakana(kana);
        List<Candidate> splits = segment(dict, kana, 3);
        List<JapaneseDictionary.Match> whole = dict.analyze(kana);
        List<JapaneseDictionary.Entry> more = dict.prefix(kana, 10);
        if (kana.length() <= 1) {
            add(out, new Candidate(kana, null, "kana", null, kana));
            int shown = 0;
            for (JapaneseDictionary.Match m : whole) if (shown++ < 4) add(out, match(m));
            for (JapaneseDictionary.Entry e : more) add(out, word(e));
        }
        if (!splits.isEmpty()) add(out, splits.get(0));
        for (JapaneseDictionary.Match m : whole) add(out, match(m));
        for (int i = 1; i < splits.size(); i++) add(out, splits.get(i));
        add(out, new Candidate(kana, null, "kana", null, kana));
        add(out, new Candidate(katakana, null, "kana", null, kana));
        for (JapaneseDictionary.Entry e : more) add(out, word(e));
        List<Candidate> list = new ArrayList<>(out.values());
        return list.size() > limit ? list.subList(0, limit) : list;
    }

    private static Candidate word(JapaneseDictionary.Entry e) {
        List<Segment> segs = new ArrayList<>();
        segs.add(new Segment(e.reading, e.surface, "plain", e));
        return new Candidate(e.surface, segs, "predict", e, e.reading);
    }

    private static Candidate match(JapaneseDictionary.Match m) {
        List<Segment> segs = new ArrayList<>();
        segs.add(new Segment(m.reading, m.surface, m.label, m.entry));
        return new Candidate(m.surface, segs, "word", m.entry, m.reading);
    }

    private static void add(Map<String, Candidate> out, Candidate c) {
        if (c.text.isEmpty() || out.containsKey(c.text)) return;
        out.put(c.text, c);
    }

    private KanaKanjiConverter() {}
}
