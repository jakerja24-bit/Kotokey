package com.kotokey.ime;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Japanese verb and i-adjective conjugation (both directions).
 * Classes use JMdict's codes: v1, v5k/v5g/…, v5ks (行く), vk (来る), vs (noun + する),
 * vsi/vss (する verbs), adji/adjix (い-adjectives).
 * Forms are built from the dictionary form, so the same table explains a typed form
 * ("食べた = 食べる + past") and produces one for style changes ("食べます" → "食べる").
 */
public final class Conjugator {

    /** A conjugated form: what was added to the stem and what it means. */
    public static final class Form {
        public final String label;      // short key, e.g. "past"
        public final String ending;     // replaces baseEnding in the dictionary form
        Form(String label, String ending) { this.label = label; this.ending = ending; }
    }

    /** One way of reading a typed word as a conjugated dictionary word. */
    public static final class Inflection {
        public final String base;        // dictionary-form reading, e.g. たべる
        public final String cls;         // conjugation class, e.g. v1
        public final String label;       // e.g. past
        public final String ending;      // e.g. た
        public final String baseEnding;  // e.g. る
        Inflection(String base, String cls, String label, String ending, String baseEnding) {
            this.base = base; this.cls = cls; this.label = label; this.ending = ending; this.baseEnding = baseEnding;
        }
    }

    public static final Map<String, String> MEANING = new LinkedHashMap<>();
    static {
        MEANING.put("plain", "dictionary (plain) form");
        MEANING.put("polite", "polite present (-ます)");
        MEANING.put("polite-past", "polite past (-ました): did");
        MEANING.put("polite-neg", "polite negative (-ません): don't");
        MEANING.put("polite-neg-past", "polite negative past (-ませんでした): didn't");
        MEANING.put("polite-vol", "polite \"let's\" (-ましょう)");
        MEANING.put("neg", "plain negative (-ない): don't / not");
        MEANING.put("neg-past", "plain negative past (-なかった): didn't");
        MEANING.put("neg-te", "negative て-form (-なくて): not …, and");
        MEANING.put("must", "\"if not …\" (-なければ); with ならない/いけない it means must");
        MEANING.put("past", "plain past (-た): did");
        MEANING.put("te", "て-form: and … / please (with ください)");
        MEANING.put("prog", "-ている: is doing / is in the state of");
        MEANING.put("prog-past", "-ていた: was doing");
        MEANING.put("prog-polite", "-ています: is doing (polite)");
        MEANING.put("prog-polite-past", "-ていました: was doing (polite)");
        MEANING.put("prog-short", "-てる: casual short form of -ている");
        MEANING.put("prog-short-past", "-てた: casual short form of -ていた");
        MEANING.put("prog-neg", "-ていない: isn't doing / hasn't done");
        MEANING.put("prog-short-neg", "-てない: casual short form of -ていない");
        MEANING.put("please", "-てください: please do");
        MEANING.put("want", "-たい: want to");
        MEANING.put("want-neg", "-たくない: don't want to");
        MEANING.put("want-past", "-たかった: wanted to");
        MEANING.put("cond-ba", "-ば conditional: if");
        MEANING.put("cond-tara", "-たら conditional: if / when");
        MEANING.put("vol", "volitional: let's / I'll");
        MEANING.put("pot", "potential: can");
        MEANING.put("pot-neg", "potential negative: can't");
        MEANING.put("pot-polite", "potential polite: can (polite)");
        MEANING.put("pass", "passive: is done (to)");
        MEANING.put("caus", "causative: make / let do");
        MEANING.put("imp", "imperative: do it! (blunt)");
        MEANING.put("while", "-ながら: while doing");
        MEANING.put("adv", "adverb form (-く)");
        MEANING.put("adj-te", "て-form (-くて): … and");
        MEANING.put("adj-past", "past (-かった): was");
        MEANING.put("adj-neg", "negative (-くない): isn't");
        MEANING.put("adj-neg-past", "negative past (-くなかった): wasn't");
        MEANING.put("adj-cond", "conditional (-ければ): if it is");
        MEANING.put("adj-tara", "conditional (-かったら): if it was");
        MEANING.put("adj-sou", "-そう: looks …");
        MEANING.put("adj-noun", "-さ: the …ness (noun)");
    }

    private static final String[] GODAN = {"う", "く", "ぐ", "す", "つ", "ぬ", "ぶ", "む", "る"};
    private static final String[] ROW_A = {"わ", "か", "が", "さ", "た", "な", "ば", "ま", "ら"};
    private static final String[] ROW_I = {"い", "き", "ぎ", "し", "ち", "に", "び", "み", "り"};
    private static final String[] ROW_E = {"え", "け", "げ", "せ", "て", "ね", "べ", "め", "れ"};
    private static final String[] ROW_O = {"お", "こ", "ご", "そ", "と", "の", "ぼ", "も", "ろ"};
    private static final String[] TE = {"って", "いて", "いで", "して", "って", "んで", "んで", "んで", "って"};
    private static final String[] TA = {"った", "いた", "いだ", "した", "った", "んだ", "んだ", "んだ", "った"};

    private static final Map<String, String> GODAN_CLASS = new HashMap<>();
    static {
        String[] codes = {"v5u", "v5k", "v5g", "v5s", "v5t", "v5n", "v5b", "v5m", "v5r"};
        for (int i = 0; i < codes.length; i++) GODAN_CLASS.put(codes[i], GODAN[i]);
        GODAN_CLASS.put("v5us", "う");
        GODAN_CLASS.put("v5ks", "く");
        GODAN_CLASS.put("v5ri", "る");
        GODAN_CLASS.put("v5aru", "る");
    }

    private static final Map<String, List<Form>> CACHE = new HashMap<>();
    private static final List<String> CLASSES = new ArrayList<>();
    static {
        CLASSES.addAll(GODAN_CLASS.keySet());
        Collections.addAll(CLASSES, "v1", "v1s", "vk", "vs", "vsi", "vss", "adji", "adjix");
        Collections.sort(CLASSES);
    }

    /** The part of the dictionary form that conjugation replaces. */
    public static String baseEnding(String cls) {
        if (GODAN_CLASS.containsKey(cls)) return GODAN_CLASS.get(cls);
        switch (cls) {
            case "v1": case "v1s": return "る";
            case "vk": return "くる";
            case "vs": return "";
            case "vsi": case "vss": return "する";
            case "adji": case "adjix": return "い";
            default: return null;
        }
    }

    public static boolean conjugates(String cls) { return baseEnding(cls) != null; }

    /** Every form of the class, as endings that replace {@link #baseEnding}. */
    public static synchronized List<Form> forms(String cls) {
        List<Form> cached = CACHE.get(cls);
        if (cached != null) return cached;
        List<Form> out = new ArrayList<>();
        String a, i, e, vol, te, ta, pot, pass, caus, imp, plain;
        if (cls.equals("adji") || cls.equals("adjix")) {
            add(out, "plain", "い");
            add(out, "adv", "く"); add(out, "adj-te", "くて"); add(out, "adj-past", "かった");
            add(out, "adj-neg", "くない"); add(out, "adj-neg-past", "くなかった");
            add(out, "adj-cond", "ければ"); add(out, "adj-tara", "かったら");
            add(out, "adj-sou", "そう"); add(out, "adj-noun", "さ");
            CACHE.put(cls, out);
            return out;
        }
        if (GODAN_CLASS.containsKey(cls)) {
            int k = indexOf(GODAN, GODAN_CLASS.get(cls));
            plain = GODAN[k];
            a = ROW_A[k]; i = ROW_I[k]; e = ROW_E[k]; vol = ROW_O[k] + "う";
            te = TE[k]; ta = TA[k];
            if (cls.equals("v5ks")) { te = "って"; ta = "った"; }
            if (cls.equals("v5us")) { te = "うて"; ta = "うた"; }
            if (cls.equals("v5aru")) i = "い";
            pot = e + "る"; pass = a + "れる"; caus = a + "せる"; imp = e;
        } else if (cls.equals("v1") || cls.equals("v1s")) {
            plain = "る"; a = ""; i = ""; e = "れ"; vol = "よう"; te = "て"; ta = "た";
            pot = "られる"; pass = "られる"; caus = "させる"; imp = cls.equals("v1s") ? "" : "ろ";
        } else if (cls.equals("vk")) {
            plain = "くる"; a = "こ"; i = "き"; e = "くれ"; vol = "こよう"; te = "きて"; ta = "きた";
            pot = "こられる"; pass = "こられる"; caus = "こさせる"; imp = "こい";
        } else if (cls.equals("vs") || cls.equals("vsi") || cls.equals("vss")) {
            plain = "する"; a = "し"; i = "し"; e = "すれ"; vol = "しよう"; te = "して"; ta = "した";
            pot = "できる"; pass = "される"; caus = "させる"; imp = "しろ";
        } else {
            CACHE.put(cls, out);
            return out;
        }
        add(out, "plain", plain);
        add(out, "polite", i + "ます"); add(out, "polite-past", i + "ました");
        add(out, "polite-neg", i + "ません"); add(out, "polite-neg-past", i + "ませんでした");
        add(out, "polite-vol", i + "ましょう");
        if (!cls.equals("v5ri")) {
            add(out, "neg", a + "ない"); add(out, "neg-past", a + "なかった"); add(out, "neg-te", a + "なくて");
            add(out, "must", a + "なければ");
        }
        // (ある's negative is simply ない, which the dictionary already has.)
        add(out, "past", ta); add(out, "te", te);
        add(out, "prog", te + "いる"); add(out, "prog-past", te + "いた");
        add(out, "prog-polite", te + "います"); add(out, "prog-polite-past", te + "いました");
        add(out, "prog-short", te + "る"); add(out, "prog-short-past", te + "た");
        add(out, "prog-neg", te + "いない"); add(out, "prog-short-neg", te + "ない");
        add(out, "please", te + "ください");
        add(out, "want", i + "たい"); add(out, "want-neg", i + "たくない"); add(out, "want-past", i + "たかった");
        add(out, "cond-ba", e + "ば"); add(out, "cond-tara", ta + "ら");
        add(out, "vol", vol);
        add(out, "pot", pot);
        if (pot.endsWith("る")) {
            String potStem = pot.substring(0, pot.length() - 1);
            add(out, "pot-neg", potStem + "ない");
            add(out, "pot-polite", potStem + "ます");
        }
        add(out, "pass", pass); add(out, "caus", caus);
        if (!imp.isEmpty()) add(out, "imp", imp);
        add(out, "while", i + "ながら");
        CACHE.put(cls, out);
        return out;
    }

    private static void add(List<Form> out, String label, String ending) { out.add(new Form(label, ending)); }

    private static int indexOf(String[] a, String s) {
        for (int i = 0; i < a.length; i++) if (a[i].equals(s)) return i;
        return -1;
    }

    /** Conjugate a dictionary-form word (kana or kanji) of the given class, or null. */
    public static String conjugate(String dictionaryForm, String cls, String label) {
        String be = baseEnding(cls);
        if (be == null) return null;
        for (Form f : forms(cls)) {
            if (!f.label.equals(label)) continue;
            return applyEnding(dictionaryForm, cls, f.ending);
        }
        return null;
    }

    /** Replace the dictionary ending of {@code word} (kana or kanji spelling) with a form's ending. */
    public static String applyEnding(String word, String cls, String ending) {
        String be = baseEnding(cls);
        if (be == null) return null;
        if (word.endsWith(be)) return word.substring(0, word.length() - be.length()) + ending;
        // 来る: the kanji stands for く/き/こ, so drop that kana from the ending.
        if (cls.equals("vk") && word.endsWith("る") && !ending.isEmpty())
            return word.substring(0, word.length() - 1) + ending.substring(1);
        return null;
    }

    /** All ways {@code typed} (kana) could be a conjugated form; the plain form itself is excluded. */
    public static List<Inflection> deinflect(String typed) {
        List<Inflection> out = new ArrayList<>();
        for (String cls : CLASSES) {
            String be = baseEnding(cls);
            for (Form f : forms(cls)) {
                if (f.label.equals("plain")) continue;
                String ending = f.ending;
                if (!typed.endsWith(ending)) continue;
                String stem = typed.substring(0, typed.length() - ending.length());
                if (cls.equals("vs")) {
                    if (stem.isEmpty()) continue;
                    out.add(new Inflection(stem, cls, f.label, ending, ""));
                    continue;
                }
                if (stem.isEmpty() && !cls.equals("vk") && !cls.equals("vsi") && !cls.equals("vss")) continue;
                out.add(new Inflection(stem + be, cls, f.label, ending, be));
            }
            if (cls.equals("vs")) {
                // Plain noun+する ("勉強する") also has to be found from the noun.
                if (typed.endsWith("する") && typed.length() > 2)
                    out.add(new Inflection(typed.substring(0, typed.length() - 2), cls, "plain", "する", ""));
            }
        }
        return out;
    }

    /** "食べた" explained, e.g. "past of 食べる". */
    public static String explain(String label) {
        String m = MEANING.get(label);
        return m == null ? label : m;
    }

    private Conjugator() {}
}
