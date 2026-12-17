package com.kotokey.ime;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Kanji readings, meanings and levels from KANJIDIC2 (EDRDG, CC BY-SA 4.0). */
public final class KanjiDictionary {
    public static final class Kanji {
        public final char literal;
        public final int strokes, grade, oldJlpt, frequency;
        public final String on, kun, meanings;
        Kanji(char literal, int strokes, int grade, int oldJlpt, int frequency, String on, String kun, String meanings) {
            this.literal = literal; this.strokes = strokes; this.grade = grade; this.oldJlpt = oldJlpt;
            this.frequency = frequency; this.on = on; this.kun = kun; this.meanings = meanings;
        }
        /** Approximate modern JLPT level, 5 (easiest) to 1, or 0 when not listed. */
        public int jlpt() { return KanjiDictionary.modernLevel(oldJlpt); }
        public String levelName() { return levelName(jlpt()); }
        public static String levelName(int n) {
            switch (n) {
                case 5: return "N5"; case 4: return "N4"; case 3: return "N3–N2"; case 1: return "N1"; default: return "";
            }
        }
        public String gradeName() {
            if (grade >= 1 && grade <= 6) return "Grade " + grade + " (elementary)";
            if (grade == 8) return "Jōyō (secondary school)";
            if (grade >= 9) return "Name kanji (jinmeiyō)";
            return "";
        }
        public String describe() {
            StringBuilder b = new StringBuilder();
            b.append(literal).append("  ").append(meanings.isEmpty() ? "—" : meanings);
            if (!on.isEmpty()) b.append("\nOn: ").append(on);
            if (!kun.isEmpty()) b.append("\nKun: ").append(kun);
            b.append("\n").append(strokes).append(" strokes");
            if (!levelName().isEmpty()) b.append(" · JLPT ").append(levelName());
            if (!gradeName().isEmpty()) b.append(" · ").append(gradeName());
            return b.toString();
        }
    }

    /** Old JLPT 4..1 → modern N5, N4, (N3/N2 share old level 2), N1. */
    static int modernLevel(int old) {
        switch (old) { case 4: return 5; case 3: return 4; case 2: return 3; case 1: return 1; default: return 0; }
    }

    private final Map<Character, Kanji> all = new HashMap<>();

    public static KanjiDictionary load(InputStream in) throws IOException {
        KanjiDictionary d = new KanjiDictionary();
        d.addAll(in);
        return d;
    }

    public void addAll(InputStream in) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            if (line.isEmpty() || line.charAt(0) == '#') continue;
            String[] p = line.split("\t", -1);
            if (p.length < 8 || p[0].isEmpty()) continue;
            all.put(p[0].charAt(0), new Kanji(p[0].charAt(0), num(p[1]), num(p[2]), num(p[3]), num(p[4]), p[5], p[6], p[7]));
        }
    }

    private static int num(String s) {
        try { return s.isEmpty() ? 0 : Integer.parseInt(s); } catch (NumberFormatException e) { return 0; }
    }

    public Kanji get(char c) { return all.get(c); }
    public int size() { return all.size(); }

    /** All kanji at a modern level (5..1), most frequent first. */
    public List<Kanji> level(int jlpt) {
        List<Kanji> out = new ArrayList<>();
        for (Kanji k : all.values()) if (k.jlpt() == jlpt) out.add(k);
        out.sort((a, b) -> Integer.compare(a.frequency == 0 ? 9999 : a.frequency, b.frequency == 0 ? 9999 : b.frequency));
        return out;
    }

    /** The hardest level among a word's kanji (5 = only N5 kanji), or 0 if any kanji is unlisted. */
    public int wordLevel(String word) {
        int level = 5;
        boolean any = false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (!Kana.isKanji(c) || c == '々') continue;
            any = true;
            Kanji k = all.get(c);
            if (k == null || k.jlpt() == 0) return 0;
            level = Math.min(level, k.jlpt());
        }
        return any ? level : 5;
    }

    /** Kanji in a word, described one per paragraph. */
    public String explainWord(String word) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < word.length(); i++) {
            Kanji k = all.get(word.charAt(i));
            if (k == null) continue;
            if (b.length() > 0) b.append("\n\n");
            b.append(k.describe());
        }
        return b.toString();
    }
}
