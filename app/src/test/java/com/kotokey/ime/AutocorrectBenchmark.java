package com.kotokey.ime;

import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Autocorrect benchmark on the real 38k-word dictionary, through the keyboard's own correction
 * decision ({@link WordSuggestions#correctionFor}). Run from the app/ directory:
 *
 *   java ... com.kotokey.ime.AutocorrectBenchmark [noctx] [pairsFile]
 *
 * Sets:
 *  - simulated typing: word pairs sampled from the bigram list (weight sqrt(count)); every letter is
 *    a touch with Gaussian scatter around its key, and 12% of words also get a spelling-type
 *    error (missed, swapped, doubled letter, wrong vowel). Reports how many wrong words get fixed
 *    and how many right words get wrongly changed;
 *  - dev misspellings (tools/autocorrect_eval/dev_misspellings.tsv): used for tuning;
 *  - must-keep words (slang, names);
 *  - held-out sentences (tools/autocorrect_eval/heldout_sentences.tsv): frozen before tuning,
 *    only reported.
 */
public final class AutocorrectBenchmark {
    static final String EVAL = "../tools/autocorrect_eval/";
    static final double SCATTER = 0.30;   // touch scatter in key widths (heights scale the same)

    static final class Score {
        int wrong, fixed, right, kept;
        double fixRate() { return wrong == 0 ? 0 : 100.0 * fixed / wrong; }
        double keepRate() { return right == 0 ? 0 : 100.0 * kept / right; }
        double accuracy() { return 100.0 * (fixed + kept) / Math.max(1, wrong + right); }
        @Override public String toString() {
            return String.format(Locale.ROOT, "wrong words fixed %5.1f%% (%d/%d) | right words kept %5.1f%% (%d/%d) | word accuracy %5.1f%%",
                    fixRate(), fixed, wrong, keepRate(), kept, right, accuracy());
        }
    }

    static Autocorrect engine;
    static Map<String, Integer> FAILS;
    static boolean SHOW_UNKNOWN;
    static List<String> EXAMPLES = new ArrayList<>();

    static void setUp(boolean context) throws IOException {
        try (InputStream in = new FileInputStream("src/main/assets/english_frequency.tsv")) {
            WordSuggestions.initializeForTests(in);
        }
        Bigrams b = null;
        if (context) try (InputStream in = new FileInputStream("src/main/assets/english_bigrams.tsv")) { b = Bigrams.read(in); }
        engine = Autocorrect.withDefaultLayout(WordSuggestions.lexicon()).withBigrams(b);
        if (!context) Autocorrect.CONTEXT_WEIGHT = 0;
    }

    static String finalWord(String typed, List<float[]> taps, String previous) {
        String fix = WordSuggestions.correctionFor(engine, typed, taps, previous, null);
        return fix == null ? typed : fix;
    }

    /** What the keyboard leaves for each word, including "its fine" → "it's fine" on the next space. */
    static String[] finalSentence(String[] typed) {
        String[] out = new String[typed.length];
        String prev = "";
        for (int i = 0; i < typed.length; i++) {
            out[i] = finalWord(typed[i], null, prev);
            if (i > 0) {
                String fix = Contractions.beforeNext(i > 1 ? out[i - 2] : "", out[i - 1], out[i]);
                if (fix != null) out[i - 1] = fix;
            }
            prev = out[i].toLowerCase(Locale.ROOT);
        }
        return out;
    }

    static void tally(Score s, String typed, String intended, String result) {
        boolean ok = result.toLowerCase(Locale.ROOT).equals(intended.toLowerCase(Locale.ROOT));
        if (typed.toLowerCase(Locale.ROOT).equals(intended.toLowerCase(Locale.ROOT))) { s.right++; if (ok) s.kept++; }
        else { s.wrong++; if (ok) s.fixed++; }
    }

    // ----- Simulated typing -----

    static Score simulated(String pairsFile, int samples, long seed) throws IOException {
        List<String[]> pairs = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        for (String line : Files.readAllLines(Paths.get(pairsFile), StandardCharsets.UTF_8)) {
            if (line.startsWith("#")) continue;
            int tab = line.indexOf('\t');
            String[] ab = line.substring(0, tab).split(" ");
            if (!ab[1].matches("[a-z]{2,}")) continue;
            pairs.add(ab);
            weights.add(Math.sqrt(Double.parseDouble(line.substring(tab + 1))));
        }
        double[] cum = new double[weights.size()];
        double t = 0;
        for (int i = 0; i < cum.length; i++) { t += weights.get(i); cum[i] = t; }
        Random rnd = new Random(seed);
        Map<Character, float[]> keys = Autocorrect.defaultLayout();
        Score s = new Score();
        for (int k = 0; k < samples; k++) {
            int i = java.util.Arrays.binarySearch(cum, rnd.nextDouble() * t);
            if (i < 0) i = -i - 1;
            String prev = pairs.get(i)[0], word = pairs.get(i)[1];
            StringBuilder typed = new StringBuilder();
            List<float[]> taps = new ArrayList<>();
            for (char c : word.toCharArray()) {
                float[] ctr = keys.get(c);
                float[] tap = {(float) (ctr[0] + rnd.nextGaussian() * SCATTER), (float) (ctr[1] + rnd.nextGaussian() * SCATTER * 1.4)};
                taps.add(tap);
                typed.append(nearest(keys, tap));
            }
            if (rnd.nextDouble() < 0.12 && word.length() >= 3) spellingError(typed, taps, keys, rnd);
            String r = finalWord(typed.toString(), taps, prev);
            tally(s, typed.toString(), word, r);
            if (FAILS != null && !r.equalsIgnoreCase(word) && !typed.toString().equals(word)) {
                String kind = WordSuggestions.lexicon().isKnown(typed.toString()) ? "typed-is-a-real-word"
                        : r.equals(typed.toString()) ? "left-unchanged" : "changed-to-wrong-word";
                FAILS.merge(kind, 1, Integer::sum);
                if (EXAMPLES.size() < 60) EXAMPLES.add(kind.charAt(0) + ":" + prev + " " + typed + "→" + r + "(" + word + ")");
            }
        }
        return s;
    }

    static char nearest(Map<Character, float[]> keys, float[] tap) {
        char best = 'a'; double d = 1e9;
        for (Map.Entry<Character, float[]> e : keys.entrySet()) {
            double dx = tap[0] - e.getValue()[0], dy = (tap[1] - e.getValue()[1]) / 1.4;
            if (dx * dx + dy * dy < d) { d = dx * dx + dy * dy; best = e.getKey(); }
        }
        return best;
    }

    static void spellingError(StringBuilder typed, List<float[]> taps, Map<Character, float[]> keys, Random rnd) {
        int n = typed.length(), p = 1 + rnd.nextInt(n - 1);
        switch (rnd.nextInt(4)) {
            case 0: typed.deleteCharAt(p); taps.remove(p); break;                                 // missed letter
            case 1: { char a = typed.charAt(p - 1); typed.setCharAt(p - 1, typed.charAt(p)); typed.setCharAt(p, a);
                      float[] ta = taps.get(p - 1); taps.set(p - 1, taps.get(p)); taps.set(p, ta); break; }  // swapped
            case 2: typed.insert(p, typed.charAt(p)); taps.add(p, taps.get(p)); break;             // doubled
            default: {                                                                              // wrong vowel
                String v = "aeiou";
                for (int j = 0; j < n; j++) {
                    int q = (p + j) % n;
                    if (v.indexOf(typed.charAt(q)) >= 0) {
                        char c = v.charAt(rnd.nextInt(5));
                        typed.setCharAt(q, c); taps.set(q, keys.get(c)); break;
                    }
                }
            }
        }
    }

    // ----- Word lists and sentences -----

    static Score pairs(String file) throws IOException {
        Score s = new Score();
        for (String line : Files.readAllLines(Paths.get(EVAL + file), StandardCharsets.UTF_8)) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            String[] p = line.split("\t");
            tally(s, p[0], p[1], finalWord(p[0], null, ""));
        }
        return s;
    }

    static Score keepWords(List<String> changed) throws IOException {
        Score s = new Score();
        for (String w : Files.readAllLines(Paths.get(EVAL + "keep_words.txt"), StandardCharsets.UTF_8)) {
            if (w.startsWith("#") || w.trim().isEmpty()) continue;
            String r = finalWord(w, null, "");
            tally(s, w, w, r);
            if (!r.equalsIgnoreCase(w)) changed.add(w + "→" + r);
        }
        return s;
    }

    static Score unknownValid(String file) throws IOException {
        Score s = new Score();
        for (String w : Files.readAllLines(Paths.get(EVAL + file), StandardCharsets.UTF_8)) {
            if (w.startsWith("#") || w.trim().isEmpty()) continue;
            String r = finalWord(w, null, "");
            tally(s, w, w, r);
            if (SHOW_UNKNOWN && !r.equalsIgnoreCase(w)) System.out.print(w + "→" + r + "  ");
        }
        if (SHOW_UNKNOWN) System.out.println();
        return s;
    }

    static Score sentences(String file, List<String> misses) throws IOException {
        Score s = new Score();
        for (String line : Files.readAllLines(Paths.get(EVAL + file), StandardCharsets.UTF_8)) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            String[] p = line.split("\t");
            String[] typed = p[0].split(" "), want = p[1].split(" ");
            String[] out = finalSentence(typed);
            for (int i = 0; i < typed.length && i < want.length; i++) {
                tally(s, typed[i], want[i], out[i]);
                if (!out[i].equalsIgnoreCase(want[i])) misses.add(typed[i] + "→" + out[i] + " (want " + want[i] + ")");
            }
        }
        return s;
    }

    public static void main(String[] args) throws IOException {
        boolean context = !java.util.Arrays.asList(args).contains("noctx") && !java.util.Arrays.asList(args).contains("old");
        for (String a : args) {
            if (a.startsWith("w=")) Autocorrect.CONTEXT_WEIGHT = Double.parseDouble(a.substring(2));
            if (a.startsWith("mix=")) Autocorrect.CONTEXT_MIX = Double.parseDouble(a.substring(4));
            if (a.startsWith("short=")) Autocorrect.SHORT_LIMIT = Double.parseDouble(a.substring(6));
            if (a.startsWith("base=")) Autocorrect.LIMIT_BASE = Double.parseDouble(a.substring(5));
            if (a.startsWith("per=")) Autocorrect.LIMIT_PER = Double.parseDouble(a.substring(4));
            if (a.startsWith("cap=")) Autocorrect.LIMIT_CAP = Double.parseDouble(a.substring(4));
            if (a.startsWith("oov=")) Autocorrect.OOV_FREQ = Double.parseDouble(a.substring(4));
            if (a.startsWith("margin=")) Autocorrect.OOV_MARGIN = Double.parseDouble(a.substring(7));
            if (a.startsWith("scale=")) Autocorrect.OOV_SCALE = Double.parseDouble(a.substring(6));
            if (a.equals("noend")) Autocorrect.END_INSERT = false;
            if (a.equals("old")) {   // the behaviour before this change, for comparison
                Autocorrect.SHORT_LIMIT = 2.3; Autocorrect.LIMIT_PER = 0.55; Autocorrect.LIMIT_CAP = 5.0;
                Autocorrect.OOV_MARGIN = -99; Autocorrect.FORMS = false; Autocorrect.END_INSERT = false;
            }
            if (a.startsWith("minbase=")) Autocorrect.MIN_BASE_FREQ = Integer.parseInt(a.substring(8));
        }
        setUp(context);
        System.out.println("context " + (context ? "on (w=" + Autocorrect.CONTEXT_WEIGHT + ", mix=" + Autocorrect.CONTEXT_MIX + ")" : "off"));
        if (java.util.Arrays.asList(args).contains("why")) FAILS = new java.util.TreeMap<>();
        SHOW_UNKNOWN = java.util.Arrays.asList(args).contains("show");
        System.out.println("simulated, seen pairs   " + simulated("src/main/assets/english_bigrams.tsv", 3000, 11));
        if (FAILS != null) { System.out.println("  failures: " + FAILS); System.out.println("  " + EXAMPLES); }
        for (String a : args) if (a.startsWith("unseen=")) System.out.println("simulated, unseen pairs " + simulated(a.substring(7), 3000, 12));
        System.out.println("dev misspellings        " + pairs("dev_misspellings.tsv"));
        System.out.println("unknown valid words     " + unknownValid("dev_unknown_valid.txt"));
        if (java.util.Arrays.asList(args).contains("heldout"))
            System.out.println("HELD-OUT unknown valid  " + unknownValid("heldout_unknown_valid.txt"));
        List<String> changed = new ArrayList<>();
        System.out.println("must-keep words         " + keepWords(changed) + " " + changed);
        if (java.util.Arrays.asList(args).contains("heldout")) {
            List<String> misses = new ArrayList<>();
            System.out.println("HELD-OUT sentences      " + sentences("heldout_sentences.tsv", misses));
            System.out.println("  misses: " + misses);
        }
    }
}
