package com.kotokey.ime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Gboard-style autocorrect and suggestions.
 *
 * Every typed letter carries the point where the finger actually landed. A beam search walks the
 * dictionary (as sorted key ranges) and scores each word by how far its keys are from those touch
 * points (spatial model), plus edit costs for a missed, extra or swapped letter, then mixes in word
 * frequency and the user's own history (language model). The same ranking drives the suggestion
 * strip and the decision to autocorrect on space. Pure Java so it can be unit tested.
 */
final class Autocorrect {
    /** User history: higher = more likely. Word and previous word are lower case. */
    interface History { double boost(String previous, String word); }

    static final class Candidate {
        final String word;
        final double cost;   // spatial + edit cost only
        final double score;  // lower is better: cost minus language-model credit
        final boolean complete; // a whole word for the keys typed (not a longer completion)
        final int freq;
        Candidate(String word, double cost, double score, boolean complete, int freq) {
            this.word = word; this.cost = cost; this.score = score; this.complete = complete; this.freq = freq;
        }
        @Override public String toString() { return word + String.format(Locale.ROOT, "(%.2f/%.2f)", cost, score); }
    }

    static final class Result {
        final List<Candidate> candidates = new ArrayList<>();
        Candidate correction;
        boolean typedKnown;
    }

    private static final double SPATIAL = 2.0;
    private static final double DELETE = 2.8;       // an extra tap that belongs to no letter
    private static final double DELETE_DOUBLE = 1.1; // the same letter hit twice ("helllo")
    private static final double INSERT = 3.0;       // a letter the user skipped
    private static final double INSERT_DOUBLE = 1.4; // a skipped double letter ("tomorow")
    private static final double TRANSPOSE = 1.5;
    private static final double SUBSTITUTE = 3.4;   // wrong letter far from the touch point
    private static final double VOWEL_SWAP = 2.0;   // a vowel for another vowel
    private static final String VOWELS = "aeiouy";
    private static final double COMPLETION = 1.1;
    private static final double LM_WEIGHT = 0.55;
    private static final int BEAM_WIDTH = 32;
    /** Weight of the previous-word context (see {@link #context}). Tuned on the dev sets only. */
    static double CONTEXT_WEIGHT = 0.2;
    static double CONTEXT_MIX = 0.5;
    /** How far (spatial + edit cost) a correction may be from what was typed, by word length. */
    static double SHORT_LIMIT = 3.3, LIMIT_BASE = 1.2, LIMIT_PER = 0.7, LIMIT_CAP = 7.0;
    /**
     * "You meant exactly what you typed" competes with every correction: a correction must beat an
     * unknown word of this pseudo-frequency by this margin. Stops "mic"→"mix" and "pics"→"pick"
     * while "teh"→"the" (a common word, a cheap slip) still goes through. Tuned on the dev sets.
     */
    static double OOV_FREQ = 0, OOV_MARGIN = 0, OOV_SCALE = 1.5;
    /** Word-form and compound checks (off only to measure the old behaviour). */
    static boolean FORMS = true, END_INSERT = true;
    static int MIN_BASE_FREQ = 30;
    private static final double BEAM_MARGIN = 8.0;

    private final Lexicon lexicon;
    private final Map<Character, float[]> centers;
    private final float keyWidth, keyHeight;

    Autocorrect(Lexicon lexicon, Map<Character, float[]> centers, float keyWidth, float keyHeight) {
        this.lexicon = lexicon;
        this.centers = centers;
        this.keyWidth = Math.max(1f, keyWidth);
        this.keyHeight = Math.max(1f, keyHeight);
    }

    /** Standard QWERTY geometry in key units, for when no real layout is available. */
    static Map<Character, float[]> defaultLayout() {
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        Map<Character, float[]> centers = new HashMap<>();
        for (int r = 0; r < rows.length; r++)
            for (int i = 0; i < rows[r].length(); i++)
                centers.put(rows[r].charAt(i), new float[] {i + .5f + (r == 1 ? .5f : r == 2 ? 1.5f : 0), (r + .5f) * 1.4f});
        return centers;
    }

    static Autocorrect withDefaultLayout(Lexicon lexicon) {
        return new Autocorrect(lexicon, defaultLayout(), 1f, 1.4f);
    }

    private static final class Hyp {
        final int lo, hi, depth;
        final double cost;
        final String prefix;
        final boolean inserted;
        Hyp(int lo, int hi, int depth, double cost, String prefix, boolean inserted) {
            this.lo = lo; this.hi = hi; this.depth = depth; this.cost = cost; this.prefix = prefix; this.inserted = inserted;
        }
    }

    private double spatial(char c, float[] tap) {
        float[] center = centers.get(c);
        if (center == null) return 99;
        double dx = (tap[0] - center[0]) / keyWidth, dy = (tap[1] - center[1]) / keyHeight;
        return SPATIAL * (dx * dx + dy * dy);
    }

    private char nearest(float[] tap) {
        char best = 0; double d = Double.MAX_VALUE;
        for (Map.Entry<Character, float[]> e : centers.entrySet()) {
            double s = spatial(e.getKey(), tap);
            if (s < d) { d = s; best = e.getKey(); }
        }
        return best;
    }

    /**
     * @param typed    the word as it appears in the text (any case, may contain apostrophes)
     * @param taps     touch point for each letter of {@code typed}, or null to assume key centres
     * @param previous previous word, for context (may be empty)
     */
    Result decode(String typed, List<float[]> taps, String previous, History history) {
        Result result = new Result();
        String key = Lexicon.keyOf(typed);
        if (key.isEmpty() || key.length() > 24) return result;
        result.typedKnown = lexicon.isKnown(typed);
        if (taps == null || taps.size() != key.length()) {
            taps = new ArrayList<>();
            for (int i = 0; i < key.length(); i++) {
                float[] c = centers.get(key.charAt(i));
                taps.add(c == null ? new float[] {-999, -999} : c);
            }
        }
        int n = taps.size();
        List<Map<Long, Hyp>> beams = new ArrayList<>(n + 1);
        for (int i = 0; i <= n; i++) beams.add(new HashMap<>());
        add(beams.get(0), new Hyp(0, lexicon.size(), 0, 0, "", false));

        // Letters near each tap, with their spatial cost.
        char[] nearestKey = new char[n];
        List<List<Object[]>> near = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            nearestKey[i] = nearest(taps.get(i));
            List<Object[]> list = new ArrayList<>();
            for (char c = 'a'; c <= 'z'; c++) {
                double s = spatial(c, taps.get(i));
                if (s < 4.5) list.add(new Object[] {c, s});
            }
            near.add(list);
        }

        for (int i = 0; i <= n; i++) {
            List<Hyp> current = prune(beams.get(i));
            double best = current.isEmpty() ? 0 : current.get(0).cost;
            // A skipped letter just before tap i (or at the end): one insertion at a time.
            List<Hyp> expanded = new ArrayList<>(current);
            for (Hyp h : current) {
                if (h.inserted || h.cost > best + 2.5) continue;
                for (int[] ch : lexicon.children(h.lo, h.hi, h.depth)) {
                    char c = (char) ch[0];
                    boolean doubled = !h.prefix.isEmpty() && h.prefix.charAt(h.prefix.length() - 1) == c;
                    Hyp ins = new Hyp(ch[1], ch[2], h.depth + 1, h.cost + (doubled ? INSERT_DOUBLE : INSERT),
                            h.prefix + c, true);
                    expanded.add(ins);
                    if (i == n) add(beams.get(i), ins);
                }
            }
            if (i == n) break;
            boolean vowelTap = VOWELS.indexOf(nearestKey[i]) >= 0;
            Map<Long, Hyp> next = beams.get(i + 1);
            for (Hyp h : expanded) {
                // Tap i is one of the word's letters (a finger slip costs by distance).
                if (h.cost <= best + 3.0) {
                    // ...or a spelling mistake: any vowel for a vowel ("definately"), or any letter.
                    for (int[] ch : lexicon.children(h.lo, h.hi, h.depth)) {
                        char c = (char) ch[0];
                        double s = Math.min(spatial(c, taps.get(i)),
                                vowelTap && VOWELS.indexOf(c) >= 0 ? VOWEL_SWAP : SUBSTITUTE);
                        add(next, new Hyp(ch[1], ch[2], h.depth + 1, h.cost + s, h.prefix + c, false));
                    }
                } else {
                    for (Object[] o : near.get(i)) {
                        char c = (Character) o[0];
                        int[] r = lexicon.child(h.lo, h.hi, h.depth, c);
                        if (r != null) add(next, new Hyp(r[0], r[1], h.depth + 1, h.cost + (Double) o[1], h.prefix + c, false));
                    }
                }
                // Tap i was a stray extra touch.
                boolean doubleHit = !h.prefix.isEmpty() && h.prefix.charAt(h.prefix.length() - 1) == nearestKey[i];
                add(next, new Hyp(h.lo, h.hi, h.depth, h.cost + (doubleHit ? DELETE_DOUBLE : DELETE), h.prefix, false));
                // Taps i and i+1 are swapped.
                if (i + 1 < n && h.cost <= best + 3.0) {
                    for (Object[] second : near.get(i + 1)) {
                        char c1 = (Character) second[0];
                        int[] r1 = lexicon.child(h.lo, h.hi, h.depth, c1);
                        if (r1 == null) continue;
                        for (Object[] first : near.get(i)) {
                            char c2 = (Character) first[0];
                            if (c2 == c1) continue;
                            int[] r2 = lexicon.child(r1[0], r1[1], h.depth + 1, c2);
                            if (r2 == null) continue;
                            double s = (Double) first[1] + (Double) second[1];
                            add(beams.get(i + 2), new Hyp(r2[0], r2[1], h.depth + 2, h.cost + TRANSPOSE + s,
                                    h.prefix + c1 + c2, false));
                        }
                    }
                }
            }
        }

        String prev = previous == null ? "" : previous.toLowerCase(Locale.ROOT);
        double logMax = Math.log(1 + lexicon.maxFreq());
        Map<String, Candidate> best = new HashMap<>();
        List<Hyp> finals = prune(beams.get(n));
        int completionsFrom = 0;
        for (Hyp h : finals) {
            // Whole words for exactly these keys.
            for (int i = h.lo; i < h.hi && lexicon.key(i).length() == h.depth; i++) {
                if (!lexicon.suggestable(i)) continue;
                keep(best, lexicon.word(i), h.cost, score(h.cost, i, logMax, prev, history), true, lexicon.freq(i));
            }
            // Longer words starting with them (only from the most likely prefixes).
            if (completionsFrom++ < 8 && h.hi - h.lo > 0) {
                int[] top = {-1, -1, -1};
                int scanned = 0;
                for (int i = h.lo; i < h.hi && scanned < 4000; i++, scanned++) {
                    if (lexicon.key(i).length() == h.depth || !lexicon.suggestable(i)) continue;
                    for (int t = 0; t < top.length; t++) {
                        if (top[t] < 0 || lexicon.freq(i) > lexicon.freq(top[t])) {
                            System.arraycopy(top, t, top, t + 1, top.length - t - 1);
                            top[t] = i;
                            break;
                        }
                    }
                }
                for (int i : top) {
                    if (i < 0) continue;
                    double extra = COMPLETION + 0.08 * (lexicon.key(i).length() - h.depth);
                    keep(best, lexicon.word(i), h.cost + extra, score(h.cost + extra, i, logMax, prev, history),
                            false, lexicon.freq(i));
                }
            }
        }
        result.candidates.addAll(best.values());
        result.candidates.sort((a, b) -> Double.compare(a.score, b.score));
        result.correction = chooseCorrection(typed, key, result, taps);
        return result;
    }

    private double score(double cost, int index, double logMax, String prev, History history) {
        double s = cost + LM_WEIGHT * (logMax - Math.log(1 + lexicon.freq(index)));
        s -= context(prev, lexicon.word(index), lexicon.freq(index));
        if (history != null) s -= history.boost(prev, lexicon.word(index));
        return s;
    }

    /**
     * Credit for a word that often follows the previous one ("see" after "you", "store" after
     * "the"): log of how much likelier the word is after {@code prev} than on its own, mixed with
     * the plain word frequency so an unseen pair costs only a little.
     */
    private double context(String prev, String word, int freq) {
        Bigrams b = bigrams != null ? bigrams : Bigrams.current();
        if (b == null || prev.isEmpty() || CONTEXT_WEIGHT == 0) return 0;
        long total = b.total(prev);
        if (total == 0) return 0;
        double conditional = b.count(prev, word) / (double) total;
        double unigram = Math.max(1, freq) / (double) lexicon.totalFreq();
        double ratio = conditional / unigram;
        return CONTEXT_WEIGHT * Math.log(CONTEXT_MIX * ratio + (1 - CONTEXT_MIX));
    }

    /** Tests: a fixed table instead of the app's loaded one. */
    private Bigrams bigrams;
    Autocorrect withBigrams(Bigrams b) { this.bigrams = b; return this; }

    private static void keep(Map<String, Candidate> best, String word, double cost, double score, boolean complete, int freq) {
        Candidate old = best.get(word);
        if (old == null || score < old.score) best.put(word, new Candidate(word, cost, score, complete, freq));
    }

    private Candidate chooseCorrection(String typed, String key, Result result, List<float[]> taps) {
        String lower = typed.toLowerCase(Locale.ROOT);
        Candidate typedCandidate = null, bestOther = null;
        // A missed last letter ("th" → "the") shows up as a one-letter completion; price it as an
        // insertion so it competes with whole words.
        List<Candidate> pool = new ArrayList<>();
        for (Candidate c : result.candidates) {
            if (c.complete) pool.add(c);
            else if (END_INSERT && Lexicon.keyOf(c.word).length() == key.length() + 1) {
                double extra = COMPLETION + 0.08 - INSERT;
                pool.add(new Candidate(c.word, c.cost - extra, c.score - extra, true, c.freq));
            }
        }
        pool.sort((a, b) -> Double.compare(a.score, b.score));
        for (Candidate c : pool) {
            if (c.word.equals(lower)) { if (typedCandidate == null) typedCandidate = c; }
            else if (bestOther == null) bestOther = c;
        }
        if (result.typedKnown) {
            // A real but rare word may still be a slip for a very common one ("thw" style).
            int typedFreq = lexicon.frequencyOf(lower);
            if (bestOther != null && typedCandidate != null && bestOther.freq >= 200L * Math.max(1, typedFreq)
                    && bestOther.cost <= 2.2 && bestOther.score + 2.5 < typedCandidate.score)
                return bestOther;
            return null;
        }
        int n = key.length();
        double limit = n <= 2 ? SHORT_LIMIT : Math.min(LIMIT_CAP, LIMIT_BASE + LIMIT_PER * n);
        boolean compound = FORMS && compoundOfKnownWords(lower);
        // "routers", "organised", "pics": a regular form of a dictionary word is a word, unless the
        // best fix is a form of that same word ("commited" → "committed", "begining" → "beginning").
        String base = FORMS ? baseOfForm(lower) : null;
        boolean britishForm = base != null && lastRuleBritish;
        boolean form = base != null && (bestOther == null || britishForm || bestOther.word.equals(base)
                || !bestOther.word.startsWith(base.substring(0, base.length() - 1)));
        // Two words written together stay, unless one cheap edit makes a single word ("everthing").
        boolean blockedByCompound = compound && bestOther != null && bestOther.cost > INSERT;
        if (bestOther != null && bestOther.cost <= limit && !blockedByCompound && !form && beatsTypedAsIs(bestOther)) return bestOther;
        if (form) return null;
        // A missed space bar: "helloworld" -> "hello world".
        if (n >= 5 && key.equals(lower)) {
            String split = null; int splitFreq = 0;
            for (int k = 1; k < n - 1; k++) {
                String a = lower.substring(0, k), b = lower.substring(k);
                if (a.length() == 1 && !a.equals("a") && !a.equals("i")) continue;
                int fa = lexicon.frequencyOf(a), fb = lexicon.frequencyOf(b);
                int f = Math.min(fa, fb);
                if (fa > 0 && fb > 0 && f >= 50 && f > splitFreq) { splitFreq = f; split = a + " " + b; }
            }
            if (split != null) return new Candidate(split, 3.0, 3.0, true, splitFreq);
        }
        return null;
    }

    /** A correction is only worth it if it is clearly likelier than the word being exactly as typed. */
    private boolean beatsTypedAsIs(Candidate c) {
        double advantage = OOV_SCALE * (Math.log(1 + c.freq) - Math.log(1 + OOV_FREQ));
        return c.cost + OOV_MARGIN <= advantage;
    }

    private boolean known(String w) {
        return w.length() >= 2 && lexicon.frequencyOf(w) >= MIN_BASE_FREQ;
    }

    /**
     * Regular forms of a dictionary word that the dictionary itself may lack: plurals, -ed, -ing,
     * -er, -est, -ly, and British spellings (organise, colour, metre, travelled). Typed exactly,
     * these are words, not typos.
     */
    boolean formOfKnownWord(String w) { return baseOfForm(w) != null; }

    private static final java.util.Set<String> BRITISH = new java.util.HashSet<>(java.util.Arrays.asList(
            "ise", "ised", "ises", "ising", "isation", "our", "ours", "oured", "ouring", "tre", "tres", "ence", "ences",
            "lled", "lling", "ogue"));
    private boolean lastRuleBritish;

    /** The dictionary word {@code w} is a regular form of, or null. */
    String baseOfForm(String w) {
        if (w.length() < 4 || !w.matches("[a-z]+")) return null;
        String[][] rules = {
            {"ies", "y"}, {"es", ""}, {"s", ""}, {"ied", "y"}, {"ed", ""}, {"ed", "e"}, {"ing", ""}, {"ing", "e"},
            {"ers", ""}, {"ers", "e"}, {"er", ""}, {"er", "e"}, {"est", ""}, {"est", "e"}, {"ly", ""}, {"ily", "y"},
            {"ness", ""}, {"ment", ""}, {"ments", ""},
            {"ise", "ize"}, {"ised", "ized"}, {"ises", "izes"}, {"ising", "izing"}, {"isation", "ization"},
            {"our", "or"}, {"ours", "ors"}, {"oured", "ored"}, {"ouring", "oring"}, {"tre", "ter"}, {"tres", "ters"},
            {"ence", "ense"}, {"ences", "enses"}, {"lled", "led"}, {"lling", "ling"}, {"ogue", "og"},
        };
        for (String[] r : rules) {
            if (!w.endsWith(r[0]) || w.length() - r[0].length() < 3) continue;
            String base = w.substring(0, w.length() - r[0].length()) + r[1];
            // "grocerys", "storys": consonant + y takes -ies, so these are misspellings.
            if ((r[0].equals("s") || r[0].equals("es")) && base.length() >= 2 && base.endsWith("y")
                    && "aeiou".indexOf(base.charAt(base.length() - 2)) < 0) continue;
            if (known(base)) { lastRuleBritish = BRITISH.contains(r[0]); return base; }
            // Doubled consonant: "stopped", "running".
            if ((r[0].equals("ed") || r[0].equals("ing") || r[0].equals("er")) && r[1].isEmpty() && base.length() >= 4
                    && base.charAt(base.length() - 1) == base.charAt(base.length() - 2)
                    && known(base.substring(0, base.length() - 1)) && lexicon.frequencyOf(base.substring(0, base.length() - 1)) >= 300)
            { lastRuleBritish = false; return base.substring(0, base.length() - 1); }
        }
        return null;
    }

    /** "cellphone", "webpage": two dictionary words written together. */
    boolean compoundOfKnownWords(String w) {
        if (w.length() < 7 || !w.matches("[a-z]+")) return false;
        for (int k = 3; k <= w.length() - 3; k++)
            if (known(w.substring(0, k)) && known(w.substring(k))
                    && lexicon.frequencyOf(w.substring(0, k)) >= 200 && lexicon.frequencyOf(w.substring(k)) >= 200) return true;
        return false;
    }

    private static void add(Map<Long, Hyp> beam, Hyp h) {
        // A prefix is identified by where its range starts and how long it is.
        long id = ((long) h.lo << 8) | h.depth;
        Hyp old = beam.get(id);
        if (old == null || h.cost < old.cost) beam.put(id, h);
    }

    private static List<Hyp> prune(Map<Long, Hyp> beam) {
        List<Hyp> list = new ArrayList<>(beam.values());
        list.sort((a, b) -> Double.compare(a.cost, b.cost));
        if (list.isEmpty()) return list;
        double limit = list.get(0).cost + BEAM_MARGIN;
        int keep = 0;
        while (keep < list.size() && keep < BEAM_WIDTH && list.get(keep).cost <= limit) keep++;
        return new ArrayList<>(list.subList(0, keep));
    }

    /** Display fixes: "i" -> "I", "i'm" -> "I'm". */
    static String display(String word) {
        if (word.equals("i") || word.startsWith("i'")) return "I" + word.substring(1);
        return word;
    }
}
